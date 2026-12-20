package dev.folia.data.lyrics

import android.util.Log
import dev.folia.data.ai.AiServiceClient
import dev.folia.domain.lyrics.segmentation.AiServiceSettings
import dev.folia.domain.lyrics.segmentation.LyricSegmentationPrompt
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * 歌词分词 AI 客户端：批量编排与结果对齐。
 *
 * 协议（OpenAI 兼容 / Gemini / Anthropic、尝试阶梯、推理预算、结构化输出）统一收在
 * [AiServiceClient]；这里只保留与分词业务有关的三件事：
 *  - 一首歌一般一次请求就够（批大小 100，超长歌词再拆批）；
 *  - 某一批失败只记下来、那几行保持默认分词，全部失败才抛错；
 *  - 返回的行边界由 [LyricSegmentationPrompt.parseSegmentationResponse] 对齐回原文。
 */
class LyricSegmentationAiClient(
    private val settings: SettingsRepository,
    private val ai: AiServiceClient,
) {

    data class Result(
        /** 与输入行一一对应的边界；某行模型答错时为 null（该行保持默认分词）。 */
        val boundaries: List<List<String>?>,
        /** 成功拿到边界的行数。 */
        val appliedCount: Int,
        /** 每个失败批次一条自己的错误信息；全部成功时为空。 */
        val failures: List<String>,
    )

    /**
     * 用设置里的 AI 连接给这些歌词行分词。
     *
     * @throws IllegalStateException 未配置 AI 服务，或所有批次都失败。
     */
    suspend fun segment(lines: List<String>): Result {
        if (lines.isEmpty()) throw IllegalArgumentException("No lyric lines to segment")
        val config = AiServiceSettings.connectionOf(settings.values.first())
            ?: throw IllegalStateException("尚未配置 AI 服务：请在设置 → 连接 → AI 服务里填写接口地址与 API 密钥")

        val boundaries = ArrayList<List<String>?>(lines.size)
        val failures = ArrayList<String>()
        var appliedCount = 0

        var start = 0
        while (start < lines.size) {
            val end = minOf(start + BATCH_SIZE, lines.size)
            val batch = lines.subList(start, end)
            try {
                val rows = ai.segmentLines(config, batch)
                val parsed = LyricSegmentationPrompt.parseSegmentationResponse(rows, batch)
                if (parsed.rejections.isNotEmpty()) {
                    Log.w(TAG, "${parsed.rejections.size}/${batch.size} lines rejected; first: ${parsed.rejections.first()}")
                }
                parsed.boundaries.forEach { row ->
                    if (row != null) appliedCount += 1
                    boundaries += row
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += error.message ?: error.javaClass.simpleName
                repeat(batch.size) { boundaries += null }
            }
            start = end
        }

        if (appliedCount == 0) {
            throw IllegalStateException(failures.firstOrNull() ?: "Failed to segment lyrics")
        }
        return Result(boundaries = boundaries, appliedCount = appliedCount, failures = failures)
    }

    private companion object {
        const val TAG = "LyricSegmentationAi"
        const val BATCH_SIZE = 100
    }
}
