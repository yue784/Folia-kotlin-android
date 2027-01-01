package dev.folia.player.ui.feature.capsule

import android.graphics.Bitmap
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.CapsuleBlurRadius
import dev.folia.player.ui.kit.CapsuleCover
import dev.folia.player.ui.kit.CapsulePlayButton
import dev.folia.player.ui.kit.CapsuleQuickActions
import dev.folia.player.ui.kit.CapsuleSlotButton
import dev.folia.player.ui.kit.CompactCapsuleRadius
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.FoliaProgressVariant
import dev.folia.player.ui.kit.TrackTitleNavigator
import dev.folia.player.ui.kit.capsuleSurface
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.player.ControlSlotUi
import dev.folia.player.ui.player.PlayerControlSlotSide
import dev.folia.player.ui.player.controlSlotLabel
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.delay

/**
 * 底部播放胶囊（compact 档，对齐上游 FloatingPlayerControls.tsx 与 floating-player/compact 目录）：
 * **全应用唯一一套底部控制栏**——播放页、首页、集合页、Lattice 等都共用本组件。
 *
 * 三种形态（由内部触摸/暂停/picker 状态驱动，外部可强制展开）：
 * - 收起 `rest`（56）：`[封面][歌名 · 歌手 / 3px 进度线][播放键][挂件位]`；无曲目时左半边换成
 *   `[时间 进度条 时长]`；
 * - 展开 `expanded`（148）：最下一行与收起同构（封面 + 歌手/专辑 + 两个槽位 + 播放键 + 挂件位），
 *   向上长出标题行（`TrackTitleNavigator`：两侧切歌箭头）与进度行（时间 + 进度条）；
 * - 快捷 `quick`（216）：展开态最上面再长出 53dp 快捷栏（`CapsuleQuickActions` inline）。
 *
 * 触摸交互（上游触屏路径，没有悬停）：
 * - 播放页点胶囊：快捷栏与展开一起浮出，4 秒没碰自动收回；快捷栏已浮出时再点胶囊 → 打开命令面板；
 * - 非播放页点胶囊：交给 [onTapCapsule]（去播放页）；暂停时自动展开（对齐上游 `canAutoExpand`）；
 * - 长按槽位 500ms → [onSlotLongPress]（宿主打开原地更换浮层，期间用 [forceExpanded] 保持展开）；
 * - 可垂直拖动改基线（[initialOffsetDp] / [onOffsetSettled]）。
 *
 * 材质：展开 `bg-black/40` 或 `bg-white/60`、收起 `bg-black/20` 或 `bg-white/40`，1dp 边
 * `white/5`（暗）或 `white/20`（日），投影 `0 25px 50px -12px rgba(0,0,0,.25)`，圆角 28。
 */
