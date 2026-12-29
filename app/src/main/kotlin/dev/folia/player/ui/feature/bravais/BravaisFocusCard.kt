package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaMenuStyle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay

/**
 * 聚焦卡（6×6 块内展开的曲目卡）——对齐 major `BravaisFocusCardBody.tsx`。
 *
 * 布局：
 * - 右上：44dp 收藏到速记簿 / 收藏到歌单（`canCollect` / `canSaveToPlaylist`）+ 44dp ⋯ 菜单；
 * - 左下：大标题（移动 44 / 宽屏 clamp(48, 6vw, 82)，行高 .95、宽 76%）；
 * - 下一行：17sp/650/85% 的歌手 · 专辑 · 时长（可点的歌手 / 专辑带下划线）；
 * - 底部：44dp 动作行（gap 8、margin-top 26）——播放/暂停、正在播放时的「进入」、加入队列。
 *
 * 全部坐标是世界 dp（与 tile 一样位于墙世界层里，统一被相机缩放），点击由 Compose 的
 * clickable 消费，不会漏到下层的手势命中（`LatticeChromeHitTest` 的同一套层级约定）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BravaisFocusCard(
    card: BravaisCardUi,
    current: Boolean,
    isPlaying: Boolean,
    queued: Boolean,
    togglesCurrent: Boolean,
    enterAvailable: Boolean,
    menu: List<BravaisMenuItem>,
    onPlay: () -> Unit,
    onEnter: () -> Unit,
    onEnqueue: () -> Unit,
    onOpenArtist: (Int) -> Unit,
    onOpenAlbum: () -> Unit,
    onCollect: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    liked: Boolean = false,
    likeable: Boolean = false,
    onLike: () -> Unit = {},
    /** 卡片贴近状态栏时，右上角那排额外下移的世界 dp（Stage 按屏幕安全区折算）。 */
    topSafeDp: Float = 0f,
) {
    val colors = FoliaTheme.colors
    val isDark = colors.isDark
    val screenW = LocalConfiguration.current.screenWidthDp
    val compact = screenW < 640
    val titleSize = if (compact) 44f else (screenW * 0.06f).coerceIn(48f, 82f)
    val toggles = current && togglesCurrent
    val playEnabled = !card.unavailable || toggles
    val queuedForShow = queued || current
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        // ---- 右上：快捷按钮 + ⋯ 菜单 ----
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = (18f + topSafeDp).dp, end = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 快捷动作只给可播放的曲目卡（major BravaisTileQuickActions 的 track + !unavailable 门槛）；
            // 能做什么由宿主的 canCollect / canSaveToPlaylist 决定，做不了就不画。
            if (card.canCollect && !card.unavailable) {
                FocusQuickButton(FoliaIcons.EditNote, "收藏到速记簿", isDark, onCollect)
            }
            if (card.canSaveToPlaylist && !card.unavailable) {
                FocusQuickButton(FoliaIcons.Star, "收藏到歌单", isDark, onSaveToPlaylist)
            }
            if (likeable && !card.unavailable) {
                FocusQuickButton(
                    icon = FoliaIcons.Favorite,
                    label = if (liked) "取消喜欢" else "喜欢",
                    isDark = isDark,
                    onClick = onLike,
                    active = liked,
                )
            }
            if (menu.isNotEmpty()) {
                Box {
                    FocusQuickButton(
                        icon = FoliaIcons.MoreHoriz,
                        label = "更多",
                        isDark = isDark,
                        onClick = { menuOpen = !menuOpen },
                        expanded = menuOpen,
                    )
                    FoliaMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        entries = menu.map { entry ->
                            FoliaMenuEntry(
                                id = entry.id,
                                label = entry.label,
                                icon = entry.icon,
                                danger = entry.danger,
                                disabled = entry.disabled,
                                dividerBefore = entry.dividerBefore,
                                onClick = {
                                    menuOpen = false
                                    entry.onClick()
                                },
                            )
                        },
                        style = FoliaMenuStyle.BravaisFocus,
                        anchor = FoliaMenuAnchor.BelowEnd,
                        anchorHeight = 44.dp,
                        minWidth = 180.dp,
                        maxWidth = 260.dp,
                    )
                }
            }
        }

        // ---- 左下：标题 + 链接 + 动作行 ----
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 32.dp, end = 32.dp, bottom = 28.dp),
        ) {
            Text(
                text = card.name,
                color = Color.White,
                fontSize = titleSize.sp,
                lineHeight = (titleSize * 0.95f).sp,
                letterSpacing = (-0.045f * titleSize).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.76f),
            )

            Spacer(Modifier.height(7.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                card.artists.forEachIndexed { index, artist ->
                    if (index > 0) FocusDot(",")
                    if (card.canOpenArtist) {
                        FocusLink(artist, onClick = { onOpenArtist(index) })
                    } else {
                        FocusPlain(artist)
                    }
                }
                if (card.album != null) {
                    if (card.artists.isNotEmpty()) FocusDot("·")
                    if (card.canOpenAlbum) {
                        FocusLink(card.album, onClick = onOpenAlbum)
                    } else {
                        FocusPlain(card.album)
                    }
                }
                if (card.durationText != null) {
                    FocusDot("·")
                    Text(
                        text = card.durationText,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(26.dp))
            // 卡片起步后 140ms 起、240ms 内自下 12px 淡入（WALL_REFLOW_CONTROLS_REVEAL）；降级不播。
            val actionsReduced = BravaisMotion.resolveReducedTransitions(
                LocalReducedMotion.current,
                LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
            )
            val actionsEnter = rememberSeamEntrance(
                durationMs = BravaisMotion.REFLOW_CONTROLS_MS,
                delayMs = BravaisMotion.REFLOW_CONTROLS_DELAY_MS,
                easing = seamEasing(floatArrayOf(0.42f, 0f, 0.58f, 1f)),
                skip = actionsReduced,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .seamSlideIn(
                        actionsEnter,
                        fromY = BravaisMotion.REFLOW_CONTROLS_RISE.dp,
                        reduced = actionsReduced,
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FocusIconButton(
                    icon = if (toggles && isPlaying) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                    label = when {
                        toggles && isPlaying -> "暂停播放"
                        toggles -> "继续播放"
                        else -> "立即播放"
                    },
                    enabled = playEnabled,
                    onClick = onPlay,
                    primary = true,
                )
                if (current && enterAvailable) {
                    FocusIconButton(
                        icon = FoliaIcons.OpenInFull,
                        label = "进入播放",
                        enabled = true,
                        onClick = onEnter,
                        primary = true,
                    )
                }
                FocusTextButton(
                    icon = if (queuedForShow) FoliaIcons.Check else FoliaIcons.Add,
                    label = if (queuedForShow) "已在队列" else "加入队列",
                    enabled = !card.unavailable,
                    onClick = onEnqueue,
                )
            }
        }
    }
}

/** 动作行里的 44dp 图标按钮（`.bravais-chrome-button.is-icon`）：套用 kit 图标按钮，不另画裸控件。 */
@Composable
private fun FocusIconButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    primary: Boolean,
) {
    FoliaIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        enabled = enabled,
        size = 44.dp,
        iconSize = 20.dp,
        tint = Color.White,
        corner = 12.dp,
        minTouchTarget = false,
    )
}

