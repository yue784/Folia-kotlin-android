package dev.folia.player.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.player.ControlSlotUi
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.foliaMotionSpec
import kotlin.math.hypot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 底部播放胶囊的通用零件库：逐项移植上游 `src/components/floating-player/**` 与
// `src/components/FloatingPlayerControls.tsx`。页面不再手写胶囊按钮 / 快捷栏 / 标题导航 / 玻璃底。

/** 上游 `FloatingPlayerControls` 的 glassBgExpanded / glassBgCollapsed（capsuleGlass.ts 同分档）。 */
data class CapsuleSurface(
    val fill: Color,
    val edge: Color,
    /** 无模糊（API < 31 / 无背景源）时的兜底底色：比上游底色更实，保证文字可读。 */
    val fallbackFill: Color,
)

/** 胶囊自身材质（展开：bg-black/40 或 bg-white/60；收起：bg-black/20 或 bg-white/40）。 */
fun capsuleSurface(isDark: Boolean, expanded: Boolean): CapsuleSurface =
    if (isDark) {
        CapsuleSurface(
            fill = FoliaPanelColors.capsuleDark.copy(
                alpha = if (expanded) {
                    FoliaPanelColors.CAPSULE_ALPHA_DARK
                } else {
                    FoliaPanelColors.CAPSULE_ALPHA_DARK_REST
                },
            ),
            edge = Color.White.copy(alpha = 0.05f),
            fallbackFill = FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_DARK),
        )
    } else {
        CapsuleSurface(
            fill = FoliaPanelColors.capsuleLight.copy(
                alpha = if (expanded) {
                    FoliaPanelColors.CAPSULE_ALPHA_LIGHT
                } else {
                    FoliaPanelColors.CAPSULE_ALPHA_LIGHT_REST
                },
            ),
            edge = Color.White.copy(alpha = 0.20f),
            fallbackFill = FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_LIGHT),
        )
    }

/** 浮层玻璃（`capsuleGlass.ts`）：和展开胶囊同一档底、边沿用面板 1px 线、投影 `0 25px 50px -12px rgba(0,0,0,.25)`。 */
fun capsuleGlassSurface(isDark: Boolean): CapsuleSurface =
    CapsuleSurface(
        fill = if (isDark) {
            FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
        } else {
            FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
        },
        edge = if (isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight,
        fallbackFill = if (isDark) {
            FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_DARK)
        } else {
            FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_LIGHT)
        },
    )

/** 胶囊 / 浮层投影档（上游 `shadow-2xl` = 0 25px 50px -12px rgba(0,0,0,.25)）。 */
val CapsuleShadowElevation: Dp = 16.dp

/** 胶囊 / 浮层背景模糊档（上游 `backdrop-blur-xl` = 24px）。 */
val CapsuleBlurRadius: Dp = FoliaPanelColors.CAPSULE_BLUR_DP.dp

/** 紧凑胶囊圆角（`COMPACT_CAPSULE_RADIUS_PX`）。 */
val CompactCapsuleRadius: Dp = 28.dp

/**
 * 胶囊内的播放键（上游 `FloatingPlayerControls` 的 48 / 紧凑档的 40 圆钮，17 图标，Pause/Play 填充）。
 * 图标用 Material 的 PlayArrow/Pause——上游 lucide 的 Play/Pause 是填充三角/双竖条，这里保持一致。
 */
@Composable
fun CapsulePlayButton(
    playing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 17.dp,
) {
    val colors = FoliaTheme.colors
    // 上游紧凑胶囊播放键：主文字色底 + 背景色图标（style={{ backgroundColor: primaryColor, color: 'var(--bg-color)' }}），
    // shadow-lg、禁用 opacity-45；见 CompactCapsuleContent.tsx 的 playButton。直接走组件库圆钮，不再自绘。
    FoliaIconButton(
        icon = if (playing) FoliaIcons.Pause else FoliaIcons.PlayArrow,
        contentDescription = if (playing) "暂停" else "播放",
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.shadow(10.dp, CircleShape, clip = false),
        size = size,
        iconSize = iconSize,
        tint = colors.background,
        container = colors.primary,
        circular = true,
        minTouchTarget = false,
    )
}

/**
 * 胶囊左端的 40dp 圆封面（上游 `CompactCover`）：
 * 有封面显示封面；没有就画 `bg-zinc-800` / `bg-zinc-200` 底的音符；`locateBadge` 时右下角挂 18dp 定位角标。
 */
