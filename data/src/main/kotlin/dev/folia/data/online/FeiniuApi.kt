package dev.folia.data.online

import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * 飞牛音乐的 HTTP 层（对应 sonnet `feiniuTransport.ts` + `feiniuCatalog.ts` 的最小可用集）。
 *
 * 协议很简单：`POST /user/password-login` 换一个 `userToken`，之后所有请求都带
 * `Cookie: music-token=<token>`，响应统一是 `{code, msg, data}`。
 *
 * 两件容易踩的事写在这里，不留给调用方：
 *  - 登录发的是**密码的 sha256**，不是明文；
 *  - 走中继（FN ID）时请求必须带 `Cookie: mode=relay`，否则网关 302 到 nginx 的 HTML，
 *    连「用户名密码错」都报不出来。
 */
class FeiniuApi(private val sessions: FeiniuSessionStore) {

    /** 密码登录。成功即落盘并返回会话；地址会被记住（失败也记，用户改一个字就能重试）。 */
    suspend fun login(rawServer: String, username: String, password: String): FeiniuSession {
        val server = FeiniuUrls.fromLoginInput(rawServer)
        if (server.isBlank()) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_CREDENTIALS,
                message = "先填 NAS 地址或 FN ID",
                providerId = PROVIDER_ID,
            )
        }
        if (username.isBlank() || password.isBlank()) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_CREDENTIALS,
                message = "用户名和密码都要填",
                providerId = PROVIDER_ID,
            )
        }
        sessions.rememberServer(server)
        val body = JSONObject()
            .put("username", username.trim())
            .put("password", sha256Hex(password))
            .put("deviceId", sessions.deviceId)
        val data = request(server, "", "/user/password-login", body = body)
        val token = data.optString("userToken").trim()
        if (token.isBlank()) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "飞牛登录成功但没有返回 token",
                providerId = PROVIDER_ID,
            )
        }
        val user = data.optJSONObject("user")
        return sessions.save(
            serverUrl = server,
            token = token,
            userName = user?.optString("name").orEmpty(),
            userGuid = user?.optString("guid").orEmpty(),
        )
    }

    /** 搜索曲目：`GET /search/track?q=&page=&size=`（分页 1 起始，和 omni 的 offset 不对齐）。 */
    suspend fun search(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
        val session = requireSession()
        val page = offset / limit + 1
        val skip = offset % limit
        val size = minOf(limit + skip, MAX_PAGE_SIZE)
        val data = request(
            session.serverUrl,
            session.token,
            "/search/track",
            query = mapOf("q" to query.trim(), "page" to page.toString(), "size" to size.toString()),
        )
        val all = pickList(data)
        val songs = all.drop(skip).take(limit).mapNotNull { songOf(it, session.serverUrl) }
        val total = pickTotal(data)
        return OnlinePage(
            items = songs,
            total = total,
            hasMore = if (total != null) offset + songs.size < total else all.size >= limit,
            nextOffset = offset + songs.size,
        )
    }

    /**
     * 用户自己的歌单：`GET /playlist/list`。
     *
     * 最前面永远放两条**合成**歌单：「全部歌曲」与「我喜欢的」—— 飞牛自己的界面里它们
     * 与真歌单并列，但没有可用的 playlistGUID。用固定 id 标识，[playlistSongs] 认出来改走
     * `/track/list` 与 `/favorite-track/list`。
     */
    suspend fun playlists(limit: Int = 100): List<OnlinePlaylist> {
        val session = requireSession()
        val data = request(
            session.serverUrl,
            session.token,
            "/playlist/list",
            query = mapOf("page" to "1", "size" to limit.toString()),
        )
        val pinned = listOf(
            OnlinePlaylist(id = ALL_TRACKS_ID, providerId = PROVIDER_ID, name = "全部歌曲"),
            OnlinePlaylist(id = FAVORITE_ID, providerId = PROVIDER_ID, name = "我喜欢的", isFavorite = true),
        )
        val playlists = pickList(data).mapNotNull { item ->
            val guid = item.optString("guid").trim().ifBlank { item.optString("id").trim() }
            val name = item.optString("name").trim()
            if (guid.isBlank() || name.isBlank()) return@mapNotNull null
            OnlinePlaylist(
                id = guid,
                providerId = PROVIDER_ID,
                name = name,
                coverUrl = FeiniuUrls.coverUrl(session.serverUrl, item.optString("coverId")),
                trackCount = item.optInt("trackCount", 0).coerceAtLeast(0),
            )
        }
        return pinned + playlists
    }

    /** 一份歌单的曲目：合成歌单走 `/track/list` 与 `/favorite-track/list`，真歌单走详情接口。 */
    suspend fun playlistSongs(playlistId: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
        val session = requireSession()
        val page = offset / limit + 1
        val skip = offset % limit
        val size = minOf(limit + skip, MAX_PAGE_SIZE)
        val (path, query) = when (playlistId) {
            ALL_TRACKS_ID -> "/track/list" to emptyMap()
            FAVORITE_ID -> "/favorite-track/list" to emptyMap()
            else -> "/track/playlist-detail/list" to mapOf("playlistGUID" to playlistId)
        }
        val data = request(
            session.serverUrl,
            session.token,
            path,
            query = query + mapOf("page" to page.toString(), "size" to size.toString()),
        )
        val all = pickList(data)
        val songs = all.drop(skip).take(limit).mapNotNull { songOf(it, session.serverUrl) }
        val total = pickTotal(data)
        return OnlinePage(
            items = songs,
            total = total,
            hasMore = if (total != null) offset + songs.size < total else all.size >= limit,
            nextOffset = offset + songs.size,
        )
    }

    /**
     * 漫游（飞牛自己的随机播放）：沿 `roamId` 往前走，攒一批。
     *
     * 为什么不是「随机取一页曲库」：漫游的链由服务端串起来，每一步都是它挑的下一首，
     * 断了就重新 `roam-start`。代价是每首一次请求，所以一批只取 [MAX_ROAM_BATCH] 首，
     * 播放器在队列见底前会再来要下一批（见 `PlayerViewModel.watchFmRefill`）。
     *
     * [exclude] 里的歌（`feiniu:<guid>`）不再放进结果——电台会持续补歌，
     * 同一首在队列里出现第二次没有意义。
     */
    suspend fun roamBatch(limit: Int = 8, exclude: Set<String> = emptySet()): List<OnlineSong> {
        val session = requireSession()
        val target = limit.coerceIn(1, MAX_ROAM_BATCH)
        val walker = FeiniuRoamWalker(target, exclude)
        val device = mapOf("deviceId" to sessions.deviceId)

        var data = request(session.serverUrl, session.token, "/track/roam-start", query = device)
        var entry = FeiniuRoam.entry(data, "current", session.serverUrl)
        walker.accept(entry.song)
        walker.accept(FeiniuRoam.entry(data, "next", session.serverUrl).song)

        var cursor = entry.cursor
        var steps = 0
        while (walker.canWalk(cursor) && steps < target * 3) {
            walker.markWalked(cursor!!)
            steps += 1
            data = request(
                session.serverUrl,
                session.token,
                "/track/roam-next",
                query = device + mapOf("relativeRoamId" to cursor),
            )
            entry = FeiniuRoam.entry(data, "current", session.serverUrl)
            cursor = entry.cursor
            walker.accept(entry.song)
            walker.accept(FeiniuRoam.entry(data, "next", session.serverUrl).song)
        }
        return walker.result()
    }

    /**
     * 红心：`POST /favorite-track/create|delete`，正文是 `{"trackGUID": "..."}`。
     *
     * 参数名是大写 GUID，和读列表时用的 `playlistGUID` 不是一回事（写接口用 `guid`、
     * 收藏用 `trackGUID`），照抄协议，不做「统一成小写」这类自作聪明。
     */
    suspend fun setFavorite(guid: String, liked: Boolean) {
        if (guid.isBlank()) return
        val session = requireSession()
        request(
            session.serverUrl,
            session.token,
            if (liked) "/favorite-track/create" else "/favorite-track/delete",
            body = JSONObject().put("trackGUID", guid),
        )
    }

    /** 已收藏的曲目 GUID（第一页）：用来把界面上那些心点亮。 */
    suspend fun favoriteIds(limit: Int = 300): Set<String> {
        val session = requireSession()
        val data = request(
            session.serverUrl,
            session.token,
            "/favorite-track/list",
            query = mapOf("page" to "1", "size" to limit.coerceIn(1, MAX_PAGE_SIZE).toString()),
        )
        return pickList(data)
            .map { it.optString("guid").trim() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    /** 歌词：`GET /lyric/list?trackGUID=`。同一首可能有多条（原文 / 译文），按 `preferred` 选。 */
    suspend fun lyrics(song: OnlineSong): OnlineLyricsResult {
        val session = requireSession()
        val data = request(
            session.serverUrl,
            session.token,
            "/lyric/list",
            query = mapOf("trackGUID" to song.sourceRef.mediaId),
        )
        val text = pickLyricText(data)
        if (text.isBlank()) return OnlineLyricsResult()
        val lines = parseLrcLines(text)
        return OnlineLyricsResult(
            lyrics = lines.takeIf { it.isNotEmpty() },
            isPureMusic = text.contains("纯音乐") && lines.isEmpty(),
        )
    }

    /**
     * 串流的地址与鉴权头。
     *
     * 地址里不带任何凭据（自建服务的 token 不该出现在可被日志/分享带走的 URL 里），
     * 鉴权全部走 Cookie——所以这两个值必须成对返回，只给地址等于给一个 401。
     */
    fun streamOf(session: FeiniuSession, mediaId: String): Pair<String, Map<String, String>> =
        FeiniuUrls.streamUrl(session.serverUrl, mediaId) to
            FeiniuUrls.authHeaders(session.serverUrl, session.token)

    private fun requireSession(): FeiniuSession = sessions.current() ?: throw OnlineProviderError(
        code = OnlineErrorCode.AUTH_REQUIRED,
        message = "飞牛还没有登录",
        providerId = PROVIDER_ID,
    )

    private suspend fun request(
        server: String,
        token: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = buildString {
            append(FeiniuUrls.apiBase(server)).append(path)
            val encoded = query.entries
                .filter { it.value.isNotBlank() }
                .joinToString("&") { "${it.key.urlEncoded()}=${it.value.urlEncoded()}" }
            if (encoded.isNotEmpty()) append('?').append(encoded)
        }
        val headers = buildMap {
            put("Accept", "application/json")
            putAll(FeiniuUrls.authHeaders(server, token))
        }
        val text = try {
            if (body == null) {
                HttpJson.getText(url, headers)
            } else {
                HttpJson.postBytes(url, body.toString(), headers).toString(StandardCharsets.UTF_8)
            }
        } catch (error: OnlineProviderError) {
            // 401 / 403 是「登录态不认了」，与「连不上」要分开报：前者去重登，后者查网络。
            if (error.httpStatus == 401 || error.httpStatus == 403) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.AUTH_REQUIRED,
                    message = "飞牛不认这个登录态了（HTTP ${error.httpStatus}），请重新登录",
                    providerId = PROVIDER_ID,
                    httpStatus = error.httpStatus,
                )
            }
            throw error
        }
        envelope(text, path, server)
    }

    private fun envelope(text: String, path: String, server: String): JSONObject {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
        if (json == null) {
            val isHtml = trimmed.startsWith("<")
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = if (isHtml) {
                    "这个地址不是飞牛音乐的接口（返回了网页）：确认端口是 5666、路径是 /music，并检查 NAS 上装了「音乐」应用（$path）"
                } else {
                    "飞牛返回了无法解析的内容（$path）"
                },
                providerId = PROVIDER_ID,
            )
        }
        val code = json.optInt("code", 0)
        if (code == CODE_INVALID_CREDENTIALS) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_CREDENTIALS,
                message = "用户名或密码不对",
                providerId = PROVIDER_ID,
            )
        }
        if (code != 0) {
            throw OnlineProviderError(
                code = OnlineErrorCode.UNAVAILABLE,
                message = json.optString("msg").ifBlank { "飞牛返回 code=$code（${FeiniuUrls.apiBase(server)}$path）" },
                providerId = PROVIDER_ID,
            )
        }
        return json.optJSONObject("data") ?: JSONObject()
    }

    /**
     * 从响应里取列表。
     *
     * 飞牛各接口、各固件给的数组字段名并不统一（`list` / `tracks` / `items` / `songs` …），
     * 写死只认 `list` 的后果是**静默拿到空列表**——不报错，界面上就是「没有歌」。
     */
    private fun pickList(data: JSONObject): List<JSONObject> {
        val keys = listOf("list", "tracks", "items", "songs", "records", "rows", "data")
        keys.forEach { key ->
            data.optJSONArray(key)?.takeIf { it.length() > 0 }?.let { return it.objects() }
        }
        // 兜底：深层嵌套的数组（有的固件包一层 `result`）。
        keys.forEach { key ->
            val nested = data.optJSONObject(key) ?: return@forEach
            keys.forEach { inner ->
                nested.optJSONArray(inner)?.takeIf { it.length() > 0 }?.let { return it.objects() }
            }
        }
        return emptyList()
    }

    private fun pickTotal(data: JSONObject): Int? {
        listOf("total", "totalCount", "count", "totalSize").forEach { key ->
            val value = data.optInt(key, -1)
            if (value >= 0) return value
        }
        return null
    }

    private fun pickLyricText(data: JSONObject): String {
        val list = data.optJSONArray("list")?.objects().orEmpty()
        if (list.isEmpty()) return ""
        fun content(entry: JSONObject): String = entry.optString("content").trim()
        val preferred = data.opt("preferred")
        if (preferred is String && preferred.isNotBlank()) {
            list.firstOrNull { it.optString("guid") == preferred }?.let { entry ->
                if (content(entry).isNotBlank()) return content(entry)
            }
        }
        val index = when (preferred) {
            is Number -> preferred.toInt()
            is String -> preferred.trim().toIntOrNull()
            else -> null
        }
        if (index != null && index in list.indices && content(list[index]).isNotBlank()) {
            return content(list[index])
        }
        return list.firstOrNull { content(it).isNotBlank() }?.let(::content).orEmpty()
    }

    private fun songOf(item: JSONObject, server: String): OnlineSong? = FeiniuTracks.songOf(item, server)

    private fun JSONArray.objects(): List<JSONObject> =
        (0 until length()).mapNotNull { optJSONObject(it) }

    private companion object {
        const val PROVIDER_ID = "feiniu"
        const val MAX_PAGE_SIZE = 300

        /** 一批漫游最多几首：每首一次请求，取多了在慢速中继上会明显卡住起播。 */
        const val MAX_ROAM_BATCH = 20

        /** 合成歌单：飞牛的界面上与真歌单并列，但没有可用的 playlistGUID。 */
        const val ALL_TRACKS_ID = "all-tracks"
        const val FAVORITE_ID = "favorite"

        /** 飞牛的「用户名或密码不对」不是 HTTP 401，而是业务码 120001。 */
        const val CODE_INVALID_CREDENTIALS = 120001
    }
}
