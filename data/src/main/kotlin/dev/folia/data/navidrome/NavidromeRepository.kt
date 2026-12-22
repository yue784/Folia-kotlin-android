package dev.folia.data.navidrome

import dev.folia.data.lyrics.LyricTextRules
import dev.folia.domain.lyrics.LyricFormatDetection
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.NavidromeStructuredLyrics
import dev.folia.domain.lyrics.toTimedLines
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineSearchProvider
import kotlinx.coroutines.flow.StateFlow

/**
 * Navidrome 这一层的门面：配置（读、测、存、清）与搜索/取流。
 *
 * 账户页签与设置页都只说这里；真正的协议细节在 [NavidromeClient]。
 */
class NavidromeRepository(
    private val store: NavidromeConfigStore,
    private val client: NavidromeClient = NavidromeClient(),
) {

    val state: StateFlow<NavidromeState> = store.state

    val usable: Boolean get() = store.state.value.usable

    fun config(): NavidromeConfig? = store.state.value.config

    /** 只测不存：设置页里"测试连接"按一下就得到结果，不悄悄改已保存的配置。 */
    suspend fun test(config: NavidromeConfig): NavidromePing = client.ping(config)

    /**
     * 测试并保存：连接成功才落盘（sonnet 的 `testNavidromeConnection` 就是"测试成功即保存"）。
     * 失败时不动已有配置——否则用户打错一个字，原本能用的服务器就被清掉了。
     */
    suspend fun testAndSave(config: NavidromeConfig): NavidromePing {
        val ping = client.ping(config)
        if (ping.ok) store.save(config, enabled = true)
        return ping
    }

    /** 登出（清密码、保留地址与用户名）。 */
    suspend fun signOut() = store.signOut()

    suspend fun markAuthExpired(expired: Boolean) = store.markAuthExpired(expired)

    suspend fun setEnabled(enabled: Boolean) = store.setEnabled(enabled)

    suspend fun clear() = store.clear()

    suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
        val config = config() ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "Navidrome 还没配置服务器",
            providerId = NavidromeClient.PROVIDER_ID,
        )
        if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
        val result = try {
            client.searchSongs(config, query.trim(), limit, offset)
        } catch (error: OnlineProviderError) {
            // 搜索是"登录态失效"的唯一真实信号（契约 07 §1.6）：服务器说 401 就把账户标过期，
            // 主页与账户页签据此换成「重新登录」。
            if (error.code == OnlineErrorCode.AUTH_REQUIRED) store.markAuthExpired(true)
            throw error
        }
        val songs = result.songs.map { it.toOnlineSong(config) }
        return OnlinePage(
            items = songs,
            total = null,
            hasMore = result.songs.size >= limit,
            nextOffset = offset + result.songs.size,
        )
    }

    /**
     * Navidrome 歌词：优先 OpenSubsonic `getLyricsBySongId` 结构化歌词（逐字/翻译/罗马音），
     * 拿不到再退旧 `getLyrics(artist, title)` 的纯文本并按内容嗅探解析。
     */
    suspend fun lyrics(song: OnlineSong): OnlineLyricsResult {
        val config = config() ?: return OnlineLyricsResult()
        val id = song.sourceRef.mediaId
        if (id.isNotBlank()) {
            val structured = runCatching { client.getStructuredLyrics(config, id) }.getOrNull()
            if (!structured.isNullOrEmpty()) {
                val parsed = NavidromeStructuredLyrics.parseCollection(structured)
                if (parsed != null && parsed.lines.isNotEmpty()) {
                    if (LyricTextRules.isPureMusicLyricLines(parsed.lines.map { it.text })) {
                        return OnlineLyricsResult(isPureMusic = true)
                    }
                    return OnlineLyricsResult(lyrics = parsed.toTimedLines(), parsed = parsed)
                }
            }
        }
        val artist = song.artists.firstOrNull()?.name.orEmpty()
        val legacy = runCatching { client.getLegacyLyrics(config, artist, song.name) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return OnlineLyricsResult()
        if (LyricTextRules.isPureMusicLyricText(legacy)) return OnlineLyricsResult(isPureMusic = true)
        val parsed = runCatching {
            LyricParsers.parse(legacy, LyricFormatDetection.detect(legacy))
        }.getOrNull() ?: return OnlineLyricsResult()
        if (parsed.lines.isEmpty()) return OnlineLyricsResult()
        return OnlineLyricsResult(lyrics = parsed.toTimedLines(), parsed = parsed)
    }

    /**
     * 账号收藏 / 自己的专辑（首页「专辑」页签）：Subsonic `getAlbumList2` 按字母序取一页。
     * 没配置或请求失败返回空页（首页一个页签不该把别的来源带空）。
     */
    suspend fun favoriteAlbums(limit: Int, offset: Int): OnlinePage<OnlineAlbum> {
        val config = config() ?: return OnlinePage(emptyList(), 0, false, offset)
        return runCatching {
            val albums = client.albumList(config, "alphabeticalByName", limit, offset)
            OnlinePage(
                items = albums.map { album ->
                    OnlineAlbum(
                        id = album.id,
                        name = album.name,
                        coverUrl = album.coverArt?.let { client.coverArtUrl(config, it, 512) },
                        artist = album.artist,
                        trackCount = album.trackCount,
                    )
                },
                total = null,
                hasMore = albums.size >= limit,
                nextOffset = offset + albums.size,
            )
        }.getOrElse { OnlinePage(emptyList(), 0, false, offset) }
    }

    /** 一张专辑的全部曲目（Subsonic `getAlbum`）。 */
    suspend fun albumSongs(albumId: String): List<OnlineSong> {
        val config = config() ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "Navidrome 还没配置服务器",
            providerId = NavidromeClient.PROVIDER_ID,
        )
        val (_, songs) = client.album(config, albumId)
        return songs.map { it.toOnlineSong(config) }
    }

    /** 账号可见的歌单（Subsonic `getPlaylists`）；没配置 / 失败返回空表。 */
    suspend fun playlists(): List<OnlinePlaylist> {
        val config = config() ?: return emptyList()
        return runCatching {
            client.playlists(config).map { playlist ->
                OnlinePlaylist(
                    id = playlist.id,
                    providerId = NavidromeClient.PROVIDER_ID,
                    name = playlist.name,
                    coverUrl = playlist.coverArt?.let { client.coverArtUrl(config, it, 512) },
                    trackCount = playlist.trackCount,
                    creator = playlist.owner,
                )
            }
        }.getOrElse { emptyList() }
    }

    /** 一份歌单的全部曲目（Subsonic `getPlaylist`）。 */
    suspend fun playlistSongs(playlistId: String): List<OnlineSong> {
        val config = config() ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "Navidrome 还没配置服务器",
            providerId = NavidromeClient.PROVIDER_ID,
        )
        val (_, songs) = client.playlist(config, playlistId)
        return songs.map { it.toOnlineSong(config) }
    }

    fun audioSource(song: OnlineSong): OnlineAudioSource? {
        val config = config() ?: return null
        val mediaId = song.sourceRef.mediaId
        if (mediaId.isBlank()) return null
        return OnlineAudioSource(
            url = client.streamUrl(config, mediaId),
            fetchedAt = System.currentTimeMillis(),
            // Subsonic 的 stream 地址带鉴权参数，不过期；这里给一个保守的空值。
            expiresAt = null,
            quality = song.sourceRef.variant ?: "standard",
        )
    }

    private fun NavidromeSong.toOnlineSong(config: NavidromeConfig): OnlineSong = OnlineSong(
        id = id,
        name = title,
        artists = listOf(OnlineArtist(id = artistId, name = artist)),
        album = album.takeIf { it.isNotBlank() }?.let {
            OnlineAlbum(
                id = albumId,
                name = it,
                coverUrl = coverArt?.let { art -> client.coverArtUrl(config, art) },
            )
        },
        durationMs = durationSec.toLong() * 1000L,
        sourceRef = PlaybackSourceRef.Online(
            providerId = NavidromeClient.PROVIDER_ID,
            mediaId = id,
            variant = "standard",
            providerData = buildMap {
                put("albumId", albumId.orEmpty())
                put("artistId", artistId.orEmpty())
                put("coverArt", coverArt.orEmpty())
                suffix?.let { put("suffix", it) }
            },
        ),
    )
}

