package dev.folia.player.state.collection

import androidx.compose.runtime.saveable.Saver
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.navigation.CollectionNavigationSnapshot
import dev.folia.domain.navigation.CollectionOrigin

/**
 * 集合导航栈的跨进程保活编码（旋转屏幕 / 进程被回收后恢复）。
 *
 * 为什么要手写：`CollectionNavigationSnapshot` 是 domain 的纯数据类，没实现 Parcelable
 * （domain 不依赖 Android）。这里把它压成「`ArrayList<String>`，每项一层」，Bundle 原生支持，
 * 不引入序列化框架也不污染 domain。
 *
 * 注意：**只存渲染必需字段**，不存资源句柄（封面位图、分页游标）。恢复后由界面按 id 重新取，
 * 这与 sonnet 只存描述符、不存资源的取向一致（`collection.contract.ts:110-113`）。
 */
object CollectionNavSaver {

    private const val FIELD = '\u0001'
    private const val LIST = '\u0002'

    val Saver: Saver<CollectionNavigationSnapshot?, Map<String, Any>> = Saver(
        save = { snapshot ->
            if (snapshot == null) {
                mapOf("origin" to CollectionOrigin.HOME.name, "stack" to ArrayList<String>())
            } else {
                mapOf(
                    "origin" to snapshot.origin.name,
                    "stack" to ArrayList(snapshot.stack.map(::encode)),
                )
            }
        },
        restore = { saved ->
            val originName = saved["origin"] as? String ?: return@Saver null
            @Suppress("UNCHECKED_CAST")
            val raw = saved["stack"] as? List<String> ?: return@Saver null
            val origin = runCatching { CollectionOrigin.valueOf(originName) }.getOrDefault(CollectionOrigin.HOME)
            val stack = raw.mapNotNull(::decode)
            if (stack.isEmpty()) null else CollectionNavigationSnapshot(origin, stack)
        },
    )

    /** 一层 → 一行。顺序固定，解码按位置取，不做 key-value（省体积、快）。 */
    private fun encode(descriptor: LibraryCollectionDescriptor): String {
        val base = listOf(
            descriptor.source.name,
            descriptor.id,
            descriptor.name,
            descriptor.type,
            descriptor.description.orEmpty(),
            (descriptor.trackCount ?: -1).toString(),
            (descriptor.albumCount ?: -1).toString(),
            descriptor.coverUrl.orEmpty(),
            (descriptor.isVirtualFlag).toString(),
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
        )
        return base.joinToString(FIELD.toString()) { escape(it) }
    }

    private fun decode(line: String): LibraryCollectionDescriptor? {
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
            )
            "NAVIDROME" -> LibraryCollectionDescriptor.Navidrome(
                id = id,
                name = name,
                type = type,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
            )
            "CLOUD" -> LibraryCollectionDescriptor.Cloud(
                id = id,
                name = name,
                coverUrl = coverUrl,
                description = description,
                trackCount = trackCount,
                albumCount = albumCount,
            )
            else -> null
        }
    }

    private fun escape(value: String): String = value
        .replace('\u0003', '\u0004')
        .replace(FIELD, '\u0003')
        .replace(LIST, '\u0005')

    private fun unescape(value: String): String = value
        .replace('\u0005', LIST)
        .replace('\u0003', FIELD)
        .replace('\u0004', '\u0003')
}

/**
 * 「是不是虚拟集合」——描述符没有统一字段（只有 Local 有 `isVirtual`），
 * 这里给编码/渲染一个统一读取口，避免调用点写 `when`。
 */
private val LibraryCollectionDescriptor.isVirtualFlag: Boolean
    get() = this is LibraryCollectionDescriptor.Local && isVirtual
