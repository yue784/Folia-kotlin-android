package dev.folia.player.ui.feature.playerpanel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.domain.playerpanel.PanelLayout
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 右侧玻璃面板（契约 17 号 §2 / 20 号 §二）。
 *
 * - 宽 / 高 / 手柄净空全部来自 [PanelLayout]（唯一真源）；
 * - 入场 `opacity 0→1 + scale .92→1`（300ms unfold），出场 220ms；
 * - 高度随内容测量后补间（[animateContentSize]，只动 height）；
 * - 变换原点贴右下（`calc(100% - 24px) …`）；
 * - 切页签内容淡入、滚动回顶。
 */
@Composable
fun UnifiedPanel(
    visible: Boolean,
    layout: PanelLayout,
    maxHeight: Dp,
    tabs: List<PanelTab>,
    selected: PanelTab,
    onSelect: (PanelTab) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(PanelTab) -> Unit,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(FoliaMotion.unfoldMs, easing = FoliaEase.out)) +
            scaleIn(
                initialScale = 0.92f,
                animationSpec = tween(FoliaMotion.unfoldMs, easing = FoliaEase.out),
                transformOrigin = TransformOrigin(1f, 1f),
            ),
        exit = fadeOut(tween(FoliaMotion.moveMs, easing = FoliaEase.standard)) +
            scaleOut(
                targetScale = 0.92f,
                animationSpec = tween(FoliaMotion.moveMs, easing = FoliaEase.standard),
                transformOrigin = TransformOrigin(1f, 1f),
            ),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .width(layout.surfaceWidth.dp)
                .heightIn(max = maxHeight)
                .clip(RoundedCornerShape(PanelMetrics.Corner))
                .background(skin.glassFill)
                .border(1.dp, skin.edge, RoundedCornerShape(PanelMetrics.Corner))
                .animateContentSize()
                .padding(PanelMetrics.Padding),
        ) {
            header()

            Spacer(Modifier.height(PanelMetrics.DockGap))

            PanelTabDock(
                tabs = tabs,
                selected = selected,
                onSelect = onSelect,
                rail = layout.useRail,
            )

            Spacer(Modifier.height(PanelMetrics.BodyGap))

            PanelBodyDivider()

            Spacer(Modifier.height(PanelMetrics.BodyUnder))

            val scroll = rememberScrollState()
            LaunchedEffect(selected) { scroll.scrollTo(0) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = (maxHeight - 132.dp).coerceAtLeast(96.dp))
                    .verticalScroll(scroll),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    content(selected)
                }
            }

        }
    }
}

/** 页签通用标题行（13sp 强调）。 */
@Composable
fun PanelSectionLabel(text: String, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(
        text = text,
        color = FoliaTheme.colors.textSecondary,
        fontSize = dev.folia.player.ui.theme.FoliaType.tag,
        modifier = modifier.padding(vertical = 6.dp),
    )
}
