package dev.folia.domain.ai

import java.net.URI

/** AI 服务设置键与连接解析（单一真源）。键名沿用本仓库 snake_case。 */
object AiSettingsKeys {
    const val PROVIDER = "ai_provider"
    const val PRESET = "ai_provider_preset"
    const val API_URL = "ai_api_url"
    const val API_KEY = "ai_api_key"
    const val API_MODEL = "ai_api_model"
    const val TEMPERATURE = "ai_temperature"
    const val STREAM = "ai_stream"

    const val PROVIDER_OPENAI = "openai"
    const val PROVIDER_GEMINI = "gemini"
}

/** 一份已解析的连接配置（表单与请求层共用）。 */
data class AiConnectionConfig(
    /** 存储的 provider 选择：openai（OpenAI 兼容，含各家原生兼容端点）或 gemini。 */
    val provider: String,
    /** 表单上显示的预设 id；与 URL host 推断不一致时以 host 为准。 */
    val presetId: String,
    /** 真正决定请求形态的适配器 id。 */
    val adapterId: String,
    val protocol: AiProtocol,
    /** 存储的原始 URL（可能为空；空对 OpenAI 意味着官方地址）。 */
    val apiUrl: String,
    val apiKey: String,
    val model: String,
    val temperature: Double? = null,
    val stream: Boolean = false,
) {
    val adapter: AiAdapter get() = AiProviderRegistry.adapter(adapterId)
    val hasKey: Boolean get() = apiKey.isNotBlank()
}

object AiConnectionResolver {
    const val DEFAULT_TEMPERATURE = 0.7

    fun fromSettings(values: Map<String, String>, requireKey: Boolean = false): AiConnectionConfig? {
        val config = resolve(values)
        if (requireKey && !config.hasKey) return null
        return config
    }

    /** 与上游 `resolveAiConnection` 同义：URL 的 host 决定适配器，预设只决定表单显示。 */
    fun resolve(values: Map<String, String>): AiConnectionConfig {
        val provider = values[AiSettingsKeys.PROVIDER]?.trim().orEmpty().ifEmpty { AiSettingsKeys.PROVIDER_OPENAI }
        val apiKey = values[AiSettingsKeys.API_KEY].orEmpty().trim()
        val storedModel = values[AiSettingsKeys.API_MODEL].orEmpty().trim()
        val storedPreset = values[AiSettingsKeys.PRESET]?.trim().orEmpty()
        val storedUrl = values[AiSettingsKeys.API_URL].orEmpty().trim()
        // 兼容旧版本落盘数据：当时选择预设时可能没把默认站点写进 AI_API_URL，若直接按空串
        // 推断会落到 api.openai.com（国内常常连接超时），与用户选的预设明显不符。这里只在
        // 「已选了一个非 custom 的已知预设且地址为空」时补上该预设的默认站点；custom 保持
        // 空值以触发必填校验。
        val rawUrl = if (storedUrl.isEmpty() && storedPreset.isNotEmpty() && storedPreset != "custom") {
            AiProviderRegistry.adapterOrNull(storedPreset)
                ?.takeIf { it.protocol != AiProtocol.GEMINI }
                ?.let { AiProviderRegistry.preset(storedPreset).baseUrl }
                ?: storedUrl
        } else {
            storedUrl
        }
        val rawTemperature = values[AiSettingsKeys.TEMPERATURE]?.trim()?.toDoubleOrNull()
        val storedStream = values[AiSettingsKeys.STREAM]?.trim()?.let { it == "true" }
        return resolveInternal(
            provider = provider,
            storedPresetId = storedPreset,
            rawUrl = rawUrl,
            apiKey = apiKey,
            storedModel = storedModel,
            rawTemperature = rawTemperature,
            streamOverride = storedStream,
        )
    }

