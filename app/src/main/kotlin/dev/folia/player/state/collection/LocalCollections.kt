package dev.folia.player.state.collection

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType

/**
 * 本地集合的构造规则（一侧对应 sonnet `gridViewCollectionAdapters.ts:69-79` `createLocalGridViewCollection`，
 * 一侧承担安卓没有「本地实体目录」时的替代聚合）。
 *
 * ## 为什么需要它
 * sonnet 的本地库有实体索引（`localLibraryIndex` / `localCatalogIndex`），专辑、歌手是**独立实体**，
 * 曲目通过 assignment 挂到实体上。kt 的本地库只有扁平的 [Track] 列表（MediaStore 直读），
 * 所以这里用曲目字段做等价聚合：
 * - 专辑 = 同一 `albumId` 的曲目（`albumId == -1` 时退回「专辑名 + 歌手」）；
 * - 歌手 = 同一 `artist` 名的曲目。
 *
 * 聚合结果是标准 [LibraryCollectionDescriptor.Local]，与首页卡打开的那一层**同一个类型**，
 * 因此可以直接压进同一个导航栈（契约 01 §6）。
 */
object LocalCollections {

    /**
     * 首页卡 → 栈描述符（`gridViewCollectionAdapters.ts:69-79`）。
     *
     * 在线歌单走 [LibraryCollectionDescriptor.Online]：它的曲目不在本地曲库里，
     * 但**仍然走同一个导航栈与同一套渲染**（网格主题铺网格、墙面主题铺墙）。
     * 之前把它挡在栈外、单独开一屏列表，等于给在线歌单造了第三个主题。
     */
    fun fromHomeCard(card: HomeCard): LibraryCollectionDescriptor {
        val providerId = card.providerId
        if (card.type == HomeCardType.ONLINE_ALBUM && !providerId.isNullOrBlank()) {
            val albumId = card.id.substringAfter(":album:", "").takeIf { it.isNotBlank() } ?: card.id
            return LibraryCollectionDescriptor.Online(
                id = OnlineCollectionViewModel.ALBUM_PREFIX + albumId,
                name = card.name,
                type = TYPE_ALBUM,
                providerId = providerId,
                coverUrl = card.coverUrl,
                description = card.description,
                trackCount = card.trackCount,
            )
        }
        val onlineType = card.type == HomeCardType.ONLINE_PLAYLIST || card.type == HomeCardType.ONLINE_DAILY
        if (onlineType && !providerId.isNullOrBlank()) {
            return LibraryCollectionDescriptor.Online(
                // 日推没有平台歌单 id，用固定值交给 `OnlineCollectionViewModel` 认出来改走 dailySongs()。
                id = if (card.type == HomeCardType.ONLINE_DAILY) {
                    HomeCardType.DAILY_PLAYLIST_ID
                } else {
                    card.id.removePrefix("online:$providerId:")
                },
                name = card.name,
                type = TYPE_PLAYLIST,
                providerId = providerId,
                coverUrl = card.coverUrl,
                description = card.description,
                trackCount = card.trackCount,
            )
        }
        return LibraryCollectionDescriptor.Local(
            id = card.id,
            name = card.name,
            type = card.type.toLocalType(),
            songIds = card.trackIds,
            isVirtual = card.isVirtual,
            coverAlbumId = card.coverAlbumId,
            description = card.description,
            trackCount = card.trackCount,
        )
    }

    /**
     * 某首歌所属的专辑（集合页里点「专辑名」、或歌手页里的专辑卡都走这里）。
     *
     * 同一专辑的判定：优先 `albumId`（MediaStore 的稳定数值 id）；`-1` 时退回「专辑名 + 歌手」，
     * 因为纯按专辑名会把不同歌手的同名专辑（如多位歌手的「Greatest Hits」）混成一张。
     */
    fun albumOf(track: Track, allTracks: List<Track>): LibraryCollectionDescriptor.Local {
        val songs = if (track.albumId >= 0) {
            allTracks.filter { it.albumId == track.albumId }
        } else {
            allTracks.filter { it.album == track.album && it.artist == track.artist }
        }
        return LibraryCollectionDescriptor.Local(
            id = "album:${if (track.albumId >= 0) track.albumId else "${track.artist}/${track.album}"}",
            name = track.album.ifBlank { "未知专辑" },
            type = TYPE_ALBUM,
            songIds = songs.map { it.id },
            coverAlbumId = track.albumId,
            description = track.artist,
            trackCount = songs.size,
        )
    }

