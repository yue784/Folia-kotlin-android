package dev.folia.player.ui.feature.capsule

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.domain.playerpanel.CapsuleForm
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.CapsuleMachinery
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.player.ControlSlotUi
import dev.folia.player.ui.player.PlayerControlSlotSide
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 底部播放胶囊三形态（契约 20 号 §三 / 17 号 §1）。
 *
 * 实现要点：
 * - 外壳高度补间，内部内容**固定完整高度并底对齐** → 视觉上等价 `clip-path: inset(top …)`，
 *   切换时只动外层高度、不重排内容（契约验收：最下一行离底边恒定）；
 * - open 420 / grow 340 / close 280，收起时内容先淡出再裁切；
 * - 展开内容比裁切晚 40ms 淡入、上浮 8dp；
 * - 垂直拖拽改位置，拖拽期间所有控件失效（`positioning`）。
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
) {
    val colors = FoliaTheme.colors
    val skin = dev.folia.player.ui.feature.playerpanel.PanelSkins.of(colors.isDark)
    // 胶囊的玻璃与播放页面板**不是**同一档（契约 12 §3.1）：胶囊是 `bg-black/40` / `bg-white/60`
    // 的浅玻璃，面板是 0.92/0.95 的厚玻璃。此前复用面板底，胶囊在封面上近乎不透明，与 sonnet 差一截。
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
    androidx.compose.runtime.LaunchedEffect(form) { lastForm = form }

    val toRest = form == CapsuleForm.REST
    val duration = if (reducedMotion) 0 else CapsuleMachinery.durationMs(from, form)
    // 收起：内容先淡出 280ms，裁切随后再收。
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
                    dragShift = (dragShift - dragAmount).coerceIn(-24f, 200f)
                    change.consume()
                }
            },
    ) {
        // 外层：高度补间 + 裁剪（不重排内部）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(animatedHeight)
                // sonnet：`0 25px 50px -12px rgba(0,0,0,.25)` + 边沿画在阴影里（契约 12 §3.1）。
                // Compose 的阴影是四向均匀的，取 20dp 近似那条向下 25px 的柔影；1dp 描边仍单独画。
                .shadow(
                    elevation = 20.dp,
                    shape = RoundedCornerShape(CapsuleGeometry.RADIUS.dp),
                    ambientColor = Color.Black.copy(alpha = 0.25f),
                    spotColor = Color.Black.copy(alpha = 0.25f),
                )
                .clip(RoundedCornerShape(CapsuleGeometry.RADIUS.dp))
                .background(capsuleFill)
                .border(1.dp, skin.edge, RoundedCornerShape(CapsuleGeometry.RADIUS.dp)),
        ) {
            // 内部：固定完整高度，底对齐
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fullHeight.dp)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = FoliaSpacing.md),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (CapsuleMachinery.showsQuick(form)) {
                    QuickRow(
                        enabled = controlsEnabled,
                        primarySlot = primarySlot,
                        secondarySlot = secondarySlot,
                        onSlotLongPress = onSlotLongPress,
                        onShuffle = onShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onOpenPanel = onOpenPanel,
                        onOpenCommands = onOpenCommands,
                        modifier = Modifier.height(QUICK_ROW),
                    )
                }

                if (fullHeight > CapsuleGeometry.REST_HEIGHT) {
                    HeaderRow(
                        track = track,
                        alpha = revealAlpha,
                        rise = revealRise,
                        enabled = controlsEnabled,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onCollapse = onTapForm,
                        hasPrevious = snapshot.hasPrevious || alwaysShowSwitchButtons,
                        hasNext = snapshot.hasNext || alwaysShowSwitchButtons,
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
                )
            }
        }
    }
}

