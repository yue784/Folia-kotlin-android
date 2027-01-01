package dev.folia.player.ui.feature.playerpanel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaPanelColors

/**
 * 面板材质（上游 `panelTheme.ts` + `PanelShell.tsx`）：
 * `bg-[var(--pn-glass)]`(80%) + `backdrop-blur-[40px]` + `backdrop-saturate-[1.3]` + `rounded-[20px]` +
 * `shadow-[0_30px_80px_rgba(0,0,0,.55/.24),0_0_0_1px edge]`。
 *
 * 不另设档位：有背景模糊时就是上游的 80% 底色 + 40px 模糊 + 1.3 饱和；
 * 拿不到模糊（API < 31 / 无背景源）时退回实色窗底 `--st-win`。
 */
data class PanelSkin(
    val glass: Color,
    val glassAlpha: Float,
    val edge: Color,
    val like: Color,
    val raise: Color,
    /** 上游 `backdrop-blur-[40px]`。 */
    val blur: Dp,
    /** 上游 `backdrop-saturate-[1.3]`。 */
    val saturation: Float,
    /** 上游投影色（暗 `0 30px 80px rgba(0,0,0,.55)`；日光 `.24`）。 */
    val shadowColor: Color,
    /** 无模糊设备（API < 31 / 无背景源）的实色兜底（`--st-win`）。 */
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
            saturation = FoliaPanelColors.PANEL_SATURATE,
            shadowColor = Color.Black.copy(alpha = 0.55f),
            fallbackFill = FoliaPanelColors.solidDark,
        )
    } else {
        PanelSkin(
            glass = FoliaPanelColors.glassLight,
            glassAlpha = FoliaPanelColors.GLASS_ALPHA_LIGHT,
            edge = FoliaPanelColors.edgeLight,
            like = FoliaPanelColors.likeLight,
            raise = FoliaPanelColors.raiseLight,
            blur = FoliaPanelColors.PANEL_BLUR_DP.dp,
            saturation = FoliaPanelColors.PANEL_SATURATE,
            shadowColor = Color.Black.copy(alpha = 0.24f),
            fallbackFill = FoliaPanelColors.solidLight,
        )
    }
}
