package dev.folia.domain.ai

import java.net.URI
import java.net.URLEncoder

/** AI 服务设置键与连接解析（单一真源）。键名沿用本仓库 snake_case。 */
object AiSettingsKeys {
    const val PROVIDER = "ai_provider"
    const val PRESET = "ai_provider_preset"
    const val API_URL = "ai_api_url"
    const val API_KEY = "ai_api_key"
    /** OpenAI 兼容密钥绑定的站点（scheme + host[:port]）；地址变了这份密钥不再发送。 */
    const val KEY_ENDPOINT = "ai_api_key_endpoint"
    const val API_MODEL = "ai_api_model"
    /** Gemini 独立槽位：与 OpenAI 兼容侧互不覆盖（上游 GEMINI_API_KEY / GEMINI_API_MODEL）。 */
    const val GEMINI_API_KEY = "ai_api_key_gemini"
    const val GEMINI_MODEL = "ai_gemini_model"
    const val TEMPERATURE = "ai_temperature"
    const val STREAM = "ai_stream"

    const val PROVIDER_OPENAI = "openai"
    const val PROVIDER_GEMINI = "gemini"

    /** 凭据类键：不随普通设置明文落盘 / 导出，由独立加密凭据存储持有。 */
    val SECRET_KEYS: Set<String> = setOf(API_KEY, KEY_ENDPOINT, GEMINI_API_KEY)

