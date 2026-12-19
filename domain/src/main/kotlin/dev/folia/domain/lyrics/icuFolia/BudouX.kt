package dev.folia.domain.lyrics.icuFolia

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * BudouX 日文文节切分的 Kotlin 移植（上游 `budouxJapanese.ts` 用的 `Parser` + `ja` 模型）。
 *
 * 与 `parser.js` 逐句对应：特征取的是 UTF-16 子串（JS `substring` 对越界参数的下标裁剪语义也一并复刻），
 * 每个位置累加 13 组特征权重，正分处断句。
 */
internal class BudouXParser(private val model: Map<String, Map<String, Double>>) {

    private val baseScore: Double = -0.5 * model.values.sumOf { group -> group.values.sum() }

    private val uw1 = model["UW1"]
    private val uw2 = model["UW2"]
    private val uw3 = model["UW3"]
    private val uw4 = model["UW4"]
    private val uw5 = model["UW5"]
    private val uw6 = model["UW6"]
    private val bw1 = model["BW1"]
    private val bw2 = model["BW2"]
    private val bw3 = model["BW3"]
    private val tw1 = model["TW1"]
    private val tw2 = model["TW2"]
    private val tw3 = model["TW3"]
    private val tw4 = model["TW4"]

    fun parse(sentence: String): List<String> {
        if (sentence.isEmpty()) return emptyList()
        val boundaries = parseBoundaries(sentence)
        val result = ArrayList<String>(boundaries.size + 1)
        var start = 0
        for (boundary in boundaries) {
            result.add(sentence.substring(start, boundary))
            start = boundary
        }
        result.add(sentence.substring(start))
        return result
    }

    private fun parseBoundaries(sentence: String): List<Int> {
        val result = ArrayList<Int>()
        for (i in 1 until sentence.length) {
            var score = baseScore
            score += uw1?.get(jsSubstring(sentence, i - 3, i - 2)) ?: 0.0
            score += uw2?.get(jsSubstring(sentence, i - 2, i - 1)) ?: 0.0
            score += uw3?.get(jsSubstring(sentence, i - 1, i)) ?: 0.0
            score += uw4?.get(jsSubstring(sentence, i, i + 1)) ?: 0.0
            score += uw5?.get(jsSubstring(sentence, i + 1, i + 2)) ?: 0.0
            score += uw6?.get(jsSubstring(sentence, i + 2, i + 3)) ?: 0.0
            score += bw1?.get(jsSubstring(sentence, i - 2, i)) ?: 0.0
            score += bw2?.get(jsSubstring(sentence, i - 1, i + 1)) ?: 0.0
            score += bw3?.get(jsSubstring(sentence, i, i + 2)) ?: 0.0
            score += tw1?.get(jsSubstring(sentence, i - 3, i)) ?: 0.0
            score += tw2?.get(jsSubstring(sentence, i - 2, i + 1)) ?: 0.0
            score += tw3?.get(jsSubstring(sentence, i - 1, i + 2)) ?: 0.0
            score += tw4?.get(jsSubstring(sentence, i, i + 3)) ?: 0.0
            if (score > 0) result.add(i)
        }
        return result
    }

    /** JS `String.prototype.substring`：越界裁剪，起点大于终点时交换。 */
    private fun jsSubstring(text: String, startRaw: Int, endRaw: Int): String {
        val length = text.length
        var start = startRaw.coerceIn(0, length)
        var end = endRaw.coerceIn(0, length)
        if (start > end) {
            val tmp = start
            start = end
            end = tmp
        }
        if (start == end) return ""
        return text.substring(start, end)
    }

    companion object {
        private const val MODEL_RESOURCE = "/dev/folia/domain/lyrics/icuFolia/budoux_ja.tsv.gz"

        fun load(): BudouXParser {
            val stream = BudouXParser::class.java.getResourceAsStream(MODEL_RESOURCE)
                ?: error("缺少 icu-folia BudouX 模型资源：$MODEL_RESOURCE")
            val model = HashMap<String, HashMap<String, Double>>()
            BufferedReader(InputStreamReader(GZIPInputStream(stream), Charsets.UTF_8)).use { reader ->
                reader.forEachLine { line ->
                    val first = line.indexOf('\t')
                    val second = if (first >= 0) line.indexOf('\t', first + 1) else -1
                    if (first <= 0 || second < 0) return@forEachLine
                    val group = line.substring(0, first)
                    val key = line.substring(first + 1, second)
                    val score = line.substring(second + 1).toDoubleOrNull() ?: return@forEachLine
                    model.getOrPut(group) { HashMap() }[key] = score
                }
            }
            return BudouXParser(model)
        }
    }
}
