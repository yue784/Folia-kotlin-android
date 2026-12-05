package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.model.TimedLine
import dev.folia.domain.repository.OnlineAuthProvider
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineSearchProvider
import org.json.JSONArray
import org.json.JSONObject

/**
 * 酷狗平台适配（`kugou/kugouProvider.ts`）。
 *
 * 已实现且本机验证过的能力：搜索、取流（含登录态付费曲）、歌词、扫码登录。
 * 账户歌单/红心/推荐等能力开关保持 false —— 没实现就不能在开关上撒谎，
 * 否则界面会给出必然失败的入口（契约 01 §5）。
 */
class KugouProvider(
    private val authStore: OnlineAuthStore = InMemoryOnlineAuthStore,
    private val device: KugouDeviceIdentity = InMemoryKugouDevice(),
) : OnlineMusicProvider {

    override val id: String = "kugou"
    override val displayName: String = "酷狗音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        auth = true,
    )

    override val auth: OnlineAuthProvider = KugouAuth(authStore, device)

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            val page = offset / limit + 1
            val body = KugouTransport.search(query.trim(), page, limit, device.current())

            val errorCode = body.optInt("error_code", 0)
            if (errorCode != 0 && errorCode != 200) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.NETWORK,
                    message = "酷狗搜索失败：error_code=$errorCode",
                    providerId = id,
                )
            }

            val data = body.optJSONObject("data")
            val rawItems = data?.optJSONArray("lists") ?: data?.optJSONArray("list") ?: JSONArray()
            val seen = HashSet<String>()
            val songs = ArrayList<OnlineSong>(rawItems.length())
            for (index in 0 until rawItems.length()) {
                val item = rawItems.optJSONObject(index) ?: continue
                val song = normalize(item) ?: continue
                // 同一 hash 只保留一条：搜索结果里同一首歌常带多个音质条目。
                if (!seen.add(song.id)) continue
                songs += song
            }
            val total = data?.optInt("total", -1)?.takeIf { it >= 0 }
            val nextOffset = offset + rawItems.length()
            return OnlinePage(
                items = songs,
                total = total,
                hasMore = if (total != null) nextOffset < total else rawItems.length() == limit,
                nextOffset = nextOffset,
            )
        }
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        /**
         * 取流顺序（`kugou.js:2930-2975` `resolveKGSongPlayUrl`，概念版）：
         *
         *  0. 有会话但没有 appToken → 先走概念版登录 `/v5/login_by_token` 换一个；
         *  1. 概念版 appToken → `/v5/url`（会员曲给完整地址）；
         *  2. 概念版 appToken → `play/getdata`（网页接口，靠 `vip_token` 认权益）；
         *  3. v5 明确回「需要验证」→ appToken 可能过期，刷新一次再重试；
         *  4. 游客 → `getSongInfo`（免费曲兜底，付费曲这里只回试听或不给）。
         *
         * **不能用扫码的网页 token 直接请求 `/v5/url`**：那正是 20028 的根因。
         */
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? {
            val data = song.sourceRef.providerData
            val hash = data["hash"] ?: song.sourceRef.mediaId
            val albumId = data["albumId"]
            val albumAudioId = data["albumAudioId"]
            val deviceInfo = device.current()
            val session = runCatching { authStore.read(id) }.getOrNull()

            fun loginOf(s: dev.folia.domain.model.OnlineAuthSession) = KugouLogin(
                userId = s.user.id,
                webToken = s.token,
                appToken = s.appToken,
                vipToken = s.vipToken,
                vipType = s.vipType,
                webT1 = s.webT1,
            )

            var signedIn = session?.let(::loginOf)
            // 有账号但没有 appToken：先换一个（老版本只存了网页 token，升级后首次取流走这里）。
            if (signedIn != null && signedIn.appToken == null) {
                refreshAppToken()?.let { s -> signedIn = loginOf(s) }
            }

            var platformNote: String? = null
            signedIn?.let { initialLogin ->
                var login = initialLogin
                val v5 = runCatching {
                    KugouTransport.v5Url(hash, albumId, albumAudioId, login, deviceInfo)
                }.getOrNull()
                v5?.url?.let { return source(it) }
                platformNote = v5?.error

                // appToken 失效（20028/20017）→ 刷新一次再试（上游 refreshKGLoginByToken 的语义）。
                if (platformNote?.contains("20028") == true || platformNote?.contains("20017") == true) {
                    refreshAppToken()?.let { s ->
                        login = loginOf(s)
                        val retried = runCatching {
                            KugouTransport.v5Url(hash, albumId, albumAudioId, login, deviceInfo)
                        }.getOrNull()
                        retried?.url?.let { return source(it) }
                        if (retried?.error != null) platformNote = retried.error
                    }
                }

                val webUrl = runCatching {
                    KugouTransport.playGetData(hash, albumId, albumAudioId, login, deviceInfo)
                }.getOrNull()
                webUrl?.let { return source(it) }
            }

            val info = KugouTransport.playInfo(hash, albumAudioId, signedIn, deviceInfo)
            info.url?.let { return source(it) }

            if (platformNote?.contains("20028") == true) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.AUTH_REQUIRED,
                    message = "概念版登录未生效，请退出后重新扫码登录",
                    providerId = id,
                )
            }
            throw OnlineProviderError(
                code = if (info.payType > 0) {
                    OnlineErrorCode.SUBSCRIPTION_REQUIRED
                } else {
                    OnlineErrorCode.NOT_PLAYABLE
                },
                message = info.reason ?: platformNote ?: "酷狗未返回播放地址",
                providerId = id,
            )
        }

        /** 重新走概念版登录，把刷新后的会话写回 store（取流时 appToken 失效用）。 */
        suspend fun refreshAppToken(): dev.folia.domain.model.OnlineAuthSession? {
            val s = authStore.read(id) ?: return null
            val result = runCatching {
                KugouTransport.loginByToken(
                    KugouLogin(userId = s.user.id, webToken = s.token, webT1 = s.webT1),
                    device.current(),
                )
            }.getOrNull() ?: return null
            val refreshed = s.copy(
                appToken = result.token ?: return null,
                vipToken = result.vipToken ?: s.vipToken,
                vipType = if (result.vipType > 0) result.vipType else s.vipType,
            )
            runCatching { authStore.write(id, refreshed) }
            return refreshed
        }
    }

    private fun source(url: String): OnlineAudioSource = OnlineAudioSource(
        url = url.replaceFirst("http:", "https:"),
        fetchedAt = System.currentTimeMillis(),
        quality = "standard",
    )

    override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
            val hash = song.sourceRef.providerData["hash"] ?: song.sourceRef.mediaId
            val text = KugouTransport.lyric(hash)
            return OnlineLyricsResult(lyrics = text?.let(::parseLrc))
        }
    }

    /** 搜索条目的字段映射（`kugouProvider.ts:310-388` 的 Kotlin 等价物）。 */
    private fun normalize(raw: JSONObject): OnlineSong? {
        val hash = firstString(raw, "FileHash", "fileHash", "hash", "Hash", "audio_hash")?.uppercase()
            ?: return null
        if (hash.length != 32) return null

        val rawTitle = firstString(
            raw,
            "SongName", "songname", "songName",
            "ori_audio_name", "OriSongName", "FileName", "name",
        ) ?: return null

        val artists = normalizeArtists(raw)
        val albumName = firstString(raw, "AlbumName", "album_name", "albumName", "albumname") ?: ""
        val albumId = firstString(raw, "AlbumID", "album_id", "albumId")

        // 歌名里带「歌手 - 歌名」而歌手字段为空时拆开（`normalizeKugouTitleAndArtists`）。
        val (title, finalArtists) = if (artists.isEmpty()) {
            splitCombinedTitle(rawTitle)
        } else {
            rawTitle.trim() to artists
        }

        val durationRaw = firstLong(raw, "Duration", "duration", "timelen", "timelength")
        val durationMs = when {
            durationRaw <= 0L -> 0L
            durationRaw < 10_000L -> durationRaw * 1000
            else -> durationRaw
        }

        return OnlineSong(
            id = hash,
            name = title,
            artists = finalArtists,
            album = albumName.takeIf { it.isNotBlank() }?.let {
                OnlineAlbum(id = albumId, name = it, coverUrl = coverOf(raw))
            },
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = id,
                mediaId = hash,
                providerData = buildMap {
                    put("hash", hash)
                    albumId?.let { put("albumId", it) }
                    // `MixSongID` 才是酷狗的 album_audio_id（搜索接口不返回同名段，
                    // 两者数值一致：`kugou.js` 的 `albumAudioId` 就是从这里取的）。
                    // 取会员地址时它是必填项，缺了 `/v5/url` 只会回「需要验证」。
                    firstString(raw, "album_audio_id", "albumAudioId", "MixSongID", "mix_song_id")
                        ?.let { put("albumAudioId", it) }
                },
            ),
        )
    }

    /** `normalizeArtists`：逐个候选试到有结果为止，空数组不能挡住后面的字段。 */
    private fun normalizeArtists(raw: JSONObject): List<OnlineArtist> {
        for (key in ARTIST_ARRAY_KEYS) {
            val value = raw.opt(key) ?: continue
            val list = when (value) {
                is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it) ?: value.optString(it).takeIf(String::isNotBlank) }
                is String -> listOf(value)
                is JSONObject -> listOf(value)
                else -> continue
            }
            val artists = list.mapNotNull { entry ->
                val name = when (entry) {
                    is String -> entry.trim()
                    is JSONObject -> firstString(entry, *ARTIST_NAME_KEYS) ?: ""
                    else -> ""
                }
                name.takeIf { it.isNotBlank() }?.let { OnlineArtist(name = it) }
            }
            if (artists.isNotEmpty()) return artists
        }
        // 兜底：`SingerName` 这类整串字段按分隔符拆。
        val joined = firstString(raw, *ARTIST_STRING_KEYS) ?: return emptyList()
        return joined.split('、', ',', '&', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { OnlineArtist(name = it) }
    }

    /** 「歌手 - 歌名」拆解（`normalizeKugouTitleAndArtists` 的前半段）。 */
    private fun splitCombinedTitle(rawTitle: String): Pair<String, List<OnlineArtist>> {
        val match = Regex("^(.+?)\\s+-\\s+(.+)$").find(rawTitle) ?: return rawTitle.trim() to emptyList()
        val artistNames = match.groupValues[1]
            .split(Regex("[、,&/]|\\s+(?:feat\\.?|ft\\.?|featuring)\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (artistNames.isEmpty()) return rawTitle.trim() to emptyList()
        return match.groupValues[2].trim() to artistNames.map { OnlineArtist(name = it) }
    }

    /** 封面优先级与 `coverOf` 一致；`{size}` 换成 1024。 */
    private fun coverOf(raw: JSONObject): String? {
        val value = raw.optJSONObject("album_info")?.let { firstString(it, "sizable_cover", "cover") }
            ?: raw.optJSONObject("trans_param")?.let { firstString(it, "union_cover") }
            ?: firstString(raw, "sizable_cover", "Image", "image", "img", "pic", "cover", "coverUrl")
            ?: return null
        var cover = value.trim().replace("{size}", "1024")
        if (Regex("^\\d{8,}\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE).matches(cover)) {
            return "https://c1.kgimg.com/stdmusic/1024/${cover.take(8)}/$cover"
        }
        if (cover.startsWith("//")) cover = "https:$cover"
        return cover.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")
    }

    /** LRC → 时间轴。一行多个时间戳时展开成多行（副歌复用同一句）。 */
    private fun parseLrc(text: String): List<TimedLine> {
        val lines = ArrayList<TimedLine>()
        text.lineSequence().forEach { line ->
            val stamps = KugouTransport.TIMESTAMP.findAll(line).toList()
            if (stamps.isEmpty()) return@forEach
            val content = line.substring(stamps.last().range.last + 1).trim()
            if (content.isEmpty()) return@forEach
            stamps.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fractionRaw = match.groupValues[3]
                val fraction = when (fractionRaw.length) {
                    0 -> 0L
                    1 -> fractionRaw.toLong() * 100
                    2 -> fractionRaw.toLong() * 10
                    else -> fractionRaw.take(3).toLong()
                }
                lines += TimedLine(minutes * 60_000 + seconds * 1000 + fraction, content)
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun firstString(raw: JSONObject, vararg keys: String): String? {
        keys.forEach { key ->
            val value = raw.opt(key)
            if (value != null && value != JSONObject.NULL) {
                val text = value.toString().trim()
                if (text.isNotEmpty()) return text
            }
        }
        return null
    }

    private fun firstLong(raw: JSONObject, vararg keys: String): Long {
        keys.forEach { key ->
            val value = raw.opt(key) ?: return@forEach
            val parsed = value.toString().toLongOrNull() ?: return@forEach
            return parsed
        }
        return 0L
    }

    private companion object {
        val ARTIST_ARRAY_KEYS = listOf(
            "authors", "artists", "singerinfo", "SingerList", "singer_list",
            "Singers", "singers", "artist_list", "author_list", "artistList",
        )
        val ARTIST_NAME_KEYS = arrayOf(
            "author_name", "authorName", "singername", "singerName", "singer_name", "name", "nickname",
        )
        val ARTIST_STRING_KEYS = arrayOf(
            "SingerName", "singername", "singerName", "singer_name", "author_name", "authorName",
            "Singer", "singer", "artist_name", "artistName", "artist",
        )
    }
}
