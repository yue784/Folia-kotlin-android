@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.folia.player.ui.screen.lattice

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.style.LatticeLyricsMath
import dev.folia.domain.model.BravaisWallHandoff
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.RadioCard
import dev.folia.domain.model.RadioCardRole
import dev.folia.domain.model.RadioMetrics
import dev.folia.domain.model.RadioTile
import dev.folia.domain.model.RadioWall
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.Track
import dev.folia.domain.model.WallPanMotion
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.feature.bravais.LocalBravaisHandoff
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.player.CapsuleSlotActions
import dev.folia.player.ui.player.monet.CubicBezierEasing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private val RadioSpring = LatticeLyricsMath.Spring(240f, 30f, 0.9f)
private val RadioFlipEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private val RadioTiltSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 320f)

/** 电台墙（对齐 major `RadioWall.tsx` + `RadioCard.tsx`）：正中大卡、两边弧列、拖拽/滚轮/键盘。 */
@Composable
fun LatticeRadioWall(
    tiles: List<LatticeTileUi>,
    currentTile: LatticeTileUi?,
    currentTrack: Track?,
    snapshotState: State<PlaybackSnapshot>,
    positionState: State<Long>,
    clock: State<Long>,
    settings: Map<String, String>,
    activeTheme: DomainFoliaTheme,
    subtitleSettings: SubtitleSettings,
    lyrics: ParsedLyrics?,
    wordColors: List<WordColor>,
    keywordColoringEnabled: Boolean,
    reducedMotion: Boolean,
    isDaylight: Boolean,
    lightsOn: Boolean,
    posterTintEnabled: Boolean,
    posterTintUseCustomColor: Boolean,
    posterTintColor: Color,
    posterTintIntensity: Float,
    isFm: Boolean,
    hidesUpcoming: Boolean,
    wrapsAround: Boolean,
    favoriteIds: Set<String>,
    slotActions: CapsuleSlotActions,
    realtime: StateFlow<RealtimeFrame>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: (LatticeTileUi) -> Unit,
    onPlayFromWall: (LatticeTileUi) -> Unit,
    onPlayFromWallResumeOnly: (LatticeTileUi) -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    onBack: () -> Unit,
    playing: Boolean,
    locateNonce: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val radioTiles = remember(tiles, currentTile?.queueIndex) {
        tiles.map { tile ->
            RadioTile(
                id = tile.id,
                index = tile.queueIndex,
                isNow = currentTile != null && tile.queueIndex == currentTile.queueIndex,
            )
        }
    }
    val tileByIndex = remember(tiles) { tiles.associateBy { it.queueIndex } }
    val nowKey = radioTiles.firstOrNull { it.isNow }?.id
    val range = remember(radioTiles, wrapsAround) { RadioWall.radioBrowseRange(radioTiles, wrapsAround) }
    val rangeMin = range.first
    val rangeMax = range.last

    var browse by remember(nowKey) { mutableIntStateOf(0) }
    var spanFrom by remember(nowKey) { mutableIntStateOf(0) }
    var spanTo by remember(nowKey) { mutableIntStateOf(0) }
    val safeBrowse = browse.coerceIn(rangeMin, rangeMax)
    val rail = remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var resting by remember { mutableStateOf(true) }
    var railLow by remember { mutableIntStateOf(0) }
    var railHigh by remember { mutableIntStateOf(0) }
    var seen by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun setBrowse(value: Int) {
        val next = value.coerceIn(rangeMin, rangeMax)
        browse = next
        spanFrom = min(spanFrom, next)
        spanTo = max(spanTo, next)
    }

    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val textMeasurer = rememberTextMeasurer()

    LaunchedEffect(tiles.map { it.id }, nowKey) {
        val queued = tiles.mapTo(HashSet()) { it.id }
        val next = seen.filter { it in queued }.toMutableSet()
        if (nowKey != null) next += nowKey
        if (next != seen) seen = next
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportW = maxWidth.value
        val viewportH = maxHeight.value
        if (viewportW <= 0f || viewportH <= 0f) return@BoxWithConstraints
        val metrics = remember(viewportW, viewportH) { RadioWall.metrics(viewportW, viewportH) }
        val anchor: Int? = if (nowKey != null) 0 else null
        val target = (anchor ?: 0) + safeBrowse
        val railValue = rail.floatValue
        val cursorLow = floor(railValue).toInt()
        val cursorHigh = ceil(railValue).toInt()

        // 上游 `useRadioWallHandoff`：进 Lattice 的 closing 段先不发牌，
        // 等主界面翻出、这一行开翻时一起发（对齐逐格翻牌交接的节奏）。
        val handoffSession = LocalBravaisHandoff.current.session
        val holdsDeal = handoffSession != null &&
            BravaisWallHandoff.resolveRole(
                handoffSession,
                BravaisWallHandoff.Side.LATTICE,
            ) == BravaisWallHandoff.Role.IN &&
            handoffSession.phase == BravaisWallHandoff.Phase.CLOSING

        var dealt by remember { mutableStateOf(false) }
        LaunchedEffect(metrics, holdsDeal) {
            if (holdsDeal) return@LaunchedEffect
            withFrameNanos { }
            dealt = true
        }
        var opening by remember { mutableStateOf(true) }
        LaunchedEffect(dealt) {
            if (dealt) {
                withFrameNanos { }
                opening = false
            }
        }
        var entering by remember { mutableStateOf(true) }
        LaunchedEffect(dealt, reducedMotion) {
            if (!dealt) return@LaunchedEffect
            if (reducedMotion) {
                entering = false
            } else {
                delay(1300)
                entering = false
            }
        }

        // 轨道停在目标上（拖动结束后带弹簧回弹）
        LaunchedEffect(target, dragging, reducedMotion) {
            if (dragging) return@LaunchedEffect
            if (reducedMotion) {
                rail.floatValue = target.toFloat()
                railLow = target
                railHigh = target
                resting = true
                return@LaunchedEffect
            }
            resting = false
            var value = rail.floatValue
            var velocity = 0f
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val dt = min(0.05f, max(0f, (now - last) / 1_000_000_000f))
                last = now
                val step = LatticeLyricsMath.stepSpring(
                    value = value,
                    velocity = velocity,
                    target = target.toFloat(),
                    delta = dt,
                    spring = RadioSpring,
                )
                value = step.value
                velocity = step.velocity
                rail.floatValue = value
                railLow = floor(value).toInt()
                railHigh = ceil(value).toInt()
                if (step.settled) {
                    rail.floatValue = target.toFloat()
                    railLow = target
                    railHigh = target
                    resting = true
                    break
                }
            }
            resting = true
        }
        LaunchedEffect(resting) {
            if (resting) {
                spanFrom = safeBrowse
                spanTo = safeBrowse
            }
        }

        val from = minOf(spanFrom, safeBrowse, if (dragging) minOf(cursorLow, 0) else safeBrowse)
        val to = maxOf(spanTo, safeBrowse, if (dragging) maxOf(cursorHigh, 0) else safeBrowse)
        val cards = remember(radioTiles, from, to, wrapsAround) {
            RadioWall.buildRadioBrowseCards(radioTiles, from, to, wrapsAround)
        }
        val cardsByOffset = remember(cards) { cards.associateBy { it.offset } }

        val compactScreen = viewportW < RadioWall.COMPACT_WIDTH
        val mobileScreen = viewportW <= 640f

        fun backToNow() {
            setBrowse(0)
            runCatching { focusRequester.requestFocus() }
        }

        // 定位钮
        var lastLocate by remember { mutableIntStateOf(locateNonce) }
        LaunchedEffect(locateNonce) {
            if (locateNonce != lastLocate) {
                lastLocate = locateNonce
                if (nowKey != null) backToNow()
            }
        }

        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> {
                            if (safeBrowse != 0) backToNow() else onBack()
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val step = if (event.key == Key.DirectionLeft) -1 else 1
                            val next = (safeBrowse + step).coerceIn(rangeMin, rangeMax)
                            if (next != safeBrowse) setBrowse(next)
                            true
                        }
                        Key.Enter -> {
                            val card = cardsByOffset[safeBrowse]
                            val tile = card?.let { tileByIndex[it.tile.index] }
                            if (tile != null) {
                                if (safeBrowse == 0 && card.tile.isNow) {
                                    onTogglePlayback()
                                } else {
                                    onPlay(tile)
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .pointerInput(viewportW, viewportH, reducedMotion, rangeMin, rangeMax, target) {
                    awaitPointerEventScope {
                        var pointerId: Long? = null
                        var down = Offset.Zero
                        var dragFrom = 0f
                        var active = false
                        var wheelSum = 0f
                        var wheelLastAt = 0L
                        var wheelLockedUntil = 0L
                        var lastTapAt = 0L
                        val stepPx = RadioWall.stepPx(metrics)
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            when (event.type) {
                                PointerEventType.Press -> {
                                    if (pointerId != null) continue
                                    val change = event.changes.firstOrNull() ?: continue
                                    pointerId = change.id.value
                                    down = change.position
                                    dragFrom = rail.floatValue
                                    active = false
                                }
                                PointerEventType.Move -> {
                                    val id = pointerId ?: continue
                                    val change = event.changes.firstOrNull { it.id.value == id } ?: continue
                                    val dx = change.position.x - down.x
                                    val dy = change.position.y - down.y
                                    if (!active && hypot(dx, dy) > 8f) active = true
                                    if (active) {
                                        if (!dragging) {
                                            dragging = true
                                            resting = false
                                        }
                                        val raw = dragFrom - dx / max(1f, stepPx)
                                        val low = rangeMin.toFloat()
                                        val high = rangeMax.toFloat()
                                        val rubber = when {
                                            raw < low -> low - (low - raw) * 0.3f
                                            raw > high -> high + (raw - high) * 0.3f
                                            else -> raw
                                        }
                                        rail.floatValue = rubber
                                        railLow = floor(rubber).toInt()
                                        railHigh = ceil(rubber).toInt()
                                        change.consume()
                                    }
                                }
                                PointerEventType.Release -> {
                                    val id = pointerId ?: continue
                                    val change = event.changes.firstOrNull { it.id.value == id } ?: continue
                                    pointerId = null
                                    if (active) {
                                        val dx = change.position.x - down.x
                                        val started = dragFrom.roundToInt()
                                        var next = rail.floatValue.roundToInt()
                                        if (abs(dx) > 48f && next == started) next -= sign(dx).toInt()
                                        dragging = false
                                        setBrowse(next)
                                        change.consume()
                                    }
                                    active = false
                                }
                                PointerEventType.Scroll -> {
                                    val change = event.changes.firstOrNull() ?: continue
                                    val delta = change.scrollDelta
                                    val at = change.uptimeMillis
                                    val raw = if (abs(delta.x) > abs(delta.y)) delta.x else delta.y
                                    if (at - wheelLastAt > 200L) wheelSum = 0f
                                    wheelLastAt = at
                                    if (at < wheelLockedUntil) {
                                        if (abs(raw) < 50f) wheelLockedUntil = at + 260L
                                        continue
                                    }
                                    wheelSum += raw
                                    if (abs(wheelSum) < 90f) continue
                                    val next = (safeBrowse + sign(wheelSum).toInt()).coerceIn(rangeMin, rangeMax)
                                    wheelSum = 0f
                                    wheelLockedUntil = at + 260L
                                    if (next != safeBrowse) setBrowse(next)
                                    change.consume()
                                }
                                else -> Unit
                            }
                        }
                    }
                },
        ) {
            RadioBackdrop(
                metrics = metrics,
                rail = railValue,
                anchor = anchor,
                word = if (isFm) "私人 FM" else "播放队列",
                playing = playing,
                reducedMotion = reducedMotion,
                realtime = realtime,
                isDaylight = isDaylight,
                theme = activeTheme,
                modifier = Modifier.fillMaxSize(),
            )

            // 台线（在卡下面画，从卡下沿垂到电台带）
            RadioStationLines(
                cards = cards,
                metrics = metrics,
                rail = railValue,
                visibleCheck = { card ->
                    val position = card.offset
                    (listOf(target, railLow, railHigh).any { at ->
                        listOf(0, -1, 1).any { step ->
                            RadioWall.cardInView(RadioWall.cardRect((position - at + step).toFloat(), metrics), metrics)
                        }
                    })
                },
                modifier = Modifier.fillMaxSize(),
            )

            for (card in cards) {
                val position = card.offset
                val visible = listOf(target, railLow, railHigh).any { at ->
                    listOf(0, -1, 1).any { step ->
                        RadioWall.cardInView(RadioWall.cardRect((position - at + step).toFloat(), metrics), metrics)
                    }
                }
                if (!visible) continue
                val tileUi = tileByIndex[card.tile.index] ?: continue
                val slot = position - target
                val entryDelay = if (opening) (max(0, position - rangeMin) * 0.08f) else 0f
                val revealed = !hidesUpcoming || card.role != RadioCardRole.UPCOMING || seen.contains(card.tile.id)
                val focused = slot == 0
                val isNow = card.tile.isNow
                val expanded = isNow && focused
                val isCurrent = tileUi.queueIndex == currentTile?.queueIndex && tileUi.id == currentTile.id
                val key = "${card.key}|${card.tile.id}|${card.offset}"
                androidx.compose.runtime.key(key) {
                    RadioCard(
                        card = card,
                        tileUi = tileUi,
                        slot = slot,
                        metrics = metrics,
                        railValue = railValue,
                        revealed = revealed,
                        focused = focused,
                        expanded = expanded,
                        isNow = isNow,
                        isCurrent = isCurrent,
                        opening = opening,
                        entryDelay = entryDelay,
                        resting = resting,
                        entering = entering,
                        dragging = dragging,
                        reducedMotion = reducedMotion,
                        viewportW = viewportW,
                        viewportH = viewportH,
                        snapshotState = snapshotState,
                        positionState = positionState,
                        clock = clock,
                        settings = settings,
                        activeTheme = activeTheme,
                        subtitleSettings = subtitleSettings,
                        lyrics = if (isCurrent) lyrics else null,
                        wordColors = wordColors,
                        keywordColoringEnabled = keywordColoringEnabled,
                        isDaylight = isDaylight,
                        lightsOn = lightsOn,
                        posterTintEnabled = posterTintEnabled,
                        posterTintUseCustomColor = posterTintUseCustomColor,
                        posterTintColor = posterTintColor,
                        posterTintIntensity = posterTintIntensity,
                        isFm = isFm,
                        favoriteIds = favoriteIds,
                        slotActions = slotActions,
                        loadCover = loadCover,
                        textMeasurer = textMeasurer,
                        onBrowse = { offset -> setBrowse(offset) },
                        onPlay = { onPlay(tileUi) },
                        onPlayFromWall = {
                            if (isNow) onPlayFromWallResumeOnly(tileUi) else onPlayFromWall(tileUi)
                        },
                        onTogglePlayback = onTogglePlayback,
                        onSeek = onSeek,
                        onOpenPlayer = onOpenPlayer,
                    )
                }
            }
        }
    }
}

