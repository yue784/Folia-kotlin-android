package dev.folia.player.ui.feature.scratchpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.tan

/** 速记簿响应式几何单测：手机竖屏 / 横屏矮窗口 / 平板宽屏 + 安全区 + 倾斜补偿。 */
class ScratchpadLayoutTest {

    private val phonePortrait = ScratchpadLayout(393f, 851f, safeTop = 48f, safeBottom = 24f)
    private val phoneLandscape = ScratchpadLayout(851f, 393f, safeTop = 24f, safeBottom = 16f, safeLeft = 32f, safeRight = 32f)
    private val tablet = ScratchpadLayout(1280f, 800f, safeTop = 24f, safeBottom = 16f)
    private val foldable = ScratchpadLayout(720f, 900f)

    @Test
    fun `窗口分档按宽度切分`() {
        assertEquals(ScratchpadWindowClass.COMPACT, ScratchpadLayout(599f, 900f).windowClass)
        assertEquals(ScratchpadWindowClass.MEDIUM, ScratchpadLayout(600f, 900f).windowClass)
        assertEquals(ScratchpadWindowClass.MEDIUM, ScratchpadLayout(839f, 900f).windowClass)
        assertEquals(ScratchpadWindowClass.EXPANDED, ScratchpadLayout(840f, 900f).windowClass)
        assertTrue(phonePortrait.compact)
        assertFalse(phonePortrait.short)
        assertTrue(phoneLandscape.short)
        assertTrue(tablet.expanded)
        assertFalse(tablet.short)
    }

    @Test
    fun `面板宽度受视口限制且信息条不越屏`() {
        assertEquals(368f, tablet.panelWidth, 0.01f)
        assertEquals(368f, phonePortrait.panelWidth, 0.01f) // min(368, 393-24)
        assertEquals(393f, phonePortrait.panelBandWidth, 0.01f) // min(368+36, 393)
        assertTrue(phoneLandscape.panelBandWidth <= phoneLandscape.viewportWidth - phoneLandscape.safeLeft)
        assertEquals(56f, phonePortrait.panelBandTop, 0.01f) // safeTop 48 -> max(40, 48+8)
        assertEquals(26f, phoneLandscape.panelBandTop, 0.01f) // short -> safeTop + 2
        assertEquals(48f, phoneLandscape.panelBandHeight, 0.01f)
        assertEquals(64f, tablet.panelBandHeight, 0.01f)
    }

    @Test
    fun `三条细纸带在收起态与展开态都不重叠且不越底`() {
        listOf(phonePortrait, phoneLandscape, tablet, foldable).forEach { layout ->
            val panelTops = (0..2).map { layout.panelSlimTop(it) }
            val sheetTops = (0..2).map { layout.sheetSlimTop(it) }
            for (tops in listOf(panelTops, sheetTops)) {
                assertTrue("细纸带顺序错误 $tops", tops[0] < tops[1] && tops[1] < tops[2])
                assertTrue("细纸带重叠 $tops", tops[1] - tops[0] >= (if (layout.short) 26f else 32f))
                assertTrue("细纸带越过安全区 $tops", tops[2] + (if (layout.short) 26f else 32f) <= layout.viewportHeight - layout.safeBottom + 0.01f)
            }
        }
    }

    @Test
    fun `正文上下沿避开安全区并按倾斜角补偿`() {
        val top = phonePortrait.sheetBodyTop(withActionStrip = true)
        val bottom = phonePortrait.sheetBodyBottom
        val noTilt = phonePortrait.copy(tilt = 0f)
        val tan4 = tan(Math.toRadians(4.0)).toFloat()

        assertTrue(top > phonePortrait.sheetBandBottom)
        assertTrue(bottom < phonePortrait.sheetSlimStackTop)
        // 底部低于视口中线，正文左沿要往右让出倾斜位移
        assertEquals(noTilt.sheetBodyLeft(top, bottom) + (bottom - phonePortrait.viewportHeight / 2f) * tan4,
            phonePortrait.sheetBodyLeft(top, bottom), 0.01f)
        // 顶部高于视口中线，正文右沿要往左让出倾斜位移
        assertEquals(noTilt.sheetBodyRight(top, bottom) - (phonePortrait.viewportHeight / 2f - top) * tan4,
            phonePortrait.sheetBodyRight(top, bottom), 0.01f)
        assertTrue(phonePortrait.sheetBodyLeft(top, bottom) < phonePortrait.sheetBodyRight(top, bottom))
    }

