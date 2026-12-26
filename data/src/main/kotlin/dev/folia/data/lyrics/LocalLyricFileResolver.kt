package dev.folia.data.lyrics

import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.LocalLyricSidecar
import dev.folia.domain.lyrics.LyricFormat
import dev.folia.domain.lyrics.LyricFormatDetection
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.Track
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 本地曲目 → sidecar 歌词文件 → 解析结果。
 *
 * 对应上游 `localMusicService.ts` 的 sidecar 发现 + `lyrics/adapters/LocalFileLyricAdapter` +
 * `lyricFileDecoding.ts`。与上游一致的地方：
 *  - 文件名匹配 `track.lrc` 与 `track.mp3.lrc` 两种写法；
 *  - 主歌词按用户格式优先级取第一个，翻译取 `.t.lrc` / `.t.vtt`；
 *  - 解码顺序：BOM → 严格 UTF-8 → GB18030 兜底，换行统一为 `\n`。
 *
 * 加密 KRC（字节以 `krc1` 开头）按上游 XOR+zlib 解密后继续解析（[LyricCrypto.krcDecrypt]）；
 * 解密失败按无歌词处理，同名的明文歌词或在线歌词仍会兜底。
 */
/** 命中的 sidecar 歌词：解析结果 + 被选中的文件名 + 嗅探到的格式（供歌词页签展示真实来源）。 */
data class LocalLyricResolution(
    val lyrics: ParsedLyrics,
    val fileName: String,
    val format: LyricFormat,
)

class LocalLyricFileResolver {

    /** 解析该本地曲目的 sidecar 歌词；没有可读歌词返回 null。 */
    fun resolve(track: Track, order: List<LocalLyricFileFormat> = LocalLyricFormatOrder.DEFAULT): ParsedLyrics? =
        resolveDetailed(track, order)?.lyrics

    /** 同 [resolve]，同时带出命中的歌词文件名与格式；没有可读歌词返回 null。 */
    fun resolveDetailed(
        track: Track,
        order: List<LocalLyricFileFormat> = LocalLyricFormatOrder.DEFAULT,
    ): LocalLyricResolution? {
        if (track.folderPath.isBlank() || track.fileName.isBlank()) return null
        val directory = File(track.folderPath)
        if (!directory.isDirectory) return null
        val siblingNames = directory.list()?.toList() ?: return null

        val winner = LocalLyricSidecar.lyricCandidates(track.fileName, siblingNames, order).firstOrNull()
            ?: return null
        val lyricText = readText(File(directory, winner)) ?: return null

        val translationName = LocalLyricSidecar.translationCandidate(track.fileName, siblingNames, order)
        val translationText = translationName
            ?.let { readText(File(directory, it)) }
            ?: ""

        val format = resolveFormat(winner, lyricText) ?: return null
        val parsed = runCatching { LyricParsers.parse(lyricText, format, translationText) }.getOrNull()
            ?: return null
        return LocalLyricResolution(lyrics = parsed, fileName = winner, format = format)
    }

    /**
     * 顺序：先看扩展名能否直接确定（vtt/ttml/qrc/yrc/krc），否则按内容嗅探（lrc 与增强 lrc）。
     * `.fia` 与 `.lrc` 都走内容嗅探——增强 LRC 也用 `.lrc`。
     */
    private fun resolveFormat(fileName: String, text: String): LyricFormat? {
        LyricFormatDetection.detectFromFileName(fileName)?.let { return it }
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "lrc", "fia" -> LyricFormatDetection.detect(text)
            else -> null
        }
    }

    private fun readText(file: File): String? {
        if (!file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        // 加密 KRC（"krc1" 魔数）：跳过 4 字节头、XOR 解密并 zlib 解压。
        if (bytes.size >= 4 && bytes[0] == 0x6B.toByte() && bytes[1] == 0x72.toByte() &&
            bytes[2] == 0x63.toByte() && bytes[3] == 0x31.toByte()
        ) {
            val decrypted = runCatching { LyricCrypto.krcDecrypt(bytes) }.getOrNull() ?: return null
            return normalizeLineEndings(decrypted)
        }
        return normalizeLineEndings(decode(bytes))
    }

    /** 照搬 `decodeLyricText`：BOM 优先；否则严格 UTF-8；失败退回 GB18030；再失败按 UTF-8 尽力解。 */
    private fun decode(bytes: ByteArray): String {
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (startsWith(bytes, 0xFF, 0xFE)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (startsWith(bytes, 0xFE, 0xFF)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)

        decodeStrict(bytes, Charsets.UTF_8)?.let { return it }
        runCatching { decodeStrict(bytes, Charset.forName("GB18030")) }.getOrNull()?.let { return it }
        return String(bytes, Charsets.UTF_8)
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun startsWith(bytes: ByteArray, vararg prefix: Int): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it].toByte() }

    private fun normalizeLineEndings(text: String): String = text.replace(Regex("\\r\\n?"), "\n")
}
