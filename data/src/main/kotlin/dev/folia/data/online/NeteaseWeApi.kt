package dev.folia.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 一次 weapi 请求的结果：解析后的 JSON 与服务器下发的 Set-Cookie。 */
internal data class NeteaseResponse(
    val json: JSONObject,
    val setCookies: List<String>,
)

/**
 * 网易云 weapi 加密 + 表单请求（纯 Kotlin，直连 `music.163.com`）。
 *
 * 扫码登录用到的三个接口（取 key、轮询扫码状态、登录后取账户信息）都要走 weapi：
 * 正文先用固定密钥、再用一段随机密钥各做一次 AES-128-CBC，随机密钥本身用 RSA 加密
 * 放进 `encSecKey`。算法与 NeteaseCloudMusicApi 的 `crypto.js` 一致，已用真实网络
 * 核对过返回值：取 key 回 `{code:200, unikey}`，轮询回 `{code:801, message}`。
 *
 * 不用 OkHttp：与同目录 [HttpJson] 保持一致，只用 [HttpURLConnection]，省一个依赖。
 */
internal object NeteaseWeApi {

    private const val BASE = "https://music.163.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    private const val BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    private val IV = "0102030405060708".toByteArray(StandardCharsets.UTF_8)
    private val PRESET_KEY = "0CoJUm6Qyw8W8jud".toByteArray(StandardCharsets.UTF_8)
    private const val RSA_PUB_KEY = "010001"
    private const val RSA_MODULUS =
        "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa" +
            "76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee2" +
            "55932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"

    /** POST 一个 weapi 接口；[cookie] 追加到默认 Cookie 后面。 */
    suspend fun post(path: String, payload: JSONObject, cookie: String = ""): NeteaseResponse =
        withContext(Dispatchers.IO) { postBlocking(path, payload, cookie) }

    private fun postBlocking(path: String, payload: JSONObject, cookie: String): NeteaseResponse {
        val text = payload.toString()
        val secretKey = randomKey()
        val params = aesEncrypt(aesEncrypt(text, PRESET_KEY), secretKey.toByteArray(StandardCharsets.UTF_8))
        val encSecKey = rsaEncrypt(secretKey)
        val body = "params=" + URLEncoder.encode(params, "UTF-8") +
            "&encSecKey=" + URLEncoder.encode(encSecKey, "UTF-8")

        val connection = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Referer", "https://music.163.com/")
            val base = "os=pc; appver=2.9.7; channel=netease;"
            setRequestProperty("Cookie", if (cookie.isBlank()) base else "$base $cookie")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val cookies = connection.headerFields.entries
                .filter { it.key?.equals("Set-Cookie", ignoreCase = true) == true }
                .flatMap { it.value ?: emptyList() }
            val json = try {
                JSONObject(responseText)
            } catch (error: Exception) {
                throw IllegalStateException("网易云返回了非 JSON（HTTP $status）", error)
            }
            return NeteaseResponse(json, cookies)
        } finally {
            connection.disconnect()
        }
    }

    private fun aesEncrypt(text: String, key: ByteArray): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV))
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun rsaEncrypt(text: String): String {
        val reversed = text.reversed()
        val hex = reversed.toByteArray(StandardCharsets.UTF_8)
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val value = BigInteger(hex, 16)
        val encrypted = value.modPow(BigInteger(RSA_PUB_KEY, 16), BigInteger(RSA_MODULUS, 16))
        return encrypted.toString(16).padStart(256, '0')
    }

    private fun randomKey(): String {
        val random = SecureRandom()
        return buildString(16) { repeat(16) { append(BASE62[random.nextInt(BASE62.length)]) } }
    }
}