    fun isSecretKey(key: String): Boolean = key in SECRET_KEYS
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
        val isGemini = provider != AiSettingsKeys.PROVIDER_OPENAI
        // 两套槽位：OpenAI 兼容侧用 API_KEY/API_MODEL，Gemini 用 GEMINI_API_KEY/GEMINI_MODEL。
        // 旧版本只有一个槽位：当前 provider 是 Gemini 时把旧键当作 Gemini 键；否则当作 OpenAI 键。
        // 只要新槽位存在（哪怕是空串），就不再回退到旧键，避免切换 provider 后误用另一家的密钥。
        val legacyKey = values[AiSettingsKeys.API_KEY].orEmpty().trim()
        val legacyModel = values[AiSettingsKeys.API_MODEL].orEmpty().trim()
        val apiKey = when {
            isGemini -> if (values.containsKey(AiSettingsKeys.GEMINI_API_KEY)) {
                values[AiSettingsKeys.GEMINI_API_KEY].orEmpty().trim()
            } else {
                legacyKey
            }
            else -> legacyKey
        }
        val storedModel = when {
            isGemini -> if (values.containsKey(AiSettingsKeys.GEMINI_MODEL)) {
                values[AiSettingsKeys.GEMINI_MODEL].orEmpty().trim()
            } else {
                legacyModel
            }
            else -> legacyModel
        }
        val storedPreset = values[AiSettingsKeys.PRESET]?.trim().orEmpty()
        // 与上游一致：URL 不按预设补全。空地址就是 OpenAI 官方；密钥绑定的是保存时的地址，
        // 不能因为 preset 还停在 DeepSeek 就把旧密钥改投到第三方主机（上游 issue #643）。
        val rawUrl = values[AiSettingsKeys.API_URL].orEmpty().trim()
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
            storedKeyEndpoint = values[AiSettingsKeys.KEY_ENDPOINT]?.trim()?.takeIf { it.isNotEmpty() },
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
        storedKeyEndpoint: String? = null,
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
        // 已保存的 OpenAI 兼容密钥绑定到保存时的站点（scheme + host[:port]）：地址被改到另一个
        // 主机后，这份密钥读作未配置，避免把用户从未授权的主机当成请求目标（上游 issue #643）。
        // 旧版本没有这个键（null）时按当前地址放行；表单测试/模型发现走 resolveForm，不套用
        // 已保存的绑定，由表单自己按 effectiveKey 决定带不带已保存密钥。
        val boundKey = if (storedKeyEndpoint != null && storedKeyEndpoint != openAIEndpointOf(rawUrl)) "" else apiKey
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
            apiKey = boundKey,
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
     * 其余原样使用。**保留原地址的查询串与 fragment**（Azure 一类 `?api-version=…` 端点靠它工作）。
     * 解析失败退回去尾斜杠的原串，交给请求层报错。
     */
    fun normalizeChatCompletionsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://api.openai.com/v1/chat/completions"
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return trimmed.trimEnd('/')
        if (uri.scheme == null || uri.rawAuthority == null) return trimmed.trimEnd('/')
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val normalizedPath = when {
            path.isEmpty() -> "/v1/chat/completions"
            VERSION_TAIL.containsMatchIn(path) -> "$path/chat/completions"
            else -> path
        }
        return rebuildUrl(uri, normalizedPath)
    }

    /** 按连接与适配器生成 chat/completions 地址。 */
    fun chatCompletionsUrl(config: AiConnectionConfig): String {
        val adapter = config.adapter
        val raw = config.apiUrl.trim().ifEmpty { adapter.baseUrl }
        return normalizeChatCompletionsUrl(raw)
    }

    /**
     * Anthropic Messages 地址：去掉已有的 messages/chat/completions/models 尾段再拼 /messages。
     * 空 path 补 `/v1`（与上游 `normalizeAnthropicMessagesUrl` 一致）；查询串保留。
     */
    fun normalizeAnthropicMessagesUrl(raw: String): String {
        val trimmed = raw.trim().ifEmpty { "https://api.anthropic.com/v1" }
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri == null || uri.scheme == null || uri.rawAuthority == null) {
            return trimmed.trimEnd('/') + "/messages"
        }
        val path = uri.rawPath.orEmpty().trimEnd('/')
            .replace(Regex("/(?:messages|chat/completions|models)$"), "")
        val basePath = path.ifEmpty { "/v1" }
        return rebuildUrl(uri, "$basePath/messages")
    }

    /**
     * 上游 `requestAddressOf`：把地址规范成 origin + 归一化 path（去尾斜杠、去掉
     * `/chat/completions` 或 `/messages`，空 path 视为 `/v1`），用于站点匹配。
     * 解析不了返回空串。
     */
    fun requestAddressOf(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return ""
        val origin = normalizedOrigin(uri) ?: return ""
        val path = uri.rawPath.orEmpty().trimEnd('/')
            .replace(Regex("/(?:chat/completions|messages)$"), "")
        val normalizedPath = path.ifEmpty { "/v1" }
        return "$origin$normalizedPath"
    }

    private fun baseFor(apiUrl: String, adapter: AiAdapter): String =
        apiUrl.trim().ifEmpty { adapter.baseUrl }.trimEnd('/')

    fun generateContentUrl(config: AiConnectionConfig): String {
        val base = baseFor(config.apiUrl, config.adapter)
        val model = config.model.trim().replace(Regex("^models/"), "")
        val uri = runCatching { URI(base) }.getOrNull()
        if (uri == null || uri.scheme == null || uri.rawAuthority == null) {
            return "$base/models/$model:generateContent"
        }
        val path = uri.rawPath.orEmpty().trimEnd('/') + "/models/$model:generateContent"
        return rebuildUrl(uri, path)
    }

    fun anthropicMessagesUrl(config: AiConnectionConfig): String =
        normalizeAnthropicMessagesUrl(baseFor(config.apiUrl, config.adapter))

    /**
     * 模型列表首地址（对齐上游 `modelListUrl` + 各适配器 `models.query`）：
     *  - Gemini: `<base>/models?pageSize=1000`
     *  - Anthropic: 把 Messages 地址的 `/messages` 换成 `/models?limit=1000`
     *  - OpenAI 兼容: 把 `/chat/completions`（或 `/models`）换成 `/models`
     * 原地址自带的查询参数保留，适配器自己的参数同名时覆盖（与上游 searchParams.set 一致）。
     */
    fun modelsUrl(config: AiConnectionConfig): String = when (config.protocol) {
        AiProtocol.GEMINI -> {
            val base = baseFor(config.apiUrl, config.adapter)
            val uri = runCatching { URI(base) }.getOrNull()
            val query = queryWithOverrides(uri?.rawQuery, config.adapter.models?.query.orEmpty())
            if (uri != null && uri.scheme != null && uri.rawAuthority != null) {
                rebuildUrl(uri, uri.rawPath.orEmpty().trimEnd('/') + "/models", query)
            } else {
                appendQuery("$base/models", config.adapter.models?.query.orEmpty())
            }
        }
        AiProtocol.ANTHROPIC -> {
            val uri = runCatching { URI(normalizeAnthropicMessagesUrl(config.apiUrl)) }.getOrNull()
            val query = queryWithOverrides(uri?.rawQuery, config.adapter.models?.query.orEmpty())
            if (uri != null && uri.scheme != null && uri.rawAuthority != null) {
                val path = uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/messages") + "/models"
                rebuildUrl(uri, path, query)
            } else {
                appendQuery(
                    normalizeAnthropicMessagesUrl(config.apiUrl).removeSuffix("/messages") + "/models",
                    config.adapter.models?.query.orEmpty(),
                )
            }
        }
        AiProtocol.OPENAI -> {
            val chat = chatCompletionsUrl(config)
            val uri = runCatching { URI(chat) }.getOrNull()
            val query = queryWithOverrides(uri?.rawQuery, config.adapter.models?.query.orEmpty())
            if (uri != null && uri.scheme != null && uri.rawAuthority != null) {
                val path = uri.rawPath.orEmpty().trimEnd('/')
                    .replace(Regex("/(?:chat/completions|models)$"), "") + "/models"
                rebuildUrl(uri, path, query)
            } else {
                appendQuery(chat.replace(Regex("/(?:chat/completions|models)/?$"), "").trimEnd('/') + "/models", config.adapter.models?.query.orEmpty())
            }
        }
    }

    /**
     * 保存 OpenAI 兼容密钥时绑定的站点：scheme + host[:port]（不含路径/查询/userinfo）。
     * 与上游 `openAIEndpointOf` 同义；地址解析不了时退回规范化后的原串。
     */
    fun openAIEndpointOf(rawUrl: String): String {
        val normalized = normalizeChatCompletionsUrl(rawUrl)
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return normalized.trimEnd('/')
        return normalizedOrigin(uri) ?: normalized.trimEnd('/')
    }

    /** scheme + host[:port]：大小写归一、省略 http/https 的默认端口（与 JS URL.host 一致）。 */
    private fun normalizedOrigin(uri: URI): String? {
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = uri.port
        val defaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        return if (port >= 0 && !defaultPort) "$scheme://$host:$port" else "$scheme://$host"
    }

    /** 保留原 URI 的 scheme / authority / 查询串 / fragment，只换 path。 */
    private fun rebuildUrl(uri: URI, path: String, query: String? = uri.rawQuery): String = buildString {
        append(uri.scheme).append("://").append(uri.rawAuthority).append(path)
        if (query != null) append('?').append(query)
        uri.rawFragment?.let { append('#').append(it) }
    }

    /** 原查询参数保留；适配器要覆盖的参数同名时替换，不重复追加。 */
    private fun queryWithOverrides(rawQuery: String?, overrides: Map<String, String>): String? {
        if (overrides.isEmpty()) return rawQuery
        val pairs = rawQuery?.split('&')?.filter { it.isNotEmpty() }?.toMutableList() ?: mutableListOf()
        overrides.forEach { (name, value) ->
            val encodedName = URLEncoder.encode(name, Charsets.UTF_8.name())
            pairs.removeAll { pair ->
                val key = pair.substringBefore('=')
                key == name || key == encodedName ||
                    runCatching { java.net.URLDecoder.decode(key, Charsets.UTF_8.name()) }.getOrNull() == name
            }
            pairs += "$encodedName=${URLEncoder.encode(value, Charsets.UTF_8.name())}"
        }
        return pairs.takeIf { it.isNotEmpty() }?.joinToString("&")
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
