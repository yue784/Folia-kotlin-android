package dev.folia.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * QQ 平台专用的一层 HTTP：**带 Cookie 罐**，且**不自动跟随跳转**。
 *
 * 为什么不能直接用 [HttpJson]：QQ 扫码登录的整条链路都靠 Cookie 传状态
 * （`qrsig` → `p_skey` → `qm_keyst`），而 `HttpURLConnection` 默认会把 `Set-Cookie`
 * 收进它自己的私有罐里、又在跳转时自动带上——调用方既看不到也控制不了。这里把手动
 * 跳转打开（`instanceFollowRedirects = false`），自己收 `Set-Cookie`、自己决定跟不跟，
 * 与上游 `qq-login-qr.js` 的写法一一对应。
 *
 * Cookie 不按域名分桶：上游同样是一个 `cookieMap` 混着用（`qq-login-qr.js:520`），
 * 因为腾讯这几台主机（`ptlogin2` / `graph.qq.com` / `y.qq.com`）就是靠整串来回传的。
 */
internal class QqHttp {

    private val cookies = LinkedHashMap<String, String>()

    fun cookieHeader(): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun cookie(name: String): String? = cookies[name]

    fun putCookie(name: String, value: String) {
        if (name.isNotBlank()) cookies[name] = value
    }

    fun removeCookie(name: String) {
        cookies.remove(name)
    }

    /** 把响应里的 `Set-Cookie` 收进罐；同名覆盖，空值视为删除。 */
    fun absorb(response: QqResponse) {
        response.setCookies.forEach { raw ->
            val pair = raw.substringBefore(';').trim()
            val index = pair.indexOf('=')
            if (index <= 0) return@forEach
            val name = pair.substring(0, index).trim()
            val value = pair.substring(index + 1).trim()
            if (name.isEmpty()) return@forEach
            if (value.isEmpty()) cookies.remove(name) else cookies[name] = value
        }
    }

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): QqResponse =
        request("GET", url, null, headers)

    suspend fun postForm(
        url: String,
        form: String,
        headers: Map<String, String> = emptyMap(),
    ): QqResponse = request(
        "POST",
        url,
        form.toByteArray(StandardCharsets.UTF_8),
        headers + ("Content-Type" to "application/x-www-form-urlencoded"),
    )

    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): QqResponse = request(
        "POST",
        url,
        body.toByteArray(StandardCharsets.UTF_8),
        headers + ("Content-Type" to "application/json;charset=UTF-8"),
    )

    private suspend fun request(
        method: String,
        url: String,
        body: ByteArray?,
        headers: Map<String, String>,
    ): QqResponse = withContext(Dispatchers.IO) {
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
        } catch (error: Exception) {
            throw OnlineProviderException("QQ 地址不合法 @ ${url.substringBefore('?')}：${error.message}", error)
        }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val fields = connection.headerFields.orEmpty()
            val setCookies = fields.entries
                .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value.orEmpty() }
            val location = fields.entries
                .firstOrNull { it.key != null && it.key.equals("Location", ignoreCase = true) }
                ?.value?.firstOrNull()
            val charset = charsetOf(fields)
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val bytes = try {
                stream?.use { it.readBytes() } ?: ByteArray(0)
            } catch (error: IOException) {
                ByteArray(0)
            }
            QqResponse(
                status = status,
                setCookies = setCookies,
                location = location,
                bytes = bytes,
                charset = charset,
            )
        } catch (error: SocketTimeoutException) {
            throw OnlineProviderException("QQ 请求超时 @ ${url.substringBefore('?')}", error)
        } catch (error: IOException) {
            throw OnlineProviderException("QQ 网络错误 @ ${url.substringBefore('?')}：${error.message}", error)
        } finally {
            connection.disconnect()
        }
    }

    /** `text/html; charset=GBK` 这类头要认，腾讯有几台老 CGI 还在回 GBK。 */
    private fun charsetOf(fields: Map<String?, List<String>?>): Charset {
        val contentType = fields.entries
            .firstOrNull { it.key != null && it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.firstOrNull()
            .orEmpty()
        val name = contentType.substringAfter("charset=", "")
            .substringBefore(';')
            .trim()
            .trim('"')
        if (name.isEmpty()) return StandardCharsets.UTF_8
        return runCatching { Charset.forName(name) }.getOrDefault(StandardCharsets.UTF_8)
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 12_000
    }
}

