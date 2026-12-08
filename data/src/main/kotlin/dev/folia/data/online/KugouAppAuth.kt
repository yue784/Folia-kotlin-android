package dev.folia.data.online

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 「扫码拿到的 web token」→「安卓客户端凭证」的兑换（`POST /v5/login_by_token`）。
 *
 * 为什么非要换一次：酷狗扫码只回 `userid` + `token`（网页侧凭证）。网页凭证能搜索、能读会员，
 * 但**取流网关不认它**——`/v5/url` 拿它去打，不管签名多正确，会员曲一律回
 * `status=2`（本次请求需要验证）。服务端要看的是安卓侧的两样东西：
 *  - `data.token`：安卓 app token，`/v5/url` 的 `token` 参数与 `Authorization` 用它；
 *  - `data.vip_token`：会员票据，跟着 Cookie 走。没有它，会员曲就是取不到链。
 *
 * 上游（`kugou.js:581-720` `refreshKGLoginByToken`）的结论一致，这段就是它的移植。
 *
 * 协议细节（照抄官方客户端，错一处就只回 `status=0`）：
 * 1. 正文 11 个字段，其中四个是密文：
 *    - `p3` = AES-128(`{"clienttime":秒,"token":webToken}`)，固定 key/iv；
 *    - `t1` / `t2` = AES-128(设备指纹串)，key/iv 各一套固定常量；
 *    - `params` = AES-128(`{}`)，key 由 6 位随机串派生；
 *    - `pk` = **裸 RSA**（左补零到 128 字节，无填充）加密 `{"clienttime_ms","key"}`；
 * 2. 签名覆盖「全部 query 参数（按 key 排序）+ 正文」，盐与取流网关同一个；
 * 3. 响应里会员字段在 `secu_params`（用 `params` 那次的 key 解），解不开就当成没会员。
 *
 * 兑换结果缓存 50 分钟（`KG_AUTH_REFRESH_TTL_MS`）：这接口有频率限制，
 * 每播一首都打一次会被降级成直接拒绝。
 */
