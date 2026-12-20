package dev.folia.data.ai

import dev.folia.domain.repository.AiErrorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.atomic.AtomicBoolean

/** 带归类的网络错误：上层按 [kind] 决定是否降级尝试、以及给用户什么提示。 */
internal class AiHttpException(
    val kind: AiErrorKind,
    message: String,
    val status: Int? = null,
    val body: String? = null,
    val emptyReason: String? = null,
) : Exception(message)

internal data class AiHttpResponse(
    val status: Int,
    val body: String,
    val contentType: String,
)

/**
 * AI 请求专用 HTTP 传输：可配置的总超时、错误分类、不把密钥写进错误文案。
 *
 * 三条关键约束：
 *  1. **请求体交给平台分帧**：AI 请求体是几 KB 的 JSON，走默认缓冲模式由 HttpURLConnection
 *     自动补 `Content-Length`（与其它正常联网模块同一路径）。绝不能手写 `Content-Length`
 *     头——手写头与平台自动分帧冲突时服务端等不满声明长度，表现就是「每个请求都超时」。
 *  2. **总超时**：上游用 `AbortSignal.timeout` 约束整次请求；HttpURLConnection 的
 *     `readTimeout` 只是单次读等待时间，流式 keep-alive / 逐字输出会不断重置它。这里用
 *     一个看门狗在截止时间 `disconnect()`，保证请求不会无限挂着。
 *  3. **流式提前结束**：OpenAI 兼容 SSE 在收到 `[DONE]` 后就可以结束读取；某些网关发完
 *     `[DONE]` 仍保持 chunked 连接不关，等 EOF 会一直等到超时。这里逐行读取，读完终止帧立即返回。
 */
internal object AiHttp {

    const val MAX_ERROR_BODY_BYTES = 16 * 1024

    suspend fun get(
        url: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
        followRedirects: Boolean = true,
        maxBodyBytes: Int = 0,
    ): AiHttpResponse = withContext(Dispatchers.IO) {
        request(
            method = "GET",
            url = url,
            headers = headers,
            body = null,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            stream = false,
            followRedirects = followRedirects,
            maxBodyBytes = maxBodyBytes,
        )
    }

    suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 120_000,
        stream: Boolean = false,
        followRedirects: Boolean = true,
    ): AiHttpResponse = withContext(Dispatchers.IO) {
        request(
            method = "POST",
            url = url,
            headers = headers + ("Content-Type" to "application/json; charset=utf-8"),
            body = body,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            stream = stream,
            followRedirects = followRedirects,
            maxBodyBytes = 0,
        )
    }

    private fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        stream: Boolean,
        followRedirects: Boolean,
        maxBodyBytes: Int,
    ): AiHttpResponse {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (error: Exception) {
            throw AiHttpException(AiErrorKind.INVALID, "AI 接口地址不合法：${sanitizeUrl(url)}")
        }
        val timeoutMs = readTimeoutMs.coerceAtLeast(1_000)
        val connectBudgetMs = connectTimeoutMs.coerceAtMost(timeoutMs).coerceAtLeast(1_000)
        val startedAt = System.nanoTime()
        val timedOut = AtomicBoolean(false)
        val completed = AtomicBoolean(false)
        val headersReceived = AtomicBoolean(false)
        val watchdog = Timer("ai-http-timeout", true)
        try {
            watchdog.schedule(
                object : TimerTask() {
                    override fun run() {
                        if (!completed.get()) {
                            timedOut.set(true)
                            runCatching { connection.disconnect() }
                        }
                    }
                },
                timeoutMs.toLong(),
            )
            connection.requestMethod = method
            connection.connectTimeout = connectBudgetMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = followRedirects
            connection.useCaches = false
            // 数据是 JSON/SSE 文本：不让平台自动协商 gzip，避免与逐行读取/手写分帧互相干扰。
            var mergedHeaders = headers + mapOf("Accept-Encoding" to "identity")
            if (stream) {
                mergedHeaders = mergedHeaders + mapOf(
                    "Accept" to "text/event-stream",
                    "Cache-Control" to "no-cache",
                )
            }
            mergedHeaders.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                // 默认缓冲模式：由 HttpURLConnection 自己补 Content-Length 并发送。手写
                // Content-Length 在 Android 上会与平台自动分帧冲突，服务端读不满 body 就会
                // 一直挂到超时。JSON 请求体只有几 KB，缓冲开销可以忽略。
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            headersReceived.set(true)
            val contentType = connection.contentType.orEmpty()
            if (!followRedirects && status in 300..399) {
                throw AiHttpException(
                    AiErrorKind.HTTP,
                    "AI 接口返回了重定向（HTTP $status），已按安全策略拒绝跟随",
                    status = status,
                )
            }
            val text = if (status in 200..299) {
                if (stream) {
                    readEventStream(connection, contentType)
                } else {
                    readLimited(connection.inputStream, maxBodyBytes)
                }
            } else {
                runCatching { connection.errorStream?.let { readLimited(it, MAX_ERROR_BODY_BYTES) }.orEmpty() }
                    .getOrDefault("")
            }
            return AiHttpResponse(status = status, body = text, contentType = contentType)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiHttpException) {
            throw error
        } catch (error: SocketTimeoutException) {
            // 还没拿到响应头：说明卡在连接/发送阶段，给更准确的提示。
            if (!timedOut.get() && !headersReceived.get()) {
                throw AiHttpException(
                    AiErrorKind.TIMEOUT,
                    "连接 AI 接口超时（${formatSeconds(connectBudgetMs)}s，${sanitizeUrl(url)}）：请检查网络、代理或接口地址",
                )
            }
            throw timeoutError(timeoutMs, url)
        } catch (error: ConnectException) {
            if (timedOut.get()) throw timeoutError(timeoutMs, url)
            throw AiHttpException(AiErrorKind.NETWORK, "无法连接 AI 接口：${sanitizeUrl(url)}")
        } catch (error: UnknownHostException) {
            throw AiHttpException(AiErrorKind.NETWORK, "无法解析 AI 接口域名：${sanitizeUrl(url)}")
        } catch (error: IOException) {
            if (timedOut.get()) throw timeoutError(timeoutMs, url)
            val reason = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            throw AiHttpException(AiErrorKind.NETWORK, "AI 接口网络错误：$reason")
        } finally {
            completed.set(true)
            watchdog.cancel()
            runCatching { connection.disconnect() }
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): String {
        if (maxBytes <= 0) {
            return input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        input.use { stream ->
            while (true) {
                val read = stream.read(chunk)
                if (read < 0) break
                if (buffer.size() + read > maxBytes) {
                    throw AiHttpException(AiErrorKind.INVALID, "AI 接口响应过大")
                }
                buffer.write(chunk, 0, read)
            }
        }
        return buffer.toString(Charsets.UTF_8.name())
    }

    private fun timeoutError(timeoutMs: Int, url: String): AiHttpException =
        AiHttpException(AiErrorKind.TIMEOUT, "AI 接口请求超时（${formatSeconds(timeoutMs)}s，${sanitizeUrl(url)}）")

    private fun formatSeconds(ms: Int): String =
        if (ms % 1000 == 0) (ms / 1000).toString() else String.format("%.1f", ms / 1000.0)

    /**
     * 逐行读取响应体：
     *  - SSE：读到 `data: [DONE]` 后立即结束；读到带 `finish_reason` 的帧时，若已经有内容、
     *    或帧里带了 usage、或不是 `length` 截断，也立即结束（不等连接关闭）。只有「流式空
     *    回答且 finish_reason=length」时会再多读一小段，等紧随其后的 usage 帧；
     *  - 有些代理忽略 `stream: true` 直接回整段 JSON：花括号平衡后即结束；
     *  - 其余情况读到 EOF。
     */
    private fun readEventStream(connection: HttpURLConnection, contentType: String): String {
        val out = StringBuilder()
        var sawData = false
        var sawStreamSignal = false
        val isSse = contentType.contains("text/event-stream", ignoreCase = true)
        val reader = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8))
        try {
            val foreign = StringBuilder()
            while (true) {
                val line = reader.readLine() ?: break
                out.append(line).append('\n')
                val trimmed = line.trim()
                if (trimmed.startsWith("data:")) {
                    sawData = true
                    val payload = trimmed.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    if (payload.startsWith("{") && payload.endsWith("}")) {
                        val parsed = runCatching { JSONObject(payload) }.getOrNull()
                        if (parsed != null) {
                            val choice = parsed.optJSONArray("choices")?.optJSONObject(0)
                            val delta = choice?.optJSONObject("delta")
                            val piece = delta?.opt("content") as? String
                            val reasoning = delta?.opt("reasoning_content") as? String
                            val refusal = delta?.opt("refusal") as? String
                            if (!piece.isNullOrEmpty()) sawStreamSignal = true
                            // 只输出思考内容 / 拒答的流：同样是已经产出过内容，finish 帧即代表流结束，
                            // 不能等到连接关闭（部分网关发完最后一帧仍保持 chunked 不关）。
                            if (!reasoning.isNullOrEmpty() || !refusal.isNullOrEmpty()) sawStreamSignal = true
                            val finish = choice?.optString("finish_reason").orEmpty()
                            // 流式错误帧也提前结束：让上层解析出错误而不是继续等。
                            if (parsed.has("error") && !parsed.isNull("error")) break
                            // 只有「正常结束且已看到内容」或「帧里带了真正的 usage」才提前断流：
                            // `usage: null` 不是 usage；被截断的 finish（length / repetition_truncation）
                            // 即使有内容也要继续等紧随其后的 usage 帧，才能判断是不是思考吃光了预算。
                            val usagePresent = parsed.has("usage") && !parsed.isNull("usage")
                            val truncated = finish == "length" || finish == "repetition_truncation"
                            if (finish.isNotBlank() && (usagePresent || (sawStreamSignal && !truncated))) break
                        }
                    }
                } else if (trimmed.isNotEmpty() && !trimmed.startsWith(":") && !isSse && !sawData) {
                    // 代理忽略 stream 直接回整段 JSON：只有整段能被解析时才提前结束。
                    // 不能只数花括号——歌词字符串里出现 `{` / `}` 会把计数带偏，导致半截 JSON。
                    foreign.append(trimmed).append('\n')
                    if (foreign.any { it == '{' } && runCatching { JSONObject(foreign.toString()) }.isSuccess) break
                }
            }
        } finally {
            runCatching { reader.close() }
        }
        return out.toString()
    }

    /** 去掉 query（有的服务商允许把 key 放 query）与 userinfo，避免错误回显泄漏密钥。 */
    fun sanitizeUrl(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfter("://").substringAfter('@')
}
