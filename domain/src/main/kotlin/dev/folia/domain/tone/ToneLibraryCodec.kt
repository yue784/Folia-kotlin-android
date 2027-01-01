package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneScheme

/**
 * 方案库编解码（带 schema 版本的新存储格式）。
 *
 *  - 纯 Kotlin、零依赖（手写 JSON 读写），因此可以放在 domain 并用纯 JVM 单测覆盖；
 *  - 顶层带 `v` 版本号；版本不匹配或结构非法时返回 `null`，由调用方回退默认方案；
 *  - **不读取也不迁移旧版 DataStore 数据**（旧的单配方 key / 旧 PEQ 方案库已废弃）。
 */
object ToneLibraryCodec {

    const val SCHEMA_VERSION = 4

    /** v3 = 细化参数之前的版本；解码时缺失的键落到中性默认值，保证旧导出文本仍可导入。 */
    private val SUPPORTED_VERSIONS = 3..SCHEMA_VERSION

    fun encode(library: SchemeLibrary): String {
        val sb = StringBuilder(512)
        sb.append("{\"v\":").append(SCHEMA_VERSION)
        sb.append(",\"active\":")
        appendString(sb, library.activeId)
        sb.append(",\"schemes\":[")
        library.schemes.forEachIndexed { index, scheme ->
            if (index > 0) sb.append(',')
            sb.append("{\"id\":")
            appendString(sb, scheme.id)
            sb.append(",\"name\":")
            appendString(sb, scheme.name)
            sb.append(",\"prescription\":")
            appendPrescription(sb, scheme.prescription)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decode(encoded: String): SchemeLibrary? {
        val root = runCatching { SimpleJson.parse(encoded) }.getOrNull() as? Map<*, *> ?: return null
        val version = (root["v"] as? Number)?.toInt() ?: return null
        if (version !in SUPPORTED_VERSIONS) return null
        val activeId = root["active"] as? String ?: return null
        val schemesJson = root["schemes"] as? List<*> ?: return null
        val schemes = schemesJson.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val name = obj.str("name") ?: return@mapNotNull null
            val prescription = obj.obj("prescription")?.let { decodePrescription(it) }
                ?: return@mapNotNull null
            ToneScheme(id = id, name = name, prescription = prescription)
        }
        if (schemes.isEmpty()) return null
        return SchemeLibrary(schemes = schemes, activeId = activeId).normalized()
    }

    // ---- 编码 ----

    private fun appendPrescription(sb: StringBuilder, p: Prescription) {
        sb.append('{')
        sb.append("\"enabled\":").append(p.enabled)
        sb.append(",\"gains\":[")
        p.gains.forEachIndexed { index, gain ->
            if (index > 0) sb.append(',')
            sb.appendNumber(gain)
        }
        sb.append(']')
        sb.append(",\"effects\":{")
        val e = p.effects
        sb.append("\"highpassHz\":").appendNumber(e.highpassHz)
        sb.append(",\"lowpassHz\":").appendNumber(e.lowpassHz)
        sb.append(",\"drive\":").appendNumber(e.drive)
        sb.append(",\"crush\":").appendNumber(e.crush)
        sb.append(",\"wow\":").appendNumber(e.wow)
        sb.append(",\"noise\":").appendNumber(e.noise)
        sb.append(",\"width\":").appendNumber(e.width)
        sb.append(",\"space\":").appendNumber(e.space)
        sb.append(",\"punch\":").appendNumber(e.punch)
        sb.append(",\"reverbRoom\":").appendNumber(e.reverbRoom)
        sb.append(",\"reverbDamp\":").appendNumber(e.reverbDamp)
        sb.append(",\"reverbPreDelayMs\":").appendNumber(e.reverbPreDelayMs)
        sb.append(",\"compThresholdDb\":").appendNumber(e.compThresholdDb)
        sb.append(",\"compRatio\":").appendNumber(e.compRatio)
        sb.append(",\"compAttackMs\":").appendNumber(e.compAttackMs)
        sb.append(",\"compReleaseMs\":").appendNumber(e.compReleaseMs)
        sb.append('}')
        sb.append(",\"master\":{")
        val m = p.master
        sb.append("\"preampDb\":").appendNumber(m.preampDb)
        sb.append(",\"clarity\":").appendNumber(m.clarity)
        sb.append(",\"loudness\":").appendNumber(m.loudness)
        sb.append(",\"crossfeed\":").appendNumber(m.crossfeed)
        sb.append(",\"balance\":").appendNumber(m.balance)
        sb.append(",\"limiterThresholdDb\":").appendNumber(m.limiterThresholdDb)
        sb.append(",\"outputCeilingDb\":").appendNumber(m.outputCeilingDb)
        sb.append(",\"dither\":").appendNumber(m.dither)
        sb.append('}')
        sb.append(",\"replayGainDb\":").appendNumber(p.replayGainDb)
        sb.append('}')
    }

    private fun StringBuilder.appendNumber(value: Float) {
        append(if (value.isFinite()) value else 0f)
    }

    private fun appendString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') {
                    sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(c)
                }
            }
        }
        sb.append('"')
    }

    // ---- 解码 ----

    private fun decodePrescription(map: Map<*, *>): Prescription {
        val gains = (map["gains"] as? List<*>)
            ?.map { (it as? Number)?.toFloat() ?: 0f }
            ?.take(ToneLimits.EQ_BANDS)
            ?.let { list -> list + List((ToneLimits.EQ_BANDS - list.size).coerceAtLeast(0)) { 0f } }
            ?: List(ToneLimits.EQ_BANDS) { 0f }

        val effects = map.obj("effects")?.let { e ->
            Prescription.Effects(
                highpassHz = e.float("highpassHz", ToneLimits.HIGHPASS_NEUTRAL_HZ),
                lowpassHz = e.float("lowpassHz", ToneLimits.LOWPASS_NEUTRAL_HZ),
                drive = e.float("drive", 0f),
                crush = e.float("crush", 0f),
                wow = e.float("wow", 0f),
                noise = e.float("noise", 0f),
                width = e.float("width", ToneLimits.WIDTH_NEUTRAL),
                space = e.float("space", 0f),
                punch = e.float("punch", 0f),
                reverbRoom = e.float("reverbRoom", ToneLimits.REVERB_ROOM_DEFAULT),
                reverbDamp = e.float("reverbDamp", ToneLimits.REVERB_DAMP_DEFAULT),
                reverbPreDelayMs = e.float("reverbPreDelayMs", 0f),
                compThresholdDb = e.float("compThresholdDb", ToneLimits.COMP_AUTO),
                compRatio = e.float("compRatio", ToneLimits.COMP_AUTO),
                compAttackMs = e.float("compAttackMs", ToneLimits.COMP_AUTO),
                compReleaseMs = e.float("compReleaseMs", ToneLimits.COMP_AUTO),
            )
        } ?: Prescription.Effects()
        val master = map.obj("master")?.let { m ->
            Prescription.Master(
                preampDb = m.float("preampDb", 0f),
                clarity = m.float("clarity", 0f),
                loudness = m.float("loudness", 0f),
                crossfeed = m.float("crossfeed", 0f),
                balance = m.float("balance", 0f),
                limiterThresholdDb = m.float("limiterThresholdDb", 0f),
                outputCeilingDb = m.float("outputCeilingDb", 0f),
                dither = m.float("dither", 0f),
            )
        } ?: Prescription.Master()
        return Prescription(
            enabled = map.bool("enabled", false),
            gains = gains,
            effects = effects,
            master = master,
            replayGainDb = map.float("replayGainDb", 0f),
        ).sanitized()
    }

    private fun Map<*, *>.obj(key: String): Map<*, *>? = this[key] as? Map<*, *>

    private fun Map<*, *>.str(key: String): String? = this[key] as? String

    private fun Map<*, *>.bool(key: String, fallback: Boolean): Boolean =
        this[key] as? Boolean ?: fallback

    private fun Map<*, *>.float(key: String, fallback: Float): Float =
        (this[key] as? Number)?.toFloat() ?: fallback

    // ---- 极简 JSON 解析器（只支持标准 JSON 值，不依赖任何库）----

    private object SimpleJson {

        fun parse(text: String): Any? {
            val parser = Parser(text)
            val value = parser.value()
            parser.skipWs()
            if (!parser.atEnd()) throw IllegalArgumentException("JSON 末尾有多余内容")
            return value
        }

        private class Parser(private val s: String) {
            private var i = 0

            fun atEnd(): Boolean = i >= s.length

            fun skipWs() {
                while (i < s.length && s[i].isWhitespace()) i++
            }

            fun value(): Any? {
                skipWs()
                if (atEnd()) throw IllegalArgumentException("JSON 提前结束")
                return when (val c = s[i]) {
                    '{' -> readObject()
                    '[' -> readArray()
                    '"' -> readString()
                    't' -> { expect("true"); true }
                    'f' -> { expect("false"); false }
                    'n' -> { expect("null"); null }
                    else -> if (c == '-' || c.isDigit()) readNumber() else throw IllegalArgumentException("非法字符: $c")
                }
            }

            private fun expect(word: String) {
                if (!s.startsWith(word, i)) throw IllegalArgumentException("期望 $word")
                i += word.length
            }

            private fun readObject(): Map<String, Any?> {
                i++ // {
                val map = LinkedHashMap<String, Any?>()
                skipWs()
                if (i < s.length && s[i] == '}') { i++; return map }
                while (true) {
                    skipWs()
                    if (i >= s.length || s[i] != '"') throw IllegalArgumentException("期望键字符串")
                    val key = readString()
                    skipWs()
                    if (i >= s.length || s[i] != ':') throw IllegalArgumentException("期望冒号")
                    i++
                    map[key] = value()
                    skipWs()
                    if (i >= s.length) throw IllegalArgumentException("对象未闭合")
                    when (s[i]) {
                        ',' -> { i++; continue }
                        '}' -> { i++; return map }
                        else -> throw IllegalArgumentException("期望逗号或 }")
                    }
                }
            }

            private fun readArray(): List<Any?> {
                i++ // [
                val list = ArrayList<Any?>()
                skipWs()
                if (i < s.length && s[i] == ']') { i++; return list }
                while (true) {
                    list.add(value())
                    skipWs()
                    if (i >= s.length) throw IllegalArgumentException("数组未闭合")
                    when (s[i]) {
                        ',' -> { i++; continue }
                        ']' -> { i++; return list }
                        else -> throw IllegalArgumentException("期望逗号或 ]")
                    }
                }
            }

            private fun readString(): String {
                i++ // "
                val sb = StringBuilder()
                while (i < s.length) {
                    val c = s[i++]
                    when (c) {
                        '"' -> return sb.toString()
                        '\\' -> {
                            if (i >= s.length) throw IllegalArgumentException("转义未完成")
                            when (val esc = s[i++]) {
                                '"' -> sb.append('"')
                                '\\' -> sb.append('\\')
                                '/' -> sb.append('/')
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    if (i + 4 > s.length) throw IllegalArgumentException("非法 \\u 转义")
                                    val hex = s.substring(i, i + 4)
                                    sb.append(hex.toInt(16).toChar())
                                    i += 4
                                }
                                else -> throw IllegalArgumentException("未知转义 \\$esc")
                            }
                        }
                        else -> sb.append(c)
                    }
                }
                throw IllegalArgumentException("字符串未闭合")
            }

            private fun readNumber(): Double {
                val start = i
                if (i < s.length && s[i] == '-') i++
                while (i < s.length && s[i].isDigit()) i++
                if (i < s.length && s[i] == '.') {
                    i++
                    while (i < s.length && s[i].isDigit()) i++
                }
                if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                    i++
                    if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                    while (i < s.length && s[i].isDigit()) i++
                }
                return s.substring(start, i).toDouble()
            }
        }
    }
}
