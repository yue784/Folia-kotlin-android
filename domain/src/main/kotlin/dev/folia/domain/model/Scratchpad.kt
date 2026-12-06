package dev.folia.domain.model

/**
 * 便签（scratchpad）—— 契约 01 号「弹层体系 · scratchpad」/ 23 号主页组的三项设置。
 *
 * 便签是「听歌时的草稿纸」：按曲目 id 存一段自由文本，不参与播放、不进曲库。
 * 存取由 `ScratchpadRepository` 负责（`Map<trackId, text>`），这里只定义文本规则（纯函数）。
 */
object ScratchpadText {

    /** 单条便签的字符上限：够写几十行，又不至于把 DataStore 撑爆。 */
    const val MAX_CHARS = 8000

    /**
     * 写入前的规范化：
     *  - 统一 `\r\n` / `\r` 为 `\n`；
     *  - 去掉行尾空白（避免手机输入法留下的空格让"空便签"判不出来）；
     *  - 去掉开头结尾的空行；
     *  - 超过 [MAX_CHARS] 截断（按字符，不拆代理对）。
     */
    fun normalize(input: String): String {
        val unified = input.replace("\r\n", "\n").replace('\r', '\n')
        val trimmedLines = unified.split('\n').joinToString("\n") { it.trimEnd() }
        val trimmed = trimmedLines.trim('\n')
        if (trimmed.length <= MAX_CHARS) return trimmed
        val end = if (trimmed[MAX_CHARS - 1].isHighSurrogate()) MAX_CHARS - 1 else MAX_CHARS
        return trimmed.substring(0, end)
    }

    /** 规范化后没有内容 = 空便签（保存时等价于删除）。 */
    fun isBlank(input: String): Boolean = normalize(input).isEmpty()

    /** 行数（空文本算 0）。 */
    fun lineCount(text: String): Int {
        val normalized = normalize(text)
        return if (normalized.isEmpty()) 0 else normalized.count { it == '\n' } + 1
    }

    /** 字符数（不含被 trim 掉的尾部空白之外的处理，直接按规范化文本计）。 */
    fun charCount(text: String): Int = normalize(text).length

    /** 列表里的一行摘要：压缩空白、截断到 [max] 个字符。 */
    fun preview(text: String, max: Int = 48): String {
        val flat = normalize(text).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (flat.length <= max) return flat
        val cut = if (flat[max - 1].isHighSurrogate()) max - 1 else max
        return flat.substring(0, cut).trimEnd() + "…"
    }
}