@Composable
fun CapsuleCover(
    key: Any?,
    load: suspend () -> android.graphics.Bitmap?,
    modifier: Modifier = Modifier,
    locateBadge: Boolean = false,
) {
    val colors = FoliaTheme.colors
    Box(modifier = modifier.size(40.dp), contentAlignment = Alignment.Center) {
        FoliaCover(
            key = key,
            load = load,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
            contentDescription = null,
            placeholder = if (colors.isDark) Color(0xFF27272A) else Color(0xFFE4E4E7),
            placeholderContent = {
                Icon(
                    imageVector = FoliaIcons.LibraryMusic,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp),
                )
            },
        )
        if (locateBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (colors.isDark) Color(0xFF18181B) else Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Crosshair,
                    contentDescription = null,
                    tint = if (colors.isDark) Color.White else Color(0xFF18181B),
                    modifier = Modifier.size(11.dp),
                )
            }
        }
    }
}

/** 长按判定阈值（上游 `PlayerControlSlotButton.tsx`：500ms / 10px 取消）。 */
private const val SLOT_LONG_PRESS_MS = 500L
private const val SLOT_LONG_PRESS_SLOP_PX = 10f
/** 按下后过这么久才画蓄力圈；圈在剩下的时间里画满。 */
private const val SLOT_PRESS_FEEDBACK_DELAY_MS = 140

/**
 * 可自定义槽位按钮（上游 `PlayerControlSlotButton.tsx`）：
 * - 三段视觉：不可用 `opacity-20`；已开启（暗 `bg-white/20`，日光 `bg-black/10`）；常态 `opacity-40`；
 * - 长按 500ms 或右键（宿主提供）打开原地更换浮层；按住 140ms 后按钮缓缩到 0.88 并画蓄力圈；
 * - 图标 20（触屏）、填充由 [ControlSlotUi.filled] 决定。
 */
