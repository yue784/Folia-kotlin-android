package dev.folia.data.online

import dev.folia.data.lyrics.LyricTextRules
import dev.folia.domain.lyrics.LyricFormatDetection
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.toTimedLines
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineCoverProvider
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网易云平台适配（对应 sonnet `netease/neteaseProvider.ts` 的窄化版）。
 *
 * 搜索 / 取流 / 歌词三条链路都走 weapi（见 [NeteaseWeApi]），**带上登录 Cookie**：
 * 未登录时取流只给 96kbps 试听档，登录后才给 320k / 无损，会员曲也才有地址。
 * 所以 [session] 不是可选项——它是「登录态接进播放」这件事的落点。
 *
 * 只声明真正实现的能力：搜索 / 取流 / 歌词 / 推荐（每日、私人 FM、推荐歌单）。
 * 红心与歌单编辑没有实现，开关保持 false（契约 01 §5：开关上不能撒谎）。
 */
class NeteaseProvider(
    private val session: NeteaseSessionStore,
) : OnlineMusicProvider {

    override val id: String = "netease"
    override val displayName: String = "网易云音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        recommendations = true,
        dailySongs = true,
        personalFm = true,
        recommendedPlaylists = true,
    )

    private fun cookie(): String = session.current()?.cookie.orEmpty()

    // ---------------------------------------------------------------------
    // 平台歌单（歌单墙）
    // ---------------------------------------------------------------------

    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {

        /**
         * `/weapi/user/playlist`：账号自己的歌单（自建 + 收藏）。
         *
         * `uid` 来自登录时读到的 `profile.userId`；没有它就没法查（不去猜 Cookie 里的字段）。
         * 未登录返回空表——首页墙按「这个平台没歌单」处理，不弹错。
         */
        override suspend fun playlists(): List<OnlinePlaylist> {
            val current = session.current() ?: return emptyList()
            val uid = current.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
            val payload = JSONObject().apply {
                put("uid", uid)
                put("limit", 1000)
                put("offset", 0)
                put("includeVideo", true)
            }
            val json = NeteaseWeApi.post("/weapi/user/playlist", payload, current.cookie).json
            val array = json.optJSONArray("playlist") ?: return emptyList()
            val result = ArrayList<OnlinePlaylist>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val name = item.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                result += OnlinePlaylist(
                    id = id,
                    providerId = this@NeteaseProvider.id,
                    name = name,
                    coverUrl = item.optString("coverImgUrl").takeIf { it.startsWith("http") }?.let(::httpsUrl),
                    trackCount = item.optInt("trackCount", 0),
                    creator = item.optJSONObject("creator")?.optString("nickname")?.takeIf { it.isNotBlank() },
                    isFavorite = item.optBoolean("specialType", false) || name.contains("喜欢的音乐"),
                    subscribed = item.optBoolean("subscribed", false),
                )
            }
            return result
        }

        /**
         * `/weapi/v6/playlist/detail`：一份歌单的全部曲目。
         *
         * 详情接口一次就把 `tracks`（含 `ar`/`al`/`dt`）带全，比 `playlist/track/all`
         * 少一次 `song/detail`；超过 1000 首的歌单只取前 1000（足够墙与播放）。
         */
        override suspend fun playlistSongs(
            playlistId: String,
            limit: Int,
            offset: Int,
        ): OnlinePage<OnlineSong> {
            val payload = JSONObject().apply {
                put("id", playlistId)
                put("n", 1000)
                put("s", 8)
            }
            var json = NeteaseWeApi.post("/weapi/v6/playlist/detail", payload, cookie()).json
            // v6 对部分新版 / 特殊歌单会回非 200：换 v3 再试一次（sonnet 同款兜底）。
            if (json.optInt("code", -1) != 200) {
                json = runCatching {
                    NeteaseWeApi.post("/weapi/v3/playlist/detail", payload, cookie()).json
                }.getOrDefault(json)
            }
            if (json.optInt("code", -1) != 200) {
                throw OnlineProviderError(
                    code = if (json.optInt("code", 0) == 301) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.NETWORK,
                    message = "网易云歌单读取失败：code=${json.optInt("code", -1)}",
                    providerId = this@NeteaseProvider.id,
                )
            }
            var tracks = json.optJSONObject("playlist")?.optJSONArray("tracks") ?: JSONArray()
            // v6 回了 200 但曲目为空时，也补一次 v3（有的歌单 v6 详情不给 tracks）。
            if (tracks.length() == 0) {
                val v3 = runCatching {
                    NeteaseWeApi.post("/weapi/v3/playlist/detail", payload, cookie()).json
                }.getOrNull()
                if (v3 != null && v3.optInt("code", -1) == 200) {
                    tracks = v3.optJSONObject("playlist")?.optJSONArray("tracks") ?: tracks
                }
            }
            val total = json.optJSONObject("playlist")?.optInt("trackCount", tracks.length()) ?: tracks.length()
            val songs = ArrayList<OnlineSong>(tracks.length())
            for (index in 0 until tracks.length()) {
                val raw = tracks.optJSONObject(index) ?: continue
                // v6 详情里 `al.picUrl` 直接有封面，不用再补一次 song/detail。
                normalize(raw, emptyMap())?.let { songs += it }
            }
            return OnlinePage(
                items = songs,
                total = total,
                hasMore = false,
                nextOffset = offset + songs.size,
            )
        }
    }

    // ---------------------------------------------------------------------
    // 搜索
    // ---------------------------------------------------------------------

    /**
     * 封面兜底：`v6` 歌单详情一般自带 `al.picUrl`，但个别老歌单 / 特殊歌单会缺。
     * 缺的批量走一次 `song/detail` 补齐（网易云这个接口支持 ids 数组，一次问完）。
     */
    override val covers: OnlineCoverProvider = object : OnlineCoverProvider {
        override suspend fun fillMissingCovers(songs: List<OnlineSong>): List<OnlineSong> {
            val missing = songs.filter { it.album?.coverUrl.isNullOrBlank() }
            if (missing.isEmpty()) return songs
            val found = fetchCoversByIds(missing.map { it.id })
            if (found.isEmpty()) return songs
            return songs.map { song ->
                if (!song.album?.coverUrl.isNullOrBlank()) return@map song
                val cover = found[song.id] ?: return@map song
                song.copy(album = song.album?.copy(coverUrl = cover) ?: OnlineAlbum(name = "", coverUrl = cover))
            }
        }
    }

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)

            val payload = JSONObject().apply {
                put("s", query.trim())
                put("type", 1)
                put("limit", limit)
                put("offset", offset)
                put("total", true)
            }
            val json = NeteaseWeApi.post("/weapi/search/get", payload, cookie()).json
            val code = json.optInt("code", -1)
            if (code != 200) {
                throw OnlineProviderError(
                    code = if (code == 301) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.NETWORK,
                    message = "网易云搜索失败：code=$code",
                    providerId = id,
                )
            }

            val result = json.optJSONObject("result")
                ?: return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            val rawSongs = result.optJSONArray("songs") ?: JSONArray()
            val total = result.optInt("songCount", -1).takeIf { it >= 0 }
            val hasMore = result.optBoolean("hasMore", false) ||
                (total != null && offset + rawSongs.length() < total)

            // 搜索接口（旧版 weapi）只给 picId，不给封面地址；补一次详情请求把封面拿回来。
            // 详情失败不影响搜索本身：封面缺省比整页报错好。
            val covers = fetchCovers(rawSongs)

            val songs = ArrayList<OnlineSong>(rawSongs.length())
            for (index in 0 until rawSongs.length()) {
                val raw = rawSongs.optJSONObject(index) ?: continue
                val song = normalize(raw, covers) ?: continue
                songs += song
            }
            return OnlinePage(
                items = songs,
                total = total,
                hasMore = hasMore,
                nextOffset = offset + rawSongs.length(),
            )
        }
    }

    /** 批量取封面：`id → picUrl`。任何异常都吞掉，搜索不该因为补图失败而不可用。 */
    private suspend fun fetchCovers(rawSongs: JSONArray): Map<String, String> =
        fetchCoversByIds(
            (0 until rawSongs.length()).mapNotNull { index ->
                rawSongs.optJSONObject(index)?.opt("id")?.toString()?.takeIf { it.isNotBlank() }
            },
        )

    /** 同上，按 id 列表取；`song/detail` 支持批量 ids，一次问完。 */
    private suspend fun fetchCoversByIds(ids: List<String>): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()
        return try {
            // `ids` 传数字而不是字符串：服务端对字符串形式会静默返回空歌曲列表。
            val payload = JSONObject().apply {
                put("ids", JSONArray(ids.map { it.toLongOrNull() ?: it }))
            }
            val json = NeteaseWeApi.post("/weapi/song/detail", payload, cookie()).json
            val songs = json.optJSONArray("songs") ?: return emptyMap()
            buildMap {
                for (index in 0 until songs.length()) {
                    val item = songs.optJSONObject(index) ?: continue
                    val songId = item.opt("id")?.toString() ?: continue
                    val pic = item.optJSONObject("album")?.optString("picUrl").orEmpty()
                    if (pic.isNotBlank()) put(songId, httpsUrl(pic))
                }
            }
        } catch (error: Exception) {
            emptyMap()
        }
    }

    /**
     * 搜索条目映射。
     *
     * 旧版 `search/get` 的字段是 `artists` / `album` / `duration`；新版（`cloudsearch`）
     * 是 `ar` / `al` / `dt`。两套都认，接口换版本时不用改这里。
     */
    private fun normalize(raw: JSONObject, covers: Map<String, String>): OnlineSong? {
        val songId = raw.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val name = raw.optString("name").trim().takeIf { it.isNotBlank() } ?: return null

        val artistArray = raw.optJSONArray("ar") ?: raw.optJSONArray("artists")
        val artists = buildList {
            if (artistArray != null) {
                for (index in 0 until artistArray.length()) {
                    val entry = artistArray.optJSONObject(index) ?: continue
                    val artistName = entry.optString("name").trim()
                    if (artistName.isNotBlank()) {
                        add(
                            OnlineArtist(
                                id = entry.opt("id")?.toString()?.takeIf { it != "0" },
                                name = artistName,
                            ),
                        )
                    }
                }
            }
        }

        val albumObject = raw.optJSONObject("al") ?: raw.optJSONObject("album")
        val albumName = albumObject?.optString("name").orEmpty().trim()
        val albumCover = covers[songId]
            ?: albumObject?.optString("picUrl")?.takeIf { it.isNotBlank() }?.let(::httpsUrl)
            ?: albumObject?.optString("coverUrl")?.takeIf { it.isNotBlank() }?.let(::httpsUrl)
        val album = if (albumName.isNotBlank() || albumCover != null) {
            OnlineAlbum(
                id = albumObject?.opt("id")?.toString()?.takeIf { it != "0" },
                name = albumName,
                coverUrl = albumCover,
            )
        } else {
            null
        }

        val durationMs = raw.optLong("dt", 0L).takeIf { it > 0 }
            ?: raw.optLong("duration", 0L).takeIf { it > 0 }
            ?: 0L

        return OnlineSong(
            id = songId,
            name = name,
            artists = artists,
            album = album,
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = id,
                mediaId = songId,
            ),
        )
    }

    // ---------------------------------------------------------------------
    // 推荐（每日 / 私人 FM / 推荐歌单）
    // ---------------------------------------------------------------------

    /**
     * 三条都是 weapi 老接口，**必须带登录 Cookie**：
     *  - 每日推荐 `/weapi/v1/discovery/recommend/songs` → `data.dailySongs`；
     *  - 私人 FM `/weapi/v1/radio/get` → 顶层 `data` 数组（每次十几首，可反复要）；
     *  - 推荐歌单 `/weapi/personalized/playlist` → `result`（匿名也给，登录后更贴口味）。
     *
     * 未登录时前两条会回 301；这里如实抛 `auth-required`，让界面说「要先登录」，
     * 而不是显示「今天没有推荐」。
     */
    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {

        override suspend fun dailySongs(): List<OnlineSong> {
            val json = NeteaseWeApi.post(
                "/weapi/v1/discovery/recommend/songs",
                JSONObject(),
                cookie(),
            ).json
            requireSuccess(json, "每日推荐")
            val data = json.optJSONObject("data")
            val songs = data?.optJSONArray("dailySongs")
                ?: json.optJSONArray("recommend")
                ?: JSONArray()
            return mapRecommended(songs)
        }

        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> {
            val json = NeteaseWeApi.post("/weapi/v1/radio/get", JSONObject(), cookie()).json
            requireSuccess(json, "私人 FM")
            val songs = json.optJSONArray("data") ?: JSONArray()
            return mapRecommended(songs).filterNot { it.queueKey() in exclude }
        }

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> {
            val payload = JSONObject().apply {
                put("limit", limit.coerceIn(1, 60))
                put("total", true)
                put("n", 1000)
            }
            val json = NeteaseWeApi.post("/weapi/personalized/playlist", payload, cookie()).json
            val result = json.optJSONArray("result") ?: return emptyList()
            val out = ArrayList<OnlinePlaylist>(result.length())
            for (index in 0 until result.length()) {
                val item = result.optJSONObject(index) ?: continue
                val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val name = item.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                out += OnlinePlaylist(
                    id = id,
                    providerId = "netease",
                    name = name,
                    coverUrl = item.optString("picUrl").takeIf { it.isNotBlank() }?.let(::httpsUrl),
                    trackCount = item.optInt("trackCount", item.optInt("songCount", 0)),
                    creator = item.optJSONObject("creator")?.optString("nickname")?.takeIf { it.isNotBlank() },
                    subscribed = false,
                )
            }
            return out
        }
    }

    /** 推荐列表的条目映射：字段与搜索同源（`ar`/`al`/`dt` 或 `artists`/`album`/`duration`）。 */
    private fun mapRecommended(array: JSONArray): List<OnlineSong> {
        val out = ArrayList<OnlineSong>(array.length())
        for (index in 0 until array.length()) {
            val raw = array.optJSONObject(index) ?: continue
            normalize(raw, emptyMap())?.let { out += it }
        }
        return out
    }

    private fun OnlineSong.queueKey(): String = "${sourceRef.providerId}:${sourceRef.mediaId}"

    /** 推荐接口的拒绝：301 = 未登录，其它非 200 = 服务端拒绝（如实报，别当成空推荐）。 */
    private fun requireSuccess(json: JSONObject, what: String) {
        val code = json.optInt("code", 200)
        if (code == 200) return
        throw OnlineProviderError(
            code = if (code == 301 || code == -462) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.NETWORK,
            message = if (code == 301 || code == -462) {
                "网易云$what 需要先登录"
            } else {
                "网易云$what 失败：code=$code"
            },
            providerId = id,
        )
    }

    // ---------------------------------------------------------------------
    // 取流
    // ---------------------------------------------------------------------

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        /**
         * 取播放地址。
         *
         * 先按最高档要（`exhigh` + `flac`），拿不到再退 `standard` + `aac`：
         * 未登录时服务端只会给 96kbps，但至少能播；登录后同一段代码直接拿到 320k / 无损。
         * 会员曲会带 `freeTrialInfo`（试听片段），如实标成 `preview`。
         */
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? =
            fetchAudioSource(song, QUALITY_ATTEMPTS)

        /**
         * 缓存只取 320k（`exhigh` + `mp3`）：无损单首 30 MB 起，320k 大约 1/4。
         * 平台不给这一档时退 `standard`，再不行返回 null 让调用方用播放地址。
         */
        override suspend fun getCacheAudioSource(song: OnlineSong): OnlineAudioSource? =
            runCatching { fetchAudioSource(song, CACHE_QUALITY_ATTEMPTS) }.getOrNull()

        private suspend fun fetchAudioSource(
            song: OnlineSong,
            attempts: List<Pair<String, String>>,
        ): OnlineAudioSource {
            val mediaId = song.sourceRef.mediaId
            var lastData: JSONObject? = null

            for ((level, encode) in attempts) {
                val payload = JSONObject().apply {
                    put("ids", JSONArray().put(mediaId.toLongOrNull() ?: mediaId))
                    put("level", level)
                    put("encodeType", encode)
                }
                val json = NeteaseWeApi.post("/weapi/song/enhance/player/url/v1", payload, cookie()).json
                val data = json.optJSONArray("data")?.optJSONObject(0) ?: continue
                lastData = data
                val url = data.optString("url")
                if (url.isNotBlank()) {
                    return OnlineAudioSource(
                        url = httpsUrl(url),
                        fetchedAt = System.currentTimeMillis(),
                        quality = qualityOf(data),
                        preview = data.has("freeTrialInfo") && !data.isNull("freeTrialInfo"),
                    )
                }
            }

            val fee = lastData?.optInt("fee", 0) ?: 0
            val trial = lastData?.let { it.has("freeTrialInfo") && !it.isNull("freeTrialInfo") } == true
            throw OnlineProviderError(
                code = when {
                    trial -> OnlineErrorCode.PREVIEW_ONLY
                    fee == 1 -> OnlineErrorCode.SUBSCRIPTION_REQUIRED
                    else -> OnlineErrorCode.NOT_PLAYABLE
                },
                message = when {
                    trial -> "这首只能试听（网易云会员曲）"
                    fee == 1 -> "这首需要网易云会员，登录后仍无权限"
                    else -> "网易云没有返回播放地址"
                },
                providerId = id,
            )
        }
    }

    /** 服务端**实际**给的档位（`br` + `type`），不是请求的档位。 */
    private fun qualityOf(data: JSONObject): String {
        val br = data.optLong("br", 0)
        val type = data.optString("type").lowercase()
        return when {
            type == "flac" || type == "alac" || br >= 900_000 -> "lossless"
            br >= 320_000 -> "high"
            br >= 192_000 -> "medium"
            else -> "standard"
        }
    }

    // ---------------------------------------------------------------------
    // 歌词
    // ---------------------------------------------------------------------

    override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
            val payload = JSONObject().apply {
                put("id", song.sourceRef.mediaId.toLongOrNull() ?: song.sourceRef.mediaId)
                put("lv", -1)
                put("kv", -1)
                put("tv", -1)
                put("rv", -1)
                // yv/ytv/yrv 请求逐字 YRC 及其翻译/罗马音（对齐上游 song/lyric/v1 的 yv=1）。
                put("yv", -1)
                put("ytv", -1)
                put("yrv", -1)
            }
            val json = NeteaseWeApi.post("/weapi/song/lyric", payload, cookie()).json
            return extractLyrics(json)
        }
    }

    /**
     * 照搬上游 `extractNeteaseLyricPayload` + `neteaseLyricsOf`：
     * 优先 YRC 逐字轨（带自己的 ytlrc/yromalrc），否则用 LRC 按内容嗅探格式；
     * 纯音乐标记（顶层或各分支 pureMusic）或纯音乐提示文本直接判纯音乐；
     * `uncollected` / `nolyric` 视为无歌词。
     */
    private fun extractLyrics(json: JSONObject): OnlineLyricsResult {
        fun branchText(name: String): String? =
            json.optJSONObject(name)?.optString("lyric")?.takeIf { it.isNotBlank() }
        fun nestedText(name: String): String? =
            json.optJSONObject("lrc")?.optJSONObject(name)?.optString("lyric")?.takeIf { it.isNotBlank() }

        val mainLrc = branchText("lrc")
        val yrcLrc = branchText("yrc") ?: nestedText("yrc")
        val ytlrc = branchText("ytlrc") ?: nestedText("ytlrc")
        val yromalrc = branchText("yromalrc") ?: nestedText("yromalrc")
        val tlyric = branchText("tlyric")
        val romalrc = branchText("romalrc") ?: nestedText("romalrc")
        val transLrc = if (yrcLrc != null && ytlrc != null) ytlrc else tlyric
        val romanizationLrc = if (yrcLrc != null && yromalrc != null) yromalrc else romalrc

        fun flagged(name: String): Boolean = json.optJSONObject(name)?.optBoolean("pureMusic", false) == true
        val pureFlag = json.optBoolean("pureMusic", false) ||
            listOf("lrc", "yrc", "ytlrc", "tlyric").any(::flagged)
        if (pureFlag || LyricTextRules.isPureMusicLyricText(mainLrc)) {
            return OnlineLyricsResult(isPureMusic = true)
        }
        if (json.optBoolean("uncollected", false) || json.optBoolean("nolyric", false)) {
            return OnlineLyricsResult()
        }
        if (mainLrc == null && yrcLrc == null) return OnlineLyricsResult()

        val parsed = if (yrcLrc != null) {
            LyricParsers.parseYrc(yrcLrc, transLrc.orEmpty(), romanizationLrc.orEmpty())
        } else {
            LyricParsers.parse(
                mainLrc!!,
                LyricFormatDetection.detect(mainLrc),
                transLrc.orEmpty(),
                romanizationLrc.orEmpty(),
            )
        }
        if (parsed.lines.isEmpty()) return OnlineLyricsResult()
        val lines = parsed.toTimedLines()
        return OnlineLyricsResult(lyrics = lines, parsed = parsed)
    }

    private fun httpsUrl(url: String): String {
        var value = url.trim()
        if (value.startsWith("//")) value = "https:$value"
        return value.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")
    }

    private companion object {
        /**
         * 取流档位尝试顺序：先要最高的，不行再降。
         *
         * 网易云的 `level` 与 `encodeType` 是解耦的：`exhigh` 配 `flac` 时服务端按权限
         * 降级返回（没无损权限就给 320k mp3），所以第一档在多数账号上就能拿到最好结果。
         */
        val QUALITY_ATTEMPTS = listOf(
            "exhigh" to "flac",
            "standard" to "aac",
        )

        /** 缓存档：320k MP3。`exhigh` 配 `mp3` 时服务端给 320k，不会给 flac。 */
        val CACHE_QUALITY_ATTEMPTS = listOf(
            "exhigh" to "mp3",
            "standard" to "aac",
        )
    }
}