@Composable
private fun RadioStationLines(
    cards: List<RadioCard>,
    metrics: RadioMetrics,
    rail: Float,
    visibleCheck: (RadioCard) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val ink = FoliaTheme.colors.primary
    val accent = FoliaTheme.colors.accent
    Canvas(modifier) {
        val scale = density
        for (card in cards) {
            if (!visibleCheck(card)) continue
            val rect = RadioWall.cardRect((card.offset - rail), metrics)
            val drop = RadioWall.stationDrop(rect, metrics)
            if (drop <= 0.5f) continue
            val theta = rect.rotate * PI.toFloat() / 180f
            val downX = -sin(theta)
            val downY = cos(theta)
            val startX = (rect.centerX + downX * rect.height / 2f) * scale
            val startY = (rect.centerY + downY * rect.height / 2f) * scale
            val endX = startX + downX * drop * scale
            val endY = startY + downY * drop * scale
            drawLine(
                color = ink.copy(alpha = 0.30f),
                start = Offset(startX, startY),
                end = Offset(endX, endY),
                strokeWidth = 1f * scale,
            )
            drawCircle(
                color = if (card.tile.isNow) accent else ink.copy(alpha = 0.62f),
                radius = 3f * scale,
                center = Offset(endX, endY),
            )
        }
    }
}

