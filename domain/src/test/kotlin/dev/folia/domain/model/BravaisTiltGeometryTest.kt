package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 倾斜几何、倾斜让位与排开口（major `bravaisFrame.ts` / `bravaisTiltReveal.ts` / `seamPlan.ts`）。 */
class BravaisTiltGeometryTest {

    @Test
    fun `rotateAround turns clockwise on a y-down screen`() {
        val turned = BravaisTiltGeometry.rotateAround(110f, 50f, 100f, 50f, 90f)
        assertEquals(100f, turned.x, 0.01f)
        assertEquals(60f, turned.y, 0.01f)
        val pivot = BravaisTiltGeometry.rotateAround(100f, 50f, 100f, 50f, -10f)
        assertEquals(100f, pivot.x, 0.01f)
        assertEquals(50f, pivot.y, 0.01f)
        val untouched = BravaisTiltGeometry.rotateAround(7f, 9f, 100f, 50f, 0f)
        assertEquals(7f, untouched.x, 0f)
        assertEquals(9f, untouched.y, 0f)
    }

    @Test
    fun `seamTiltInsets keeps content corners within the viewport edges`() {
        assertEquals(BravaisTiltGeometry.TiltInsets(0f, 0f), BravaisTiltGeometry.seamTiltInsets(300f, 900f, 0f))
        for (deg in listOf(-10f, -4f, 3f, 10f)) {
            for ((width, height) in listOf(300f to 900f, 120f to 700f, 64f to 1300f)) {
                val insets = BravaisTiltGeometry.seamTiltInsets(width, height, deg)
                val pivotX = width
                val pivotY = height / 2f
                val corners = listOf(
                    0f to insets.top,
                    width to insets.top,
                    0f to height - insets.bottom,
                    width to height - insets.bottom,
                )
                for ((x, y) in corners) {
                    val turned = BravaisTiltGeometry.rotateAround(x, y, pivotX, pivotY, deg)
                    assertTrue(turned.y >= -0.01f)
                    assertTrue(turned.y <= height + 0.01f)
                }
            }
        }
        val counter = BravaisTiltGeometry.seamTiltInsets(300f, 900f, -10f)
        assertEquals(0f, counter.top, 1e-4f)
        assertTrue(counter.bottom > 40f && counter.bottom < 50f)
        val clockwise = BravaisTiltGeometry.seamTiltInsets(300f, 900f, 10f)
        assertEquals(0f, clockwise.bottom, 1e-4f)
        assertEquals(counter.bottom, clockwise.top, 0.05f)
        assertTrue(BravaisTiltGeometry.seamTiltInsets(300f, 900f, -0.05f).bottom < 0.5f)
    }

    @Test
    fun `tiltEdgeRoom and seamPlanEdge add room only when the viewport can afford it`() {
        assertEquals(0f, BravaisTiltGeometry.tiltEdgeRoom(900f, 0f), 1e-4f)
        val room = 450f * kotlin.math.sin(4.0 * Math.PI / 180.0).toFloat()
        assertEquals(room, BravaisTiltGeometry.tiltEdgeRoom(900f, -4f), 0.01f)
        assertEquals(BravaisTiltGeometry.tiltEdgeRoom(900f, -4f), BravaisTiltGeometry.tiltEdgeRoom(900f, 4f), 0.01f)

        assertEquals(5f + room, BravaisTiltGeometry.seamPlanEdge(1440f, 900f, 300f, -4f, 5f), 0.01f)
        assertEquals(5f, BravaisTiltGeometry.seamPlanEdge(1440f, 900f, 300f, 0f, 5f), 0.01f)
        val fits = 300f + 2f * (5f + room)
        assertEquals(5f + room, BravaisTiltGeometry.seamPlanEdge(fits, 900f, 300f, -4f, 5f), 0.01f)
        assertEquals(5f, BravaisTiltGeometry.seamPlanEdge(fits - 1f, 900f, 300f, -4f, 5f), 1e-4f)
    }

