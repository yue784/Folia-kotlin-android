package dev.folia.data.online

import android.content.Context
import java.security.SecureRandom

/**
 * 设备身份（`kugou.js:278-292` `getKGDeviceIdentity`）。
 *
 * `mid` 会参与搜索签名与取流参数，**必须是一次生成、长期不变**：每次请求换一个 mid，
 * 服务端会把同一台设备当成一堆陌生设备，轻则不给地址，重则直接「本次请求需要验证」。
 *
 * `dfid` 同理，官方客户端里它是设备指纹，网关按它做频控。
 */
data class KugouDevice(
    val mid: String,
    val dfid: String,
    /**
     * 内部 GUID（32 位 hex）。只在换证（`login_by_token` 的 `t2`）里用得到，
     * 但不该每次请求现生成：它和 `dfid` 一起构成「这台设备」的指纹。
     */
    val guid: String = "",
    /** 设备随机串（10 位 hex），同上。 */
    val dev: String = "",
    /** 网卡地址样式（`AA:BB:…`），同上。 */
    val mac: String = "",
)

/** 设备身份的取用方式；[PersistentKugouDevice] 落盘，[InMemoryKugouDevice] 只活在进程里。 */
interface KugouDeviceIdentity {
    suspend fun current(): KugouDevice
}

/**
 * 落盘的设备身份。
 *
 * 用 SharedPreferences 而不是 DataStore：这里只有两条短字符串、读发生在发请求之前，
 * 而且需要一个**同步可得**的初值——DataStore 首次读要先等 IO，发请求前多一层等待没有意义。
 */
class PersistentKugouDevice(private val context: Context) : KugouDeviceIdentity {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override suspend fun current(): KugouDevice = synchronized(this) {
        val existingMid = prefs.getString(KEY_MID, null)
        val existingDfid = prefs.getString(KEY_DFID, null)
        // 旧版本存的是 32 位十六进制 mid。真机的 mid 是「md5 当大整数」转出来的十进制
        // （38 位左右），十六进制串发给网关会被当成另一类设备；这类旧值顺手迁掉，
        // 连同「已登记」标记一起清掉，让它重新登记一次。
        val legacyMid = existingMid != null && existingMid.length == 32 && existingMid.any { it in 'a'..'f' }
        if (!existingMid.isNullOrBlank() && !existingDfid.isNullOrBlank() && !legacyMid) {
            val guid = prefs.getString(KEY_GUID, null)
            val dev = prefs.getString(KEY_DEV, null)
            val mac = prefs.getString(KEY_MAC, null)
            // 老版本只存了 mid/dfid：补齐换证要用的三个字段，其余保持不变（换 mid 等于换机）。
            if (guid != null && dev != null && mac != null) {
                return KugouDevice(existingMid, existingDfid, guid, dev, mac)
            }
            val patched = KugouDevice(
                mid = existingMid,
                dfid = existingDfid,
                guid = guid ?: randomHex(32),
                dev = dev ?: randomHex(10),
                mac = mac ?: randomMac(),
            )
            prefs.edit()
                .putString(KEY_GUID, patched.guid)
                .putString(KEY_DEV, patched.dev)
                .putString(KEY_MAC, patched.mac)
                .apply()
            return patched
        }
        val device = KugouDevice(
            mid = newMid(),
            dfid = randomKgString(24),
            guid = randomHex(32),
            dev = randomHex(10),
            mac = randomMac(),
        )
        prefs.edit()
            .putString(KEY_MID, device.mid)
            .putString(KEY_DFID, device.dfid)
            .putString(KEY_GUID, device.guid)
            .putString(KEY_DEV, device.dev)
            .putString(KEY_MAC, device.mac)
            .remove("registered")
            .remove("registered_dfid")
            .apply()
        // 换了设备身份，旧 token 就失效了（酷狗把 token 和 dfid 绑在一起）。
        // 留着它只会让搜索/取流报 20017/20028，不如直接清掉让用户重扫一次。
        if (legacyMid) {
            context.getSharedPreferences(ACCOUNT_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
        device
    }

    /**
     * `buildKGMid`：`md5(种子)` 当大整数转十进制。
     *
     * 官方客户端发出去的是 30 多位十进制数，不是一个 32 位 hex 串。两者在签名里都只是
     * 字符串，但网关会按格式判断请求像不像客户端发的，格式不对会加风控分。
     */
    private fun newMid(): String {
        val hex = md5Hex("mineradio_${System.currentTimeMillis()}_${randomKgString(16)}")
        if (hex.isBlank()) return System.currentTimeMillis().toString()
        return java.math.BigInteger(hex, 16).toString()
    }

    private companion object {
        const val PREFS = "kugou_device"
        const val KEY_MID = "mid"
        const val KEY_DFID = "dfid"

        /** 与 [KugouAccountStore] 同一个文件：设备身份变了就把登录态一起清掉。 */
        const val ACCOUNT_PREFS = "kugou_account"

        const val KEY_GUID = "guid"
        const val KEY_DEV = "dev"
        const val KEY_MAC = "mac"
    }
}

/** 定长大写 hex（`kgRandomHex`）。 */
private fun randomHex(length: Int): String {
    val alphabet = "0123456789ABCDEF"
    val random = SecureRandom()
    return buildString(length) { repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) } }
}

/** `AA:BB:CC:DD:EE:FF`。 */
private fun randomMac(): String {
    val random = SecureRandom()
    return (0 until 6).joinToString(":") {
        "%02X".format(random.nextInt(256))
    }
}

/** 进程内设备身份（测试与未接入 Context 时）。 */
class InMemoryKugouDevice : KugouDeviceIdentity {
    private var cached: KugouDevice? = null

    override suspend fun current(): KugouDevice = cached ?: KugouDevice(
        mid = java.math.BigInteger(
            md5Hex("mineradio_${System.currentTimeMillis()}_${System.nanoTime()}").ifEmpty { "0" },
            16,
        ).toString(),
        dfid = randomKgString(24),
        guid = randomHex(32),
        dev = randomHex(10),
        mac = randomMac(),
    ).also { cached = it }
}

/** `kgRandomString`：小写字母 + 数字。 */
private fun randomKgString(length: Int): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    val random = SecureRandom()
    return buildString(length) {
        repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) }
    }
}
