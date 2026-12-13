package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import dev.folia.domain.model.TimedLine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 真机上的在线歌词是**逐字**的（`LyricAssembler.fromTimedLines`，`words` 非空）。
 *
 * 之前所有测试都用空 `words` 的假歌词，走的是「整行均分」分支；一旦逐字分支在
 * 词匹配/时间映射上出问题，结果就是「排出了行、但一个字都没有」，而空 `words`
 * 的测试全绿。这条必须用真实解析入口来压。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NebbiaWordByWordTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun lyrics() = LyricAssembler.fromTimedLines(
        listOf(
            TimedLine(timeMs = 1_000, text = "雨落在车窗上"),
            TimedLine(timeMs = 6_000, text = "一笔一笔写成你"),
            TimedLine(timeMs = 12_000, text = "雾散之前别走"),
            TimedLine(timeMs = 18_000, text = "把名字写在玻璃"),
            TimedLine(timeMs = 24_000, text = "等天亮再擦掉"),
        ),
    )

    @Test
    fun `逐字歌词的每一行都排得到字`() {
        val parsed = lyrics()
        assertTrue("测试前提：应当解析成逐字", parsed.isWordByWord)
        assertTrue("测试前提：每行都该有词级时间", parsed.lines.all { it.words.isNotEmpty() })

        val prepared = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = parsed,
            title = "夏虫",
            artist = "洛天依",
            widthDp = 411.0,
            heightDp = 891.0,
            fontScale = 1.0,
            songToken = 7171,
        )

        // 5 句 + 曲名 + 歌手。
        assertTrue("应当排到 7 行，实际 ${prepared.laid.size}", prepared.laid.size >= 7)
        for (line in prepared.laid) {
            assertTrue("第 ${line.t}s 这行没排到字", line.chars.isNotEmpty())
            assertTrue("第 ${line.t}s 这行有字但没有字形", line.chars.count { it.glyph != null } > 0)
        }
    }

    /** 每一句在自己唱的时候都要能被擦出来，而不是只有片尾。 */
    @Test
    fun `逐字歌词在每一句的演唱时刻都有擦痕`() {
        val prepared = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = lyrics(),
            title = "夏虫",
            artist = "洛天依",
            widthDp = 411.0,
            heightDp = 891.0,
            fontScale = 1.0,
            songToken = 7272,
        )

        val density = 2.75
        // 前 5 行是歌词（顺序与 source 一致），后面是曲名与歌手。
        for (line in prepared.laid.take(5)) {
            val t = line.t + 2.0
            val mask = NebbiaMask(0.5 * density)
            mask.resize(411.0, 891.0)
            mask.draw(prepared.laid, t, t, NebbiaSceneParams(), NebbiaGlassMotion(), prepared.hits, 1.0)
            assertTrue("t=${"%.2f".format(t)}s（第 ${line.t}s 这句）没有擦痕", mask.ctx.count > 0)
        }
    }
}
