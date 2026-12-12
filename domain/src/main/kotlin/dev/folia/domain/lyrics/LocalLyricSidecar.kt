package dev.folia.domain.lyrics

import dev.folia.domain.model.TimedLine

/** 解析结果降级为 UI 目前消费的行级歌词（`TimedLine`）。 */
fun ParsedLyrics.toTimedLines(): List<TimedLine> =
    lines.map { TimedLine(timeMs = it.startMs, text = it.text) }

/**
 * 本地 sidecar 歌词文件的识别与选取。对应上游 `localMusicService.ts` 的
 * `LYRIC_EXTENSIONS` / `TRANSLATION_LYRIC_EXTENSIONS` / `getSidecarLyricBasePath` 与
 * `getLocalLyricFilePriority` 的组合。
 *
 * 纯逻辑，不碰文件系统：输入「音频文件名 + 同目录文件名列表」，输出「该选哪个歌词文件」。
 * 真正的读写由 data 层完成。
 */
object LocalLyricSidecar {

    private val LYRIC_EXT = Regex("\\.(lrc|vtt|ttml|qrc|yrc|krc|fia)$", RegexOption.IGNORE_CASE)
    private val TRANSLATION_EXT = Regex("\\.t\\.(lrc|vtt)$", RegexOption.IGNORE_CASE)
    private val AUDIO_EXT =
        Regex("\\.(mp3|flac|m4a|aac|ogg|opus|wav|wma|ape|amr|alac|aiff|aif|dsf|dff|mka)$", RegexOption.IGNORE_CASE)

    /** 音频文件的基名：去掉音频扩展名。 */
    fun audioBase(fileName: String): String = fileName.replace(AUDIO_EXT, "")

    /** 歌词文件的基名：先去歌词扩展名，若还剩音频扩展名（`track.mp3.lrc`）再去一次。 */
    private fun lyricBase(fileName: String): String? {
        if (!LYRIC_EXT.containsMatchIn(fileName)) return null
        val withoutLyric = fileName.replace(LYRIC_EXT, "")
        return if (AUDIO_EXT.containsMatchIn(withoutLyric)) withoutLyric.replace(AUDIO_EXT, "") else withoutLyric
    }

    /** 翻译文件的基名：去掉 `.t.lrc` / `.t.vtt`。 */
    private fun translationBase(fileName: String): String? {
        if (!TRANSLATION_EXT.containsMatchIn(fileName)) return null
        val withoutTranslation = fileName.replace(TRANSLATION_EXT, "")
        return if (AUDIO_EXT.containsMatchIn(withoutTranslation)) {
            withoutTranslation.replace(AUDIO_EXT, "")
        } else {
            withoutTranslation
        }
    }

    /**
     * 属于该音频的**主歌词**候选，按格式优先级升序（越小越优先）。`fia` 恒在最前。
     * 翻译文件不参与主歌词选取。
     */
    fun lyricCandidates(
        audioFileName: String,
        siblingFileNames: List<String>,
        order: List<LocalLyricFileFormat>,
    ): List<String> {
        val audioBase = audioBase(audioFileName)
        return siblingFileNames
            .filter { !TRANSLATION_EXT.containsMatchIn(it) }
            .filter { lyricBase(it) == audioBase }
            .sortedWith(
                compareBy(
                    { LocalLyricFormatOrder.priorityOf(it, order) },
                    { it },
                ),
            )
    }

    /** 该音频的翻译歌词文件（`.t.lrc` / `.t.vtt`），取优先级最前的一个，没有则 null。 */
    fun translationCandidate(
        audioFileName: String,
        siblingFileNames: List<String>,
        order: List<LocalLyricFileFormat>,
    ): String? {
        val audioBase = audioBase(audioFileName)
        return siblingFileNames
            .filter { translationBase(it) == audioBase }
            .sortedWith(
                compareBy(
                    { LocalLyricFormatOrder.priorityOf(it, order) },
                    { it },
                ),
            )
            .firstOrNull()
    }
}
