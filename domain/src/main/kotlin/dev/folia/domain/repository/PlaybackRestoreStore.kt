package dev.folia.domain.repository

import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track

/**
 * 播放现场的一首「已入队」曲目快照。
 *
 * 为什么存完整曲目而不是只存 id：队列里既有曲库曲目，也有在线曲目
 * （`folia-online://…` 占位 uri）与刚搜到还没进库的歌。只存 id 的话，恢复时必须
 * 回曲库里一首首查——在线歌永远查不到，用户看到的就是「队列被清空了」。
 * 存下投影需要的全部字段，重启后不需要曲库就能把队列原样摆回去。
 */
data class RestoreTrack(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumId: Long = -1,
    val coverUrl: String? = null,
) {
    fun toTrack(): Track = Track(
        id = id,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        albumId = albumId,
        coverUrl = coverUrl,
    )

    companion object {
        fun of(track: Track): RestoreTrack = RestoreTrack(
            id = track.id,
            uri = track.uri,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            albumId = track.albumId,
            coverUrl = track.coverUrl,
        )
    }
}

/**
 * 播放现场（G8）：队列 + 当前第几首 + 播到哪儿 + 循环/随机，
 * 外加「这条队列是哪个平台的私人 FM」。
 *
 * [fmProviderId] 非 null 表示这段队列是电台：恢复后要接着续歌，否则 FM 会在重启后
 * 变成一条播完就停的普通队列。
 */
data class RestoreState(
    val tracks: List<RestoreTrack>,
    val index: Int,
    val positionMs: Long,
    val repeatMode: RepeatMode,
    val shuffleEnabled: Boolean = false,
    val fmProviderId: String? = null,
)

/**
 * 播放现场持久化契约。
 *
 * 写入分成两条路，因为它们的触发频率差了两个数量级：
 *  - [saveQueue]：队列 / 当前曲 / 循环模式 / 随机 / FM 变了才写（几百毫秒才可能有一次）；
 *  - [savePosition]：播放位置每隔几秒写一次，只写一个小数字，不碰队列本体。
 *
 * 合成一份写会让「每 5 秒重写整个队列文件」变成常态：几百首的队列每次几十到上百 KB，
 * 播一小时就是几十 MB 的无谓写入。
 */
interface PlaybackRestoreStore {
    /** 上次的现场；没有（首次安装 / 用户清空过队列）时为 null。 */
    suspend fun load(): RestoreState?

    /** 队列结构变了：整份落盘（含当前索引对应的位置）。 */
    suspend fun saveQueue(state: RestoreState)

    /** 只更新「播到哪儿」。索引对不上（已经换歌）时忽略这次写入。 */
    suspend fun savePosition(index: Int, positionMs: Long)

    suspend fun clear()
}

/**
 * 现场的文本编解码（纯函数，便于单测）。
 *
 * 不用 JSON 是为了让这份编解码留在 domain：`org.json` 在 JVM 单测里是空实现，
 * 一行 JSON 解析就能把「队列恢复」的测试拖进 Robolectric。这里用行式文本，
 * 每个字段过一遍 [java.net.URLEncoder]，换行 / 制表符 / 中文都不会把格式撑破。
 *
 * 格式：
 * ```
 * v2
 * head <TAB> index <TAB> repeat <TAB> shuffle <TAB> fm <TAB> position
 * track <TAB> id <TAB> uri <TAB> title <TAB> artist <TAB> album <TAB> duration <TAB> albumId <TAB> coverUrl
 * ```
 */
object PlaybackRestoreCodec {

    private const val VERSION = "v2"
    private const val HEAD = "head"
    private const val TRACK = "track"

    /** 上限：队列再长也只是「上次听到哪儿」，没必要把几万首写进磁盘。 */
    private const val MAX_TRACKS = 5_000

    fun encode(state: RestoreState): String = buildString {
        appendLine(VERSION)
        appendLine(
            listOf(
                HEAD,
                state.index.toString(),
                state.repeatMode.name,
                if (state.shuffleEnabled) "1" else "0",
                enc(state.fmProviderId.orEmpty()),
                state.positionMs.toString(),
            ).joinToString("\t"),
        )
        state.tracks.take(MAX_TRACKS).forEach { track ->
            appendLine(
                listOf(
                    TRACK,
                    enc(track.id),
                    enc(track.uri),
                    enc(track.title),
                    enc(track.artist),
                    enc(track.album),
                    track.durationMs.toString(),
                    track.albumId.toString(),
                    enc(track.coverUrl.orEmpty()),
                ).joinToString("\t"),
            )
        }
    }

    fun decode(text: String): RestoreState? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2 || lines[0].trim() != VERSION) return null
        val head = lines[1].split('\t')
        if (head.size < 6 || head[0] != HEAD) return null
        val index = head[1].toIntOrNull() ?: return null
        val repeat = RepeatMode.entries.firstOrNull { it.name == head[2] } ?: RepeatMode.OFF
        val shuffle = head[3] == "1"
        val fm = dec(head[4]).takeIf { it.isNotBlank() }
        val position = head[5].toLongOrNull() ?: 0L
        val tracks = lines.drop(2).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 9 || parts[0] != TRACK) return@mapNotNull null
            val id = dec(parts[1])
            val uri = dec(parts[2])
            if (id.isBlank() || uri.isBlank()) return@mapNotNull null
            RestoreTrack(
                id = id,
                uri = uri,
                title = dec(parts[3]),
                artist = dec(parts[4]),
                album = dec(parts[5]),
                durationMs = parts[6].toLongOrNull() ?: 0L,
                albumId = parts[7].toLongOrNull() ?: -1L,
                coverUrl = dec(parts[8]).takeIf { it.isNotBlank() },
            )
        }
        if (tracks.isEmpty()) return null
        return RestoreState(
            tracks = tracks,
            index = index.coerceIn(0, tracks.lastIndex),
            positionMs = position.coerceAtLeast(0L),
            repeatMode = repeat,
            shuffleEnabled = shuffle,
            fmProviderId = fm,
        )
    }

    private fun enc(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    private fun dec(value: String): String =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
