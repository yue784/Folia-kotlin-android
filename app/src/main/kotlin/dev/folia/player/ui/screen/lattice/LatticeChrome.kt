package dev.folia.player.ui.screen.lattice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.scratchpad.ScratchpadStrings
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.FoliaProgressEdge
import dev.folia.player.ui.player.CapsuleSlotActions
import dev.folia.player.ui.player.resolveCapsuleSlot
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlin.math.max

/** 返回按钮（与正常墙面同一个 40dp 圆形玻璃钮、同一套 kit 交互与配色）。 */
@Composable
fun LatticeBackButton(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    FoliaIconButton(
        icon = FoliaIcons.ChevronLeft,
        contentDescription = "返回",
        onClick = onBack,
        modifier = modifier,
        size = 40.dp,
        iconSize = 20.dp,
        tint = colors.primary.copy(alpha = 0.88f),
        container = if (colors.isDark) {
            Color.White.copy(alpha = 0.08f)
        } else {
            Color.Black.copy(alpha = 0.05f)
        },
        circular = true,
        minTouchTarget = false,
    )
}

/** 控制条里的小图标按钮（44px 方格、透明底、hover 才浮出底；数值照 `LatticeChrome.css`）。 */
@Composable
private fun ChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    corner: Dp = 12.dp,
    restAlpha: Float = 0.65f,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ink = FoliaTheme.colors.primary
    val shape = RoundedCornerShape(corner)
    val bg = if (enabled && (active || hovered)) ink.copy(alpha = 0.16f) else Color.Transparent
    val border = if (enabled && hovered) ink.copy(alpha = 0.26f) else Color.Transparent
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .alpha(if (enabled) if (active || hovered) 1f else restAlpha else 0.25f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = ink,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * 展开卡的控制条（对齐 major `LatticePlaybackControls` + `LatticeChrome.css`）：
 * 一行 transport（播放键 · 内联展开的附加槽 · 时间 · 打开播放器），下面一条 2px 方角进度条。
 * 附加槽沿横向擦出（0fr → 1fr），不额外占一行；时间在展开前淡出。
 */
@Composable
fun LatticePlaybackControls(
    tile: LatticeTileUi,
    snapshot: PlaybackSnapshot,
    isCurrent: Boolean,
    revealed: Boolean,
    currentTimeMs: Long,
    favoriteIds: Set<String>,
    settings: Map<String, String>,
    isFm: Boolean,
    slotActions: CapsuleSlotActions,
    onPlay: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    radio: Boolean = false,
    cardWidthDp: Float = 0f,
    /** 当前窗口 / 墙面的视口宽度（dp），用于 `@media (max-width: 640px)` 断点；不再读设备配置。 */
    viewportWidthDp: Float = 0f,
    onOpenPlayer: () -> Unit = {},
    chorusFraction: Float? = null,
) {
    val ink = FoliaTheme.colors.primary
    val canControl = isCurrent && snapshot.currentTrack != null
    val isPlaying = canControl && snapshot.status == PlaybackStatus.PLAYING
    val duration = if (canControl) {
        snapshot.durationMs.takeIf { it > 0 } ?: tile.durationMs
    } else {
        tile.durationMs
    }
    val position = if (canControl) currentTimeMs.coerceIn(0L, max(1L, duration)) else 0L

    val primaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_PRIMARY],
        PlayerControlSlotAction.DEFAULT_PRIMARY,
    )
    val secondaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_SECONDARY],
        PlayerControlSlotAction.DEFAULT_SECONDARY,
    )
    val liked = currentTrackLiked(snapshot, favoriteIds)
    fun slotUi(action: PlayerControlSlotAction): ControlSlotBinding {
        val ui = resolveCapsuleSlot(action, snapshot, liked, slotActions)
        return ControlSlotBinding(action, ui.icon, ui.enabled, ui.active, ui.onClick)
    }
    // 私人 FM 里打乱与队列没有意义，不画（LatticeExtraControls.FM_IDLE_SLOTS）。
    val slots = listOf(primaryAction, secondaryAction)
        .filterNot { isFm && (it == PlayerControlSlotAction.SHUFFLE || it == PlayerControlSlotAction.QUEUE) }
        .map { slotUi(it) }
    val prev = slotUi(PlayerControlSlotAction.PREV)
    val next = slotUi(PlayerControlSlotAction.NEXT)

    // CSS：@container lattice-radio-card (max-width: 520px)（只看卡宽）与
    // @media (max-width: 640px)（只看窗口宽，RadioWall.css 覆盖 poster 的移动端放大）。
    val compactRadio = radio && cardWidthDp in 0.001f..520f
    val mobileScreen = viewportWidthDp > 0f && viewportWidthDp <= 640f
    val mobilePoster = !radio && mobileScreen
    val radioMobile = radio && mobileScreen
    val widthMax = if (mobilePoster) 640.dp else 480.dp
    val columnGap = if (mobilePoster) 16.dp else 10.dp
    val buttonSize = when {
        radioMobile -> 38.dp
        compactRadio -> 36.dp
        mobilePoster -> 86.dp
        else -> 44.dp
    }
    val iconSize = when {
        mobilePoster -> 30.dp
        radio -> 18.dp
        else -> 20.dp
    }
    val corner = when {
        mobilePoster -> 20.dp
        radio -> 10.dp
        else -> 12.dp
    }
    val actionsGap = when {
        radioMobile || compactRadio -> 2.dp
        mobilePoster -> 4.dp
        else -> 8.dp
    }
    val transportGap = when {
        mobilePoster -> 4.dp
        radioMobile || compactRadio -> 4.dp
        else -> 8.dp
    }
    val transportMinHeight = when {
        mobilePoster -> 86.dp
        radioMobile -> 38.dp
        compactRadio -> 36.dp
        else -> 44.dp
    }
    val progressMarginEnd = when {
        radioMobile -> 10.dp
        mobilePoster -> 28.dp
        else -> 12.dp
    }
    val progressHitHeight = when {
        mobilePoster -> 86.dp
        radioMobile -> 32.dp
        else -> 36.dp
    }
    val timeFontSize = when {
        mobilePoster -> 20.sp
        radioMobile -> 11.sp
        else -> 12.sp
    }
    val showTime = !compactRadio
    val timeAlpha by animateFloatAsState(
        targetValue = if (revealed) 0.6f else 0f,
        animationSpec = tween(180),
        label = "lattice-chrome-time",
    )
    val timeText = "${formatTime(position)} / ${formatTime(duration)}"

    Column(
        modifier = modifier
            .widthIn(max = widthMax)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(columnGap),
    ) {
        // transport：播放键 · 内联擦出的附加槽 · 时间 · 打开播放器
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = transportMinHeight)
                // LatticeChrome.css：transport 在 z-index 1（列在进度条悬出的命中区之上，按钮优先收到点击）。
                .zIndex(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(transportGap),
        ) {
            ChromeIconButton(
                icon = if (isPlaying) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                onClick = { if (canControl) onTogglePlayback() else onPlay() },
                enabled = true,
                buttonSize = buttonSize,
                iconSize = iconSize,
                corner = corner,
                restAlpha = 1f,
            )
            // 附加槽位（major `.lattice-chrome-details`）：0fr ↔ 1fr 横向擦开，随展开态淡入。
            AnimatedVisibility(
                visible = revealed,
                enter = expandHorizontally(
                    animationSpec = tween(180),
                    expandFrom = Alignment.Start,
                    clip = true,
                ) + fadeIn(tween(150)),
                exit = shrinkHorizontally(
                    animationSpec = tween(180),
                    shrinkTowards = Alignment.Start,
                    clip = true,
                ) + fadeOut(tween(120)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(actionsGap),
                ) {
                    ChromeIconButton(
                        prev.icon, "上一首", prev.onClick,
                        enabled = canControl && prev.enabled,
                        active = prev.active,
                        buttonSize = buttonSize, iconSize = iconSize, corner = corner,
                    )
                    slots.forEach { s ->
                        ChromeIconButton(
                            s.icon, s.action.label, s.onClick,
                            enabled = canControl && s.enabled,
                            active = s.active,
                            buttonSize = buttonSize, iconSize = iconSize, corner = corner,
                        )
                    }
                    ChromeIconButton(
                        next.icon, "下一首", next.onClick,
                        enabled = canControl && next.enabled,
                        active = next.active,
                        buttonSize = buttonSize, iconSize = iconSize, corner = corner,
                    )
                }
            }
            if (showTime) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = timeText,
                    color = ink.copy(alpha = timeAlpha),
                    fontSize = timeFontSize,
                    style = androidx.compose.ui.text.TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            ChromeIconButton(
                icon = FoliaIcons.OpenPlayer,
                contentDescription = "打开播放器",
                onClick = onOpenPlayer,
                enabled = true,
                buttonSize = buttonSize,
                iconSize = iconSize,
                corner = corner,
            )
        }
        // 进度条：复用全应用同一条 FoliaProgressBar（方角 / 2px 轨道 / 自定义命中区 / 禁用 0.6）。
        FoliaProgressBar(
            progress = if (duration > 0) position.toFloat() / duration else 0f,
            onSeekFraction = { fraction -> onSeek((fraction * duration).toLong()) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = progressMarginEnd),
            enabled = canControl,
            showTimes = false,
            showThumb = false,
            trackColor = ink,
            fillColor = ink,
            trackOpacity = 0.20f,
            fillOpacity = 1f,
            disabledOpacity = 0.60f,
            edgeStyle = FoliaProgressEdge.Square,
            hitHeightOverride = progressHitHeight,
            overhangHitArea = true,
            chorusFraction = if (canControl) chorusFraction else null,
        )
    }
}

