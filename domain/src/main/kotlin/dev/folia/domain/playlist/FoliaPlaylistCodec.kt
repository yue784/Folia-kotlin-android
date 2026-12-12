package dev.folia.domain.playlist

import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.FoliaPlaylistOrigin
import dev.folia.domain.model.PlaylistEntryRef
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 歌单文件编解码：本端 `.folia` 与通用 `.m3u / .m3u8`。
 *
 * 为什么不用 JSON：domain 是纯 JVM 模块，为了一个歌单文件引入 JSON 解析器（或让 Android
 * 运行时的 `org.json` 和依赖里的 `org.json` 打架）不值得。这里用的是**逐行、制表符分隔、
 * 字段 URL 编码**的文本格式：可读、可 diff、坏一行只丢一行，不整份解析失败。
 *
 * 编码方向刻意做成「能读回自己写的东西」：导出 → 换机 → 导入，条目、顺序、来源、
 * 加入时间都要原样回来。M3U 只保证「歌能回来」，来源信息会降级。
 */
object FoliaPlaylistCodec {

    private const val HEADER = "#FOLIA-PLAYLIST 1"
    private const val SEP = "\t"

    // ---------------- .folia ----------------

    fun encode(playlist: FoliaPlaylist): String = buildString {
        appendLine(HEADER)
        appendLine("#id$SEP${enc(playlist.id)}")
        appendLine("#name$SEP${enc(playlist.name)}")
        appendLine("#created$SEP${playlist.createdAt}")
        appendLine("#updated$SEP${playlist.updatedAt}")
        appendLine("#favorite$SEP${if (playlist.isFavorite) 1 else 0}")
        playlist.origin?.let { origin ->
            appendLine(
                "#origin$SEP${enc(origin.providerId)}$SEP${enc(origin.collectionId)}$SEP" +
                    "${enc(origin.name)}$SEP${origin.savedAt}$SEP${enc(origin.collectionType)}",
            )
        }
        playlist.entries.forEach { entry ->
            when (val ref = entry.ref) {
                is PlaylistEntryRef.Local -> appendLine(
                    "L$SEP${enc(ref.trackId)}$SEP${entry.addedAt}$SEP${if (entry.fromOrigin) 1 else 0}",
                )

                is PlaylistEntryRef.Online -> appendLine(
                    "O$SEP${enc(ref.providerId)}$SEP${enc(ref.mediaId)}$SEP" +
                        "${enc(ref.title)}$SEP${enc(ref.artist)}$SEP${enc(ref.album)}$SEP" +
                        "${enc(ref.coverUrl.orEmpty())}$SEP${ref.durationMs}$SEP" +
                        "${enc(encodeData(ref.providerData))}$SEP${entry.addedAt}$SEP${if (entry.fromOrigin) 1 else 0}",
                )
            }
        }
    }

    /**
     * 解析失败返回 null（整份不是 .folia），单行坏了只跳过该行。
     *
     * 这个区分很重要：整份解析失败要告诉用户「这不是歌单文件」，而一行坏了不该让
     * 另外九百首也丢掉。
     */
    fun decode(text: String): FoliaPlaylist? {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        if (lines.firstOrNull()?.trim() != HEADER) return null

        var id = ""
        var name = ""
        var createdAt = 0L
        var updatedAt = 0L
        var favorite = false
        var origin: FoliaPlaylistOrigin? = null
        val entries = ArrayList<FoliaPlaylistEntry>()

        lines.drop(1).forEach { line ->
            if (line.isBlank() || line.startsWith("#FOLIA-PLAYLIST")) return@forEach
            if (line.startsWith("#")) {
                val parts = line.split(SEP)
                when (parts[0]) {
                    "#id" -> id = dec(parts.getOrElse(1) { "" })
                    "#name" -> name = dec(parts.getOrElse(1) { "" })
                    "#created" -> createdAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    "#updated" -> updatedAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    "#favorite" -> favorite = parts.getOrNull(1) == "1"
                    "#origin" -> {
                        if (parts.size >= 6) {
                            origin = FoliaPlaylistOrigin(
                                providerId = dec(parts[1]),
                                collectionId = dec(parts[2]),
                                name = dec(parts[3]),
                                savedAt = parts[4].toLongOrNull() ?: 0L,
                                collectionType = dec(parts[5]).ifBlank { "playlist" },
                            )
                        }
                    }
                }
                return@forEach
            }
            when (val kind = line.substringBefore(SEP)) {
                "L" -> {
                    val parts = line.split(SEP)
                    val trackId = parts.getOrNull(1)?.let(::dec)?.takeIf { it.isNotBlank() } ?: return@forEach
                    entries += FoliaPlaylistEntry(
                        ref = PlaylistEntryRef.Local(trackId),
                        addedAt = parts.getOrNull(2)?.toLongOrNull() ?: 0L,
                        fromOrigin = parts.getOrNull(3) == "1",
                    )
                }

                "O" -> {
                    val parts = line.split(SEP)
                    if (parts.size < 10) return@forEach
                    val providerId = dec(parts[1])
                    val mediaId = dec(parts[2])
                    if (providerId.isBlank() || mediaId.isBlank()) return@forEach
                    entries += FoliaPlaylistEntry(
                        ref = PlaylistEntryRef.Online(
                            providerId = providerId,
                            mediaId = mediaId,
                            title = dec(parts[3]),
                            artist = dec(parts[4]),
                            album = dec(parts[5]),
                            coverUrl = dec(parts[6]).takeIf { it.isNotBlank() },
                            durationMs = parts[7].toLongOrNull() ?: 0L,
                            providerData = decodeData(dec(parts[8])),
                        ),
                        addedAt = parts[9].toLongOrNull() ?: 0L,
                        fromOrigin = parts.getOrNull(10) == "1",
                    )
                }

                else -> Unit // 认不出的行跳过：将来加字段时旧版本仍能读
            }
        }

        if (id.isBlank() || name.isBlank()) return null
        return FoliaPlaylist(
            id = id,
            name = name,
            createdAt = createdAt,
            updatedAt = updatedAt,
            isFavorite = favorite,
            origin = origin,
            entries = entries,
        )
    }

