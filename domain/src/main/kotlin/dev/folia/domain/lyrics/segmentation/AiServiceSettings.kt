package dev.folia.domain.lyrics.segmentation

import dev.folia.domain.ai.AiConnectionConfig
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.ai.AiSettingsKeys

/**
 * AI 服务连接配置的兼容门面。
 *
 * 完整模型在 [dev.folia.domain.ai.AiConnectionConfig] / [dev.folia.domain.ai.AiProviderRegistry]；
 * 这里保留旧常量与 [configOf] 形态，供既有调用点（歌词分词等）平滑迁移。
 */
object AiServiceSettings {
    const val API_URL = AiSettingsKeys.API_URL
    const val API_KEY = AiSettingsKeys.API_KEY
    const val API_MODEL = AiSettingsKeys.API_MODEL

    const val DEFAULT_API_URL = "https://api.openai.com/v1/chat/completions"
    const val DEFAULT_MODEL = "gpt-5.6-luna"

    data class Config(
        val apiUrl: String,
        val apiKey: String,
        val model: String,
    )

    /** 旧形态解析：没填密钥视为未配置；地址 / 模型留空时补默认值（兼容旧调用方与测试）。 */
    fun configOf(values: Map<String, String>): Config? =
        connectionOf(values, requireKey = true)?.let { connection ->
            val url = connection.apiUrl.trim().ifEmpty {
                if (connection.protocol == dev.folia.domain.ai.AiProtocol.OPENAI) {
                    normalizeChatCompletionsUrl("")
                } else {
                    connection.adapter.baseUrl
                }
            }
            Config(
                apiUrl = url,
                apiKey = connection.apiKey,
                model = connection.model.ifBlank { DEFAULT_MODEL },
            )
        }

    /** 新形态解析：返回完整连接（协议、预设、温度、流式等）。 */
    fun connectionOf(values: Map<String, String>, requireKey: Boolean = true): AiConnectionConfig? =
        AiConnectionResolver.fromSettings(values, requireKey = requireKey)

    fun normalizeChatCompletionsUrl(raw: String): String = AiConnectionResolver.normalizeChatCompletionsUrl(raw)
}
