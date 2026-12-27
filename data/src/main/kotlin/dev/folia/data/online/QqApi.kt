package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * QQ 音乐接口（纯 HTTP，`u.y.qq.com/cgi-bin/musicu.fcg` + 两个老 CGI）。
 *
 * 所有请求都靠 Cookie 串鉴权：`qm_keyst` 是播放票据、`uin` 是账号。这两个字段缺一个，
 * 服务端不会报错，只会静默返回空列表或空 `purl` —— 所以每个入口都先自己判一遍。
 *
 * 请求体形状取自上游 `qq.js`：`comm` 放公共身份，`req_N` 放各模块自己的参数，
 * 响应里按同一个 `req_N` 取回。
 */
internal object QqApi {

    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private const val MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private const val REFERER = "https://y.qq.com/"

    /** 歌单曲目单页上限（服务端按此截断，超出部分要翻页拿）。 */
    private const val QQ_SONG_PAGE = 300

    /** 音质档位：前缀 + 扩展名，服务端按 `filename` 找文件。 */
    private data class Quality(val prefix: String, val ext: String, val level: String, val label: String)

    private val QUALITIES = listOf(
        Quality("RS01", ".flac", "hires", "Hi-Res"),
        Quality("F000", ".flac", "lossless", "无损"),
        Quality("M800", ".mp3", "exhigh", "320k"),
        Quality("M500", ".mp3", "standard", "128k"),
        Quality("C400", ".m4a", "aac", "AAC"),
    )

    // ---------------------------------------------------------------------
    // 资料
    // ---------------------------------------------------------------------

    /** 昵称 / 头像 / 会员。读不到就返回 null，调用方回退到 Cookie 里的昵称。 */
    suspend fun profile(http: QqHttp, cookie: String): QqProfile? {
        val uin = QqCookie.uin(cookie)
        if (uin.isBlank()) return null
        val homepage = runCatching { profileHomepage(http, cookie, uin) }.getOrNull()
        val vip = runCatching { vipQuery(http, cookie, uin) }.getOrNull()
        val creator = homepage
            ?.optJSONObject("data")
            ?.optJSONObject("creator")
        val nickname = creator?.optString("nick")?.takeIf { it.isNotBlank() }
        val avatar = creator?.optString("headpic")?.takeIf { it.isNotBlank() }
        val vipType = parseVipType(homepage, vip)
        return QqProfile(
            nickname = nickname,
            avatarUrl = avatar,
            vipType = vipType,
            vipLabel = if (vipType > 0) "QQ 超级会员" else "无会员",
        )
    }