@Composable
private fun MainRow(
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
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == PlaybackStatus.PLAYING
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(REST_ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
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
            Spacer(Modifier.width(FoliaSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "未在播放",
                    color = colors.primary,
                    fontSize = FoliaType.rowEmphasis,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track?.displaySubtitle ?: "从曲库选择一首开始播放",
                    color = colors.textSecondary.copy(alpha = 0.6f),
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hideProgress) {
                    Spacer(Modifier.height(3.dp))
                    // 收起态 3px 进度线（契约 §3.1）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.track),
                    ) {
                        // 进度只写 graphicsLayer.scaleX（绘制阶段读 State），20Hz 进度更新不会
                        // 让 MainRow 随胶囊整行重组。没有 positionState 时退回 snapshot.progress。
                        val durationMs = snapshot.durationMs
                        val liveProgress = positionState
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .graphicsLayer {
                                    val fraction = if (liveProgress != null && durationMs > 0) {
                                        (liveProgress.value.toFloat() / durationMs).coerceIn(0f, 1f)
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
            }
        }

        Spacer(Modifier.width(FoliaSpacing.sm))

        FoliaIconButton(
            icon = if (playing) FoliaIcons.Pause else FoliaIcons.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            onClick = onPlayPause,
            enabled = enabled && track != null,
            size = CapsuleGeometry.COVER.dp,
            // sonnet 收起态播放键 h-10 + 图标 17（展开态 h-12 + 20）；本端三形态共用一颗，取 18。
            iconSize = 18.dp,
            circular = true,
            tint = colors.onAccent,
            container = colors.accent,
        )

        Spacer(Modifier.width(FoliaSpacing.xs))

        // 右端 40dp 挂件位：面板按钮（契约 §3.1 / §3.4）；关闭面板按钮后整格不占位。
        if (!hidePanelButton) {
            FoliaIconButton(
                icon = FoliaIcons.Tune,
                contentDescription = "打开面板",
                onClick = onOpenPanel,
                enabled = enabled,
                size = CapsuleGeometry.WIDGET_ROOM.dp,
                iconSize = 18.dp,
                tint = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun HeaderRow(
    track: Track?,
    alpha: Float,
    rise: Dp,
    enabled: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCollapse: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_ROW)
            .offset(y = rise),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "正在播放",
            color = colors.textTertiary.copy(alpha = alpha),
            fontSize = MICRO,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        FoliaIconButton(
            icon = FoliaIcons.SkipPrevious,
            contentDescription = "上一首",
            onClick = onPrevious,
            enabled = enabled && hasPrevious,
            size = 28.dp,
            iconSize = 18.dp,
            tint = colors.textSecondary.copy(alpha = alpha),
        )
        Text(
            text = track?.album ?: "",
            color = colors.textSecondary.copy(alpha = alpha),
            fontSize = FoliaType.tag,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(2f)
                .padding(horizontal = FoliaSpacing.sm),
        )
        FoliaIconButton(
            icon = FoliaIcons.SkipNext,
            contentDescription = "下一首",
            onClick = onNext,
            enabled = enabled && hasNext,
            size = 28.dp,
            iconSize = 18.dp,
            tint = colors.textSecondary.copy(alpha = alpha),
        )
        FoliaIconButton(
            icon = FoliaIcons.KeyboardArrowDown,
            contentDescription = "收起",
            onClick = onCollapse,
            enabled = enabled,
            size = 28.dp,
            iconSize = 18.dp,
            tint = colors.textSecondary.copy(alpha = alpha),
        )
    }
}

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
    // 拖动/刚松手时显示手指位置对应的时间，避免音频位置把标签拽回去。
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    // 只有这一行订阅实时进度；百分比滑块与时间标签本来就该按位置刷新。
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
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = FoliaSpacing.sm),
        )
        Text(
            text = formatTime(snapshot.durationMs),
            color = colors.textSecondary.copy(alpha = alpha),
            fontSize = FoliaType.tag,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun QuickRow(
    enabled: Boolean,
    primarySlot: ControlSlotUi?,
    secondarySlot: ControlSlotUi?,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit,
    onShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenPanel: () -> Unit,
    onOpenCommands: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        // sonnet inline 档是 `gap-0.5`（2dp）的一串圆钮、整行居中，不是四等分的按钮列。
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 契约 12 §3.1：sonnet 这一行是**图标胶囊行**（`rounded-full p-2` / 图标 16 / 无文字），
        // 不是一个带标签的按钮列。此前每格都挂一行 9sp 小字，四格挤在一起，离原版最远。
        if (primarySlot != null) {
            SlotActionButton(
                slot = primarySlot,
                controlsEnabled = enabled,
                onLongPress = { onSlotLongPress(PlayerControlSlotSide.PRIMARY) },
            )
        } else {
            QuickAction(FoliaIcons.Shuffle, "随机", enabled, onShuffle)
        }
        if (secondarySlot != null) {
            SlotActionButton(
                slot = secondarySlot,
                controlsEnabled = enabled,
                onLongPress = { onSlotLongPress(PlayerControlSlotSide.SECONDARY) },
            )
        } else {
            QuickAction(FoliaIcons.Repeat, "循环", enabled, onCycleRepeat)
        }
        // `h-4 w-px bg-current opacity-15`：命令之间那道发丝线。
        Box(
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .width(1.dp)
                .height(16.dp)
                .background(colors.primary.copy(alpha = 0.15f)),
        )
        QuickAction(FoliaIcons.KeyboardArrowUp, "面板", enabled, onOpenPanel)
        // 「调音」原来和「面板」指向同一个回调（两颗按钮同目标），撤掉那颗；
        // 调音台走面板控制页与命令面板两条真实入口。
        QuickAction(FoliaIcons.Bolt, "命令面板", enabled, onOpenCommands)
    }
}

/**
 * 可定制槽位按钮：短按执行当前动作，长按（500ms）交给宿主打开原地更换浮层。
 * 参数照 `PlayerControlSlotButton.tsx`：`rounded-full p-2` + 图标 20；激活档深色 `bg-white/20`、
 * 浅色 `bg-black/10`，其余 `opacity-40`（不是给每格配一行小字）。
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
            .size(32.dp)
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
            modifier = Modifier.size(20.dp),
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
        size = 32.dp,
        iconSize = 16.dp,
        tint = colors.primary.copy(alpha = 0.72f),
    )
}

private val REST_ROW = CapsuleGeometry.REST_HEIGHT.dp
private val HEADER_ROW = 30.dp
private val PROGRESS_ROW = 22.dp
private val QUICK_ROW = CapsuleGeometry.QUICK_EXTRA.dp

/** 9sp 大写小标（契约 §3.1「小标 9px/600 大写 letter-spacing .14em」）。 */
private val MICRO = 9.sp