@Composable
private fun RadioCard(
    card: RadioCard,
    tileUi: LatticeTileUi,
    slot: Int,
    metrics: RadioMetrics,
    railValue: Float,
    revealed: Boolean,
    focused: Boolean,
    expanded: Boolean,
    isNow: Boolean,
    isCurrent: Boolean,
    opening: Boolean,
    entryDelay: Float,
    resting: Boolean,
    entering: Boolean,
    dragging: Boolean,
    reducedMotion: Boolean,
    viewportW: Float,
    viewportH: Float,
    snapshotState: State<PlaybackSnapshot>,
    positionState: State<Long>,
    clock: State<Long>,
    settings: Map<String, String>,
    activeTheme: DomainFoliaTheme,
    subtitleSettings: SubtitleSettings,
    lyrics: ParsedLyrics?,
    wordColors: List<WordColor>,
    keywordColoringEnabled: Boolean,
    isDaylight: Boolean,
    lightsOn: Boolean,
    posterTintEnabled: Boolean,
    posterTintUseCustomColor: Boolean,
    posterTintColor: Color,
    posterTintIntensity: Float,
    isFm: Boolean,
    favoriteIds: Set<String>,
    slotActions: CapsuleSlotActions,
    loadCover: suspend (Long, Int) -> Bitmap?,
    textMeasurer: TextMeasurer,
    onBrowse: (Int) -> Unit,
    onPlay: () -> Unit,
    onPlayFromWall: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val density = LocalDensity.current
    val colors = FoliaTheme.colors
    // 位置与尺寸逐帧由轨道插值
    val rect = remember(slot, railValue, metrics) {
        RadioWall.cardRect(card.offset - railValue, metrics)
    }
    val rest = remember(slot, metrics) { RadioWall.cardRect(slot.toFloat(), metrics) }

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var touchOpen by remember { mutableStateOf(false) }
    val chromeRevealed = expanded && (hovered || touchOpen)

    // 入场 / 出场
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (reducedMotion) {
            entered = true
        } else {
            if (opening && entryDelay > 0f) delay((entryDelay * 1000f).toLong())
            entered = true
        }
    }
    val entranceSpec = spring<Float>(dampingRatio = 0.9f, stiffness = 240f)
    val enterP by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else entranceSpec,
        label = "radio-enter",
    )
    val poseY = if (opening) (1f - enterP) * 48f else 0f
    val poseScale = if (opening) 0.92f + 0.08f * enterP else 1f
    val poseAlpha = enterP

    // 翻牌揭开
    var revealStage by remember { mutableStateOf(if (revealed) "done" else "back") }
    LaunchedEffect(revealed, reducedMotion) {
        if (!revealed) {
            revealStage = "back"
        } else if (revealStage == "back") {
            if (reducedMotion) {
                revealStage = "flip"
                revealStage = "done"
            } else {
                delay(950)
                revealStage = "flip"
                delay(550)
                revealStage = "done"
            }
        }
    }
    val flipReady = revealStage != "back" || reducedMotion
    val flipTarget = if (revealed && flipReady) 0f else 180f
    val flipAngle by animateFloatAsState(
        targetValue = flipTarget,
        animationSpec = if (reducedMotion) tween(0) else tween(550, easing = RadioFlipEase),
        label = "radio-flip",
    )

    // 升为正在播时的半圈翻牌
    var previousRole by remember { mutableStateOf<RadioCardRole?>(null) }
    val spin = remember { Animatable(0f) }
    LaunchedEffect(card.role, revealed) {
        val prev = previousRole
        previousRole = card.role
        if (revealed && card.role == RadioCardRole.NOW && prev != null && prev != RadioCardRole.NOW && !reducedMotion) {
            val edge = 90f * if (prev == RadioCardRole.PLAYED) 1f else -1f
            spin.animateTo(edge, tween(260, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)))
            spin.snapTo(-edge)
            spin.animateTo(0f, tween(300, easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)))
        }
    }

    // 指针倾斜
    var tiltXTarget by remember { mutableFloatStateOf(0f) }
    var tiltYTarget by remember { mutableFloatStateOf(0f) }
    var pressScaleTarget by remember { mutableFloatStateOf(1f) }
    val tiltX by animateFloatAsState(tiltXTarget, RadioTiltSpring, label = "tilt-x")
    val tiltY by animateFloatAsState(tiltYTarget, RadioTiltSpring, label = "tilt-y")
    val tiltScale by animateFloatAsState(pressScaleTarget, RadioTiltSpring, label = "tilt-scale")

    // 展开停稳 + 歌词
    var expansionSettled by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, reducedMotion) {
        if (!expanded) {
            expansionSettled = false
        } else if (reducedMotion) {
            expansionSettled = true
        } else {
            delay(1000)
            expansionSettled = true
        }
    }
    val rests = resting && !entering
    val showsLyrics = expanded && expansionSettled && rests && !dragging && isCurrent && lyrics != null && lyrics.lines.isNotEmpty()

    // 取样与封面
    val sampleBitmap by rememberLoadedCover(tileUi.albumId, tileUi.coverUrl, 96, loadCover)
    val sampleKey = "${tileUi.coverUrl ?: tileUi.albumId}:96"
    val sample = rememberCoverSample(sampleKey, sampleBitmap)
    val tint = sample?.color ?: fallbackRadioTint(tileUi.id)
    val coverSize = remember(rest.width) {
        min(1024, max(128, ceil(max(rest.width, rest.height) * density.density).toInt()))
    }
    val coverBitmap by rememberLoadedCover(tileUi.albumId, tileUi.coverUrl, coverSize, loadCover)

    val shade = if (isDaylight) Color.White else Color.Black
    val isBack = flipAngle > 90f
    // RadioWall.css：文案与控制条的位置只在 @media (max-width:640px) 里按窗口宽切换（不看卡宽）。
    val mobileScreen = viewportW <= 640f

    val quickRevealed = hovered || expanded
    val cw = rect.width
    val ch = rect.height
    val marksColor = colors.primary.copy(alpha = 0.40f)
    // 卡面压暗：普通 / 展开两套渐变交叉淡入 520ms（RadioWall.css `.lattice-poster-shade::before/::after`）。
    val shadeExpanded by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(520),
        label = "radio-shade",
    )
    // 听过的卡灰化：grayscale(.85) brightness(.8)，浏览到正中或指针悬停时恢复（400ms ease）。
    val playedDim by animateFloatAsState(
        targetValue = if (card.role == RadioCardRole.PLAYED && !focused && !hovered) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(400),
        label = "radio-played",
    )

    Layout(
        modifier = Modifier.zIndex(20f - min(19f, abs(slot).toFloat() * 4f)),
        content = {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                rotationZ = rect.rotate
                translationY = poseY * density.density
                scaleX = poseScale
                scaleY = poseScale
                alpha = poseAlpha
            }
            .semantics {
                if (!expanded) role = Role.Button
                contentDescription = if (revealed) "${tileUi.title} · ${tileUi.artist}" else "接下来的歌，还没揭晓"
            }
            .hoverable(interaction)
            .pointerInput(reducedMotion, expanded, isNow) {
                if (reducedMotion) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        when (event.type) {
                            PointerEventType.Move, PointerEventType.Enter -> {
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val nx = ((change.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                                val ny = ((change.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                                val maxDeg = if (expanded) 2.5f else 7f
                                tiltYTarget = nx * maxDeg
                                tiltXTarget = -ny * maxDeg
                                pressScaleTarget = if (expanded) 0.995f else 0.98f
                            }
                            PointerEventType.Press -> {
                                pressScaleTarget = if (expanded) 0.99f else 0.97f
                            }
                            PointerEventType.Release, PointerEventType.Exit -> {
                                tiltXTarget = 0f
                                tiltYTarget = 0f
                                pressScaleTarget = 1f
                            }
                            else -> Unit
                        }
                    }
                }
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    if (expanded) {
                        touchOpen = !touchOpen
                    } else if (!focused) {
                        onBrowse(card.offset)
                    }
                },
                onDoubleClick = {
                    if (focused) onPlayFromWall() else onBrowse(card.offset)
                },
            ),
    ) {
        // 四角标记（不随倾斜）
        Canvas(Modifier.matchParentSize()) {
            // `.lattice-radio-card-marks { inset: -8px }`：角线在卡外 8px 处，向两边各伸 10px。
            val arm = 10.dp.toPx()
            val inset = -8.dp.toPx()
            val stroke = 1.dp.toPx()
            val w = size.width
            val h = size.height
            fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                drawLine(marksColor, Offset(x, y), Offset(x + dx * arm, y), stroke)
                drawLine(marksColor, Offset(x, y), Offset(x, y + dy * arm), stroke)
            }
            corner(inset, inset, 1f, 1f)
            corner(w - inset, inset, -1f, 1f)
            corner(inset, h - inset, 1f, -1f)
            corner(w - inset, h - inset, -1f, -1f)
        }

        // 倾斜层（flat 透视）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationX = tiltX
                    rotationY = tiltY
                    scaleX = tiltScale
                    scaleY = tiltScale
                    cameraDistance = 12f * density.density
                },
            contentAlignment = Alignment.Center,
        ) {
            // 翻牌层
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationY = if (isBack) flipAngle - 180f else flipAngle + spin.value
                        cameraDistance = 12f * density.density
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
                    },
            ) {
                if (!isBack) {
                    // 正面
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .drawWithCache {
                                val paint = Paint()
                                val matrix = ColorMatrix()
                                paint.colorFilter = ColorFilter.colorMatrix(matrix)
                                val layerBounds = Rect(0f, 0f, size.width, size.height)
                                onDrawWithContent {
                                    val dim = playedDim
                                    if (dim <= 0.001f) {
                                        drawContent()
                                    } else {
                                        matrix.setToSaturation(1f - 0.85f * dim)
                                        val b = 1f - 0.2f * dim
                                        matrix.timesAssign(
                                            ColorMatrix(
                                                floatArrayOf(
                                                    b, 0f, 0f, 0f, 0f,
                                                    0f, b, 0f, 0f, 0f,
                                                    0f, 0f, b, 0f, 0f,
                                                    0f, 0f, 0f, 1f, 0f,
                                                ),
                                            ),
                                        )
                                        val canvas = drawContext.canvas
                                        canvas.saveLayer(layerBounds, paint)
                                        drawContent()
                                        canvas.restore()
                                    }
                                }
                            },
                    ) {
                        LatticeCoverImage(coverBitmap, tileUi.id, Modifier.fillMaxSize())

                        // 遮罩：普通 / 展开两套渐变按 shadeExpanded 交叉淡入
                        val expandedShade = shadeExpanded
                        if (expandedShade < 0.999f) {
                            val a = 1f - expandedShade
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0.34f to shade.copy(alpha = 0.05f * a),
                                        0.56f to shade.copy(alpha = 0.24f * a),
                                        1f to shade.copy(alpha = 0.92f * a),
                                    ),
                                ),
                            )
                        }
                        if (expandedShade > 0.001f) {
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.54f to Color.Transparent,
                                        0.70f to shade.copy(alpha = 0.26f * expandedShade),
                                        0.86f to shade.copy(alpha = 0.62f * expandedShade),
                                        1f to shade.copy(alpha = 0.86f * expandedShade),
                                    ),
                                ),
                            )
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.horizontalGradient(
                                        0f to shade.copy(alpha = 0.88f * expandedShade),
                                        0.52f to shade.copy(alpha = 0.50f * expandedShade),
                                        1f to shade.copy(alpha = 0.08f * expandedShade),
                                    ),
                                ),
                            )
                        }

                        // 叠色（CSS：当前 / 聚焦 / 悬停 / 熄灯时归零）
                        val tintsAlpha = if (posterTintEnabled && lightsOn && !isCurrent && !focused && !hovered && !expanded) {
                            posterTintIntensity * if (isDaylight) 0.72f else 1f
                        } else 0f
                        if (tintsAlpha > 0f) {
                            if (posterTintUseCustomColor) {
                                Box(Modifier.fillMaxSize().background(posterTintColor.copy(alpha = tintsAlpha)))
                            } else {
                                val c1 = mixColor(Color(activeTheme.background), Color(activeTheme.accent), 0.22f)
                                val c2 = mixColor(Color(activeTheme.background), Color(activeTheme.secondary), 0.16f)
                                Box(
                                    Modifier.fillMaxSize().background(
                                        Brush.linearGradient(
                                            listOf(c1.copy(alpha = tintsAlpha), c2.copy(alpha = tintsAlpha)),
                                            start = Offset(0f, 0f),
                                            end = Offset(1f, 1f),
                                        ),
                                    ),
                                )
                            }
                        }
                        if (quickRevealed && revealed) {
                            LatticeQuickActions(
                                tile = tileUi,
                                expanded = expanded,
                                widthDp = rest.width,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(
                                        top = if (expanded) 22.dp else 14.dp,
                                        end = if (expanded) 22.dp else 14.dp,
                                    ),
                            )
                        }

                        if (showsLyrics) {
                            LatticeLyricsLayer(
                                lyrics = lyrics,
                                theme = activeTheme,
                                subtitleTheme = activeTheme,
                                showTranslation = subtitleSettings.visible &&
                                    subtitleSettings.contentMode != dev.folia.domain.model.SubtitleContentMode.ROMANIZATION,
                                romanization = subtitleSettings.visible &&
                                    subtitleSettings.contentMode == dev.folia.domain.model.SubtitleContentMode.ROMANIZATION,
                                wordColors = wordColors,
                                keywordColoringEnabled = keywordColoringEnabled,
                                reducedMotion = reducedMotion,
                                clock = clock,
                                radio = true,
                                cardWidthDp = rest.width,
                                viewportWidthDp = viewportW,
                                title = tileUi.title,
                                artist = tileUi.artist,
                                modifier = Modifier.align(Alignment.TopStart),
                            )
                        } else if (expanded) {
                            val useCompact = mobileScreen
                            PosterCopy(
                                title = tileUi.title,
                                artist = tileUi.artist,
                                rectWidth = rest.width,
                                viewportWidth = viewportW,
                                expanded = true,
                                radio = true,
                                textMeasurer = textMeasurer,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(
                                        start = if (useCompact) 20.dp else 32.dp,
                                        end = if (useCompact) 72.dp else 100.dp,
                                        top = if (useCompact) 56.dp else 74.dp,
                                    ),
                            )
                        } else {
                            PosterCopy(
                                title = tileUi.title,
                                artist = tileUi.artist,
                                rectWidth = rest.width,
                                viewportWidth = viewportW,
                                expanded = false,
                                radio = true,
                                textMeasurer = textMeasurer,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 17.dp, end = 17.dp, bottom = 17.dp),
                            )
                        }

                        if (focused && !isNow && revealed) {
                            val hintSize = clampF(rest.width * 0.12f, 36f, 64f)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = (rest.width * 0.06f).dp, bottom = (rest.width * 0.06f).dp)
                                    .size(hintSize.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary)
                                    .clickable(onClick = onPlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    FoliaIcons.PlayArrow,
                                    contentDescription = "播放",
                                    tint = Color(activeTheme.background),
                                    modifier = Modifier.size((hintSize * 0.42f).dp),
                                )
                            }
                        }

                        if (isCurrent) {
                            // CSS：电台当前卡自身不画强调色描边（由正中放大与台线表达）
                        }

                        if (expanded) {
                            val compactControls = mobileScreen
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(
                                        start = if (compactControls) 18.dp else 32.dp,
                                        end = if (compactControls) 14.dp else 24.dp,
                                        bottom = if (compactControls) 18.dp else 28.dp,
                                    ),
                            ) {
                                LatticePlaybackControls(
                                    tile = tileUi,
                                    snapshot = snapshotState.value,
                                    isCurrent = isCurrent,
                                    revealed = chromeRevealed,
                                    currentTimeMs = positionState.value,
                                    favoriteIds = favoriteIds,
                                    settings = settings,
                                    isFm = isFm,
                                    slotActions = slotActions,
                                    onPlay = onPlay,
                                    onTogglePlayback = onTogglePlayback,
                                    onSeek = onSeek,
                                    onOpenPlayer = onOpenPlayer,
                                    radio = true,
                                    cardWidthDp = rest.width,
                                    viewportWidthDp = viewportW,
                                )
                            }
                        }
                        // 熄灯层：盖住整张卡（含角标、文案、控制条），正在播放那张不熄。
                        if (!lightsOn && !isCurrent) {
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)))
                        }
                    }
                } else {
                    RadioCardBack(
                        tile = tileUi,
                        tint = tint,
                        veilBitmap = sample?.veil,
                        coverBitmap = coverBitmap,
                        hovered = hovered,
                        revealed = revealed,
                        reducedMotion = reducedMotion,
                        cardWidthDp = rest.width,
                        density = density.density,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
        },
        ) { measurables, constraints ->
            // 与海报墙同一套世界放置：固定尺寸测量后按世界坐标放，不受父级最大约束夹窄。
            val px = density.density
            val wPx = (cw * px).roundToInt().coerceAtLeast(1)
            val hPx = (ch * px).roundToInt().coerceAtLeast(1)
            val placeables = measurables.map { it.measure(Constraints.fixed(wPx, hPx)) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach {
                    it.place((rect.x * px).roundToInt(), (rect.y * px).roundToInt())
                }
            }
        }
}