internal class QqResponse(
    val status: Int,
    val setCookies: List<String>,
    val location: String?,
    val bytes: ByteArray,
    private val charset: Charset = StandardCharsets.UTF_8,
) {
    val text: String by lazy { String(bytes, charset) }

    val isRedirect: Boolean get() = status in 300..399
}

/** 数据层内部异常：由调用方折算成 [dev.folia.domain.model.OnlineProviderError]。 */
internal class OnlineProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Cookie 串的读写：QQ 的字段名有好几套写法，全部认。 */
internal object QqCookie {

    fun parse(header: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        header.split(';').forEach { part ->
            val index = part.indexOf('=')
            if (index <= 0) return@forEach
            val key = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (key.isNotEmpty()) out[key] = value
        }
        return out
    }

    /** 会话里的账号 id：`uin` / `qqmusic_uin` 都是 `o123456` 这种形态，只留数字。 */
    fun uin(header: String): String {
        val obj = parse(header)
        val raw = obj["login_type"]?.toIntOrNull()?.let { type ->
            if (type == 2) obj["wxuin"] ?: obj["uin"] ?: obj["p_uin"] else null
        } ?: obj["uin"] ?: obj["qqmusic_uin"] ?: obj["wxuin"] ?: obj["p_uin"]
        return raw.orEmpty().filter { it.isDigit() }.trimStart('0')
    }

    /** 播放票据：只有它是真正被 vkey 接口认可的 key。 */
    fun playbackKey(header: String): String {
        val obj = parse(header)
        return obj["qm_keyst"] ?: obj["qqmusic_key"] ?: obj["music_key"] ?: obj["wxskey"].orEmpty()
    }

    /** 更宽的一组 key：登录状态 / 资料接口认它。 */
    fun musicKey(header: String): String {
        val obj = parse(header)
        return playbackKey(header).ifBlank {
            obj["p_skey"] ?: obj["skey"] ?: obj["psrf_qqaccess_token"] ?: obj["wxrefresh_token"].orEmpty()
        }
    }

    fun nickname(header: String, uin: String): String {
        val obj = parse(header)
        return obj["ptnick_$uin"]
            ?: obj["ptnick_0$uin"]
            ?: obj["ptnick"]
            ?: obj["nick"]
            ?: obj["nickname"]
            ?: obj["qq_nickname"].orEmpty()
    }

    fun avatar(header: String, uin: String): String? {
        val obj = parse(header)
        obj["ptlogo_$uin"]?.let { return it }
        obj["ptlogo"]?.let { return it }
        if (uin.isBlank()) return null
        return "https://q1.qlogo.cn/g?b=qq&nk=$uin&s=100"
    }

    /**
     * 极简 `g_tk`：用 `skey`/`p_skey` 跑一遍 `hash = hash*33 + char`，取 31 位。
     *
     * 注意初值是 5381 而不是 0——写错不会报错，只会让 `graph.qq.com` 回 403。
     */
    fun gtk(key: String): Long {
        if (key.isBlank()) return 5381L
        var hash = 5381L
        key.forEach { char ->
            hash += (hash shl 5) + char.code
            hash = hash and 0x7FFFFFFF
        }
        return hash and 0x7FFFFFFF
    }

    /** QQ 扫码的 `ptqrtoken`：与 `gtk` 同一套算法，但初值为 0、结果取 31 位。 */
    fun hash33(value: String): Long {
        var hash = 0L
        value.forEach { char ->
            hash += (hash shl 5) + char.code
        }
        return hash and 0x7FFFFFFF
    }
}
