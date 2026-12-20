package dev.folia.domain.repository

import dev.folia.domain.ai.AiConnectionConfig
import dev.folia.domain.model.DualTheme

/** AI 调用失败的归类：界面按它决定提示方式（都不做静默吞掉）。 */
enum class AiErrorKind(val id: String) {
    CONFIG("config"),
    INVALID("invalid"),
    AUTH("auth"),
    HTTP("http"),
    TIMEOUT("timeout"),
    NETWORK("network"),
    EMPTY("empty"),
}

data class AiConnectionTestResult(
    val ok: Boolean,
    val status: Int? = null,
    val durationMs: Long = 0L,
    val model: String? = null,
    val text: String? = null,
    /** 空响应的原因：reasoning（思考吃光预算）或 empty。 */
    val emptyReason: String? = null,
    val error: String? = null,
    val errorKind: AiErrorKind? = null,
)

data class AiModelInfo(val id: String, val name: String)

data class AiModelListResult(
    val ok: Boolean,
    val models: List<AiModelInfo>? = null,
    val suggestedModels: List<String> = emptyList(),
    val error: String? = null,
    val errorKind: AiErrorKind? = null,
)

sealed interface AiThemeOutcome {
    data class Success(val dualTheme: DualTheme, val model: String? = null) : AiThemeOutcome
    data class Failure(val message: String, val kind: AiErrorKind) : AiThemeOutcome
}

/**
 * AI 服务的领域契约：连接测试、模型发现、主题生成、歌词分词。
 * 上层只认这一份接口；协议细节（OpenAI 兼容 / Gemini / Anthropic、尝试阶梯、预算）全在实现里。
 */
interface AiServiceRepository {
    suspend fun testConnection(config: AiConnectionConfig): AiConnectionTestResult

    suspend fun listModels(config: AiConnectionConfig): AiModelListResult

    suspend fun generateTheme(
        config: AiConnectionConfig,
        sourceText: String,
        isPureMusic: Boolean,
        songTitle: String?,
    ): AiThemeOutcome

    /**
     * 一次请求完成一批歌词行的分词，返回与 [lines] 一一对应的边界（某行模型答错为 null）。
     * @throws IllegalStateException 请求失败或响应不是合法分词 JSON。
     */
    suspend fun segmentLines(config: AiConnectionConfig, lines: List<String>): List<List<String>?>
}