    /** 某首歌的歌手（集合页/专辑页里点「歌手名」走这里）。 */
    fun artistOf(track: Track, allTracks: List<Track>): LibraryCollectionDescriptor.Local {
        val name = track.artist.ifBlank { "未知艺术家" }
        val songs = allTracks.filter { it.artist.ifBlank { "未知艺术家" } == name }
        // 歌手页的封面取「该歌手最近加入且带封面的那首」的专辑图（对齐 PC getLocalCoverUrl 的取向）。
        val cover = songs.filter { it.albumId >= 0 }.maxByOrNull { it.dateAddedSeconds }?.albumId ?: -1L
        return LibraryCollectionDescriptor.Local(
            id = "artist:$name",
            name = name,
            type = TYPE_ARTIST,
            songIds = songs.map { it.id },
            coverAlbumId = cover,
            trackCount = songs.size,
            albumCount = songs.map { if (it.albumId >= 0) it.albumId.toString() else it.album }.distinct().size,
        )
    }

    /**
     * 目录页的「全部集合」来源（sonnet `GridMap` 的 `items`）：所有专辑 + 所有歌手，
     * 各自按名称不区分大小写排序。目录页把这些铺成一张六边形墙，点卡压栈进对应集合。
     *
     * 专辑在前、歌手在后：与 sonnet 目录里「集合类型分组」的阅读顺序一致（本地库无歌单，
     * 故只有 album/artist 两类；文件夹不进目录，它是首页一级导航）。
     */
    fun allCollections(allTracks: List<Track>): List<LibraryCollectionDescriptor.Local> {
        val albums = albumsOf(allTracks.map { it.id }, allTracks)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        val artists = allArtists(allTracks)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        return albums + artists
    }

    /** 所有歌手（每个歌手名取一首代表曲目聚合，复用 [artistOf] 的封面/计数规则）。 */
    fun allArtists(allTracks: List<Track>): List<LibraryCollectionDescriptor.Local> =
        allTracks
            .groupBy { it.artist.ifBlank { "未知艺术家" } }
            .values
            .mapNotNull { group -> group.firstOrNull()?.let { artistOf(it, allTracks) } }

    /** 整个本地库（「全部歌曲」虚拟集合；`HomeCardType.ALL_SONGS` 与目录页「全部歌曲」共用）。 */
    fun allSongs(allTracks: List<Track>): LibraryCollectionDescriptor.Local =
        LibraryCollectionDescriptor.Local(
            id = "all-songs",
            name = "全部歌曲",
            type = TYPE_FOLDER,
            songIds = allTracks.map { it.id },
            isVirtual = true,
            trackCount = allTracks.size,
        )

    /**
     * 从曲目集合里抽出的歌手列表（歌手页的「专辑」区之外的补充：sonnet 歌手页展示专辑，
     * 这里给聚合所需的专辑分组）。
     */
    fun albumsOf(trackIds: List<String>, allTracks: List<Track>): List<LibraryCollectionDescriptor.Local> {
        val wanted = trackIds.toHashSet()
        val songs = allTracks.filter { it.id in wanted }
        val groups = LinkedHashMap<String, MutableList<Track>>()
        for (song in songs) {
            val key = if (song.albumId >= 0) "id:${song.albumId}" else "name:${song.artist}/${song.album}"
            groups.getOrPut(key) { mutableListOf() }.add(song)
        }
        return groups.values.map { group ->
            val first = group.first()
            LibraryCollectionDescriptor.Local(
                id = "album:${if (first.albumId >= 0) first.albumId else "${first.artist}/${first.album}"}",
                name = first.album.ifBlank { "未知专辑" },
                type = TYPE_ALBUM,
                songIds = group.map { it.id },
                coverAlbumId = first.albumId,
                description = first.artist,
                trackCount = group.size,
            )
        }
    }

    /** `LocalLibraryGroupType`（`types.ts:1734`）的取值。 */
    const val TYPE_FOLDER = "folder"
    const val TYPE_ALBUM = "album"
    const val TYPE_ARTIST = "artist"
    const val TYPE_PLAYLIST = "playlist"

    private fun HomeCardType.toLocalType(): String = when (this) {
        HomeCardType.ALL_SONGS, HomeCardType.FOLDER -> TYPE_FOLDER
        HomeCardType.ALBUM -> TYPE_ALBUM
        HomeCardType.ARTIST -> TYPE_ARTIST
        HomeCardType.PLAYLIST, HomeCardType.ONLINE_PLAYLIST, HomeCardType.ONLINE_DAILY -> TYPE_PLAYLIST
        HomeCardType.ONLINE_ALBUM -> TYPE_ALBUM
        // 私人 FM 不进集合栈：它是一段持续播放的队列，由 PlayerViewModel 起播后直接进电台形态。
        HomeCardType.PERSONAL_FM -> TYPE_PLAYLIST
    }
}
