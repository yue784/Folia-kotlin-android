package dev.folia.domain.lyrics.segmentation

import java.net.URI

/**
 * AI 服务的连接配置（对应上游 `electronSettings` 里的 AI 连接最小子集：接口地址 / 密钥 / 模型）。
 *
 * 键名沿用本仓库设置键的 snake_case 约定，值存在通用设置（`SettingsRepository`）里。
 * 上游默认走 OpenAI 兼容协议（OpenAI / DeepSeek / 通义千问 / OpenRouter / Ollama 都认）；
 * 本端只实现这一条协议，与上游 `adapter.protocol === 'openai'` 的路径一致。
 */
object AiServiceSettings {
    const val API_URL = "ai_api_url"
    const val API_KEY = "ai_api_key"
    const val API_MODEL = "ai_api_model"

    /** 缺省地址：OpenAI 官方的 chat/completions。同上游 `openaiAdapter.endpoints[0].baseUrl` + 路径。 */
    const val DEFAULT_API_URL = "https://api.openai.com/v1/chat/completions"

    /** 缺省模型：同上游 `DEFAULT_OPENAI_MODEL`。 */
    const val DEFAULT_MODEL = "gpt-5.6-luna"

    data class Config(
        val apiUrl: String,
        val apiKey: String,
        val model: String,
    )

    /** 从设置表里解析连接；没填密钥视为未配置，返回 null。 */
    fun configOf(values: Map<String, String>): Config? {
        val key = values[API_KEY].orEmpty().trim()
        if (key.isEmpty()) return null
        val url = values[API_URL].orEmpty().trim().ifEmpty { DEFAULT_API_URL }
        val model = values[API_MODEL].orEmpty().trim().ifEmpty { DEFAULT_MODEL }
        return Config(apiUrl = url, apiKey = key, model = model)
    }

    /**
     * 上游 `normalizeOpenAIChatCompletionsUrl` 的移植：把用户填的地址补成完整的 chat/completions 地址。
     *
     *  - 空串 → 官方缺省地址；
     *  - 只有域名（没有 path）→ 补 `/v1/chat/completions`；
     *  - path 以 `/v1`、`/v2` 等版本段结尾 → 追 `/chat/completions`；
     *  - 其余（已经填全的路径、带前缀的网关地址）原样使用。
     * 解析失败时退回原串去尾斜杠，交给请求层报错。
     */
    fun normalizeChatCompletionsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return DEFAULT_API_URL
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

    private val VERSION_TAIL = Regex("/v\\d+$")
}