@Composable
fun CapsuleSlotButton(
    slot: ControlSlotUi,
    controlsDisabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onCustomize: (() -> Unit)? = null,
    label: String? = null,
    minTouchTarget: Boolean = true,
) {
    val colors = FoliaTheme.colors
    val disabled = controlsDisabled || !slot.enabled
    val currentEnabled by rememberUpdatedState(!disabled)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnCustomize by rememberUpdatedState(onCustomize)
    val canCustomize = onCustomize != null && !controlsDisabled

    val scope = rememberCoroutineScope()
    var pressing by remember { mutableStateOf(false) }
    var ringProgress by remember { mutableStateOf(0f) }
    val scale by animateFloatAsState(
        targetValue = if (pressing) 0.88f else 1f,
        animationSpec = foliaMotionSpec(
            durationMillis = if (pressing) SLOT_LONG_PRESS_MS.toInt() - SLOT_PRESS_FEEDBACK_DELAY_MS else 180,
            delayMillis = if (pressing) SLOT_PRESS_FEEDBACK_DELAY_MS else 0,
            easing = FoliaEase.out,
        ),
        label = "slotPressScale",
    )
    val touch = if (minTouchTarget) 44.dp else 36.dp

    Box(
        modifier = modifier
            .size(touch)
            .pointerInput(canCustomize, controlsDisabled) {
                if (controlsDisabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressing = true
                    ringProgress = 0f
                    var canceled = false
                    var longFired = false
                    val ringJob = scope.launch {
                        delay(SLOT_PRESS_FEEDBACK_DELAY_MS.toLong())
                        val steps = 30
                        val stepMs = (SLOT_LONG_PRESS_MS - SLOT_PRESS_FEEDBACK_DELAY_MS) / steps
                        repeat(steps) {
                            if (canceled || longFired) return@launch
                            ringProgress = (ringProgress + 1f / steps).coerceAtMost(1f)
                            delay(stepMs)
                        }
                    }
                    val longJob = scope.launch {
                        delay(SLOT_LONG_PRESS_MS)
                        if (!canceled) {
                            longFired = true
                            pressing = false
                            ringProgress = 0f
                            currentOnCustomize?.invoke()
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (canceled) break
                        if (hypot(
                                (change.position - down.position).x,
                                (change.position - down.position).y,
                            ) > SLOT_LONG_PRESS_SLOP_PX
                        ) {
                            canceled = true
                        } else if (!change.pressed) {
                            break
                        }
                    }
                    ringJob.cancel()
                    longJob.cancel()
                    pressing = false
                    ringProgress = 0f
                    if (!canceled && !longFired) {
                        if (currentEnabled) currentOnClick()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(
                    when {
                        disabled -> Color.Transparent
                        slot.active && colors.isDark -> Color.White.copy(alpha = 0.20f)
                        slot.active -> Color.Black.copy(alpha = 0.10f)
                        else -> Color.Transparent
                    },
                )
                .alpha(
                    when {
                        disabled -> 0.20f
                        slot.active -> 1f
                        else -> 0.40f
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = slot.icon,
                contentDescription = (label ?: slot.action.label) + if (canCustomize) "（长按可更换）" else "",
                tint = colors.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        // 蓄力圈：用 Material 的 CircularProgressIndicator（从顶部顺时针画满），不自绘。
        AnimatedVisibility(
            visible = pressing && ringProgress > 0f,
            enter = fadeIn(foliaMotionSpec(durationMillis = 120, delayMillis = SLOT_PRESS_FEEDBACK_DELAY_MS)),
            exit = fadeOut(foliaMotionSpec(durationMillis = 150)),
        ) {
            CircularProgressIndicator(
                progress = { ringProgress },
                modifier = Modifier.size(42.dp),
                color = colors.primary,
                trackColor = Color.Transparent,
                strokeWidth = 2.dp,
            )
        }
    }
}

/**
 * 胶囊快捷操作栏（上游 `CapsuleQuickActions.tsx`）：
 * - 浮岛（`inline=false`）：玻璃圆角胶囊 `rounded-full p-1`，浮在胶囊上方；
 * - 紧凑档内联（`inline=true`）：展开胶囊最上面一行，无独立玻璃、命令面板推到最右；
 * - 最右固定一颗命令面板按钮，不受名单与上限影响；按钮间 `gap-0.5`；分隔线 `h-4 w-px bg-current opacity-15`。
 */
@Composable
fun CapsuleQuickActions(
    actions: List<ControlSlotUi>,
    onActivate: (ControlSlotUi) -> Unit,
    onOpenCommands: () -> Unit,
    modifier: Modifier = Modifier,
    inline: Boolean = false,
    touch: Boolean = false,
    enabled: Boolean = true,
    /** 背景录制句柄：非内联（独立浮岛）时按上游 `backdrop-blur-xl` 画真实背景模糊。 */
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val padding = if (touch) 12.dp else 8.dp
    val iconSize = if (touch) 20.dp else 16.dp
    val isDark = colors.isDark
    val surface = capsuleGlassSurface(isDark)

    val divider: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .padding(horizontal = if (inline) 8.dp else 2.dp)
                .width(1.dp)
                .height(16.dp)
                .background(colors.primary.copy(alpha = 0.15f)),
        )
    }
    val commandButton: @Composable () -> Unit = {
        QuickActionIcon(
            icon = FoliaIcons.Command,
            label = "命令面板",
            active = false,
            enabled = enabled,
            padding = padding,
            iconSize = iconSize,
            onClick = onOpenCommands,
        )
    }

    if (inline) {
        // 全宽排列：放得下时两端匀开（上游 `justify-between`）；窄屏 / 项数多放不下时改为横向滚动，
        // 避免 8 项 + 命令面板在 360dp 竖屏上被裁切（安卓横竖屏适配）。
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .height(53.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val buttonSize = (iconSize + padding * 2).coerceAtLeast(44.dp)
            val dividerWidth = if (actions.isNotEmpty()) 17.dp else 0.dp
            val needed = buttonSize * (actions.size + 1) + dividerWidth
            if (needed > maxWidth) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    QuickActionButtons(actions, onActivate, padding, iconSize, enabled)
                    if (actions.isNotEmpty()) divider()
                    commandButton()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QuickActionButtons(actions, onActivate, padding, iconSize, enabled)
                    }
                    if (actions.isNotEmpty()) divider()
                    commandButton()
                }
            }
        }
    } else {
        FoliaGlassBox(
            backdrop = backdrop,
            blurRadius = CapsuleBlurRadius,
            fill = surface.fill,
            fallbackFill = surface.fallbackFill,
            shape = CircleShape,
            borderColor = surface.edge,
            borderWidth = 1.dp,
            shadowElevation = CapsuleShadowElevation,
            shadowColor = Color.Black.copy(alpha = 0.25f),
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickActionButtons(actions, onActivate, padding, iconSize, enabled)
                }
                if (actions.isNotEmpty()) divider()
                commandButton()
            }
        }
    }
}