    /**
     * 设置表单的连接解析（对应上游 `resolveFormConnection`）：表单里的地址同样按 host 决定
     * 适配器与协议；预设只决定显示。连接测试、模型列表都用它，确保「测什么就发什么」。
     */
    fun resolveForm(
        provider: String,
        presetId: String,
        apiUrl: String,
        apiKey: String,
        model: String,
        temperature: Double? = null,
        stream: Boolean? = null,
    ): AiConnectionConfig = resolveInternal(
        provider = provider.trim().ifEmpty { AiSettingsKeys.PROVIDER_OPENAI },
        storedPresetId = presetId.trim(),
        rawUrl = apiUrl.trim(),
        apiKey = apiKey.trim(),
        storedModel = model.trim(),
        rawTemperature = temperature,
        streamOverride = stream,
    )

    private fun resolveInternal(
        provider: String,
        storedPresetId: String,
        rawUrl: String,
        apiKey: String,
        storedModel: String,
        rawTemperature: Double?,
        streamOverride: Boolean?,
    ): AiConnectionConfig {
        if (provider != AiSettingsKeys.PROVIDER_OPENAI) {
            val adapter = AiProviderRegistry.adapter("gemini")
            val model = storedModel.replace(Regex("^models/"), "").ifEmpty { AiProviderRegistry.DEFAULT_GEMINI_MODEL }
            return AiConnectionConfig(
                provider = provider,
                presetId = "gemini",
                adapterId = "gemini",
                protocol = AiProtocol.GEMINI,
                apiUrl = adapter.baseUrl,
                apiKey = apiKey,
                model = model,
                temperature = null,
                stream = false,
            )
        }

        val inferred = AiProviderRegistry.inferProviderFromUrl(rawUrl)
        val chosen = AiProviderRegistry.adapterOrNull(storedPresetId)
        val presetValid = chosen != null && chosen.protocol != AiProtocol.GEMINI &&
            (chosen.id == "custom" || chosen.id == inferred)
        val presetId = if (presetValid) storedPresetId else inferred

        val adapter = AiProviderRegistry.adapter(inferred)
        val model = storedModel.ifEmpty { adapter.defaultModel.orEmpty() }
        // 上游 `resolveOpenAICompatibleTemperature`：缺省/非法一律 0.7（仅对会发温度的服务商），
        // 再按服务商区间收窄；真正的模型级发送判定在 temperatureFor 里做。
        val temperature = adapter.temperature?.let { range ->
            val value = rawTemperature?.takeIf { it.isFinite() && it >= 0.0 && it <= 2.0 }
                ?: DEFAULT_TEMPERATURE
            value.coerceIn(range.min, range.max)
        }
        // 上游设置默认 OPENAI_API_STREAM=false：流式是显式开启的选项，不能因为适配器支持
        // 就默认打开。否则连接测试与生成都会走 SSE，某些网络/代理下会一直等到超时。
        val stream = streamOverride == true && adapter.stream
        return AiConnectionConfig(
            provider = provider,
            presetId = presetId,
            adapterId = adapter.id,
            protocol = adapter.protocol,
            apiUrl = rawUrl,
            apiKey = apiKey,
            model = model,
            temperature = temperature,
            stream = stream && adapter.stream,
        )
    }

    fun temperatureOrNull(values: Map<String, String>, adapter: AiAdapter): Double? {
        if (adapter.temperature == null) return null
        val parsed = values[AiSettingsKeys.TEMPERATURE]?.trim()?.toDoubleOrNull()
        val value = parsed?.takeIf { it.isFinite() && it >= 0.0 && it <= 2.0 } ?: DEFAULT_TEMPERATURE
        return value.coerceIn(adapter.temperature.min, adapter.temperature.max)
    }

