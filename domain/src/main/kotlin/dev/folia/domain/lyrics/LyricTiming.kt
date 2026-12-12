package dev.folia.domain.lyrics

import kotlin.math.max
import kotlin.math.min

/**
 * 行级歌词的时间估算与逐字分布。逐条照搬上游 `estimatedLineTiming.ts`。
 *
 * 上游用 `Intl.Segmenter` 做字素切分；本仓库用 Unicode 码点近似（BMP 中日韩字符一码点一字，
 * 与上游「一个 CJK 字符一个 token」的行为一致；代理对算一个码点，也不会把 emoji 拆开）。
 */
internal object LyricTiming {

    private val CJK_TOKEN_REGEX = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val PUNCTUATION_REGEX = Regex("[，。！？、：；\"'）]")

    private data class Token(val text: String, val weight: Double)

    /**
     * 把行级歌词按权重均匀铺开成逐字时间轴。时间参数与返回都用毫秒。
     *
     * 中文按字素、其它按空格分词；`duration` 至少 0.1s，有效铺开占 90%。
     */
    fun buildTimedWords(text: String, startMs: Long, endMs: Long): List<ParsedLyricWord> {
        val durationMs = max(endMs - startMs, 100L)
        val rawTokens = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val tokens = ArrayList<Token>()
        var totalWeight = 0.0

        rawTokens.forEach { token ->
            if (CJK_TOKEN_REGEX.containsMatchIn(token)) {
                var i = 0
                while (i < token.length) {
                    val cp = token.codePointAt(i)
                    val char = String(Character.toChars(cp))
                    val weight = if (PUNCTUATION_REGEX.containsMatchIn(char)) 0.0 else 1.0
                    tokens.add(Token(char, weight))
                    totalWeight += weight
                    i += Character.charCount(cp)
                }
            } else {
                val weight = 1.0 + (token.length * 0.15)
                tokens.add(Token(token, weight))
                totalWeight += weight
            }
        }

        if (totalWeight == 0.0) totalWeight = 1.0

        val activeDurationMs = durationMs * 0.9
        val msPerWeight = activeDurationMs / totalWeight
        var currentStart = startMs.toDouble()
        val words = ArrayList<ParsedLyricWord>(tokens.size)

        tokens.forEach { token ->
            val wordDuration = token.weight * msPerWeight
            val finalDuration = max(wordDuration, 50.0)
            words.add(
                ParsedLyricWord(
                    text = token.text,
                    startMs = currentStart.toLong(),
                    endMs = (currentStart + finalDuration).toLong(),
                ),
            )
            currentStart += if (token.weight > 0) wordDuration else 50.0
        }

        if (words.isNotEmpty()) {
            val last = words.last()
            if (last.endMs > endMs) {
                val span = (last.endMs - startMs).toDouble()
                val scale = if (span <= 0) 0.0 else (endMs - startMs).toDouble() / span
                for (i in words.indices) {
                    val w = words[i]
                    words[i] = w.copy(
                        startMs = (startMs + (w.startMs - startMs) * scale).toLong(),
                        endMs = (startMs + (w.endMs - startMs) * scale).toLong(),
                    )
                }
            }
        }

        return words
    }

    /**
     * 行级 LRC 的行尾：默认取下一行起点；若与下一行间隔过大，按阅读时长收短，
     * 让扫过速度自然、空档变成间奏。逐条照搬 `estimateLrcLineEndTime`。
     */
    fun estimateLrcLineEndMs(text: String, startMs: Long, nextStartMs: Long?): Long {
        var durationMs = if (nextStartMs != null) nextStartMs - startMs else 5_000L
        val estimatedReadingMs = text.length * 500L
        if (durationMs > estimatedReadingMs + 2_000L && durationMs > 5_000L) {
            durationMs = min(durationMs, estimatedReadingMs + 2_000L)
        }
        return startMs + durationMs
    }
}
