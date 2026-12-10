package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import org.json.JSONArray
import org.json.JSONObject

/**
 * 飞牛曲目对象的字段映射。
 *
 * 单独拿出来有两个原因：
 *  1. 曲目列表、搜索、漫游给的都是同一种 track 对象，映射只该有一份；
 *  2. 它是纯函数（只读 JSON），可以脱离 Android / 网络直接测。
 */
internal object FeiniuTracks {

    fun songOf(item: JSONObject, server: String): OnlineSong? {
        val guid = item.optString("guid").trim()
        if (guid.isBlank()) return null
        val album = item.optJSONObject("album")
        val coverId = item.optString("coverId").ifBlank { album?.optString("coverId").orEmpty() }
        val artists = item.optJSONArray("artists")?.objects().orEmpty().mapNotNull { raw ->
            val name = raw.optString("name").trim()
            if (name.isBlank()) null else OnlineArtist(id = raw.optString("guid").takeIf { it.isNotBlank() }, name = name)
        }
        val providerData = buildMap {
            if (coverId.isNotBlank()) put("coverId", coverId)
            // accessStatus=3 是「音频文件已被删掉」：播不出来，界面该早点说清楚。
            if (item.optInt("accessStatus", 0) == 3 || item.optBoolean("isAudioFileDeleted")) {
                put("unavailable", "1")
            }
        }
        return OnlineSong(
            id = guid,
            name = item.optString("title").ifBlank { item.optString("name") }.ifBlank { "未知标题" },
            artists = artists,
            album = OnlineAlbum(
                id = album?.optString("guid")?.takeIf { it.isNotBlank() },
                name = album?.optString("name").orEmpty().ifBlank { "未知专辑" },
                coverUrl = FeiniuUrls.coverUrl(server, coverId),
            ),
            durationMs = item.optLong("duration", 0L).coerceAtLeast(0L),
            sourceRef = PlaybackSourceRef.Online(
                providerId = PROVIDER_ID,
                mediaId = guid,
                providerData = providerData,
            ),
        )
    }

    const val PROVIDER_ID = "feiniu"

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}

/**
 * 「漫游」= 飞牛自己的随机播放。
 *
 * 它不是「一次给一批」的接口，而是一条链：`roam-start` 给 current / next，
 * 之后每次 `roam-next?relativeRoamId=<current 的 roamId>` 再往前挪一格。
 * 每一步返回的都是 `{roamId, track}` 这种包一层的节点，所以解析只有这一处。
 */
internal object FeiniuRoam {

    /** 一个节点：`(roamId, 曲目)`。节点缺失时两项都是 null。 */
    data class Entry(val cursor: String?, val song: OnlineSong?)

    fun entry(data: JSONObject, key: String, server: String): Entry {
        val node = data.optJSONObject(key) ?: return Entry(null, null)
        // 有的固件是 `{roamId, track}`，也有把 track 字段摊平在同一层的；两种都认。
        val track = node.optJSONObject("track") ?: node
        val cursor = node.optString("roamId").ifBlank { track.optString("roamId") }
            .trim()
            .takeIf { it.isNotBlank() }
        return Entry(cursor, FeiniuTracks.songOf(track, server))
    }
}

/**
 * 沿漫游链攒歌的那点状态机（去重、跳过队列里已有的、防止在同一个 roamId 上打转）。
 *
 * 抽出来是因为它是这段逻辑里唯一容易错、又跟网络无关的部分：请求循环本身没什么好测的，
 * 「同一首被算两次」「游标不动时死循环」才是会在用户手上变成「电台卡住」的东西。
 */
internal class FeiniuRoamWalker(
    private val limit: Int,
    private val exclude: Set<String> = emptySet(),
) {
    private val collected = LinkedHashMap<String, OnlineSong>()
    private val walked = HashSet<String>()

    val size: Int get() = collected.size

    /** 收下一首；已经收过、或它在队列里（[exclude]）时返回 false。 */
    fun accept(song: OnlineSong?): Boolean {
        if (song == null) return false
        if ("${FeiniuTracks.PROVIDER_ID}:${song.id}" in exclude) return false
        if (collected.containsKey(song.id)) return false
        collected[song.id] = song
        return true
    }

    /** 还能不能往前走：没攒够、有游标、且这个游标没走过。 */
    fun canWalk(cursor: String?): Boolean =
        !cursor.isNullOrBlank() && collected.size < limit && cursor !in walked

    fun markWalked(cursor: String) {
        walked += cursor
    }

    fun result(): List<OnlineSong> = collected.values.toList()
}