    @Test
    fun `posterSafeArea shrinks and shifts so the tilted poster stays on screen`() {
        val deg = -10f
        val width = 680f
        val height = 900f
        val area = BravaisTiltGeometry.posterSafeArea(width, height, deg)
        assertTrue(area.scale in 0.5f..1f)
        // 与 major 同一坐标模型：内容绕转轴（缝右缘、半高）缩放 scale、上缘挪 offsetY。
        val pivotX = width
        val pivotY = height / 2f
        val radians = deg * Math.PI / 180.0
        val cosValue = kotlin.math.cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        for (rx in listOf(-area.scale * width, 0f)) {
            for (extra in listOf(0f, area.scale * height)) {
                val ry = area.offsetY - pivotY + extra
                val screenX = pivotX + rx * cosValue - ry * sinValue
                val screenY = pivotY + rx * sinValue + ry * cosValue
                assertTrue(screenX >= BravaisTiltGeometry.SAFE_MARGIN - 0.5f)
                assertTrue(screenY >= BravaisTiltGeometry.SAFE_MARGIN - 0.5f)
                assertTrue(screenY <= height - BravaisTiltGeometry.SAFE_MARGIN + 0.5f)
            }
        }
        assertEquals(BravaisTiltGeometry.PosterSafeArea(1f, 0f), BravaisTiltGeometry.posterSafeArea(width, height, 0f))
    }

    @Test
    fun `reanchorLift compensates the pivot shift under tilt`() {
        val view = 1440f to 900f
        val deg = -4f
        val lift = BravaisTiltGeometry.reanchorLift(
            center = BravaisWorldPoint(0f, 0f),
            anchorX = 3000f,
            anchorY = null,
            viewWidth = view.first,
            viewHeight = view.second,
            scale = 0.76f,
            openWidth = 0f,
            contentWidth = 300f,
            tiltDeg = deg,
            nextAnchorX = 0f,
        )
        val expected = BravaisTiltGeometry.liftForPivotShift((0f - 3000f) * 0.76f, deg)
        assertEquals(expected, lift, 0.01f)

        assertEquals(0f, BravaisTiltGeometry.reanchorLift(
            BravaisWorldPoint(0f, 0f), 3000f, null, view.first, view.second, 0.76f, 0f, 300f, 0f, 0f,
        ), 1e-4f)
        assertNull(BravaisTiltGeometry.tiltPivotX(
            BravaisWorldPoint(0f, 0f), null, null, view.first, view.second, 0.76f, 0f, 300f, deg,
        ))

        // 新缝立刻张着 300：支点多挪了半个开口。
        val closed = BravaisTiltGeometry.reanchorLift(
            BravaisWorldPoint(0f, 0f), 3000f, null, view.first, view.second, 0.76f, 0f, 300f, deg, 0f,
        )
        val open = BravaisTiltGeometry.reanchorLift(
            BravaisWorldPoint(0f, 0f), 3000f, null, view.first, view.second, 0.76f, 300f, 300f, deg, 0f,
        )
        assertEquals(closed + 150f * kotlin.math.sin(deg * Math.PI / 180.0).toFloat(), open, 0.05f)
    }

    @Test
    fun `getTiltReach expands the culling bounds in the tilted direction`() {
        val flat = BravaisTiltGeometry.getTiltReach(1440f, 900f, 720f, 450f, 0f)
        assertEquals(BravaisTiltGeometry.TiltReach(0f, 0f, 0f, 0f), flat)
        val tilted = BravaisTiltGeometry.getTiltReach(1440f, 900f, 1440f, 450f, -10f)
        assertTrue(tilted.left > 0f || tilted.right > 0f)
        assertTrue(tilted.top > 0f || tilted.bottom > 0f)
    }

    @Test
    fun `planOpening centres the seam and yields the minimum camera distance`() {
        val viewWidth = 1280f
        val viewHeight = 800f
        val scale = 0.65f
        val width = 120f
        val plan = BravaisTiltGeometry.planOpening(
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            scale = scale,
            width = width,
        )
        val frame = BravaisFrameGeometry.compute(
            center = plan.center,
            anchorX = plan.anchorX,
            anchorY = null,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            scale = scale,
            openWidth = width,
        )
        // 上游 blockSeamPlan 不把缝搬到正中：它选离相机最近的块边界（0 附近是 gap 中线 −4），相机按需最小让位。
        // 此时缝已经放得下，相机不动，缝中心 = line + (−4) × scale。
        assertEquals(640f - 4f * scale, frame.seamScreenX, 0.05f)
        assertEquals(-4f, plan.anchorX!!, 0.01f)
        assertEquals(0f, plan.center.x, 0.01f)
        assertEquals(width, frame.seamWidth, 0.05f)
        assertTrue(abs(plan.center.x) < 10f)

        val row = BravaisTiltGeometry.planOpening(
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = 393f,
            viewHeight = 852f,
            scale = 0.52f,
            width = 72f,
            axis = BravaisSeamAxis.Y,
        )
        val rowFrame = BravaisFrameGeometry.compute(
            center = row.center,
            anchorX = null,
            anchorY = row.anchorY,
            viewWidth = 393f,
            viewHeight = 852f,
            scale = 0.52f,
            openWidth = 72f,
            axis = BravaisSeamAxis.Y,
        )
        assertEquals(426f + (-4f) * 0.52f, rowFrame.seamScreenY, 0.1f)
        assertEquals(72f, rowFrame.seamHeight, 0.1f)
    }

