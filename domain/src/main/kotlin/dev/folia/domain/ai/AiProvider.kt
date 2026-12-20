package dev.folia.domain.ai

import dev.folia.domain.lyrics.MiniJson
import java.net.URI

/** 一次 AI 请求使用的线协议。Gemini / Anthropic 走各自原生接口，其余走 OpenAI 兼容接口。 */
enum class AiProtocol(val id: String) {
    OPENAI("openai"),
    GEMINI("gemini"),
    ANTHROPIC("anthropic");

    companion object {
        fun fromId(id: String?): AiProtocol = entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

/** 三类请求任务：预算与尝试阶梯按它区分（歌词分词 / 主题生成 / 连接测试）。 */
enum class AiTask(val id: String, val reasoningAllowance: Int) {
    SEGMENTATION("segmentation", 24_576),
    THEME("theme", 16_384),
    TEST("test", 3_584),
}

enum class AiTokenField(val wireName: String) {
    MAX_TOKENS("max_tokens"),
    MAX_COMPLETION_TOKENS("max_completion_tokens"),
    MAX_OUTPUT_TOKENS("maxOutputTokens"),
}

data class AiEndpoint(
    val id: String,
    val baseUrl: String,
)

data class AiTemperatureRange(
    val min: Double,
    val max: Double,
)

data class AiRetiredRule(
    val pattern: Regex,
    val replacement: String,
)

/** 模型目录分页的下一页游标（拼回查询参数）。 */
data class AiModelNextPage(
    val param: String,
    val value: String,
)

/**
 * 服务商模型目录的描述（对应上游 `AiAdapter.models`，见 `electron/ai/modelDiscovery.cjs`）。
 *
 * 这里只做纯数据解析，不碰网络；[dev.folia.data.ai.AiServiceClient] 负责分页、限流、大小上限、
 * 重定向禁用与密钥脱敏。
 */
data class AiModelCatalogue(
    val query: Map<String, String> = emptyMap(),
    val rows: (Map<String, Any?>) -> List<Map<String, Any?>>?,
    val id: (Map<String, Any?>) -> String?,
    val name: (Map<String, Any?>) -> String? = { null },
    val keep: (Map<String, Any?>, String) -> Boolean = { _, _ -> true },
    val next: (Map<String, Any?>, List<Map<String, Any?>>, Int) -> AiModelNextPage? = { _, _, _ -> null },
)

/**
 * 一种请求形态（对应上游 `ai/providerRegistry.mjs` 的 `AiAttempt`）。
 *
 * [params] 对 OpenAI 兼容 / Anthropic 是顶层请求体字段，对 Gemini 是 `thinkingConfig` 的内容。
 * [knobs] 是「这个形态依赖的字段名」：只有服务端按参数名拒绝了其中某个，才会走到下一阶；
 * 401 / 403 / 404 / 429 / 5xx 不会降级，避免拿错密钥或错模型名把整条阶梯都试一遍。
 */
data class AiAttempt(
    val label: String,
    val reasoningOff: Boolean,
    val params: Map<String, Any?> = emptyMap(),
    val knobs: Set<String> = emptySet(),
    val sendTemperature: Boolean? = null,
)

/**
 * 一个 AI 服务商的纯数据描述（对齐上游 `AiAdapter`）：不含网络与存储，只描述站点、模型名、
 * 参数能力、尝试阶梯、拒绝词、模型目录与退役模型提示。新增服务商 = 在这里加一份数据，不改请求层。
 */
data class AiAdapter(
    val id: String,
    val label: String,
    val protocol: AiProtocol,
    val hosts: List<String> = emptyList(),
    val hostSuffixes: List<String> = emptyList(),
    val endpoints: List<AiEndpoint>,
    val defaultModel: String?,
    val recommendedModel: String? = null,
    val suggestedModels: List<String> = emptyList(),
    val temperature: AiTemperatureRange? = null,
    val stream: Boolean = false,
    val tokenField: AiTokenField = AiTokenField.MAX_TOKENS,
    val streamExtras: Map<String, Any?> = emptyMap(),
    val attemptsFor: (AiTask, String) -> List<AiAttempt>,
    val responseFormat: ((model: String, schema: Map<String, Any?>?, schemaName: String?) -> Map<String, Any?>?)? = null,
    val errorHints: Map<Int, String> = emptyMap(),
    val models: AiModelCatalogue? = null,
    val retired: List<AiRetiredRule> = emptyList(),
    val alwaysThinksPatterns: List<Regex> = emptyList(),
    val alwaysThinksFn: ((String) -> Boolean)? = null,
    val temperaturePerModel: Boolean = false,
    /** 该模型是否把温度发出去；null 表示按 [temperature] 是否为空。 */
    val sendsTemperature: ((String, AiAttempt) -> Boolean)? = null,
    /** 个别模型的温度区间收窄（如 TokenHub 的 glm 只允许 0..1）。 */
    val temperatureRangeFor: ((String) -> AiTemperatureRange?)? = null,
    /** 服务商自己的「按参数名拒绝」判定；null 时用通用判定。 */
    val rejectedParameter: ((Int, String, String) -> Boolean)? = null,
    /** 除 `length` 外，哪些 finish_reason 也算被截断（如 MiMo 的 `repetition_truncation`）。 */
    val truncationReasons: Set<String> = emptySet(),
) {
    val baseUrl: String get() = endpoints.firstOrNull()?.baseUrl.orEmpty()
    val listsModels: Boolean get() = models != null

    fun alwaysThinks(model: String): Boolean {
        val name = model.trim().lowercase()
        if (name.isEmpty()) return false
        return alwaysThinksFn?.invoke(name) ?: alwaysThinksPatterns.any { it.containsMatchIn(name) }
    }

    fun retiredHint(model: String): String? {
        val name = model.trim().lowercase()
        if (name.isEmpty()) return null
        return retired.firstOrNull { it.pattern.containsMatchIn(name) }?.replacement
    }

    /** 上游 `temperatureFor`：范围裁剪 + 该模型/该阶是否发送。 */
    fun temperatureFor(model: String, attempt: AiAttempt, value: Double?): Double? {
        val range = temperature ?: return null
        if (value == null || !value.isFinite()) return null
        val sends = attempt.sendTemperature ?: sendsTemperature?.invoke(model, attempt) ?: true
        if (!sends) return null
        val effective = temperatureRangeFor?.invoke(model) ?: range
        return value.coerceIn(effective.min, effective.max)
    }

    /** 保留旧签名：模型级收窄优先，否则回到服务商范围。 */
    fun temperatureRange(model: String): AiTemperatureRange? =
        temperatureRangeFor?.invoke(model) ?: temperature

    fun rejectsParameter(status: Int, errorBody: String, knob: String): Boolean =
        rejectedParameter?.invoke(status, errorBody, knob)
            ?: AiParameterRejection.rejectsCompatibleParameter(status, errorBody, knob)
}

/**
 * 「服务端是否按参数名拒绝了某个请求字段」的共享判定，逐条移植自上游
 * `shared/openAICompatibleRequest.mjs` 的 `rejectsOpenAICompatibleParameter` 与各 provider 自己的
 * `rejectedParameter`。
 */
object AiParameterRejection {

    private val RATE_LIMIT = Regex("rate.?limit|concurrency|quota", RegexOption.IGNORE_CASE)
    private val DETAIL_REJECTED = Regex("unsupported|invalid|unknown|unrecognized|not allowed|extra_forbidden", RegexOption.IGNORE_CASE)
    private val EXTRA_INPUTS = Regex("extra inputs are not permitted", RegexOption.IGNORE_CASE)

    private fun parseErrorPayload(text: String): Any? {
        val stripped = text.replace(Regex("^OpenAI compatible API error \\(\\d+\\):\\s*"), "")
        return runCatching { MiniJson.parse(stripped) }.getOrNull()
    }

    private fun namesParameter(named: Any?, parameter: String): Boolean {
        if (named !is String) return false
        return named == parameter || named.startsWith("$parameter.") || named.startsWith("$parameter[")
    }

    private fun rejectionPattern(parameter: String): Regex {
        val escaped = Regex.escape(parameter)
        val named = "[\"'`]$escaped(?:[.\\[][^\"'`\\s]*)?[\"'`]"
        val pattern = "(?:unsupported|invalid|unknown|unrecognized|not allowed)\\s+(?:(?:parameter|argument|field)\\s*)?[:=]?\\s*[\"'`]?$escaped\\b"
        return Regex(
            "$pattern" +
                "|\\b$escaped\\b\\s+(?:is\\s+)?(?:unsupported|not supported|not allowed|unrecognized)" +
                "|\\bparameter\\s*$named\\s+(?:is\\s+)?(?:invalid|unsupported|not supported|not allowed|unrecognized)" +
                "|\\bunsupported value:\\s*$named" +
                "|\\bunrecognized request arguments? supplied:\\s*[\"'`]?$escaped\\b" +
                "|extra_forbidden[^\\r\\n]*\\bloc(?:ation)?\\s*[:=]\\s*[\"'`]?$escaped\\b" +
                "|\\bloc(?:ation)?\\s*[:=]\\s*[\"'`]?$escaped\\b[^\\r\\n]*extra_forbidden",
            RegexOption.IGNORE_CASE,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun asMap(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    fun rejectsCompatibleParameter(status: Int, errorBody: String, parameter: String): Boolean {
        if (status != 400 && status != 422) return false
        if (RATE_LIMIT.containsMatchIn(errorBody)) return false

        val payload = asMap(parseErrorPayload(errorBody))
        if (payload != null) {
            val error = asMap(payload["error"])
            val exactParameter = error?.get("param")?.takeIf { it != null } ?: payload["param"]
            if (namesParameter(exactParameter, parameter)) {
                val detail = "${error?.get("code") ?: payload["code"] ?: ""} ${error?.get("message") ?: payload["message"] ?: ""}"
                return DETAIL_REJECTED.containsMatchIn(detail)
            }

            val detail = payload["detail"]
            if (detail is List<*>) {
                return detail.any { issue ->
                    val issueMap = asMap(issue) ?: return@any false
                    val loc = issueMap["loc"] as? List<*> ?: return@any false
                    val type = issueMap["type"] as? String
                    val msg = issueMap["msg"] as? String ?: ""
                    loc.contains(parameter) && (type == "extra_forbidden" || EXTRA_INPUTS.containsMatchIn(msg))
                }
            }

            val message = error?.get("message") ?: payload["message"]
            if (message is String) return rejectionPattern(parameter).containsMatchIn(message)
            return false
        }
        return rejectionPattern(parameter).containsMatchIn(errorBody)
    }

    /** Gemini：400 且错误信息谈到 thinking，就是在拒绝 thinkingConfig。 */
    fun rejectsGeminiThinking(status: Int, errorBody: String, knob: String): Boolean {
        if (status != 400 || knob != "thinkingConfig") return false
        return Regex("thinking", RegexOption.IGNORE_CASE).containsMatchIn(geminiErrorMessage(errorBody))
    }

    private fun geminiErrorMessage(errorBody: String): String {
        val payload = asMap(runCatching { MiniJson.parse(errorBody) }.getOrNull())
        val message = asMap(payload?.get("error"))?.get("message")
        return (message as? String) ?: errorBody
    }

    /** Anthropic：400 invalid_request_error，且信息点名 thinking 或 output_config.effort。 */
    @Suppress("UNCHECKED_CAST")
    fun rejectsAnthropic(status: Int, errorBody: String, knob: String): Boolean {
        if (status != 400) return false
        val payload = asMap(runCatching { MiniJson.parse(errorBody) }.getOrNull())
        val error = asMap(payload?.get("error"))
        val type = error?.get("type") as? String ?: ""
        val message = (error?.get("message") as? String) ?: errorBody
        if (type.isNotEmpty() && type != "invalid_request_error") return false
        return when (knob) {
            "thinking" -> Regex("thinking", RegexOption.IGNORE_CASE).containsMatchIn(message)
            "output_config" -> Regex("effort", RegexOption.IGNORE_CASE).containsMatchIn(message) ||
                (Regex("output_config", RegexOption.IGNORE_CASE).containsMatchIn(message) &&
                    !Regex("format|schema", RegexOption.IGNORE_CASE).containsMatchIn(message))
            else -> false
        }
    }

    /** GLM：先走通用判定，再认它自己的 1210 / 1214 业务码。 */
    private fun glmError(errorBody: String): Pair<String, String>? {
        val stripped = errorBody.replace(Regex("^OpenAI compatible API error \\(\\d+\\):\\s*"), "")
        val payload = asMap(runCatching { MiniJson.parse(stripped) }.getOrNull()) ?: return null
        val error = asMap(payload["error"]) ?: return null
        val code = error["code"] ?: return null
        val message = error["message"] as? String ?: ""
        return code.toString() to message
    }

    private fun namesInBackticks(message: String, knob: String): Boolean {
        val escaped = Regex.escape(knob)
        return Regex("`$escaped(?:[.[][^`]*)?`").containsMatchIn(message)
    }

    fun rejectsGlm(status: Int, errorBody: String, knob: String): Boolean {
        if (rejectsCompatibleParameter(status, errorBody, knob)) return true
        if (status != 400) return false
        val (code, message) = glmError(errorBody) ?: return false
        return code == "1210" || (code == "1214" && namesInBackticks(message, knob))
    }

    private fun rejectedInQwenWords(errorBody: String, knob: String): Boolean {
        val name = Regex.escape(knob)
        return Regex(
            "\\bthe value of the [\"'`]?$name[\"'`]? parameter is restricted\\b" +
                "|\\bdoes not support [\"'`]?$name\\b" +
                "|\\bthe [\"'`]?$name[\"'`]? parameter must be\\b",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(errorBody)
    }

    fun rejectsQwen(status: Int, errorBody: String, knob: String): Boolean =
        rejectsCompatibleParameter(status, errorBody, knob) ||
            ((status == 400 || status == 422) && rejectedInQwenWords(errorBody, knob))

    private fun rejectedInTokenHubWords(errorBody: String, knob: String): Boolean {
        val name = Regex.escape(knob)
        return Regex("\\brequest parameter [\"'`]?$name(?:[.[][^\"'`\\s]*)?[\"'`]? is invalid\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(errorBody)
    }

    fun rejectsTokenHub(status: Int, errorBody: String, knob: String): Boolean =
        rejectsCompatibleParameter(status, errorBody, knob) ||
            ((status == 400 || status == 422) && rejectedInTokenHubWords(errorBody, knob))
}

/**
 * Anthropic 结构化输出对 JSON Schema 的支持有限：只保留它接受的键，把对象补成
 * `additionalProperties: false`，无法放宽的（开放对象、递归/外部 $ref）直接报错。
 * 移植自上游 `shared/ai/anthropic.mjs` 的 `structuredOutputSchema`。
 */
object AnthropicStructuredOutput {

    private val FORMATS = setOf("date-time", "time", "date", "duration", "email", "hostname", "uri", "ipv4", "ipv6", "uuid")
    private val KEPT_AS_IS = setOf("type", "required", "const", "default", "title", "description")
    private val UNSUPPORTED_PATTERN = Regex("""\(\?<?[=!]|\\[1-9bB]""")

    private fun isPlainValue(value: Any?): Boolean = value == null || value is String || value is Number || value is Boolean

    @Suppress("UNCHECKED_CAST")
    private fun asMap(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    private fun schemaError(path: String, problem: String): Nothing =
        throw IllegalArgumentException("Anthropic structured outputs cannot take this JSON Schema: $problem at $path")

    fun schema(input: Any?): Any? = copy(input, "#", emptyList())

    private fun copy(node: Any?, path: String, visiting: List<String>): Any? {
        val map = asMap(node) ?: return node
        val out = LinkedHashMap<String, Any?>()
        map.forEach { (key, value) ->
            val at = "$path/$key"
            when {
                key in KEPT_AS_IS -> out[key] = value
                (key == "properties" || key == "\$defs" || key == "definitions") && asMap(value) != null -> {
                    val defines = key != "properties" && path == "#"
                    val childMap = asMap(value)!!
                    val result = LinkedHashMap<String, Any?>()
                    childMap.forEach { (name, child) ->
                        result[name] = copy(
                            child,
                            "$at/$name",
                            if (defines) visiting + "$key/$name" else visiting,
                        )
                    }
                    out[key] = result
                }
                (key == "anyOf" || key == "allOf") && value is List<*> -> {
                    if (key == "allOf" && value.any { child -> asMap(child)?.containsKey("\$ref") == true }) {
                        schemaError(at, "allOf with a \$ref")
                    }
                    out[key] = value.mapIndexed { index, child -> copy(child, "$at/$index", visiting) }
                }
                key == "oneOf" && value is List<*> && !map.containsKey("anyOf") -> {
                    out["anyOf"] = value.mapIndexed { index, child -> copy(child, "$at/$index", visiting) }
                }
                key == "items" && asMap(value) != null -> out["items"] = copy(value, at, visiting)
                key == "\$ref" && value is String -> {
                    val match = Regex("^#/(\\\$defs|definitions)/([^/]+)$").find(value)
                        ?: schemaError(at, if (value == "#") "a recursive \$ref" else "the \$ref ${quote(value)}, which is not into #/\$defs or #/definitions")
                    val id = "${match.groupValues[1]}/${match.groupValues[2]}"
                    if (visiting.contains(id)) schemaError(at, "a recursive \$ref to #/$id")
                    out["\$ref"] = value
                }
                key == "enum" && value is List<*> && value.all(::isPlainValue) -> out["enum"] = value
                key == "format" && value is String && value in FORMATS -> out["format"] = value
                key == "pattern" && value is String && !UNSUPPORTED_PATTERN.containsMatchIn(value) -> out["pattern"] = value
                key == "minItems" && (value == 0 || value == 1) -> out["minItems"] = value
                else -> Unit // dropped
            }
        }
        val type = map["type"]
        val isObject = type == "object" || (type is List<*> && type.contains("object")) || map.containsKey("properties")
        val additional = map["additionalProperties"]
        if (additional == false || (isObject && additional == null && !map.containsKey("additionalProperties") && asMap(map["properties"]) != null)) {
            out["additionalProperties"] = false
        } else if (isObject || map.containsKey("additionalProperties")) {
            schemaError(path, "an object that is not closed (every object needs its properties listed and additionalProperties: false)")
        }
        return out
    }

    private fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

/** 设置表单与注册表的唯一真源：所有可选服务商预设。 */
object AiProviderRegistry {

    const val DEFAULT_OPENAI_MODEL = "gpt-5.6-luna"
    const val DEFAULT_GEMINI_MODEL = "gemini-3-flash-preview"

    private const val SNAPSHOT = "(?:-\\d{4}-\\d{2}-\\d{2})?$"

    // ---- 通用尝试阶梯 ----

    /** 最后兜底：不带任何推理字段，给推理留预算。 */
    private val PLAIN = AiAttempt("plain", reasoningOff = false)
    private val PLAIN_QUIET = AiAttempt("plain", reasoningOff = true)

    private fun effort(value: String) = AiAttempt(
        label = "reasoning_effort=$value",
        reasoningOff = value == "none",
        params = mapOf("reasoning_effort" to value),
        knobs = setOf("reasoning_effort"),
    )

    private val EFFORT_NONE = effort("none")
    private val EFFORT_LOW = effort("low")

    private fun thinking(type: String, effort: String? = null): AiAttempt {
        val params = LinkedHashMap<String, Any?>()
        params["thinking"] = mapOf("type" to type)
        val knobs = LinkedHashSet<String>()
        knobs += "thinking"
        if (effort != null) {
            params["reasoning_effort"] = effort
            knobs += "reasoning_effort"
        }
        return AiAttempt(
            label = "thinking=$type" + (effort?.let { "+reasoning_effort=$it" } ?: ""),
            reasoningOff = type == "disabled",
            params = params,
            knobs = knobs,
        )
    }

    /**
     * 不认识模型时的通用降级（上游 `REASONING_SUPPRESSION_ATTEMPTS`）：
     * `reasoning_effort=none` → `chat_template_kwargs.enable_thinking=false` → 什么都不带。
     */
    val GENERIC_REASONING_LADDER: List<AiAttempt> = listOf(
        AiAttempt(
            label = "reasoning_effort",
            reasoningOff = true,
            params = mapOf("reasoning_effort" to "none"),
            knobs = setOf("reasoning_effort"),
        ),
        AiAttempt(
            label = "chat_template_kwargs",
            reasoningOff = true,
            params = mapOf("chat_template_kwargs" to mapOf("enable_thinking" to false)),
            knobs = setOf("chat_template_kwargs"),
        ),
        AiAttempt("plain", reasoningOff = false),
    )

    // =====================================================================================
    // OpenAI
    // =====================================================================================

    private val openAiSwitchesOff = Regex("^(?:gpt-6-luna|gpt-6-sol|gpt-5\\.6-luna|gpt-5\\.6-terra)$SNAPSHOT")
    private val openAiLowOnly = Regex("^(?:gpt-6-astra|gpt-6\\.1-sol)$SNAPSHOT")
    private val openAiNotReasoning = Regex("^(?:gpt-4|gpt-3\\.5|chatgpt-4o)")
    private val openAiSeries = Regex("^o\\d")

    private fun openAiFamily(model: String): String =
        model.trim().lowercase().replace(Regex("^ft:([^:]+)(?::.*)?$"), "$1")

    private fun openAiAttempts(task: AiTask, model: String): List<AiAttempt> {
        val family = openAiFamily(model)
        return when {
            openAiNotReasoning.containsMatchIn(family) -> listOf(PLAIN_QUIET)
            openAiLowOnly.containsMatchIn(family) -> listOf(EFFORT_LOW)
            openAiSwitchesOff.containsMatchIn(family) ->
                listOf(if (task == AiTask.THEME) EFFORT_LOW else EFFORT_NONE)
            task == AiTask.THEME -> listOf(EFFORT_LOW, PLAIN)
            else -> listOf(EFFORT_NONE, EFFORT_LOW, PLAIN)
        }
    }

    private val openAiCatalogue = AiModelCatalogue(
        rows = { json -> (json["data"] as? List<*>)?.mapNotNull { asMapOrNull(it) } },
        id = { row -> (row["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } },
        name = { null },
        keep = { row, id ->
            val name = id.lowercase()
            val chat = Regex("^(?:ft:)?(?:gpt-|o\\d|chatgpt-)").containsMatchIn(name)
            val notChat = Regex("tts|transcribe|realtime|audio|image|embedding|moderation|search|dall-e|whisper|codex")
                .containsMatchIn(name)
            val responsesOnlyPro = Regex("-pro$SNAPSHOT").containsMatchIn(name)
            val shutdown = (row["shutdown_date"] as? String)?.trim().orEmpty()
            val shutDown = shutdown.isNotEmpty() && runCatching {
                val date = java.time.LocalDate.parse(shutdown.take(10))
                !date.isAfter(java.time.LocalDate.now())
            }.getOrDefault(false)
            chat && !notChat && !responsesOnlyPro && !shutDown
        },
    )

    private val openAiAdapter = AiAdapter(
        id = "openai",
        label = "OpenAI",
        protocol = AiProtocol.OPENAI,
        hosts = listOf("api.openai.com"),
        hostSuffixes = listOf(".openai.com"),
        endpoints = listOf(AiEndpoint("default", "https://api.openai.com/v1")),
        defaultModel = DEFAULT_OPENAI_MODEL,
        recommendedModel = DEFAULT_OPENAI_MODEL,
        temperature = null,
        stream = true,
        tokenField = AiTokenField.MAX_COMPLETION_TOKENS,
        streamExtras = mapOf("stream_options" to mapOf("include_usage" to true)),
        attemptsFor = ::openAiAttempts,
        responseFormat = { _, schema, schemaName ->
            if (schema != null && schemaName != null) {
                mapOf(
                    "type" to "json_schema",
                    "json_schema" to mapOf("name" to schemaName, "strict" to true, "schema" to schema),
                )
            } else {
                mapOf("type" to "json_object")
            }
        },
        models = openAiCatalogue,
        retired = listOf(
            Regex("^gpt-3\\.5-turbo(?:-|$)"),
            Regex("^gpt-4(?:-\\d{4})?$"),
            Regex("^gpt-4-turbo(?:-|$)"),
            Regex("^gpt-4\\.1-nano(?:-|$)"),
            Regex("^gpt-4o-2024-05-13$"),
            Regex("^o1(?:-pro)?(?:-\\d{4}-\\d{2}-\\d{2})?$"),
            Regex("^o3-mini(?:-\\d{4}-\\d{2}-\\d{2})?$"),
            Regex("^o4-mini(?:-\\d{4}-\\d{2}-\\d{2})?$"),
            Regex("^gpt-5\\.[23]-chat-latest$"),
        ).map { AiRetiredRule(it, DEFAULT_OPENAI_MODEL) },
        alwaysThinksFn = { model ->
            val family = openAiFamily(model)
            openAiLowOnly.containsMatchIn(family) || openAiSeries.containsMatchIn(family)
        },
    )

    // =====================================================================================
    // Gemini
    // =====================================================================================

    private fun geminiLevel(level: String) = AiAttempt(
        label = "thinkingLevel=$level",
        reasoningOff = false,
        params = mapOf("thinkingLevel" to level),
        knobs = setOf("thinkingConfig"),
    )

    private val GEMINI_BUDGET_OFF = AiAttempt(
        label = "thinkingBudget=0",
        reasoningOff = true,
        params = mapOf("thinkingBudget" to 0),
        knobs = setOf("thinkingConfig"),
    )
    private val GEMINI_BUDGET_FLOOR = AiAttempt(
        label = "thinkingBudget=128",
        reasoningOff = false,
        params = mapOf("thinkingBudget" to 128),
        knobs = setOf("thinkingConfig"),
    )
    private val GEMINI_LEVEL_LOW = geminiLevel("low")
    private val GEMINI_LEVEL_MINIMAL = geminiLevel("minimal")
    private val GEMINI_DEFAULT = AiAttempt("thinking=default", reasoningOff = false)

    private data class GeminiFamily(val pattern: Regex, val quiet: List<AiAttempt>, val theme: List<AiAttempt>)

    private val GEMINI_FAMILIES = listOf(
        GeminiFamily(Regex("^gemini-3\\.5-flash$"), listOf(GEMINI_LEVEL_MINIMAL, GEMINI_LEVEL_LOW), listOf(GEMINI_LEVEL_LOW, GEMINI_DEFAULT)),
        GeminiFamily(Regex("^gemini-3\\.7-flash$"), listOf(GEMINI_LEVEL_LOW, GEMINI_DEFAULT), listOf(GEMINI_LEVEL_LOW, GEMINI_DEFAULT)),
        GeminiFamily(Regex("^gemini-3-flash-preview"), listOf(GEMINI_BUDGET_OFF), listOf(GEMINI_LEVEL_LOW)),
        GeminiFamily(Regex("^gemini-(?:3\\.6-flash|3\\.5-flash|3\\.1-flash-lite)"), listOf(GEMINI_LEVEL_MINIMAL), listOf(GEMINI_LEVEL_LOW)),
        GeminiFamily(Regex("^gemini-(?:3\\.8-flash|3\\.7-flash|3\\.1-pro|4-)"), listOf(GEMINI_LEVEL_LOW), listOf(GEMINI_LEVEL_LOW)),
        GeminiFamily(Regex("^gemini-2\\.5-flash"), listOf(GEMINI_BUDGET_OFF), listOf(GEMINI_DEFAULT)),
        GeminiFamily(Regex("^gemini-2\\.5-pro"), listOf(GEMINI_BUDGET_FLOOR), listOf(GEMINI_DEFAULT)),
    )

    private val GEMINI_UNKNOWN_QUIET = listOf(GEMINI_LEVEL_MINIMAL, GEMINI_LEVEL_LOW, GEMINI_DEFAULT)
    private val GEMINI_UNKNOWN_THEME = listOf(GEMINI_LEVEL_LOW, GEMINI_DEFAULT)

    private fun geminiAttempts(task: AiTask, model: String): List<AiAttempt> {
        val name = model.trim().lowercase()
        val family = GEMINI_FAMILIES.firstOrNull { it.pattern.containsMatchIn(name) }
        return if (task == AiTask.THEME) {
            family?.theme ?: GEMINI_UNKNOWN_THEME
        } else {
            family?.quiet ?: GEMINI_UNKNOWN_QUIET
        }
    }

    private val geminiCatalogue = AiModelCatalogue(
        query = mapOf("pageSize" to "1000"),
        rows = { json -> (json["models"] as? List<*>)?.mapNotNull { asMapOrNull(it) } },
        id = { row -> (row["name"] as? String) },
        name = { row ->
            (row["display_name"] as? String) ?: (row["displayName"] as? String) ?: (row["modelName"] as? String)
        },
        keep = { row, id ->
            val methods = row["supportedGenerationMethods"] as? List<*>
            val generated = methods != null && methods.any { it == "generateContent" }
            val validId = Regex("^[\\w.-]+$").matches(id) && Regex("^gemini-", RegexOption.IGNORE_CASE).containsMatchIn(id)
            val notForText = Regex("tts|image|live|embedding|aqa|native-audio", RegexOption.IGNORE_CASE).containsMatchIn(id)
            generated && validId && !notForText
        },
        next = { json, _, _ ->
            (json["nextPageToken"] as? String)?.takeIf { it.isNotEmpty() }?.let { AiModelNextPage("pageToken", it) }
        },
    )

    private val geminiAdapter = AiAdapter(
        id = "gemini",
        label = "Google Gemini",
        protocol = AiProtocol.GEMINI,
        endpoints = listOf(AiEndpoint("default", "https://generativelanguage.googleapis.com/v1beta")),
        defaultModel = DEFAULT_GEMINI_MODEL,
        recommendedModel = DEFAULT_GEMINI_MODEL,
        temperature = null,
        stream = false,
        tokenField = AiTokenField.MAX_OUTPUT_TOKENS,
        attemptsFor = ::geminiAttempts,
        rejectedParameter = AiParameterRejection::rejectsGeminiThinking,
        models = geminiCatalogue,
        retired = listOf(
            AiRetiredRule(Regex("^gemini-3-pro-preview"), DEFAULT_GEMINI_MODEL),
            AiRetiredRule(Regex("^gemini-3\\.1-flash-lite-preview"), DEFAULT_GEMINI_MODEL),
            AiRetiredRule(Regex("^gemini-2\\.0-flash"), DEFAULT_GEMINI_MODEL),
        ),
        // 与上游一致：quiet 首阶无法关掉思考（不是零预算）的已知家族才算「总是思考」；
        // 未知模型不提示（它可能接受 thinkingLevel=minimal）。
        alwaysThinksFn = { model ->
            val name = model.trim().lowercase()
            GEMINI_FAMILIES.firstOrNull { it.pattern.containsMatchIn(name) }
                ?.let { !it.quiet.first().reasoningOff } ?: false
        },
    )

    // =====================================================================================
    // Anthropic
    // =====================================================================================

    private val ANTHROPIC_DISABLED_LOW = AiAttempt(
        label = "thinking=disabled+effort=low",
        reasoningOff = true,
        params = mapOf("thinking" to mapOf("type" to "disabled"), "output_config" to mapOf("effort" to "low")),
        knobs = setOf("thinking", "output_config"),
    )
    private val ANTHROPIC_BETWEEN_TOOLS_LOW = AiAttempt(
        label = "thinking=between_tools+effort=low",
        reasoningOff = false,
        params = mapOf("thinking" to mapOf("type" to "between_tools"), "output_config" to mapOf("effort" to "low")),
        knobs = setOf("thinking", "output_config"),
    )
    private val ANTHROPIC_LOW = AiAttempt(
        label = "effort=low",
        reasoningOff = false,
        params = mapOf("output_config" to mapOf("effort" to "low")),
        knobs = setOf("output_config"),
    )
    private val ANTHROPIC_QUIET = AiAttempt("plain", reasoningOff = true)
    private val ANTHROPIC_MODEL_DEFAULT = AiAttempt("thinking=default", reasoningOff = false)

    private const val ANTHROPIC_FAMILY_PATTERN = "(?:^|[./])claude-([a-z]+)-(\\d+)(?:-(\\d{1,2}))?(?=$|[-@:])"
    private val anthropicModelName = Regex(ANTHROPIC_FAMILY_PATTERN)

    private data class AnthropicFamily(val quiet: List<AiAttempt>, val theme: List<AiAttempt>, val alwaysThinks: Boolean = false)

    private val anthropicFamilies: Map<String, AnthropicFamily> = buildMap {
        listOf("haiku-5-5", "opus-5", "sonnet-5").forEach {
            put(it, AnthropicFamily(listOf(ANTHROPIC_DISABLED_LOW), listOf(ANTHROPIC_LOW)))
        }
        put("sonnet-5-5", AnthropicFamily(listOf(ANTHROPIC_BETWEEN_TOOLS_LOW), listOf(ANTHROPIC_LOW)))
        listOf("opus-5-5", "fable-5-1", "fable-5", "mythos-5-1", "mythos-5").forEach {
            put(it, AnthropicFamily(listOf(ANTHROPIC_LOW), listOf(ANTHROPIC_LOW), alwaysThinks = true))
        }
        listOf(
            "opus-4-8", "opus-4-7", "opus-4-6", "sonnet-4-6", "opus-4-5", "sonnet-4-5", "haiku-4-5",
            "opus-4-1", "opus-4-0", "sonnet-4-0", "opus-4", "sonnet-4",
        ).forEach {
            put(it, AnthropicFamily(listOf(ANTHROPIC_QUIET), listOf(ANTHROPIC_QUIET)))
        }
    }

    private val anthropicUnknown = AnthropicFamily(
        quiet = listOf(ANTHROPIC_DISABLED_LOW, ANTHROPIC_LOW, ANTHROPIC_MODEL_DEFAULT),
        theme = listOf(ANTHROPIC_LOW, ANTHROPIC_MODEL_DEFAULT),
    )

    private fun anthropicFamilyOf(model: String): AnthropicFamily? {
        val match = anthropicModelName.find(model.trim().lowercase()) ?: return null
        val family = match.groupValues[1]
        val major = match.groupValues[2]
        val minor = match.groupValues[3]
        val key = if (minor.isEmpty()) "$family-$major" else "$family-$major-$minor"
        return anthropicFamilies[key]
    }

    private fun anthropicAttempts(task: AiTask, model: String): List<AiAttempt> {
        val family = anthropicFamilyOf(model) ?: anthropicUnknown
        return if (task == AiTask.THEME) family.theme else family.quiet
    }

    private val anthropicCatalogue = AiModelCatalogue(
        query = mapOf("limit" to "1000"),
        rows = { json -> (json["data"] as? List<*>)?.mapNotNull { asMapOrNull(it) } },
        id = { row -> (row["id"] as? String) },
        name = { row -> row["display_name"] as? String },
        keep = { _, _ -> true },
        next = { json, rows, _ ->
            if (json["has_more"] == true) {
                val value = (json["last_id"] as? String) ?: (rows.lastOrNull()?.get("id") as? String)
                value?.takeIf { it.isNotEmpty() }?.let { AiModelNextPage("after_id", it) }
            } else null
        },
    )

    private val anthropicAdapter = AiAdapter(
        id = "anthropic",
        label = "Anthropic",
        protocol = AiProtocol.ANTHROPIC,
        hosts = listOf("api.anthropic.com"),
        endpoints = listOf(AiEndpoint("default", "https://api.anthropic.com/v1")),
        defaultModel = null,
        recommendedModel = "claude-haiku-5-5",
        temperature = null,
        stream = false,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = ::anthropicAttempts,
        rejectedParameter = AiParameterRejection::rejectsAnthropic,
        models = anthropicCatalogue,
        retired = listOf(
            Regex("^claude-3"),
            Regex("^claude-(?:opus|sonnet)-4-(?:0|1)(?:$|-)"),
            Regex("^claude-(?:opus|sonnet)-4-\\d{8}"),
            Regex("^claude-sonnet-4-5"),
        ).map { AiRetiredRule(it, "claude-haiku-5-5") },
        alwaysThinksFn = { model -> anthropicFamilyOf(model)?.alwaysThinks == true },
    )

    // =====================================================================================
    // DeepSeek
    // =====================================================================================

    private val deepSeekAttempts = listOf(
        AiAttempt(
            label = "thinking=disabled+reasoning_effort=none",
            reasoningOff = true,
            params = mapOf("thinking" to mapOf("type" to "disabled"), "reasoning_effort" to "none"),
            knobs = setOf("reasoning_effort", "thinking"),
        ),
        AiAttempt(
            label = "thinking=disabled",
            reasoningOff = true,
            params = mapOf("thinking" to mapOf("type" to "disabled")),
            knobs = setOf("thinking"),
        ),
        PLAIN,
    )

    private val deepSeekAdapter = AiAdapter(
        id = "deepseek",
        label = "DeepSeek",
        protocol = AiProtocol.OPENAI,
        hosts = listOf("api.deepseek.com"),
        hostSuffixes = listOf(".deepseek.com"),
        endpoints = listOf(AiEndpoint("default", "https://api.deepseek.com")),
        defaultModel = "deepseek-flash",
        recommendedModel = "deepseek-flash",
        temperature = AiTemperatureRange(0.0, 2.0),
        stream = true,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = { _, _ -> deepSeekAttempts },
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        models = compatibleCatalogue(
            id = { row -> (row["id"] as? String) },
            name = { row -> row["name"] as? String },
        ),
        retired = listOf(
            Regex("^deepseek-chat$"),
            Regex("^deepseek-reasoner$"),
            Regex("^deepseek-v4-flash(?:-|$)"),
        ).map { AiRetiredRule(it, "deepseek-flash") },
    )

    // =====================================================================================
    // Zhipu GLM
    // =====================================================================================

    private val glmAlwaysThinks = Regex("^glm-5\\.3(?:-|$)")
    private val glmEffortSwitch = Regex("^glm-5\\.2$")
    private val glmThinkingSwitch = Regex("^glm-(?:5(?:\\.1)?(?:-|$)|4\\.[567])")
    private val glmNoThinking = Regex("^glm-4(?:-|$)")

    private val GLM_THINKING_OFF = thinking("disabled")
    private val GLM_NOT_THINKING = PLAIN_QUIET

    private fun glmAttempts(task: AiTask, model: String): List<AiAttempt> {
        val name = model.trim().lowercase()
        return when {
            glmAlwaysThinks.containsMatchIn(name) -> listOf(EFFORT_LOW, PLAIN)
            glmEffortSwitch.containsMatchIn(name) -> listOf(EFFORT_NONE, GLM_THINKING_OFF, PLAIN)
            glmThinkingSwitch.containsMatchIn(name) -> listOf(GLM_THINKING_OFF)
            glmNoThinking.containsMatchIn(name) -> listOf(GLM_NOT_THINKING)
            else -> listOf(GLM_THINKING_OFF, EFFORT_LOW, PLAIN)
        }
    }

    private val glmAdapter = AiAdapter(
        id = "glm",
        label = "Zhipu GLM",
        protocol = AiProtocol.OPENAI,
        hosts = listOf("open.bigmodel.cn", "api.z.ai"),
        endpoints = listOf(
            AiEndpoint("cn", "https://open.bigmodel.cn/api/paas/v4"),
            AiEndpoint("global", "https://api.z.ai/api/paas/v4"),
        ),
        defaultModel = "glm-5.2",
        recommendedModel = "glm-5.2",
        suggestedModels = listOf("glm-5.3-flash", "glm-5.3", "glm-5.2", "glm-4.7-flash"),
        temperature = AiTemperatureRange(0.0, 1.0),
        stream = true,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = ::glmAttempts,
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        rejectedParameter = AiParameterRejection::rejectsGlm,
        models = null,
        alwaysThinksFn = { model -> glmAlwaysThinks.containsMatchIn(model) },
    )

    // =====================================================================================
    // Kimi
    // =====================================================================================

    private val kimiSwitchesOff = Regex("^kimi-k2\\.6(?:-|$)")
    private val kimiLevelsOnly = Regex("^kimi-k3(?:-|$)")
    private val kimiAlwaysOn = Regex("^kimi-k2\\.7-code(?:-|$)")
    private val KIMI_THINKING_OFF = thinking("disabled")

    private fun kimiAttempts(task: AiTask, model: String): List<AiAttempt> {
        val name = model.trim().lowercase()
        return when {
            kimiSwitchesOff.containsMatchIn(name) -> listOf(KIMI_THINKING_OFF)
            kimiLevelsOnly.containsMatchIn(name) -> listOf(EFFORT_LOW)
            kimiAlwaysOn.containsMatchIn(name) -> listOf(PLAIN)
            else -> listOf(KIMI_THINKING_OFF, EFFORT_LOW, PLAIN)
        }
    }

    private val kimiAdapter = AiAdapter(
        id = "kimi",
        label = "Kimi",
        protocol = AiProtocol.OPENAI,
        hosts = listOf("api.moonshot.cn", "api.moonshot.ai"),
        endpoints = listOf(
            AiEndpoint("cn", "https://api.moonshot.cn/v1"),
            AiEndpoint("global", "https://api.moonshot.ai/v1"),
        ),
        defaultModel = "kimi-k2.6",
        recommendedModel = "kimi-k2.6",
        temperature = null,
        stream = true,
        tokenField = AiTokenField.MAX_COMPLETION_TOKENS,
        attemptsFor = ::kimiAttempts,
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        models = compatibleCatalogue(
            id = { row -> (row["id"] as? String) },
            name = { _ -> null },
        ),
        retired = listOf(
            Regex("^kimi-k2\\.5(?:-|$)"),
            Regex("^moonshot-v1-"),
            Regex("^kimi-k2-"),
            Regex("^kimi-latest(?:-|$)"),
            Regex("^kimi-thinking-preview$"),
        ).map { AiRetiredRule(it, "kimi-k2.6") },
        alwaysThinksFn = { model ->
            kimiLevelsOnly.containsMatchIn(model) || kimiAlwaysOn.containsMatchIn(model)
        },
    )

    // =====================================================================================
    // Xiaomi MiMo
    // =====================================================================================

    private val MIMO_THINKING_OFF = thinking("disabled")
    private val mimoSwitchesOff = Regex("^mimo-v2\\.6-")

    private fun mimoAttempts(task: AiTask, model: String): List<AiAttempt> =
        if (mimoSwitchesOff.containsMatchIn(model.trim().lowercase())) {
            listOf(MIMO_THINKING_OFF)
        } else {
            listOf(MIMO_THINKING_OFF, PLAIN)
        }

    private val mimoAdapter = AiAdapter(
        id = "mimo",
        label = "Xiaomi MiMo",
        protocol = AiProtocol.OPENAI,
        hostSuffixes = listOf(".xiaomimimo.com"),
        endpoints = listOf(AiEndpoint("default", "https://api.xiaomimimo.com/v1")),
        defaultModel = "mimo-v2.6-flash",
        recommendedModel = "mimo-v2.6-flash",
        temperature = AiTemperatureRange(0.0, 1.5),
        stream = true,
        tokenField = AiTokenField.MAX_COMPLETION_TOKENS,
        attemptsFor = ::mimoAttempts,
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        truncationReasons = setOf("repetition_truncation"),
        models = compatibleCatalogue(
            id = { row -> (row["id"] as? String) },
            name = { _ -> null },
            keep = { _, id -> !Regex("tts|asr|audio", RegexOption.IGNORE_CASE).containsMatchIn(id) },
        ),
        retired = listOf(
            AiRetiredRule(Regex("^mimo-v2(?:\\.5)?-pro(?:$|-\\d)"), "mimo-v2.6-pro"),
            AiRetiredRule(Regex("^(?:mimo-v2\\.5|mimo-v2-omni|mimo-v2-flash)(?:$|-\\d)"), "mimo-v2.6-flash"),
        ),
    )

    // =====================================================================================
    // Alibaba Cloud Qwen
    // =====================================================================================

    private val QWEN_EFFORT_LOW = AiAttempt(
        label = "effort=low",
        reasoningOff = false,
        params = mapOf("reasoning_effort" to "low"),
        knobs = setOf("reasoning_effort"),
    )
    private val QWEN_THINKING_BUDGET = AiAttempt(
        label = "thinking_budget=2048",
        reasoningOff = false,
        params = mapOf("thinking_budget" to 2048),
        knobs = setOf("thinking_budget"),
    )
    private val QWEN_THINKING_OFF = AiAttempt(
        label = "enable_thinking=false",
        reasoningOff = true,
        params = mapOf("enable_thinking" to false),
        knobs = setOf("enable_thinking"),
    )

    private val qwenEffortThinker = Regex("^qwen3\\.8-2\\.4t-a95b(?:$|-)")
    private val qwenBudgetThinkers = setOf("qwen3.7-max-preview", "qwen3.7-max-2026-05-17")
    private val qwenNonThinking = Regex("^qwen-max(?:$|-)")
    private val qwenJsonSchema = Regex("^qwen3\\.[78]-(?:max|plus|flash)")

    private fun qwenAttempts(task: AiTask, model: String): List<AiAttempt> {
        val name = model.trim().lowercase()
        return when {
            qwenEffortThinker.containsMatchIn(name) -> listOf(QWEN_EFFORT_LOW)
            name in qwenBudgetThinkers -> if (task == AiTask.THEME) listOf(PLAIN) else listOf(QWEN_THINKING_BUDGET)
            qwenNonThinking.containsMatchIn(name) -> listOf(PLAIN_QUIET)
            else -> listOf(QWEN_THINKING_OFF, PLAIN)
        }
    }

    private val qwenAdapter = AiAdapter(
        id = "qwen",
        label = "Alibaba Cloud Qwen",
        protocol = AiProtocol.OPENAI,
        hosts = listOf(
            "dashscope.aliyuncs.com",
            "dashscope-intl.aliyuncs.com",
            "dashscope-us.aliyuncs.com",
            "cn-hongkong.dashscope.aliyuncs.com",
        ),
        hostSuffixes = listOf(".maas.aliyuncs.com"),
        endpoints = listOf(
            AiEndpoint("cn", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
            AiEndpoint("singapore", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1"),
            AiEndpoint("us", "https://dashscope-us.aliyuncs.com/compatible-mode/v1"),
            AiEndpoint("hongkong", "https://cn-hongkong.dashscope.aliyuncs.com/compatible-mode/v1"),
        ),
        defaultModel = "qwen3.8-flash",
        recommendedModel = "qwen3.8-flash",
        suggestedModels = listOf("qwen3.8-flash", "qwen3.7-plus", "qwen3.8-max"),
        temperature = AiTemperatureRange(0.0, 1.99),
        stream = true,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = ::qwenAttempts,
        responseFormat = { model, schema, schemaName ->
            val name = model.trim().lowercase()
            if (schema != null && schemaName != null && qwenJsonSchema.containsMatchIn(name)) {
                mapOf(
                    "type" to "json_schema",
                    "json_schema" to mapOf("name" to schemaName, "strict" to true, "schema" to schema),
                )
            } else {
                mapOf("type" to "json_object")
            }
        },
        rejectedParameter = AiParameterRejection::rejectsQwen,
        models = qwenCatalogue(),
        alwaysThinksFn = { model ->
            val name = model.trim().lowercase()
            qwenEffortThinker.containsMatchIn(name) || name in qwenBudgetThinkers
        },
    )

    private fun qwenCatalogue(): AiModelCatalogue = AiModelCatalogue(
        rows = { json ->
            (json["data"] as? List<*>)?.mapNotNull { asMapOrNull(it) }
                ?: ((asMapOrNull(json["output"])?.get("models") as? List<*>)?.mapNotNull { asMapOrNull(it) })
        },
        id = { row -> (row["id"] as? String) ?: (row["model"] as? String) },
        name = { row -> row["name"] as? String },
        keep = { _, _ -> true },
        next = { json, rows, page ->
            val output = asMapOrNull(json["output"])
            val outputModels = output?.get("models") as? List<*>
            if (output != null && outputModels != null) {
                val pageNo = (output["page_no"] as? Number)?.toInt() ?: (page + 1)
                val pageSize = (output["page_size"] as? Number)?.toInt() ?: rows.size
                val total = (output["total"] as? Number)?.toInt() ?: 0
                if (pageSize > 0 && pageNo * pageSize < total) {
                    AiModelNextPage("page_no", (pageNo + 1).toString())
                } else null
            } else {
                compatibleNext(json, rows, page)
            }
        },
    )

    // =====================================================================================
    // Tencent Cloud TokenHub
    // =====================================================================================

    private val tokenHubSwitchesOff = Regex("^(?:hy4-preview|hy3|deepseek.*|glm-5\\.2|glm-5v-turbo|kimi-k2\\.6|kimi-k2\\.5|qwen3\\.5-.+|minimax-m3(?:-\\d.*)?)$")
    private val tokenHubTurnsDown = Regex("^(?:glm-5\\.3.*|kimi-k3(?:-.+)?)$")
    private val tokenHubAlwaysOn = Regex("^(?:kimi-k2\\.7-code.*|minimax-m2\\.7|minimax-m2\\.5)$")
    private val tokenHubTakesTemperature = Regex("^(?:hy|deepseek|qwen|glm)")

    private val TENCONCENT_THINKING_OFF = thinking("disabled")

    private fun tokenHubAttempts(task: AiTask, model: String): List<AiAttempt> {
        val name = model.trim().lowercase()
        return when {
            tokenHubTurnsDown.containsMatchIn(name) -> listOf(EFFORT_LOW)
            tokenHubAlwaysOn.containsMatchIn(name) -> listOf(PLAIN)
            tokenHubSwitchesOff.containsMatchIn(name) -> listOf(TENCONCENT_THINKING_OFF)
            else -> listOf(TENCONCENT_THINKING_OFF, PLAIN)
        }
    }

    private val tencentCloudAdapter = AiAdapter(
        id = "tencentcloud",
        label = "Tencent Cloud TokenHub",
        protocol = AiProtocol.OPENAI,
        hosts = listOf(
            "tokenhub.tencentmaas.com",
            "tokenhub-intl.tencentmaas.com",
            "tokenhub.tencentmaas.cn",
            "tokenhub-intl.tencentmaas.cn",
            "tokenhub.tencentcloudmaas.com",
            "tokenhub-intl.tencentcloudmaas.com",
            "tokenhub-us.tencentcloudmaas.tech",
        ),
        endpoints = listOf(
            AiEndpoint("cn", "https://tokenhub.tencentmaas.com/v1"),
            AiEndpoint("global", "https://tokenhub-intl.tencentcloudmaas.com/v1"),
        ),
        defaultModel = "deepseek-v4-flash",
        recommendedModel = "deepseek-v4-flash",
        temperature = AiTemperatureRange(0.0, 2.0),
        stream = true,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = ::tokenHubAttempts,
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        rejectedParameter = AiParameterRejection::rejectsTokenHub,
        errorHints = mapOf(
            402 to "TokenHub 在模型未为账号开通时返回 402：请在 TokenHub 控制台开通该模型（或开启按量付费）并检查余额",
        ),
        models = compatibleCatalogue(
            id = { row -> (row["id"] as? String) },
            name = { row -> row["name"] as? String },
            keep = { row, _ ->
                val status = row["status"]
                status == null || status == "online"
            },
        ),
        temperaturePerModel = true,
        sendsTemperature = { model, _ -> tokenHubTakesTemperature.containsMatchIn(model.trim().lowercase()) },
        temperatureRangeFor = { model ->
            if (model.trim().lowercase().startsWith("glm")) AiTemperatureRange(0.0, 1.0) else null
        },
        alwaysThinksFn = { model ->
            tokenHubTurnsDown.containsMatchIn(model) || tokenHubAlwaysOn.containsMatchIn(model)
        },
    )

    // =====================================================================================
    // Custom (OpenAI compatible)
    // =====================================================================================

    private val customAdapter = AiAdapter(
        id = "custom",
        label = "Custom (OpenAI compatible)",
        protocol = AiProtocol.OPENAI,
        endpoints = listOf(AiEndpoint("default", "")),
        defaultModel = DEFAULT_OPENAI_MODEL,
        temperature = AiTemperatureRange(0.0, 2.0),
        stream = true,
        tokenField = AiTokenField.MAX_TOKENS,
        attemptsFor = { task, _ ->
            if (task == AiTask.SEGMENTATION) GENERIC_REASONING_LADDER else listOf(PLAIN_QUIET)
        },
        responseFormat = { _, _, _ -> mapOf("type" to "json_object") },
        models = compatibleCatalogue(),
    )

    // ---- 通用模型目录 ----

    private fun compatibleNext(json: Map<String, Any?>, rows: List<Map<String, Any?>>, page: Int): AiModelNextPage? {
        if (json["has_more"] == true) {
            val value = (json["last_id"] as? String) ?: (rows.lastOrNull()?.get("id") as? String)
            return value?.takeIf { it.isNotEmpty() }?.let { AiModelNextPage("after", it) }
        }
        val total = (json["total"] as? Number)?.toDouble()
        if (json["rows"] is List<*> && total != null && (page + 1) * 100 < total) {
            return AiModelNextPage("pageNum", (page + 2).toString())
        }
        return null
    }

    private fun compatibleCatalogue(
        id: (Map<String, Any?>) -> String? = { row -> (row["id"] as? String) ?: (row["modelCode"] as? String) },
        name: (Map<String, Any?>) -> String? = { row ->
            (row["display_name"] as? String) ?: (row["displayName"] as? String) ?: (row["modelName"] as? String)
        },
        keep: (Map<String, Any?>, String) -> Boolean = { _, _ -> true },
    ): AiModelCatalogue = AiModelCatalogue(
        rows = { json ->
            val data = (json["data"] as? List<*>)?.mapNotNull { asMapOrNull(it) }
            data ?: (json["rows"] as? List<*>)?.mapNotNull { asMapOrNull(it) }
        },
        id = id,
        name = name,
        keep = keep,
        next = ::compatibleNext,
    )

    @Suppress("UNCHECKED_CAST")
    private fun asMapOrNull(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    // ---- 适配器表 ----

    /**
     * 与上游一致：按英文显示名排序，custom 永远最后（给「自定义」留固定入口）。
     */
    val adapters: List<AiAdapter> = listOf(
        anthropicAdapter,
        deepSeekAdapter,
        geminiAdapter,
        glmAdapter,
        kimiAdapter,
        mimoAdapter,
        openAiAdapter,
        qwenAdapter,
        tencentCloudAdapter,
        customAdapter,
    )

    private val byId: Map<String, AiAdapter> = adapters.associateBy { it.id }

    fun adapter(id: String?): AiAdapter = byId[id] ?: customAdapter

    fun adapterOrNull(id: String?): AiAdapter? = id?.let { byId[it] }

    /** 表单里的预设条目。 */
    data class Preset(
        val id: String,
        val label: String,
        val protocol: AiProtocol,
        val baseUrl: String,
        val endpoints: List<AiEndpoint>,
        val defaultModel: String?,
        val recommendedModel: String?,
        val suggestedModels: List<String>,
        val listsModels: Boolean,
        val temperature: AiTemperatureRange?,
        val temperaturePerModel: Boolean,
        val stream: Boolean,
    )

    val presets: List<Preset> = adapters.map { adapter ->
        Preset(
            id = adapter.id,
            label = adapter.label,
            protocol = adapter.protocol,
            baseUrl = adapter.baseUrl,
            endpoints = adapter.endpoints,
            defaultModel = adapter.defaultModel,
            recommendedModel = adapter.recommendedModel,
            suggestedModels = adapter.suggestedModels,
            listsModels = adapter.listsModels,
            temperature = adapter.temperature,
            temperaturePerModel = adapter.temperaturePerModel ||
                adapter.sendsTemperature != null || adapter.temperatureRangeFor != null,
            stream = adapter.stream,
        )
    }.sortedWith(compareBy<Preset> { if (it.id == "custom") 1 else 0 }.thenBy { it.label })

    fun preset(id: String?): Preset = presets.firstOrNull { it.id == id } ?: presets.last()

    /**
     * URL 的 host 属于哪个服务商（大小写不敏感，只看 host；空 URL 视为 OpenAI 官方）。
     * 解析不了、或没有服务商认领的 host 归 custom。
     */
    fun inferProviderFromUrl(rawUrl: String): String {
        val text = rawUrl.trim()
        if (text.isEmpty()) return "openai"
        val host = try {
            URI(text).host?.trim()?.trimEnd('.')?.lowercase()
        } catch (_: Exception) {
            null
        } ?: return "custom"
        return adapters.firstOrNull { adapter ->
            adapter.hosts.contains(host) || adapter.hostSuffixes.any { host.endsWith(it) }
        }?.id ?: "custom"
    }
}