    /**
     * 把用户填的 OpenAI 兼容地址规范为 chat/completions 完整地址：
     * 空 → 官方；无 path → `/v1/chat/completions`；以 `/v4` 等版本段结尾 → 追加 `/chat/completions`；
     * 其余原样使用。解析失败退回去尾斜杠的原串，交给请求层报错。
     */
    fun normalizeChatCompletionsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://api.openai.com/v1/chat/completions"
        return try {
            val uri = URI(trimmed)
            val path = uri.path.orEmpty().trimEnd('/')
            val normalizedPath = when {
                path.isEmpty() -> "/v1/chat/completions"
                VERSION_TAIL.containsMatchIn(path) -> "$path/chat/completions"
                else -> path
            }
            URI(uri.scheme, uri.userInfo, uri.host, uri.port, normalizedPath, null, null).toString()
        } catch (_: Exception) {
            trimmed.trimEnd('/')
        }
    }

    /** 按连接与适配器生成 chat/completions 地址。 */
    fun chatCompletionsUrl(config: AiConnectionConfig): String {
        val adapter = config.adapter
        val raw = config.apiUrl.trim().ifEmpty { adapter.baseUrl }
        return normalizeChatCompletionsUrl(raw)
    }

    /** Anthropic Messages 地址：去掉已有的 messages/chat/completions/models 尾段再拼 /messages。 */
    fun normalizeAnthropicMessagesUrl(raw: String): String {
        val trimmed = raw.trim().ifEmpty { "https://api.anthropic.com/v1" }
        return try {
            val uri = URI(trimmed)
            val path = uri.path.orEmpty().trimEnd('/')
                .replace(Regex("/(?:messages|chat/completions|models)$"), "")
            val finalPath = path.ifEmpty { "" } + "/messages"
            URI(uri.scheme, uri.userInfo, uri.host, uri.port, finalPath, null, null).toString()
        } catch (_: Exception) {
            trimmed.trimEnd('/') + "/messages"
        }
    }

    private fun baseFor(apiUrl: String, adapter: AiAdapter): String =
        apiUrl.trim().ifEmpty { adapter.baseUrl }.trimEnd('/')

    fun generateContentUrl(config: AiConnectionConfig): String {
        val base = baseFor(config.apiUrl, config.adapter)
        val model = config.model.trim().replace(Regex("^models/"), "")
        return "$base/models/$model:generateContent"
    }

    fun anthropicMessagesUrl(config: AiConnectionConfig): String =
        normalizeAnthropicMessagesUrl(baseFor(config.apiUrl, config.adapter))

    /**
     * 模型列表首地址（对齐上游 `modelListUrl` + 各适配器 `models.query`）：
     *  - Gemini: `<base>/models?pageSize=1000`
     *  - Anthropic: 把 Messages 地址的 `/messages` 换成 `/models?limit=1000`
     *  - OpenAI 兼容: 把 `/chat/completions`（或 `/models`）换成 `/models`
     */
    fun modelsUrl(config: AiConnectionConfig): String = when (config.protocol) {
        AiProtocol.GEMINI -> {
            val base = baseFor(config.apiUrl, config.adapter)
            appendQuery("$base/models", config.adapter.models?.query.orEmpty())
        }
        AiProtocol.ANTHROPIC -> {
            val base = normalizeAnthropicMessagesUrl(config.apiUrl).removeSuffix("/messages")
            appendQuery("$base/models", config.adapter.models?.query.orEmpty())
        }
        AiProtocol.OPENAI -> {
            val chat = chatCompletionsUrl(config)
            val base = chat.replace(Regex("/(?:chat/completions|models)/?$"), "").trimEnd('/')
            appendQuery("$base/models", config.adapter.models?.query.orEmpty())
        }
    }

    private fun appendQuery(url: String, query: Map<String, String>): String {
        if (query.isEmpty()) return url
        val separator = if (url.contains('?')) "&" else "?"
        return url + separator + query.entries.joinToString("&") { (name, value) ->
            "$name=${java.net.URLEncoder.encode(value, Charsets.UTF_8.name())}"
        }
    }

    /** 表单切换预设时用：取该预设默认站点的 base URL；custom 保留用户已填。 */
    fun defaultUrlForPreset(presetId: String, currentUrl: String): String {
        if (presetId == "custom") return currentUrl
        val preset = AiProviderRegistry.preset(presetId)
        return preset.baseUrl
    }

    fun defaultModelForPreset(presetId: String): String =
        AiProviderRegistry.preset(presetId).defaultModel.orEmpty()

    private val VERSION_TAIL = Regex("/v\\d+$")
}
