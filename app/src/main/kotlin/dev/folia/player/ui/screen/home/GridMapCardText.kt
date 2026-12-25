package dev.folia.player.ui.screen.home

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.player.state.collection.LocalCollections

/**
 * 目录卡（GridMap）的文字规则（对应 major `directory/gridMapCardText.ts` 与 `GridMap.tsx` 的卡片文案）：
 * 纯函数，壁纸卡与列表行共用一份，避免两处各写一套「N 首 / N 张专辑」。
 */

/** 会话稳定的卡片 key：与导航栈的 `collectionKey` 同源规则（source|type|id）。 */
internal fun directoryDescriptorKey(descriptor: LibraryCollectionDescriptor.Local): String =
    "${descriptor.source.name}|${descriptor.type}|${descriptor.id}"

/** 卡片副标题：专辑显示歌手名 + 曲目数；歌手显示专辑数 + 曲目数。 */
internal fun directorySubtitle(descriptor: LibraryCollectionDescriptor.Local): String =
    when (descriptor.type) {
        LocalCollections.TYPE_ALBUM -> listOfNotNull(
            descriptor.description?.takeIf { it.isNotBlank() },
            "${descriptor.trackCount ?: 0} 首",
        ).joinToString(" · ")

        LocalCollections.TYPE_ARTIST ->
            "${descriptor.albumCount ?: 0} 张专辑 · ${descriptor.trackCount ?: 0} 首"

        else -> "${descriptor.trackCount ?: 0} 首"
    }

/** 卡片角标类型（fullBleed 的 detail 行，也用于筛选时按「专辑 / 歌手」找）。 */
internal fun directoryDetail(descriptor: LibraryCollectionDescriptor.Local): String =
    when (descriptor.type) {
        LocalCollections.TYPE_ALBUM -> "专辑"
        LocalCollections.TYPE_ARTIST -> "歌手"
        else -> ""
    }
