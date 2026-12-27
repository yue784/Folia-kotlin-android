package dev.folia.domain.lyrics

import kotlin.math.roundToLong

/**
 * 上游 `components/visualizer/PreviewPlaceholder.ts` 的预览样歌数据一比一移植。
 *
 * 主题乐园与样式预览使用这里的固定样歌（含精确逐字/逐词时间轴、译文、罗马音与循环时长），
 * 便于与上游同帧对照；`backgroundVocal` 属于 Android [ParsedLyricLine] 未建模的字段，不参与米偌渲染。
 */
object PreviewPlaceholder {

    data class Sample(
        val id: String,
        val title: String,
        val lyrics: ParsedLyrics,
        val loopDurationMs: Long,
    )

    private fun characterWords(text: String, startMs: Long, endMs: Long): List<ParsedLyricWord> {
        val chars = text.toList()
        val duration = endMs - startMs
        return chars.mapIndexed { index, char ->
            ParsedLyricWord(
                text = char.toString(),
                startMs = startMs + (duration * (index.toDouble() / chars.size)).roundToLong(),
                endMs = startMs + (duration * ((index + 1).toDouble() / chars.size)).roundToLong(),
            )
        }
    }

    private fun tokenWords(tokens: List<String>, startMs: Long, endMs: Long): List<ParsedLyricWord> {
        val duration = endMs - startMs
        return tokens.mapIndexed { index, token ->
            ParsedLyricWord(
                text = token,
                startMs = startMs + (duration * (index.toDouble() / tokens.size)).roundToLong(),
                endMs = startMs + (duration * ((index + 1).toDouble() / tokens.size)).roundToLong(),
            )
        }
    }

    private val DEFAULT_LINES: List<ParsedLyricLine> = listOf(
        ParsedLyricLine(
            startMs = 700,
            endMs = 3_600,
            text = "詩情を持たずとも、あなたを現実へと導くその神文の詩を紡ぐ。",
            translation = "编织那没有诗意，却能将你带到现实的神文之诗。",
            romanization = "Shijō o motazu tomo, anata o genjitsu e to michibiku sono shinbun no shi o tsumugu.",
            words = characterWords("詩情を持たずとも、あなたを現実へと導くその神文の詩を紡ぐ。", 700, 3_600),
        ),
        ParsedLyricLine(
            startMs = 4_200,
            endMs = 7_200,
            text = "Weave that prosaic divine poem that leads you to reality.",
            translation = "编织那没有诗意，却能将你带到现实的神文之诗。",
            romanization = "Weave that prosaic divine poem that leads you to reality.",
            words = tokenWords(
                listOf("Weave", "that", "prosaic", "divine", "poem", "that", "leads", "you", "to", "reality."),
                4_200,
                7_200,
            ),
        ),
        ParsedLyricLine(
            startMs = 7_800,
            endMs = 10_900,
            text = "Tisse ce poème divin sans poésie qui te mène au réel.",
            translation = "编织那没有诗意，却能将你带到现实的神文之诗。",
            romanization = "Tisse ce poème divin sans poésie qui te mène au réel.",
            words = tokenWords(
                listOf("Tisse", "ce", "poème", "divin", "sans", "poésie", "qui", "te", "mène", "au", "réel."),
                7_800,
                10_900,
            ),
        ),
        ParsedLyricLine(
            startMs = 11_500,
            endMs = 14_400,
            text = "编织那没有诗意，却能将你带到现实的神文之诗。",
            translation = "编织那没有诗意，却能将你带到现实的神文之诗。",
            romanization = "Biānzhī nà méiyǒu shīyì, què néng jiāng nǐ dài dào xiànshí de shénwén zhī shī.",
            words = characterWords("编织那没有诗意，却能将你带到现实的神文之诗。", 11_500, 14_400),
        ),
    )

    private val RESERVED_LINES: List<ParsedLyricLine> = listOf(
        ParsedLyricLine(
            startMs = 0,
            endMs = 3_100,
            text = "You and the others who think",
            translation = "你和那些自以为如此的人",
            romanization = "You and the others who think",
            words = tokenWords(listOf("You", "and", "the", "others", "who", "think"), 0, 3_100),
        ),
        ParsedLyricLine(
            startMs = 3_600,
            endMs = 6_900,
            text = "真実のために生きていると思う人たち、",
            translation = "那些自以为为真理而活的人，",
            romanization = "Shinjitsu no tame ni ikite iru to omou hitotachi,",
            words = characterWords("真実のために生きていると思う人たち、", 3_600, 6_900),
        ),
        ParsedLyricLine(
            startMs = 7_400,
            endMs = 10_300,
            text = "et, par extension, qui aiment",
            translation = "并因此爱上一切……",
            romanization = "et, par extension, ki em",
            words = tokenWords(listOf("et,", "par", "extension,", "qui", "aiment"), 7_400, 10_300),
        ),
        ParsedLyricLine(
            startMs = 10_800,
            endMs = 13_600,
            text = "一切冰冷的事物。",
            translation = "all that is cold.",
            romanization = "Yīqiè bīnglěng de shìwù.",
            words = characterWords("一切冰冷的事物。", 10_800, 13_600),
        ),
    )

    val DEFAULT = Sample(
        id = "default",
        title = "神文之诗",
        lyrics = ParsedLyrics(lines = DEFAULT_LINES, isWordByWord = true),
        loopDurationMs = 14_400,
    )

    val RESERVED = Sample(
        id = "reserved",
        title = "野芝麻",
        lyrics = ParsedLyrics(lines = RESERVED_LINES, isWordByWord = true),
        loopDurationMs = 13_600,
    )

    /** 上游 `posterTime`：第二行（无第二行则第一行）的 60% 处，此时所有样式都有字在屏上。 */
    fun posterTimeMs(sample: Sample): Long {
        val line = sample.lyrics.lines.getOrNull(1) ?: sample.lyrics.lines.firstOrNull() ?: return 0L
        return line.startMs + ((line.endMs - line.startMs) * 0.6).roundToLong()
    }
}
