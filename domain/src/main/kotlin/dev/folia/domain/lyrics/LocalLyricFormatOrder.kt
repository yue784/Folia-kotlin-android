package dev.folia.domain.lyrics

/**
 * 本地 sidecar 歌词文件的**扩展名**优先级。对应上游 `localLyricFormatOrder.ts` 的
 * `LocalLyricFileFormat` / `DEFAULT_LOCAL_LYRIC_FORMAT_ORDER` / `getLocalLyricFilePriority`。
 *
 * 注意：这里按扩展名排，不是按 [LyricFormat]——增强 LRC 与普通 LRC 共用 `.lrc`。
 * `.fia`（Folia 自有导出）永远排在所有可排序格式之前（优先级 -1）。
 */
enum class LocalLyricFileFormat(val extension: String) {
    LRC("lrc"),
    VTT("vtt"),
    TTML("ttml"),
    QRC("qrc"),
    YRC("yrc"),
    KRC("krc"),
    ;

    companion object {
        fun fromExtension(extension: String): LocalLyricFileFormat? =
            entries.firstOrNull { it.extension == extension.lowercase() }
    }
}

object LocalLyricFormatOrder {

    /** 与上游 `DEFAULT_LOCAL_LYRIC_FORMAT_ORDER` 同序。 */
    val DEFAULT: List<LocalLyricFileFormat> = listOf(
        LocalLyricFileFormat.LRC,
        LocalLyricFileFormat.VTT,
        LocalLyricFileFormat.TTML,
        LocalLyricFileFormat.QRC,
        LocalLyricFileFormat.YRC,
        LocalLyricFileFormat.KRC,
    )

    /**
     * 照搬 `normalizeLocalLyricFormatOrder`：去掉未知与重复项，再按默认顺序补齐缺失项。
     * 任何一项都不会丢——保证优先级表永远覆盖全部格式。
     */
    fun normalize(order: List<LocalLyricFileFormat>): List<LocalLyricFileFormat> {
        val result = ArrayList<LocalLyricFileFormat>(DEFAULT.size)
        order.forEach { format ->
            if (!result.contains(format)) result.add(format)
        }
        DEFAULT.forEach { format ->
            if (!result.contains(format)) result.add(format)
        }
        return result
    }

    /** 照搬 `isSameLocalLyricFormatOrder`。 */
    fun isSame(left: List<LocalLyricFileFormat>, right: List<LocalLyricFileFormat>): Boolean =
        left.size == right.size && left.indices.all { left[it] == right[it] }

    /**
     * 照搬 `getLocalLyricFilePriority`：`fia` → -1（最高）；在 order 里 → 其下标；
     * 否则 `Int.MAX_VALUE`（最末）。翻译文件 `.t.lrc` / `.t.vtt` 与基格式同优先级。
     */
    fun priorityOf(fileName: String, order: List<LocalLyricFileFormat>): Int {
        val extension = fileName.lowercase().substringAfterLast('.', "")
        if (extension == "fia") return -1
        val format = LocalLyricFileFormat.fromExtension(extension) ?: return Int.MAX_VALUE
        val index = order.indexOf(format)
        return if (index == -1) Int.MAX_VALUE else index
    }
}
