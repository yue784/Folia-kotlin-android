package dev.folia.domain.locator

import dev.folia.domain.model.LibraryCollectionCodec
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * [PlaybackSource] 的落盘编解码（纯函数）。
 *
 * 格式（行式文本，避免 JVM 单测依赖 org.json）：
 * ```
 * v1
 * <collection>            // LibraryCollectionCodec.encode 的一行
 * <songKey>               // 每行一个，URLEncoder 编码（避免换行 / 制表符）
 * ...
 * ```
 */
object PlaybackSourceCodec {

    private const val VERSION = "v1"

    fun encode(source: PlaybackSource): String = buildString {
        appendLine(VERSION)
        appendLine(LibraryCollectionCodec.encode(source.collection))
        source.songKeys.forEach { key -> appendLine(enc(key)) }
    }

    fun decode(text: String): PlaybackSource? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2 || lines[0].trim() != VERSION) return null
        val collection = LibraryCollectionCodec.decode(lines[1]) ?: return null
        val keys = lines.drop(2).map(::dec).filter { it.isNotBlank() }.toSet()
        if (keys.isEmpty()) return null
        return PlaybackSource(collection = collection, songKeys = keys)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun dec(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