    private suspend fun profileHomepage(http: QqHttp, cookie: String, uin: String): JSONObject? {
        val query = linkedMapOf(
            "cid" to "205360838",
            "userid" to uin,
            "reqfrom" to "1",
            "g_tk" to "5381",
            "loginUin" to uin,
            "hostUin" to "0",
            "format" to "json",
            "inCharset" to "utf8",
            "outCharset" to "utf-8",
            "notice" to "0",
            "platform" to "yqq.json",
            "needNewCode" to "0",
        )
        val url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?" +
            query.entries.joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }
        val response = http.get(url, headers(cookie))
        return runCatching { JSONObject(response.text) }.getOrNull()
    }

    private suspend fun vipQuery(http: QqHttp, cookie: String, uin: String): JSONObject? {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "userInfo.VipQueryServer")
                    put("method", "SRFVipQuery_V2")
                    put("param", JSONObject().put("uin_list", JSONArray().put(uin)))
                },
            )
        }
        val json = musicu(http, cookie, payload) ?: return null
        return json.optJSONObject("req_0")?.optJSONObject("data")
    }

    /**
     * 会员折算：上游认七八个字段名（`vipType` / `iGreenDiamondLevel` / `iSuperVip` …），
     * 这里只要「是不是会员、是不是超级会员」两档，所以只挑最有辨识度的几个。
     */
    private fun parseVipType(homepage: JSONObject?, vip: JSONObject?): Int {
        val data = homepage?.optJSONObject("data")
        val vipInfo = data?.optJSONObject("vipInfo")
        val infoMap = vip?.optJSONObject("infoMap")
        val first = infoMap?.keys()?.asSequence()?.firstOrNull()?.let { infoMap.optJSONObject(it) }
        val objects = listOfNotNull(data, vipInfo, first, vip)
        var level = 0
        objects.forEach { obj ->
            val superVip = firstInt(obj, "iSuperVip", "uHugeVipMask", "iHugeVip", "huge_vip")
            if (superVip > 0) return 7
            val plain = firstInt(
                obj,
                "vipType", "vip_type", "musicVipType", "iGreenDiamondLevel", "iVipLevel", "uVipMask",
            )
            if (plain > level) level = plain
        }
        return if (level > 0) 1 else 0
    }

    // ---------------------------------------------------------------------
    // 歌单
    // ---------------------------------------------------------------------

    /**
     * 账号的歌单：自建（`PlaylistBaseRead`）+ 收藏（`PlaylistFavRead`）+ 个人（`PersonalSvr`）。
     *
     * 三趟互为兜底：任意一趟失败只是少一份来源。`我喜欢` 是虚拟歌单（`dirid=201`），
     * 三个接口都可能不返回它，所以最后统一补一张排在最前。
     */
    suspend fun playlists(http: QqHttp, cookie: String): List<OnlinePlaylist> {
        val uin = QqCookie.uin(cookie)
        if (uin.isBlank()) return emptyList()
        val created = runCatching { createdPlaylists(http, cookie, uin) }.getOrNull().orEmpty()
        val collected = runCatching { collectedPlaylists(http, cookie, uin) }.getOrNull().orEmpty()
        val personal = runCatching { personalPlaylists(http, cookie, uin) }.getOrNull().orEmpty()
        val merged = LinkedHashMap<String, OnlinePlaylist>()
        (created + personal + collected).forEach { playlist ->
            val key = if (playlist.id == LIKED_ID) LIKED_ID else playlist.id
            val existing = merged[key]
            merged[key] = if (existing == null) {
                playlist
            } else {
                existing.copy(
                    name = existing.name.takeIf { it != UNNAMED } ?: playlist.name,
                    coverUrl = existing.coverUrl ?: playlist.coverUrl,
                    trackCount = maxOf(existing.trackCount, playlist.trackCount),
                    subscribed = existing.subscribed && playlist.subscribed,
                )
            }
        }
        val liked = merged.remove(LIKED_ID)?.copy(
            id = LIKED_ID,
            name = "我喜欢",
            isFavorite = true,
            subscribed = false,
        ) ?: OnlinePlaylist(
            id = LIKED_ID,
            providerId = PROVIDER_ID,
            name = "我喜欢",
            coverUrl = "https://q1.qlogo.cn/g?b=qq&nk=$uin&s=100",
            isFavorite = true,
        )
        return listOf(liked) + merged.values
    }

    private suspend fun createdPlaylists(http: QqHttp, cookie: String, uin: String): List<OnlinePlaylist> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "music.musicasset.PlaylistBaseRead")
                    put("method", "GetPlaylistByUin")
                    put("param", JSONObject().put("uin", uin))
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = data.optJSONArray("v_playlist")
            ?: data.optJSONArray("vPlaylist")
            ?: data.optJSONArray("playlist")
            ?: data.optJSONArray("list")
            ?: return emptyList()
        return rows(array, subscribed = false)
    }

    private suspend fun collectedPlaylists(http: QqHttp, cookie: String, uin: String): List<OnlinePlaylist> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "music.musicasset.PlaylistFavRead")
                    put("method", "CgiGetPlaylistFavInfo")
                    put(
                        "param",
                        JSONObject().apply {
                            put("uin", uin)
                            put("offset", 0)
                            put("size", 200)
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = data.optJSONArray("v_list")
            ?: data.optJSONArray("vList")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("cdlist")
            ?: return emptyList()
        return rows(array, subscribed = true)
    }

    private suspend fun personalPlaylists(http: QqHttp, cookie: String, uin: String): List<OnlinePlaylist> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "libPersonal.PersonalSvr")
                    put("method", "GetPlaylist")
                    put(
                        "param",
                        JSONObject().apply {
                            put("uin", uin)
                            put("req_num", 200)
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = data.optJSONArray("cdlist")
            ?: data.optJSONArray("v_playlist")
            ?: data.optJSONArray("vPlaylist")
            ?: return emptyList()
        return rows(array, subscribed = false)
    }

    private fun rows(array: JSONArray, subscribed: Boolean): List<OnlinePlaylist> {
        val out = ArrayList<OnlinePlaylist>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val dirid = firstString(item, "dirid", "dirId", "dir_id")
            val tid = firstString(item, "tid", "dissid", "diss_id", "dissId", "playlist_id", "playlistId")
            val isLiked = dirid == "201" || tid == "201"
            val id = when {
                isLiked -> LIKED_ID
                !dirid.isNullOrBlank() && dirid != "0" -> "dir:$dirid"
                !tid.isNullOrBlank() && tid != "0" -> "tid:$tid"
                else -> continue
            }
            val name = firstString(
                item, "dirName", "dirname", "dir_name", "DissName", "dissname", "diss_name",
                "Title", "title", "name",
            ) ?: if (isLiked) "我喜欢" else UNNAMED
            out += OnlinePlaylist(
                id = id,
                providerId = PROVIDER_ID,
                name = name,
                coverUrl = coverUrl(
                    firstString(
                        item, "diss_cover", "logo", "picurl", "picUrl", "pic_url", "bigpicUrl",
                        "bigpic_url", "albumPicUrl", "album_pic_url", "cover", "pic", "headurl",
                        "imgurl", "img", "portrait",
                    ),
                ),
                trackCount = firstInt(item, "songNum", "songnum", "song_cnt", "song_num", "cnt", "total_num", "totalNum"),
                creator = firstString(item, "nickname", "nick", "creator", "host_nickname", "hostname"),
                isFavorite = isLiked,
                subscribed = subscribed || firstBool(item, "subscribed", "isFav", "is_fav", "fav"),
                description = normalizeQqDescription(
                    firstString(item, "desc", "description", "diss_desc", "dissDesc"),
                ).takeIf { it.isNotEmpty() },
            )
        }
        return out
    }

    /**
     * 一份歌单的曲目。
     *
     * 自建/收藏歌单走 `GetSongList`（用 `dirid`）；「我喜欢」用 `dirId=201` 同一接口。
     * 广场/他人歌单（只有 `tid`）走 `uniform_get_Dissinfo`，失败再试 `playListPlaza`。
     */
    suspend fun playlistSongs(http: QqHttp, cookie: String, playlistId: String, limit: Int): OnlinePage<OnlineSong> {
        val songs = when {
            playlistId.startsWith("dir:") -> {
                val dirid = playlistId.removePrefix("dir:")
                dirSongs(http, cookie, dirid, limit)
                    .ifEmpty { tidSongs(http, cookie, dirid, limit) }
            }
            playlistId.startsWith("tid:") -> tidSongs(http, cookie, playlistId.removePrefix("tid:"), limit)
            // 老数据（没有前缀）按 dirid 猜一次，再按 tid 猜一次。
            else -> dirSongs(http, cookie, playlistId, limit)
                .ifEmpty { tidSongs(http, cookie, playlistId, limit) }
        }
        return OnlinePage(
            items = songs,
            total = songs.size,
            hasMore = false,
            nextOffset = songs.size,
        )
    }

    /**
     * 封面兜底：`GetSongList` 这类歌单接口只回 mid / 歌名 / 歌手，`album` 与封面会被裁掉。
     * 缺封面的逐首用 `get_song_detail_yqq` 补一次（并发 / 缓存由 [OnlineCoverFiller] 统一处理）。
     */
    suspend fun fillCovers(
        http: QqHttp,
        cookie: String,
        songs: List<OnlineSong>,
    ): List<OnlineSong> = OnlineCoverFiller.fill(
        songs = songs,
        cacheKey = { song -> song.sourceRef.mediaId },
        fetch = { song ->
            runCatching { detail(http, cookie, song.sourceRef.mediaId)?.album?.coverUrl }.getOrNull()
        },
    )

    private suspend fun dirSongs(http: QqHttp, cookie: String, dirid: String, limit: Int): List<OnlineSong> {
        val uin = QqCookie.uin(cookie)
        if (uin.isBlank()) return emptyList()
        val dirIdNum = dirid.toIntOrNull() ?: return emptyList()
        val out = LinkedHashMap<String, OnlineSong>()
        var begin = 0
        // QQ 的 GetSongList 单次上限约 300（sonnet 固定 300）：一次要 1000 会被截断，
        // 所以按 300 翻页拿全，用户才不会看到「歌单少了一半」。
        while (out.size < limit) {
            val num = minOf(limit - out.size, QQ_SONG_PAGE)
            val payload = JSONObject().apply {
                put("comm", comm(cookie))
                put(
                    "req_0",
                    JSONObject().apply {
                        put("module", "music.musicasset.PlaylistFavRead")
                        put("method", "GetSongList")
                        put(
                            "param",
                            JSONObject().apply {
                                put("dirId", dirIdNum)
                                put("uin", uin.toLongOrNull() ?: uin)
                                put("order", 1)
                                put("begin", begin)
                                put("num", num)
                            },
                        )
                    },
                )
            }
            val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
                ?: break
            val array = data.optJSONArray("songlist")
                ?: data.optJSONArray("songList")
                ?: data.optJSONArray("list")
                ?: break
            val page = songs(array)
            page.forEach { out.putIfAbsent(it.id, it) }
            if (array.length() < num || page.isEmpty()) break
            begin += array.length()
            if (begin <= 0) break
        }
        return out.values.toList()
    }

    private suspend fun tidSongs(http: QqHttp, cookie: String, disstid: String, limit: Int): List<OnlineSong> {
        val uniform = JSONObject().apply {
            put("comm", comm(cookie).put("cv", 4747474).put("needNewCode", 1))
            put(
                "req_1",
                JSONObject().apply {
                    put("module", "music.srfDissInfo.aiDissInfo")
                    put("method", "uniform_get_Dissinfo")
                    put(
                        "param",
                        JSONObject().apply {
                            put("disstid", disstid.toIntOrNull() ?: disstid)
                            put("userinfo", 1)
                            put("tag", 1)
                            put("orderlist", 1)
                            put("song_begin", 0)
                            put("song_num", limit)
                            put("onlysonglist", 0)
                            put("enc_host_uin", "")
                        },
                    )
                },
            )
        }
        musicu(http, cookie, uniform)
            ?.optJSONObject("req_1")
            ?.optJSONObject("data")
            ?.optJSONArray("songlist")
            ?.let { array -> songs(array).takeIf { it.isNotEmpty() }?.let { return it } }

        val plaza = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "playlist.PlayListPlazaServer")
                    put("method", "GetPlaylistById")
                    put(
                        "param",
                        JSONObject().apply {
                            put("id", disstid.toIntOrNull() ?: disstid)
                            put("num", limit)
                            put("onlysong", 0)
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, plaza)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = data.optJSONArray("songlist") ?: data.optJSONArray("songList") ?: return emptyList()
        return songs(array)
    }

    // ---------------------------------------------------------------------
    // 搜索
    // ---------------------------------------------------------------------

    /**
     * 搜索。
     *
     * 先打桌面版搜索接口；它**经常对未登录请求回空列表**（`code=0` 但 `list=[]`，
     * 连 `estimate_sum` 都有值），所以空结果必须再走一次 `smartbox` 联想接口。
     * 联想结果只有「名字 + 歌手 + mid」，专辑/时长/`media_mid` 要逐首补详情——
     * `media_mid` 是取流拼 `filename` 用的，缺了它会取不到地址。
     */
    suspend fun search(http: QqHttp, cookie: String, keyword: String, limit: Int, page: Int): List<OnlineSong> {
        val desktop = runCatching { desktopSearch(http, cookie, keyword, limit, page) }.getOrNull().orEmpty()
        if (desktop.isNotEmpty()) return desktop
        // 桌面版搜索对未登录请求常回空：先试匿名精简客户端搜索（结果带 mid + 数字 songid，
        // 歌词 GetPlayLyricInfo 可直接用），再退回只有 mid 的 smartbox 联想。
        val lite = runCatching { liteSearch(http, keyword, limit, page) }.getOrNull().orEmpty()
        if (lite.isNotEmpty()) return lite
        val hits = runCatching { smartbox(http, cookie, keyword) }.getOrNull().orEmpty()
        if (hits.isEmpty()) return emptyList()
        val picked = hits.take(limit.coerceIn(1, 30))
        val semaphore = Semaphore(4)
        return coroutineScope {
            picked.map { hit ->
                async {
                    semaphore.withPermit {
                        runCatching { detail(http, cookie, hit.mid) }.getOrNull()
                            ?: OnlineSong(
                                id = hit.mid,
                                name = hit.name,
                                // 留空交给详情补全：伪造的「未知歌手」会让补全判定失效。
                                artists = hit.singer.takeIf { it.isNotBlank() }
                                    ?.let { listOf(OnlineArtist(name = it)) }
                                    .orEmpty(),
                                sourceRef = PlaybackSourceRef.Online(
                                    providerId = PROVIDER_ID,
                                    mediaId = hit.mid,
                                    providerData = mapOf("mid" to hit.mid),
                                ),
                            )
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun desktopSearch(
        http: QqHttp,
        cookie: String,
        keyword: String,
        limit: Int,
        page: Int,
    ): List<OnlineSong> {
        val payload = JSONObject().apply {
            put("comm", JSONObject().apply { put("ct", 24); put("cv", 0) })
            put(
                "req_1",
                JSONObject().apply {
                    put("module", "music.search.SearchCgiService")
                    put("method", "DoSearchForQQMusicDesktop")
                    put(
                        "param",
                        JSONObject().apply {
                            put("remoteplace", "txt.yqq.song")
                            put("query", keyword)
                            put("search_type", 0)
                            put("num_per_page", limit.coerceIn(4, 30))
                            put("page_num", page)
                        },
                    )
                },
            )
        }
        val block = musicu(http, cookie, payload)?.optJSONObject("req_1") ?: return emptyList()
        val list = block.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONObject("song")
            ?.let { it.optJSONArray("list") ?: it.optJSONArray("itemlist") }
            ?: return emptyList()
        return songs(list)
    }

    /**
     * 匿名精简客户端搜索（`music.search.SearchCgiService/DoSearchForQQMusicLite`）：
     * 返回 `body.item_song`，字段与详情接口的 `track_info` 同形，能同时拿到 songmid 与数字 songid。
     */
    private suspend fun liteSearch(http: QqHttp, keyword: String, limit: Int, page: Int): List<OnlineSong> {
        val query = keyword.trim().take(60)
        if (query.isEmpty()) return emptyList()
        val param = JSONObject().apply {
            put("search_id", (Math.random() * 1e14).toLong().toString())
            put("remoteplace", "search.android.keyboard")
            put("query", query)
            put("search_type", 7)
            put("num_per_page", limit.coerceIn(1, 20))
            put("page_num", page.coerceAtLeast(1))
            put("highlight", 0)
            put("nqc_flag", 0)
            put("page_id", 1)
            put("grp", 1)
        }
        val payload = JSONObject().apply {
            put("comm", liteComm())
            put(
                "request",
                JSONObject().apply {
                    put("module", "music.search.SearchCgiService")
                    put("method", "DoSearchForQQMusicLite")
                    put("param", param)
                },
            )
        }
        val response = runCatching {
            http.postJson("$MUSICU?format=json", payload.toString(), mapOf("Content-Type" to "application/json"))
        }.getOrNull() ?: return emptyList()
        val body = runCatching { JSONObject(response.text) }.getOrNull() ?: return emptyList()
        if (body.optInt("code", -1) != 0) return emptyList()
        val request = body.optJSONObject("request") ?: return emptyList()
        if (request.optInt("code", -1) != 0) return emptyList()
        val items = request.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONArray("item_song")
            ?: return emptyList()
        return songs(items)
    }

    /** 与 QqProvider 的歌词请求同一套匿名 lite comm。 */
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

    private data class Hit(val mid: String, val name: String, val singer: String)

    /** `smartbox_new`：游客可用的联想接口，一次最多十来条。 */
    private suspend fun smartbox(http: QqHttp, cookie: String, keyword: String): List<Hit> {
        val query = linkedMapOf(
            "format" to "json",
            "key" to keyword,
            "g_tk" to "5381",
            "loginUin" to "0",
            "hostUin" to "0",
            "inCharset" to "utf8",
            "outCharset" to "utf-8",
            "notice" to "0",
            "platform" to "yqq.json",
            "needNewCode" to "0",
        )
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?" +
            query.entries.joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }
        val response = http.get(url, headers(cookie))
        val list = runCatching { JSONObject(response.text) }
            .getOrNull()
            ?.optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("itemlist")
            ?: return emptyList()
        val out = ArrayList<Hit>(list.length())
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val mid = firstString(item, "mid", "songmid", "id") ?: continue
            val name = firstString(item, "name", "title") ?: continue
            out += Hit(mid = mid, name = name, singer = firstString(item, "singer").orEmpty())
        }
        return out
    }

    /** `get_song_detail_yqq`：单首详情。列表里逗号拼多个 mid 会被回 404，只能逐首问。 */
    suspend fun detail(http: QqHttp, cookie: String, mid: String): OnlineSong? {
        val payload = JSONObject().apply {
            put("comm", JSONObject().apply { put("ct", 24); put("cv", 0) })
            put(
                "songinfo",
                JSONObject().apply {
                    put("module", "music.pf_song_detail_svr")
                    put("method", "get_song_detail_yqq")
                    put("param", JSONObject().put("song_mid", mid))
                },
            )
        }
        val track = musicu(http, cookie, payload)
            ?.optJSONObject("songinfo")
            ?.optJSONObject("data")
            ?.optJSONObject("track_info")
            ?: return null
        return normalize(track)
    }

    // ---------------------------------------------------------------------
    // 取流
    // ---------------------------------------------------------------------

    /** 取流结果：给了地址就 [url] 非空；没给就带 [message] 说明是哪一类限制。 */
    data class PlayUrl(
        val url: String? = null,
        val quality: String = "standard",
        val message: String? = null,
        val loginRequired: Boolean = false,
    )

    /**
     * `CgiGetVkey`：按音质从高到低拼 `filename`，取第一个有 `purl` 的。
     *
     * 会员曲在没票时不会报错，只是 `purl` 为空——所以「没有地址」必须当成
     * 「需要会员/版权不允许」报给用户，而不是「网络错误」。
     */
    suspend fun playUrl(
        http: QqHttp,
        cookie: String,
        mid: String,
        mediaMid: String,
        requestedQuality: String,
    ): PlayUrl {
        if (mid.isBlank()) return PlayUrl(message = "缺少歌曲 mid")
        val uin = QqCookie.uin(cookie)
        val key = QqCookie.playbackKey(cookie)
        if (uin.isBlank() || key.isBlank()) {
            return PlayUrl(message = "QQ 音乐需要先登录才能取播放地址", loginRequired = true)
        }
        val guid = (10_000_000 + (Math.random() * 90_000_000).toLong()).toString()
        val mediaIds = listOfNotNull(mediaMid.takeIf { it.isNotBlank() }, mid).distinct()
        val candidates = buildList {
            mediaIds.forEach { media ->
                qualitiesFrom(requestedQuality).forEach { quality ->
                    add(Triple(quality, media, quality.prefix + media + quality.ext))
                }
            }
        }
        val filenames = candidates.map { it.third }
        val payload = JSONObject().apply {
            put(
                "comm",
                JSONObject().apply {
                    put("uin", uin)
                    put("format", "json")
                    put("ct", 19)
                    put("cv", 0)
                    put("platform", "yqq.json")
                    put("authst", key)
                },
            )
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "vkey.GetVkeyServer")
                    put("method", "CgiGetVkey")
                    put(
                        "param",
                        JSONObject().apply {
                            put("guid", guid)
                            put("songmid", JSONArray().also { arr -> filenames.forEach { arr.put(mid) } })
                            put("songtype", JSONArray().also { arr -> filenames.forEach { arr.put(0) } })
                            put("uin", uin)
                            put("loginflag", 1)
                            put("platform", "20")
                            put("filename", JSONArray().also { arr -> filenames.forEach { arr.put(it) } })
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return PlayUrl(message = "QQ 音乐没有返回取流结果")
        val infos = data.optJSONArray("midurlinfo") ?: return PlayUrl(message = "QQ 音乐没有返回取流结果")
        var firstMessage: String? = null
        for (index in 0 until infos.length()) {
            val info = infos.optJSONObject(index) ?: continue
            val purl = info.optString("purl")
            if (purl.isNotBlank()) {
                val sip = data.optJSONArray("sip")?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: "https://ws.stream.qqmusic.qq.com/"
                val filename = info.optString("filename")
                val quality = candidates.firstOrNull { it.third == filename }?.first
                return PlayUrl(url = sip + purl, quality = quality?.label ?: "standard")
            }
            if (firstMessage == null) {
                firstMessage = info.optString("msg").takeIf { it.isNotBlank() }
                    ?: info.optString("tips").takeIf { it.isNotBlank() }
            }
        }
        return PlayUrl(message = firstMessage ?: "QQ 音乐没有给这首歌返回播放地址（可能是会员/版权限制）")
    }

    private fun qualitiesFrom(requested: String): List<Quality> {
        val start = when (requested.lowercase()) {
            "hires" -> 0
            "lossless" -> 1
            "ultra", "high", "exhigh" -> 2
            else -> 3
        }
        return QUALITIES.drop(start)
    }

    // ---------------------------------------------------------------------
    // 内部
    // ---------------------------------------------------------------------

    private suspend fun musicu(http: QqHttp, cookie: String, payload: JSONObject): JSONObject? {
        val response = runCatching { http.postJson("$MUSICU?format=json", payload.toString(), headers(cookie)) }
            .getOrNull() ?: return null
        return runCatching { JSONObject(response.text) }.getOrNull()
    }

    /** `comm` 是每个请求的公共身份；`ct=19` 表示带登录票据，`24` 是游客。 */
    private fun comm(cookie: String): JSONObject {
        val key = QqCookie.musicKey(cookie)
        return JSONObject().apply {
            put("uin", QqCookie.uin(cookie).ifBlank { "0" })
            put("format", "json")
            put("ct", if (key.isNotBlank()) 19 else 24)
            put("cv", 0)
            put("platform", "yqq.json")
            if (key.isNotBlank()) put("authst", key)
        }
    }

    private fun headers(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", UA)
        put("Referer", REFERER)
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    // ---------------------------------------------------------------------
    // 推荐（每日 30 首 / 私人 FM / 推荐歌单）
    // ---------------------------------------------------------------------

    /**
     * 每日 30 首。
     *
     * `music.recommend.RecommendFeed/get_recommend_feed` 只回「今天这一版日推」的容器信息
     * （`contentId` 是一个日推歌单的 disstid），曲目仍要按 disstid 走 [tidSongs] 取。
     * 少数账号/版本会直接把歌塞在 `songlist` 里，那种就直接用。
     */
    suspend fun dailySongs(http: QqHttp, cookie: String): List<OnlineSong> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "music.recommend.RecommendFeed")
                    put("method", "get_recommend_feed")
                    put("param", JSONObject().put("PageSize", 30))
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        data.optJSONArray("songlist")?.let { direct ->
            songs(direct).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val entries = firstArray(data, "recommendList", "recomList", "vecRecommend", "list", "content")
            ?: return emptyList()
        val disstid = (0 until entries.length()).firstNotNullOfOrNull { index ->
            val item = entries.optJSONObject(index) ?: return@firstNotNullOfOrNull null
            firstString(item, "contentId", "dissid", "dissId", "disstid", "id")
        } ?: return emptyList()
        return tidSongs(http, cookie, disstid, 30)
    }

    /**
     * 私人 FM / 猜你喜欢的一批。
     *
     * `music.radioProxy.MbTrackRadioSvr/get_radio_track`（`radiotype=3` 是「猜你喜欢」电台）。
     * 它每次回一小批，可以反复要——私人 FM 的续歌就靠它。
     */
    suspend fun personalFm(http: QqHttp, cookie: String, limit: Int = 30): List<OnlineSong> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "music.radioProxy.MbTrackRadioSvr")
                    put("method", "get_radio_track")
                    put(
                        "param",
                        JSONObject().apply {
                            put("radiotype", 3)
                            put("pagenum", 1)
                            put("PageSize", limit)
                            put("musicids", JSONArray())
                            put("onlysong", 0)
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = firstArray(data, "tracks", "songlist", "songList", "list", "vecSong")
            ?: return emptyList()
        return songs(array).take(limit)
    }

    /**
     * 推荐歌单（`playlist.HotRecommendServer/get_hot_recommend`，匿名也能读）。
     *
     * 各版本把它塞在 `content` / `v_playlist` / `list` 里，键名也不统一，所以这里按形状找数组，
     * 再走和「我的歌单」同一套 [rows] 解析——同一份歌单在首页与这里不会显示成两个名字。
     */
    suspend fun recommendedPlaylists(http: QqHttp, cookie: String, limit: Int): List<OnlinePlaylist> {
        val payload = JSONObject().apply {
            put("comm", comm(cookie))
            put(
                "req_0",
                JSONObject().apply {
                    put("module", "playlist.HotRecommendServer")
                    put("method", "get_hot_recommend")
                    put("param", JSONObject().apply {
                        put("async", 1)
                        put("cmd", 2)
                    })
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_0")?.optJSONObject("data")
            ?: return emptyList()
        val array = firstArray(data, "v_playlist", "vPlaylist", "content", "playlists", "list", "vecPlaylist")
            ?: return emptyList()
        return rows(array, subscribed = false).take(limit)
    }

    /** 在若干候选键里找第一个「元素是对象」的数组（各版本字段名不一致，只按形状认）。 */
    /**
     * 补一份 QQ 歌单的简介（上游 `song_list_detail` 匿名详情）。
     *
     * 只带 id 走 `uniform_get_Dissinfo`，从 `req_1.data` 里取 `desc`；读不到 / 请求失败返回 null，
     * 不影响歌单曲目本身的加载。
     */
    suspend fun playlistDetail(http: QqHttp, cookie: String, playlistId: String): OnlinePlaylist? {
        val disstid = playlistId.removePrefix("tid:").takeIf { it.isNotBlank() } ?: return null
        val payload = JSONObject().apply {
            put("comm", comm(cookie).put("cv", 4747474).put("needNewCode", 1))
            put(
                "req_1",
                JSONObject().apply {
                    put("module", "music.srfDissInfo.aiDissInfo")
                    put("method", "uniform_get_Dissinfo")
                    put(
                        "param",
                        JSONObject().apply {
                            put("disstid", disstid.toIntOrNull() ?: disstid)
                            put("userinfo", 1)
                            put("tag", 1)
                            put("orderlist", 1)
                            put("song_begin", 0)
                            put("song_num", 0)
                            put("onlysonglist", 0)
                            put("enc_host_uin", "")
                        },
                    )
                },
            )
        }
        val data = musicu(http, cookie, payload)?.optJSONObject("req_1")?.optJSONObject("data")
            ?: return null
        val item = data.optJSONArray("cdlist")?.optJSONObject(0) ?: data
        val description = normalizeQqDescription(
            firstString(item, "desc", "description", "diss_desc", "dissDesc"),
        ).takeIf { it.isNotEmpty() } ?: return null
        return OnlinePlaylist(
            id = playlistId,
            providerId = PROVIDER_ID,
            name = firstString(item, "dissname", "diss_name", "title") ?: "",
            coverUrl = coverUrl(firstString(item, "logo", "diss_cover", "picurl", "pic")),
            trackCount = firstInt(item, "songnum", "song_num", "total_song_num", "visitnum"),
            creator = firstString(item, "nickname", "creator"),
            description = description,
        )
    }

    private fun firstArray(data: JSONObject, vararg keys: String): JSONArray? =
        keys.firstNotNullOfOrNull { key ->
            data.optJSONArray(key)?.takeIf { array -> array.length() > 0 && array.optJSONObject(0) != null }
        }

    private fun songs(array: JSONArray): List<OnlineSong> {
        val out = ArrayList<OnlineSong>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            // 电台 / 推荐接口常把歌套在 `track_info` 里，字段与普通歌曲一致。
            normalize(item.optJSONObject("track_info") ?: item)?.let { out += it }
        }
        return out
    }

    private fun normalize(item: JSONObject): OnlineSong? {
        // mid 缺失时用 songid 兜底（sonnet 同款）：缺 mid 的歌在列表里先留住，
        // 丢掉会让歌单数目对不上，用户看到的就是「少了几首」。
        val mid = firstString(item, "mid", "songmid", "songMid")
            ?: firstString(item, "id", "songid", "songId", "songID")
            ?: return null
        val name = firstString(item, "name", "title", "songname", "songName") ?: return null
        val albumObj = item.optJSONObject("album")
        val albumMid = albumObj?.let { firstString(it, "mid", "pmid") }
            ?: firstString(item, "albummid", "albumMid")
        val albumName = albumObj?.let { firstString(it, "name", "title") }
            ?: (item.opt("album") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: firstString(item, "albumname", "albumName")
        val artists = parseArtists(item)
        val mediaMid = item.optJSONObject("file")?.optString("media_mid")?.takeIf { it.isNotBlank() }
            ?: firstString(item, "strMediaMid", "media_mid", "mediaMid")
            ?: ""
        // 数字 songID 是歌词接口 GetPlayLyricInfo 的必填参数（songID）；mid 是播放/歌曲 id。
        val songId = firstString(item, "songid", "songId", "songID")
            ?: firstString(item, "id")?.takeIf { it.all(Char::isDigit) }
        val interval = firstInt(item, "interval", "songInterval", "duration")
        // QQ 的 `interval` 是秒；个别接口直接给毫秒。
        val durationMs = if (interval > 1000) interval.toLong() else interval.toLong() * 1000L
        val albumCover = albumMid?.takeIf { it.isNotBlank() }?.let { albumCover(it) }
            ?: coverUrl(firstString(item, "albumimg", "albumImg", "albumpic", "albumPic", "pic") ?: "")
            ?: albumObj?.let {
                coverUrl(firstString(it, "pic", "picurl", "picUrl", "cover", "coverUrl") ?: "")
            }
        return OnlineSong(
            id = mid,
            name = name,
            // 同上：缺就空着，让列表兜底的详情接口去补真名。
            artists = artists,
            album = if (!albumName.isNullOrBlank() || albumCover != null) {
                OnlineAlbum(id = albumMid, name = albumName.orEmpty(), coverUrl = albumCover)
            } else {
                null
            },
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = PROVIDER_ID,
                mediaId = mid,
                providerData = buildMap {
                    put("mid", mid)
                    if (mediaMid.isNotBlank()) put("mediaMid", mediaMid)
                    albumMid?.takeIf { it.isNotBlank() }?.let { put("albumMid", it) }
                    songId?.takeIf { it.isNotBlank() }?.let { put("songId", it) }
                },
            ),
        )
    }

    private fun parseArtists(item: JSONObject): List<OnlineArtist> {
        val singer = item.optJSONArray("singer") ?: item.optJSONArray("singerInfo")
        val out = ArrayList<OnlineArtist>()
        if (singer != null) {
            for (index in 0 until singer.length()) {
                val raw = singer.optJSONObject(index) ?: continue
                val name = firstString(raw, "name", "title") ?: continue
                out += OnlineArtist(id = firstString(raw, "id", "mid"), name = name)
            }
        }
        if (out.isEmpty()) {
            // 部分老接口把歌手压成「A/B」一整串。
            firstString(item, "singer", "singername")?.split('/')?.forEach { name ->
                name.trim().takeIf { it.isNotBlank() }?.let { out += OnlineArtist(name = it) }
            }
        }
        return out
    }

    private fun albumCover(albumMid: String): String =
        "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"

    /** 封面地址规范化：`//` 补协议、`y.qq.com/music/photo_new` 换 CDN 主机、占位图当空。 */
    private fun coverUrl(raw: String?): String? {
        var url = raw?.trim().orEmpty()
        if (url.isBlank()) return null
        if (url.startsWith("//")) url = "https:$url"
        if (url.startsWith("http://")) url = "https://" + url.removePrefix("http://")
        if (url.contains("y.qq.com/music/photo_new/")) {
            url = url.replace("://y.qq.com/music/photo_new/", "://y.gtimg.cn/music/photo_new/")
        }
        if (url.contains("cover_qzone")) return null
        return url
    }

    private fun firstString(item: JSONObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            item.opt(key)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
        }

    private fun firstInt(item: JSONObject, vararg keys: String): Int =
        keys.firstNotNullOfOrNull { key -> item.opt(key)?.toString()?.toDoubleOrNull()?.toInt() } ?: 0

    private fun firstBool(item: JSONObject, vararg keys: String): Boolean =
        keys.any { key ->
            when (val value = item.opt(key)) {
                is Boolean -> value
                is Number -> value.toInt() > 0
                else -> value?.toString() == "true"
            }
        }

    private fun String.urlEncoded(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.name())

    /** 「我喜欢」用固定 id：它在三个接口里可能以 `tid` / `dirid` / 歌单名三种形态出现。 */
    const val LIKED_ID = "dir:201"
    const val PROVIDER_ID = "qq"
    private const val UNNAMED = "未命名歌单"
}
