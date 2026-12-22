package dev.folia.player.ui.feature.capsule

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.domain.playerpanel.CapsuleForm
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.CapsuleMachinery
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelSkins
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.player.ControlSlotUi
import dev.folia.player.ui.player.PlayerControlSlotSide
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime

/**
 * 底部播放胶囊三形态（契约 20 号 §三 / 17 号 §1，结构对齐 major
 * `FloatingPlayerControls.tsx` + `floating-player/compact/CompactCapsuleViews.tsx`）：
 *
 * - 收起：56dp 一行（封面 + 歌名·歌手 + 3px 进度线 + 播放键 + 右端挂件位）；
 * - 展开：向上长出标题行（两侧切歌箭头）和进度行（时间 + 进度条），最下一行保持收起样；
 * - 快捷：再向上长出 53dp 快捷行（两个槽位 + 分隔线 + 命令面板）。
 *
 * 外壳高度补间，内部内容固定完整高度并底对齐，切换时只动外层高度、最下一行离底边恒定；
 * 展开内容比裁切晚 40ms 淡入并上浮 8dp；收起时内容先淡出再裁切。支持垂直拖拽改基线。
 */
@Composable
fun PlayerCapsule(
    form: CapsuleForm,
    track: Track?,
    snapshot: PlaybackSnapshot,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onTapForm: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onOpenPanel: () -> Unit,
    /** 快捷行最右的命令入口（sonnet `open-command-palette` 按钮）。 */
    onOpenCommands: () -> Unit = {},
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    initialOffsetDp: Float = 0f,
    onOffsetSettled: (Float) -> Unit = {},
    /** 主 / 副槽位（契约 20 号 §4.1）。null = 旧的四键快捷行。 */
    primarySlot: ControlSlotUi? = null,
    secondarySlot: ControlSlotUi? = null,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit = {},
    /** `hide_player_progress_bar`：收起态 3dp 细线与展开态进度行一起隐藏。 */
    hideProgress: Boolean = false,
    /** `hide_player_right_panel_button`：收起态右端的挂件按钮。 */
    hidePanelButton: Boolean = false,
    /** `always_show_track_switch_buttons`：没有上/下一首时也保持可用外观（仍按队列实际判断点击）。 */
    alwaysShowSwitchButtons: Boolean = false,
    /**
     * 实时播放进度。传入时 [snapshot] 可以只是结构快照（positionMs 清零），进度条只在这里
     * 读取并在绘制阶段生效，不推动整页或胶囊重组；测试 / 预览不传时仍读 snapshot.positionMs。
     */
    positionState: State<Long>? = null,
    /**
     * 紧凑档面板圆钮挂在胶囊右端（sonnet `CompactCapsuleViews` 的 `hasCompanion`）：
     * 最下一行在播放键右侧加分隔线 + 40dp 占位槽，避免圆钮压住播放 / 暂停按钮。
     */
    reserveCompanion: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)
    // 胶囊是浅玻璃（bg-black/40 / bg-white/60），与面板厚玻璃分档。
    val capsuleFill = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }

    val expanded = CapsuleGeometry.expandedHeight(HEADER_ROW.value, PROGRESS_ROW.value)
    val fullHeight = CapsuleGeometry.contentHeight(form, expanded)

    // 时长取决于「从哪来 → 到哪去」，所以记得上一形态。
    var lastForm by remember { mutableStateOf(form) }
    val from = lastForm
    LaunchedEffect(form) { lastForm = form }

    val toRest = form == CapsuleForm.REST
    val duration = if (reducedMotion) 0 else CapsuleMachinery.durationMs(from, form)
    val heightDelay = if (toRest && !reducedMotion) CapsuleGeometry.CONCEAL_MS else 0

    val animatedHeight by animateDpAsState(
        targetValue = fullHeight.dp,
        animationSpec = tween(durationMillis = duration, delayMillis = heightDelay, easing = FoliaEase.out),
        label = "capsuleHeight",
    )

    val reveal = if (toRest) 0f else 1f
    val revealAlpha by animateFloatAsState(
        targetValue = reveal,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else CapsuleGeometry.REVEAL_MS,
            delayMillis = if (reducedMotion) 0 else CapsuleGeometry.REVEAL_DELAY_MS,
            easing = FoliaEase.out,
        ),
        label = "capsuleRevealAlpha",
    )
    val revealRise by animateDpAsState(
        targetValue = if (toRest) CapsuleGeometry.REVEAL_RISE.dp else 0.dp,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else CapsuleGeometry.REVEAL_MS,
            delayMillis = if (reducedMotion) 0 else CapsuleGeometry.REVEAL_DELAY_MS,
            easing = FoliaEase.out,
        ),
        label = "capsuleRevealRise",
    )

    var positioning by remember { mutableStateOf(false) }
    var dragShift by remember { mutableFloatStateOf(initialOffsetDp) }
    val controlsEnabled = !positioning

    Box(
        modifier = modifier
            .offset(y = (-dragShift).dp)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { positioning = true },
                    onDragEnd = {
                        positioning = false
                        onOffsetSettled(dragShift)
                    },
                    onDragCancel = { positioning = false },
                ) { change, dragAmount ->
                    dragShift = (dragShift - dragAmount).coerceIn(
                        FoliaSize.capsuleDragMin,
                        FoliaSize.capsuleDragMax,
                    )
                    change.consume()
                }
            },
    ) {
        // 外层：高度补间 + 裁切（不重排内部）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(animatedHeight)
                .shadow(
                    elevation = FoliaSize.panelElevation - FoliaSpacing.sm,
                    shape = RoundedCornerShape(CapsuleGeometry.RADIUS.dp),
                    ambientColor = Color.Black.copy(alpha = 0.25f),
                    spotColor = Color.Black.copy(alpha = 0.25f),
                )
                .clip(RoundedCornerShape(CapsuleGeometry.RADIUS.dp))
                .background(capsuleFill)
                .border(FoliaSize.panelLine, skin.edge, RoundedCornerShape(CapsuleGeometry.RADIUS.dp)),
        ) {
            // 内部：固定完整高度，底对齐
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fullHeight.dp)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = FoliaSpacing.sm),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (CapsuleMachinery.showsQuick(form)) {
                    QuickActionsRow(
                        enabled = controlsEnabled,
                        primarySlot = primarySlot,
                        secondarySlot = secondarySlot,
                        onSlotLongPress = onSlotLongPress,
                        onShuffle = onShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onOpenCommands = onOpenCommands,
                    )
                }

                if (fullHeight > CapsuleGeometry.REST_HEIGHT) {
                    TitleRow(
                        title = track?.title ?: "未在播放",
                        alpha = revealAlpha,
                        rise = revealRise,
                        enabled = controlsEnabled,
                        hasPrevious = snapshot.hasPrevious || alwaysShowSwitchButtons,
                        hasNext = snapshot.hasNext || alwaysShowSwitchButtons,
                        onPrevious = onPrevious,
                        onNext = onNext,
                    )
                    if (!hideProgress) {
                        ProgressRow(
                            snapshot = snapshot,
                            positionState = positionState,
                            alpha = revealAlpha,
                            rise = revealRise,
                            onSeek = onSeek,
                            enabled = controlsEnabled,
                        )
                    }
                }

                MainRow(
                    form = form,
                    track = track,
                    snapshot = snapshot,
                    positionState = positionState,
                    loadCover = loadCover,
                    enabled = controlsEnabled,
                    onTapForm = onTapForm,
                    onPlayPause = onPlayPause,
                    onOpenPanel = onOpenPanel,
                    hideProgress = hideProgress,
                    hidePanelButton = hidePanelButton,
                    primarySlot = primarySlot,
                    secondarySlot = secondarySlot,
                    onSlotLongPress = onSlotLongPress,
                    controlsEnabled = controlsEnabled,
                    reserveCompanion = reserveCompanion,
                )
            }
        }
    }
}

