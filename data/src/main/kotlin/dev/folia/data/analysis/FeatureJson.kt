package dev.folia.data.analysis

import dev.folia.domain.analysis.DrumHit
import dev.folia.domain.analysis.SectionTag
import dev.folia.domain.analysis.TrackSection
import dev.folia.domain.analysis.VocalRange
import org.json.JSONArray


/**
 * 特征数组与 TEXT 列的编解码。
 *
 * 为什么不用 Room 的 `@TypeConverter` + 自定义对象：
 *  - 这些字段只整体读写，没有「按数组元素查询」的需求，TEXT 最省事；
 *  - 用显式编解码函数可以让格式**一眼可见**（将来跨应用契约要复用同一份 JSON 形状），
 *    而 TypeConverter 会把格式藏起来。
 *
 * 所有解码都是**容错**的：库里可能存着上一版写了一半的数据、或被外部改坏的行。
 * 解不出来时返回空列表——一条坏数据不该让整页分析结果崩掉。
 */
internal object FeatureJson {

    fun encodeLongs(values: List<Long>): String {
        val array = JSONArray()
        values.forEach { array.put(it) }
        return array.toString()
    }

    fun decodeLongs(raw: String): List<Long> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            ArrayList<Long>(array.length()).also { out ->
                for (i in 0 until array.length()) out.add(array.optLong(i))
            }
        }.getOrDefault(emptyList())
    }

    fun encodeFloats(values: List<Float>): String {
        val array = JSONArray()
        values.forEach { array.put(it.toDouble()) }
        return array.toString()
    }

    fun decodeFloats(raw: String): List<Float> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            ArrayList<Float>(array.length()).also { out ->
                for (i in 0 until array.length()) out.add(array.optDouble(i, 0.0).toFloat())
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 鼓点紧凑格式：`[[tMs, strength, kind], ...]`。几百个点约 8 KB，Binder/文件都放得下。
     *
     * 第三位是 kick/snare/hat（0/1/2）；旧版本写的是两个元素，解码时补 -1（未分类），
     * 消费端据此退回「按强度统一驱动」，不会因为少一位就整条鼓点流丢掉。
     */
    fun encodeDrumHits(hits: List<DrumHit>): String {
        val array = JSONArray()
        hits.forEach { hit ->
            array.put(JSONArray().put(hit.tMs).put(hit.strength.toDouble()).put(hit.kind))
        }
        return array.toString()
    }

    fun decodeDrumHits(raw: String): List<DrumHit> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            ArrayList<DrumHit>(array.length()).also { out ->
                for (i in 0 until array.length()) {
                    val pair = array.optJSONArray(i) ?: continue
                    out.add(
                        DrumHit(
                            tMs = pair.optLong(0),
                            strength = pair.optDouble(1, 1.0).toFloat().coerceIn(0f, 1f),
                            kind = pair.optInt(2, DrumHit.KIND_UNKNOWN)
                                .coerceIn(DrumHit.KIND_UNKNOWN, DrumHit.KIND_HAT),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 人声区间紧凑格式：`[[startMs, endMs], ...]`。 */
    fun encodeVocalRanges(ranges: List<VocalRange>): String {
        val array = JSONArray()
        ranges.forEach { range ->
            array.put(JSONArray().put(range.startMs).put(range.endMs))
        }
        return array.toString()
    }

    fun decodeVocalRanges(raw: String): List<VocalRange> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            ArrayList<VocalRange>(array.length()).also { out ->
                for (i in 0 until array.length()) {
                    val pair = array.optJSONArray(i) ?: continue
                    val start = pair.optLong(0)
                    val end = pair.optLong(1)
                    if (end >= start) out.add(VocalRange(start, end))
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 段落紧凑格式：`[[startMs, endMs, level×1000, tagOrdinal], ...]`。
     *
     * level 存千分位整数：一段的亮度只要 0.1% 的精度，用 Int 比写浮点文本省一半字节，
     * 也避免 `0.30000000000000004` 这种序列化噪声。tag 由 level 反推即可，
     * 但显式存下来，将来换标定规则时旧行不会被重新解释。
     */
    fun encodeSections(sections: List<TrackSection>): String {
        val array = JSONArray()
        sections.forEach { section ->
            array.put(
                JSONArray()
                    .put(section.startMs)
                    .put(section.endMs)
                    .put((section.level.coerceIn(0f, 1f) * 1000f).toInt())
                    .put(section.tag.ordinal),
            )
        }
        return array.toString()
    }

    fun decodeSections(raw: String): List<TrackSection> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            ArrayList<TrackSection>(array.length()).also { out ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONArray(i) ?: continue
                    val start = item.optLong(0)
                    val end = item.optLong(1)
                    if (end <= start) continue
                    val level = (item.optDouble(2, 500.0) / 1000.0).toFloat().coerceIn(0f, 1f)
                    val tag = SectionTag.entries.getOrNull(item.optInt(3, -1)) ?: SectionTag.of(level)
                    out.add(TrackSection(start, end, level, tag))
                }
            }
        }.getOrDefault(emptyList())
    }
}