@Composable
private fun RadioCardBack(
    tile: LatticeTileUi,
    tint: Color,
    veilBitmap: ImageBitmap?,
    coverBitmap: Bitmap?,
    hovered: Boolean,
    revealed: Boolean,
    reducedMotion: Boolean,
    cardWidthDp: Float,
    density: Float,
    modifier: Modifier = Modifier,
) {
    val cw = cardWidthDp
    val highlight = mixColor(tint, Color.White, 0.45f).copy(alpha = 0.82f)
    val topColor = mixColor(tint, Color.Black, 0.30f)
    val bottomColor = mixColor(tint, Color.Black, 0.68f)
    val revealOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    // 模糊封面淡入 600ms（`.lattice-radio-veil`）。
    var veilIn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { veilIn = true }
    val veilAlpha by animateFloatAsState(
        targetValue = if (veilIn) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(600),
        label = "radio-veil",
    )
    // 真封面在揭开窗口里淡入 850ms（`.lattice-radio-unveil`）。
    val unveilAlpha by animateFloatAsState(
        targetValue = if (revealed && !reducedMotion && coverBitmap != null) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(850, easing = revealOut),
        label = "radio-unveil",
    )
    // 背面悬停提亮：brightness(1.08) saturate(1.06)，300ms。
    val hoverLift by animateFloatAsState(
        targetValue = if (hovered && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(300),
        label = "radio-back-hover",
    )
    // 打码条：标题条 620ms、字 700ms(90ms 延迟)；歌手条 620ms(70ms 延迟)、字 700ms(150ms 延迟)。
    var titleTextOn by remember { mutableStateOf(revealed) }
    var artistBarOn by remember { mutableStateOf(revealed) }
    var artistTextOn by remember { mutableStateOf(revealed) }
    LaunchedEffect(revealed, reducedMotion) {
        if (!revealed) {
            titleTextOn = false
            artistBarOn = false
            artistTextOn = false
            return@LaunchedEffect
        }
        if (reducedMotion) {
            titleTextOn = true
            artistBarOn = true
            artistTextOn = true
            return@LaunchedEffect
        }
        titleTextOn = false
        artistBarOn = false
        artistTextOn = false
        launch {
            delay(90)
            titleTextOn = true
        }
        launch {
            delay(70)
            artistBarOn = true
        }
        launch {
            delay(150)
            artistTextOn = true
        }
    }
    val titleBar by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(620, easing = revealOut),
        label = "radio-title-bar",
    )
    val titleText by animateFloatAsState(
        targetValue = if (titleTextOn) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(700, easing = revealOut),
        label = "radio-title-text",
    )
    val artistBar by animateFloatAsState(
        targetValue = if (artistBarOn) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(620, easing = revealOut),
        label = "radio-artist-bar",
    )
    val artistText by animateFloatAsState(
        targetValue = if (artistTextOn) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(700, easing = revealOut),
        label = "radio-artist-text",
    )
    Box(
        modifier = modifier
            .background(Brush.linearGradient(listOf(topColor, bottomColor)))
            .clipToBounds()
            .drawWithCache {
                val paint = Paint()
                val matrix = ColorMatrix()
                paint.colorFilter = ColorFilter.colorMatrix(matrix)
                val layerBounds = Rect(0f, 0f, size.width, size.height)
                onDrawWithContent {
                    val lift = hoverLift
                    if (lift <= 0.001f) {
                        drawContent()
                    } else {
                        matrix.setToSaturation(1f + 0.06f * lift)
                        val b = 1f + 0.08f * lift
                        matrix.timesAssign(
                            ColorMatrix(
                                floatArrayOf(
                                    b, 0f, 0f, 0f, 0f,
                                    0f, b, 0f, 0f, 0f,
                                    0f, 0f, b, 0f, 0f,
                                    0f, 0f, 0f, 1f, 0f,
                                ),
                            ),
                        )
                        val canvas = drawContext.canvas
                        canvas.saveLayer(layerBounds, paint)
                        drawContent()
                        canvas.restore()
                    }
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(highlight, Color.Transparent),
                        center = Offset(cw * 0.66f * density, cw * 0.32f * density),
                        radius = cw * 0.62f * density,
                    ),
                ),
        )
        if (veilBitmap != null) {
            // veil / unveil 都是 inset:-12%（比卡面大一圈，放大后边缘过渡落在卡外）。
            Image(
                bitmap = veilBitmap,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.24f
                        scaleY = 1.24f
                        alpha = veilAlpha
                    },
                contentScale = ContentScale.Crop,
            )
        }
        if (coverBitmap != null && unveilAlpha > 0.001f) {
            Image(
                bitmap = coverBitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.24f
                        scaleY = 1.24f
                        alpha = unveilAlpha
                    },
                contentScale = ContentScale.Crop,
            )
        }
        // 棱纹玻璃：竖向的细亮线与暗线（白 10% 1px / 透明 / 黑 12% / 14px 周期），再从 45% 往下压暗。
        Canvas(Modifier.fillMaxSize()) {
            val step = 14f * density
            val white = 1f * density
            val dark = 6f * density
            var x = 0f
            while (x < size.width) {
                drawRect(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(x, 0f),
                    size = Size(white, size.height),
                )
                drawRect(
                    color = Color.Black.copy(alpha = 0.12f),
                    topLeft = Offset(x + 7f * density, 0f),
                    size = Size(dark, size.height),
                )
                x += step
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.45f),
                ),
                size = size,
            )
        }

        // 两行打码条
        val cq = cw
        val leftRight = cq * 0.085f
        val bottom = cq * 0.09f
        val gap = cq * 0.03f
        val titleH = cq * 0.08f
        val artistH = cq * 0.036f
        val (titlePct, artistPct) = RadioWall.redactionWidths(tile.title, tile.artist)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = leftRight.dp, end = leftRight.dp, bottom = bottom.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap.dp),
            ) {
                RedactionLine(
                    text = tile.title,
                    textWidthFraction = (titlePct / 100f).coerceIn(0f, 1f),
                    lineHeightDp = titleH,
                    fontSizePx = cq * 0.054f,
                    density = density,
                    textProgress = titleText,
                    barProgress = titleBar,
                    title = true,
                )
                RedactionLine(
                    text = tile.artist,
                    textWidthFraction = (artistPct / 100f).coerceIn(0f, 1f),
                    lineHeightDp = artistH,
                    fontSizePx = cq * 0.026f,
                    density = density,
                    textProgress = artistText,
                    barProgress = artistBar,
                    title = false,
                )
            }
        }
    }
}

