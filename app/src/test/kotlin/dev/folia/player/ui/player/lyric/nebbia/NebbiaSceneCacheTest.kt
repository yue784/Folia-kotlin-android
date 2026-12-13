package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 预烘焙链路：歌词 → 分行 → 排版 → 逐字时间轴 → 大雨点。
 *
 * 这条链路一旦在后台线程失败，界面表现就是「只有车窗、没有字」，而且不会崩、不会报错。
 * 所以这里必须断言到「每行真的排到了字」，而不是只断言「返回了个列表」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NebbiaSceneCacheTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun lyrics(): ParsedLyrics = ParsedLyrics(
        lines = listOf(
            ParsedLyricLine(startMs = 1_000, endMs = 5_000, text = "雨落在车窗上"),
            ParsedLyricLine(startMs = 6_000, endMs = 11_000, text = "一笔一笔写成你"),
            ParsedLyricLine(startMs = 12_000, endMs = 17_000, text = "雾散之前别走"),
        ),
        isWordByWord = false,
    )

    @Test
    fun `预烘焙产出可画的排版`() {
        val prepared = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = lyrics(),
            title = "雾笺",
            artist = "测试",
            widthDp = 411.0,
            heightDp = 891.0,
            fontScale = 1.0,
            songToken = 424242,
        )

        // 三句歌词 + 曲名 + 歌手。
        assertEquals(5, prepared.laid.size)
        for (line in prepared.laid) {
            // 「排到了字」是这条链路唯一有意义的成功标准：字形缺失时 chars 会整行为空。
            assertTrue("第 ${line.t}s 这行没排到字", line.chars.isNotEmpty())
            assertTrue("第 ${line.t}s 这行字号为 0", line.chars.first().s > 0)
        }
    }

    @Test
    fun `同尺寸同歌词命中缓存`() {
        val a = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = lyrics(),
            title = "雾笺",
            artist = "测试",
            widthDp = 411.0,
            heightDp = 891.0,
            fontScale = 1.0,
            songToken = 909090,
        )
        val b = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = lyrics(),
            title = "雾笺",
            artist = "测试",
            widthDp = 411.0,
            heightDp = 891.0,
            fontScale = 1.0,
            songToken = 909090,
        )
        assertTrue("第二次应当直接命中缓存", a === b)
    }

    /**
     * 回归：Compose 给的是 `maxWidth.value`（Float 转 Double），渲染器算的是 `px / density`（Double），
     * 两边末位对不上。早先按 `==` 比较，场景被永远过滤掉，画面只剩车窗。
     */
    @Test
    fun `Float 与 Double 的 dp 精度差不应把场景丢掉`() {
        val px = 1080
        val densityF = 2.75f
        val composeW = (px / densityF).toDouble()
        val rendererW = px / densityF.toDouble()
        assertNotEquals("这两者本来就不相等，否则这个测试没意义", composeW, rendererW)

        val prepared = NebbiaSceneCache.build(
            context = context,
            typeface = Typeface.DEFAULT_BOLD,
            lyrics = lyrics(),
            title = "雾笺",
            artist = "测试",
            widthDp = composeW,
            heightDp = 872.72726,
            fontScale = 1.0,
            songToken = 787878,
        )
        assertTrue("渲染器尺寸应当仍被接受", prepared.fits(rendererW, 872.7272727272727))
    }

    @Test
    fun `尺寸或字号变化不命中`() {
        val base = NebbiaSceneCache.keyOf(1, 411.0, 891.0, 1.0, Typeface.DEFAULT_BOLD)
        assertNotEquals(base, NebbiaSceneCache.keyOf(1, 412.0, 891.0, 1.0, Typeface.DEFAULT_BOLD))
        assertNotEquals(base, NebbiaSceneCache.keyOf(1, 411.0, 892.0, 1.0, Typeface.DEFAULT_BOLD))
        assertNotEquals(base, NebbiaSceneCache.keyOf(1, 411.0, 891.0, 1.2, Typeface.DEFAULT_BOLD))
        assertNotEquals(base, NebbiaSceneCache.keyOf(2, 411.0, 891.0, 1.0, Typeface.DEFAULT_BOLD))
    }
}
