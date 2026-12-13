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
import kotlin.math.max
import kotlin.math.min

/**
 * 预烘焙 → 遮罩线段这一段：真机表现为「只有车窗、没有字」时，靠它区分是排版没出字，
 * 还是字出了但没被送进遮罩（坐标/亮度/线宽归零）。
 *
 * 断言的是**屏幕内**的线段，而不是「有线段」——坐标跑出画布时 count 一样大于 0。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NebbiaMaskTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val widthDp = 411.0
    private val heightDp = 891.0
    private val density = 2.75

    private fun lyrics(): ParsedLyrics = ParsedLyrics(
        lines = listOf(
            ParsedLyricLine(startMs = 1_000, endMs = 5_000, text = "雨落在车窗上"),
            ParsedLyricLine(startMs = 6_000, endMs = 11_000, text = "一笔一笔写成你"),
            ParsedLyricLine(startMs = 12_000, endMs = 17_000, text = "雾散之前别走"),
        ),
        isWordByWord = false,
    )

    private fun prepared(): NebbiaPrepared = NebbiaSceneCache.build(
        context = context,
        typeface = Typeface.DEFAULT_BOLD,
        lyrics = lyrics(),
        title = "雾笺",
        artist = "测试",
        widthDp = widthDp,
        heightDp = heightDp,
        fontScale = 1.0,
        songToken = 5150,
    )

    private fun NebbiaSegments.inFrame(): Int {
        var n = 0
        for (i in 0 until count) {
            val o = i * NebbiaSegments.SEGMENT_FLOATS
            val x = data[o]
            val y = data[o + 1]
            val w = data[o + 4]
            val v = data[o + 5]
            if (x in 0f..(widthDp * density * 0.5).toFloat() &&
                y in 0f..(heightDp * density * 0.5).toFloat() &&
                w > 0f && v > 0f
            ) {
                n++
            }
        }
        return n
    }

    @Test
    fun `开唱后遮罩里确实有屏幕内的擦痕线段`() {
        val p = prepared()
        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)
        val motion = NebbiaGlassMotion()
        // 第一句 1s 开唱，取 3s：应当写到一半左右。
        mask.draw(p.laid, 3.0, 3.0, NebbiaSceneParams(), motion, p.hits, 1.0)

        assertTrue("遮罩一段都没有：排版没产出可画的字", mask.ctx.count > 0)
        val inside = mask.ctx.inFrame()
        assertTrue(
            "遮罩有 ${mask.ctx.count} 段，但没有一段落在屏幕内：坐标换算错了",
            inside > 0,
        )

        // 亮度与线宽都要有实值，否则 GL 画上去是全透明。
        var maxV = 0f
        var maxW = 0f
        for (i in 0 until mask.ctx.count) {
            val o = i * NebbiaSegments.SEGMENT_FLOATS
            maxV = max(maxV, mask.ctx.data[o + 5])
            maxW = max(maxW, mask.ctx.data[o + 4])
        }
        assertTrue("遮罩亮度全为 0", maxV > 0.01f)
        assertTrue("遮罩线宽全为 0", maxW > 0.01f)
    }

    /** 时间倒退（seek）之后，早先的句子应当按 fogAt 重新起雾，而不是永久消失。 */
    @Test
    fun `第一句在开唱前不画`() {
        val p = prepared()
        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)
        mask.draw(p.laid, 0.2, 0.2, NebbiaSceneParams(), NebbiaGlassMotion(), p.hits, 1.0)
        val inside = mask.ctx.inFrame()
        val firstT = p.laid.first().t
        assertTrue("测试前提：第一句应在 1s 附近开唱，实际 $firstT", firstT < 1.5)
        // 0.2s 时允许句首 0.5s 的余量，但不应出现整句的笔画
        assertTrue("开唱前就画出了大量线段：$inside", inside < 400)
    }

    /** 片尾：最后一句唱完 2.5 秒后写曲名，曲名同样要能被擦出来。 */
    @Test
    fun `片尾曲名能擦出线段`() {
        val p = prepared()
        val credits = p.laid.last()
        val t = credits.t + 4.0
        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)
        mask.draw(p.laid, t, t, NebbiaSceneParams(), NebbiaGlassMotion(), p.hits, 1.0)
        assertTrue("片尾遮罩没有线段", mask.ctx.count > 0)

        // 片尾行附近（居中 H*0.42）应当有线段
        val cy = heightDp * 0.42 * density * 0.5
        var near = 0
        for (i in 0 until mask.ctx.count) {
            val o = i * NebbiaSegments.SEGMENT_FLOATS
            val y = mask.ctx.data[o + 1]
            if (kotlin.math.abs(y - cy) < heightDp * 0.15 * density * 0.5) near++
        }
        assertTrue("曲名区域没有线段（$near 段）", near > 0)
    }

    @Test
    fun `空场景不崩且遮罩为空`() {
        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)
        mask.draw(emptyList(), 3.0, 3.0, NebbiaSceneParams(), NebbiaGlassMotion(), NebbiaHits(1), 1.0)
        assertTrue("没有场景时不应产生线段", mask.ctx.count == 0)
    }

    /**
     * 没有歌词也必须能画出东西：片尾的曲名与歌手不依赖歌词。
     * 这条断了，用户看到的就是「一扇空窗，一个字都没有」。
     */
    @Test
    fun `没有歌词时片尾仍能擦出线段`() {
        val p = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = ParsedLyrics(emptyList(), isWordByWord = false),
            title = "夏虫",
            artist = "洛天依",
            widthDp = widthDp,
            heightDp = heightDp,
            fontScale = 1.0,
            songToken = 6161,
        )

        assertTrue("空歌词也应当产出片尾两行，实际 ${p.laid.size} 行", p.laid.size >= 2)
        assertTrue("片尾行没有字", p.laid.all { it.chars.isNotEmpty() })

        val mask = NebbiaMask(0.5 * density)
        mask.resize(widthDp, heightDp)
        // 片尾从 2.5s 开始写，取 4s。
        mask.draw(p.laid, 4.0, 4.0, NebbiaSceneParams(), NebbiaGlassMotion(), p.hits, 1.0)
        assertTrue("片尾遮罩没有线段", mask.ctx.count > 0)
        assertTrue("片尾线段不在屏幕内", mask.ctx.inFrame() > 0)
    }

    private fun assertRange(v: Float, lo: Float, hi: Float, label: String) {
        assertTrue("$label 越界：$v", v >= min(lo, hi) && v <= max(lo, hi))
    }
}
