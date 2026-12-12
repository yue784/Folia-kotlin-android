package dev.folia.domain.repository

import dev.folia.domain.model.OnlineSong
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 引擎侧「在线占位地址 → 真实可播地址」的同步解析口。
 *
 * 为什么需要它：在线歌的取流地址有时效、且要先过平台签名，不可能在入队时就把
 * 整个歌单的地址都换成 http（几百次要等几百次请求，地址还会在排队时过期）。
 * 所以队列里放的是 `folia-online://<provider>/<mediaId>` 这样的占位 uri，
 * ExoPlayer 真正播到那一首时才回调这里换真实地址 —— 对齐 sonnet 的懒解析
 * （`playFromQueue` 把整队列交给原生，原生逐首解析）。
 *
 * 实现必须在非主线程可阻塞（DataSource 在 IO 线程调用），内部自己收敛到 IO。
 */
fun interface OnlineAudioResolver {
    /**
     * @param placeholderUri 队列里的占位 uri（含平台与曲目身份）。
     * @return 真实可播的地址（外加取流要带的头）；null = 这首拿不到地址
     *         （引擎按失败处理，跳下一首）。
     */
    fun resolve(placeholderUri: String): ResolvedAudio?
}

/**
 * 解析结果：地址 + 取流头。
 *
 * 只回一个字符串的旧形状对托管平台够用（凭据签在 query 里），对自建 NAS 不够：
 * 飞牛的串流只认 `Cookie: music-token=…`，头必须和地址一起走到数据源。
 */
data class ResolvedAudio(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 在线占位 uri 的编解码（queue ↔ 引擎 ↔ 取流 三方共用同一套格式）。
 *
 * 格式：`folia-online://<provider>/<mediaId>?<k=v&...>`。query 里装两类字段：
 *  - **平台身份**（[Ref.extra]）：取流签名需要的附加身份，酷狗的 `albumAudioId`、
 *    QQ 的 `mediaMid` 等，只靠 `mediaId` 有的平台取不到地址；
 *  - **展示元数据**（[Meta]，键名统一 `m_` 前缀）：歌名 / 歌手 / 专辑 / 时长。
 *
 * 为什么元数据要跟着 uri 走：解析口只拿得到这串 uri，队列里的 `Track` 到不了那一层，
 * 而自定义音源（洛雪脚本）取址时必须拿歌名歌手回平台匹配 —— 只有 mediaId 时它匹配不到，
 * 表现就是「这首听不了」。两类字段在 [parse] 时分开，避免把 `m_*` 当参数发给平台。
 */
object OnlineTrackUri {
    const val SCHEME = "folia-online"

    /** 占位 uri 随身带的展示元数据，只用于取址与补全，不参与播放控制。 */
    data class Meta(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
    )

    data class Ref(
        val providerId: String,
        val mediaId: String,
        val extra: Map<String, String> = emptyMap(),
        val meta: Meta = Meta(),
    )

    private const val META_TITLE = "m_t"
    private const val META_ARTIST = "m_a"
    private const val META_ALBUM = "m_b"
    private const val META_DURATION = "m_d"

    /**
     * 直接从 [OnlineSong] 生成占位 uri：身份与元数据一次带全。
     *
     * 入队处都走这个重载，避免「接了新入口、忘了带歌名歌手」——那类漏项只会
     * 在某一个平台的某一类曲目上表现为「听不了」，很难在测试里发现。
     */
    fun build(song: OnlineSong): String = build(
        providerId = song.sourceRef.providerId,
        mediaId = song.sourceRef.mediaId,
        extra = song.sourceRef.providerData,
        meta = Meta(
            title = song.name,
            artist = song.artistText,
            album = song.album?.name.orEmpty(),
            durationMs = song.durationMs,
        ),
    )

    fun build(
        providerId: String,
        mediaId: String,
        extra: Map<String, String> = emptyMap(),
        meta: Meta = Meta(),
    ): String {
        val base = "$SCHEME://${enc(providerId)}/${enc(mediaId)}"
        val query = buildList {
            extra.entries
                .filter { it.value.isNotBlank() }
                .forEach { add("${enc(it.key)}=${enc(it.value)}") }
            meta.title.takeIf { it.isNotBlank() }?.let { add("$META_TITLE=${enc(it)}") }
            meta.artist.takeIf { it.isNotBlank() }?.let { add("$META_ARTIST=${enc(it)}") }
            meta.album.takeIf { it.isNotBlank() }?.let { add("$META_ALBUM=${enc(it)}") }
            if (meta.durationMs > 0L) add("$META_DURATION=${meta.durationMs}")
        }.joinToString("&")
        return if (query.isEmpty()) base else "$base?$query"
    }

    fun parse(uri: String): Ref? {
        if (!uri.startsWith("$SCHEME://")) return null
        val rest = uri.removePrefix("$SCHEME://")
        val pathPart = rest.substringBefore('?')
        val queryPart = rest.substringAfter('?', "")
        val provider = pathPart.substringBefore('/').takeIf { it.isNotBlank() } ?: return null
        val mediaId = pathPart.substringAfter('/', "").takeIf { it.isNotBlank() } ?: return null
        val extra = LinkedHashMap<String, String>()
        val metaValues = HashMap<String, String>()
        if (queryPart.isNotBlank()) {
            queryPart.split('&').forEach { pair ->
                val key = pair.substringBefore('=', "")
                if (key.isNotBlank()) {
                    val value = dec(pair.substringAfter('=', ""))
                    if (key.startsWith("m_")) metaValues[key] = value else extra[dec(key)] = value
                }
            }
        }
        val meta = Meta(
            title = metaValues[META_TITLE].orEmpty(),
            artist = metaValues[META_ARTIST].orEmpty(),
            album = metaValues[META_ALBUM].orEmpty(),
            durationMs = metaValues[META_DURATION]?.toLongOrNull() ?: 0L,
        )
        return Ref(dec(provider), dec(mediaId), extra, meta)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
