package dev.folia.domain.lyrics.nebbia

/**
 * 上游 `nebbiaCredits.ts` 的移植：最后一句唱完 2.5 秒后，在玻璃正中写曲名，下面小一点写歌手。
 *
 * 词的分组按空白切（上游在没有 `Intl.Segmenter` 时也走这条回退）。中日文曲名没有空格，
 * 会作为一个词交给构图；构图自身有三行/两行回退，放不下时会换行。
 */
object NebbiaCredits {

    /** 最后一句唱完后多久开写曲名。 */
    const val CREDITS_DELAY = 2.5

    private fun creditLine(text: String, t: Double, credits: String): NebbiaSourceLine {
        val gs = NebbiaChars.splitGraphemes(text)
        val chars = gs.mapIndexed { i, ch -> NebbiaChar(ch, t + i * 0.1, 0.5) }
        val last = chars.lastOrNull()
        val words = ArrayList<List<Int>>()
        var run = ArrayList<Int>()
        gs.forEachIndexed { i, ch ->
            if (ch.isBlank()) {
                if (run.isNotEmpty()) { words += run; run = ArrayList() }
            } else {
                run += i
            }
        }
        if (run.isNotEmpty()) words += run
        return NebbiaSourceLine(
            chars = chars,
            words = words,
            t = t,
            end = last?.let { it.t + it.d } ?: t,
            next = Double.POSITIVE_INFINITY,
            credits = credits,
        )
    }

    /**
     * 在整首歌词后面接上片尾两句。
     *
     * 没有歌词时也要接：曲名与歌手不依赖歌词。雾笺在歌词加载中或加载失败时，
     * 画面不能只剩一扇空窗——至少让片尾把「这首歌叫什么」写出来。
     */
    fun appendNebbiaCredits(
        source: List<NebbiaSourceLine>,
        title: String?,
        artist: String?,
    ): List<NebbiaSourceLine> {
        val name = title?.trim().orEmpty()
        if (name.isEmpty()) return source
        val at = (source.maxOfOrNull { it.end } ?: 0.0) + CREDITS_DELAY
        val out = source.mapIndexed { i, line ->
            if (i == source.size - 1) line.copy(next = minOf(line.next, at)) else line
        }.toMutableList()
        val titleLine = creditLine(name, at, "title")
        out += titleLine
        val by = artist?.trim().orEmpty()
        if (by.isNotEmpty()) {
            out += creditLine(by, titleLine.end + 0.2, "artist")
        }
        return out
    }
}
