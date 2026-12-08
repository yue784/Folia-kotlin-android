package dev.folia.data.online

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.security.SecureRandom
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.sync.withLock

/**
 * 酷狗设备注册（`POST /risk/v2/r_register_dev`）。
 *
 * 为什么必须做这一步：酷狗的 token 是**和设备绑定**的。用一台没登记过的设备（随机
 * `mid` + 随机 24 位 `dfid`）去扫码，token 能拿到，但之后取流会被判「本次请求需要验证」
 * （`errcode=20028`，响应头带 `ssa-code`）——服务端认为这个 token 不是这台设备用的。
 *
 * 协议（与 KuGouMusicApi 的 `register_dev`、官方 `UpdateDeviceFingerProtocol` 一致）：
 * 1. 随机 6 位会话 key，`md5(key)` 前 16 字符当 AES-128 的 key、后 16 字符当 IV，
 *    把设备指纹 JSON 加密成 Base64 当正文；
 * 2. 同一个 key 用 RSA **PKCS#1 v1.5**（不是裸 RSA）加密成
 *    `{"aes":key,"uid":…,"token":…}`，大写 hex 作为查询参数 `p`；
 * 3. 签名覆盖「全部查询参数 + 正文」，盐与账号接口同一个；
 * 4. 响应整个是 AES 密文，解出来 `status=1` 才算登记成功。
 *
 * 实测：`dfid` 传什么服务端就把什么登记下来并在 `data.dfid` 里回显（`scheme=1`），
 * 并不是由服务端签发新值——所以 `dfid` 必须**先定下来再登记**，而且这条 `dfid`
 * 要一路用到出码、轮询、取流，中途换一个就等于换了台设备。
 */
internal object KugouDeviceRegister {

    private const val ENDPOINT = "https://userservice.kugou.com/risk/v2/r_register_dev"

    /** 注册接口跟取流网关一样只认 Android 客户端 UA。 */
    private const val USER_AGENT = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"

    private val random = SecureRandom()

    /** 登记一次；失败返回 false，调用方不该因此阻断登录，只是取流会退回游客通道。 */
    suspend fun register(
        device: KugouDevice,
        token: String = "",
        userId: String = "",
    ): Boolean {
        val sessionKey = randomSessionKey()
        val body = encryptBody(sessionKey, fingerprint(device))
        val p = KugouSign.rsaPkcs1Hex(
            JSONObject()
                .put("aes", sessionKey)
                .put("uid", userId.filter { it.isDigit() }.toLongOrNull() ?: 0L)
                .put("token", token)
                .toString(),
        )
        if (p.isBlank()) return false

        val clientTime = (System.currentTimeMillis() / 1000).toString()
        val params = linkedMapOf(
            "dfid" to device.dfid,
            "mid" to device.mid,
            "uuid" to "-",
            // 与扫码登录同一套平台常量（标准版），换成别的 appid 服务端会用另一把公钥。
            "appid" to "1005",
            "clientver" to "20489",
            "clienttime" to clientTime,
            "part" to "1",
            "platid" to "1",
            "p" to p,
        )
        val signature = KugouSign.androidSignature(params, body)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            "${it.key.urlEncoded()}=${it.value.urlEncoded()}"
        }

