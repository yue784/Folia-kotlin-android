package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 端到端锁住「手写过程」：用真实快照节奏（低频锚点 + 逐帧外推）驱动遮罩，
 * 验证同一个字在书写窗口内段数单调增加，而不是一帧到位。
 *
 * 这是上一版回归的直接防护——当时雾笺用了阶梯式 snapshot.positionMs，
 * 一个约 1 秒的字在两三次跳变里写满，肉眼看就是「歌词直接出现」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NebbiaHandwritingTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val widthDp = 411.0
    private val heightDp = 891.0
    private val density = 2.75

    @Test
    fun `一个字在书写窗口内是逐笔长出来的`() {
        val p = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = ParsedLyrics(
                lines = listOf(ParsedLyricLine(startMs = 1_000, endMs = 6_000, text = "雨落在车窗上")),
                isWordByWord = false,
            ),
            title = "雾笺", artist = "测试",
            widthDp = widthDp, heightDp = heightDp, fontScale = 1.0, songToken = 778899,
        )
        val first = p.laid.first().chars.firstOrNull { it.glyph != null }!!
        val params = NebbiaSceneParams()

        // 这个测试只锁「手写过程」：笔画段数必须在书写窗口内逐笔增加、写完后不再增加。
        // 写完后的水珠（drips）会在 write 完成后继续淌出擦痕水痕，段数随时间增长是产品预期效果，
        // 不属于「笔画是否写完」，会污染这里的段数采样。故用去掉 drips 的副本，只度量笔画本身。
        val strokeOnly = first.copy(drips = emptyList())

        // 直接按精确 t 采样这个字：段数必须随 t 单调增加。
        fun segsAt(t: Double): Int {
            val seg = NebbiaSegments()
            val ink = InkContext(seg, NebbiaGlassMotion(), params.strokeWidth, params.writeSpeed, 0.5)
            drawNebbiaChar(ink, strokeOnly, t, 1.0, 1.0)
            return seg.count
        }

        val early = segsAt(first.wt + 0.05)
        val mid = segsAt(first.wt + first.wd * 0.5)
        val late = segsAt(first.wt + first.wd)
        val done = segsAt(first.wt + first.wd + 1.0)

        assertTrue("书写窗口起点不该已经画完：$early / 终点 $done", early < done)
        assertTrue("中段应比起点多：$early -> $mid", mid > early)
        assertTrue("终点应比中段多：$mid -> $late", late > mid)
        assertTrue("写完后不再增加：$late vs $done", late == done)
    }

    @Test
    fun `低频快照加逐帧外推驱动下写字仍是渐进的`() {
        val p = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = ParsedLyrics(
                lines = listOf(ParsedLyricLine(startMs = 1_000, endMs = 6_000, text = "雨落在车窗上")),
                isWordByWord = false,
            ),
            title = "雾笺", artist = "测试",
            widthDp = widthDp, heightDp = heightDp, fontScale = 1.0, songToken = 990011,
        )
        val first = p.laid.first().chars.firstOrNull { it.glyph != null }!!
        val params = NebbiaSceneParams()
        val clock = NebbiaPlaybackClock()
        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)

        // 模拟：快照 400ms 一次（且比真实播放滞后 0.1s），渲染 60fps。
        // 每帧 anchor(快照值) + advance(1/60)，取几个采样点看第一句的屏幕内线段数。
        var snapshotMs = 0L
        fun sampleAt(targetSec: Double): Int {
            while (clock.seconds < targetSec) {
                snapshotMs = (clock.seconds * 1000).toLong().coerceAtLeast(0)
                clock.anchor((snapshotMs - 100L) / 1000.0) // 快照滞后 100ms
                clock.advance(1.0 / 60)
            }
            val seg = NebbiaSegments()
            val ink = InkContext(seg, NebbiaGlassMotion(), params.strokeWidth, params.writeSpeed, 0.5)
            val line = p.laid.first()
            for (c in line.chars) drawNebbiaChar(ink, c, clock.seconds, 1.0, 1.0)
            return seg.count
        }

        val atStart = sampleAt(first.wt - 0.1)
        val atQuarter = sampleAt(first.wt + first.wd * 0.25)
        val atHalf = sampleAt(first.wt + first.wd * 0.5)
        val atEnd = sampleAt(first.wt + first.wd + 0.3)

        assertTrue("开写前不该有笔画：$atStart", atStart == 0)
        assertTrue("四分之一处应有少量笔画：$atQuarter", atQuarter > 0)
        assertTrue("一半处笔画应多于四分之一：$atQuarter -> $atHalf", atHalf > atQuarter)
        assertTrue("写完时笔画最多：$atHalf -> $atEnd", atEnd > atHalf)
    }
}
