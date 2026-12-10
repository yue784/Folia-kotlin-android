package dev.folia.domain.repository

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 引擎侧「在线占位地址 → 真实可播地址」的同步解析口。
 *
 * 为什么需要它：在线歌的取流地址有时效、且要先过平台签名，不可能在入队时就把
 * 整个歌单的地址都换成 http（几百首要等几百次请求，地址还会在排队时过期）。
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
 * 格式：`folia-online://<provider>/<mediaId>?<k=v&...>`。`providerData` 里带的是
 * 取流签名需要的附加身份（酷狗的 `albumAudioId`、QQ 的 `mediaMid` 等），
 * 只靠 `mediaId` 有的平台取不到地址。
 */
object OnlineTrackUri {
    const val SCHEME = "folia-online"

    data class Ref(
        val providerId: String,
        val mediaId: String,
        val extra: Map<String, String> = emptyMap(),
    )

    fun build(providerId: String, mediaId: String, extra: Map<String, String> = emptyMap()): String {
        val base = "$SCHEME://${enc(providerId)}/${enc(mediaId)}"
        if (extra.isEmpty()) return base
        val query = extra.entries
            .filter { it.value.isNotBlank() }
            .joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        return if (query.isEmpty()) base else "$base?$query"
    }

    fun parse(uri: String): Ref? {
        if (!uri.startsWith("$SCHEME://")) return null
        val rest = uri.removePrefix("$SCHEME://")
        val pathPart = rest.substringBefore('?')
        val queryPart = rest.substringAfter('?', "")
        val provider = pathPart.substringBefore('/').takeIf { it.isNotBlank() } ?: return null
        val mediaId = pathPart.substringAfter('/', "").takeIf { it.isNotBlank() } ?: return null
        val extra = if (queryPart.isBlank()) {
            emptyMap()
        } else {
            buildMap {
                queryPart.split('&').forEach { pair ->
                    val key = pair.substringBefore('=', "")
                    if (key.isNotBlank()) put(dec(key), dec(pair.substringAfter('=', "")))
                }
            }
        }
        return Ref(dec(provider), dec(mediaId), extra)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

