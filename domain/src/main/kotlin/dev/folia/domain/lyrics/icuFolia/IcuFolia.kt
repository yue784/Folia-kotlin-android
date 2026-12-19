package dev.folia.domain.lyrics.icuFolia

import dev.folia.domain.lyrics.ParsedLyrics
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 上游 `utils/lyrics/icuFolia/`（segmenter.ts + engines.ts + index.ts）的 Kotlin 移植。
 *
 * 一段歌词先交给 ICU 词切分，再用 icu-folia 的规则只重切汉/假名连续的 run：
 *   - run 含假名 → 日文 → BudouX 文节；
 *   - 纯汉字     → 中文 → jieba（繁体先逐字转简体、词切回来后按原文切回），虚词贴到前一个词；
 *   - 拉丁词的连字符复合（rock-and-roll）合并。
 *
 * 词典与模型从 classpath 资源加载（`domain/src/main/resources/.../icuFolia/`），后台线程预热；
 * 未就绪时调用方仍可退回 ICU 词切分。
 */
interface IcuFoliaEngines {
    /** 纯汉字段的中文词切分；必须能拼回输入。 */
    fun cutChinese(text: String): List<String>

    /** 汉字/假名 run 的日文文节切分；必须能拼回输入。 */
    fun parseJapanese(text: String): List<String>
}

/**
 * ICU 词边界（对应上游 `Intl.Segmenter({granularity:'word'})`）。
 *
 * 纯 Kotlin 模块不能直接编译依赖 `android.icu`，桌面测试也未必带 ICU4J；这里按
 * `android.icu.text.BreakIterator` → `com.ibm.icu.text.BreakIterator` 的顺序反射探测，
 * 均不可用时返回 null，由调用方退回 `java.text.BreakIterator`（缺少泰/老/柬词典，ZWJ
 * emoji 与零宽空格边界也不完整）。
 */
internal object IcuWordBreaker {

    private class Api(private val cls: Class<*>) {
        private val getWordInstance = cls.getMethod("getWordInstance", Locale::class.java)
        private val setText = cls.getMethod("setText", String::class.java)
        private val first = cls.getMethod("first")
        private val next = cls.getMethod("next")
        private val done = cls.getField("DONE").getInt(null)

        fun pieces(text: String, locale: Locale): List<String> {
            val iterator = getWordInstance.invoke(null, locale) ?: return emptyList()
            setText.invoke(iterator, text)
            val out = ArrayList<String>()
            var start = first.invoke(iterator) as Int
            var end = next.invoke(iterator) as Int
            while (end != done) {
                if (end > start) out.add(text.substring(start, end))
                start = end
                end = next.invoke(iterator) as Int
            }
            return out
        }
    }

    private val api: Api? = listOf(
        "android.icu.text.BreakIterator",
        "com.ibm.icu.text.BreakIterator",
    ).firstNotNullOfOrNull { name ->
        runCatching { Api(Class.forName(name)) }.getOrNull()
    }

    fun pieces(text: String, locale: Locale): List<String>? {
        val current = api ?: return null
        return runCatching { current.pieces(text, locale) }.getOrNull()
    }
}

internal object IcuFoliaSegmenter {