class KugouAppAuth(
    private val device: KugouDeviceIdentity,
    private val store: KugouAccountStore,
) {

    /** 兑换结果：拿没拿到安卓 token / 会员票据，失败原因留给上层拼提示。 */
    data class State(
        val login: KugouAccount?,
        val hasAppToken: Boolean = false,
        val hasVipToken: Boolean = false,
        /** 这一轮兑换失败的原因（成功为 null）；只在登录了但换不到时才有值。 */
        val failure: String? = null,
    )

    /** 并发播放同一首歌时会同时触发兑换；串行化，别把限流额度浪费在重复请求上。 */
    private val mutex = Mutex()

    /**
     * 确保 [KugouAccount] 里有可用的 app token。
     *
     * [force] = true 时无视缓存重换一次（取流被判 `status=2` 后再试一轮用）。
     */
    suspend fun resolve(force: Boolean = false): State {
        val login = store.current() ?: return State(null)
        val fresh = !force && isSettled(login)
        if (fresh) {
            return State(login, hasAppToken = true, hasVipToken = !login.vipToken.isNullOrBlank())
        }
        return mutex.withLock {
            // 等锁期间别人可能已经换好了，再判一次。
            val current = store.current() ?: return@withLock State(null)
            if (!force && isSettled(current)) {
                return@withLock State(current, true, !current.vipToken.isNullOrBlank())
            }
            vipTokenAttemptAt = System.currentTimeMillis()
            val result = exchange(current)
            if (result == null) {
                // 扫码本身已经给了安卓 token（3116 端）时，这一步只是去补 `vip_token`：
                // 补不到不该阻断播放，交给取流去说明到底是缺票还是非会员。
                val already = !current.appToken.isNullOrBlank()
                return@withLock State(
                    login = current,
                    hasAppToken = already,
                    hasVipToken = !current.vipToken.isNullOrBlank(),
                    failure = if (already) null else "换不到安卓凭证（login_by_token 未通过${lastError.codePart()}）",
                )
            }
            store.saveAppAuth(result.token, result.vipToken, result.vipType)
            val updated = store.current() ?: current
            State(
                login = updated,
                hasAppToken = result.token.isNotBlank(),
                hasVipToken = result.vipToken.isNotBlank(),
            )
        }
    }

    /**
     * 这次登录态还需不需要再打一次换证。
     *
     * 两个条件：app token 没过期；**且**要么已经有 `vip_token`，要么刚试过且失败了。
     * 只判前者会让「扫码给了 token 但没给会员票」的账号永远补不上票——那正是会员曲
     * 播不了的原因；不加后半个条件，又会每播一首都去撞一次有频控的登录接口。
     */
    private fun isSettled(login: KugouAccount): Boolean {
        if (login.appToken.isNullOrBlank()) return false
        val now = System.currentTimeMillis()
        if (now - login.appTokenAt >= APP_TOKEN_TTL_MS) return false
        if (!login.vipToken.isNullOrBlank()) return true
        return now - vipTokenAttemptAt < VIP_TOKEN_RETRY_MS
    }

    /** 上次尝试补 `vip_token` 的时刻；缺票时最多 5 分钟试一次（上游同值）。 */
    @Volatile
    private var vipTokenAttemptAt: Long = 0L

    private data class Exchanged(val token: String, val vipToken: String, val vipType: Int)

    /**
     * 最近一次兑换被拒的原因（`status` / `error_code`）。
     *
     * 这两个数字是排障的唯一线索：`20017` 是「token 类型不对（web token 打了安卓签名）」，
     * `20018` 是「appid 与 token 的签发端不一致」，`20010` 才是签名/参数错。
     * 不记下来，界面只能笼统说一句「未通过」。
     */
    private var lastError: String = ""

    private fun String?.codePart(): String = this?.takeIf { it.isNotBlank() }?.let { "，$it" }.orEmpty()

    /**
     * 打一次 `login_by_token`。
     *
     * `3116 / 11440 + tracker 盐` 是正常路径（真连对拍：换账号盐回 `20006` 签名错）。
     * 第二套 `1005 / 20489 + 账号盐` 只为 **0.1.14 及更早版本扫出来的** token 兜底：
     * 那些 token 是概念版签发的，拿去 3116 会被回 `20018`（签发端不匹配）。
     */
    private suspend fun exchange(login: KugouAccount): Exchanged? {
        for (profile in PROFILES) {
            // 时间只取一次：query / 请求头 / `p3` 里的 clienttime 必须同一个值。
            val nowMs = System.currentTimeMillis()
            val clientSec = nowMs / 1000
            val (body, tempKey) = buildBody(login, nowMs)
            val query = buildQuery(login, profile, body, clientSec)
            val json = runCatching {
                HttpJson.postJson(
                    "$ENDPOINT?$query",
                    body,
                    headers = headers(login, nowMs),
                )
            }.getOrNull() ?: continue
            if (json.optInt("status", 0) != 1) {
                // 签名/参数不成立（20010 一类）就换下一套参数；token 过期换参数也没用，
                // 但多打一次代价很小，继续试完再统一报失败。
                val code = json.optInt("error_code", 0).takeIf { it != 0 } ?: json.optInt("errcode", 0)
                lastError = "appid=${profile.appId}/status=${json.optInt("status", 0)}/code=$code"
                continue
            }
            var data = json.optJSONObject("data") ?: continue
            // 会员字段（`vip_token` / `vip_type`）有时只在 `secu_params` 里加密下发；
            // 解不开会看起来像「账号没有会员」，所以解出对象就并进 data。
            data.optString("secu_params").takeIf { it.isNotBlank() }?.let { secured ->
                val plain = aesDecryptHex(secured, md5Hex(tempKey))
                runCatching { JSONObject(plain) }.getOrNull()?.let { merged ->
                    data = JSONObject(data.toString())
                    merged.keys().forEach { key -> data.put(key, merged.get(key)) }
                }
            }
            val token = data.optString("token").takeIf { it.isNotBlank() } ?: continue
            val vipToken = data.optString("vip_token").takeIf { it.isNotBlank() }.orEmpty()
            val rawVip = data.optInt("vip_type", 0)
            // 接口给的是酷狗原始档位码（6/33/4…），本端存的是 [KugouVip] 的三档枚举：
            // `33`/`4` 是概念版（超级），其余非 0 与「有会员票」都算普通 VIP。
            val level = when {
                rawVip == 33 || rawVip == 4 -> KugouVip.SUPER
                rawVip > 0 || vipToken.isNotBlank() -> KugouVip.VIP
                else -> KugouVip.NONE
            }
            return Exchanged(token = token, vipToken = vipToken, vipType = level)
        }
        return null
    }

    /**
     * 正文。字段顺序与官方客户端一致（`kugou.js:607-619`）：`p3` 里的 `clienttime`
     * 必须与 query 的 `clienttime` 同源，否则服务端判「请求过期」。
     */
    private suspend fun buildBody(login: KugouAccount, nowMs: Long): Pair<String, String> {
        val identity = device.current()
        val nowSec = nowMs / 1000
        val tempKey = randomSessionKey()
        val digest = md5Hex(tempKey)
        val paramsKey = digest.substring(0, 32)
        val paramsIv = paramsKey.substring(16)

        val p3 = aesHex(
            JSONObject()
                .put("clienttime", nowSec)
                .put("token", login.token)
                .toString(),
            LOGIN_AES_KEY,
            LOGIN_AES_IV,
        )
        val t1 = aesHex("|$nowMs", LITE_T1_KEY, LITE_T1_IV)
        val t2 = aesHex(
            "${identity.guid}|$GUID_SALT|${identity.mac}|${identity.dev}|$nowMs",
            LITE_T2_KEY,
            LITE_T2_IV,
        )
        val pk = KugouSign.loginRsaHex(
            JSONObject()
                .put("clienttime_ms", nowMs)
                .put("key", tempKey)
                .toString(),
        )

        val body = JSONObject()
            .put("dfid", identity.dfid.ifBlank { "-" })
            .put("p3", p3)
            .put("plat", 1)
            .put("t1", t1)
            .put("t2", t2)
            .put("t3", T3)
            .put("pk", pk)
            .put("params", aesHex("{}", paramsKey, paramsIv))
            .put("userid", login.userId)
            .put("clienttime_ms", nowMs)
            .put("dev", identity.dev)
            .toString()
        // 返回 tempKey：解 `secu_params` 要用**这一次** `params` 的 key，不能事后另生成。
        return body to tempKey
    }

    private suspend fun buildQuery(
        login: KugouAccount,
        profile: Profile,
        body: String,
        clientSec: Long,
    ): String {
        val identity = device.current()
        val params = linkedMapOf(
            "dfid" to identity.dfid.ifBlank { "-" },
            "mid" to identity.mid,
            "uuid" to "-",
            "appid" to profile.appId,
            "clientver" to profile.clientVer,
            "clienttime" to clientSec.toString(),
            "token" to login.token,
            "userid" to login.userId,
        )
        val signature = KugouSign.androidSignature(params, body, profile.salt)
        return (params + ("signature" to signature)).entries.joinToString("&") {
            "${it.key.urlEncoded()}=${it.value.urlEncoded()}"
        }
    }

    private suspend fun headers(login: KugouAccount, nowMs: Long): Map<String, String> {
        val identity = device.current()
        val clientTime = (nowMs / 1000).toString()
        return mapOf(
            "User-Agent" to USER_AGENT,
            "Content-Type" to "application/json",
            "dfid" to identity.dfid,
            "mid" to identity.mid,
            "clienttime" to clientTime,
            "Cookie" to "userid=${login.userId}; KugooID=${login.userId}; token=${login.token}; t=${login.token}",
            "Authorization" to "KugooToken ${login.token}",
            "x-router" to "login.user.kugou.com",
            "kg-rc" to "1",
            "kg-thash" to "5d816a0",
            "kg-rec" to "1",
            "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
        )
    }

    private data class Profile(val appId: String, val clientVer: String, val salt: String)

    private companion object {
        const val ENDPOINT = "https://gateway.kugou.com/v5/login_by_token"
        const val USER_AGENT = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"

        /** 兑换结果的有效期（`kugou.js:181` `KG_AUTH_REFRESH_TTL_MS`）。 */
        const val APP_TOKEN_TTL_MS = 50 * 60 * 1000L

        /** 缺 `vip_token` 时的重试间隔（`kugou.js:183` `KG_VIP_TOKEN_REFRESH_INTERVAL_MS`）。 */
        const val VIP_TOKEN_RETRY_MS = 5 * 60 * 1000L

        const val LOGIN_AES_KEY = "c24f74ca2820225badc01946dba4fdf7"
        const val LOGIN_AES_IV = "adc01946dba4fdf7"
        const val LITE_T2_KEY = "fd14b35e3f81af3817a20ae7adae7020"
        const val LITE_T2_IV = "17a20ae7adae7020"
        const val LITE_T1_KEY = "5e4ef500e9597fe004bd09a46d8add98"
        const val LITE_T1_IV = "04bd09a46d8add98"

        /** `t2` 里夹的固定串，官方客户端写死。 */
        const val GUID_SALT = "0f607264fc6318a92b9e13c65db7cd3c"

        /** 固定占位，官方客户端原值。 */
        const val T3 = "MCwwLDAsMCwwLDAsMCwwLDA="

        val PROFILES = listOf(
            Profile("3116", "11440", KugouSign.TRACKER_SALT),
            Profile("1005", "20489", KugouSign.ACCOUNT_SALT),
        )

        val random = SecureRandom()

        fun randomSessionKey(): String {
            val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
            return buildString(16) { repeat(16) { append(alphabet[random.nextInt(alphabet.length)]) } }
        }

        /**
         * AES-CBC(PKCS5) → 小写 hex。
         *
         * 这里三处 key 长度不同，但都由 `AES` 按字节数自动选档：`p3`/`t1`/`t2` 的固定
         * 常量是 32 字符（AES-256），`params` 的 key 是 md5 串 32 字符（同为 AES-256），
         * IV 一律取对应 key 的后 16 字符。
         */
        fun aesHex(plain: String, key: String, iv: String): String = try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
            )
            val bytes = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            buildString(bytes.size * 2) {
                bytes.forEach { byte ->
                    val value = byte.toInt() and 0xFF
                    append("0123456789abcdef"[value ushr 4])
                    append("0123456789abcdef"[value and 0x0F])
                }
            }
        } catch (error: Exception) {
            ""
        }

        /**
         * AES-CBC 解密 hex 密文。
         *
         * [aesKeyHex] 是 32 位 hex 串（= 32 字节 = **AES-256**）：整串当 key，
         * 后 16 位当 IV。这里最容易错的是只取前 16 位当 key——那样解出来是乱码，
         * 表现为「账号明明有会员，`vip_token` 却是空」。
         */
        fun aesDecryptHex(cipherHex: String, aesKeyHex: String): String = try {
            val key = aesKeyHex
            val iv = aesKeyHex.substring(16)
            val raw = ByteArray(cipherHex.length / 2) { index ->
                cipherHex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
            )
            String(cipher.doFinal(raw), StandardCharsets.UTF_8)
        } catch (error: Exception) {
            ""
        }
    }
}