@Composable
private fun QuickActionButtons(
    actions: List<ControlSlotUi>,
    onActivate: (ControlSlotUi) -> Unit,
    padding: Dp,
    iconSize: Dp,
    enabled: Boolean,
) {
    actions.forEach { action ->
        QuickActionIcon(
            icon = action.icon,
            label = action.action.label,
            active = action.active,
            enabled = enabled && action.enabled,
            padding = padding,
            iconSize = iconSize,
            onClick = { onActivate(action) },
        )
    }
}

@Composable
private fun QuickActionIcon(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    padding: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val boxSize = iconSize + padding * 2
    Box(
        modifier = Modifier
            .size(boxSize.coerceAtLeast(44.dp))
            .clip(CircleShape)
            .foliaClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(boxSize)
                .clip(CircleShape)
                .background(if (active) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                .alpha(if (enabled) (if (active) 1f else 0.70f) else 0.30f),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = colors.primary,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * 浮动播放条的标题区（上游 `TrackTitleNavigator.tsx`）：
 * 标题居中，两侧切歌箭头；触屏没有悬停，箭头常显（等同于「总是显示切歌键」）。
 * 按住箭头时预览目标曲名（半透明 55%），松手切歌；文字层不拦截指针（箭头是独立热区）。
 */
@Composable
fun TrackTitleNavigator(
    title: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    prevTitle: String? = null,
    nextTitle: String? = null,
    disabled: Boolean = false,
    alwaysShowArrows: Boolean = true,
) {
    val colors = FoliaTheme.colors
    var previewSide by remember { mutableStateOf<TrackNavSide?>(null) }
    val previewTitle = when (previewSide) {
        TrackNavSide.PREV -> prevTitle
        TrackNavSide.NEXT -> nextTitle
        null -> null
    }
    val shownPreview = previewTitle ?: ""
    val isPreview = previewTitle != null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 当前标题层：预览时淡出
        Text(
            text = title,
            color = colors.primary.copy(alpha = if (isPreview) 0f else 1f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(horizontal = 56.dp)
                .fillMaxWidth(),
        )
        // 预览层：纯 opacity 交叉淡入
        Text(
            text = shownPreview,
            color = colors.primary.copy(alpha = if (isPreview) 0.55f else 0f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(horizontal = 56.dp)
                .fillMaxWidth(),
        )

        // 左侧切歌区（w-14 = 56dp 感应区 + 24dp 箭头）
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(56.dp)
                .height(30.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!disabled) {
                TitleArrow(
                    side = TrackNavSide.PREV,
                    enabled = canPrev,
                    previewSide = previewSide,
                    onPreviewChange = { previewSide = it },
                    onClick = onPrev,
                    alwaysShowArrows = alwaysShowArrows,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(56.dp)
                .height(30.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (!disabled) {
                TitleArrow(
                    side = TrackNavSide.NEXT,
                    enabled = canNext,
                    previewSide = previewSide,
                    onPreviewChange = { previewSide = it },
                    onClick = onNext,
                    alwaysShowArrows = alwaysShowArrows,
                )
            }
        }
    }
}

enum class TrackNavSide { PREV, NEXT }

@Composable
private fun TitleArrow(
    side: TrackNavSide,
    enabled: Boolean,
    previewSide: TrackNavSide?,
    onPreviewChange: (TrackNavSide?) -> Unit,
    onClick: () -> Unit,
    alwaysShowArrows: Boolean,
) {
    val colors = FoliaTheme.colors
    val currentPreview by rememberUpdatedState(onPreviewChange)
    val currentClick by rememberUpdatedState(onClick)
    val currentEnabled by rememberUpdatedState(enabled)
    if (!enabled) {
        // 上游渲染 null：没有对应曲目时箭头直接不画。
        return
    }
    val active = previewSide == side
    Box(
        modifier = Modifier
            .size(44.dp)
            .pointerInput(side) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    currentPreview(side)
                    var canceled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (hypot(
                                (change.position - down.position).x,
                                (change.position - down.position).y,
                            ) > 12f
                        ) {
                            canceled = true
                        }
                        if (!change.pressed) break
                    }
                    currentPreview(null)
                    if (!canceled && currentEnabled) currentClick()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (active) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                .alpha(if (alwaysShowArrows) 0.70f else 0.70f),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (side == TrackNavSide.PREV) FoliaIcons.ChevronLeft else FoliaIcons.ChevronRight,
                contentDescription = if (side == TrackNavSide.PREV) "上一首" else "下一首",
                tint = colors.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
