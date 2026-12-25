package dev.folia.domain.model

/**
 * Folia 聚合歌单（G7 的升级形态）。
 *
 * 与旧的 `Playlist`（只有 `trackIds: List<String>`）的区别，也是这次重做它的理由：
 *  - 旧模型的每一首歌都必须是**本地曲库**里的 id；在线歌根本存不进去；
 *  - 旧模型没有条目时间、没有来源、没有稳定去重键，导入导出只能丢成一行 id 列表。
 *
 * 新模型把「条目」作为一等公民：本地与在线歌可以混在同一张歌单里，每条都有稳定 key
 * （`local:<trackId>` / `online:<providerId>:<mediaId>`）用于去重与排序；在线条目带一份
 * **显示快照**，来源停用或账号退出后歌单仍能显示歌名封面，只是暂时取不到流。
 */
sealed interface PlaylistEntryRef {
    /** 稳定身份：去重、排序、删除都按它，不按歌名猜。 */
    val key: String

    /** 本地曲库条目：只存 id，曲目本体仍从曲库解析（重扫后不会变成悬空对象）。 */
    data class Local(val trackId: String) : PlaylistEntryRef {
        override val key: String get() = "local:$trackId"
    }

    /**
     * 在线条目。
     *
     * [providerData] 是取流时平台要的附带数据（酷狗要 hash、QQ 要 albumAudioId 等），
     * 与 `PlaybackSourceRef.Online` 的 providerData 同一份语义。
     * [title] / [artist] 等是显示快照：没有它们，账号一退出歌单就只剩一串 id。
     */
    data class Online(
        val providerId: String,
        val mediaId: String,
        val title: String,
        val artist: String,
        val album: String = "",
        val coverUrl: String? = null,
        val durationMs: Long = 0L,
        val providerData: Map<String, String> = emptyMap(),
    ) : PlaylistEntryRef {
        override val key: String get() = "online:$providerId:$mediaId"
    }
}

/** 歌单里的一条。 */
data class FoliaPlaylistEntry(
    val ref: PlaylistEntryRef,
    /** 加入时间（epoch 毫秒）。用于「最近添加」排序与导出。 */
    val addedAt: Long,
    /** 跟着原歌单转存/刷新进来的；用户自己加的为 false。 */
    val fromOrigin: Boolean = false,
)

/** 这张歌单是从哪个平台的哪张歌单转存来的；自己建的没有。 */
data class FoliaPlaylistOrigin(
    val providerId: String,
    val collectionId: String,
    val name: String,
    val savedAt: Long,
    /** `playlist` / `album`。 */
    val collectionType: String = "playlist",
)

/**
 * 一张完整的歌单（含全部条目）。
 *
 * [isFavorite] 的「我喜欢的音乐」是固定的那一张：不能删、不能改名。它的 id 是
 * [FAVORITE_ID]，第一次打开歌单页时自动建出来。
 */
data class FoliaPlaylist(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavorite: Boolean = false,
    val origin: FoliaPlaylistOrigin? = null,
    val entries: List<FoliaPlaylistEntry> = emptyList(),
) {
    val entryCount: Int get() = entries.size

    /** 自动封面：第一条带封面的在线条目。本地条目没有封面地址，由 UI 走曲库封面。 */
    val coverUrl: String? get() = entries.firstNotNullOfOrNull { entry ->
        (entry.ref as? PlaylistEntryRef.Online)?.coverUrl?.takeIf { it.isNotBlank() }
    }

    companion object {
        /** 「我喜欢的音乐」固定 id。 */
        const val FAVORITE_ID = "folia_favorite"

        fun favorite(now: Long = System.currentTimeMillis()): FoliaPlaylist = FoliaPlaylist(
            id = FAVORITE_ID,
            name = "我喜欢的音乐",
            createdAt = now,
            updatedAt = now,
            isFavorite = true,
        )
    }
}

/** 歌单列表用的摘要：不含条目，列表页不必把上千条读进内存。 */
data class FoliaPlaylistSummary(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavorite: Boolean,
    val entryCount: Int,
    val coverUrl: String? = null,
    /** 第一条本地曲目 id：本地歌单没有远端封面，UI 按它去曲库取专辑封面。 */
    val coverLocalTrackId: String? = null,
    val origin: FoliaPlaylistOrigin? = null,
    /**
     * 列表里的自定义位置（从 0 起；越小越靠前）。
     *
     * 只有非收藏歌单参与用户重排；收藏歌单固定排在它们前面，不受这个值影响。
     * 旧版本没有这一列，迁移时按原来的「收藏置顶、更新时间倒序」回填。
     */
    val position: Int = 0,
) {
    fun toPlaylist(): FoliaPlaylist = FoliaPlaylist(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isFavorite = isFavorite,
        origin = origin,
    )
}

/** 往歌单加一批歌的结果。 */
data class PlaylistAddResult(
    val added: Int,
    val duplicates: Int,
)

/**
 * 在线歌曲 → 歌单条目。
 *
 * 快照字段（歌名、歌手、封面、时长）在这里一次取全：歌单要在离线、账号退出、
 * 音源被关掉之后仍能显示内容，不能等打开时再向平台要。
 */
fun onlineEntryOf(song: OnlineSong): PlaylistEntryRef.Online = PlaylistEntryRef.Online(
    providerId = song.sourceRef.providerId,
    mediaId = song.sourceRef.mediaId,
    title = song.name,
    artist = song.artistText,
    album = song.album?.name.orEmpty(),
    coverUrl = song.album?.coverUrl,
    durationMs = song.durationMs,
    providerData = song.sourceRef.providerData,
)

/**
 * 歌单条目 → 可播放的在线歌曲。
 *
 * 只重建取流需要的身份与显示字段；平台回查只看 `sourceRef`，歌名歌手只是兜底显示。
 * 本地条目没有对应的 `OnlineSong`，调用方按 [PlaylistEntryRef.Local] 走曲库。
 */
fun PlaylistEntryRef.Online.toOnlineSong(): OnlineSong = OnlineSong(
    id = mediaId,
    name = title,
    artists = listOf(OnlineArtist(name = artist)),
    album = album.takeIf { it.isNotBlank() }?.let { OnlineAlbum(name = it, coverUrl = coverUrl) },
    durationMs = durationMs,
    sourceRef = PlaybackSourceRef.Online(
        providerId = providerId,
        mediaId = mediaId,
        providerData = providerData,
    ),
)