/**
 * 最下一行（收起 56 / 展开 56 同高同构）：
 * - 收起：封面 + 歌名 · 歌手 + 3px 进度线；
 * - 展开：封面 + 歌手 / 专辑 + 两个槽位；
 * 右侧播放键与挂件位在两种形态里位置完全一致（切换不挪动）。
 */
@Composable
private fun MainRow(
    form: CapsuleForm,
    track: Track?,
    snapshot: PlaybackSnapshot,
    positionState: State<Long>?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    enabled: Boolean,
    onTapForm: () -> Unit,
    onPlayPause: () -> Unit,
    onOpenPanel: () -> Unit,
    hideProgress: Boolean,
    hidePanelButton: Boolean,
    primarySlot: ControlSlotUi?,
    secondarySlot: ControlSlotUi?,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit,
    controlsEnabled: Boolean,
    reserveCompanion: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == PlaybackStatus.PLAYING
    val expanded = form != CapsuleForm.REST
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(CapsuleGeometry.REST_HEIGHT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(CapsuleGeometry.REST_HEIGHT.dp)
                .foliaTap(enabled = enabled, onClick = onTapForm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaCover(
                key = track?.albumId,
                load = { if (track != null) loadCover(track.albumId, 80) else null },
                modifier = Modifier
                    .size(CapsuleGeometry.COVER.dp)
                    .clip(CircleShape),
                contentDescription = track?.title,
                placeholder = sampleCoverFor(track?.albumId),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                if (expanded) {
                    // 展开态：歌手 / 专辑（歌名在上一行标题导航里）。
                    Text(
                        text = track?.let { t -> t.artist.ifBlank { t.displaySubtitle } } ?: "未在播放",
                        color = colors.primary,
                        fontSize = FoliaType.capsuleTitle,
                        lineHeight = FoliaType.capsuleTitleLineHeight,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!track?.album.isNullOrBlank()) {
                        Text(
                            text = track?.album.orEmpty(),
                            color = colors.textSecondary.copy(alpha = 0.6f),
                            fontSize = FoliaType.tag,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = track?.title ?: "未在播放",
                            color = colors.primary,
                            fontSize = FoliaType.capsuleTitle,
                            lineHeight = FoliaType.capsuleTitleLineHeight,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!track?.displaySubtitle.isNullOrBlank()) {
                            Spacer(Modifier.width(FoliaSpacing.xs))
                            Text(
                                text = track?.displaySubtitle.orEmpty(),
                                color = colors.textSecondary.copy(alpha = 0.6f),
                                fontSize = FoliaType.hint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!hideProgress) {
                        Spacer(Modifier.height(FoliaSpacing.xs))
                        CollapsedProgressLine(
                            snapshot = snapshot,
                            positionState = positionState,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (expanded) {
            // 展开态的两个可定制槽位靠在播放键左侧（sonnet CompactExpandedView）。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                modifier = Modifier.padding(start = FoliaSpacing.xs),
            ) {
                if (primarySlot != null) {
                    SlotActionButton(primarySlot, controlsEnabled) {
                        onSlotLongPress(PlayerControlSlotSide.PRIMARY)
                    }
                }
                if (secondarySlot != null) {
                    SlotActionButton(secondarySlot, controlsEnabled) {
                        onSlotLongPress(PlayerControlSlotSide.SECONDARY)
                    }
                }
            }
        }

        Spacer(Modifier.width(FoliaSpacing.xs))

        FoliaIconButton(
            icon = if (playing) FoliaIcons.Pause else FoliaIcons.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            onClick = onPlayPause,
            enabled = enabled && track != null,
            size = FoliaSize.playButtonCompact,
            iconSize = FoliaSize.quickTileIcon,
            circular = true,
            tint = colors.onAccent,
            container = colors.accent,
        )

        if (!hidePanelButton) {
            FoliaIconButton(
                icon = FoliaIcons.Tune,
                contentDescription = "打开面板",
                onClick = onOpenPanel,
                enabled = enabled,
                size = CapsuleGeometry.WIDGET_ROOM.dp,
                iconSize = FoliaSize.quickTileIcon,
                tint = colors.textSecondary,
            )
        }

        // 紧凑档挂件位（sonnet `CompactCapsuleViews` hasCompanion）：分隔线 + 40dp 槽位，
        // 位置正好是 PanelHandle 贴在胶囊右内边 8dp 处缩放后的 40dp 圆，两者不重叠。
        if (reserveCompanion) {
            Spacer(Modifier.width(FoliaSpacing.sm))
            Box(
                modifier = Modifier
                    .width(FoliaSize.panelLine)
                    .height(FoliaSpacing.xl)
                    .background(colors.primary.copy(alpha = 0.15f)),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Spacer(Modifier.width(CapsuleGeometry.WIDGET_ROOM.dp))
        }
    }
}

/** 收起态 3px 进度线：只写 `graphicsLayer.scaleX`（绘制阶段读 State）。 */
@Composable
private fun CollapsedProgressLine(
    snapshot: PlaybackSnapshot,
    positionState: State<Long>?,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val durationMs = snapshot.durationMs
    Box(
        modifier = modifier
            .height(FoliaSize.capsuleProgressLine)
            .clip(RoundedCornerShape(CapsuleLineCorner))
            .background(colors.track),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(FoliaSize.capsuleProgressLine)
                .graphicsLayer {
                    val fraction = if (positionState != null && durationMs > 0) {
                        (positionState.value.toFloat() / durationMs).coerceIn(0f, 1f)
                    } else {
                        snapshot.progress.coerceIn(0f, 1f)
                    }
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    scaleX = fraction
                }
                .background(colors.accent),
        )
    }
}

/** 展开态标题行（30）：两侧切歌箭头 + 居中歌名（sonnet `TrackTitleNavigator`）。 */
@Composable
private fun TitleRow(
    title: String,
    alpha: Float,
    rise: Dp,
    enabled: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_ROW)
            .offset(y = rise),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaIconButton(
            icon = FoliaIcons.ChevronLeft,
            contentDescription = "上一首",
            onClick = onPrevious,
            enabled = enabled && hasPrevious,
            size = FoliaSize.iconButton,
            iconSize = FoliaSize.panelTabIcon,
            tint = colors.textSecondary.copy(alpha = alpha),
        )
        Text(
            text = title,
            color = colors.primary.copy(alpha = alpha),
            fontSize = FoliaType.rowEmphasis,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        FoliaIconButton(
            icon = FoliaIcons.ChevronRight,
            contentDescription = "下一首",
            onClick = onNext,
            enabled = enabled && hasNext,
            size = FoliaSize.iconButton,
            iconSize = FoliaSize.panelTabIcon,
            tint = colors.textSecondary.copy(alpha = alpha),
        )
    }
}

/** 展开态进度行（22）：时间 + 6dp 轨道 / 3dp 线 / 12dp 圆点的进度条。 */
@Composable
private fun ProgressRow(
    snapshot: PlaybackSnapshot,
    positionState: State<Long>?,
    alpha: Float,
    rise: Dp,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val colors = FoliaTheme.colors
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val livePositionMs = positionState?.value ?: snapshot.positionMs
    val shownPositionMs = scrubFraction?.let { (it * snapshot.durationMs).toLong() } ?: livePositionMs
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(PROGRESS_ROW)
            .offset(y = rise),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTime(shownPositionMs),
            color = colors.textSecondary.copy(alpha = alpha),
            fontSize = FoliaType.tag,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(TimeWidth),
        )
        FoliaProgressBar(
            progress = if (snapshot.durationMs > 0) {
                (livePositionMs.toFloat() / snapshot.durationMs).coerceIn(0f, 1f)
            } else {
                0f
            },
            onSeekFraction = { fraction ->
                if (snapshot.durationMs > 0) onSeek((fraction * snapshot.durationMs).toLong())
            },
            onScrubFraction = { scrubFraction = it },
            enabled = enabled && snapshot.durationMs > 0,
            trackHeight = FoliaSize.capsuleProgressLine,
            thumbDiameter = FoliaSize.progressThumb,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = FoliaSpacing.sm),
        )
        Text(
            text = formatTime(snapshot.durationMs),
            color = colors.textSecondary.copy(alpha = alpha),
            fontSize = FoliaType.tag,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(TimeWidth),
        )
    }
}

/** 快捷行（53）：两个槽位 + 发丝线 + 命令面板（sonnet `CapsuleQuickActions inline`）。 */
@Composable
private fun QuickActionsRow(
    enabled: Boolean,
    primarySlot: ControlSlotUi?,
    secondarySlot: ControlSlotUi?,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit,
    onShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenCommands: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(CapsuleGeometry.QUICK_EXTRA.dp)
            .padding(horizontal = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (primarySlot != null) {
                SlotActionButton(primarySlot, enabled) {
                    onSlotLongPress(PlayerControlSlotSide.PRIMARY)
                }
            } else {
                QuickAction(FoliaIcons.Shuffle, "随机", enabled, onShuffle)
            }
            if (secondarySlot != null) {
                SlotActionButton(secondarySlot, enabled) {
                    onSlotLongPress(PlayerControlSlotSide.SECONDARY)
                }
            } else {
                QuickAction(FoliaIcons.Repeat, "循环", enabled, onCycleRepeat)
            }
        }
        Box(
            modifier = Modifier
                .padding(horizontal = FoliaSpacing.xs)
                .width(FoliaSize.panelLine)
                .height(FoliaSpacing.lg)
                .background(colors.primary.copy(alpha = 0.15f)),
        )
        QuickAction(FoliaIcons.Command, "命令面板", enabled, onOpenCommands)
    }
}

/**
 * 可定制槽位按钮：短按执行当前动作，长按（500ms）交给宿主打开原地更换浮层。
 * 参数照 `PlayerControlSlotButton.tsx`：`rounded-full p-2` + 图标 20；激活档深色 `bg-white/20`、
 * 浅色 `bg-black/10`，其余 `opacity-40`。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SlotActionButton(
    slot: ControlSlotUi,
    controlsEnabled: Boolean,
    onLongPress: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 360 else 180),
        label = "slotPress",
    )
    val tint = when {
        !slot.enabled -> colors.textSecondary.copy(alpha = 0.2f)
        slot.active -> colors.primary
        else -> colors.primary.copy(alpha = 0.4f)
    }
    Box(
        modifier = Modifier
            .size(FoliaSize.panelAction)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                when {
                    !slot.enabled -> Color.Transparent
                    slot.active && colors.isDark -> Color.White.copy(alpha = 0.20f)
                    slot.active -> Color.Black.copy(alpha = 0.10f)
                    else -> Color.Transparent
                },
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = controlsEnabled,
                onLongClick = onLongPress,
                onClick = { if (slot.enabled) slot.onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = slot.icon,
            contentDescription = "${slot.action.label}（长按更换）",
            tint = tint,
            modifier = Modifier.size(FoliaSize.slotIcon),
        )
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    FoliaIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        enabled = enabled,
        size = FoliaSize.panelAction,
        iconSize = FoliaSize.panelTabIcon,
        tint = colors.primary.copy(alpha = 0.72f),
    )
}

private val REST_ROW = CapsuleGeometry.REST_HEIGHT.dp
private val HEADER_ROW = FoliaSize.capsuleTitleRow
private val PROGRESS_ROW = FoliaSize.capsuleProgressRow
private val QUICK_ROW = CapsuleGeometry.QUICK_EXTRA.dp
private val TimeWidth = FoliaSize.capsuleTimeWidth
private val CapsuleLineCorner = FoliaSize.capsuleLineRadius
