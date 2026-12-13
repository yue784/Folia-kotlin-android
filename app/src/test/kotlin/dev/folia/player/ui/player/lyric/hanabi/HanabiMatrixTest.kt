package dev.folia.player.ui.player.lyric.hanabi

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HanabiMatrix.about] 的语义：绕 pivot 缩放、旋转，再把 pivot 挪到目标点。
 *
 * 这一处写反过一次——`translate(tx,ty).then(rotate).then(scale).then(translate(-px,-py))`——
 * 会让 −pivot 在最后才加回，等于把 2·pivot 当位移吃进缩放与旋转里，
 * 画面整块甩出屏幕。这几个断言就是防它再犯。
 */
class HanabiMatrixTest {

    private val eps = 1e-9

    private fun assertNear(expected: Double, actual: Double, what: String) {
        assertTrue("$what：期望 $expected，实际 $actual", abs(expected - actual) < 1e-6)
    }

    @Test
    fun `pivot 本身在缩放旋转后不动`() {
        val pivotX = 540.0
        val pivotY = 1200.0
        val m = HanabiMatrix.about(pivotX, pivotY, 1.35, 0.42, pivotX, pivotY)
        assertNear(pivotX, m.applyX(pivotX, pivotY), "pivot.x")
        assertNear(pivotY, m.applyY(pivotX, pivotY), "pivot.y")
    }

    @Test
    fun `相对 pivot 的偏移只被缩放和旋转`() {
        val pivotX = 540.0
        val pivotY = 1200.0
        val s = 1.25
        val angle = 0.3
        val dx = 80.0
        val dy = -40.0

        val m = HanabiMatrix.about(pivotX, pivotY, s, angle, pivotX, pivotY)

        // 期望：pivot + s·R·(d)
        val c = cos(angle)
        val sn = sin(angle)
        val ex = pivotX + s * (c * dx - sn * dy)
        val ey = pivotY + s * (sn * dx + c * dy)

        assertNear(ex, m.applyX(pivotX + dx, pivotY + dy), "x")
        assertNear(ey, m.applyY(pivotX + dx, pivotY + dy), "y")
    }

    @Test
    fun `平移量作用在缩放旋转之后`() {
        val pivotX = 300.0
        val pivotY = 500.0
        val tx = 900.0
        val ty = 1400.0
        val m = HanabiMatrix.about(pivotX, pivotY, 2.0, 0.0, tx, ty)
        // pivot 落到目标点
        assertNear(tx, m.applyX(pivotX, pivotY), "pivot.x")
        assertNear(ty, m.applyY(pivotX, pivotY), "pivot.y")
        // 偏移放大两倍
        assertNear(tx + 20.0, m.applyX(pivotX + 10.0, pivotY), "x")
        assertNear(ty + 40.0, m.applyY(pivotX, pivotY + 20.0), "y")
    }

    @Test
    fun `单位变换是恒等`() {
        val m = HanabiMatrix.about(400.0, 700.0, 1.0, 0.0, 400.0, 700.0)
        assertEquals(123.0, m.applyX(123.0, 456.0), 1e-9)
        assertEquals(456.0, m.applyY(123.0, 456.0), 1e-9)
    }

    /**
     * 直接与 Pixi 的 T(position)·R·S·T(−pivot) 对照：
     * 这一条把「矩阵链的顺序」单独钉死，不再依赖调用方记得 then 的方向。
     */
    @Test
    fun `与 Pixi 容器变换一致`() {
        val pivotX = 600.0
        val pivotY = 1332.0
        val s = 1.08
        val angle = -0.21
        val tx = 612.0
        val ty = 1350.0

        val m = HanabiMatrix.about(pivotX, pivotY, s, angle, tx, ty)

        val c = cos(angle)
        val sn = sin(angle)
        for (point in listOf(0.0 to 0.0, 100.0 to 2400.0, -500.0 to 300.0, 1080.0 to 1800.0)) {
            val (px, py) = point
            // T(t)·R·S·T(−pivot)
            val ux = (px - pivotX) * s
            val uy = (py - pivotY) * s
            val rx = c * ux - sn * uy
            val ry = sn * ux + c * uy
            assertNear(tx + rx, m.applyX(px, py), "x@$px,$py")
            assertNear(ty + ry, m.applyY(px, py), "y@$px,$py")
        }
    }
}
