package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 页签行（对齐 major `shell/TabDock.tsx` + `Segments size="l" fill`）：
 *
 * 1. 容器 36dp 高、圆角 10、`fill` 玻璃底、内缩 2dp；每格等分整行；
 * 2. 名字放得下时只显示名字（不带图标），名字放不下时未选中只显图标、
 *    当前页签按内容宽显示「图标 + 名字」（不参与等分，避免名字被截断）；
 * 3. 选中格铺 `raise` 抬升底 + 1px 阴影，字用主文字色；未选中用次要文字色；
 * 4. 矮而宽走竖轨（[rail]）：只图标，名字进无障碍描述。
 */
@Composable
fun PanelTabDock(
    tabs: List<PanelTab>,
    selected: PanelTab,
    onSelect: (PanelTab) -> Unit,
    rail: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors

    if (rail) {
        Column(
            modifier = modifier
                .width(PanelMetrics.RailWidth)
                .heightIn(min = PanelMetrics.RailMinHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
            tabs.forEach { tab ->
                RailCell(tab, tab == selected) { onSelect(tab) }
            }
        }
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(PanelMetrics.DockHeight),
    ) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val style = TextStyle(fontSize = FoliaType.panelTab, fontWeight = FontWeight.Medium)

        val padPx = with(density) { FoliaSize.panelTabPaddingH.toPx() }
        val insetPx = with(density) { FoliaSize.panelDockInset.toPx() } * 2
        val availablePx = with(density) { maxWidth.toPx() } - insetPx

        // 和 major 一样只量名字（每项左右 px 2.5），1px 容差避免浮点测量抖动。
        val namesPx = tabs.sumOf { tab ->
            (measurer.measure(tab.label, style).size.width + padPx * 2).toDouble()
        }
        val namesFit = namesPx <= availablePx.toDouble() + 1.0

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaSize.panelDockRadius))
                .background(colors.fill)
                .padding(FoliaSize.panelDockInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val active = tab == selected
                val iconOnly = !namesFit && !active
                val itemShape = RoundedCornerShape(FoliaSize.panelDockItemRadius)
                val fill = if (namesFit || iconOnly) Modifier.weight(1f) else Modifier
                Row(
                    modifier = fill
                        .height(PanelMetrics.DockHeight - FoliaSize.panelDockInset * 2)
                        .then(
                            if (active) {
                                Modifier
                                    .shadow(FoliaSize.panelTabShadow, itemShape, clip = false)
                                    .background(colors.raise, itemShape)
                            } else {
                                Modifier
                            },
                        )
                        .clip(itemShape)
                        .foliaClickable { onSelect(tab) }
                        .then(
                            if (iconOnly) {
                                Modifier
                            } else {
                                Modifier.padding(horizontal = FoliaSize.panelTabPaddingH)
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (iconOnly) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(FoliaSize.panelTabIcon),
                        )
                    } else {
                        if (!namesFit) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(FoliaSize.panelTabIcon),
                            )
                            Spacer(Modifier.width(FoliaSize.panelTabIconGap))
                        }
                        Text(
                            text = tab.label,
                            color = if (active) colors.primary else colors.textSecondary,
                            fontSize = FoliaType.panelTab,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RailCell(tab: PanelTab, active: Boolean, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .size(FoliaSize.panelDock)
            .clip(RoundedCornerShape(FoliaSize.panelDockItemRadius))
            .foliaClickable(onClick = onClick)
            .background(if (active) colors.raise else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = if (active) colors.primary else colors.textSecondary,
            modifier = Modifier.size(FoliaSize.railTabIcon),
        )
    }
}

/** 页签内容上方的发丝线（契约 §二 `BODY_TOP_PX` 的 line 段）。 */
@Composable
fun PanelBodyDivider(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(PanelMetrics.BodyLine)
            .background(FoliaTheme.colors.line),
    )
}
