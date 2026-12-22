package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 13 号契约的纯规则自检：缝宽 / 档位 → 变体 / 竖排字号 / 倾斜 / surface 路由。 */
class BravaisSeamTest {

    @Test
    fun `缝宽固定不随视口缩放`() {
        // sonnet 缝宽固定（书脊 64），窄屏只改默认等级、不缩放宽度。
        assertEquals(64f, BravaisSeamSpec.openWidth(BravaisSurface.HOME, BravaisSeamLevel.SPINE, 393f), 0.01f)
        assertEquals(64f, BravaisSeamSpec.openWidth(BravaisSurface.HOME, BravaisSeamLevel.SPINE, 1280f), 0.01f)
    }

    @Test
    fun `完整信息条按 surface 分宽`() {
        assertEquals(120f, BravaisSeamSpec.openWidth(BravaisSurface.HOME, BravaisSeamLevel.FULL, 393f), 0.01f)
        assertEquals(300f, BravaisSeamSpec.openWidth(BravaisSurface.COLLECTION, BravaisSeamLevel.FULL, 393f), 0.01f)
        assertEquals(300f, BravaisSeamSpec.openWidth(BravaisSurface.COLLECTION, BravaisSeamLevel.FULL, 1280f), 0.01f)
    }

    @Test
    fun `折叠时开口为零`() {
        assertEquals(0f, BravaisSeamSpec.openWidth(BravaisSurface.COLLECTION, BravaisSeamLevel.HIDDEN, 1280f), 0f)
    }

    @Test
    fun `横条量的是高度`() {
        assertEquals(52f, BravaisSeamSpec.openWidth(BravaisSurface.HOME, BravaisSeamLevel.SPINE, 1280f, BravaisSeamAxis.Y), 0.01f)
        assertEquals(72f, BravaisSeamSpec.openWidth(BravaisSurface.HOME, BravaisSeamLevel.FULL, 1280f, BravaisSeamAxis.Y), 0.01f)
        assertEquals(212f, BravaisSeamSpec.openWidth(BravaisSurface.COLLECTION, BravaisSeamLevel.FULL, 1280f, BravaisSeamAxis.Y), 0.01f)
    }

    @Test
    fun `默认档位按视口宽度`() {
        assertEquals(BravaisSeamLevel.SPINE, BravaisSeamSpec.defaultLevel(393f))
        assertEquals(BravaisSeamLevel.SPINE, BravaisSeamSpec.defaultLevel(899f))
        assertEquals(BravaisSeamLevel.FULL, BravaisSeamSpec.defaultLevel(900f))
        assertEquals(BravaisSeamLevel.FULL, BravaisSeamSpec.defaultLevel(1280f))
    }

    @Test
    fun `首页与集合的变体不会串`() {
        assertEquals(BravaisSeamVariant.HOME_SPINE, BravaisSeamSpec.variant(BravaisSurface.HOME, BravaisSeamLevel.SPINE))
        assertEquals(BravaisSeamVariant.HOME, BravaisSeamSpec.variant(BravaisSurface.HOME, BravaisSeamLevel.FULL))
        assertEquals(BravaisSeamVariant.SPINE, BravaisSeamSpec.variant(BravaisSurface.COLLECTION, BravaisSeamLevel.SPINE))
        assertEquals(BravaisSeamVariant.FULL, BravaisSeamSpec.variant(BravaisSurface.COLLECTION, BravaisSeamLevel.FULL))
        assertEquals(BravaisSeamVariant.NONE, BravaisSeamSpec.variant(BravaisSurface.COLLECTION, BravaisSeamLevel.HIDDEN))
    }

    @Test
    fun `竖排标题按字数收字号`() {
        // 短标题撑到 base，长标题落到下界但不再继续缩。
        assertEquals(52, BravaisSeamSpec.fullTitleSize("云盘"))
        assertEquals(52, BravaisSeamSpec.fullTitleSize("音乐云盘"))
        // 13 个字：320/13 ≈ 25 → 完整信息条落到下界 26，书脊落到 25。
        assertEquals(26, BravaisSeamSpec.fullTitleSize("十二个字的中文歌单名称示例"))
        assertEquals(25, BravaisSeamSpec.spineTitleSize("十二个字的中文歌单名称示例"))
        assertEquals(30, BravaisSeamSpec.spineTitleSize("回忆"))
    }