    private val CJ_PIECE = Regex("^[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}ー々〆〇]+$")
    private val KANA = Regex("[\\p{IsHiragana}\\p{IsKatakana}ー]")
    private val ALPHABETIC_WORD = Regex("^[\\p{L}\\p{M}\\p{N}]+$")
    private val NOT_ALPHABETIC = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}]")
    private val HYPHEN = Regex("^[-‐‑]$")
    private val HYPHEN_SPLIT = Regex("[-‐‑]")

    private val CHINESE_TRAILING_PARTICLES = setOf(
        '的', '地', '得', '了', '着', '著', '过', '過', '们', '們',
        '吗', '嗎', '呢', '吧', '啊', '呀', '啦', '嘛', '哦', '喔', '么', '麼', '哇', '呐', '咯',
        // 粤语
        '嘅', '咗', '喇', '囉', '咩', '㗎', '噃', '喎', '啫', '吖', '嘞',
    )

    private val CHINESE_NON_HOSTS = setOf(
        '和', '与', '與', '跟', '同', '及', '或', '而', '在', '从', '從', '向', '对', '對', '把', '被', '给', '給',
        '让', '讓', '为', '為', '也', '都', '就', '又', '再', '还', '還', '才', '很', '太', '最', '更', '不', '没', '沒',
        '别', '別', '未', '是', '係', '唔', '冇', '啲',
    )

    private fun isAlphabeticWord(piece: String): Boolean =
        ALPHABETIC_WORD.matches(piece) && !NOT_ALPHABETIC.containsMatchIn(piece)

    private fun icuWordPieces(text: String): List<String> {
        IcuWordBreaker.pieces(text, Locale.getDefault())?.let { pieces ->
            if (pieces.isNotEmpty() && pieces.joinToString("") == text) return pieces
        }
        val pieces = ArrayList<String>()
        runCatching {
            val iterator = BreakIterator.getWordInstance(Locale.getDefault())
            iterator.setText(text)
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                if (end > start) pieces.add(text.substring(start, end))
                start = end
                end = iterator.next()
            }
        }
        if (pieces.isEmpty() || pieces.joinToString("") != text) return listOf(text)
        return pieces
    }

    private fun rebuilds(pieces: List<String>, text: String): Boolean =
        pieces.isNotEmpty() && pieces.joinToString("") == text

    private fun attachTrailingParticles(words: List<String>): List<String> {
        val out = ArrayList<String>(words.size)
        for (word in words) {
            val host = out.lastOrNull()
            if (
                host != null && word.length == 1 && word[0] in CHINESE_TRAILING_PARTICLES &&
                (host.length != 1 || host[0] !in CHINESE_NON_HOSTS)
            ) {
                out[out.size - 1] = host + word
            } else {
                out.add(word)
            }
        }
        return out
    }

    private fun cutCjRun(run: String, icuPieces: List<String>, engines: IcuFoliaEngines?): List<String> {
        if (engines == null) return icuPieces
        if (KANA.containsMatchIn(run)) {
            val bunsetsu = engines.parseJapanese(run)
            return if (rebuilds(bunsetsu, run)) bunsetsu else icuPieces
        }
        val words = engines.cutChinese(run)
        return if (rebuilds(words, run)) attachTrailingParticles(words) else icuPieces
    }

    private fun joinHyphenatedWords(pieces: List<String>): List<String> {
        val out = ArrayList<String>(pieces.size)
        var index = 0
        while (index < pieces.size) {
            val piece = pieces[index]
            val previous = out.lastOrNull()
            val next = pieces.getOrNull(index + 1)
            if (
                HYPHEN.matches(piece) && previous != null && next != null &&
                isAlphabeticWord(previous.split(HYPHEN_SPLIT).lastOrNull().orEmpty()) && isAlphabeticWord(next)
            ) {
                out[out.size - 1] = previous + piece + next
                index += 1
            } else {
                out.add(piece)
            }
            index += 1
        }
        return out
    }

    /** 一行的词边界；拼起来严格等于 [text]，空白为独立片段。 */
    fun segmentWithIcuFolia(text: String, engines: IcuFoliaEngines?): List<String> {
        if (text.isEmpty()) return emptyList()
        val pieces = icuWordPieces(text)
        val out = ArrayList<String>(pieces.size + 4)
        var index = 0
        while (index < pieces.size) {
            if (!CJ_PIECE.matches(pieces[index])) {
                out.add(pieces[index])
                index += 1
                continue
            }
            val runPieces = ArrayList<String>()
            while (index < pieces.size && CJ_PIECE.matches(pieces[index])) {
                runPieces.add(pieces[index])
                index += 1
            }
            out.addAll(cutCjRun(runPieces.joinToString(""), runPieces, engines))
        }
        return joinHyphenatedWords(out)
    }
}

object IcuFolia {

    private const val T2S_RESOURCE = "/dev/folia/domain/lyrics/icuFolia/t2s.txt.gz"

    private val CHINESE_EXTRA_WORDS = listOf(
        "我哋", "你哋", "佢哋", "佢", "冇", "冇人", "唔好", "唔使", "唔系", "唔该", "唔知", "唔会", "唔识",
        "系咪", "喺度", "返嚟", "过嚟", "嚟", "点解", "乜嘢", "咩嘢", "咁样", "钟意", "而家", "依家", "听日",
        "琴日", "边度", "边个", "几时", "嗰度", "嗰个", "呢度", "呢个", "嘢", "心事", "揾", "睇", "攰",
    )
    private val CHINESE_DEMOTED_WORDS = listOf("的话")

