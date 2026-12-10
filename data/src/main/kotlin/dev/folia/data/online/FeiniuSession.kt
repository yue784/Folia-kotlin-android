package dev.folia.data.online

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/**
 * 一次飞牛登录。
 *
 * 飞牛音乐跑在用户自己的 NAS 上：地址每家不一样，凭据是一个 `music-token` Cookie。
 * 与托管平台最大的区别是**没有中间服务器**——所有请求直接打到那台 NAS，
 * 所以地址必须跟着登录态一起存，不能只存 token。
 */
data class FeiniuSession(
    /** 归一后的地址（`http://192.168.1.10:5666` 或 `https://abcd.fnos.net`）。 */
    val serverUrl: String,
    val token: String,
    val userName: String = "",
    val userGuid: String = "",
) {
    val label: String get() = userName.ifBlank { "飞牛用户" }
}

/**
 * 飞牛地址的归一与派生（接口基址、串流地址、封面地址、鉴权头）。
 *
 * 用户是从手机上手填的地址：带空格、中文冒号、或者干脆把浏览器地址栏那一整条
 * （`http://NAS:5666/music/`）粘进来都很常见。这些写法拼进 URL 就会变成
 * `/music/music/api/v1` 或者一个 `Invalid URL`，界面上只会显示「未知错误」，
 * 所以清洗放在这一层，登录 / 播放 / 封面三条路共用同一份规则。
 */
object FeiniuUrls {

    /** fnOS 网页网关的默认端口：音乐是它下面的 `/music/`（接口 `/music/api/v1`）。 */
    const val DEFAULT_PORT = 5666

    private const val FNID_SUFFIX = "fnos.net"

    /** 上一代中继域名：只用来判断「这条地址走中继」，不再用来拼新地址。 */
    private const val LEGACY_RELAY_SUFFIX = "5ddd.com"

    fun normalize(raw: String): String = raw
        .replace(Regex("\\s+"), "")
        .replace('：', ':')
        .replace("︓", ":")
        .replace(Regex("/music/api/v1/*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("/music/*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("/+$"), "")

    /** 这一条地址是不是走飞牛中继（而不是局域网直连）。 */
    fun isRelay(server: String): Boolean {
        val host = normalize(server).replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .substringBefore('/').substringBefore(':').lowercase(Locale.ROOT)
        return host.endsWith(".$FNID_SUFFIX") || host.endsWith(".$LEGACY_RELAY_SUFFIX")
    }

    /**
     * 用户在「地址 / FN ID」那一栏填的东西 → 服务器地址。
     *
     * 一串不带点的短码只可能是 FN ID（域名有点、IP 也有点），拼中继域名；
     * 带点的一律当地址照原样走——连自己域名的人知道自己在连哪里，不该被改成 https。
     */
    fun fromLoginInput(raw: String): String {
        val cleaned = normalize(raw)
        if (cleaned.isBlank()) return ""
        val hasScheme = Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)
        val bare = cleaned.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
        val head = bare.substringBefore('/')
        val name = head.substringBefore(':')
        val port = head.substringAfter(':', "")
        if (name.isBlank()) return ""
        // 只有「没写协议、且不带点」的一串才是 FN ID。写了 IP / 域名的照原样交给
        // `withSchemeAndPort` 去补 http 与 5666 —— 局域网那台几乎都是 http，
        // 在这里默认成 https 会让它连不上（443 上没有服务）。
        if (!hasScheme && !name.contains('.')) {
            val suffix = if (port.toIntOrNull() != null) ":$port" else ""
            return "https://${name.lowercase(Locale.ROOT)}.$FNID_SUFFIX$suffix"
        }
        return cleaned
    }

    /** 预填用：上次连的是 FN ID 的中继地址时，还它一个短码。 */
    fun fnIdOf(server: String): String {
        val host = normalize(server).replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .substringBefore('/').substringBefore(':').lowercase(Locale.ROOT)
        listOf(FNID_SUFFIX, LEGACY_RELAY_SUFFIX).forEach { suffix ->
            if (host.endsWith(".$suffix")) return host.dropLast(suffix.length + 1)
        }
        return ""
    }

    /**
     * 补协议与默认端口。
     *
     * 只给 http 补 5666：https 走 443 是普遍约定，而 http 那一侧飞牛几乎都跑在 5666，
     * 按 80 去连多半连到 NAS 上别的服务，回一页 HTML——登录就会报「不是 JSON」，
     * 看着像接口坏了。
     */
    fun withSchemeAndPort(server: String): String {
        val normalized = normalize(server)
        val withScheme = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(normalized)) {
            normalized
        } else {
            "http://$normalized"
        }
        if (withScheme.startsWith("https://", ignoreCase = true)) return withScheme
        if (Regex("^http://[^/?#]+:\\d+", RegexOption.IGNORE_CASE).containsMatchIn(withScheme)) return withScheme
        val host = Regex("^(http://[^/?#]+)", RegexOption.IGNORE_CASE).find(withScheme) ?: return withScheme
        return withScheme.replaceRange(host.range, "${host.value}:$DEFAULT_PORT")
    }

