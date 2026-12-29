package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 帧几何（bravaisFrame / seamPlan）的纯规则自检：缝居中、两半墙对称、倾斜 pivot、锚点边界。 */
class BravaisFrameTest {

    private fun frame(
        centerX: Float = 0f,
        centerY: Float = 0f,
        anchorX: Float? = 0f,
        viewWidth: Float = 1280f,
        viewHeight: Float = 800f,
        scale: Float = 0.65f,
        openWidth: Float = 120f,
    ) = BravaisFrameGeometry.compute(
        center = BravaisWorldPoint(centerX, centerY),
        anchorX = anchorX,
        viewWidth = viewWidth,
        viewHeight = viewHeight,
        scale = scale,
        openWidth = openWidth,
    )

    @Test
    fun `锚点等于视图中心时缝严格居中`() {
        val f = frame()
        assertEquals(640f, f.seamScreenX, 0.01f)          // viewWidth / 2
        assertEquals(640f - 60f, f.seamLeft, 0.01f)       // 缝左缘
        assertEquals(640f + 60f, f.tiltPivotX, 0.01f)     // 倾斜 pivot x = 缝右缘
        assertEquals(400f, f.tiltPivotY, 0.01f)           // 倾斜 pivot y = 视口半高
    }

    @Test
    fun `两半墙关于视图中心对称`() {
        val f = frame()
        // cameraX = lineX − center.x × scale = 640；left / right 各让开半个开口 + pad。
        assertEquals(640f, (f.first.x + f.second.x) / 2f, 0.01f)
        // cameraY = viewHeight/2 − center.y × scale = 400。
        assertEquals(400f, f.first.y, 0.01f)
    }

    @Test
    fun `缝的开口让两半墙各让开半个开口加半个 gap`() {
        val f = frame(openWidth = 120f, scale = 0.65f)
        val pad = (BravaisMetrics.GAP / 2f) * 0.65f * 1f  // = 2.6
        assertEquals(120f + 2 * pad, f.second.x - f.first.x, 0.01f)
    }

    @Test
    fun `缝合拢时两半墙重合、缝不可见`() {
        val f = frame(anchorX = null, openWidth = 0f)
        assertEquals(f.first.x, f.second.x, 0.001f)
        assertFalse(f.seamVisible)
    }

    @Test
    fun `锚点偏离视图中心时缝跟着世界走`() {
        val f = frame(centerX = 100f, anchorX = 0f, scale = 0.65f)
        // seamScreenX = lineX + (anchorX − center.x) × scale = 640 − 65 = 575
        assertEquals(640f - 65f, f.seamScreenX, 0.01f)
    }

    @Test
    fun `nearestSeamBoundaryX 落在块边界的 gap 中线`() {
        // blockWidth = 1632，seamOffset = gap/2 = 4。
        assertEquals(-4f, BravaisFrameGeometry.nearestSeamBoundaryX(0f), 0.01f)
        assertEquals(1628f, BravaisFrameGeometry.nearestSeamBoundaryX(1632f), 0.01f)
        assertEquals(1628f, BravaisFrameGeometry.nearestSeamBoundaryX(1600f), 0.01f)
    }

    @Test
    fun `锚点左边归左半墙`() {
        val anchor = 800f
        assertTrue(BravaisFrameGeometry.isLeftHalf(0f, anchor))
        assertTrue(BravaisFrameGeometry.isLeftHalf(799f, anchor))
        assertFalse(BravaisFrameGeometry.isLeftHalf(800f, anchor))
        // 缝合拢（anchor null）：全部归右，但那时两半 transform 相同。
        assertFalse(BravaisFrameGeometry.isLeftHalf(0f, null))
    }

    @Test
    fun `缝靠近视口边缘时开口被挤窄`() {
        // seamScreenX = 640 − 953.8 × 0.65 ≈ 20；room = 20 − 5 = 15 → 实际宽度 30（< 120）。
        val f = frame(centerX = 953.8f, anchorX = 0f, scale = 0.65f, openWidth = 120f)
        assertEquals(30f, f.seamWidth, 1f)
        assertTrue(f.seamWidth < 120f)
        // 内容透明度随宽度下降（20/120 → 0）。
        assertTrue(f.contentOpacity < 0.5f)
    }

    @Test
    fun `缝被拖出屏时收起且两半墙贴合`() {
        // seamScreenX = 640 − 1100 × 0.65 = −75，完全出屏。
        val f = frame(centerX = 1100f, anchorX = 0f, scale = 0.65f, openWidth = 120f)
        assertTrue(f.collapsed)
        assertFalse(f.seamVisible)
        assertEquals(0f, f.seamWidth, 0.01f)
        assertEquals(f.first.x, f.second.x, 0.001f)
        assertTrue(f.collapsedSideLeft)
    }