private data class ControlSlotBinding(
    val action: PlayerControlSlotAction,
    val icon: ImageVector,
    val enabled: Boolean,
    val active: Boolean,
    val onClick: () -> Unit,
)

private fun currentTrackLiked(snapshot: PlaybackSnapshot, favoriteIds: Set<String>): Boolean =
    snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true

/** 海报右上角快速动作（速记簿、收藏到歌单），对齐 major `LatticeQuickActions`。 */
@Composable
fun LatticeQuickActions(
    tile: LatticeTileUi,
    expanded: Boolean,
    widthDp: Float,
    modifier: Modifier = Modifier,
) {
    if (widthDp < 120f) return
    val host = LocalScratchpadHost.current
    val size = if (expanded) 40.dp else 30.dp
    val iconSize = if (expanded) 18.dp else 15.dp
    val ink = FoliaTheme.colors.primary
    val shade = if (FoliaTheme.colors.isDark) Color.Black else Color.White
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (expanded) 6.dp else 4.dp),
    ) {
        QuickActionButton(
            icon = FoliaIcons.EditNote,
            label = "记到速记簿",
            size = size,
            iconSize = iconSize,
            ink = ink,
            shade = shade,
            onClick = {
                // 队列海报收进速记簿，来源记「播放队列」（LatticeQuickActions.tsx）。
                host?.collect(listOf(tile.track), ScratchpadStrings.originQueue)
            },
        )
        QuickActionButton(
            icon = FoliaIcons.Star,
            label = "收藏到歌单",
            size = size,
            iconSize = iconSize,
            ink = ink,
            shade = shade,
            onClick = {
                host?.playlistAddTarget = PlaylistAddTarget.Local(tile.track)
            },
        )
    }
}

@Composable
private fun QuickActionButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    ink: Color,
    shade: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier = Modifier
            .size(size)
            .background(shade.copy(alpha = if (hovered) 0.82f else 0.62f))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(iconSize))
    }
}