    fun apiBase(server: String): String = "${withSchemeAndPort(server)}/music/api/v1"

    fun streamUrl(server: String, guid: String): String =
        "${apiBase(server)}/track/stream?guid=${guid.feiqEncoded()}"

    fun coverUrl(server: String, coverId: String?, size: Int = 480): String? {
        if (coverId.isNullOrBlank() || server.isBlank()) return null
        return "${apiBase(server)}/static/cover?coverId=${coverId.feiqEncoded()}&size=$size"
    }

    /**
     * 接口与串流要带的 Cookie。
     *
     * `mode=relay` 是中继网关的放行凭证：实测带 `Cookie: mode=relay` 时网关回 JSON，
     * 不带就 302 到 nginx 的 HTML。局域网直连的那台收下这个不认识的 cookie 也无害，
     * 所以两路都带上，少一条分支。
     */
    fun authHeaders(server: String, token: String): Map<String, String> {
        val cookie = buildString {
            if (token.isNotBlank()) append("music-token=$token")
            if (isRelay(server)) {
                if (isNotEmpty()) append("; ")
                append("mode=relay")
            }
        }
        return if (cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)
    }
}

/**
 * 飞牛登录态落盘。
 *
 * 用 SharedPreferences 而不是 DataStore：只有四个短字段，且平台列表要**同步**判断
 * 「已登录 / 未登录」才能画出那一行（`buildRows` 是同步的）。地址在登出后保留，
 * 下次登录少填一项——飞牛音乐自己也这么做。
 */
class FeiniuSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(load())
    val session: StateFlow<FeiniuSession?> = _session.asStateFlow()

    /** 设备指纹：登录时交给服务端，之后固定不变（相册 / 播放记录按它归属）。 */
    val deviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() } ?: randomHex(32).also { id ->
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        }
    }

    fun current(): FeiniuSession? = _session.value

    /** 上次用过的地址（登出后还在）：登录表单预填、封面 / 串流拼地址都用它。 */
    fun serverUrl(): String = prefs.getString(KEY_SERVER, null).orEmpty()

    fun save(serverUrl: String, token: String, userName: String, userGuid: String): FeiniuSession {
        val session = FeiniuSession(serverUrl, token, userName, userGuid)
        prefs.edit()
            .putString(KEY_SERVER, session.serverUrl)
            .putString(KEY_TOKEN, session.token)
            .putString(KEY_USER_NAME, session.userName)
            .putString(KEY_USER_GUID, session.userGuid)
            .apply()
        _session.value = session
        return session
    }

    /** 只记地址（登录失败时也要记住，用户改一个字就能重试，不用重填整条）。 */
    fun rememberServer(serverUrl: String) {
        if (serverUrl.isBlank()) return
        prefs.edit().putString(KEY_SERVER, serverUrl).apply()
    }

    /** 登出：只丢登录态，地址留着。 */
    fun clear() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_NAME)
            .remove(KEY_USER_GUID)
            .apply()
        _session.value = null
    }

    private fun load(): FeiniuSession? {
        val server = prefs.getString(KEY_SERVER, null).orEmpty()
        val token = prefs.getString(KEY_TOKEN, null).orEmpty()
        if (server.isBlank() || token.isBlank()) return null
        return FeiniuSession(
            serverUrl = server,
            token = token,
            userName = prefs.getString(KEY_USER_NAME, null).orEmpty(),
            userGuid = prefs.getString(KEY_USER_GUID, null).orEmpty(),
        )
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        Random.nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private companion object {
        const val PREFS = "feiniu_session"
        const val KEY_SERVER = "server"
        const val KEY_TOKEN = "token"
        const val KEY_USER_NAME = "user_name"
        const val KEY_USER_GUID = "user_guid"
        const val KEY_DEVICE_ID = "device_id"
    }
}

/** 与 `HttpJson.urlEncoded` 同一套编码，但把空格编成 `%20`（飞牛的 query 不接受 `+`）。 */
internal fun String.feiqEncoded(): String =
    java.net.URLEncoder.encode(this, "UTF-8").replace("+", "%20")

/** 飞牛登录用的是**密码的 sha256**，明文不上网。 */
internal fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8))
    .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
