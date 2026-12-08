package dev.folia.data.online

import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** QQ 扫码这一轮处在哪一步。 */
enum class QqQrState { WAITING, SCANNED, CONFIRMED, EXPIRED, ERROR }

/**
 * 一张待扫的二维码。
 *
 * QQ 与网易云/酷狗不同：二维码是 `ptqrshow` **直接返回的 PNG 图片**，不是一段可编码的
 * 文本。所以这里带的是图片字节，界面直接把它画出来。
 */
data class QqQrTicket(
    val qrsig: String,
    val ptqrtoken: String,
    val image: ByteArray,
) {
    // data class 带 ByteArray 时 equals/hashCode 要手写，否则界面每次重组都当新对象。
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = qrsig.hashCode()
}

data class QqQrStatus(
    val state: QqQrState,
    /** 仅 [QqQrState.CONFIRMED] 时非空：整串 Cookie（含 `qm_keyst`）。 */
    val cookie: String? = null,
    val nickname: String? = null,
    val message: String? = null,
)

/**
 * QQ 扫码登录（纯 Kotlin，直连 `ssl.ptlogin2.qq.com` → `graph.qq.com` → `y.qq.com`）。
 *
 * 五步，缺一步都拿不到能播的凭证（对应上游 `qq-login-qr.js:414-1010`）：
 *
 * 1. `ptqrshow` 取二维码图 + `qrsig`（二维码本身是 PNG）；
 * 2. `ptqrlogin` 轮询，成功后回一个 `check_sig` 地址；
 * 3. 跟 `check_sig` 的 302，拿到 `p_skey`（后面的 `g_tk` 由它算出）；
 * 4. `graph.qq.com/oauth2.0/authorize` 换 `code`（通常还要再跳几层才带 code）；
 * 5. `musicu QQLogin` 用 `code` 换 `qm_keyst`——这才是播放票据。
 *
 * 全程共用同一个 [QqHttp] 实例：Cookie 是这条链路唯一的上下文，换实例就断。
 */
class QqQrLogin {

    /** 本轮登录的 Cookie 罐；[create] 时新建，保证上一轮的残留不会串进来。 */
    @Volatile
    private var http: QqHttp = QqHttp()

    suspend fun create(): QqQrTicket {
        // 新的一轮就换新罐：`qrsig` 混着上一轮的值时，服务端第一轮轮询就判失效。
        val session = QqHttp()
        http = session
        val url = "https://ssl.ptlogin2.qq.com/ptqrshow?" + linkedMapOf(
            "appid" to PT_APPID,
            "e" to "2",
            "l" to "M",
            "s" to "3",
            "d" to "72",
            "v" to "4",
            "t" to Math.random().toString(),
            "daid" to PT_DAID,
            "pt_3rd_aid" to PT_AID,
            "u1" to U1,
        ).entries.joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }

        val response = session.get(
            url,
            mapOf(
                "User-Agent" to QqApi.UA,
                "Referer" to "https://xui.ptlogin2.qq.com/",
                "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
            ),
        )
        session.absorb(response)
        val qrsig = session.cookie("qrsig").orEmpty()
        if (qrsig.isBlank()) {
            throw IllegalStateException("QQ 没有返回 qrsig（HTTP ${response.status}）")
        }
        if (response.bytes.isEmpty()) {
            throw IllegalStateException("QQ 没有返回二维码图片（HTTP ${response.status}）")
        }
        return QqQrTicket(
            qrsig = qrsig,
            ptqrtoken = QqCookie.hash33(qrsig).toString(),
            image = response.bytes,
        )
    }

    /**
     * 登录成功后读一次资料（昵称 / 头像 / 会员）。
     *
     * 单独开一个 [QqHttp]：资料接口只认 Cookie 串，不需要扫码那一路的上下文。
     */
    suspend fun profile(cookie: String): QqProfile? =
        runCatching { QqApi.profile(QqHttp(), cookie) }.getOrNull()

    suspend fun check(ticket: QqQrTicket): QqQrStatus {
        val session = http
        val url = "https://ssl.ptlogin2.qq.com/ptqrlogin?" + linkedMapOf(
            "u1" to U1,
            "ptqrtoken" to ticket.ptqrtoken,
            "ptredirect" to "0",
            "h" to "1",
            "t" to "1",
            "g" to "1",
            "from_ui" to "1",
            "ptlang" to "2052",
            "action" to "0-0-${System.currentTimeMillis()}",
            "js_ver" to "23111510",
            "js_type" to "1",
            "login_sig" to "",
            "pt_uistyle" to "40",
            "aid" to PT_APPID,
            "daid" to PT_DAID,
            "pt_3rd_aid" to PT_AID,
        ).entries.joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }

        val response = session.get(
            url,
            mapOf(
                "User-Agent" to QqApi.UA,
                "Referer" to "https://xui.ptlogin2.qq.com/",
                "Accept" to "*/*",
                "Cookie" to session.cookieHeader(),
            ),
        )
        session.absorb(response)
        val text = response.text
        val args = QUOTED.findAll(text).map { it.groupValues[1] }.toList()
        val code = args.getOrNull(0).orEmpty()
        val message = args.getOrNull(4).orEmpty()
        return when (code) {
            "0" -> confirm(session, args.getOrNull(2).orEmpty(), args.getOrNull(5).orEmpty())
            "65" -> status(QqQrState.EXPIRED, message.ifBlank { "二维码已失效" })
            "66" -> status(QqQrState.WAITING, message.ifBlank { "请用手机 QQ 扫码" })
            "67" -> status(QqQrState.SCANNED, message.ifBlank { "已扫码，请在手机上确认" })
            else -> status(QqQrState.WAITING, message.ifBlank { "等待扫码" })
        }
    }

    /** 扫码之后：`check_sig` → `authorize` → `QQLogin`，一路换到 `qm_keyst`。 */
    private suspend fun confirm(session: QqHttp, checkSigUrl: String, nickname: String): QqQrStatus {
        if (checkSigUrl.isBlank()) {
            return status(QqQrState.ERROR, "登录成功但没拿到 check_sig 地址")
        }
        val uin = runCatching {
            URL(checkSigUrl).query.orEmpty()
                .split('&')
                .firstOrNull { it.startsWith("uin=") }
                ?.substringAfter('=')
                ?.filter { it.isDigit() }
        }.getOrNull().orEmpty()

        val checkSig = runCatching { follow(session, checkSigUrl, CHECK_REFERER) }.getOrNull()
            ?: return status(QqQrState.ERROR, "check_sig 请求失败")
        val pSkey = session.cookie("p_skey").orEmpty()
        if (pSkey.isBlank()) {
            return status(QqQrState.ERROR, "登录成功但没拿到 p_skey（check_sig 未回写 Cookie）")
        }
        val gtk = QqCookie.gtk(pSkey)

        val authorizeUrl = "https://graph.qq.com/oauth2.0/authorize"
        val form = linkedMapOf(
            "response_type" to "code",
            "client_id" to PT_AID,
            "redirect_uri" to AUTHORIZE_REDIRECT,
            "scope" to "get_user_info,get_app_friends",
            "state" to "state",
            "switch" to "",
            "from_ptlogin" to "1",
            "src" to "1",
            "update_auth" to "1",
            "openapi" to "1010_1030",
            "g_tk" to gtk.toString(),
            "auth_time" to System.currentTimeMillis().toString(),
            "ui" to guid(),
        ).entries.joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }

        val authorize = runCatching {
            session.postForm(
                authorizeUrl,
                form,
                mapOf(
                    "User-Agent" to QqApi.UA,
                    "Referer" to "https://graph.qq.com/",
                    "Origin" to "https://graph.qq.com",
                    "Cookie" to session.cookieHeader(),
                ),
            )
        }.getOrNull() ?: return status(QqQrState.ERROR, "授权请求失败")
        session.absorb(authorize)

        val code = followForCode(session, authorize.location, AUTHORIZE_REDIRECT)
            ?: return status(QqQrState.ERROR, "授权没有返回 code")

        val loginBody = JSONObject().apply {
            put(
                "comm",
                JSONObject().apply {
                    put("g_tk", gtk)
                    put("platform", "yqq")
                    put("ct", 24)
                    put("cv", 0)
                },
            )
            put(
                "req",
                JSONObject().apply {
                    put("module", "QQConnectLogin.LoginServer")
                    put("method", "QQLogin")
                    put("param", JSONObject().put("code", code))
                },
            )
        }
        val login = runCatching {
            session.postJson(
                "https://u.y.qq.com/cgi-bin/musicu.fcg",
                loginBody.toString(),
                mapOf(
                    "User-Agent" to QqApi.UA,
                    "Referer" to "https://y.qq.com/",
                    "Origin" to "https://y.qq.com",
                    "Cookie" to session.cookieHeader(),
                ),
            )
        }.getOrNull() ?: return status(QqQrState.ERROR, "QQLogin 请求失败")
        session.absorb(login)

        // `Set-Cookie` 经常不下发播放票据，真正的 `musickey` 在响应体里。
        val data = runCatching { JSONObject(login.text) }
            .getOrNull()
            ?.optJSONObject("req")
            ?.optJSONObject("data")
        data?.optString("musickey")?.takeIf { it.isNotBlank() }?.let { session.putCookie("qm_keyst", it) }
        data?.optString("qqmusic_key")?.takeIf { it.isNotBlank() }?.let { session.putCookie("qqmusic_key", it) }

        // 账号 id 必须是这次扫码的那个 QQ 号（`check_sig` 的 `uin` 参数）；`musicid`
        // 在部分账号上与它不同，只在拿不到 QQ 号时兜底——没有 uin 的话歌单接口
        // 会当成游客，返回一个空列表而不是报错。
        val resolvedUin = uin.ifBlank {
            data?.optString("musicid").orEmpty().filter { it.isDigit() }
        }
        if (resolvedUin.isNotBlank()) {
            session.putCookie("uin", "o$resolvedUin")
            session.putCookie("qqmusic_uin", "o$resolvedUin")
        }
        session.putCookie("login_type", "1")

        val cookie = session.cookieHeader()
        if (QqCookie.playbackKey(cookie).isBlank()) {
            return status(QqQrState.ERROR, "登录成功但没有拿到 qm_keyst 播放票据")
        }
        return QqQrStatus(
            state = QqQrState.CONFIRMED,
            cookie = cookie,
            nickname = nickname.takeIf { it.isNotBlank() },
        )
    }

    /** 跟一串 302，直到 `Location` 里带 `code=`（腾讯的授权码常在第二、三跳上）。 */
    private suspend fun followForCode(session: QqHttp, start: String?, referer: String): String? {
        var location = start.orEmpty()
        var hops = 0
        while (hops < 4) {
            if (location.contains("code=")) {
                return location.substringAfter("code=").substringBefore('&').takeIf { it.isNotBlank() }
            }
            if (location.isBlank()) return null
            hops += 1
            val next = runCatching { URL(URL("https://graph.qq.com/"), location).toString() }
                .getOrNull() ?: return null
            val response = runCatching { follow(session, next, AUTHORIZE_REDIRECT) }.getOrNull() ?: return null
            location = response
        }
        return null
    }

    /** GET 一次并跟一层跳转，返回最终 `Location`（没有跳转就返回空串）。 */
    private suspend fun follow(session: QqHttp, url: String, referer: String): String {
        var current = url
        repeat(3) {
            val response = session.get(
                current,
                mapOf(
                    "User-Agent" to QqApi.UA,
                    "Referer" to referer,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Cookie" to session.cookieHeader(),
                ),
            )
            session.absorb(response)
            val location = response.location.orEmpty()
            if (!response.isRedirect || location.isBlank()) return ""
            current = runCatching { URL(URL(current), location).toString() }.getOrNull() ?: return ""
        }
        return current
    }

    private fun status(state: QqQrState, message: String?): QqQrStatus = QqQrStatus(state, message = message)

    private fun guid(): String {
        val random = java.util.Random()
        val hex = "0123456789ABCDEF"
        return buildString {
            append("xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".map { char ->
                when (char) {
                    'x' -> hex[random.nextInt(16)]
                    'y' -> hex[(random.nextInt(4) or 8)]
                    else -> char
                }
            }.toCharArray())
        }
    }

    private fun String.urlEncoded(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.name())

    private companion object {
        /** QQ 互联的应用参数（`qq-login-qr.js:26-30`），三个必须成组出现。 */
        const val PT_APPID = "716027609"
        const val PT_DAID = "383"
        const val PT_AID = "100497308"
        const val U1 = "https://graph.qq.com/oauth2.0/login_jump"
        const val AUTHORIZE_REDIRECT =
            "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/"
        const val CHECK_REFERER = "https://xui.ptlogin2.qq.com/"

        /** `ptuiCB('0','0','url','0','登录成功！','昵称')` 里的六段引号内容。 */
        val QUOTED = Regex("'([^']*)'")
    }
}