@Composable
private fun RedactionLine(
    text: String,
    textWidthFraction: Float,
    lineHeightDp: Float,
    fontSizePx: Float,
    density: Float,
    textProgress: Float,
    barProgress: Float,
    title: Boolean,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(textWidthFraction)
            .height(lineHeightDp.dp),
    ) {
        // 底层打码条
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = size.width * barProgress }
                .background(Color.White.copy(alpha = if (title) 0.90f else 0.50f)),
        )
        // 文字：从右往左裁出
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    clipRect(left = 0f, top = 0f, right = size.width * textProgress, bottom = size.height) {
                        this@drawWithContent.drawContent()
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = text,
                color = Color.White.copy(alpha = if (title) 0.92f else 0.58f),
                fontSize = cssPxToSp(fontSizePx, androidx.compose.ui.unit.Density(density)),
                fontWeight = FontWeight.SemiBold,
                letterSpacing = cssPxToSp(fontSizePx * 0.02f, androidx.compose.ui.unit.Density(density)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 电台背景：电波 / 刻度 / 指针 / 图形 / 轨道 / 频谱
// ---------------------------------------------------------------------------

@Composable
private fun RadioBackdrop(
    metrics: RadioMetrics,
    rail: Float,
    anchor: Int?,
    word: String,
    playing: Boolean,
    reducedMotion: Boolean,
    realtime: StateFlow<RealtimeFrame>,
    isDaylight: Boolean,
    theme: DomainFoliaTheme,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val ink = colors.primary
    val accent = colors.accent
    val density = LocalDensity.current
    val center = remember(metrics) { RadioWall.waveCenter(metrics) }
    val cardTop = metrics.centerY - metrics.nowSize / 2f
    val upperRings = remember(metrics) { RadioWall.upperRings(metrics) }
    val dialRadius = center.second - (cardTop - 47f) - 6f
    val dialHalf = min(metrics.width * 0.2f, 300f)
    val dialLeft = metrics.centerX - dialHalf
    val needleBottom = cardTop - 12f
    val needleLength = max(48f, min(128f, cardTop * 0.55f))
    val needleTop = needleBottom - needleLength
    val needlePivot = center.second - needleTop
    val turn = -rail * RadioWall.WAVE_TURN_DEG

    Box(modifier = modifier.clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) {
            val s = density.density
            val cx = center.first * s
            val cy = center.second * s

            // 电波（同心圆、点、轨道）
            rotate(degrees = turn, pivot = Offset(cx, cy)) {
                // 电台带
                drawCircle(
                    color = ink.copy(alpha = 0.24f),
                    radius = RadioWall.stationRadius(metrics) * s,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1f * s),
                )
                val waveScales = floatArrayOf(0.62f, 0.78f, 0.9f, 1.12f, 1.26f, 1.44f)
                val orbitDots = arrayOf(
                    floatArrayOf(-21f, 9f, 30f),
                    floatArrayOf(-34f, -14f, 18f),
                    floatArrayOf(-26f, 3f, 24f, 38f),
                    floatArrayOf(-38f, -8f, 14f),
                    floatArrayOf(-30f, -17f, 27f),
                    floatArrayOf(-24f, 6f, 33f),
                )
                waveScales.forEachIndexed { index, scale ->
                    val r = metrics.radius * scale * s
                    drawCircle(
                        color = ink.copy(alpha = if (index % 2 == 0) 0.13f else 0.09f),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(
                            width = 1.5f * s,
                            pathEffect = if (index % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(2f * s, 10f * s)) else null,
                        ),
                    )
                    orbitDots.getOrNull(index)?.forEachIndexed { dot, deg ->
                        val angle = deg * PI.toFloat() / 180f
                        val px = cx + r * sin(angle)
                        val py = cy - r * cos(angle)
                        val isAccent = index == 0 && dot == 0
                        drawCircle(
                            color = if (isAccent) accent else ink.copy(alpha = if (dot == 1) 0.60f else 0.42f),
                            radius = (if (dot == 1) 4f else 2.5f) * s,
                            center = Offset(px, py),
                        )
                    }
                }
                // 上半屏轨道
                val ringDots = arrayOf(
                    floatArrayOf(-9f, 13f),
                    floatArrayOf(-14f, 4f, 17f),
                    floatArrayOf(-6f, 11f),
                )
                upperRings.forEachIndexed { index, radius ->
                    val r = radius * s
                    drawCircle(
                        color = ink.copy(alpha = if (index % 2 == 1) 0.14f else 0.09f),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(
                            width = if (index % 2 == 1) 1.5f * s else 1f * s,
                            pathEffect = if (index % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(2f * s, 10f * s)) else null,
                        ),
                    )
                    ringDots.getOrNull(index)?.forEachIndexed { dot, deg ->
                        val angle = deg * PI.toFloat() / 180f
                        drawCircle(
                            color = ink.copy(alpha = if (dot == 1) 0.60f else 0.42f),
                            radius = (if (dot == 1) 3.5f else 2f) * s,
                            center = Offset(cx + r * sin(angle), cy - r * cos(angle)),
                        )
                    }
                }
            }

            // 刻度窗（上半部分，随同心圆转动）
            if (cardTop > 0f) {
                clipRect(0f, 0f, size.width, cardTop * s) {
                    rotate(degrees = turn, pivot = Offset(cx, cy)) {
                        val tickStep = 16.65f * s
                        drawCircle(
                            color = ink.copy(alpha = 0.30f),
                            radius = dialRadius * s,
                            center = Offset(cx, cy),
                            style = Stroke(
                                width = 6f * s,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.25f * s, tickStep - 1.25f * s)),
                            ),
                        )
                        drawCircle(
                            color = ink.copy(alpha = 0.42f),
                            radius = dialRadius * s,
                            center = Offset(cx, cy),
                            style = Stroke(
                                width = 12f * s,
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(1.25f * s, tickStep * 4f - 1.25f * s),
                                ),
                            ),
                        )
                    }
                }
            }

            // 指针
            if (anchor != null) {
                val nowX = RadioWall.cardRect(anchor - rail, metrics).centerX - metrics.centerX
                val angle = asin(clampF(nowX / max(1f, needlePivot), -1f, 1f)) * 180f / PI.toFloat()
                val solid = dialHalf * 0.56f
                val opacity = if (abs(nowX) <= solid) 1f else max(0f, 1f - (abs(nowX) - solid) / max(1f, dialHalf - solid))
                if (opacity > 0.01f) {
                    rotate(degrees = angle, pivot = Offset(cx, cy)) {
                        val topY = needleTop * s
                        val bottomY = needleBottom * s
                        drawLine(
                            color = accent.copy(alpha = opacity),
                            start = Offset(cx, topY),
                            end = Offset(cx, bottomY),
                            strokeWidth = 2f * s,
                        )
                        val path = Path().apply {
                            moveTo(cx, topY - 6f * s)
                            lineTo(cx - 5.5f * s, topY + 1f * s)
                            lineTo(cx + 5.5f * s, topY + 1f * s)
                            close()
                        }
                        drawPath(path, accent.copy(alpha = opacity))
                    }
                }
            }

            // 图形：发射点圆环、斜线、横线、刻度
            val mobile = metrics.width <= 640f
            val txSize = metrics.height * if (mobile) 0.30f else 0.44f
            val txLeft = metrics.width * if (mobile) -0.10f else 0.035f
            val txTop = -metrics.height * if (mobile) 0.06f else 0.09f
            val tcx = (txLeft + txSize / 2f) * s
            val tcy = (txTop + txSize / 2f) * s
            val tR = txSize / 2f * s
            drawCircle(
                color = ink.copy(alpha = 0.22f),
                radius = tR,
                center = Offset(tcx, tcy),
                style = Stroke(width = 1.5f * s),
            )
            drawCircle(
                color = ink.copy(alpha = 0.22f),
                radius = tR * 0.34f,
                center = Offset(tcx, tcy),
                style = Stroke(width = 1.5f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * s, 4f * s))),
            )
            drawCircle(
                color = accent,
                radius = tR * 0.12f,
                center = Offset(tcx, tcy),
            )

            if (!mobile) {
                // 横杠
                val barLeft = metrics.width * 0.75f * s
                val barTop = metrics.height * 0.94f * s
                val barWidth = min(metrics.width * 0.32f, 460f) * s
                rotate(degrees = -9f, pivot = Offset(barLeft, barTop)) {
                    drawRect(
                        color = ink.copy(alpha = 0.62f),
                        topLeft = Offset(barLeft, barTop),
                        size = Size(barWidth, 7f * s),
                    )
                }
                // 强调色短杠
                val tickLeft = (metrics.width * 0.75f + 22f) * s
                val tickTop = (metrics.height * 0.94f - 24f) * s
                rotate(degrees = -9f, pivot = Offset(tickLeft, tickTop)) {
                    drawRect(
                        color = accent,
                        topLeft = Offset(tickLeft, tickTop),
                        size = Size(40f * s, 7f * s),
                    )
                }
                // 斜线块
                val hatchSize = 56f * s
                val hatchLeft = (metrics.width - metrics.width * 0.09f) * s - hatchSize
                val hatchTop = metrics.height * 0.145f * s
                // repeating-linear-gradient 的 9px 是垂直于条纹的周期；斜线按水平间距换算。
                val hatchStep = 9f * s * 1.41421356f
                canvasHatch(
                    left = hatchLeft,
                    top = hatchTop,
                    size = hatchSize,
                    step = hatchStep,
                    color = ink.copy(alpha = 0.42f),
                    stroke = 2f * s,
                )
            }
        }

        // 发射点的圆形频谱（叠在发射点上）
        val mobile = metrics.width <= 640f
        val txSize = metrics.height * if (mobile) 0.30f else 0.44f
        val txLeft = metrics.width * if (mobile) -0.10f else 0.035f
        val txTop = -metrics.height * if (mobile) 0.06f else 0.09f
        RadioSpectrum(
            sizeDp = txSize,
            realtime = realtime,
            playing = playing && !reducedMotion,
            reducedMotion = reducedMotion,
            modifier = Modifier
                .offset { IntOffset((txLeft * density.density).roundToInt(), (txTop * density.density).roundToInt()) }
                .size(txSize.dp),
        )

        // 轨道 / 信号包 / 电波涟漪
        RadioOrbits(
            metrics = metrics,
            rail = rail,
            playing = playing && !reducedMotion,
            reducedMotion = reducedMotion,
            realtime = realtime,
            modifier = Modifier.fillMaxSize(),
        )

        // 左下角淡字
        val wordPx = if (mobile) 56f else clampF(metrics.height * 0.13f, 56f, 160f)
        Text(
            text = word,
            color = ink.copy(alpha = 0.06f),
            fontSize = cssPxToSp(wordPx, density),
            fontWeight = FontWeight.Black,
            letterSpacing = cssPxToSp(-wordPx * 0.03f, density),
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = (metrics.width * 0.03f).dp, bottom = (metrics.height * 0.02f).dp),
        )
    }
}

