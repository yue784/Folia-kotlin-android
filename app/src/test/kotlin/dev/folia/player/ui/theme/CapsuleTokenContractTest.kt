package dev.folia.player.ui.theme

import androidx.compose.ui.graphics.Color
import dev.folia.domain.playerpanel.CapsuleGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 契约 12 §3.1 的数值钉子：胶囊玻璃、边沿、圆角。
 *
 * 这些值直接来自 sonnet `capsuleGlass.ts` / `panelTheme.ts`，改错不会编译失败，只会让胶囊
 * 悄悄变回"厚玻璃"（之前就是这么错的：复用了面板 0.92 的底）。所以钉成断言。
 */
class CapsuleTokenContractTest {

    @Test
    fun `胶囊底色 alpha 与 sonnet 的 bg-black-40 与 bg-white-60 一致`() {
        assertEquals(0.40f, FoliaPanelColors.CAPSULE_ALPHA_DARK, 0.0001f)
        assertEquals(0.60f, FoliaPanelColors.CAPSULE_ALPHA_LIGHT, 0.0001f)
        // 基色必须是纯黑 / 纯白，不是主题背景色（换成背景色就等于面板玻璃了）。
        assertEquals(Color(0xFF000000), FoliaPanelColors.capsuleDark)
        assertEquals(Color(0xFFFFFFFF), FoliaPanelColors.capsuleLight)
    }

    @Test
    fun `面板边沿 1px 线是黑六成与白九成`() {
        // `panelEdgeColor`: 亮 rgba(0,0,0,.06)、暗 rgba(255,255,255,.09)
        assertEquals(Color(0x0F000000), FoliaPanelColors.edgeLight)
        assertEquals(Color(0x17FFFFFF), FoliaPanelColors.edgeDark)
    }

    @Test
    fun `面板玻璃与胶囊玻璃必须不同档`() {
        // 上游 panelTheme.ts：`--pn-glass` 暗/日都是 .8（配 40px backdrop-blur）；胶囊展开是 .4/.6，
        // 面板底比胶囊更实，不能混用同一档。
        assertEquals(0.80f, FoliaPanelColors.GLASS_ALPHA_DARK, 0.0001f)
        assertEquals(0.80f, FoliaPanelColors.GLASS_ALPHA_LIGHT, 0.0001f)
        assert(FoliaPanelColors.GLASS_ALPHA_DARK > FoliaPanelColors.CAPSULE_ALPHA_DARK)
        assert(FoliaPanelColors.GLASS_ALPHA_LIGHT > FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }

    @Test
    fun `胶囊圆角与收起高度照 COMPACT_CAPSULE 的 28px 与 56px`() {
        assertEquals(28f, CapsuleGeometry.RADIUS, 0.0001f)
        assertEquals(56f, CapsuleGeometry.REST_HEIGHT, 0.0001f)
        assertEquals(40f, CapsuleGeometry.COVER, 0.0001f)
    }
}
