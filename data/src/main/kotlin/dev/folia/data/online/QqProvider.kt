package dev.folia.data.online

import dev.folia.data.lyrics.LyricCrypto
import dev.folia.data.lyrics.LyricTextRules
import dev.folia.domain.lyrics.LyricFormatDetection
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.toTimedLines
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineCoverProvider
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider
import org.json.JSONObject

/**
 * QQ 音乐平台适配。
 *
 * 与另外两个平台的区别：**登录是硬前提**。游客能搜（`ct=24`），但取流一定要
 * `qm_keyst`，歌单一律要 `uin`。所以未登录时：搜索照做，取流报 `auth-required`，
 * 歌单返回空表（首页墙按「这个平台还没有内容」处理）。
 *
 * 歌词：匿名精简客户端调 `musicu.fcg` 的 `GetPlayLyricInfo`（与上游 `qqLyricProvider`
 * 同一套 comm），返回 hex 密文，按 QRC 3DES 解密后得到 QRC（逐字）或普通 LRC，
 * 同时带翻译（`trans`）与罗马音（`roma`）。
 */
class QqProvider(
    private val session: QqSessionStore,
    /** 音质偏好由账号页维护；`null` 表示用默认档（取到哪档算哪档）。 */
    private val quality: () -> String = { "hires" },
) : OnlineMusicProvider {

    override val id: String = QqApi.PROVIDER_ID
    override val displayName: String = "QQ 音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        userLibrary = true,
        playlists = true,
        recommendations = true,
        dailySongs = true,
        personalFm = true,
        recommendedPlaylists = true,
    )

    override val lyrics: dev.folia.domain.repository.OnlineLyricsProvider? = object : dev.folia.domain.repository.OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
            val songId = song.sourceRef.providerData["songId"]?.toLongOrNull()
                ?: song.sourceRef.mediaId.toLongOrNull()
                ?: runCatching {
                    // 联想搜索兜底只带 mid 的歌：按 mid 补一次详情拿数字 songID。
                    QqApi.detail(QqHttp(), session.current()?.cookie.orEmpty(), song.sourceRef.mediaId)
                        ?.sourceRef?.providerData?.get("songId")?.toLongOrNull()
                }.getOrNull()
                ?: throw OnlineProviderError(
                    code = OnlineErrorCode.INVALID_RESPONSE,
                    message = "QQ 歌曲缺少数字 songID",
                    providerId = id,
                )
            if (song.sourceRef.mediaId.isBlank()) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.INVALID_RESPONSE,
                    message = "QQ 歌曲缺少 mid",
                    providerId = id,
                )
            }
            val param = JSONObject().apply {
                put("albumName", base64Utf8(song.album?.name.orEmpty()))
                put("crypt", 1)
                put("ct", 19)
                put("cv", 2111)
                put("interval", (song.durationMs / 1000).coerceAtLeast(0).coerceAtMost(10_000_000L))
                put("lrc_t", 0)
                put("qrc", 1)
                put("qrc_t", 0)
                put("roma", 1)
                put("roma_t", 0)
                put("singerName", base64Utf8(song.artists.joinToString(", ") { it.name }))
                put("songID", songId)
                put("songName", base64Utf8(song.name))
                put("trans", 1)
                put("trans_t", 0)
                put("type", 0)
            }
            val payload = JSONObject().apply {
                put("comm", liteComm())
                put(
                    "request",
                    JSONObject().apply {
                        put("module", "music.musichallSong.PlayLyricInfo")
                        put("method", "GetPlayLyricInfo")
                        put("param", param)
                    },
                )
            }
            val response = QqHttp().postJson(
                "https://u.y.qq.com/cgi-bin/musicu.fcg",
                payload.toString(),
                headers = mapOf("Content-Type" to "application/json"),
            )
            val body = runCatching { JSONObject(response.text) }.getOrNull()
                ?: return OnlineLyricsResult()
            val request = body.optJSONObject("request")
            if (body.optInt("code", -1) != 0 || request?.optInt("code", -1) != 0) {
                return OnlineLyricsResult()
            }
            val data = request.optJSONObject("data") ?: return OnlineLyricsResult()
            val lyricHex = data.optString("lyric").trim()
            if (lyricHex.isEmpty()) return OnlineLyricsResult()
            val lyric = runCatching { LyricCrypto.qrcDecrypt(lyricHex) }.getOrNull()
                ?: return OnlineLyricsResult()
            val trans = data.optString("trans").trim().takeIf { it.isNotEmpty() }
                ?.let { hex -> runCatching { LyricCrypto.qrcDecrypt(hex) }.getOrNull() }
                .orEmpty()
            val roma = data.optString("roma").trim().takeIf { it.isNotEmpty() }
                ?.let { hex -> runCatching { LyricCrypto.qrcDecrypt(hex) }.getOrNull() }
                .orEmpty()
            if (LyricTextRules.isPureMusicLyricText(lyric)) return OnlineLyricsResult(isPureMusic = true)
            val isQrc = lyric.contains('(') && lyric.contains(')') && Regex("\\[\\d+,\\d+]").containsMatchIn(lyric)
            if (!isQrc && !LRC_TIMED_LINE.containsMatchIn(lyric)) return OnlineLyricsResult()
            val parsed = runCatching {
                if (isQrc) {
                    LyricParsers.parseQrc(lyric, trans, roma)
                } else {
                    LyricParsers.parse(lyric, LyricFormatDetection.detect(lyric), trans, roma)
                }
            }.getOrNull() ?: return OnlineLyricsResult()
            if (parsed.lines.isEmpty()) return OnlineLyricsResult()
            return OnlineLyricsResult(lyrics = parsed.toTimedLines(), parsed = parsed)
        }
    }

    private fun base64Utf8(value: String): String =
        java.util.Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    /** 精简客户端匿名 comm（与上游 `qqLyricProvider.ts` 相同）。 */
    private fun liteComm(): JSONObject = JSONObject().apply {
        put("ct", 11)
        put("cv", "1003006")
        put("v", "1003006")
        put("os_ver", "15")
        put("phonetype", "24122RKC7C")
        put("rom", "Redmi/miro/miro:15/AE3A.240806.005/OS2.0.102.0.VOMCNXM:user/release-keys")
        put("tmeAppID", "qqmusiclight")
        put("nettype", "NETWORK_WIFI")
        put("udid", "0")
        put("uid", "0")
    }

    private companion object {
        val LRC_TIMED_LINE = Regex("^\\s*\\[\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?]", RegexOption.MULTILINE)
    }

    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> {
            val account = session.current() ?: return emptyList()
            return runCatching { QqApi.playlists(QqHttp(), account.cookie) }.getOrElse { emptyList() }
        }

        override suspend fun playlistDetail(playlistId: String): OnlinePlaylist? {
            val account = session.current() ?: return null
            return runCatching { QqApi.playlistDetail(QqHttp(), account.cookie, playlistId) }.getOrNull()
        }

        override suspend fun playlistSongs(
            playlistId: String,
            limit: Int,
            offset: Int,
        ): OnlinePage<OnlineSong> {
            val account = session.current() ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "请先在账户里登录 QQ 音乐",
                providerId = id,
            )
            return QqApi.playlistSongs(QqHttp(), account.cookie, playlistId, limit)
        }
    }

    /** 封面兜底：自建歌单的 `GetSongList` 常不带专辑封面，按 mid 补一次详情。 */
    override val covers: OnlineCoverProvider = object : OnlineCoverProvider {
        override suspend fun fillMissingCovers(songs: List<OnlineSong>): List<OnlineSong> {
            val cookie = session.current()?.cookie.orEmpty()
            return QqApi.fillCovers(QqHttp(), cookie, songs)
        }
    }

    /**
     * 推荐：每日 30 首 / 私人 FM / 推荐歌单。
     *
     * 三条都走 musicu，**登录后才有内容**（日推与私人 FM 是账号级推荐；只有推荐歌单
     * 匿名也能读）。未登录时日推与 FM 抛 `auth-required`，界面说「先登录」而不是「没有推荐」。
     */
    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {

        override suspend fun dailySongs(): List<OnlineSong> {
            val cookie = requireCookie()
            return QqApi.dailySongs(QqHttp(), cookie)
        }

        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> {
            val cookie = requireCookie()
            return QqApi.personalFm(QqHttp(), cookie)
                .filterNot { "${it.sourceRef.providerId}:${it.sourceRef.mediaId}" in exclude }
        }

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> =
            QqApi.recommendedPlaylists(QqHttp(), session.current()?.cookie.orEmpty(), limit)

        private fun requireCookie(): String = session.current()?.cookie?.takeIf { it.isNotBlank() }
            ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "请先在账户里登录 QQ 音乐",
                providerId = id,
            )
    }

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            val keyword = query.trim()
            if (keyword.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            val page = offset / limit.coerceAtLeast(1) + 1
            val cookie = session.current()?.cookie.orEmpty()
            val songs = runCatching { QqApi.search(QqHttp(), cookie, keyword, limit, page) }
                .getOrElse { error ->
                    throw OnlineProviderError(
                        code = OnlineErrorCode.NETWORK,
                        message = error.message ?: "QQ 音乐搜索失败",
                        providerId = id,
                        cause = error,
                    )
                }
            val nextOffset = offset + songs.size
            return OnlinePage(
                items = songs,
                total = null,
                hasMore = songs.size >= limit,
                nextOffset = nextOffset,
            )
        }
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? {
            val account = session.current()
            val data = song.sourceRef.providerData
            val mid = data["mid"] ?: song.sourceRef.mediaId
            val result = QqApi.playUrl(
                http = QqHttp(),
                cookie = account?.cookie.orEmpty(),
                mid = mid,
                mediaMid = data["mediaMid"].orEmpty(),
                requestedQuality = quality(),
            )
            result.url?.let { url ->
                return OnlineAudioSource(
                    url = url,
                    fetchedAt = System.currentTimeMillis(),
                    quality = result.quality,
                )
            }
            throw OnlineProviderError(
                code = if (result.loginRequired || account == null) {
                    OnlineErrorCode.AUTH_REQUIRED
                } else {
                    OnlineErrorCode.SUBSCRIPTION_REQUIRED
                },
                message = result.message ?: "QQ 音乐没有返回播放地址",
                providerId = id,
            )
        }

        /**
         * 缓存只取 320k：QQ 的 `high` 档对应 M800（320k MP3）。
         * 平台只给 AAC 或拒答时返回 null，调用方回退播放地址。
         */
        override suspend fun getCacheAudioSource(song: OnlineSong): OnlineAudioSource? {
            val account = session.current()
            val data = song.sourceRef.providerData
            val mid = data["mid"] ?: song.sourceRef.mediaId
            val result = runCatching {
                QqApi.playUrl(
                    http = QqHttp(),
                    cookie = account?.cookie.orEmpty(),
                    mid = mid,
                    mediaMid = data["mediaMid"].orEmpty(),
                    requestedQuality = "high",
                )
            }.getOrNull() ?: return null
            return result.url?.let { url ->
                OnlineAudioSource(
                    url = url,
                    fetchedAt = System.currentTimeMillis(),
                    quality = result.quality,
                )
            }
        }
    }
}
