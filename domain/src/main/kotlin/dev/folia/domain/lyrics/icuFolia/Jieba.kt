package dev.folia.domain.lyrics.icuFolia

import java.util.zip.GZIPInputStream

/**
 * 上游 `utils/lyrics/icuFolia/jieba.ts` 的逐行 Kotlin 移植。
 *
 * 算法与上游一致：排序单词字符串上二分查找的词典、最大概率路径、未登录词上的 B/M/E/S
 * HMM Viterbi，以及 `addWord` 叠加层。原实现为了不把词典放进哈希表才用排序字符串 + 起始下标；
 * 这里同样保留，避免加载 35 万词时分配几十 MB 的对象。
 */
internal class Jieba(
    private val words: String,
    private val freqs: IntArray,
    totalFreq: Double,
    hmmStart: DoubleArray,
    hmmTrans: Array<DoubleArray>,
    hmmEmit: Array<HashMap<Int, Double>>,
    private val maxHmmWordLength: Int,
) {

    private val starts: IntArray
    private val count: Int
    private val added = HashMap<String, Int>()
    private val addedPrefixes = HashSet<String>()
    private val addedFirstChars = HashSet<Char>()
    private var total: Double = totalFreq
    private var logTotal: Double = Math.log(totalFreq)

    private val start: DoubleArray = hmmStart
    private val trans: Array<DoubleArray> = hmmTrans
    private val emit: Array<HashMap<Int, Double>> = hmmEmit

    init {
        var wordsCount = if (words.isNotEmpty()) 1 else 0
        for (index in words.indices) if (words[index] == '\n') wordsCount += 1
        val startsArray = IntArray(wordsCount + 1)
        var wordIndex = 1
        for (index in words.indices) {
            if (words[index] == '\n') {
                startsArray[wordIndex] = index + 1
                wordIndex += 1
            }
        }
        startsArray[wordsCount] = words.length + 1
        starts = startsArray
        count = wordsCount
    }

    /** 词典第 [index] 个词与 `text[from, to)` 比较：负数、零或正数，按 UTF-16 码元。 */
    private fun compareAt(index: Int, text: String, from: Int, to: Int): Int {
        val wordStart = starts[index]
        val wordLength = starts[index + 1] - 1 - wordStart
        val keyLength = to - from
        val shared = minOf(wordLength, keyLength)
        for (offset in 0 until shared) {
            val diff = words[wordStart + offset].code - text[from + offset].code
            if (diff != 0) return diff
        }
        return wordLength - keyLength
    }

    /** 第一个词典词 >= `text[from, to)` 的下标。 */
    private fun lowerBound(text: String, from: Int, to: Int): Int {
        var low = 0
        var high = count
        while (low < high) {
            val mid = (low + high) ushr 1
            if (compareAt(mid, text, from, to) < 0) low = mid + 1 else high = mid
        }
        return low
    }

    /** `text[from, to)` 作为词的词频；不是词返回 0。 */
    private fun freqAt(text: String, from: Int, to: Int): Int {
        if (addedFirstChars.contains(text[from])) {
            val extra = added[text.substring(from, to)]
            if (extra != null) return extra
        }
        val index = lowerBound(text, from, to)
        return if (index < count && compareAt(index, text, from, to) == 0) freqs[index] else 0
    }

    /** 是否有词典词以 `text[from, to)` 开头（jieba 的 `frag in FREQ`）。 */
    private fun isPrefixAt(text: String, from: Int, to: Int): Boolean {
        if (addedFirstChars.contains(text[from]) && addedPrefixes.contains(text.substring(from, to))) return true
        val index = lowerBound(text, from, to)
        if (index >= count) return false
        val wordStart = starts[index]
        if (starts[index + 1] - 1 - wordStart < to - from) return false
        for (offset in 0 until (to - from)) {
            if (words[wordStart + offset] != text[from + offset]) return false
        }
        return true
    }

    private fun freqOf(word: String): Int = freqAt(word, 0, word.length)

    // ---- HMM ----

    /** jieba finalseg 的 Viterbi：一段汉字 run 每个字的状态（B/M/E/S）。 */
    private fun viterbi(chars: IntArray): IntArray {
        val n = chars.size
        val probs = DoubleArray(n * 4)
        val back = IntArray(n * 4)
        for (state in 0 until 4) {
            probs[state] = start[state] + (emit[state][chars[0]] ?: MIN_FLOAT)
        }
        for (t in 1 until n) {
            for (state in 0 until 4) {
                val emitProb = emit[state][chars[t]] ?: MIN_FLOAT
                var best = Double.NEGATIVE_INFINITY
                var bestPrev = -1
                for (prev in PREV_STATES[state]) {
                    val prob = probs[(t - 1) * 4 + prev] + trans[prev][state] + emitProb
                    // Python 在 (prob, state) 元组上取 max：平局时状态字母更大的赢。
                    if (prob > best || (prob == best && prev > bestPrev)) {
                        best = prob
                        bestPrev = prev
                    }
                }
                probs[t * 4 + state] = best
                back[t * 4 + state] = bestPrev
            }
        }
        val lastE = probs[(n - 1) * 4 + E]
        val lastS = probs[(n - 1) * 4 + S]
        var state = if (lastS >= lastE) S else E
        val labels = IntArray(n)
        for (t in n - 1 downTo 0) {
            labels[t] = state
            state = back[t * 4 + state]
        }
        return labels
    }

    /** finalseg.cut：Viterbi 只切汉字段，其余原样通过。 */
    private fun cutHmm(text: String, out: MutableList<String>) {
        for (block in splitKeep(text, RE_HAN_HMM)) {
            if (!block.matched) {
                for (piece in splitKeep(block.text, RE_SKIP_HMM)) out.add(piece.text)
                continue
            }
            val charsList = codePoints(block.text)
            val chars = charsList.toIntArray()
            val labels = viterbi(chars)
            val words = ArrayList<String>()
            var begin = 0
            var next = 0
            for (index in labels.indices) {
                val label = labels[index]
                if (label == B) {
                    begin = index
                } else if (label == E) {
                    words.add(sliceChars(chars, begin, index + 1))
                    next = index + 1
                } else if (label == S) {
                    words.add(charString(chars[index]))
                    next = index + 1
                }
            }
            if (next < chars.size) words.add(sliceChars(chars, next, chars.size))
            for (word in words) {
                if (word.codePointCount(0, word.length) > maxHmmWordLength) {
                    for (piece in codePointStrings(word)) out.add(piece)
                } else {
                    out.add(word)
                }
            }
        }
    }

    // ---- 最大概率路径 ----

    private fun route(text: String, bounds: IntArray): IntArray {
        val n = bounds.size - 1
        val best = DoubleArray(n + 1)
        val nextIndex = IntArray(n + 1)
        for (index in n - 1 downTo 0) {
            var bestProb = Double.NEGATIVE_INFINITY
            var bestEnd = index
            var end = index
            var found = false
            while (end < n && isPrefixAt(text, bounds[index], bounds[end + 1])) {
                val freq = freqAt(text, bounds[index], bounds[end + 1])
                if (freq != 0) {
                    found = true
                    val prob = Math.log(freq.toDouble()) - logTotal + best[end + 1]
                    // end 升序遍历，`>=` 在平局时保留更长的词，与 jieba 的 max over (prob, end) 一致。
                    if (prob >= bestProb) {
                        bestProb = prob
                        bestEnd = end
                    }
                }
                end += 1
            }
            if (!found) {
                // 连单字都不是词典词：单字独立，按词频 1 计。
                bestProb = Math.log(1.0) - logTotal + best[index + 1]
                bestEnd = index
            }
            best[index] = bestProb
            nextIndex[index] = bestEnd + 1
        }
        return nextIndex
    }

    /** jieba 的 `__cut_DAG`（带 HMM）/ `__cut_DAG_NO_HMM`。 */
    private fun cutBlock(text: String, hmm: Boolean, out: MutableList<String>) {
        val codePoints = codePoints(text)
        val bounds = IntArray(codePoints.size + 1)
        for (index in codePoints.indices) bounds[index + 1] = bounds[index] + Character.charCount(codePoints[index])
        val n = bounds.size - 1
        val nextIndex = route(text, bounds)
        var buffer = ArrayList<String>()
        val flush = {
            if (buffer.size == 1) {
                out.add(buffer[0])
            } else if (buffer.size > 1) {
                val run = buffer.joinToString("")
                if (freqOf(run) == 0) cutHmm(run, out) else out.addAll(buffer)
            }
            buffer = ArrayList()
        }
        var latin = StringBuilder()
        var index = 0
        while (index < n) {
            val end = nextIndex[index]
            val word = text.substring(bounds[index], bounds[end])
            if (!hmm) {
                if (end - index == 1 && word.length == 1 && isLatinChar(word[0])) {
                    latin.append(word)
                } else {
                    if (latin.isNotEmpty()) out.add(latin.toString())
                    latin = StringBuilder()
                    out.add(word)
                }
            } else if (end - index == 1) {
                buffer.add(word)
            } else {
                flush()
                out.add(word)
            }
            index = end
        }
        if (hmm) flush() else if (latin.isNotEmpty()) out.add(latin.toString())
    }

    /** `cut(text, hmm)`：返回的片段拼起来必须严格等于输入。 */
    fun cut(text: String, hmm: Boolean = true): List<String> {
        val out = ArrayList<String>()
        for (block in splitKeep(text, RE_HAN_DEFAULT)) {
            if (block.matched) {
                cutBlock(block.text, hmm, out)
                continue
            }
            for (piece in splitKeep(block.text, RE_SKIP_DEFAULT)) {
                if (piece.matched) {
                    out.add(piece.text)
                } else {
                    out.addAll(codePointStrings(piece.text))
                }
            }
        }
        return out
    }

    /** jieba-rs 的 `suggest_freq`：刚好让这个词作为一个整体留下的词频。 */
    private fun suggestFreq(word: String): Int {
        var sum = 0.0
        for (piece in cut(word, false)) {
            sum += Math.log(freqOf(piece).toDouble().takeIf { it != 0.0 } ?: 1.0) - logTotal
        }
        return maxOf(Math.floor(Math.exp(sum + logTotal)).toInt() + 1, freqOf(word).takeIf { it != 0 } ?: 1)
    }

    /** jieba 的 `add_word`：不传词频时自动建议一个。 */
    fun addWord(word: String, freq: Int? = null): Int {
        val weight = freq ?: suggestFreq(word)
        total += weight - freqOf(word)
        logTotal = Math.log(total)
        added[word] = weight
        addedFirstChars.add(word[0])
        var prefix = ""
        for (cp in codePoints(word)) {
            prefix += charString(cp)
            addedPrefixes.add(prefix)
        }
        return weight
    }

    private data class Piece(val text: String, val matched: Boolean)

    /** JS `String.split(/(...)/)` 的等价物：保留分隔组并标记是否命中。 */
    private fun splitKeep(text: String, pattern: Regex): List<Piece> {
        if (text.isEmpty()) return emptyList()
        val result = ArrayList<Piece>()
        var cursor = 0
        for (match in pattern.findAll(text)) {
            if (match.range.first > cursor) result.add(Piece(text.substring(cursor, match.range.first), false))
            result.add(Piece(match.value, true))
            cursor = match.range.last + 1
        }
        if (cursor < text.length) result.add(Piece(text.substring(cursor), false))
        return result
    }

    private fun codePoints(text: String): List<Int> {
        val out = ArrayList<Int>(text.length)
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            out.add(cp)
            index += Character.charCount(cp)
        }
        return out
    }

    private fun codePointStrings(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            out.add(String(Character.toChars(cp)))
            index += Character.charCount(cp)
        }
        return out
    }

    private fun charString(cp: Int): String = String(Character.toChars(cp))

    private fun sliceChars(chars: IntArray, from: Int, to: Int): String {
        val builder = StringBuilder()
        for (index in from until to) builder.append(charString(chars[index]))
        return builder.toString()
    }

    private fun isLatinChar(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9')

    companion object {
        private const val B = 0
        private const val E = 1
        private const val M = 2
        private const val S = 3
        private const val MIN_FLOAT = -3.14e100
        private val PREV_STATES = arrayOf(intArrayOf(E, S), intArrayOf(B, M), intArrayOf(M, B), intArrayOf(S, E))

        // 与上游 `jieba.ts` 同款正则（Java 用 \x{...} 表示增补平面码点）。
        private val RE_HAN_DEFAULT = Regex(
            "([\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF" +
                "\\x{20000}-\\x{2A6DF}\\x{2A700}-\\x{2B73F}\\x{2B740}-\\x{2B81F}" +
                "\\x{2B820}-\\x{2CEAF}\\x{2CEB0}-\\x{2EBEF}\\x{2F800}-\\x{2FA1F}" +
                "a-zA-Z0-9+#&._%-]+)",
        )
        private val RE_SKIP_DEFAULT = Regex("(\\r\\n|[\\t\\n\\x0B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF])")
        private val RE_HAN_HMM = Regex("([\\u4E00-\\u9FD5]+)")
        private val RE_SKIP_HMM = Regex("([a-zA-Z0-9]+(?:\\.\\d+)?%?)")

        /** 从 classpath 资源加载 jieba 词典与 HMM 表。 */
        fun load(): Jieba {
            val dictStream = Jieba::class.java.getResourceAsStream(DICT_RESOURCE)
                ?: error("缺少 icu-folia 词典资源：$DICT_RESOURCE")
            val entries = LinkedHashMap<String, Int>()
            GZIPInputStream(dictStream).bufferedReader(Charsets.UTF_8).use { reader ->
                reader.forEachLine { raw ->
                    val line = raw.trim()
                    if (line.isEmpty()) return@forEachLine
                    val space = line.indexOf(' ')
                    if (space <= 0) return@forEachLine
                    val word = line.substring(0, space)
                    val freq = line.substring(space + 1).substringBefore(' ').toIntOrNull() ?: return@forEachLine
                    entries[word] = freq
                }
            }
            var total = 0.0
            entries.values.forEach { total += it }
            val sortedWords = entries.keys.sorted()
            val freqs = IntArray(sortedWords.size) { entries[sortedWords[it]] ?: 0 }
            val wordsJoined = sortedWords.joinToString("\n")

            var start = DoubleArray(4)
            var trans = Array(4) { DoubleArray(4) { MIN_FLOAT } }
            val emit = Array(4) { HashMap<Int, Double>() }

            val hmmStream = Jieba::class.java.getResourceAsStream(HMM_RESOURCE)
                ?: error("缺少 icu-folia HMM 资源：$HMM_RESOURCE")
            java.io.DataInputStream(GZIPInputStream(hmmStream)).use { input ->
                for (index in 0 until 4) start[index] = input.readDouble()
                for (from in 0 until 4) for (to in 0 until 4) trans[from][to] = input.readDouble()
                for (state in 0 until 4) {
                    val size = input.readInt()
                    val table = emit[state]
                    for (index in 0 until size) {
                        val cp = input.readInt()
                        table[cp] = input.readDouble()
                    }
                }
            }
            // 上游 `MAX_HMM_WORD_LENGTH = 2`：歌词里 HMM 拼出的三字「词」常是错的，双字常对。
            return Jieba(wordsJoined, freqs, total, start, trans, emit, maxHmmWordLength = 2)
        }

        private const val DICT_RESOURCE = "/dev/folia/domain/lyrics/icuFolia/jieba_dict.txt.gz"
        private const val HMM_RESOURCE = "/dev/folia/domain/lyrics/icuFolia/jieba_hmm.bin.gz"
    }
}
