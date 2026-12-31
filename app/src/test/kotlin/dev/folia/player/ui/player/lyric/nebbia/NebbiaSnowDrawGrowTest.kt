package dev.folia.player.ui.player.lyric.nebbia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 雪窗雪花/冰芯打包的回归测试：`grow` 扩容复制旧缓冲时不能越界
 * （上游 JS `next.set(buf.subarray(0, start * n))` 超出部分静默丢弃，JVM 的 arraycopy 会抛）。
 */
class NebbiaSnowDrawGrowTest {

    private val kind = NebbiaSnowFlakes.Kind("clump", 0, NebbiaSnowFlakes.Shape(emptyList(), emptyList(), emptyList(), emptyList()), emptyList())

    private fun flake(x: Double, y: Double, r: Double = 3.0) = NebbiaSnow.Flake(
        x = x, y = y, r = r, rot = 0.0, spin = 0.0,
        kind = kind, age = 10.0, app = 1.0, hold = 0.0, dur = 1.0,
        melt = 0.0, ox = 0.0, oy = 0.0, curl = 0.0,
        ff = 0.0, fa = 0.0, fp = 0.0,
        water = 0.0, drops = null, quick = false,
    )

    @Test
    fun `grow 传入空缓冲不越界`() {
        val out = NebbiaSnowDraw.grow(FloatArray(0), needed = 5, start = 3)
        assertEquals(NebbiaSnowDraw.FLAKE_FLOATS * 7, out.size)
    }

    @Test
    fun `grow 旧缓冲比 start 段短时只搬现有部分`() {
        val short = floatArrayOf(0f, 1f, 2f, 3f)
        val out = NebbiaSnowDraw.grow(short, needed = 4, start = 2)
        assertEquals(0f, out[0])
        assertEquals(3f, out[3])
    }

    @Test
    fun `grow 容量足够时原样返回`() {
        val buf = FloatArray(NebbiaSnowDraw.FLAKE_FLOATS * 10)
        assertSame(buf, NebbiaSnowDraw.grow(buf, needed = 10, start = 0))
    }

    @Test
    fun `grow 扩容保留 start 前缀段`() {
        val prefix = FloatArray(NebbiaSnowDraw.FLAKE_FLOATS * 2) { it * 1f }
        val out = NebbiaSnowDraw.grow(prefix, needed = 6, start = 2)
        for (i in prefix.indices) assertEquals(prefix[i], out[i], 0f)
        // 前缀之后是未初始化的新区段，长度足够再装 6 个 flake。
        assertTrue(out.size >= 6 * NebbiaSnowDraw.FLAKE_FLOATS)
    }

    @Test
    fun `packFlakes 从空缓冲起步并写入每个 flake`() {
        val out = NebbiaSnowDraw.packFlakes(listOf(flake(1.5, 2.5), flake(7.0, 8.0)), FloatArray(0), start = 1)
        // start=1 + 2 个 flake：第 1、2 个 flake 槽位被写，第 0 槽保持 0。
        assertEquals(0f, out[0], 0f)
        assertEquals(1.5f, out[1 * NebbiaSnowDraw.FLAKE_FLOATS], 0.01f)
        assertEquals(2.5f, out[1 * NebbiaSnowDraw.FLAKE_FLOATS + 1], 0.01f)
        assertEquals(7.0f, out[2 * NebbiaSnowDraw.FLAKE_FLOATS], 0.01f)
    }
}
