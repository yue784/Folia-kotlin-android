package dev.folia.domain.lyrics.nebbia

/** 雾笺的一个字素（上游 `NebbiaChar`）：文本、开始秒、时长秒。 */
data class NebbiaChar(val ch: String, val t: Double, val d: Double)

/**
 * 一句在雾笺上的源数据（上游 `NebbiaSourceLine`）。
 *
 * [words] 是每个词包含的字下标（按演唱顺序）；空格不属于任何词。
 * [next] 是下一句开始的时间，最后一句为 [Double.POSITIVE_INFINITY]。
 */
data class NebbiaSourceLine(
    val chars: List<NebbiaChar>,
    val words: List<List<Int>>,
    val t: Double,
    val end: Double,
    val next: Double,
    /** 这一句歌词本身唱完的时刻（上游 `writeEnd`）：直接手写时按它收笔，不跟片尾渲染余量走。 */
    val writeEnd: Double = end,
    /** 片尾的曲名（"title"）或歌手（"artist"）；普通歌词为 null。 */
    val credits: String? = null,
)

/**
 * 一个字在屏上的位置（上游 `NebbiaCharPos`），单位是 CSS 像素：中心 (x,y)、字号 s、旋转弧度 rot。
 */
data class NebbiaCharPos(val x: Double, val y: Double, val s: Double, val rot: Double)

/** 九种构图名（上游 `NEBBIA_LAYOUTS`），顺序与 `COMPOSITIONS` 一致。 */
object NebbiaLayouts {
    const val RIBBON = "ribbon"
    const val LINES2 = "lines2"
    const val LINES3 = "lines3"
    const val CROSS = "cross"
    const val PILLAR = "pillar"
    const val HEADER = "header"
    const val BADGE = "badge"
    const val COLUMNS = "columns"
    const val ORBIT = "orbit"

    val ALL: List<String> = listOf(RIBBON, LINES2, LINES3, CROSS, PILLAR, HEADER, BADGE, COLUMNS, ORBIT)
}

/** 排版参数（上游 `layoutNebbiaSong` 的 opts 里与屏幕尺寸无关的部分）。 */
data class NebbiaLayoutParams(
    val jitter: Double = 0.6,
    val layouts: List<String> = NebbiaLayouts.ALL,
    val fontScale: Double = 1.0,
)

/**
 * 取一个字的笔画数（上游 `getNebbiaStrokeMedians(ch)?.length ?? 0`）。
 *
 * 只用于「笔画多的字单独放大」这一步；没有笔顺数据的字返回 0 即可，不会放大。
 * 真实数据在接入字形时从 assets 的 nebbia-strokes.json 读，单测里用桩。
 */
fun interface NebbiaStrokeCount {
    fun count(ch: String): Int

    companion object {
        /** 无笔顺数据：任何字都不放大（等价上游 data 未加载）。 */
        val EMPTY = NebbiaStrokeCount { 0 }
    }
}
