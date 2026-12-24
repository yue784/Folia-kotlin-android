package dev.folia.domain.model

/**
 * [LibraryCollectionDescriptor] 的行式编解码（纯函数，便于单测与跨进程 / 落盘共用）。
 *
 * 原先只在 app 层的 `CollectionNavSaver` 里（`rememberSaveable` 旋转 / 进程恢复用）；
 * 「定位正在播放」的来源（[dev.folia.domain.locator.PlaybackSource]）也要把它写进磁盘，
 * 两处必须用同一份格式，所以把编码规则收在 domain。
 *
 * 顺序固定，解码按位置取，不做 key-value（省体积、快）；只存渲染与导航必需字段，
 * 不存资源句柄（封面位图、分页游标）。
 */
object LibraryCollectionCodec {

    private const val FIELD = '\u0001'
    private const val LIST = '\u0002'
    private const val ESC_FIELD = '\u0003'
    private const val ESC_FIELD_SRC = '\u0004'
    private const val ESC_LIST = '\u0005'

    /** 一层 → 一行。 */
    fun encode(descriptor: LibraryCollectionDescriptor): String {
        val base = listOf(
            descriptor.source.name,
            descriptor.id,
            descriptor.name,
            descriptor.type,
            descriptor.description.orEmpty(),
            (descriptor.trackCount ?: -1).toString(),
            (descriptor.albumCount ?: -1).toString(),
            descriptor.coverUrl.orEmpty(),
            descriptor.isVirtualFlag.toString(),
            when (descriptor) {
                is LibraryCollectionDescriptor.Local -> descriptor.songIds.joinToString(LIST.toString())
                else -> ""
            },
            when (descriptor) {
                is LibraryCollectionDescriptor.Local -> descriptor.coverAlbumId.toString()
                else -> "-1"
            },
            when (descriptor) {
                is LibraryCollectionDescriptor.Online -> descriptor.providerId
                else -> ""
            },
            descriptor.isOwned?.toString().orEmpty(),
            descriptor.isLiked?.toString().orEmpty(),
        )
        return base.joinToString(FIELD.toString(), transform = ::escape)
    }

    /** 一行 → 一层；格式不对返回 null（旧版本或损坏的存档）。 */
    fun decode(line: String): LibraryCollectionDescriptor? {
        val parts = line.split(FIELD).map(::unescape)
        if (parts.size < 12) return null
        val sourceName = parts[0]
        val id = parts[1]
        val name = parts[2]
        val type = parts[3]
        val description = parts[4].ifEmpty { null }
        val trackCount = parts[5].toIntOrNull()?.takeIf { it >= 0 }
        val albumCount = parts[6].toIntOrNull()?.takeIf { it >= 0 }
        val coverUrl = parts[7].ifEmpty { null }
        val isVirtual = parts[8].toBoolean()
        val songIds = if (parts[9].isEmpty()) emptyList() else parts[9].split(LIST)
        val coverAlbumId = parts[10].toLongOrNull() ?: -1L
        val providerId = parts[11]
        val isOwned = parts.getOrNull(12)?.toBooleanStrictOrNull()
        val isLiked = parts.getOrNull(13)?.toBooleanStrictOrNull()

        return when (sourceName) {
            "LOCAL" -> LibraryCollectionDescriptor.Local(
                id = id,
                name = name,
                type = type,
                songIds = songIds,
                isVirtual = isVirtual,
                coverAlbumId = coverAlbumId,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
                isOwned = isOwned,
                isLiked = isLiked,
            )
            "ONLINE" -> LibraryCollectionDescriptor.Online(
                id = id,
                name = name,
                type = type,
                providerId = providerId,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
                isOwned = isOwned,
                isLiked = isLiked,
            )
            "NAVIDROME" -> LibraryCollectionDescriptor.Navidrome(
                id = id,
                name = name,
                type = type,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
                isOwned = isOwned,
                isLiked = isLiked,
            )
            "CLOUD" -> LibraryCollectionDescriptor.Cloud(
                id = id,
                name = name,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
                isOwned = isOwned,
                isLiked = isLiked,
            )
            else -> null
        }
    }

    private fun escape(value: String): String = value
        .replace(ESC_FIELD, ESC_FIELD_SRC)
        .replace(FIELD, ESC_FIELD)
        .replace(LIST, ESC_LIST)

    private fun unescape(value: String): String = value
        .replace(ESC_LIST, LIST)
        .replace(ESC_FIELD, FIELD)
        .replace(ESC_FIELD_SRC, ESC_FIELD)
}

/** 「是不是虚拟集合」——描述符没有统一字段（只有 Local 有 `isVirtual`）。 */
private val LibraryCollectionDescriptor.isVirtualFlag: Boolean
    get() = this is LibraryCollectionDescriptor.Local && isVirtual