/** 动作行里的文字按钮（`.bravais-chrome-button`：44 高、12 圆角、文字 15/700）：复用缝的 chrome 按钮。 */
@Composable
private fun FocusTextButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    SeamActionButton(
        text = label,
        onClick = onClick,
        icon = icon,
        enabled = enabled,
        color = Color.White,
        height = 44.dp,
        fontSize = 15.sp,
        iconSize = 18.dp,
    )
}

/** 右上角 44dp 快捷格：静止时黑 38% 底（日光白 78%），图标 18dp。 */
@Composable
private fun FocusQuickButton(
    icon: ImageVector,
    label: String,
    isDark: Boolean,
    onClick: () -> Unit,
    expanded: Boolean = false,
    active: Boolean = false,
) {
    val accent = FoliaTheme.colors.accent
    // 聚焦卡右上角：44dp 方格、圆角 12、深色玻璃 / 日光近白底（major `.bravais-chrome-button` 的
    // 图标变体）——用 kit 的 FoliaIconButton 承载，不另画裸控件。
    FoliaIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        size = 44.dp,
        iconSize = 18.dp,
        tint = if (active) accent else if (isDark) Color.White else Color.Black,
        container = if (isDark) {
            Color.Black.copy(alpha = if (expanded) 0.55f else 0.38f)
        } else {
            Color.White.copy(alpha = if (expanded) 0.92f else 0.78f)
        },
        corner = 12.dp,
        minTouchTarget = false,
    )
}

@Composable
private fun FocusLink(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        textDecoration = TextDecoration.Underline,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.foliaClickable(onClick = onClick),
    )
}

@Composable
private fun FocusPlain(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun FocusDot(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.alpha(0.85f),
    )
}
