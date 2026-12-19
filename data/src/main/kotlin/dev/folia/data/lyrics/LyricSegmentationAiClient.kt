package dev.folia.data.lyrics

import android.util.Log
import dev.folia.domain.lyrics.segmentation.AiServiceSettings
import dev.folia.domain.lyrics.segmentation.LyricSegmentationPrompt
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 歌词分词 AI 客户端（对应上游 `services/lyricSegmentationAi.ts` + `shared/lyricSegmentationService.mjs` 的
 * OpenAI 兼容路径）。
 *
 * 与上游一致的取舍：
 *  - 正常一首歌一次请求就够（批大小 100 行；上游实测一次比拆批快，拆批只用来兜住超长歌词）；
 *  - 某一批失败只记下来、那几行保持默认分词，不把整首歌扔了；全部批次都没成才抛错；
 *  - 返回的行边界由 [LyricSegmentationPrompt.parseSegmentationResponse] 对齐回原文，
 *    模型顺手规整的空白不会让整行被拒。
 *
 * 与上游不同：只实现 OpenAI 兼容协议（`chat/completions`），请求体只带 `model` 与 `messages`——
 * 不传 temperature / max_tokens / response_format，避免撞上各家对推理模型的参数拒绝；
 * 响应解析比上游更宽容（可跳过代码围栏 / 前后闲话之外的最外层 JSON）。
 */
class LyricSegmentationAiClient(private val settings: SettingsRepository) {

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
        val config = AiServiceSettings.configOf(settings.values.first())
            ?: throw IllegalStateException("尚未配置 AI 服务：请在设置 → 连接 → AI 服务里填写接口地址与 API 密钥")

        val boundaries = ArrayList<List<String>?>(lines.size)
        val failures = ArrayList<String>()
        var appliedCount = 0

        var start = 0
        while (start < lines.size) {
            val end = minOf(start + BATCH_SIZE, lines.size)
            val batch = lines.subList(start, end)
            try {
                val rows = requestBatch(config, batch)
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

    /** 一批歌词一次请求：发 chat/completions，取 choices[0].message.content 里的分词 JSON。 */
    private suspend fun requestBatch(config: AiServiceSettings.Config, lines: List<String>): List<List<String>?> =
        withContext(Dispatchers.IO) {
            val url = AiServiceSettings.normalizeChatCompletionsUrl(config.apiUrl)
            val body = buildRequestBody(config, lines)
            val connection = try {
                URL(url).openConnection() as HttpURLConnection
            } catch (error: Exception) {
                throw IllegalStateException("AI 接口地址不合法：$url")
            }
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                connection.outputStream.use { stream ->
                    stream.write(body.toByteArray(Charsets.UTF_8))
                }

                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    throw IllegalStateException("AI 接口返回 HTTP $status${errorDetailOf(text)}")
                }
                parseResponseContent(text)
            } catch (error: SocketTimeoutException) {
                throw IllegalStateException("AI 接口请求超时")
            } catch (error: IOException) {
                throw IllegalStateException("AI 接口网络错误：${error.message ?: error.javaClass.simpleName}")
            } finally {
                connection.disconnect()
            }
        }

    private fun buildRequestBody(config: AiServiceSettings.Config, lines: List<String>): String {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", LyricSegmentationPrompt.systemPrompt())
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", LyricSegmentationPrompt.buildSourcePrompt(lines))
            })
        }
        return JSONObject().apply {
            put("model", config.model)
            put("messages", messages)
        }.toString()
    }

    /** 从响应正文里取 `choices[0].message` 的内容文本，再解析成分词 JSON 的行数组。 */
    private fun parseResponseContent(raw: String): List<List<String>?> {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            throw IllegalStateException("AI 接口返回的不是 JSON")
        }
        val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        val content = extractContent(message)
            ?: throw IllegalStateException("AI 接口没有返回内容")
        val cleaned = LyricSegmentationPrompt.stripCodeFence(content)
        val rowsJson = parseRowsJson(cleaned)
            ?: throw IllegalStateException("AI 响应不是合法的分词 JSON")
        return jsonRowsToRows(rowsJson)
    }

    /** 上游 `extractContentText`：content 可能是字符串，也可能是带 type=text 的部件数组。 */
    private fun extractContent(message: JSONObject?): String? {
        if (message == null) return null
        val refusal = message.optString("refusal", "")
        if (refusal.isNotBlank()) throw IllegalStateException("AI 拒绝了请求：$refusal")

        val content = message.opt("content")
        return when (content) {
            null -> null
            is String -> content
            is JSONArray -> buildString {
                for (index in 0 until content.length()) {
                    val part = content.optJSONObject(index) ?: continue
                    if (part.optString("type") == "text") append(part.optString("text"))
                }
            }
            else -> null
        }
    }

    /**
     * 解析模型返回的 JSON。顶层可以是 `{"lines": [[...]]}`，也可以是裸的 `[[...]]`。
     *
     * 先按整段解析；失败时再在正文里找最外层的 `{...}` / `[...]` 重试——有些模型会在 JSON 前后
     * 说一两句话（系统提示词虽然要求只回 JSON，但不能指望每家都听）。
     */
    private fun parseRowsJson(text: String): JSONArray? {
        if (text.isEmpty()) return null
        val direct = rowsFromJsonText(text)
        if (direct != null) return direct

        val candidates = listOf(
            text.indexOf('{') to text.lastIndexOf('}'),
            text.indexOf('[') to text.lastIndexOf(']'),
        )
        for ((start, end) in candidates) {
            if (start < 0 || end <= start) continue
            rowsFromJsonText(text.substring(start, end + 1))?.let { return it }
        }
        return null
    }

    private fun rowsFromJsonText(text: String): JSONArray? = try {
        when (val value = JSONTokener(text).nextValue()) {
            is JSONArray -> value
            is JSONObject -> value.optJSONArray("lines")
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    /** JSON 行数组 → `List<List<String>?>`；某行不是数组时用 null 占位（交给 domain 判定）。 */
    private fun jsonRowsToRows(rowsJson: JSONArray): List<List<String>?> {
        val rows = ArrayList<List<String>?>(rowsJson.length())
        for (index in 0 until rowsJson.length()) {
            val row = rowsJson.optJSONArray(index)
            if (row == null) {
                rows += null
                continue
            }
            val boundaries = ArrayList<String>(row.length())
            for (part in 0 until row.length()) {
                val value = row.opt(part)
                boundaries += if (value == null || value == JSONObject.NULL) "" else value.toString()
            }
            rows += boundaries
        }
        return rows
    }

    /** 从错误响应里挖出服务商自己的说明（`{"error":{"message":…}}` / `{"message":…}`），没有就截断原文。 */
    private fun errorDetailOf(raw: String): String {
        val detail = try {
            val json = JSONObject(raw)
            when (val error = json.opt("error")) {
                null -> json.optString("message").takeIf { it.isNotBlank() }
                is String -> error
                is JSONObject -> error.optString("message").takeIf { it.isNotBlank() }
                else -> json.optString("message").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
        val text = (detail ?: raw).trim()
        if (text.isEmpty()) return ""
        return "：" + if (text.length > 200) text.take(200) + "…" else text
    }

    private companion object {
        const val TAG = "LyricSegmentationAi"

        /** 每批行数：正常一首歌一次请求就够（上游 `SEGMENTATION_BATCH_SIZE`）。 */
        const val BATCH_SIZE = 100

        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 120_000
    }
}
