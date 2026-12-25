package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 标题胶囊的排版档位（D15 去重：集合/目录 Chrome 与歌手页头原先各写一份，差异保留为两个预设）。
 *
 * 两处的结构、手势、底色/圆角/内边距完全一致（见 [GridTitleCapsule]），只有标题行高/字距、
 * 开合箭头的尺寸/间距/透明度与副标题行高/截断规则不同。默认值与集合/目录 Chrome 的
 * `GridChrome.ChromeTitle` 一致；[Artist] 与歌手页头的 `GridArtistChrome.ArtistTitleCapsule` 一致，
 * 保证抽共享组件后视觉结果不变。
 *
 * 放在 `feature/hexgrid/view`：网格 Chrome 与歌手页头（screen 层）都用它，依赖方向保持
 * screen → feature，避免 feature 反过来依赖 screen。
 */
internal data class GridTitleCapsuleStyle(
    /** 标题行高；`TextUnit.Unspecified` = 沿用字体默认（集合/目录原值）。 */
    val titleLineHeight: TextUnit = TextUnit.Unspecified,
    /** 标题字距；集合/目录原值 -0.45sp，歌手页头不设。 */
    val titleLetterSpacing: TextUnit = (-0.45).sp,
    /** 开合箭头图标尺寸；集合/目录 14dp，歌手 18dp。 */
    val arrowSize: Dp = 14.dp,
    /** 标题与箭头的间距；集合/目录 6dp，歌手 4dp。 */
    val arrowSpacing: Dp = 6.dp,
    /** 箭头透明度；集合/目录 0.6，歌手 0.5。 */
    val arrowTintAlpha: Float = 0.6f,
    /** 副标题行高；集合/目录 19sp，歌手不设。 */
    val subtitleLineHeight: TextUnit = 19.sp,
    /** 副标题最多行数；集合/目录 2 行，歌手不截断（「歌手」只有两字）。 */
    val subtitleMaxLines: Int = 2,
    /** 副标题溢出省略还是裁切；集合/目录省略，歌手不设。 */
    val subtitleEllipsis: Boolean = true,
) {
    companion object {
        /** 集合 / 目录 Chrome 标题胶囊（`GridChrome.ChromeTitle` 原样）。 */
        val Chrome = GridTitleCapsuleStyle()

        /** 歌手页头标题胶囊（`GridArtistChrome.ArtistTitleCapsule` 原样）。 */
        val Artist = GridTitleCapsuleStyle(
            titleLineHeight = 24.sp,
            titleLetterSpacing = TextUnit.Unspecified,
            arrowSize = 18.dp,
            arrowSpacing = 4.dp,
            arrowTintAlpha = 0.5f,
            subtitleLineHeight = TextUnit.Unspecified,
            subtitleMaxLines = Int.MAX_VALUE,
            subtitleEllipsis = false,
        )
    }
}

/**
 * 居中的标题胶囊（D15 去重）：标题 + 开合箭头 + 副标题同在一个 `rounded-2xl` 胶囊里。
 *
 * - 集合 / 目录 Chrome（`HexGridChrome`）：宽度由父约束决定（窄屏三段 Row 的 `weight(1f)` /
 *   宽屏绝对居中避让带），[titleMaxWidth] 为 null 时按「胶囊内宽 - 左右 20dp - 箭头」算标题上限，
 *   副标题上限是「胶囊内宽」；调用方只传自己的底色策略（65% 底）。
 * - 歌手页头（`GridArtistHeader`）：标题用显式 160/240dp 上限（与左侧按钮排让位），副标题为「歌手」，
 *   调用方传 [GridTitleCapsuleStyle.Artist] 与自己的半透明底；三段式页头的位置由调用方 modifier 决定。
 *
 * 手势保持两处原语义：有 [onLongClick] 时单击/长按走无涟漪 `combinedClickable`；否则有 [onClick] 时
 * 用 `foliaTap`；两者都没有时只是静态展示。开合箭头只在 [onClick] 非空时显示（集合/目录原行为），
 * 箭头的展开/收起文案与图标沿用原实现。
 */
@Composable
internal fun GridTitleCapsule(
    title: String,
    subtitle: String,
    panelOpen: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    background: Color,
    modifier: Modifier = Modifier,
    style: GridTitleCapsuleStyle = GridTitleCapsuleStyle.Chrome,
    titleMaxWidth: Dp? = null,
) {
    val colors = FoliaTheme.colors
    val pillShape = RoundedCornerShape(16.dp)
    val titleInteraction = remember { MutableInteractionSource() }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        // 胶囊内左右各 20dp（px-5）；标题文字再让出开合指示（集合 14 + 6 = 20dp，与原实现一致）。
        val innerMax = (maxWidth - 40.dp).coerceAtLeast(0.dp)
        val titleTextMax = titleMaxWidth
            ?: (innerMax - (style.arrowSize + style.arrowSpacing)).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier
                .clip(pillShape)
                .background(background)
                .then(
                    when {
                        onLongClick != null -> Modifier
                            .clip(pillShape)
                            .titleCombinedClick(titleInteraction, onClick, onLongClick)
                        onClick != null -> Modifier.foliaTap(onClick = onClick)
                        else -> Modifier
                    },
                )
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = colors.primary,
                    fontSize = FoliaHexGrid.chromeTitleSize,
                    lineHeight = style.titleLineHeight,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = style.titleLetterSpacing,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = titleTextMax),
                )
                if (onClick != null) {
                    Icon(
                        imageVector = if (panelOpen) {
                            FoliaIcons.KeyboardArrowUp
                        } else {
                            FoliaIcons.KeyboardArrowDown
                        },
                        contentDescription = if (panelOpen) "收起信息面板" else "展开信息面板",
                        tint = colors.primary.copy(alpha = style.arrowTintAlpha),
                        modifier = Modifier
                            .padding(start = style.arrowSpacing)
                            .size(style.arrowSize),
                    )
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    color = colors.primary.copy(alpha = FoliaHexGrid.chromeSubtitleAlpha),
                    fontSize = FoliaHexGrid.chromeSubtitleSize,
                    lineHeight = style.subtitleLineHeight,
                    maxLines = style.subtitleMaxLines,
                    overflow = if (style.subtitleEllipsis) {
                        TextOverflow.Ellipsis
                    } else {
                        TextOverflow.Clip
                    },
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .widthIn(max = innerMax),
                )
            }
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