@Composable
fun PlayerCapsule(
    track: Track?,
    snapshot: PlaybackSnapshot,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenCommands: () -> Unit,
    /** 非播放页点胶囊（去播放页 / 定位等）。播放页不走它（走快捷栏/命令面板）。 */
    onTapCapsule: () -> Unit,
    /** 当前是播放页。 */
    isPlayerScreen: Boolean,
    modifier: Modifier = Modifier,
    /** 暂停时自动展开（上游 `currentView !== 'home'`）。 */
    autoExpandOnPause: Boolean = isPlayerScreen,
    reducedMotion: Boolean = false,
    initialExpanded: Boolean = false,
    initialQuickVisible: Boolean = false,
    /** 外部强制保持展开（槽位更换浮层打开 / 定位模式）。 */
    forceExpanded: Boolean = false,
    /** 主 / 副槽位；null = 展开态不画槽位位。 */
    primarySlot: ControlSlotUi? = null,
    secondarySlot: ControlSlotUi? = null,
    /** 快捷栏（浮岛）动作，已按 [dev.folia.domain.model.PlayerControlSlotAction.resolveIsland] 选好。 */
    quickActions: List<ControlSlotUi> = emptyList(),
    onQuickAction: (ControlSlotUi) -> Unit = {},
    onSlotLongPress: (PlayerControlSlotSide) -> Unit = {},
    /** `hide_player_progress_bar`：收起态 3px 线与展开态进度行一起隐藏。 */
    hideProgress: Boolean = false,
    /** `always_show_track_switch_buttons`：没有上/下一首时也保持可用外观（仍按队列实际判断点击）。 */
    alwaysShowSwitchButtons: Boolean = false,
    /** 右端挂件位（面板手柄 / 墙面工具按钮）占 40dp。 */
    reserveCompanion: Boolean = false,
    /** 右端挂件内容（墙面工具按钮）；给出时自动占位。播放页面板手柄由宿主自己叠放，用 [reserveCompanion]。 */
    companion: (@Composable () -> Unit)? = null,
    /** 收起/展开态封面右下角是否挂定位角标（墙面上定位当前歌；上游 `compactLocate`）。 */
    locateBadge: Boolean = false,
    /** 点封面定位（仅 [locateBadge] 时生效；上游点封面即定位）。 */
    onLocateClick: (() -> Unit)? = null,
    /**
     * 实时播放进度。传入时 [snapshot] 可以只是结构快照（positionMs 清零），进度条只在这里读取并
     * 在绘制阶段生效，不推动整页重组；不传时读 `snapshot.positionMs`。
     */
    positionState: State<Long>? = null,
    initialOffsetDp: Float = 0f,
    onOffsetSettled: (Float) -> Unit = {},
    /** 胶囊在窗口里的真实矩形（含拖动位移与展开/快捷高度），宿主用它把槽位浮层锚在胶囊正上方。 */
    onBoundsChange: ((Rect) -> Unit)? = null,
    /** 背景录制句柄（宿主把胶囊后方的视觉层录进来）：给出时按上游 `backdrop-blur-xl` 画真实背景模糊。 */
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == PlaybackStatus.PLAYING

    var expanded by remember { mutableStateOf(initialExpanded) }
    var quickVisible by remember { mutableStateOf(initialQuickVisible) }
    var positioning by remember { mutableStateOf(false) }
    var dragShift by remember { mutableFloatStateOf(initialOffsetDp) }
    val controlsEnabled = !positioning

    val effectiveExpanded = expanded || forceExpanded || positioning
    val effectiveQuick = quickVisible && effectiveExpanded
    val toRest = !effectiveExpanded

    // 快捷栏浮出后 4 秒没碰就收起（连同胶囊一起收回）。
    LaunchedEffect(quickVisible) {
        if (quickVisible) {
            delay(QUICK_REVEAL_MS)
            if (!forceExpanded) {
                quickVisible = false
                expanded = false
            }
        }
    }

    // 一暂停就自动展开（只认 播放→暂停 那一下，进入页面时本来就停着不算）。
    var prevStatus by remember { mutableStateOf(snapshot.status) }
    LaunchedEffect(snapshot.status) {
        val wasPlaying = prevStatus == PlaybackStatus.PLAYING
        prevStatus = snapshot.status
        if (wasPlaying && snapshot.status == PlaybackStatus.PAUSED && autoExpandOnPause && !forceExpanded) {
            expanded = true
        }
    }

    val restHeight = CapsuleHeights.rest
    val progressRowHeight = if (hideProgress) 0.dp else CapsuleHeights.progressRow
    val progressGap = if (hideProgress) 0.dp else CapsuleHeights.itemGap
    val expandedHeight = CapsuleHeights.expandedTopPad + CapsuleHeights.titleRow + CapsuleHeights.itemGap +
        progressRowHeight + progressGap + CapsuleHeights.lastRow + CapsuleHeights.bottomPad
    val quickExtra = CapsuleHeights.quickRow + CapsuleHeights.quickBottomPad + 1.dp + CapsuleHeights.itemGap
    val fullHeight = if (effectiveQuick) expandedHeight + quickExtra else expandedHeight
    val targetHeight = when {
        effectiveQuick -> fullHeight
        effectiveExpanded -> expandedHeight
        else -> restHeight
    }

    val durationMs = if (reducedMotion) {
        0
    } else if (toRest) {
        CapsuleAnim.closeMs
    } else if (quickVisible) {
        CapsuleAnim.growMs
    } else {
        CapsuleAnim.openMs
    }
    val heightEasing: CubicBezierEasing = if (toRest) CapsuleEase.inOut else CapsuleEase.out
    val animatedHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = tween(durationMillis = durationMs, easing = heightEasing),
        label = "capsuleHeight",
    )
    val revealAlpha by animateFloatAsState(
        targetValue = if (toRest) 0f else 1f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else if (toRest) CapsuleAnim.concealMs else CapsuleAnim.revealMs,
            delayMillis = if (reducedMotion || toRest) 0 else CapsuleAnim.revealDelayMs,
            easing = CapsuleEase.out,
        ),
        label = "capsuleRevealAlpha",
    )
    val revealRise by animateDpAsState(
        targetValue = if (toRest) 8.dp else 0.dp,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else if (toRest) CapsuleAnim.concealMs else CapsuleAnim.revealMs,
            delayMillis = if (reducedMotion || toRest) 0 else CapsuleAnim.revealDelayMs,
            easing = CapsuleEase.out,
        ),
        label = "capsuleRevealRise",
    )

    val currentQuickVisible by rememberUpdatedState(quickVisible)

    // 点胶囊：播放页 → 快捷栏 / 命令面板；其它页 → 宿主（去播放页）。
    val handleCapsuleTap: () -> Unit = {
        if (isPlayerScreen) {
            if (currentQuickVisible) {
                onOpenCommands()
            } else {
                quickVisible = true
                expanded = true
            }
        } else {
            onTapCapsule()
        }
    }

    val surface = capsuleSurface(
        colors.isDark,
        expanded = effectiveExpanded || effectiveQuick,
    )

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
        // 外层：高度补间 + 裁切（形状跟随胶囊，裁切不重排内部）。
        // 材质照上游：`backdrop-blur-xl` + `bg-black/40`(收起 20) + 1dp `white/5` 边 + `shadow-2xl`。
        val capsuleShape = RoundedCornerShape(CompactCapsuleRadius)
        FoliaGlassBox(
            backdrop = backdrop,
            blurRadius = CapsuleBlurRadius,
            fill = surface.fill,
            fallbackFill = surface.fallbackFill,
            shape = capsuleShape,
            borderColor = surface.edge,
            borderWidth = 1.dp,
            shadowElevation = 16.dp,
            shadowColor = Color.Black.copy(alpha = 0.25f),
            modifier = Modifier
                .fillMaxWidth()
                .height(animatedHeight)
                .onGloballyPositioned { onBoundsChange?.invoke(it.boundsInWindow()) }
                .foliaTap(enabled = controlsEnabled, onClick = handleCapsuleTap),
        ) {
            // 内部：固定完整高度，底对齐；切换形态只动外层高度，最下一行离底恒定。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fullHeight)
                    .align(Alignment.BottomCenter),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (effectiveQuick) {
                    // 快捷栏（53）：inline，占满胶囊宽度，底部发丝线分隔。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(revealAlpha)
                            .offset(y = revealRise),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 8.dp)) {
                            CapsuleQuickActions(
                                actions = quickActions,
                                onActivate = onQuickAction,
                                onOpenCommands = onOpenCommands,
                                inline = true,
                                touch = true,
                                enabled = controlsEnabled,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.primary.copy(alpha = 0.10f)),
                        )
                    }
                }

                if (effectiveExpanded) {
                    // 标题行（30）：两侧切歌箭头 + 居中歌名，按住箭头预览目标曲名。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(CapsuleHeights.titleRow)
                            .padding(horizontal = 8.dp)
                            .alpha(revealAlpha)
                            .offset(y = revealRise),
                    ) {
                        TrackTitleNavigator(
                            title = track?.title ?: "未在播放",
                            canPrev = snapshot.hasPrevious || alwaysShowSwitchButtons,
                            canNext = snapshot.hasNext || alwaysShowSwitchButtons,
                            onPrev = onPrevious,
                            onNext = onNext,
                            disabled = !controlsEnabled,
                            alwaysShowArrows = true,
                        )
                    }
                    Spacer(Modifier.height(CapsuleHeights.itemGap))
                    if (!hideProgress) {
                        // 进度行：时间 + 6dp 轨道进度条（上游 ProgressBar default，圆点不可见）。
                        val livePosition = positionState?.value ?: snapshot.positionMs
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(CapsuleHeights.progressRow)
                                .padding(horizontal = 12.dp)
                                .alpha(revealAlpha)
                                .offset(y = revealRise),
                        ) {
                            FoliaProgressBar(
                                progress = if (snapshot.durationMs > 0) {
                                    (livePosition.toFloat() / snapshot.durationMs).coerceIn(0f, 1f)
                                } else {
                                    0f
                                },
                                onSeekFraction = { fraction ->
                                    if (snapshot.durationMs > 0) onSeek((fraction * snapshot.durationMs).toLong())
                                },
                                enabled = controlsEnabled && snapshot.durationMs > 0,
                                variant = FoliaProgressVariant.Default,
                                showTimes = true,
                                positionMs = livePosition,
                                durationMs = snapshot.durationMs,
                                showThumb = false,
                                textColor = colors.textSecondary,
                            )
                        }
                        Spacer(Modifier.height(CapsuleHeights.itemGap))
                    }
                }

                // 最下一行（48；收起态帧高 56 由外层给，内边距补足 4+48+4）：收起 / 展开同构。
                CapsuleLastRow(
                    expanded = effectiveExpanded,
                    track = track,
                    snapshot = snapshot,
                    positionState = positionState,
                    loadCover = loadCover,
                    playing = playing,
                    controlsEnabled = controlsEnabled,
                    onPlayPause = onPlayPause,
                    onSeek = onSeek,
                    hideProgress = hideProgress,
                    primarySlot = primarySlot,
                    secondarySlot = secondarySlot,
                    onSlotLongPress = onSlotLongPress,
                    reserveCompanion = reserveCompanion,
                    companion = companion,
                    locateBadge = locateBadge,
                    onLocateClick = onLocateClick,
                    revealAlpha = revealAlpha,
                    revealRise = revealRise,
                )
            }
        }
    }
}

