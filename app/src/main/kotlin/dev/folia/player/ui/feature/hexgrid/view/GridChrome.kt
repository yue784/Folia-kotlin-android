package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaBreakpoint
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 网格墙顶部 Chrome（契约 10 号 §9.1/§9.2）：
 * 返回键（左，40px 圆钮）· 中间标题（z-70）· 右上胶囊槽位（本地形态放「播放全部」）。
 * 绝对定位语义由 Box + align 表达；背景按亮暗分支（isDaylight ? 黑 5% : 白 8%）。
 */
@Composable
fun HexGridChrome(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    /**
     * 标题胶囊点击（GridView.tsx:1692-1694：只有存在 Cut-in 面板时才可点，点了开合面板）。
     * null = 标题不可点（首页墙面等）。
     */
    onTitleClick: (() -> Unit)? = null,
    /** 面板是否展开：标题右侧显示上/下箭头（GridPanelToggleIndicator）。 */
    titlePanelOpen: Boolean = false,
    /**
     * 标题长按 = 打开命令面板。触摸端没有 Ctrl+K，集合页的命令入口就放在标题上
     * （与首页标题长按同一个手势）；单击仍是信息面板开合，两个动作不抢。
     */
    onTitleLongClick: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    // §9.2：返回键底 isDaylight ? rgba(0,0,0,0.05) : rgba(255,255,255,0.08)。
    val buttonBackground = if (colors.isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.05f)
    }
    // 标题/胶囊底：color-mix(in srgb, var(--bg-color) 65%, transparent)。
    val pillBackground = colors.background.copy(alpha = FoliaHexGrid.chromeSurfaceAlpha)
    val pillShape = RoundedCornerShape(percent = 50)
    // 长按入口不要点击涟漪（会闪一圈水波）。
    val titleInteraction = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // 横屏挖孔：标题与两端按钮让出左右挖孔安全区（竖屏 / 无挖孔为 0）。
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = FoliaHexGrid.chromeInsetX, vertical = FoliaHexGrid.chromeInsetY),
    ) {
        // 手机档（<600dp）：标题是绝对居中的，右上「歌手 + 播放全部」一挤就会压字。
        // 改成三段式 Row：返回 / 标题（吃掉剩余宽度并省略）/ 右上胶囊。
        if (maxWidth < FoliaBreakpoint.mediumMinDp.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeBackButton(background = buttonBackground, onBack = onBack)
                ChromeTitle(
                    title = title,
                    subtitle = subtitle,
                    onTitleClick = onTitleClick,
                    onTitleLongClick = onTitleLongClick,
                    titlePanelOpen = titlePanelOpen,
                    pillBackground = pillBackground,
                    pillShape = pillShape,
                    interaction = titleInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = FoliaSpacing.xs),
                )
                trailing?.invoke()
            }
            return@BoxWithConstraints
        }

        // 返回键：left-6 top-5，w-10 h-10 圆。
        Box(
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            ChromeBackButton(background = buttonBackground, onBack = onBack)
        }

        ChromeTitle(
            title = title,
            subtitle = subtitle,
            onTitleClick = onTitleClick,
            onTitleLongClick = onTitleLongClick,
            titlePanelOpen = titlePanelOpen,
            pillBackground = pillBackground,
            pillShape = pillShape,
            interaction = titleInteraction,
            modifier = Modifier.align(Alignment.Center),
        )

        // 右上胶囊槽位：right-6 top-5。
        Box(
            modifier = Modifier.align(Alignment.CenterEnd),
            contentAlignment = Alignment.Center,
        ) {
            trailing?.invoke()
        }
    }
}

/** 返回圆钮（40dp，圆底）。 */
@Composable
private fun ChromeBackButton(background: Color, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .size(FoliaHexGrid.chromeButton)
            .clip(CircleShape)
            .background(background)
            .foliaClickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = FoliaIcons.ArrowBack,
            contentDescription = "返回",
            tint = FoliaTheme.colors.primary,
            modifier = Modifier.size(FoliaSpacing.lg),
        )
    }
}

/** 中央标题 + 副标题（标题胶囊底；存在信息面板时带上下箭头）。 */
@Composable
private fun ChromeTitle(
    title: String,
    subtitle: String,
    onTitleClick: (() -> Unit)?,
    onTitleLongClick: (() -> Unit)?,
    titlePanelOpen: Boolean,
    pillBackground: Color,
    pillShape: androidx.compose.ui.graphics.Shape,
    interaction: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier.then(
            when {
                onTitleLongClick != null -> Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .titleCombinedClick(interaction, onTitleClick, onTitleLongClick)

                onTitleClick != null -> Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .foliaTap(onClick = onTitleClick)

                else -> Modifier
            },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = FoliaHexGrid.chromeTitleSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(pillShape)
                    .background(pillBackground)
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
            )
            if (onTitleClick != null) {
                Icon(
                    imageVector = if (titlePanelOpen) FoliaIcons.KeyboardArrowUp else FoliaIcons.KeyboardArrowDown,
                    contentDescription = if (titlePanelOpen) "收起信息面板" else "展开信息面板",
                    tint = colors.primary.copy(alpha = 0.5f),
                    modifier = Modifier
                        .padding(start = FoliaSpacing.xs)
                        .size(18.dp),
                )
            }
        }
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                color = colors.primary.copy(alpha = FoliaHexGrid.chromeSubtitleAlpha),
                fontSize = FoliaHexGrid.chromeSubtitleSize,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = FoliaSpacing.xs)
                    .clip(pillShape)
                    .background(pillBackground)
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
            )
        }
    }
}

/** 标题手势：单击开合信息面板，长按开命令面板；不带涟漪。 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.titleCombinedClick(
    interactionSource: MutableInteractionSource,
    onClick: (() -> Unit)?,
    onLongClick: () -> Unit,
): Modifier = combinedClickable(
    interactionSource = interactionSource,
    indication = null,
    onClick = { onClick?.invoke() },
    onLongClick = onLongClick,
)