private fun DrawScope.canvasHatch(left: Float, top: Float, size: Float, step: Float, color: Color, stroke: Float) {
    clipRect(left, top, left + size, top + size) {
        var x = left - size
        while (x < left + size) {
            drawLine(
                color = color,
                start = Offset(x, top + size),
                end = Offset(x + size, top),
                strokeWidth = stroke,
            )
            x += step
        }
    }
}

/** 发射点的 36 条径向频谱（`RadioSpectrum.tsx`）。 */
@Composable
private fun RadioSpectrum(
    sizeDp: Float,
    realtime: StateFlow<RealtimeFrame>,
    playing: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val ink = FoliaTheme.colors.primary
    val levels = remember { FloatArray(36) }
    var tick by remember { mutableIntStateOf(0) }
    val pxDensity = LocalDensity.current.density
    LaunchedEffect(playing, reducedMotion) {
        if (reducedMotion) {
            levels.fill(0f)
            tick++
            return@LaunchedEffect
        }
        while (true) {
            val frame = withFrameNanos { it }
            val data: FloatArray = run {
                val bands = realtime.value.bands
                if (bands.isNotEmpty()) {
                    bands.toFloatArray()
                } else {
                    val rf = realtime.value
                    FloatArray(12) { i ->
                        when {
                            i < 4 -> rf.bass
                            i < 8 -> rf.mid
                            else -> rf.treble
                        }
                    }
                }
            }
            val low = 0
            val high = max(low + 1, floor(data.size * 0.45f).toInt())
            for (i in 0 until 36) {
                val freq = abs(1f - (i / 36f) * 2f)
                val pos = freq.toDouble().pow(1.6).toFloat()
                val bin = min(high - 1, low + floor(pos * (high - low)).toInt())
                val v = if (playing) (data[bin] + data[min(high - 1, bin + 1)]) / 2f else 0f
                val target = v.coerceIn(0f, 1f).toDouble().pow(1.7).toFloat()
                val delta = target - levels[i]
                levels[i] += delta * (if (delta > 0) 0.45f else 0.12f)
            }
            tick++
            if (!playing) {
                // 缩回静止后停下
                if (levels.all { it < 0.002f }) break
            }
        }
    }
    Canvas(modifier) {
        tick
        val sizePx = min(size.width, size.height)
        if (sizePx <= 0f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val inner = sizePx * 0.17f
        val stroke = max(1.5f, sizePx * 0.008f)
        for (index in 0 until 36) {
            val level = levels[index]
            val angle = (index / 36f) * PI.toFloat() * 2f - PI.toFloat() / 2f
            val length = sizePx * (0.02f + 0.25f * level)
            val cosA = cos(angle)
            val sinA = sin(angle)
            drawLine(
                color = ink.copy(alpha = 0.70f * (0.35f + 0.55f * level)),
                start = Offset(cx + cosA * inner, cy + sinA * inner),
                end = Offset(cx + cosA * (inner + length), cy + sinA * (inner + length)),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 上半屏轨道上的信号包、发射点电波与卫星（`RadioOrbits.tsx` 的等价绘制）。 */
@Composable
private fun RadioOrbits(
    metrics: RadioMetrics,
    rail: Float,
    playing: Boolean,
    reducedMotion: Boolean,
    realtime: StateFlow<RealtimeFrame>,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val ink = colors.primary
    val accent = colors.accent
    val density = LocalDensity.current
    val center = remember(metrics) { RadioWall.waveCenter(metrics) }
    val rings = remember(metrics) { RadioWall.upperRings(metrics) }
    val mobile = metrics.width <= 640f
    val txSize = metrics.height * if (mobile) 0.30f else 0.44f
    val txLeft = metrics.width * if (mobile) -0.10f else 0.035f
    val txTop = -metrics.height * if (mobile) 0.06f else 0.09f
    val transmitterX = (txLeft + txSize / 2f)
    val transmitterY = (txTop + txSize / 2f)
    var elapsed by remember { mutableFloatStateOf(0f) }
    var bassAverage by remember { mutableFloatStateOf(0f) }
    var lastRippleAt by remember { mutableFloatStateOf(-10f) }
    val ripples = remember { mutableStateListOf<Float>() }

    LaunchedEffect(playing, reducedMotion) {
        if (reducedMotion) {
            ripples.clear()
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = min(0.1f, max(0f, (now - last) / 1_000_000_000f))
            last = now
            elapsed += dt
            if (playing) {
                val level = clampF(realtime.value.bass, 0f, 1f)
                bassAverage += (level - bassAverage) * 0.05f
                val since = elapsed - lastRippleAt
                val beat = level > 0.35f && level > bassAverage * 1.3f && since > 0.7f
                if (beat || since > 3.2f) {
                    ripples.add(elapsed)
                    lastRippleAt = elapsed
                    while (ripples.size > 6) ripples.removeAt(0)
                }
                while (ripples.isNotEmpty() && elapsed - ripples.first() > 2.6f) ripples.removeAt(0)
            }
        }
    }

    Canvas(modifier) {
        if (reducedMotion) return@Canvas
        val s = density.density
        val cx = center.first * s
        val cy = center.second * s
        val widthPx = size.width
        val heightPx = size.height

        // 上半屏轨道 + 信号包
        clipRect(0f, 0f, widthPx, heightPx * 0.5f) {
            val speeds = floatArrayOf(16f, 24f, 20f)
            rings.forEachIndexed { index, radiusDp ->
                val radius = radiusDp * s
                val span = asin(min(1.0, (((widthPx / 2f) + 128f * s) / max(1f, radius)).toDouble())).toFloat()
                val sweep = span * 2f
                val speed = (speeds.getOrNull(index) ?: 18f) / max(1f, radiusDp)
                val dir = if (index % 2 == 0) 1f else -1f
                val length = (64f / max(1f, radiusDp))
                val turn = -rail * RadioWall.WAVE_TURN_DEG * PI.toFloat() / 180f
                for (packet in 0 until 2) {
                    val base = (packet / 2f + index * 0.37f) * sweep
                    val travelled = ((base + elapsed * speed) % sweep + sweep) % sweep
                    val head = (if (dir > 0) travelled - span else span - travelled) + turn
                    val tail = head - dir * length
                    val headPx = Offset(cx + radius * sin(head), cy - radius * cos(head))
                    val tailPx = Offset(cx + radius * sin(tail), cy - radius * cos(tail))
                    // 尾迹：用若干段递进透明度近似渐变
                    val segments = 8
                    for (seg in 0 until segments) {
                        val a = tail + (head - tail) * (seg / segments.toFloat())
                        val b = tail + (head - tail) * ((seg + 1) / segments.toFloat())
                        val alpha = 0.58f * ((seg + 1) / segments.toFloat())
                        drawLine(
                            color = ink.copy(alpha = alpha),
                            start = Offset(cx + radius * sin(a), cy - radius * cos(a)),
                            end = Offset(cx + radius * sin(b), cy - radius * cos(b)),
                            strokeWidth = 2f * s,
                            cap = StrokeCap.Round,
                        )
                    }
                    drawCircle(color = ink.copy(alpha = 0.75f), radius = 2.2f * s, center = headPx)
                }
            }

            // 发射点电波涟漪 + 卫星
            val tcx = transmitterX * s
            val tcy = transmitterY * s
            val tR = txSize / 2f * s
            for (birth in ripples) {
                val progress = (elapsed - birth) / 2.6f
                if (progress < 0f || progress > 1f) continue
                val eased = 1f - (1f - progress) * (1f - progress)
                val alpha = 0.32f * (1f - progress).toDouble().pow(1.5).toFloat()
                drawCircle(
                    color = ink.copy(alpha = alpha),
                    radius = tR * (0.33f + (1.65f - 0.33f) * eased),
                    center = Offset(tcx, tcy),
                    style = Stroke(width = 1f * s),
                )
            }
            val satellites = arrayOf(
                Triple(1.22f, 38f, floatArrayOf(40f)),
                Triple(1.5f, 64f, floatArrayOf(160f, 340f)),
            )
            satellites.forEachIndexed { satIndex, (scale, period, dots) ->
                val radius = tR * scale
                drawCircle(
                    color = ink.copy(alpha = 0.12f),
                    radius = radius,
                    center = Offset(tcx, tcy),
                    style = Stroke(width = 1f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * s, 8f * s))),
                )
                dots.forEachIndexed { dotIndex, deg ->
                    val angle = deg * PI.toFloat() / 180f + (elapsed / period) * PI.toFloat() * 2f
                    val isAccent = satIndex == 1 && dotIndex == 0
                    drawCircle(
                        color = if (isAccent) accent else ink.copy(alpha = 0.55f),
                        radius = (if (isAccent) 3.5f else 2.5f) * s,
                        center = Offset(tcx + radius * cos(angle), tcy + radius * sin(angle)),
                    )
                }
            }
        }
    }
}
