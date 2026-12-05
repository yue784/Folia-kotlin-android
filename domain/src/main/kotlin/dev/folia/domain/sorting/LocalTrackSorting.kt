package dev.folia.domain.sorting

import dev.folia.domain.model.Track

/**
 * 本地曲目的排序规则（sonnet `utils/localSongSorting.ts` 的 Android 等价）。
 *
 * 三条排序键与两个方向逐字对齐：文件名、修改时间、音轨号；默认「文件名 / 升序」。
 * 只有**文件夹形态的本地集合**（含虚拟的「全部歌曲」）用这套规则——专辑页保留唱片自身的
 * 音轨顺序，歌单保留自定义顺序，这与 sonnet `supportsLocalTrackSorting` 的门槛一致。
 *
 * 比较全部落在 [Track] 已带的文件事实上（`fileName` / `modifiedSeconds` / `trackNumber`），
 * 排序本身不碰 IO，因此可以纯函数单测。
 */
enum class LocalSortField(val id: String, val label: String) {
    FILE_NAME("fileName", "文件名"),
    MODIFIED("fileLastModified", "修改时间"),
    ALBUM_TRACK("albumTrack", "音轨号"),
    ;

    companion object {
        /** 未知 / 空值退回 sonnet 的默认项（fileName），不抛错。 */
        fun fromId(id: String?): LocalSortField = entries.firstOrNull { it.id == id } ?: FILE_NAME
    }
}

enum class SortDirection(val id: String, val label: String) {
    ASC("asc", "升序"),
    DESC("desc", "降序"),
    ;

    fun reversed(): SortDirection = if (this == ASC) DESC else ASC

    companion object {
        fun fromId(id: String?): SortDirection = if (id == DESC.id) DESC else ASC
    }
}

/**
 * 两首歌在给定排序项下的先后（<0 表示 left 在前）。
 *
 * 「没有值」不是「值为 0」：缺音轨号的曲子两个方向都沉底，否则反转方向会让它冒到最前面。
 */
fun compareLocalTracks(
    left: Track,
    right: Track,
    field: LocalSortField,
    direction: SortDirection,
): Int = when (field) {
    LocalSortField.ALBUM_TRACK -> compareByAlbumTrack(left, right, direction)
    LocalSortField.MODIFIED -> orient(compareByModified(left, right), direction)
    LocalSortField.FILE_NAME -> orient(compareByFileName(left, right), direction)
}

/** 稳定排序；相等项保持调用方给的原始顺序（专辑音轨序 / 歌单自定义序不会被打乱）。 */
fun sortLocalTracks(
    tracks: List<Track>,
    field: LocalSortField,
    direction: SortDirection,
): List<Track> = tracks.sortedWith { a, b -> compareLocalTracks(a, b, field, direction) }

/** 当前排序的一句话描述，命令面板的 detail 用。 */
fun describeLocalSort(field: LocalSortField, direction: SortDirection): String =
    "当前：${field.label} · ${direction.label}"

private fun orient(result: Int, direction: SortDirection): Int =
    if (direction == SortDirection.DESC) -result else result

/**
 * 音轨号排序：专辑组领先，音轨号只在同组内比（sonnet `compareLocalSongsByAlbumTrack`）。
 *
 * 无编号的沉底（两方向都沉底），归不到专辑的有编号文件同样沉底。
 */
private fun compareByAlbumTrack(left: Track, right: Track, direction: SortDirection): Int {
    val leftNumbered = left.trackNumber != null
    val rightNumbered = right.trackNumber != null
    if (leftNumbered != rightNumbered) return if (leftNumbered) -1 else 1

    if (!leftNumbered) return orient(compareByFileName(left, right), direction)

    val leftGrouped = left.album.isNotEmpty()
    val rightGrouped = right.album.isNotEmpty()
    if (leftGrouped != rightGrouped) return if (leftGrouped) -1 else 1

    return orient(
        firstNonZero(
            compareAlbumGroup(left, right),
            compareTrackPosition(left, right),
            compareByFileName(left, right),
        ),
        direction,
    )
}

private fun compareByModified(left: Track, right: Track): Int = firstNonZero(
    left.modifiedSeconds.compareTo(right.modifiedSeconds),
    compareByFileName(left, right),
)

/** 文件名 → 目录 二级比较（同名文件在不同目录时仍能给出确定顺序）。 */
private fun compareByFileName(left: Track, right: Track): Int = firstNonZero(
    NaturalText.compare(left.fileName, right.fileName),
    NaturalText.compare(left.folderPath, right.folderPath),
)

/** 专辑组：先按名字排，同名再按专辑 id（同名不同版的两张唱片不会混在一起）。 */
private fun compareAlbumGroup(left: Track, right: Track): Int = firstNonZero(
    NaturalText.compare(left.album, right.album),
    left.albumId.compareTo(right.albumId),
)

private fun compareTrackPosition(left: Track, right: Track): Int =
    (left.trackNumber ?: 0).compareTo(right.trackNumber ?: 0)

private fun firstNonZero(vararg values: Int): Int = values.firstOrNull { it != 0 } ?: 0

/**
 * 自然序文本比较（对应 `Intl.Collator(undefined, { numeric: true, sensitivity: 'base' })`）：
 * 数字段按数值比（`Track 2` 在 `Track 10` 之前），其余文本忽略大小写。
 *
 * 只覆盖排序需要的近似语义，不做完整 ICU 折叠：拉丁字母与数字的组合下与浏览器结果一致。
 */
internal object NaturalText {

    fun compare(left: String, right: String): Int {
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            val leftDigit = left[i].isDigit()
            val rightDigit = right[j].isDigit()
            if (leftDigit && rightDigit) {
                val leftEnd = digitEnd(left, i)
                val rightEnd = digitEnd(right, j)
                val leftNumber = left.substring(i, leftEnd).trimStart('0')
                val rightNumber = right.substring(j, rightEnd).trimStart('0')
                val byLength = leftNumber.length.compareTo(rightNumber.length)
                if (byLength != 0) return byLength
                val byDigits = leftNumber.compareTo(rightNumber)
                if (byDigits != 0) return byDigits
                i = leftEnd
                j = rightEnd
            } else {
                val leftEnd = textEnd(left, i)
                val rightEnd = textEnd(right, j)
                val byText = left.substring(i, leftEnd)
                    .compareTo(right.substring(j, rightEnd), ignoreCase = true)
                if (byText != 0) return byText
                i = leftEnd
                j = rightEnd
            }
        }
        // 一方是另一方的前缀：剩下的部分越长越靠后（"Track" < "Track 2"）。
        return (left.length - i).compareTo(right.length - j)
    }

    private fun digitEnd(text: String, start: Int): Int {
        var index = start
        while (index < text.length && text[index].isDigit()) index++
        return index
    }

    private fun textEnd(text: String, start: Int): Int {
        var index = start
        while (index < text.length && !text[index].isDigit()) index++
        return index
    }
}
