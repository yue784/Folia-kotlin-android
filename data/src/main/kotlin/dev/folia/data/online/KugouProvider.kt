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
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.repository.OnlineCoverProvider
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider
import org.json.JSONArray
import org.json.JSONObject

/**
 * 酷狗平台适配（`kugou/kugouProvider.ts`）。
 *
 * 游客可用且本机验证过的能力：搜索、取流、歌词。付费曲走游客 `playInfo`
 * 只会回试听或不给地址，届时明确报 `subscription-required`。
 * 账户歌单、每日推荐与私人 FM 已实现；红心与「推荐歌单」没有稳定接口，开关保持 false
 * ——没实现就不能在开关上撒谎，否则界面会给出必然失败的入口（契约 01 §5）。
 */
class KugouProvider(
    private val device: KugouDeviceIdentity = InMemoryKugouDevice(),
    /**
     * 登录态。有 token 时搜索带上 `userid` / `token`：游客搜索拿不到登录后才可见的曲目，
     * 而且带上身份后结果的排序更接近 App。取流仍走游客通道（见 [playback] 的说明）。
     */
    private val account: KugouAccountStore? = null,
    /** 设备登记；取流被判「需要验证」时用它重登记一次再试。 */
    private val registry: KugouDeviceRegistry? = null,
    /**
     * 网页凭证换安卓凭证（`/v5/login_by_token`）。
     *
     * 没有它，会员曲一律取不到链：扫码只给 web token，而取流网关要的是安卓 token 与
     * `vip_token`。取流前先经它兑换一次（带 50 分钟缓存）。
     */
    private val auth: KugouAppAuth? = null,
) : OnlineMusicProvider {

    override val id: String = "kugou"
    override val displayName: String = "酷狗音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        userLibrary = true,
        playlists = true,
        recommendations = true,
        dailySongs = true,
        personalFm = true,
    )

    /**
     * 平台歌单（歌单墙）。
     *
     * 都依赖登录态与安卓凭证；未登录时 [playlists] 返回空表（墙按「这个平台没有歌单」处理），
     * [playlistSongs] 抛 `auth-required`（用户是点进某份歌单才失败的，需要知道原因）。
     */
    override val library: OnlineLibraryProvider? = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> {
            val login = account?.current() ?: return emptyList()
            return runCatching { KugouTransport.userPlaylists(device.current(), login) }
                .getOrElse { emptyList() }
        }

        override suspend fun playlistSongs(
            playlistId: String,
            limit: Int,
            offset: Int,
        ): OnlinePage<OnlineSong> {
            val login = account?.current() ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "请先在账户里登录酷狗音乐",
                providerId = id,
            )
            return KugouTransport.playlistSongs(
                device = device.current(),
                login = login,
                listId = playlistId,
                pageSize = limit,
            )
        }
    }

    /**
     * 封面兜底：云歌单 / 收藏歌单的条目常把专辑与封面裁掉，
     * 这里按 hash 逐首问一次公开的 `getSongInfo`：同一个响应里除了封面，还带歌手与专辑。
     * 云歌单 / 收藏 / 榜单常把这三项一起裁掉，只补封面会留下「未知歌手」，
     * 所以走 [OnlineCoverFiller.fillDetails] 一次补齐（并发 / 缓存由它统一处理）。
     */
    override val covers: OnlineCoverProvider = object : OnlineCoverProvider {
        override suspend fun fillMissingCovers(songs: List<OnlineSong>): List<OnlineSong> {
            val deviceInfo = device.current()
            val login = account?.current()
            return OnlineCoverFiller.fillDetails(
                songs = songs,
                cacheKey = { song -> song.sourceRef.providerData["hash"] ?: song.sourceRef.mediaId },
                fetch = { song ->
                    val data = song.sourceRef.providerData
                    KugouTransport.detailsOfHash(
                        hash = data["hash"] ?: song.sourceRef.mediaId,
                        albumAudioId = data["albumAudioId"],
                        device = deviceInfo,
                        login = login,
                    )
                },
            )
        }
    }

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            val page = offset / limit + 1
            val login = account?.current()
            val body = KugouTransport.search(
                keyword = query.trim(),
                page = page,
                pageSize = limit,
                device = device.current(),
                token = login?.token.orEmpty(),
                userId = login?.userId.orEmpty(),
            )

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
         * 取流：登录后先走带权限的通道（`/v5/url` → web `play/getdata`），最后退回游客
         * `playInfo`。顺序见 [KugouTransport.songUrl]。
         *
         * 只有三条通道都没给地址时才报错，并且区分原因：
         * 会员曲报 `subscription-required`，登录态没被认出来报 `auth-required`，
         * 其余报 `not-playable`。一律报「网络错误」会让用户反复点同一首。
         */
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? {
            val data = song.sourceRef.providerData
            val hash = data["hash"] ?: song.sourceRef.mediaId
            val deviceInfo = device.current()

            // 取流前先确保手上有安卓凭证：这一步失败也继续往下走（免费曲还能靠网页凭证播），
            // 但失败原因要留着——会员曲被拒时它就是唯一有用的信息。
            var authState = auth?.resolve() ?: KugouAppAuth.State(account?.current())
            var login = authState.login

            var info = KugouTransport.songUrl(
                hash = hash,
                albumId = data["albumId"],
                albumAudioId = data["albumAudioId"],
                device = deviceInfo,
                login = login,
            )

            // 被判「本次请求需要验证」时先重换一次凭证：vip_token 过期、下单后没刷新，
            // 都会表现成这个。换完再取一次，通了就不用打扰用户。
            if (info.url == null && info.blocked && login != null && registry != null) {
                val refreshed = auth?.resolve(force = true) ?: authState
                if (refreshed.login != null) {
                    authState = refreshed
                    login = refreshed.login
                    info = KugouTransport.songUrl(
                        hash = hash,
                        albumId = data["albumId"],
                        albumAudioId = data["albumAudioId"],
                        device = deviceInfo,
                        login = login,
                    )
                }
            }
            // 还不行就当作设备没登记（换机、清数据、服务端清档）重登记一次。
            if (info.url == null && info.blocked && login != null && registry != null) {
                if (registry.forceRegister(login.token, login.userId)) {
                    info = KugouTransport.songUrl(
                        hash = hash,
                        albumId = data["albumId"],
                        albumAudioId = data["albumAudioId"],
                        device = deviceInfo,
                        login = login,
                    )
                }
            }
            info.url?.let {
                return OnlineAudioSource(
                    // 原样返回，**不要**把 http 改写成 https：酷狗的 CDN 边缘（如
                    // `fs.youthandroid2.kugou.com`）在 443 上挂的是别人的证书
                    // （实测回 `*.miguvideo.com`），强行升级会让播放器在 TLS 阶段
                    // 报 `Hostname not verified`，看起来像「取流失败」。
                    // 清单里 `usesCleartextTraffic=true`，http 直连是允许的。
                    url = it,
                    fetchedAt = System.currentTimeMillis(),
                    quality = info.quality,
                )
            }

            val noVipToken = login != null && login.vipToken.isNullOrBlank()
            throw OnlineProviderError(
                code = when {
                    // 登录了但连凭证都换不到：重登比「开会员」更可能是解法。
                    login != null && authState.failure != null -> OnlineErrorCode.AUTH_REQUIRED
                    login != null && info.blocked && noVipToken -> OnlineErrorCode.AUTH_REQUIRED
                    // 会员曲且账号明确不是会员：别再说「登录有问题」。
                    login != null && info.blocked && login.vipType == KugouVip.NONE ->
                        OnlineErrorCode.SUBSCRIPTION_REQUIRED
                    login != null && info.blocked -> OnlineErrorCode.AUTH_REQUIRED
                    login != null && info.reason?.contains("30020") == true -> OnlineErrorCode.AUTH_REQUIRED
                    info.payType > 0 -> OnlineErrorCode.SUBSCRIPTION_REQUIRED
                    else -> OnlineErrorCode.NOT_PLAYABLE
                },
                // 带上通道名：同样是「没给地址」，`getdata` 与 `v5` 的修法完全不同。
                message = when {
                    login == null -> (info.reason ?: "酷狗未返回播放地址") + "（" + info.channel + "）"
                    authState.failure != null -> "酷狗取流凭证未拿到：${authState.failure}，请在账户里重新扫码登录"
                    info.blocked && noVipToken ->
                        "酷狗没有下发会员票据（vip_token），请在账户里重新扫码登录（${info.channel}）"
                    info.blocked && login.vipType == KugouVip.NONE ->
                        "这首是酷狗会员曲，当前账号不是会员（${info.channel}）"
                    info.blocked ->
                        "酷狗会员校验未通过，请确认会员未过期或重新扫码登录（${info.channel}）"
                    else -> (info.reason ?: "酷狗未返回播放地址") + "（" + info.channel + "）"
                },
                providerId = id,
            )
        }
    }

    /**
     * 推荐：每日推荐 / 私人 FM。
     *
     * 酷狗的推荐歌单只在客户端首页有固定栏目，没有一条稳定的「给我推荐歌单」接口，
     * 所以 [OnlineRecommendationProvider.recommendedPlaylists] 回空表，能力开关也不宣告。
     */
    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {

        /** 每日推荐：登录后按画像排，游客退回通用曲库（所以不强制登录）。 */
        override suspend fun dailySongs(): List<OnlineSong> {
            val login = loginForRecommendations(requireLogin = false) ?: ANONYMOUS
            return KugouTransport.everydayRecommend(device.current(), login)
        }

        /** 私人 FM：必须登录（服务端按账号画像给歌，游客只会回空）。 */
        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> {
            val login = loginForRecommendations(requireLogin = true)!!
            return KugouTransport.personalFm(device.current(), login)
                .filterNot { "${it.sourceRef.providerId}:${it.sourceRef.mediaId}" in exclude }
        }

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> = emptyList()

        /**
         * 推荐接口走安卓网关，`token` 必须换成安卓凭证才被认（和取流同一条链路）；
         * 换不到时退回网页 token 试一次，端上认可就省一次扫码。
         */
        private suspend fun loginForRecommendations(requireLogin: Boolean): KugouAccount? {
            val state = auth?.resolve()
            val login = state?.login ?: account?.current()
            if (login == null) {
                if (!requireLogin) return null
                throw OnlineProviderError(
                    code = OnlineErrorCode.AUTH_REQUIRED,
                    message = "请先在账户里登录酷狗音乐",
                    providerId = id,
                )
            }
            return login
        }

        private val ANONYMOUS = KugouAccount(token = "", userId = "")
    }

    override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
            val hash = song.sourceRef.providerData["hash"] ?: song.sourceRef.mediaId
            val text = KugouTransport.lyric(hash)
            return OnlineLyricsResult(lyrics = text?.let(::parseLrcLines))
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

        val cover = coverOf(raw)
        return OnlineSong(
            id = hash,
            name = title,
            artists = finalArtists,
            // 专辑名缺了也要建 album：否则即便拿到了封面，也会因为「没有专辑对象」被整条丢掉。
            album = if (albumName.isNotBlank() || cover != null) {
                OnlineAlbum(id = albumId, name = albumName, coverUrl = cover)
            } else {
                null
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

    /** 封面优先级与 sonnet `coverOf` 对齐（含 `audio_info.trans_param` 这一层）。 */
    private fun coverOf(raw: JSONObject): String? {
        val audio = raw.optJSONObject("audio_info") ?: raw.optJSONObject("audioInfo")
        val audioTrans = audio?.optJSONObject("trans_param") ?: audio?.optJSONObject("transParam")
        val value = raw.optJSONObject("album_info")?.let { firstString(it, "sizable_cover", "cover") }
            ?: raw.optJSONObject("albumInfo")?.let { firstString(it, "sizable_cover", "cover") }
            ?: raw.optJSONObject("trans_param")?.let { firstString(it, "union_cover", "unionCover") }
            ?: audioTrans?.let { firstString(it, "union_cover", "unionCover", "album_img") }
            ?: firstString(raw, "sizable_cover", "Image", "image", "img", "pic", "picUrl", "cover", "coverUrl")
            ?: return null
        var cover = value.trim().replace("{size}", "1024")
        if (Regex("^\\d{8,}\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE).matches(cover)) {
            return "https://c1.kgimg.com/stdmusic/1024/${cover.take(8)}/$cover"
        }
        if (cover.startsWith("//")) cover = "https:$cover"
        if (cover.startsWith("http", ignoreCase = true)) {
            return cover.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")
        }
        // 相对地址（酷狗常见的 `{size}/…` 形式）：补 imge 的 stdmusic 目录。
        // 与 KugouTransport.normalizeCover 同一套补全规则。
        cover = cover.trimStart('/')
        return cover.takeIf { it.isNotEmpty() }?.let { "https://imge.kugou.com/stdmusic/$it" }
    }

    /** LRC → 时间轴由 [parseLrcLines] 统一处理（与网易云共用）。 */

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
