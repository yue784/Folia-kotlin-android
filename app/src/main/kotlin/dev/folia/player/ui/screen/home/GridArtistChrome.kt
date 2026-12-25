package dev.folia.player.ui.screen.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaBreakpoint
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 歌手页的顶部叠层（对应 major `ArtistGridView.tsx` 的 Header Area / Title display /
 * `ArtistHeaderPillButton.tsx`）：
 *
 * - 左上：返回圆钮 + 「热门歌曲加入队列」「全部歌曲」两颗胶囊（窄屏只剩图标，宽屏带字）；
 * - 正中：标题胶囊（歌手名 + 信息面板开合箭头 + 「歌手」副标题），点按开合左切信息面板，
 *   长按开命令面板（触摸端的 Ctrl+K 入口）；
 * - 右上：读取失败时的「重试」胶囊（没有真实错误/重载能力时不画）。
 *
 * 手机竖屏放不下「左侧按钮排 + 居中标题」同一行（major 桌面稿在窄屏会互相压住），
 * 因此三段式：宽屏（≥ 960dp）标题与按钮同行居中；平板/横屏（600–959dp）按钮带字、标题
 * 落到第二行；竖屏（< 600dp）按钮只剩图标、标题落到第二行。按钮仍走 kit 的
 * [FoliaCircleIconButton] / [FoliaPillButton]（触控热区 ≥ 44dp），不自己画按钮。
 */
@Composable
internal fun GridArtistHeader(
    artistName: String,
    wide: Boolean,
    expandedPills: Boolean,
    showInfo: Boolean,
    onBack: () -> Unit,
    onToggleInfo: () -> Unit,
    onEnqueueTop: (() -> Unit)?,
    enqueueEnabled: Boolean,
    onOpenAllSongs: (() -> Unit)?,
    allSongsEnabled: Boolean,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** 标题长按 = 打开命令面板（触摸端没有 Ctrl+K，与集合/目录/首页同一入口）；null = 不接。 */
    onOpenCommands: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    // major `closeBtnBg`：亮 `bg-black/5` / 暗 `bg-black/20`；这里沿用网格 Chrome 的同一套淡底。
    val buttonBackground = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    // major 标题底是 `color-mix(bg 20%, transparent)` + backdrop-blur-md；Compose 没有背景模糊，
    // 用略实一点的半透明底保证在模糊封面上仍能读清。
    val titleBackground = colors.background.copy(alpha = if (colors.isDark) 0.42f else 0.30f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaCircleIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = onBack,
                size = 40.dp,
                iconSize = 20.dp,
                tint = colors.primary,
                container = buttonBackground,
            )
            if (onEnqueueTop != null) {
                Spacer(Modifier.width(8.dp))
                FoliaPillButton(
                    text = if (expandedPills) "热门歌曲加入队列" else null,
                    icon = FoliaIcons.PlaylistAdd,
                    kind = FoliaPillKind.Glass,
                    enabled = enqueueEnabled,
                    contentDescription = "热门歌曲加入队列",
                    onClick = onEnqueueTop,
                )
            }
            if (onOpenAllSongs != null) {
                Spacer(Modifier.width(8.dp))
                FoliaPillButton(
                    text = if (expandedPills) "全部歌曲" else null,
                    icon = FoliaIcons.QueueMusic,
                    kind = FoliaPillKind.Glass,
                    enabled = allSongsEnabled,
                    contentDescription = "全部歌曲",
                    onClick = onOpenAllSongs,
                )
            }
            Spacer(Modifier.weight(1f))
            if (onRetry != null) {
                FoliaPillButton(
                    text = "重试",
                    icon = FoliaIcons.Refresh,
                    kind = FoliaPillKind.Glass,
                    compact = true,
                    contentDescription = "重新加载",
                    onClick = onRetry,
                )
            }
        }

        // 宽屏与按钮同行居中；其余档位落在操作行下方（避免与左上按钮排/右上重试相压）。
        ArtistTitleCapsule(
            artistName = artistName,
            panelOpen = showInfo,
            onToggle = onToggleInfo,
            onLongClick = onOpenCommands,
            // 同排档给左侧两胶囊（含「热门歌曲加入队列」8 字）留出宽度，标题名最多 160dp；
            // 第二行档位整行都是标题的，可到 240dp。
            textMaxWidth = if (wide) 160.dp else 240.dp,
            background = titleBackground,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (wide) 4.dp else 52.dp,
                ),
        )
    }
}

/** 居中标题胶囊（对应 major 的 `grid-title`：歌手名 + 开合箭头 + 「歌手」；长按开命令面板）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistTitleCapsule(
    artistName: String,
    panelOpen: Boolean,
    onToggle: () -> Unit,
    onLongClick: (() -> Unit)?,
    textMaxWidth: Dp,
    background: Color,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val titleInteraction = remember { MutableInteractionSource() }
    // 单击开合信息面板、长按开命令面板（与 `HexGridChrome` 的标题手势同一套，互不抢）。
    val tapModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = titleInteraction,
            indication = null,
            onClick = onToggle,
            onLongClick = onLongClick,
        )
    } else {
        Modifier.foliaTap(onClick = onToggle)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .then(tapModifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = artistName,
                color = colors.primary,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = textMaxWidth),
            )
            Icon(
                imageVector = if (panelOpen) FoliaIcons.KeyboardArrowUp else FoliaIcons.KeyboardArrowDown,
                contentDescription = if (panelOpen) "收起信息面板" else "展开信息面板",
                tint = colors.primary.copy(alpha = 0.5f),
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(18.dp),
            )
        }
        Text(
            text = "歌手",
            color = colors.primary.copy(alpha = 0.5f),
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** 歌手页顶部档位：宽屏（标题同行）、平板/横屏（按钮带字）、竖屏（按钮纯图标）。 */
internal data class GridArtistHeaderTier(
    val wide: Boolean,
    val expandedPills: Boolean,
    /** 信息面板的顶部内边距：第二行标题时给标题让位。 */
    val infoPanelTop: Dp,
)

/** 按视口宽度选档（对应 [GridArtistHeader] 的三段式，也供信息面板避让标题）。 */
internal fun resolveGridArtistHeaderTier(viewportWidthDp: Float): GridArtistHeaderTier {
    // 同排档要容得下「返回 + 两胶囊（含长文案）+ 标题」：960dp 起才把标题放回第一行。
    val wide = viewportWidthDp >= 960f
    return GridArtistHeaderTier(
        wide = wide,
        expandedPills = viewportWidthDp >= FoliaBreakpoint.mediumMinDp,
        // 标题胶囊约 60dp 高：同行档从 72dp 起；第二行标题从 120dp 起。
        infoPanelTop = if (wide) 72.dp else 120.dp,
    )
}