    @Volatile
    private var engines: IcuFoliaEngines? = null
    private val lock = Any()
    private val loading = AtomicBoolean(false)

    val isReady: Boolean get() = engines != null

    private val _ready = MutableStateFlow(false)

    /** 引擎就绪信号：已显示的歌词可据此补一次 `bake`（对齐上游晚到重烘焙）。 */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    internal fun enginesOrNull(): IcuFoliaEngines? = engines

    /** 后台预热词典与模型；失败时保持未就绪，调用方退回 ICU。 */
    fun warmUp() {
        if (engines != null) return
        if (!loading.compareAndSet(false, true)) return
        Thread({
            try {
                ensureLoaded()
            } catch (error: Throwable) {
                loading.set(false)
                System.err.println("[icu-folia] 引擎加载失败，歌词继续使用 ICU 分词：${error.message}")
            }
        }, "icu-folia-loader").apply {
            isDaemon = true
            start()
        }
    }

    /** 同步加载一次（测试与预热线程用）；已加载时直接返回。 */
    fun ensureLoaded(): IcuFoliaEngines {
        engines?.let { return it }
        synchronized(lock) {
            engines?.let { return it }
            val loaded = loadEngines()
            engines = loaded
            _ready.value = true
            return loaded
        }
    }

    /** 测试用：清空已加载的引擎，验证未就绪路径。 */
    internal fun resetForTests() {
        synchronized(lock) {
            engines = null
            loading.set(false)
            _ready.value = false
        }
    }

    /** 未就绪返回 null；就绪时返回 icu-folia 的边界列表。 */
    fun segment(text: String): List<String>? {
        val loaded = engines ?: return null
        return IcuFoliaSegmenter.segmentWithIcuFolia(text, loaded)
    }

    /**
     * 对应上游 `applyAutoWordSegmentation`：把 icu-folia 的切分烘焙到每行 `autoWordSegments`。
     * 引擎未就绪时原样返回；已经一致的行不重建，避免无意义替换。
     */
    fun bake(lyrics: ParsedLyrics): ParsedLyrics {
        val loaded = engines ?: return lyrics
        var changed = false
        val lines = lyrics.lines.map { line ->
            if (line.text.isEmpty()) return@map line
            val boundaries = IcuFoliaSegmenter.segmentWithIcuFolia(line.text, loaded)
            if (line.autoWordSegments == boundaries) return@map line
            changed = true
            line.copy(autoWordSegments = boundaries)
        }
        return if (changed) lyrics.copy(lines = lines) else lyrics
    }

    private fun loadEngines(): IcuFoliaEngines {
        val jieba = Jieba.load()
        val t2s = loadT2s()
        CHINESE_EXTRA_WORDS.forEach { jieba.addWord(it) }
        CHINESE_DEMOTED_WORDS.forEach { jieba.addWord(it, 1) }
        val japanese = BudouXParser.load()

        return object : IcuFoliaEngines {
            override fun cutChinese(text: String): List<String> {
                if (text.isEmpty()) return emptyList()
                val simplified = buildString(text.length) {
                    for (char in text) append(t2s[char] ?: char)
                }
                val words = jieba.cut(simplified)
                var cursor = 0
                val out = ArrayList<String>(words.size)
                for (word in words) {
                    val end = (cursor + word.length).coerceAtMost(text.length)
                    if (end > cursor) out.add(text.substring(cursor, end))
                    cursor = end
                }
                if (cursor < text.length) out.add(text.substring(cursor))
                return out
            }

            override fun parseJapanese(text: String): List<String> = japanese.parse(text)
        }
    }

    /** 逐字符的繁→简表（与上游 `T2S_PAIRS` 同源、同样只收单字映射）。 */
    private fun loadT2s(): Map<Char, Char> {
        val stream = IcuFolia::class.java.getResourceAsStream(T2S_RESOURCE)
            ?: error("缺少 icu-folia 繁简表资源：$T2S_RESOURCE")
        val pairs = BufferedReader(InputStreamReader(GZIPInputStream(stream), Charsets.UTF_8)).use { it.readText() }
        val map = HashMap<Char, Char>(pairs.length / 2 + 16)
        var index = 0
        while (index + 1 < pairs.length) {
            map[pairs[index]] = pairs[index + 1]
            index += 2
        }
        return map
    }
}
