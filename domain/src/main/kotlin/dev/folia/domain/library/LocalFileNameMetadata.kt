package dev.folia.domain.library

/**
 * 文件名兜底解析：媒体库标签缺失时，从文件名里认出「歌手 / 标题」。
 *
 * 逐条对齐上游 `localMusicService.ts` 的 `extractMetadataFromFilename`：
 *  1. 去掉音频扩展名（mp3/flac/m4a/wav/ogg/opus/aac/alac/ape/wv/tta/wma/aif/aiff/caf/dsf/dff）；
 *  2. 去掉开头的 cue 切分序号（`01. ` / `01 - ` / `1-01 `）；
 *  3. 能按 `" - "` 正好切成两段 → 前段歌手、后段标题；
 *  4. 否则看最后一个 `-`（不能在首尾）→ 前段标题、后段歌手；
 *  5. 都不成立 → 整串当标题。
 *
 * 只在标签真的空着时使用：有标签就以标签为准，不要用文件名盖掉它。
 */
data class FileNameMetadata(val title: String, val artist: String?)

object LocalFileNameMetadata {

    private val KNOWN_AUDIO_EXTENSIONS = Regex(
        "\\.(mp3|flac|m4a|wav|ogg|opus|aac|alac|ape|wv|tta|wma|aif|aiff|caf|dsf|dff)$",
        RegexOption.IGNORE_CASE,
    )

    /** cue 切分产生的序号前缀，如 `01. `、`01 - `、`1-01 `。 */
    private val TRACK_INDEX_PREFIX = Regex("^\\d{1,3}(?:[-.]\\d{1,3})?(?:\\s*[-.]\\s*|\\s+)")

    fun parse(fileName: String): FileNameMetadata {
        val withoutExt = fileName.replace(KNOWN_AUDIO_EXTENSIONS, "")
        val name = withoutExt.replace(TRACK_INDEX_PREFIX, "")

        val parts = name.split(" - ")
        if (parts.size == 2) {
            return FileNameMetadata(
                title = parts[1].trim(),
                artist = parts[0].trim(),
            )
        }

        val lastDash = name.lastIndexOf('-')
        if (lastDash > 0 && lastDash < name.length - 1) {
            val before = name.substring(0, lastDash).trim()
            val after = name.substring(lastDash + 1).trim()
            if (before.isNotEmpty() && after.isNotEmpty()) {
                return FileNameMetadata(title = before, artist = after)
            }
        }

        return FileNameMetadata(title = name.trim(), artist = null)
    }
}