    @Test
    fun `标题与斜杠相对信息条左沿因此在两列总览里可复用`() {
        assertEquals(56f, phonePortrait.bandHeadLeft(ScratchpadBandVariant.PANEL), 0.01f)
        assertEquals(50f, ScratchpadLayout(280f, 700f).bandHeadLeft(ScratchpadBandVariant.PANEL), 0.01f)
        assertEquals(38f, phonePortrait.bandHeadLeft(ScratchpadBandVariant.ROW), 0.01f)
        assertEquals(248f, tablet.bandHeadLeft(ScratchpadBandVariant.FULL), 0.01f)
        assertEquals(150f, tablet.bandSkewLeft(ScratchpadBandVariant.FULL), 0.01f)
        assertTrue(phonePortrait.bandHeadLeft(ScratchpadBandVariant.ROW) > phonePortrait.bandSkewLeft(ScratchpadBandVariant.ROW))
    }

    @Test
    fun `手机竖屏总览为四行全宽信息条`() {
        val rows = phonePortrait.overviewRows()
        assertEquals(4, rows.size)
        assertTrue(rows.all { it.left == 0f && it.width == phonePortrait.sheetWidth })
        for (i in 1 until rows.size) {
            assertTrue(rows[i].top > rows[i - 1].top)
            assertTrue(rows[i].cardTop > rows[i].top)
        }
        // 最后一行卡片底边不超出视口下沿（转成屏幕坐标）
        val lastBottom = (rows.last().cardTop - phonePortrait.sheetBleedY) + phonePortrait.overviewCardHeight
        assertTrue("总览最后一行越界 $lastBottom", lastBottom <= phonePortrait.viewportHeight)
    }

    @Test
    fun `横屏矮窗口总览改为两列两行且都在一屏内`() {
        val rows = phoneLandscape.overviewRows()
        assertEquals(4, rows.size)
        assertEquals(2, rows.count { it.left == rows[0].left })
        assertEquals(2, rows.count { it.left > rows[0].left })
        assertEquals(rows[0].top, rows[1].top, 0.01f)
        assertEquals(rows[2].top, rows[3].top, 0.01f)
        assertTrue(rows[2].top > rows[0].top)
        assertEquals(rows[0].left, rows[2].left, 0.01f)
        assertTrue(rows[1].left > rows[0].left + rows[0].width)
        rows.forEach { row ->
            assertTrue(row.cardLeft > row.left)
            assertTrue(row.cardRight <= row.left + row.width)
            assertTrue(row.cardTop > row.top)
            assertTrue("卡片越出矮屏", row.cardTop - phoneLandscape.sheetBleedY + phoneLandscape.overviewCardHeight <= phoneLandscape.viewportHeight)
        }
    }

    @Test
    fun `画布间距按窗口缩放且卡片内元素缩放有界`() {
        val base = NOTE_SPACING
        assertEquals(base.x, base.forLayout(tablet).x, 0.01f)
        assertEquals(base.x * 0.82f, base.forLayout(phonePortrait).x, 0.01f)
        assertEquals(base.x * 0.72f, base.forLayout(phoneLandscape).x, 0.01f)
        assertEquals(8f, base.forLayout(phoneLandscape).edge, 0.01f)
        assertEquals(1f, cardScaleFor(ScratchpadCardVariant.NOTE, 184f), 0.01f)
        assertEquals(0.55f, cardScaleFor(ScratchpadCardVariant.NOTE, 20f), 0.01f)
        assertEquals(1.2f, cardScaleFor(ScratchpadCardVariant.NOTE, 400f), 0.01f)
    }
}
