package dev.folia.domain.config

import dev.folia.domain.settings.MotionSettingsKeys
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * 设置项的可迁移快照（契约 11 §2.2「备份与导入」，对齐 sonnet `ConfigTransferRows`）。
 *
 * sonnet 的配置码携带主题 + 三十来组可视化参数（`appearanceCodec.ts` 916 行），因为它的
 * 外观分层极细。本端没有那套 store，所以这里只打包**真实存在的设置表**（[SettingsSchema]
 * 的全部键）——导出的码换到另一台机器上，每一项都真的会生效，不会带一堆本端读不懂的字段。
 *
 * 格式：`FOLIA-CFG-1:` + Base64Url(逐行 `key=value`，两者都做百分号编码)。
 * 选文本而不是二进制，是为了让用户能直接贴进聊天窗口；选 Base64 而不是裸 JSON，
 * 是因为设置值里可能出现换行与等号，裸文本需要一套转义规则，Base64 只做一层。
 */
object ConfigCodec {

    const val PREFIX = "FOLIA-CFG-1:"

    /**
     * 配置码只搬可视化/功能设置。旧版本可能仍在设置里残留 AI 服务密钥/地址；这些键永远
     * 不编进可复制的码，避免旧密钥被导出。
     */
    fun isSecretKey(key: String): Boolean = key.startsWith("ai_") || key == "use_system_proxy_for_ai"

    /** 一条差异：某个键从 [current] 变成 [incoming]（null 表示该侧没有这个键）。 */
    data class Diff(
        val key: String,
        val current: String?,
        val incoming: String?,
    ) {
        /** 双方都有值但不同 = 改动；一侧缺失 = 新增或删除。 */
        val isChange: Boolean get() = current != incoming
    }

    /**
     * 把设置表编成一段可复制的码。键排序，保证同一份设置每次编出来的码一致（便于比对）。
     *
     * 键名输出为 `chthollyphile/folia-major` 兼容的命名（见 [MotionSettingsKeys.toMajor]），
     * 这样导出的配置既能贴回本端（[decode] 会规范化回来），也能直接迁移到 PC 原版。
     */
    fun encode(values: Map<String, String>): String {
        val body = MotionSettingsKeys.toMajor(values)
            .filterKeys { !isSecretKey(it) }
            .toSortedMap()
            .entries
            .joinToString("\n") { (key, value) ->
                encodeComponent(key) + "=" + encodeComponent(value)
            }
        val bytes = Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray(Charsets.UTF_8))
        return PREFIX + bytes
    }

    /**
     * 解析一段码。容忍前后空白、换行，以及用户漏贴前缀的情况（很多聊天软件会自动去掉）。
     * 解析不出来返回 null——调用方据此提示「这段码读不了」，而不是静默导入半份配置。
     */
    fun decode(text: String): Map<String, String>? {
        val trimmed = text.trim().replace("\n", "").replace("\r", "")
        if (trimmed.isEmpty()) return null
        val payload = if (trimmed.startsWith(PREFIX)) trimmed.removePrefix(PREFIX) else trimmed
        val body = runCatching {
            String(Base64.getUrlDecoder().decode(pad(payload)), Charsets.UTF_8)
        }.getOrNull() ?: return null

        val result = LinkedHashMap<String, String>()
        for (line in body.split('\n')) {
            if (line.isBlank()) continue
            val sep = line.indexOf('=')
            if (sep <= 0) return null
            val key = runCatching { decodeComponent(line.substring(0, sep)) }.getOrNull() ?: return null
            val value = runCatching { decodeComponent(line.substring(sep + 1)) }.getOrNull() ?: return null
            if (!isSecretKey(key)) result[key] = value
        }
        // 兼容上游 camelCase 降级键、static_mode 与单键帧率写法；本端键原样保留。
        return MotionSettingsKeys.normalize(result).takeIf { it.isNotEmpty() }
    }

    /**
     * 算「导入这段码会改什么」。只给出差异，不替用户决定——确认弹窗要逐条列出来。
     * 顺序按 key 排序，界面不用再排一次；两侧都没有的键不会出现。
     */
    fun diff(current: Map<String, String>, incoming: Map<String, String>): List<Diff> {
        val keys = (current.keys + incoming.keys).filter { !isSecretKey(it) }.toSortedSet()
        return keys.mapNotNull { key ->
            val now = current[key]
            val next = incoming[key]
            if (now == next) null else Diff(key, now, next)
        }
    }

    /**
     * Base64Url 解码要求长度是 4 的倍数；用户复制时末尾的 `=` 常被裁掉，
     * 这里补回来，避免「码是对的但读不了」。
     */
    private fun pad(value: String): String = when (value.length % 4) {
        0 -> value
        2 -> "$value=="
        3 -> "$value="
        else -> value
    }

    /** 百分号编码：设置值里可能出现在 URL 里有特殊含义的字符（`#`、`%`、空格）。 */
    private fun encodeComponent(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun decodeComponent(value: String): String =
        URLDecoder.decode(value, "UTF-8")
}
