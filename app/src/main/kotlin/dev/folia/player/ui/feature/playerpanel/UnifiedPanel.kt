package dev.folia.player.ui.feature.playerpanel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.domain.playerpanel.PanelLayout
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 当前面板玻璃外壳（`.st-window`）在窗口坐标里的矩形（px）。
 * 二级菜单的弹出层用它在面板内按上游 `placePopover` 定位（铺满面板、贴触发器下/上、避开边缘）。
 */
val LocalPanelSurfaceBounds = compositionLocalOf<Rect?> { null }

/**
 * 右侧玻璃面板（对齐 major `UnifiedPanel.tsx` + `shell/PanelShell.tsx`）：
 *
 * 自上而下三段：**歌曲头（SongHeader）→ 页签内容（滚动区）→ 底部页签条（TabDock）**。
 * 页签条永远贴底；封面页签（`cover`）时歌曲头本身就是整页内容，没有分隔线与滚动内容区。
 *
 * - 宽 / 高 / 手柄净空全部来自 [PanelLayout] 与 [PanelMetrics]（唯一真源）；
 * - 入场 `opacity 0→1 + scale .92→1`（300ms unfold），出场 220ms；变换原点贴右下；
 * - 高度随内容测量后补间；页签内容区在矮屏时先收缩并滚动。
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
    header: @Composable (isBig: Boolean, coverRoom: Dp, surfaceWidth: Dp) -> Unit,
    content: @Composable ColumnScope.(PanelTab) -> Unit,
    /** 背景录制句柄（播放页视觉层）：给出时面板按上游 `backdrop-blur-[40px]` 画真实背景模糊。 */
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    val isCover = selected == PanelTab.COVER
    val surfaceWidth = layout.surfaceWidth.dp
    val coverRoom = PanelMetrics.coverRoom(maxHeight, layout)
    val bodyRoom = PanelMetrics.bodyRoom(maxHeight)
    val panelShape = RoundedCornerShape(PanelMetrics.Corner)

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
        FoliaGlassBox(
            backdrop = backdrop,
            blurRadius = skin.blur,
            fill = skin.glassFill,
            fallbackFill = skin.fallbackFill,
            shape = panelShape,
            borderColor = skin.edge,
            borderWidth = FoliaSize.panelLine,
            shadowElevation = FoliaSize.panelElevation,
            shadowColor = skin.shadowColor,
            modifier = Modifier
                .width(surfaceWidth)
                .heightIn(max = maxHeight)
                .animateContentSize()
                .onGloballyPositioned { panelBounds = it.boundsInWindow() },
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(PanelMetrics.Padding)) {
                CompositionLocalProvider(LocalPanelSurfaceBounds provides panelBounds.takeIf { it.width > 0f }) {
                    if (layout.useRail && !isCover) {
                        // 矮而宽（非分栏）：内容区在左、页签竖轨在右，竖轨贴底。
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                header(false, coverRoom, surfaceWidth)
                                Spacer(Modifier.height(PanelMetrics.BodyGap))
                                PanelBodyDivider()
                                TabBody(selected = selected, maxHeight = bodyRoom, content = content)
                            }
                            Spacer(Modifier.width(PanelMetrics.Padding))
                            PanelTabDock(
                                tabs = tabs,
                                selected = selected,
                                onSelect = onSelect,
                                rail = true,
                            )
                        }
                    } else {
                        header(isCover, coverRoom, surfaceWidth)
                        if (!isCover) {
                            Spacer(Modifier.height(PanelMetrics.BodyGap))
                            PanelBodyDivider()
                            TabBody(selected = selected, maxHeight = bodyRoom, content = content)
                        }
                        Spacer(Modifier.height(PanelMetrics.DockGap))
                        PanelTabDock(
                            tabs = tabs,
                            selected = selected,
                            onSelect = onSelect,
                            rail = false,
                        )
                    }
                }
            }
        }
    }
}

/** 页签内容滚动区：换页签回到顶部；高度受 `bodyRoom` 限制，先滚内容再撑高面板。 */
@Composable
private fun TabBody(
    selected: PanelTab,
    maxHeight: Dp,
    content: @Composable ColumnScope.(PanelTab) -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(selected) { scroll.scrollTo(0) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(scroll)
            .padding(top = PanelMetrics.BodyUnder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content(selected)
        }
    }
}

/** 页签通用标题行（13sp 强调）。 */
@Composable
fun PanelSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = FoliaTheme.colors.textSecondary,
        fontSize = FoliaType.tag,
        modifier = modifier.padding(vertical = FoliaSpacing.xs),
    )
}
