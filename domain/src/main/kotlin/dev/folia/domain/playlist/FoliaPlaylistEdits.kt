package dev.folia.domain.playlist

import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.PlaylistAddResult
import dev.folia.domain.model.PlaylistEntryRef

/**
 * 歌单的纯编辑函数：加歌、删歌、移动、改名。
 *
 * 全部无副作用、输入输出都是不可变对象，方便单测，也让 ViewModel 只负责「把结果交给仓储」。
 * 去重按 [PlaylistEntryRef.key]，不按歌名：同一首歌换了音源仍然是两首（不同来源可能音质
 * 不同），但同一个来源的同一首不会重复。
 */
object FoliaPlaylistEdits {

    /**
     * 追加一批歌。
     *
     * 同一批里重复的只算一次；已经在歌单里的算 duplicate。新条目加在末尾（歌单顺序即播放顺序，
     * 插入到中间会让「刚加的歌找不到了」）。
     */
    fun add(
        playlist: FoliaPlaylist,
        refs: List<PlaylistEntryRef>,
        now: Long = System.currentTimeMillis(),
        fromOrigin: Boolean = false,
    ): Pair<FoliaPlaylist, PlaylistAddResult> {
        if (refs.isEmpty()) return playlist to PlaylistAddResult(added = 0, duplicates = 0)
        val existing = playlist.entries.mapTo(HashSet()) { it.ref.key }
        var added = 0
        var duplicates = 0
        val appended = ArrayList<FoliaPlaylistEntry>(refs.size)
        refs.forEach { ref ->
            if (ref.key in existing) {
                duplicates++
            } else {
                existing += ref.key
                appended += FoliaPlaylistEntry(ref = ref, addedAt = now, fromOrigin = fromOrigin)
                added++
            }
        }
        if (appended.isEmpty()) return playlist to PlaylistAddResult(0, duplicates)
        return playlist.copy(
            entries = playlist.entries + appended,
            updatedAt = now,
        ) to PlaylistAddResult(added = added, duplicates = duplicates)
    }

    fun remove(playlist: FoliaPlaylist, key: String, now: Long = System.currentTimeMillis()): FoliaPlaylist {
        val next = playlist.entries.filterNot { it.ref.key == key }
        if (next.size == playlist.entries.size) return playlist
        return playlist.copy(entries = next, updatedAt = now)
    }

    /** 上移 / 下移一条。越界时原样返回，不抛错（按钮在两端本来就会置灰，这里只是兜底）。 */
    fun move(
        playlist: FoliaPlaylist,
        from: Int,
        to: Int,
        now: Long = System.currentTimeMillis(),
    ): FoliaPlaylist {
        if (from !in playlist.entries.indices || to !in playlist.entries.indices || from == to) return playlist
        val list = playlist.entries.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        return playlist.copy(entries = list, updatedAt = now)
    }

    /** 改名。「我喜欢的音乐」不允许改名——它是固定槽位，改了名下次就认不出来。 */
    fun rename(
        playlist: FoliaPlaylist,
        name: String,
        now: Long = System.currentTimeMillis(),
    ): FoliaPlaylist {
        val trimmed = name.trim()
        if (playlist.isFavorite || trimmed.isEmpty() || trimmed == playlist.name) return playlist
        return playlist.copy(name = trimmed, updatedAt = now)
    }
}
