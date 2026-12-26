package dev.folia.player.ui.feature.playerpanel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaPanelColors

/**
 * 面板材质（上游 `panelTheme.ts` §2.1）：暗 / 日光两套玻璃令牌。
 *
 * 上游：`bg-[var(--pn-glass)]` + `backdrop-blur-[40px]` + `rounded-[20px]` +
 * `shadow-[0_30px_80px_rgba(0,0,0,.55/.24),0_0_0_1px edge]`。
 * 这里保留同样的底色 alpha（.8）、模糊半径与投影；模糊由 `FoliaGlassBox` 实现。
 */
data class PanelSkin(
    val glass: Color,
    val glassAlpha: Float,
    val edge: Color,
    val like: Color,
    val raise: Color,
    /** 上游 `backdrop-blur-[40px]`。 */
    val blur: Dp,
    /** 上游投影色（暗 `0 30px 80px rgba(0,0,0,.55)`；日光 `.24`）。 */
    val shadowColor: Color,
    /** 无模糊设备（API < 31）的兜底底色。 */
    val fallbackFill: Color,
) {
    /** 实际绘制用的玻璃底（叠在模糊背景之上）。 */
    val glassFill: Color get() = glass.copy(alpha = glassAlpha)
}

object PanelSkins {
    fun of(isDark: Boolean): PanelSkin = if (isDark) {
        PanelSkin(
            glass = FoliaPanelColors.glassDark,
            glassAlpha = FoliaPanelColors.GLASS_ALPHA_DARK,
            edge = FoliaPanelColors.edgeDark,
            like = FoliaPanelColors.likeDark,
            raise = FoliaPanelColors.raiseDark,
            blur = FoliaPanelColors.PANEL_BLUR_DP.dp,
            shadowColor = Color.Black.copy(alpha = 0.55f),
            fallbackFill = FoliaPanelColors.glassDark.copy(alpha = FoliaPanelColors.GLASS_FALLBACK_ALPHA_DARK),
        )
    } else {
        PanelSkin(
            glass = FoliaPanelColors.glassLight,
            glassAlpha = FoliaPanelColors.GLASS_ALPHA_LIGHT,
            edge = FoliaPanelColors.edgeLight,
            like = FoliaPanelColors.likeLight,
            raise = FoliaPanelColors.edgeLight,
            blur = FoliaPanelColors.PANEL_BLUR_DP.dp,
            shadowColor = Color.Black.copy(alpha = 0.24f),
            fallbackFill = FoliaPanelColors.glassLight.copy(alpha = FoliaPanelColors.GLASS_FALLBACK_ALPHA_LIGHT),
        )
    }
}