/** 最下一行：收起 48 高（外层 56 内上下各 4）；展开 48 高。封面与右侧播放键 / 挂件位不挪。 */
@Composable
private fun CapsuleLastRow(
    expanded: Boolean,
    track: Track?,
    snapshot: PlaybackSnapshot,
    positionState: State<Long>?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    playing: Boolean,
    controlsEnabled: Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    hideProgress: Boolean,
    primarySlot: ControlSlotUi?,
    secondarySlot: ControlSlotUi?,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit,
    reserveCompanion: Boolean,
    companion: (@Composable () -> Unit)?,
    locateBadge: Boolean,
    onLocateClick: (() -> Unit)?,
    revealAlpha: Float,
    revealRise: Dp,
) {
    val colors = FoliaTheme.colors
    val livePosition = positionState?.value ?: snapshot.positionMs
    val progress = if (snapshot.durationMs > 0) {
        (livePosition.toFloat() / snapshot.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(CapsuleHeights.lastRow)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val cover: @Composable () -> Unit = {
            if (track != null || expanded) {
                val face: @Composable () -> Unit = {
                    CapsuleCover(
                        key = track?.albumId,
                        load = { if (track != null) loadCover(track.albumId, 80) else null },
                        locateBadge = locateBadge,
                    )
                }
                if (locateBadge && onLocateClick != null) {
                    Box(modifier = Modifier.foliaClickable(onClick = onLocateClick)) { face() }
                } else {
                    face()
                }
            }
        }

        if (!expanded) {
            // 收起态：左半边（封面 + 歌名·歌手 + 3px 线），无曲目时换成带时间的进度条。
            if (track != null) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    cover()
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = track.title.ifBlank { "未在播放" },
                                color = colors.primary,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (track.displaySubtitle.isNotBlank()) {
                                Text(
                                    text = track.displaySubtitle,
                                    color = colors.primary.copy(alpha = 0.60f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        if (!hideProgress) {
                            CollapsedProgressLine(
                                progress = progress,
                                durationMs = snapshot.durationMs,
                                enabled = controlsEnabled && snapshot.durationMs > 0,
                                onSeek = onSeek,
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(CapsuleHeights.lastRow),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    ProgressLineFull(
                        progress = progress,
                        positionMs = livePosition,
                        durationMs = snapshot.durationMs,
                        enabled = false,
                        onSeek = onSeek,
                    )
                }
            }
        } else {
            // 展开态最下一行：封面 + 歌手/专辑 + 两个槽位靠在播放键左侧。
            cover()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(revealAlpha)
                    .offset(y = revealRise),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val artist = track?.artist?.ifBlank { null } ?: track?.displaySubtitle
                val album = track?.album?.ifBlank { null }
                if (artist != null) {
                    Text(
                        text = artist,
                        color = colors.primary,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (album != null) {
                        Text(
                            text = album,
                            color = colors.primary.copy(alpha = 0.60f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (album != null) {
                    Text(
                        text = album,
                        color = colors.primary,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            primarySlot?.let { slot ->
                CapsuleSlotButton(
                    slot = slot,
                    controlsDisabled = !controlsEnabled,
                    onClick = { if (slot.enabled) slot.onClick() },
                    onCustomize = { onSlotLongPress(PlayerControlSlotSide.PRIMARY) },
                    label = controlSlotLabel(slot.action, snapshot.repeatMode),
                    minTouchTarget = false,
                )
            }
            secondarySlot?.let { slot ->
                CapsuleSlotButton(
                    slot = slot,
                    controlsDisabled = !controlsEnabled,
                    onClick = { if (slot.enabled) slot.onClick() },
                    onCustomize = { onSlotLongPress(PlayerControlSlotSide.SECONDARY) },
                    label = controlSlotLabel(slot.action, snapshot.repeatMode),
                    minTouchTarget = false,
                )
            }
        }

        CapsulePlayButton(
            playing = playing,
            enabled = controlsEnabled && track != null,
            onClick = onPlayPause,
        )

        if (reserveCompanion || companion != null) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(24.dp)
                    .background(colors.primary.copy(alpha = 0.15f)),
            )
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                companion?.invoke()
            }
        }
    }
}

/** 收起态 3px 进度线（画在歌名下，无时间、圆点不可见，整条可拖）。 */
@Composable
private fun CollapsedProgressLine(
    progress: Float,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    FoliaProgressBar(
        progress = progress,
        onSeekFraction = { fraction -> if (durationMs > 0) onSeek((fraction * durationMs).toLong()) },
        enabled = enabled,
        variant = FoliaProgressVariant.Line,
        showTimes = false,
        showThumb = false,
        modifier = modifier.fillMaxWidth(),
    )
}

/** 无曲目（进度态）收起胶囊里的带时间进度条。 */
@Composable
private fun ProgressLineFull(
    progress: Float,
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    FoliaProgressBar(
        progress = progress,
        onSeekFraction = { fraction -> if (durationMs > 0) onSeek((fraction * durationMs).toLong()) },
        enabled = enabled,
        variant = FoliaProgressVariant.Default,
        showTimes = true,
        positionMs = positionMs,
        durationMs = durationMs,
        showThumb = false,
        modifier = modifier.fillMaxWidth(),
    )
}

/** 紧凑档胶囊几何（对齐 `CompactCapsuleViews.tsx` / `bottomDock.css`）。 */
object CapsuleHeights {
    val rest = 56.dp
    val lastRow = 48.dp
    val expandedTopPad = 14.dp
    val quickRow = 53.dp
    val quickBottomPad = 8.dp
    val itemGap = 12.dp
    val titleRow = 30.dp
    val progressRow = 28.dp
    val bottomPad = 4.dp
}

/** 动效时长（`bottomDock.css`）。 */
private object CapsuleAnim {
    const val openMs = 420
    const val growMs = 340
    const val closeMs = 280
    const val revealDelayMs = 40
    const val revealMs = 360
    const val concealMs = 180
}

private object CapsuleEase {
    val out = FoliaEase.out
    val inOut = FoliaEase.inOut
}

/** 手指浮出的那排命令（连同它撑开的胶囊）这么久没碰就收起。 */
private const val QUICK_REVEAL_MS = 4000L