    @Test
    fun `缝拖到右侧边缘收起时标签在右边`() {
        // seamScreenX = 640 − (−1000) × 0.65 = 1290（越过 1280 − 5）。
        val f = frame(centerX = -1000f, anchorX = 0f, scale = 0.65f, openWidth = 120f)
        assertTrue(f.collapsed)
        assertFalse(f.collapsedSideLeft)
    }

    /** major `computeBravaisFrame`：两半墙的让位与缝宽用同一个 openWidth（相机让位是单独的 0.42s 补间，动的是视图中心）。 */
    @Test
    fun `两半墙按当前开口宽度让位`() {
        val f = BravaisFrameGeometry.compute(
            center = BravaisWorldPoint(0f, 0f),
            anchorX = 0f,
            viewWidth = 1280f,
            viewHeight = 800f,
            scale = 0.65f,
            openWidth = 60f,
        )
        assertEquals(60f, f.seamWidth, 0.01f)
        val pad = (BravaisMetrics.GAP / 2f) * 0.65f
        assertEquals(60f + 2 * pad, f.second.x - f.first.x, 0.01f)
        assertEquals(640f, (f.first.x + f.second.x) / 2f, 0.01f)
    }

    @Test
    fun `倾斜垫片 liftY 只挪两半墙、不挪缝`() {
        val f = BravaisFrameGeometry.compute(
            center = BravaisWorldPoint(0f, 0f),
            anchorX = 0f,
            viewWidth = 1280f,
            viewHeight = 800f,
            scale = 0.65f,
            openWidth = 120f,
            liftY = 12f,
        )
        assertEquals(412f, f.first.y, 0.01f)
        assertEquals(412f, f.second.y, 0.01f)
        assertEquals(400f, f.seamScreenY, 0.01f)
    }

    @Test
    fun `海报贴边不收窄`() {
        // 缝中心离左边 20，非海报时边距 5 → 宽度 30；海报边距 0 → 宽度 40。
        val normal = BravaisFrameGeometry.compute(
            center = BravaisWorldPoint(953.8f, 0f),
            anchorX = 0f,
            viewWidth = 1280f,
            viewHeight = 800f,
            scale = 0.65f,
            openWidth = 120f,
        )
        val poster = BravaisFrameGeometry.compute(
            center = BravaisWorldPoint(953.8f, 0f),
            anchorX = 0f,
            viewWidth = 1280f,
            viewHeight = 800f,
            scale = 0.65f,
            openWidth = 120f,
            poster = true,
        )
        assertTrue(poster.seamWidth > normal.seamWidth)
    }

    @Test
    fun `横缝：墙分上下两半、缝居中、不倾斜`() {
        val f = BravaisFrameGeometry.compute(
            center = BravaisWorldPoint(0f, 0f),
            anchorX = null,
            anchorY = 0f,
            axis = BravaisSeamAxis.Y,
            viewWidth = 393f,
            viewHeight = 852f,
            scale = 0.52f,
            openWidth = 52f,
        )
        assertEquals(BravaisSeamAxis.Y, f.axis)
        assertEquals(196.5f, f.seamScreenX, 0.01f)
        assertEquals(426f, f.seamScreenY, 0.01f)
        assertEquals(52f, f.seamHeight, 0.01f)
        assertEquals(393f, f.seamWidth, 0.01f)
        assertEquals(400f, f.seamTop, 0.01f)
        assertEquals(0f, f.tiltPivotX, 0.01f)
        assertTrue(f.seamVisible)
        // 上半墙让开半个高度 + pad，下半墙在下方。
        assertTrue(f.first.y < f.second.y)
        assertEquals(196.5f, f.first.x, 0.01f)
        assertEquals(196.5f, f.second.x, 0.01f)
    }

    @Test
    fun `横缝：nearestSeamBoundaryY 落在块行边界`() {
        assertEquals(-4f, BravaisFrameGeometry.nearestSeamBoundaryY(0f), 0.01f)
        // blockHeight = 8 × 136 = 1088；1300 更靠近 1088 的边界 1084。
        assertEquals(1084f, BravaisFrameGeometry.nearestSeamBoundaryY(1300f), 0.01f)
    }

    @Test
    fun `横缝按 y 分上下半墙`() {
        assertTrue(BravaisFrameGeometry.isFirstHalf(0f, 0f, null, 100f, BravaisSeamAxis.Y))
        assertFalse(BravaisFrameGeometry.isFirstHalf(0f, 101f, null, 100f, BravaisSeamAxis.Y))
        assertFalse(BravaisFrameGeometry.isFirstHalf(0f, 0f, null, null, BravaisSeamAxis.Y))
    }
}
