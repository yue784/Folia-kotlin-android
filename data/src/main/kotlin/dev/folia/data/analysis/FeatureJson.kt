package dev.folia.data.analysis

import dev.folia.domain.analysis.DrumHit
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

    /** 鼓点紧凑格式：`[[tMs, strength], ...]`。几百个点约 6 KB，Binder/文件都放得下。 */
    fun encodeDrumHits(hits: List<DrumHit>): String {
        val array = JSONArray()
        hits.forEach { hit ->
            array.put(JSONArray().put(hit.tMs).put(hit.strength.toDouble()))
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
}