    @Test
    fun `倾斜只在集合与海报层出现`() {
        assertEquals(0f, BravaisSeamSpec.tiltDeg(BravaisSurface.HOME), 0f)
        assertEquals(-4f, BravaisSeamSpec.tiltDeg(BravaisSurface.COLLECTION), 0f)
        assertEquals(-10f, BravaisSeamSpec.tiltDeg(BravaisSurface.ARTIST), 0f)
    }

    @Test
    fun `点歌单不切主题`() {
        assertTrue(BravaisSurfaceRoute.renderCollectionWithBravais(activeSuiteIsBravais = true))
        assertFalse(BravaisSurfaceRoute.renderCollectionWithBravais(activeSuiteIsBravais = false))
        // account 未声明：即便当前是 bravais，也要回退 grid。
        assertFalse(BravaisSurfaceRoute.bravaisDeclares(BravaisSurface.ACCOUNT))
        assertTrue(BravaisSurfaceRoute.bravaisDeclares(BravaisSurface.COLLECTION))
    }

    @Test
    fun `手机竖屏默认横条书脊`() {
        val target = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = BravaisSeamLevel.SPINE,
            viewportWidthDp = 393f,
            horizontal = true,
        )
        assertEquals(BravaisSeamVariant.HOME_SPINE, target.variant)
        assertEquals(BravaisSeamAxis.Y, target.axis)
        assertEquals(52f, target.width, 0.01f)
    }

    @Test
    fun `宽视口首页竖缝用宽信息条`() {
        val wide = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = BravaisSeamLevel.FULL,
            viewportWidthDp = 1280f,
            horizontal = false,
            homeWide = true,
        )
        assertEquals(BravaisSeamVariant.HOME_WIDE, wide.variant)
        assertEquals(BravaisSeamAxis.X, wide.axis)
        assertEquals(272f, wide.width, 0.01f)
        val narrow = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = BravaisSeamLevel.FULL,
            viewportWidthDp = 1280f,
            horizontal = false,
            homeWide = false,
        )
        assertEquals(BravaisSeamVariant.HOME, narrow.variant)
        assertEquals(120f, narrow.width, 0.01f)
    }

    @Test
    fun `面板宽度随视口夹在 160 到 420 之间`() {
        assertEquals(341f, BravaisSeamSpec.panelWidth(393f), 0.01f)
        assertEquals(420f, BravaisSeamSpec.panelWidth(1280f), 0.01f)
        assertEquals(160f, BravaisSeamSpec.panelWidth(180f), 0.01f)
        val target = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.COLLECTION,
            level = BravaisSeamLevel.SPINE,
            viewportWidthDp = 393f,
            horizontal = true,
            panelOpen = true,
        )
        assertEquals(BravaisSeamVariant.PANEL, target.variant)
        assertEquals(BravaisSeamAxis.X, target.axis)
        assertEquals(341f, target.width, 0.01f)
    }

    @Test
    fun `过滤编辑把书脊临时展开成完整信息条`() {
        val vertical = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.COLLECTION,
            level = BravaisSeamLevel.SPINE,
            viewportWidthDp = 393f,
            horizontal = false,
            filterOpen = true,
        )
        assertEquals(BravaisSeamVariant.FULL, vertical.variant)
        assertEquals(300f, vertical.width, 0.01f)
        val row = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = BravaisSeamLevel.SPINE,
            viewportWidthDp = 393f,
            horizontal = true,
            filterOpen = true,
        )
        assertEquals(BravaisSeamVariant.HOME, row.variant)
        assertEquals(BravaisSeamAxis.Y, row.axis)
        assertEquals(72f, row.width, 0.01f)
    }

    @Test
    fun `展开状态只读生效等级`() {
        assertEquals(BravaisSeamLevel.FULL, BravaisSeamSpec.effectiveLevel(BravaisSeamLevel.SPINE, filterOpen = true))
        assertEquals(BravaisSeamLevel.SPINE, BravaisSeamSpec.effectiveLevel(BravaisSeamLevel.SPINE, filterOpen = false))
        // 折叠时不因过滤 / 面板弹开（先恢复等级）。
        assertEquals(BravaisSeamLevel.HIDDEN, BravaisSeamSpec.effectiveLevel(BravaisSeamLevel.HIDDEN, panelOpen = true))
    }
}
