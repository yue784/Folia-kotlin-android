package dev.folia.player.ui.theme

import androidx.compose.ui.graphics.Color
import dev.folia.domain.playerpanel.CapsuleGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 材质契约：**逐项照抄上游真值，不做任何近似档**。
 *
 * - 胶囊：`FloatingPlayerControls.tsx` 的 `glassBgExpanded` / `glassBgCollapsed`
 *   （暗 `bg-black/40`、日 `bg-white/60`；收起 `bg-black/20`、`bg-white/40`；`backdrop-blur-xl` = 24px）；
 * - 面板：`PanelShell.tsx` 的 `bg-[var(--pn-glass)]`(80%) + `backdrop-blur-[40px]` + `backdrop-saturate-[1.3]`；
 * - 墙工具：`WallToolsButton.css` 的 `rgb(0 0 0 / 40%)`、`rgb(255 255 255 / 62%)` + `blur(24px)`；
 * - 圆钮：`SlideActionButton` 的 `bg-black/40`、`bg-white/70` + `backdrop-blur-md`(12px)；
 * - 无模糊兜底：`--st-win` 实色（#1a1a1d / #f3f3f4）。
 *
 * 改错不会编译失败，只会让浮层悄悄偏离上游，所以钉成断言。
 */
class CapsuleTokenContractTest {

    @Test
    fun `胶囊底色与不透明度照 glassBgExpanded 与 glassBgCollapsed`() {
        assertEquals(Color(0xFF000000), FoliaPanelColors.capsuleDark)
        assertEquals(Color(0xFFFFFFFF), FoliaPanelColors.capsuleLight)

        // 展开：暗 bg-black/40、日 bg-white/60；收起：暗 bg-black/20、日 bg-white/40。
        assertEquals(0.40f, FoliaPanelColors.CAPSULE_ALPHA_DARK, 0.0001f)
        assertEquals(0.60f, FoliaPanelColors.CAPSULE_ALPHA_LIGHT, 0.0001f)
        assertEquals(0.20f, FoliaPanelColors.CAPSULE_ALPHA_DARK_REST, 0.0001f)
        assertEquals(0.40f, FoliaPanelColors.CAPSULE_ALPHA_LIGHT_REST, 0.0001f)

        // backdrop-blur-xl = 24px；描边暗 border-white/5、日 border-white/20。
        assertEquals(24f, FoliaPanelColors.CAPSULE_BLUR_DP, 0.0001f)
        assertEquals(Color(0x0DFFFFFF), FoliaPanelColors.capsuleEdgeDark)
        assertEquals(Color(0x33FFFFFF), FoliaPanelColors.capsuleEdgeLight)
    }

    @Test
    fun `面板玻璃是 pn-glass 八成配 40px 模糊与 1_3 饱和`() {
        assertEquals(0.80f, FoliaPanelColors.GLASS_ALPHA_DARK, 0.0001f)
        assertEquals(0.80f, FoliaPanelColors.GLASS_ALPHA_LIGHT, 0.0001f)
        assertEquals(40f, FoliaPanelColors.PANEL_BLUR_DP, 0.0001f)
        assertEquals(1.3f, FoliaPanelColors.PANEL_SATURATE, 0.0001f)
        assertEquals(Color(0xFF1C1C1F), FoliaPanelColors.glassDark)
        assertEquals(Color(0xFFF4F4F5), FoliaPanelColors.glassLight)
    }

    @Test
    fun `面板边沿 1px 线是黑六与白九`() {
        // `panelEdgeColor`: 亮 rgba(0,0,0,.06)、暗 rgba(255,255,255,.09)
        assertEquals(Color(0x0F000000), FoliaPanelColors.edgeLight)
        assertEquals(Color(0x17FFFFFF), FoliaPanelColors.edgeDark)
    }

    @Test
    fun `墙面工具与圆钮照上游透明度`() {
        // WallToolsButton.css：暗 40%、日 62%，blur(24px)。
        assertEquals(0.40f, FoliaPanelColors.WALL_FILL_ALPHA_DARK, 0.0001f)
        assertEquals(0.62f, FoliaPanelColors.WALL_FILL_ALPHA_LIGHT, 0.0001f)
        assertEquals(24f, FoliaPanelColors.WALL_BLUR_DP, 0.0001f)
        // SlideActionButton / PanelHandle：暗 bg-black/40、日 bg-white/70，backdrop-blur-md = 12px。
        assertEquals(0.40f, FoliaPanelColors.ROUND_ALPHA_DARK, 0.0001f)
        assertEquals(0.70f, FoliaPanelColors.ROUND_ALPHA_LIGHT, 0.0001f)
        assertEquals(12f, FoliaPanelColors.ROUND_BLUR_DP, 0.0001f)
    }

    @Test
    fun `无模糊兜底是上游实色窗底 st-win`() {
        assertEquals(Color(0xFF1A1A1D), FoliaPanelColors.solidDark)
        assertEquals(Color(0xFFF3F3F4), FoliaPanelColors.solidLight)
    }

    @Test
    fun `胶囊圆角与收起高度照 COMPACT_CAPSULE 的 28px 与 56px`() {
        assertEquals(28f, CapsuleGeometry.RADIUS, 0.0001f)
        assertEquals(56f, CapsuleGeometry.REST_HEIGHT, 0.0001f)
        assertEquals(40f, CapsuleGeometry.COVER, 0.0001f)
    }
}