    @Test
    fun `planPosterOpening puts the seam left edge on the viewport left`() {
        val width = 680f
        val plan = BravaisTiltGeometry.planOpening(
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = 1600f,
            viewHeight = 900f,
            scale = 0.76f,
            width = width,
            poster = true,
        )
        val frame = BravaisFrameGeometry.compute(
            center = plan.center,
            anchorX = plan.anchorX,
            anchorY = null,
            viewWidth = 1600f,
            viewHeight = 900f,
            scale = 0.76f,
            openWidth = width,
            poster = true,
        )
        assertEquals(0f, frame.seamLeft, 0.5f)
    }

    @Test
    fun `resolveTiltedRevealCenter makes a tilted tile fully visible`() {
        val input = BravaisTiltGeometry.RevealInput(
            rect = BravaisTiltGeometry.Rect(900f, 200f, 100f, 120f),
            center = BravaisWorldPoint(0f, 0f),
            anchorX = null,
            anchorY = null,
            viewWidth = 1600f,
            viewHeight = 900f,
            scale = 0.76f,
            openWidth = 0f,
            contentWidth = 300f,
            tiltDeg = -10f,
            seamWidth = 0f,
            pad = 24f,
            bottomInset = 96f,
        )
        val free = BravaisTiltGeometry.resolveTiltedRevealCenter(input)
        val box = BravaisTiltGeometry.tiltedScreenBox(
            input.rect,
            input.copy(center = free),
        )
        assertTrue(box.left >= -0.5f)
        assertTrue(box.right <= 1600.5f)
        assertTrue(box.top >= -0.5f)
        assertTrue(box.bottom <= 900.5f)

        // 已经可见时原样返回。
        val visibleInput = input.copy(
            rect = BravaisTiltGeometry.Rect(0f, 0f, 10f, 10f),
            center = BravaisWorldPoint(0f, 0f),
        )
        val result = BravaisTiltGeometry.resolveTiltedRevealCenter(visibleInput)
        assertTrue(hypot(result.x - 0f, result.y - 0f) < 1f)
    }

    @Test
    fun `resolveRevealCenter keeps a visible rect in place and pulls an off-screen one in`() {
        val view = 1000f
        val visible = BravaisTiltGeometry.resolveRevealCenter(
            rect = BravaisTiltGeometry.Rect(-50f, -50f, 100f, 100f),
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = view,
            viewHeight = view,
            scale = 1f,
            anchorX = null,
            anchorY = null,
            seamWidth = 0f,
            pad = 24f,
            bottomInset = 96f,
        )
        // 矩形已在屏幕内：不动。
        assertEquals(0f, visible.x)
        assertEquals(0f, visible.y)

        // 矩形右缘出屏：最小左移让它完整落进 pad 内。
        val shifted = BravaisTiltGeometry.resolveRevealCenter(
            rect = BravaisTiltGeometry.Rect(700f, 400f, 100f, 100f),
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = view,
            viewHeight = view,
            scale = 1f,
            anchorX = null,
            anchorY = null,
            seamWidth = 0f,
            pad = 24f,
            bottomInset = 96f,
        )
        // 屏幕上矩形右缘 = 500 + (800 - center.x)；要求 <= 1000 - 24 = 976 → center.x >= 324。
        assertEquals(324f, shifted.x, 0.01f)

        // 居中（定位）：矩形中点落在屏幕中点（无缝时）。
        val centered = BravaisTiltGeometry.resolveRevealCenter(
            rect = BravaisTiltGeometry.Rect(0f, 0f, 100f, 100f),
            center = BravaisWorldPoint(0f, 0f),
            viewWidth = view,
            viewHeight = view,
            scale = 1f,
            anchorX = null,
            anchorY = null,
            seamWidth = 0f,
            pad = 24f,
            bottomInset = 24f,
            centered = true,
        )
        assertEquals(50f, centered.x, 0.01f)
        // 纵向居中是「上 pad 与底 bottomInset 的中点」：wantY = 50 - ((24 + 1000 - 24)/2 - 500) = 50。
        assertEquals(50f, centered.y, 0.01f)
    }
}
