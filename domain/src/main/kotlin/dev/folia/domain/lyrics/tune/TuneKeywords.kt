package dev.folia.domain.lyrics.tune

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.WordColor

/** 横幅着色：`key` 变化时歌词层重画全部横幅；`of` 返回每个字素的颜色（0xRRGGBB），全墨则 null。 */
class TuneTones(
    val key: String,
    val ink: Int,
    val of: (TuneBanner) -> IntArray?,
)

/**
 * 主题关键字着色（上游 `tune/keywords.ts` 的 1:1 移植）：
 * 复用共享的关键词匹配器（CJK 短语任意位置出现，其它词整词匹配）；颜色离纸色太近时
 * 沿 OKLCH 明度远离纸色走到可读（保持色相与强度）。
 *
 * `enabled=false`（调参里的开关关闭）时所有横幅都用墨色。
 */
object TuneKeywords {

    private val EMPTY_TONES: (TuneBanner) -> IntArray? = { null }

    fun keywordTones(
        wordColors: List<WordColor>,
        lines: List<ParsedLyricLine>,
        paper: DoubleArray,
        ink: DoubleArray,
        enabled: Boolean = true,
    ): TuneTones {
        val matchers = if (enabled) WordColoring.prepareMatchers(wordColors) else emptyList()
        val inkHex = TuneColorMath.hex(ink)
        // 纸色也算进 key：关键字颜色要走多远才清晰取决于它。
        val key = buildString {
            append(inkHex.toString())
            append('|')
            append(TuneColorMath.hex(paper).toString())
            for (m in matchers) {
                append('|')
                append(TuneColorMath.css((m.color and 0xFFFFFF).toInt()))
                append(':')
                append(m.cjkPhrases.joinToString("/"))
                append(m.englishWords.joinToString("/"))
            }
        }
        if (matchers.isEmpty()) return TuneTones(key, inkHex, EMPTY_TONES)

        val ranges = HashMap<Int, List<WordColoring.ColorRange>>()
        val colorCache = HashMap<String, Int>()
        fun colorOf(css: String): Int = colorCache.getOrPut(css) {
            val parsed = TuneColorMath.parseColorChannels(css)
            if (parsed == null) {
                inkHex
            } else {
                TuneColorMath.hex(
                    TuneColorMath.readable(
                        doubleArrayOf(parsed.r / 255.0, parsed.g / 255.0, parsed.b / 255.0),
                        paper,
                    ),
                )
            }
        }
        return TuneTones(key, inkHex) { item ->
            val found = ranges.getOrPut(item.index) {
                WordColoring.buildRanges(lines.getOrNull(item.index)?.text ?: "", matchers)
            }
            if (found.isEmpty()) {
                null
            } else {
                val out = IntArray(item.letters.size)
                for (i in item.letters.indices) {
                    val at = item.letters[i].at
                    val range = if (at < 0) null else found.firstOrNull { at >= it.startOffset && at < it.endOffset }
                    out[i] = if (range != null) colorOf(TuneColorMath.css((range.color and 0xFFFFFF).toInt())) else inkHex
                }
                out
            }
        }
    }
}
