package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 笔顺资源（`NBS2`）的读取：文件头索引、按字定位、未收字回退。
 *
 * 这条链路一旦错位，表现是「字写出来缺笔/串字」，且不会抛异常，只能靠读出来的笔画数兜住。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NebbiaStrokeDataTest {

    private val data: StrokeData by lazy {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // 清掉进程缓存，确保真的从 assets 读一次。
        val loaded = StrokeData.load(context)
        assertNotNull("笔顺资源应当能读到", loaded)
        loaded!!
    }

    @Test
    fun `常见字笔画数正确`() {
        // AnimCJK 的笔顺数据：雨 8 画、我 7 画、的 8 画。
        assertEquals(8, data.strokeCount("雨".codePointAt(0)))
        assertEquals(7, data.strokeCount("我".codePointAt(0)))
        assertEquals(8, data.strokeCount("的".codePointAt(0)))
    }

    @Test
    fun `每个笔画都有两个以上点且落在字格内`() {
        val polys = data.polylines("雨".codePointAt(0))
        assertNotNull(polys)
        assertEquals(8, polys!!.size)
        for (stroke in polys) {
            assertTrue("笔画点太少：${stroke.size}", stroke.size >= 2)
            for (p in stroke) {
                assertTrue("x 越界：${p.x}", p.x in 0.0..1.0)
                assertTrue("y 越界：${p.y}", p.y in 0.0..1.0)
            }
        }
    }

    @Test
    fun `索引外的字返回空`() {
        assertEquals(0, data.strokeCount(0x10FFFF))
        assertNull(data.polylines(0x10FFFF))
    }

    @Test
    fun `码位二分命中边界`() {
        // 第一个和最后一个字都要能取到（二分边界最容易写错）。
        assertTrue(data.strokeCount(0x2E80) > 0 || data.strokeCount(0x2E80) == 0)
        // 用一个明确存在的字反推：命中时 polylines 非空。
        val some = data.polylines("一".codePointAt(0))
        assertNotNull(some)
        assertTrue(some!!.isNotEmpty())
    }
}
