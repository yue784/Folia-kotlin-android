package dev.folia.data.online

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max

/**
 * 酷狗会员身份。
 *
 * 扫码登录只会给 `token` + `userid`，会员状态要另打一次
 * `GET https://kugouvip.kugou.com/v1/get_union_vip?busi_type=concept`（`user_vip_detail.js`）。
 * 返回体顶层是主站会员标志（`vip_type` / `user_type` 以及各自的到期时间），
 * `data.busi_vip[]` 里则是按业务线拆开的套餐（`product_type`：`svip` 概念版、`tvip` 畅听版…），
 * 每一行有自己的 `is_vip` 与 `vip_end_time`。
 *
 * 用 [type] 而不是直接暴露酷狗那套数值：[KugouVip.NONE] / [KugouVip.VIP] / [KugouVip.SUPER]，
 * 界面只需要判断「有没有会员、是哪一档」，不必记 13、21、149 这些身份码。
 */
data class KugouVip(
    val type: Int,
    /** 界面上挂的那枚小标签：「VIP」「超级VIP」。不是会员时为空串。 */
    val label: String,
    /** 到期时间（epoch 毫秒）；接口没给就是 null。 */
    val expireAt: Long? = null,
    /**
     * 取流用的会员票据（`vip_token`）。
     *
     * 它和「是不是会员」是两件事：服务端按它放行会员曲。`get_union_vip` 有时会下发，
     * 有时只在下一次换 token 时才给——拿不到就是 null，不影响账号卡上的标签。
     */
    val vipToken: String? = null,
) {
    val isVip: Boolean get() = type != NONE

    companion object {
        const val NONE = 0
        const val VIP = 1
        const val SUPER = 2

        val NONE_VIP = KugouVip(NONE, "")
    }
}

/**
 * 解析 `get_union_vip` 的 `data`。
 *
 * 三处都可能报会员，按「套餐行 > 顶层身份码」的顺序合并：
 * 1. `busi_vip[]`：`product_type=svip` 是概念版（超级），`tvip` 是畅听版，`is_vip=1` 才算有；
 * 2. 顶层 `vip_type`：主站会员类型码，`0` 表示没有；
 * 3. 顶层 `user_type`：`13` 普通、`21` 豪华/超级、`149` 双卡超级（`user_y_type=21` 是年费超级）。
 *
 * 到期时间三类值都见过：秒级时间戳、`yyyy-MM-dd HH:mm:ss`、`yyyy-MM-dd`，一律转成毫秒。
 */
internal object KugouVipParser {

    fun parse(data: JSONObject): KugouVip {
        var vip = false
        var superVip = false
        var expireAt: Long? = null

        val rows = data.optJSONArray("busi_vip")
            ?: data.optJSONArray("products")
            ?: data.optJSONArray("list")
        rows?.forEachRow { row ->
            val productType = row.optString("product_type").lowercase(Locale.ROOT)
            val active = row.optInt("is_vip", 0) == 1 || row.optInt("is_paid_vip", 0) == 1
            if (!active) return@forEachRow
            val end = parseTime(row.optString("vip_end_time"))
                ?: parseTime(row.optString("paid_vip_expire_time"))
            when (productType) {
                // 概念版：权益最高，标签直接叫超级 VIP。
                "svip" -> {
                    superVip = true
                    vip = true
                    expireAt = later(expireAt, end)
                }
                "tvip", "wvip", "qvip", "dvip" -> {
                    vip = true
                    expireAt = later(expireAt, end)
                }
            }
        }

        val vipType = data.optInt("vip_type", 0)
        val userType = data.optInt("user_type", 0)
        val userYearType = data.optInt("user_y_type", 0)
        if (vipType > 0 || userType == 13 || userType == 21 || userType == 149) vip = true
        // vip_type=6 是概念版/超级那一档（`/youth/union/vip` 的判定）；身份码 21/149 同理。
        if (vipType == 6 || userType == 21 || userType == 149 || userYearType == 21) superVip = true

        if (expireAt == null) {
            expireAt = parseTime(data.optString("vip_end_time"))
                ?: parseTime(data.optString("su_vip_end_time"))
                ?: parseTime(data.optString("m_y_endtime"))
        }
        val vipToken = findVipToken(data)
        // 有票据但没识别出会员档位时别把票据丢了：取流只认票据。
        if (!vip && vipToken == null) return KugouVip.NONE_VIP
        return KugouVip(
            type = if (superVip) KugouVip.SUPER else if (vip) KugouVip.VIP else KugouVip.NONE,
            label = if (superVip) "超级VIP" else if (vip) "VIP" else "",
            expireAt = expireAt,
            vipToken = vipToken,
        )
    }

    /**
     * 递归找 `vip_token`：它可能挂在顶层，也可能藏在 `data` / `vip` / `user_vip` 下面。
     * 上游 `harvestKGVipToken` 也是这么找的——不同接口给的层级不一样。
     */
    private fun findVipToken(root: JSONObject): String? {
        val keys = listOf("vip_token", "vipToken", "VipToken", "viptoken", "VIPToken", "vip_key")
        val direct = keys.firstNotNullOfOrNull { key ->
            root.optString(key).trim().takeIf { it.isNotEmpty() }
        }
        if (direct != null) return direct
        for (nested in listOf("data", "info", "vip", "user_vip", "userVip", "detail", "result")) {
            val child = root.optJSONObject(nested) ?: continue
            findVipToken(child)?.let { return it }
        }
        return null
    }

    /** 接口给的到期时间格式不统一，三种都试一遍；解析不出来就当没给。 */
    fun parseTime(raw: String): Long? {
        val text = raw.trim()
        if (text.isEmpty() || text == "0") return null
        text.toLongOrNull()?.let { value ->
            return when {
                value <= 0L -> null
                // 秒级时间戳（10 位）与毫秒级（13 位）都在用。
                value < 100_000_000_000L -> value * 1000
                else -> value
            }
        }
        for (pattern in TIME_PATTERNS) {
            try {
                val parsed = SimpleDateFormat(pattern, Locale.US).parse(text)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // 换下一种格式。
            }
        }
        return null
    }

    private fun later(current: Long?, candidate: Long?): Long? = when {
        candidate == null -> current
        current == null -> candidate
        else -> max(current, candidate)
    }

    private val TIME_PATTERNS = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy/MM/dd",
    )
}

/** `JSONArray` 的逐行遍历；不是数组时什么都不做。 */
internal inline fun JSONArray.forEachRow(block: (JSONObject) -> Unit) {
    for (index in 0 until length()) {
        optJSONObject(index)?.let(block)
    }
}
