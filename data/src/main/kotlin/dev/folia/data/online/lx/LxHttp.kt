package dev.folia.data.online.lx

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 音源脚本的 HTTP 出口（`lx.request` 的原生实现）。
 *
 * 与内置平台不同，这里**不能**做任何主机白名单：音源的第一步通常是去它自己的服务器
 * 换地址，那些域名千奇百怪。拦一个，用户看到的就是「这个音源一装就报错」。
 *
 * 返回值是一个 JSON 字符串：`{statusCode, headers, raw}` 或 `{error}`。
 * 解析成对象 / 判断 `resp.body.code` 都在 JS 侧做——那是脚本的约定，不该在 Kotlin 里猜。
 */
internal object LxHttp {

    fun execute(url: String, optionsJson: String): String {
        val options = runCatching { JSONObject(optionsJson) }.getOrDefault(JSONObject())
        val method = options.optString("method", "GET").ifBlank { "GET" }.uppercase()
        val declaredTimeout = options.optInt("timeout", 0)
        val timeout = if (declaredTimeout > 0) declaredTimeout.coerceIn(3_000, 30_000) else 20_000

        var body: ByteArray? = null
        var bodyType: String? = null
        options.optJSONObject("form")?.let { form ->
            body = form.keys().asSequence()
                .joinToString("&") { key ->
                    "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(form.optString(key), "UTF-8")}"
                }
                .toByteArray(Charsets.UTF_8)
            bodyType = "application/x-www-form-urlencoded"
        }
        if (body == null) {
            when (val raw = options.opt("body")) {
                is String -> body = raw.toByteArray(Charsets.UTF_8)
                is JSONObject -> {
                    body = raw.toString().toByteArray(Charsets.UTF_8)
                    bodyType = "application/json"
                }
                else -> Unit
            }
        }

        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = timeout
                instanceFollowRedirects = true
                options.optJSONObject("headers")?.let { extra ->
                    extra.keys().asSequence().forEach { key ->
                        if (key.isNotBlank()) setRequestProperty(key.trim(), extra.optString(key))
                    }
                }
                if (body != null && method != "GET") {
                    doOutput = true
                    if (bodyType != null && getRequestProperty("Content-Type") == null) {
                        setRequestProperty("Content-Type", bodyType)
                    }
                }
            }
        } catch (error: Exception) {
            return errorPayload("地址不合法：${error.message}")
        }

        return try {
            if (body != null && method != "GET") {
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = runCatching { stream?.readBytes() }.getOrNull() ?: ByteArray(0)
            val text = String(bytes, Charsets.UTF_8)
            val headers = JSONObject()
            connection.headerFields.forEach { (key, values) ->
                if (key != null && values != null) headers.put(key, values.joinToString(", "))
            }
            JSONObject()
                .put("statusCode", status)
                .put("headers", headers)
                .put("raw", text)
                .toString()
        } catch (error: Exception) {
            errorPayload(error.message ?: "网络错误")
        } finally {
            connection.disconnect()
        }
    }

    private fun errorPayload(message: String): String =
        JSONObject().put("error", message).toString()

}
