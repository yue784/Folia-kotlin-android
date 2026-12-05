package dev.folia.data.online

import android.content.Context
import org.json.JSONObject
import java.math.BigInteger
import java.security.SecureRandom
import java.util.UUID

/**
 * 一次登录态在取流时需要的全部凭证（`kugou.js` 的 cookie 关键字段）。
 *
 * 单独摘出来而不是直接传 [dev.folia.domain.model.OnlineAuthSession]：
 * 取流只看这几项，`nickname`/`avatar` 那些属于界面，不该跟着进请求层。
 *
 * [webToken] 是扫码登录拿到的网页 token（换 appToken 的原料）；
 * [appToken] 是概念版登录 `/v5/login_by_token` 换到的安卓 token（取流真正用的那个）。
 * 两者不能混：用网页 token 直接请求 `/v5/url` 会回 `20028 本次请求需要验证`。
 */
internal data class KugouLogin(
    val userId: String,
    val webToken: String,
    val appToken: String? = null,
    val vipToken: String? = null,
    val vipType: Int = 0,
    /** 网页 cookie 里的 t1（换 token 时要用，见 `refreshKGLoginByToken`）。 */
    val webT1: String? = null,
)

/**
 * 概念版设备身份（`kugou.js:244-260` `buildKGLiteDeviceIdentity`）。
 *
 * 上游把酷狗平台定位成 `lite`（概念版）：`KG_PLATFORM = 'lite'`、
 * `KG_LITE_APPID = 3116`、`KG_LITE_CLIENTVER = 11440`。设备身份是**六元组**，
 * 不是普通版那种 32 位 hex mid：
 *  - [guid]：32 位大写 hex（UUID 去横线）；
 *  - [mid]：`BigInt("0x" + md5(guid)).toString(10)` —— **十进制大整数**；
 *  - [dev]：10 位 hex；
 *  - [mac]：6 段 2 位 hex 冒号分隔；
 *  - [webgl]：16 位 hex 转十进制大整数；
 *  - [platform]：固定 `lite`。
 *
 * 这些字段会以 `KUGOU_API_*` 的形式塞进 cookie（`buildKGDeviceCookiePatch`），
 * 概念版登录的 t2 也用 guid/mac/dev 拼明文。缺一个，服务端就当你是陌生设备，
 * 轻则不给会员地址，重则「本次请求需要验证」。
 *
 * [dfid] 仍是独立设备指纹（24 位小写字母数字），作用与平台无关。
 */
data class KugouDevice(
    val mid: String,
    val dfid: String,
    val platform: String = "lite",
    val guid: String = "",
    val dev: String = "",
    val mac: String = "",
    val webgl: String = "",
) {
    /** 概念版登录 t2 的 guid/dev/mac（`kugou.js:597-601`）。 */
    fun hasConceptIdentity(): Boolean = guid.isNotBlank() && dev.isNotBlank() && mac.isNotBlank()
}

/** 设备身份的取用方式；[PersistentKugouDevice] 落盘，[InMemoryKugouDevice] 只活在进程里。 */
interface KugouDeviceIdentity {
    suspend fun current(): KugouDevice
}

/**
 * 落盘的设备身份。
 *
 * 用 SharedPreferences 而不是 DataStore：这里只有几条短字符串、读发生在发请求之前，
 * 而且需要一个**同步可得**的初值——DataStore 首次读要先等 IO，扫码时多一层等待没有意义。
 */
class PersistentKugouDevice(private val context: Context) : KugouDeviceIdentity {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override suspend fun current(): KugouDevice = synchronized(this) {
        read()?.takeIf { it.hasConceptIdentity() }?.let { return it }
        // 旧版本只存了 mid/dfid 两台设备，字段不全时重建：概念版登录必须六元组齐全。
        val device = buildConceptDevice()
        prefs.edit()
            .putString(KEY_MID, device.mid)
            .putString(KEY_DFID, device.dfid)
            .putString(KEY_GUID, device.guid)
            .putString(KEY_DEV, device.dev)
            .putString(KEY_MAC, device.mac)
            .putString(KEY_WEBGL, device.webgl)
            .putString(KEY_PLATFORM, device.platform)
            .apply()
        device
    }

    private fun read(): KugouDevice? {
        val mid = prefs.getString(KEY_MID, null) ?: return null
        val dfid = prefs.getString(KEY_DFID, null) ?: return null
        return KugouDevice(
            mid = mid,
            dfid = dfid,
            platform = prefs.getString(KEY_PLATFORM, "lite") ?: "lite",
            guid = prefs.getString(KEY_GUID, "").orEmpty(),
            dev = prefs.getString(KEY_DEV, "").orEmpty(),
            mac = prefs.getString(KEY_MAC, "").orEmpty(),
            webgl = prefs.getString(KEY_WEBGL, "").orEmpty(),
        )
    }

    private companion object {
        const val PREFS = "kugou_device"
        const val KEY_MID = "mid"
        const val KEY_DFID = "dfid"
        const val KEY_GUID = "guid"
        const val KEY_DEV = "dev"
        const val KEY_MAC = "mac"
        const val KEY_WEBGL = "webgl"
        const val KEY_PLATFORM = "platform"
    }
}

/** 进程内设备身份（测试与未接入 Context 时）。 */
class InMemoryKugouDevice : KugouDeviceIdentity {
    private var cached: KugouDevice? = null
    override suspend fun current(): KugouDevice = cached ?: buildConceptDevice().also { cached = it }
}

/** `buildKGLiteDeviceIdentity`：概念版六元组。 */
private fun buildConceptDevice(): KugouDevice {
    // crypto.randomUUID().replace(/-/g, '').toUpperCase()
    val guid = UUID.randomUUID().toString().replace("-", "").uppercase()
    // BigInt("0x" + md5(guid)).toString(10)
    val mid = BigInteger(md5Hex(guid), 16).toString(10)
    // Array.from({ length: 6 }, () => kgRandomHex(2)).join(':')
    val mac = (1..6).joinToString(":") { randomKgHex(2) }
    // BigInt("0x" + kgRandomHex(16)).toString(10)
    val webgl = BigInteger(randomKgHex(16), 16).toString(10)
    return KugouDevice(
        mid = mid,
        dfid = randomKgString(24),
        platform = "lite",
        guid = guid,
        dev = randomKgHex(10),
        mac = mac,
        webgl = webgl,
    )
}

/** `kgRandomHex`：大写十六进制字符。 */
private fun randomKgHex(length: Int): String {
    val alphabet = "0123456789ABCDEF"
    val random = SecureRandom()
    return buildString(length) { repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) } }
}

/** `kgRandomString`：小写字母 + 数字。 */
private fun randomKgString(length: Int): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    val random = SecureRandom()
    return buildString(length) { repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) } }
}

/** 把会话 JSON 里的 `vip_token` / `vip_type` 读出来；没有就当非会员。 */
internal fun JSONObject.vipFieldsOf(): Pair<String?, Int> {
    val token = firstNonBlankOf("vip_token", "vipToken")
    val type = optInt("vip_type", 0).takeIf { it > 0 }
        ?: optInt("vipType", 0).takeIf { it > 0 }
        ?: 0
    return token to type
}

/** 多候选字段取第一个非空白值（酷狗同一个含义常有两三种拼写）。 */
internal fun JSONObject.firstNonBlankOf(vararg keys: String): String? {
    keys.forEach { key ->
        val value = optString(key, "").trim()
        if (value.isNotEmpty() && !value.equals("null", true)) return value
    }
    return null
}