    // ---------------- M3U ----------------

    /** M3U 的单条：`ref` 能认出本端协议时就有；普通文件路径只有 [path]。 */
    data class M3uEntry(
        val ref: PlaylistEntryRef?,
        val path: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
    )

    /**
     * 导出 M3U。
     *
     * 本端没有「文件路径」这个概念（本地曲目是 MediaStore id），所以行写成本端协议
     * `folia://local/<trackId>`、`folia://online/<providerId>/<mediaId>`。这样导出的文件
     * **本端能原样读回**；其它播放器会把它们当成无法识别的地址跳过——这是诚实的降级：
     * 宁可别的播放器不认，也不要写一个看起来像路径、实际指向不存在的文件的假地址。
     */
    fun m3uEncode(playlist: FoliaPlaylist): String = buildString {
        appendLine("#EXTM3U")
        playlist.entries.forEach { entry ->
            val ref = entry.ref
            val seconds = (durationMsOf(ref) / 1000).coerceAtLeast(0)
            val label = labelOf(ref)
            appendLine("#EXTINF:$seconds,$label")
            appendLine(
                when (ref) {
                    is PlaylistEntryRef.Local -> "folia://local/${enc(ref.trackId)}"
                    is PlaylistEntryRef.Online -> "folia://online/${enc(ref.providerId)}/${enc(ref.mediaId)}"
                },
            )
        }
    }

    /** 解析 M3U：认 `#EXTINF` 的时长与标题，认 `folia://` 协议行；其它行当普通路径。 */
    fun m3uDecode(text: String): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        var pendingDuration = 0L
        var pendingLabel = ""
        var sawHeader = false

        text.lineSequence().forEach { raw ->
            val line = raw.trim().trimEnd('\r')
            when {
                line.isBlank() -> Unit
                line.startsWith("#EXTM3U") -> sawHeader = true
                line.startsWith("#EXTINF:") -> {
                    val body = line.removePrefix("#EXTINF:")
                    val comma = body.indexOf(',')
                    pendingDuration = (if (comma >= 0) body.substring(0, comma) else body)
                        .trim().toDoubleOrNull()?.times(1000)?.toLong() ?: 0L
                    pendingLabel = if (comma >= 0) body.substring(comma + 1).trim() else ""
                }

                line.startsWith("#") -> Unit
                else -> {
                    val path = line
                    val ref = parseFoliaUri(path)
                    val (artist, title) = splitLabel(pendingLabel)
                    out += M3uEntry(
                        ref = ref,
                        path = path,
                        title = title,
                        artist = artist,
                        durationMs = pendingDuration,
                    )
                    pendingDuration = 0L
                    pendingLabel = ""
                }
            }
        }
        // 没有 #EXTM3U 的裸路径列表也接受：很多工具导出的就是一行一个路径。
        return if (out.isEmpty() && !sawHeader && text.isNotBlank()) {
            text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { M3uEntry(ref = parseFoliaUri(it), path = it, title = "", artist = "", durationMs = 0L) }
                .toList()
        } else {
            out
        }
    }

    private fun parseFoliaUri(uri: String): PlaylistEntryRef? {
        if (!uri.startsWith("folia://")) return null
        val rest = uri.removePrefix("folia://")
        val parts = rest.split("/")
        return when {
            parts.size >= 2 && parts[0] == "local" ->
                PlaylistEntryRef.Local(dec(parts[1])).takeIf { dec(parts[1]).isNotBlank() }

            parts.size >= 3 && parts[0] == "online" ->
                PlaylistEntryRef.Online(
                    providerId = dec(parts[1]),
                    mediaId = dec(parts[2]),
                    title = "",
                    artist = "",
                ).takeIf { dec(parts[1]).isNotBlank() && dec(parts[2]).isNotBlank() }

            else -> null
        }
    }

    private fun splitLabel(label: String): Pair<String, String> {
        if (label.isBlank()) return "" to ""
        val dash = label.indexOf(" - ")
        return if (dash > 0) {
            label.substring(0, dash).trim() to label.substring(dash + 3).trim()
        } else {
            "" to label.trim()
        }
    }

    private fun durationMsOf(ref: PlaylistEntryRef): Long = when (ref) {
        is PlaylistEntryRef.Local -> 0L
        is PlaylistEntryRef.Online -> ref.durationMs
    }

    private fun labelOf(ref: PlaylistEntryRef): String = when (ref) {
        is PlaylistEntryRef.Local -> ref.trackId
        is PlaylistEntryRef.Online -> listOf(ref.artist, ref.title).filter { it.isNotBlank() }.joinToString(" - ")
    }

    // ---------------- 编码工具 ----------------

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun dec(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }
        .getOrDefault(value)

    /** providerData：`k1=v1&k2=v2` 后整体再 URL 编码，避免与制表符/换行冲突。 */
    private fun encodeData(data: Map<String, String>): String =
        data.entries
            .filter { it.key.isNotBlank() }
            .joinToString("&") { "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}" }

    private fun decodeData(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            dec(pair.substring(0, eq)) to dec(pair.substring(eq + 1))
        }.toMap()
    }
}
