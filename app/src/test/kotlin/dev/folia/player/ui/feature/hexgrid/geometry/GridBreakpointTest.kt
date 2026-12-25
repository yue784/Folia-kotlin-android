package dev.folia.player.ui.feature.hexgrid.geometry

import kotlin.math.abs
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 集合页卡盒 / 半径派生单测：对照 major `GridView.tsx:172-218, 359-380`、
 * `gridCardLayout.ts`（断点表、方卡取整、renderRing 向上取整）。
 */
class GridBreakpointTest {

    @Test
    fun `断点表四档与 major 一致`() {
        assertEquals(GridCardBox(180f, 280f, 205f, 270f, 420f, 280f, 320f), resolveGridViewCardBox(390f))
        assertEquals(GridCardBox(220f, 330f, 250f, 320f, 500f, 340f, 385f), resolveGridViewCardBox(800f))
        assertEquals(GridCardBox(250f, 375f, 285f, 365f, 580f, 400f, 450f), resolveGridViewCardBox(1600f))
        assertEquals(GridCardBox(280f, 420f, 320f, 410f, 660f, 450f, 510f), resolveGridViewCardBox(2200f))
    }

    @Test
    fun `renderRing 用 ceil 向上取整 边缘不会少挂一环`() {
        val box = resolveGridViewCardBox(390f)
        val layout = deriveHexWallLayout(
            box = box,
            containerWidth = 390f,
            containerHeight = 844f,
            clipRadiusExtra = 200f,
            renderBufferFactor = 0.75f,
        )
        // 视口半径 √(195² + 422²) ≈ 464.88，卡半径 √(180² + 280²)/2 ≈ 166.43，渲染半径 ≈ 1033.81；
        // 1033.81 / 205 ≈ 5.04 → ceil 6 + 1 = 7。截断版会得到 6，边缘少一环。
        assertEquals(7, layout.renderRing)
        assertEquals(ceil(layout.renderRadius / 205f).toInt() + 1, layout.renderRing)
    }

    @Test
    fun `renderRing 在比值略大于整数时按向上取整`() {
        // 视口 0×0、无追加半径、卡 0×0、间距 100、缓冲 0.75 → 渲染半径 75，75/100=0.75。
        // ceil → 1 + 1 = 2；旧的 toInt 截断会得到 1。
        val box = GridCardBox(0f, 0f, 100f, 100f, 0f, 0f, 0f)
        val layout = deriveHexWallLayout(box, 0f, 0f, 0f, 0.75f)
        assertEquals(2, layout.renderRing)
    }

    @Test
    fun `方卡间距与边长都四舍五入`() {
        val box = resolveGridViewCardBox(1600f) // 250×375，间距 285 / 365
        val square = squareGridCardBox(box)
        // side = round(√(250·375)) = round(306.186) = 306
        // spacingX = round(285 · 306/250) = round(348.84) = 349
        // spacingY = round(365 · 306/375) = round(297.84) = 298
        assertEquals(306f, square.cardWidth, 0f)
        assertEquals(306f, square.cardHeight, 0f)
        assertEquals(349f, square.spacingX, 0f)
        assertEquals(298f, square.spacingY, 0f)
    }

    @Test
    fun `矮视口按高度等比缩小整只卡盒`() {
        // 800×360 横屏：断点选 Desktop 220×330，焦点卡 330×1.1=363 > 360×0.70=252 → 等比缩小。
        val box = resolveGridViewCardBox(800f)
        val fitted = fitGridViewCardBoxToViewport(box, viewportHeight = 360f, focusScale = 1.1f)
        assertEquals(252f, fitted.cardHeight * 1.1f, 0.01f)
        val factor = fitted.cardHeight / box.cardHeight
        assertEquals(box.cardWidth * factor, fitted.cardWidth, 0.001f)
        assertEquals(box.spacingX * factor, fitted.spacingX, 0.001f)
        assertEquals(box.spacingY * factor, fitted.spacingY, 0.001f)
        assertEquals(box.maxDistance * factor, fitted.maxDistance, 0.001f)
        assertEquals(box.lodStart * factor, fitted.lodStart, 0.001f)
        assertEquals(box.lodEnd * factor, fitted.lodEnd, 0.001f)
    }

    @Test
    fun `高度足够时卡盒原样不动`() {
        val box = resolveGridViewCardBox(390f) // 180×280
        assertEquals(box, fitGridViewCardBoxToViewport(box, viewportHeight = 844f, focusScale = 1.1f))
        val wide = resolveGridViewCardBox(1600f) // 250×375，焦点卡 412.5 ≤ 800×0.70
        assertEquals(wide, fitGridViewCardBoxToViewport(wide, viewportHeight = 800f, focusScale = 1.1f))
        // 高度为 0（测量前的占位）不除零、不缩小。
        assertEquals(box, fitGridViewCardBoxToViewport(box, viewportHeight = 0f, focusScale = 1.1f))
    }

    @Test
    fun `方卡盒面积不变 径向密度不漂移`() {
        val box = resolveGridViewCardBox(800f) // 220×330，间距 250 / 320
        val square = squareGridCardBox(box)
        val originalArea = box.cardWidth * box.cardHeight
        val squareArea = square.cardWidth * square.cardHeight
        // major 对 side 与 spacing 都做 Math.round，面积只能近似不变（side 269.44→269）；
        // 允许一个取整步长带来的 <0.5% 面积误差，同时钉住精确的取整结果。
        assertTrue(
            "方卡面积应只在四舍五入误差内变化：$originalArea vs $squareArea",
            abs(originalArea - squareArea) / originalArea < 0.005f,
        )
        assertEquals(269f, square.cardWidth, 0f)
        assertEquals(306f, square.spacingX, 0f)
        assertEquals(261f, square.spacingY, 0f)
    }
}