        val raw = try {
            HttpJson.postBytes(
                "$ENDPOINT?$query",
                body,
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "dfid" to device.dfid,
                    "mid" to device.mid,
                    "clienttime" to clientTime,
                    "Cookie" to "dfid=${device.dfid}",
                ),
            )
        } catch (error: Exception) {
            return false
        }
        val json = decryptResponse(sessionKey, raw) ?: return false
        return json.optInt("status", 0) == 1
    }

    /** 设备指纹；字段与官方客户端一致，值取真机信息（比写死一个 Redmi 更像真的）。 */
    private fun fingerprint(device: KugouDevice): JSONObject = JSONObject()
        .put("availableRamSize", 4_983_533_568L)
        .put("availableRomSize", 48_114_719L)
        .put("availableSDSize", 48_114_717L)
        .put("basebandVer", "")
        .put("batteryLevel", 100)
        .put("batteryStatus", 3)
        .put("brand", Build.BRAND.ifBlank { "Xiaomi" })
        .put("buildSerial", "unknown")
        .put("device", Build.DEVICE.ifBlank { "marble" })
        .put("imei", "")
        .put("imsi", "")
        .put("manufacturer", Build.MANUFACTURER.ifBlank { "Xiaomi" })
        .put("uuid", device.dfid)
        .put("accelerometer", false)
        .put("accelerometerValue", "")
        .put("gravity", false)
        .put("gravityValue", "")
        .put("gyroscope", false)
        .put("gyroscopeValue", "")
        .put("light", false)
        .put("lightValue", "")
        .put("magnetic", false)
        .put("magneticValue", "")
        .put("orientation", false)
        .put("orientationValue", "")
        .put("pressure", false)
        .put("pressureValue", "")
        .put("step_counter", false)
        .put("step_counterValue", "")
        .put("temperature", false)
        .put("temperatureValue", "")

    private fun randomSessionKey(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(6) { repeat(6) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun encryptBody(sessionKey: String, fingerprint: JSONObject): String {
        val digest = md5Hex(sessionKey)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(digest.substring(0, 16).toByteArray(StandardCharsets.UTF_8), "AES"),
            IvParameterSpec(digest.substring(16, 32).toByteArray(StandardCharsets.UTF_8)),
        )
        return Base64.getEncoder()
            .encodeToString(cipher.doFinal(fingerprint.toString().toByteArray(StandardCharsets.UTF_8)))
    }

    /**
     * 响应解密。正常是原始密文字节，但经过某些代理/网关时会被包成 Base64 文本，
     * 再不行就当明文 JSON（便于把服务端的错误码原样抛上来）。
     */
    private fun decryptResponse(sessionKey: String, raw: ByteArray): JSONObject? {
        val digest = md5Hex(sessionKey)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(digest.substring(0, 16).toByteArray(StandardCharsets.UTF_8), "AES"),
            IvParameterSpec(digest.substring(16, 32).toByteArray(StandardCharsets.UTF_8)),
        )
        runCatching {
            JSONObject(String(cipher.doFinal(raw), StandardCharsets.UTF_8))
        }.getOrNull()?.let { return it }

        val text = String(raw, StandardCharsets.UTF_8).trim()
        runCatching {
            JSONObject(String(cipher.doFinal(Base64.getDecoder().decode(text)), StandardCharsets.UTF_8))
        }.getOrNull()?.let { return it }

        return runCatching { JSONObject(text) }.getOrNull()
    }
}

/**
 * 记录「这台设备登记过没有」。
 *
 * 标记和 `dfid` 一起存：`dfid` 换了（清了数据、换了设备）就必须重新登记，
 * 否则会拿着旧标记去用一个没登记过的 `dfid`，取流继续 20028。
 */
class KugouDeviceRegistry(
    context: Context,
    private val device: KugouDeviceIdentity,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** 串行化登记；用 Mutex 而不是 synchronized——里面要发网络请求，不能占着锁阻塞线程。 */
    private val mutex = kotlinx.coroutines.sync.Mutex()

    /**
     * 确保当前设备已登记。并发调用会串行执行——扫码页和取流几乎同时触发时，
     * 不该打出两次注册请求（第二次会让服务端看到同一设备短时间内重复注册）。
     */
    suspend fun ensureRegistered(token: String = "", userId: String = ""): Boolean =
        mutex.withLock {
            val identity = device.current()
            if (prefs.getBoolean(KEY_REGISTERED, false) && prefs.getString(KEY_DFID, null) == identity.dfid) {
                return@withLock true
            }
            mark(identity, KugouDeviceRegister.register(identity, token, userId))
        }

    /** 取流被要求二次验证后调用：强制重登记一次（可能是服务端把设备记录清了）。 */
    suspend fun forceRegister(token: String, userId: String): Boolean = mutex.withLock {
        val identity = device.current()
        mark(identity, KugouDeviceRegister.register(identity, token, userId))
    }

    private fun mark(identity: KugouDevice, ok: Boolean): Boolean {
        if (ok) {
            prefs.edit()
                .putBoolean(KEY_REGISTERED, true)
                .putString(KEY_DFID, identity.dfid)
                .apply()
        }
        return ok
    }

    private companion object {
        const val PREFS = "kugou_device"
        const val KEY_REGISTERED = "registered"
        const val KEY_DFID = "registered_dfid"
    }
}