/**
 * Navidrome 作为一个在线平台（`OnlineMusicProvider`）。
 *
 * 只声明搜索与播放：专辑/歌手浏览、红心、歌单这些 API 在 Subsonic 里都有，
 * 但这一版 UI 还没做对应页面——能力位开着就是给用户一个必然失败的入口（契约 01 §5）。
 */
class NavidromeProvider(private val repository: NavidromeRepository) : OnlineMusicProvider {

    override val id: String = NavidromeClient.PROVIDER_ID
    override val displayName: String = "Navidrome"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        userLibrary = true,
        playlists = true,
        albums = true,
    )

    /**
     * 账号歌单与收藏专辑（Subsonic `getPlaylists` / `getAlbumList2`）。
     * 没有配置服务器时返回空表，首页不会出现空白的 Navidrome 组。
     */
    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> = repository.playlists()

        override suspend fun playlistSongs(playlistId: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            val all = repository.playlistSongs(playlistId)
            val from = offset.coerceAtLeast(0)
            val items = all.drop(from).take(limit.coerceAtLeast(1))
            return OnlinePage(items, all.size, from + items.size < all.size, from + items.size)
        }

        override suspend fun favoriteAlbums(limit: Int, offset: Int): OnlinePage<OnlineAlbum> =
            repository.favoriteAlbums(limit, offset)

        override suspend fun albumSongs(albumId: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            val all = repository.albumSongs(albumId)
            val from = offset.coerceAtLeast(0)
            val items = all.drop(from).take(limit.coerceAtLeast(1))
            return OnlinePage(items, all.size, from + items.size < all.size, from + items.size)
        }
    }

    /** 没配置服务器就不出现在搜索来源里（设置页仍能配置它）。 */
    override val isReadyForUse: Boolean get() = repository.usable

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> =
            repository.searchSongs(query, limit, offset)
    }

    /** OpenSubsonic `getLyricsBySongId` 结构化歌词（逐字/翻译/罗马音），旧 `getLyrics` 兜底。 */
    override val lyrics: OnlineLyricsProvider? = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult = repository.lyrics(song)
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? =
            repository.audioSource(song) ?: throw OnlineProviderError(
                code = OnlineErrorCode.UNAVAILABLE,
                message = "Navidrome 服务器未配置或曲目 id 为空",
                providerId = id,
            )
    }
}
