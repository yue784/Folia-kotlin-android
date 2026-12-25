package dev.folia.player.state.home

import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import java.text.Collator
import java.util.Locale

/**
 * 本地曲库 → 首页卡片的纯函数投影。
 *
 * 逐条对齐 PC `library/core/home/localHomeModel.ts`：
 *  - 文件夹按父目录分组，最前面是虚拟「全部歌曲」卡（LOCAL_ALL_SONGS_ID）；
 *  - 专辑按 albumId（无 id 按专辑名）分组，描述取组内第一首的歌手；
 *  - 歌手按 artist 分组（「未知歌手」兜底）；
 *  - 组封面 = 组内「最近加入、带封面的那首」（getLocalCoverUrl：按 dateAdded 倒序找第一个有封面的）；
 *  - 组列表按名称排序（localeCompare → Collator）。
 *
 * 上下文无关、无 Android 依赖：可单测，任何 suite 复用。
 */

/** PC LOCAL_ALL_SONGS_ID：文件夹页签最前面那张虚拟「全部歌曲」卡。 */
const val LOCAL_ALL_SONGS_ID = "folder-__all-songs__"

/** 组封面：最近加入且带封面的那首歌的专辑（对齐 getLocalCoverUrl 的挑选规则）。 */
internal fun coverAlbumIdOf(songs: List<Track>): Long = songs
    .asSequence()
    .filter { it.albumId >= 0 }
    .maxByOrNull { it.dateAddedSeconds }
    ?.albumId
    ?: -1L

/** 名称排序：PC sortByName 用 localeCompare，安卓等价是系统 Collator。 */
private fun <T> sortedByName(items: Collection<T>, nameOf: (T) -> String): List<T> {
    val collator = Collator.getInstance(Locale.getDefault())
    return items.sortedWith(compareBy(collator) { nameOf(it) })
}

fun buildFolderCards(tracks: List<Track>): List<HomeCard> {
    if (tracks.isEmpty()) return emptyList()
    val byFolder = LinkedHashMap<String, MutableList<Track>>()
    tracks.forEach { track ->
        // PC：folderName 为空的歌不进文件夹组（但仍计入「全部歌曲」）。
        val path = track.folderPath
        if (path.isNotEmpty()) {
            byFolder.getOrPut(path) { mutableListOf() }.add(track)
        }
    }
    val folderCards = sortedByName(byFolder.entries, { it.key }).map { (path, songs) ->
        HomeCard(
            id = "folder-${path.hashCode()}",
            name = path,
            type = HomeCardType.FOLDER,
            trackIds = songs.map { it.id },
            trackCount = songs.size,
            description = path,
            coverAlbumId = coverAlbumIdOf(songs),
        )
    }
    // 虚拟「全部歌曲」卡置顶（对齐 localHomeModel 的 folderList.unshift）。
    return listOf(
        HomeCard(
            id = LOCAL_ALL_SONGS_ID,
            name = "全部歌曲",
            type = HomeCardType.ALL_SONGS,
            trackIds = tracks.map { it.id },
            trackCount = tracks.size,
            description = "全部歌曲",
            coverAlbumId = coverAlbumIdOf(tracks),
            isVirtual = true,
        ),
    ) + folderCards
}

fun buildAlbumCards(tracks: List<Track>): List<HomeCard> {
    if (tracks.isEmpty()) return emptyList()
    val byAlbum = LinkedHashMap<String, MutableList<Track>>()
    tracks.forEach { track ->
        val key = if (track.albumId >= 0) "id-${track.albumId}" else "name-${track.album}"
        byAlbum.getOrPut(key) { mutableListOf() }.add(track)
    }
    return sortedByName(byAlbum.values, { group ->
        group.firstOrNull()?.album.orEmpty().ifEmpty { "未知专辑" }
    }).map { songs ->
        val first = songs.first()
        HomeCard(
            id = "album-${if (first.albumId >= 0) first.albumId else first.album.hashCode()}",
            name = first.album.ifEmpty { "未知专辑" },
            type = HomeCardType.ALBUM,
            trackIds = songs.map { it.id },
            trackCount = songs.size,
            description = first.artist.ifEmpty { "未知歌手" },
            coverAlbumId = coverAlbumIdOf(songs),
        )
    }
}

fun buildArtistCards(tracks: List<Track>): List<HomeCard> {
    if (tracks.isEmpty()) return emptyList()
    val byArtist = LinkedHashMap<String, MutableList<Track>>()
    tracks.forEach { track ->
        byArtist.getOrPut(track.artist.ifEmpty { "未知歌手" }) { mutableListOf() }.add(track)
    }
    return sortedByName(byArtist.entries, { it.key }).map { (artist, songs) ->
        HomeCard(
            id = "artist-${artist.hashCode()}",
            name = artist,
            type = HomeCardType.ARTIST,
            trackIds = songs.map { it.id },
            trackCount = songs.size,
            coverAlbumId = coverAlbumIdOf(songs),
        )
    }
}

/**
 * Folia 组（聚合歌单，PC foliaHomeModel）：歌单卡。
 * 封面取歌单内第一首带封面的歌（安卓歌单无独立封面存储，见差异登记表 H1）。
 */
fun buildPlaylistCards(
    playlists: List<FoliaPlaylistSummary>,
    tracksById: Map<String, Track>,
): List<HomeCard> = playlists.map { playlist ->
    val localCover = playlist.coverLocalTrackId?.let(tracksById::get)?.albumId ?: -1L
    HomeCard(
        id = "playlist-${playlist.id}",
        name = playlist.name,
        type = HomeCardType.PLAYLIST,
        // 歌单卡点开走详情页（可能在线上千条），这里不带曲目 id。
        trackIds = emptyList(),
        trackCount = playlist.entryCount,
        // 第二行对齐 major `home.foliaPlaylist`：只写「歌单」（首数在卡片信息条里由 trackCount 显示）；
        // 收藏歌单保留「收藏歌单」——Bravais 的收藏歌单直达入口按这句文案兜底找卡。
        description = if (playlist.isFavorite) "收藏歌单" else "歌单",
        coverAlbumId = localCover,
        coverUrl = playlist.coverUrl,
        playlistId = playlist.id,
    )
}

/** 首页内容投影入口：曲库 + 歌单 → 四组卡片。 */
fun buildHomeContent(tracks: List<Track>, playlists: List<FoliaPlaylistSummary>): HomeContent {
    if (tracks.isEmpty() && playlists.isEmpty()) return HomeContent.Empty
    val tracksById = tracks.associateBy { it.id }
    return HomeContent.Ready(
        foliaCards = buildPlaylistCards(playlists, tracksById),
        folders = buildFolderCards(tracks),
        albums = buildAlbumCards(tracks),
        artists = buildArtistCards(tracks),
    )
}
