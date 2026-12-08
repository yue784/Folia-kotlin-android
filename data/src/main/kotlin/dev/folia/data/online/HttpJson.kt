package dev.folia.data.online

import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 在线平台共用的最小 HTTP 层。
 *
 * 用 [HttpURLConnection] 而不是引入 OkHttp：sonnet 的 Android 原生网关
 * (`android/.../online/MusicGateway.kt:1174` 等) 本身就是这么写的，照搬能让
 * 「Kotlin 侧请求」与「参考实现」逐行对得上，排查时不用做一层 API 换算。
 *
 * **所有请求都切到 [Dispatchers.IO]**：上层调用点（ViewModel 的 `viewModelScope`、
 * Compose 的 `rememberCoroutineScope`）默认都跑在主线程，而 [HttpURLConnection] 是
 * 阻塞 API —— 不切线程会直接抛 `NetworkOnMainThreadException`，它的 `message` 是 null，
 * 界面只能显示成「未知错误」，看不出真正原因。
 *
 * 失败一律转成 [OnlineProviderError]：网络/超时/状态码/解析分开报，
 * 上层才能按 `online-music-omni.md:96` 的规则决定是重试还是提示。
 */
internal object HttpJson {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) { getTextBlocking(url, headers) }

    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val text = getText(url, headers)
        return parse(text, url)
    }

    /**
     * POST 一段 JSON 正文。
     *
     * 部分平台（酷狗的 `get_my_info`）把参数放在正文里而不是 query 上，签名也要覆盖这段正文，
     * 所以调用方传进来的 [body] 必须与它算签名时用的是**同一个字符串**，不能在这里重新序列化。
     */
    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        val text = postTextBlocking(url, body, headers)
        parse(text, url)
    }

    /**
     * POST 一段正文并拿**原始字节**。
     *
     * 酷狗的设备注册把响应体整个做了 AES 加密（不是 JSON），按文本读会得到一堆乱码；
     * 只能用字节收，解密后再解析。
     */
    suspend fun postBytes(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        contentType: String = "application/json;charset=utf-8",
    ): ByteArray = withContext(Dispatchers.IO) {
        val connection = try {
            open(url, headers).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", contentType)
            }
        } catch (error: Exception) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "地址不合法 @ $url：${error.describe()}",
                cause = error,
            )
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw OnlineProviderError(
                    code = if (status == 429) OnlineErrorCode.RATE_LIMITED else OnlineErrorCode.NETWORK,
                    message = "HTTP $status @ ${url.substringBefore('?')}",
                    httpStatus = status,
                )
            }
            connection.inputStream.use { it.readBytes() }
        } catch (error: SocketTimeoutException) {
            throw OnlineProviderError(
                OnlineErrorCode.TIMEOUT,
                "请求超时 @ ${url.substringBefore('?')}",
                cause = error,
            )
        } catch (error: IOException) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "网络错误 @ ${url.substringBefore('?')}：${error.describe()}",
                cause = error,
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun postTextBlocking(url: String, body: String, headers: Map<String, String>): String {
        val connection = try {
            open(url, headers).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        } catch (error: Exception) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "地址不合法 @ $url：${error.describe()}",
                cause = error,
            )
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw OnlineProviderError(
                    code = if (status == 429) OnlineErrorCode.RATE_LIMITED else OnlineErrorCode.NETWORK,
                    message = "HTTP $status @ ${url.substringBefore('?')}",
                    httpStatus = status,
                )
            }
            return connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (error: SocketTimeoutException) {
            throw OnlineProviderError(
                OnlineErrorCode.TIMEOUT,
                "请求超时 @ ${url.substringBefore('?')}",
                cause = error,
            )
        } catch (error: IOException) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "网络错误 @ ${url.substringBefore('?')}：${error.describe()}",
                cause = error,
            )
        } finally {
            connection.disconnect()
        }
    }

    /** 同一台设备上多条请求共用一套头；[headers] 里同名的会覆盖默认值。 */
    private fun getTextBlocking(url: String, headers: Map<String, String>): String {
        val connection = try {
            open(url, headers)
        } catch (error: Exception) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "地址不合法 @ $url：${error.describe()}",
                cause = error,
            )
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw OnlineProviderError(
                    code = if (status == 429) OnlineErrorCode.RATE_LIMITED else OnlineErrorCode.NETWORK,
                    message = "HTTP $status @ ${url.substringBefore('?')}",
                    httpStatus = status,
                )
            }
            return connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (error: SocketTimeoutException) {
            throw OnlineProviderError(
                OnlineErrorCode.TIMEOUT,
                "请求超时 @ ${url.substringBefore('?')}",
                cause = error,
            )
        } catch (error: IOException) {
            throw OnlineProviderError(
                OnlineErrorCode.NETWORK,
                "网络错误 @ ${url.substringBefore('?')}：${error.describe()}",
                cause = error,
            )
        } finally {
            connection.disconnect()
        }
    }

    fun parse(text: String, url: String = ""): JSONObject = try {
        JSONObject(text)
    } catch (error: Exception) {
        throw OnlineProviderError(
            OnlineErrorCode.INVALID_RESPONSE,
            "响应不是合法 JSON @ ${url.substringBefore('?')}",
            cause = error,
        )
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        headers.forEach { (key, value) ->
            // 空值发出去会被服务端当成显式空字段（Cookie 尤其明显），直接不发。
            if (value.isNotEmpty()) connection.setRequestProperty(key, value)
        }
        return connection
    }

    /** 与 `MusicGateway.kt:97` 的 UA 一致：桌面 Chrome，部分平台按它给完整结果。 */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
}

/** 异常自带的说明；`message` 为 null 时（如 `NetworkOnMainThreadException`）退回类名。 */
internal fun Throwable.describe(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

internal fun String.urlEncoded(): String = java.net.URLEncoder.encode(this, "UTF-8")

/**
 * MD5 小写十六进制。
 *
 * 自己查表而不是 `String.format("%02x", byte)`：后者受默认 Locale 与 Byte 装箱符号扩展
 * 的影响，是签名类代码里最容易「在部分设备上算错」的一行。签名错一位，服务端只会回
 * 「需要验证」或 403，排查时看不到任何线索。
 */
internal fun md5Hex(value: String): String = try {
    val digest = java.security.MessageDigest.getInstance("MD5")
    val bytes = digest.digest(value.toByteArray(StandardCharsets.UTF_8))
    buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val unsigned = byte.toInt() and 0xFF
            append(HEX_DIGITS[unsigned ushr 4])
            append(HEX_DIGITS[unsigned and 0x0F])
        }
    }
} catch (error: Exception) {
    ""
}

private const val HEX_DIGITS = "0123456789abcdef"
