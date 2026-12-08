package dev.folia.player.state.collection

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType

/**
 * 栈描述符 → 既有渲染入口参数的适配。
 *
 * ## 为什么还要 HomeCard
 * `CollectionScreen` / `BravaisCollectionScreen` 是**已有并已验证**的渲染层，入参是 [HomeCard]
 * （首页卡的视图模型）。契约要求「不砍已有功能」，所以这里不改它们的签名，而是把栈顶描述符
 * 适配成同一形状——两个页面因此能同时被「首页卡打开」和「栈内跳转打开」复用，
 * 不会出现两套集合页。
 *
 * ## 不是把两个概念合并
 * [LibraryCollectionDescriptor] 仍是导航栈的唯一载荷（判等、面包屑都用它）；
 * [HomeCard] 只是这一层「渲染入参」的临时投影，不参与任何导航判定（契约 04 §7 尾注）。
 */
fun LibraryCollectionDescriptor.toHomeCard(): HomeCard = when (this) {
    is LibraryCollectionDescriptor.Online -> HomeCard(
        id = id,
        name = name,
        type = HomeCardType.ONLINE_PLAYLIST,
        // 在线曲目由 `OnlineCollectionViewModel` 现拉后在宿主里回填，描述符本身不存 id 表。
        trackIds = emptyList(),
        trackCount = trackCount ?: 0,
        description = description.orEmpty(),
        providerId = providerId,
        coverUrl = coverUrl,
    )

    else -> HomeCard(
        id = id,
        name = name,
        type = type.toHomeCardType(isVirtual = isVirtualOf()),
        trackIds = songIdsOf(),
        trackCount = trackCount ?: songIdsOf().size,
        description = description.orEmpty(),
        coverAlbumId = localCoverAlbumId(),
        isVirtual = isVirtualOf(),
    )
}

/** 这一层要渲染的曲目（按描述符里的顺序解析；解析不到的曲目跳过，不占位）。 */
fun LibraryCollectionDescriptor.resolveTracks(all: List<Track>): List<Track> {
    val ids = songIdsOf()
    if (ids.isEmpty()) return emptyList()
    val byId = all.associateBy { it.id }
    return ids.mapNotNull { byId[it] }
}

private fun LibraryCollectionDescriptor.songIdsOf(): List<String> =
    (this as? LibraryCollectionDescriptor.Local)?.songIds ?: emptyList()

private fun LibraryCollectionDescriptor.isVirtualOf(): Boolean =
    (this as? LibraryCollectionDescriptor.Local)?.isVirtual ?: false

private fun LibraryCollectionDescriptor.localCoverAlbumId(): Long =
    (this as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L

private fun String.toHomeCardType(isVirtual: Boolean): HomeCardType = when (this) {
    LocalCollections.TYPE_ALBUM -> HomeCardType.ALBUM
    LocalCollections.TYPE_ARTIST -> HomeCardType.ARTIST
    LocalCollections.TYPE_PLAYLIST -> HomeCardType.PLAYLIST
    else -> if (isVirtual) HomeCardType.ALL_SONGS else HomeCardType.FOLDER
}
