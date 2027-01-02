@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.folia.player.ui.screen.lattice

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LatticeLyricsMath
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LatticeQueueLayout
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.Track
import dev.folia.domain.model.WallBounds
import dev.folia.domain.model.WallDirection
import dev.folia.domain.model.WallMetrics
import dev.folia.domain.model.WallPanMotion
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.player.CapsuleSlotActions
import dev.folia.player.ui.player.monet.CubicBezierEasing
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val POSTER_OVERSCAN = 500f
private const val POSTER_CELL = 128f
private const val POSTER_GAP = 8f
private const val POSTER_EXPANDED_SIZE = 808f
private val PosterPanEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

data class WallCamera(val x: Float, val y: Float, val scale: Float)

@Composable
fun rememberLoadedCover(
    albumId: Long,
    sizePx: Int,
    loadCover: suspend (Long, Int) -> Bitmap?,
): State<Bitmap?> {
    return produceState<Bitmap?>(initialValue = null, key1 = albumId, key2 = sizePx) {
        value = if (albumId >= 0) runCatching { loadCover(albumId, sizePx) }.getOrNull() else null
    }
}

/** 封面 / 无封面渐变底（`FoliaCover` 的轻量版本，允许调用方自己拿 bitmap 做取样）。 */
@Composable
fun LatticeCoverImage(
    bitmap: Bitmap?,
    fallbackId: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        val (a, b) = fallbackCoverBrushColors(fallbackId)
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(a, b))),
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

internal fun posterScaleFor(widthDp: Float): Float = when {
    widthDp < 640f -> 0.52f
    widthDp < 1100f -> 0.64f
    else -> 0.76f
}

internal fun posterWorldBounds(camera: WallCamera, width: Float, height: Float): WallBounds {
    val s = max(0.0001f, camera.scale)
    return WallBounds(
        left = -camera.x / s,
        top = -camera.y / s,
        right = (width - camera.x) / s,
        bottom = (height - camera.y) / s,
    )
}

internal fun posterViewportCenterWorld(camera: WallCamera, width: Float, height: Float): Pair<Float, Float> {
    val s = max(0.0001f, camera.scale)
    return ((width / 2f - camera.x) / s) to ((height / 2f - camera.y) / s)
}

internal fun instanceRect(instance: dev.folia.domain.model.QueueInstance) =
    dev.folia.domain.model.ReflowTile(instance.instanceId, instance.x, instance.y, instance.width, instance.height)

private class PosterWallController {
    val camera = mutableStateOf(WallCamera(34f, 80f, 0.76f))
    val bounds = mutableStateOf(WallBounds(-100f, 1200f, -100f, 900f))
    var width = 0f
    var height = 0f
    var scope: kotlinx.coroutines.CoroutineScope? = null
    var moveJob: kotlinx.coroutines.Job? = null
    var boundsJob: kotlinx.coroutines.Job? = null
    var wheelJob: kotlinx.coroutines.Job? = null
    val wheelPending = floatArrayOf(0f, 0f)

    fun setViewport(w: Float, h: Float) {
        width = w
        height = h
    }

    fun applyCamera(next: WallCamera, updateBounds: Boolean) {
        camera.value = next
        if (updateBounds) requestBounds()
    }

    fun requestBounds() {
        if (boundsJob?.isActive == true) return
        val s = scope ?: return
        boundsJob = s.launch {
            withFrameNanos { }
            bounds.value = posterWorldBounds(camera.value, width, height)
        }
    }

    fun cancelMotion() {
        moveJob?.cancel()
        moveJob = null
        wheelJob?.cancel()
        wheelJob = null
        wheelPending[0] = 0f
        wheelPending[1] = 0f
    }

    fun panTo(rect: dev.folia.domain.model.ReflowTile, instant: Boolean, reduced: Boolean) {
        if (width <= 0f || height <= 0f) return
        moveJob?.cancel()
        if (wheelJob != null) {
            wheelJob?.cancel()
            wheelJob = null
            wheelPending[0] = 0f
            wheelPending[1] = 0f
        }
        val from = camera.value
        val target = WallCamera(
            x = width / 2f - (rect.x + rect.width / 2f) * from.scale,
            y = height / 2f - (rect.y + rect.height / 2f) * from.scale,
            scale = from.scale,
        )
        if (reduced || instant) {
            applyCamera(target, true)
            return
        }
        val s = scope ?: run {
            applyCamera(target, true)
            return
        }
        moveJob = s.launch {
            val start = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val p = ((now - start) / 1_000_000_000f / 0.42f).coerceIn(0f, 1f)
                val e = PosterPanEase.ease(p)
                applyCamera(
                    WallCamera(
                        x = from.x + (target.x - from.x) * e,
                        y = from.y + (target.y - from.y) * e,
                        scale = from.scale,
                    ),
                    updateBounds = false,
                )
                if (p >= 1f) break
            }
            applyCamera(target, true)
        }
    }

    fun dragCamera(x: Float, y: Float) {
        moveJob?.cancel()
        moveJob = null
        applyCamera(camera.value.copy(x = x, y = y), true)
    }

    fun fling(vx: Float, vy: Float) {
        val speed = hypot(vx, vy)
        if (!WallPanMotion.canCoast(speed.toDouble())) {
            requestBounds()
            return
        }
        val s = scope ?: return
        moveJob?.cancel()
        val from = camera.value
        val generator = WallPanMotion.createInertia(speed.toDouble())
        val dirX = vx / speed
        val dirY = vy / speed
        moveJob = s.launch {
            val start = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val t = (now - start) / 1_000_000.0
                val state = generator.next(t)
                applyCamera(
                    from.copy(
                        x = from.x + (state.value * dirX).toFloat(),
                        y = from.y + (state.value * dirY).toFloat(),
                    ),
                    updateBounds = true,
                )
                if (state.done) break
            }
            requestBounds()
        }
    }

    fun wheelBy(dx: Float, dy: Float) {
        wheelPending[0] -= dx
        wheelPending[1] -= dy
        if (wheelJob?.isActive == true) return
        val s = scope ?: return
        wheelJob = s.launch {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val dt = min(50f, max(0f, (now - last) / 1_000_000f))
                last = now
                val step = WallPanMotion.stepWallWheel(
                    wheelPending[0].toDouble(),
                    wheelPending[1].toDouble(),
                    dt.toDouble(),
                )
                wheelPending[0] = step.pendingX.toFloat()
                wheelPending[1] = step.pendingY.toFloat()
                val cam = camera.value
                applyCamera(
                    cam.copy(x = cam.x + step.stepX.toFloat(), y = cam.y + step.stepY.toFloat()),
                    updateBounds = false,
                )
                if (wheelPending[0] == 0f && wheelPending[1] == 0f) break
            }
            requestBounds()
            wheelJob = null
        }
    }
}

/**
 * 队列拼贴海报墙（对齐 major `PosterWall.tsx` + `LatticePoster.tsx`）：
 * 无限周期块、自由拖动/惯性/滚轮、方向键选卡、展开 6×6 让位、当前卡歌词与控制条。
 */
@Composable
fun LatticePosterWall(
    tiles: List<LatticeTileUi>,
    currentTile: LatticeTileUi?,
    currentTrack: Track?,
    snapshot: PlaybackSnapshot,
    currentTimeMs: Long,
    clock: State<Long>,
    settings: Map<String, String>,
    activeTheme: DomainFoliaTheme,
    subtitleSettings: SubtitleSettings,
    lyrics: ParsedLyrics?,
    lyricsEmpty: Boolean,
    wordColors: List<WordColor>,
    keywordColoringEnabled: Boolean,
    reducedMotion: Boolean,
    isDaylight: Boolean,
    lightsOn: Boolean,
    vignette: Boolean,
    posterTintEnabled: Boolean,
    posterTintUseCustomColor: Boolean,
    posterTintColor: Color,
    posterTintIntensity: Float,
    badgeCurrentOnly: Boolean,
    favoriteIds: Set<String>,
    slotActions: CapsuleSlotActions,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: (LatticeTileUi) -> Unit,
    onPlayFromWall: (LatticeTileUi) -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    onBack: () -> Unit,
    locateNonce: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val metrics = remember { WallMetrics(cellSize = POSTER_CELL, gap = POSTER_GAP) }
    val scope = rememberCoroutineScope()
    val controller = remember { PosterWallController() }
    controller.scope = scope
    val total = tiles.size
    val geometry = remember(total) { LatticeQueueLayout.geometry(total, metrics) }
    val autoFocus = settings["lattice_auto_focus_on_song_change"] != "false"

    var measured by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<Pair<dev.folia.domain.model.QueueInstance, LatticeTileUi>?>(null) }
    var focusedId by remember { mutableStateOf<String?>(null) }
    var lastFocusKey by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val viewportW = maxWidth.value
        val viewportH = maxHeight.value
        val bounds = controller.bounds.value
        val camera = controller.camera.value
        val grown = remember(active, geometry, total) {
            active?.let { (instance, _) ->
                LatticeQueueLayout.layoutExpandedBlock(geometry, total, instance, metrics)
            } ?: emptyMap()
        }
        val visible = remember(bounds, geometry, total) {
            LatticeQueueLayout.layoutLattice(geometry, total, bounds, POSTER_OVERSCAN, metrics)
        }
        val drawnInstances = remember(visible, active) {
            val list = ArrayList<dev.folia.domain.model.QueueInstance>(visible.size + 1)
            list.addAll(visible)
            val act = active?.first
            if (act != null && visible.none { it.instanceId == act.instanceId }) list.add(act)
            list
        }
        val layoutById = remember(drawnInstances, grown) {
            drawnInstances.associateBy { it.instanceId }
        }
        val renderedRect: (dev.folia.domain.model.QueueInstance) -> dev.folia.domain.model.ReflowTile = { instance ->
            grown[instance.instanceId] ?: instanceRect(instance)
        }

        LaunchedEffect(viewportW, viewportH) {
            if (viewportW <= 0f || viewportH <= 0f) return@LaunchedEffect
            controller.setViewport(viewportW, viewportH)
            val scale = posterScaleFor(viewportW)
            val cam = controller.camera.value
            controller.applyCamera(cam.copy(scale = scale), updateBounds = true)
            controller.bounds.value = posterWorldBounds(controller.camera.value, viewportW, viewportH)
            measured = true
            runCatching { focusRequester.requestFocus() }
        }

        fun focusTile(tile: LatticeTileUi, instant: Boolean) {
            if (!measured || total <= 0) return
            val (cx, cy) = posterViewportCenterWorld(controller.camera.value, viewportW, viewportH)
            val instance = LatticeQueueLayout.locateNearestInstance(
                geometry,
                total,
                tile.queueIndex,
                cx,
                cy,
                metrics,
            ) ?: return
            focusedId = instance.instanceId
            active = instance to tile
            val grownRect = LatticeQueueLayout.layoutExpandedBlock(geometry, total, instance, metrics)[instance.instanceId]
                ?: instanceRect(instance)
            controller.panTo(grownRect, instant = instant, reduced = reducedMotion)
        }

        fun expandPoster(instanceId: String) {
            val instance = layoutById[instanceId] ?: return
            val tile = tiles.getOrNull(instance.queueIndex) ?: return
            focusedId = instanceId
            active = instance to tile
            val grownRect = LatticeQueueLayout.layoutExpandedBlock(geometry, total, instance, metrics)[instanceId]
                ?: instanceRect(instance)
            controller.panTo(grownRect, instant = false, reduced = reducedMotion)
        }

        // 自动聚焦当前曲（首次进入直接定位，之后切歌按设置滚动）
        LaunchedEffect(currentTile?.id, total, measured, autoFocus) {
            val tile = currentTile ?: return@LaunchedEffect
            if (!measured) return@LaunchedEffect
            if (lastFocusKey == tile.id) return@LaunchedEffect
            val isEntry = lastFocusKey == null
            lastFocusKey = tile.id
            if (!autoFocus) return@LaunchedEffect
            focusTile(tile, instant = isEntry)
        }

        // 定位按钮
        var lastLocate by remember { mutableIntStateOf(locateNonce) }
        LaunchedEffect(locateNonce) {
            if (locateNonce != lastLocate) {
                lastLocate = locateNonce
                currentTile?.let { focusTile(it, instant = false) }
            }
        }

        // 队列变化：让位中的卡若已不存在则收起
        LaunchedEffect(tiles.size, active?.second?.queueIndex) {
            val a = active ?: return@LaunchedEffect
            if (a.second.queueIndex !in tiles.indices || tiles.getOrNull(a.second.queueIndex)?.id != a.second.id) {
                active = null
            }
        }

        // 当前播放状态变化时，让展开卡仍是那首
        val activeTile = active?.second
        val activeExpanded = active != null

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val ctrl = event.isCtrlPressed || event.isMetaPressed
                    val alt = event.isAltPressed
                    if (ctrl && event.key == Key.B) {
                        onBack()
                        return@onPreviewKeyEvent true
                    }
                    if (ctrl || alt) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> {
                            if (active != null || focusedId != null) {
                                active = null
                                focusedId = null
                                runCatching { focusRequester.requestFocus() }
                            } else {
                                onBack()
                            }
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                            val direction = when (event.key) {
                                Key.DirectionLeft -> WallDirection.LEFT
                                Key.DirectionRight -> WallDirection.RIGHT
                                Key.DirectionUp -> WallDirection.UP
                                else -> WallDirection.DOWN
                            }
                            val currentInstance = focusedId?.let { layoutById[it] }
                                ?: drawnInstances.firstOrNull()
                            val next = if (currentInstance != null) {
                                LatticeQueueLayout.findAdjacentInstance(
                                    from = currentInstance,
                                    direction = direction,
                                    geometry = geometry,
                                    totalEntries = total,
                                    metrics = metrics,
                                    rendered = grown,
                                )
                            } else {
                                val (cx, cy) = posterViewportCenterWorld(controller.camera.value, viewportW, viewportH)
                                LatticeQueueLayout.findNearestInstance(drawnInstances, cx, cy) { renderedRect(it) }
                            }
                            if (next != null) {
                                focusedId = next.instanceId
                                controller.panTo(renderedRect(next), instant = false, reduced = reducedMotion)
                            }
                            true
                        }
                        Key.Enter -> {
                            if (active == null) {
                                focusedId?.let { expandPoster(it) }
                            } else {
                                active?.second?.let { tile ->
                                    if (tile.section == LatticeTileSection.NOW) onTogglePlayback() else onPlay(tile)
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .pointerInput(viewportW, viewportH, reducedMotion, activeExpanded) {
                    awaitPointerEventScope {
                        var pointerId: Long? = null
                        var down = Offset.Zero
                        var startCam = controller.camera.value
                        var dragging = false
                        var lastPos = Offset.Zero
                        var lastTime = 0L
                        var vx = 0f
                        var vy = 0f
                        var lastBoundsAt = 0L
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            when (event.type) {
                                PointerEventType.Press -> {
                                    if (pointerId != null) continue
                                    val change = event.changes.firstOrNull() ?: continue
                                    // 展开卡底部的控制条不启动平移
                                    val fullPos = change.position
                                    var inControls = false
                                    val act = active
                                    if (act != null) {
                                        val rect = renderedRect(act.first)
                                        val cam = controller.camera.value
                                        val left = cam.x + rect.x * cam.scale
                                        val top = cam.y + rect.y * cam.scale
                                        val right = left + rect.width * cam.scale
                                        val bottom = top + rect.height * cam.scale
                                        if (fullPos.x in (left + 20 * cam.scale)..(right - 20 * cam.scale) &&
                                            fullPos.y in (bottom - 96 * cam.scale)..bottom
                                        ) {
                                            inControls = true
                                        }
                                    }
                                    if (inControls) continue
                                    pointerId = change.id.value
                                    down = fullPos
                                    lastPos = fullPos
                                    lastTime = change.uptimeMillis
                                    startCam = controller.camera.value
                                    dragging = false
                                    vx = 0f
                                    vy = 0f
                                }
                                PointerEventType.Move -> {
                                    val id = pointerId ?: continue
                                    val change = event.changes.firstOrNull { it.id.value == id } ?: continue
                                    val dx = change.position.x - down.x
                                    val dy = change.position.y - down.y
                                    if (!dragging && hypot(dx, dy) > WallPanMotion.DRAG_THRESHOLD_PX) {
                                        dragging = true
                                        controller.cancelMotion()
                                        startCam = controller.camera.value
                                    }
                                    if (dragging) {
                                        val totalDx = change.position.x - down.x
                                        val totalDy = change.position.y - down.y
                                        controller.dragCamera(startCam.x + totalDx, startCam.y + totalDy)
                                        val elapsed = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                                        vx = (change.position.x - lastPos.x) / elapsed * 1000f
                                        vy = (change.position.y - lastPos.y) / elapsed * 1000f
                                        lastPos = change.position
                                        lastTime = change.uptimeMillis
                                        change.consume()
                                    }
                                }
                                PointerEventType.Release -> {
                                    val id = pointerId ?: continue
                                    val change = event.changes.firstOrNull { it.id.value == id } ?: continue
                                    pointerId = null
                                    if (dragging) {
                                        if (!reducedMotion && change.uptimeMillis - lastTime <= WallPanMotion.STALE_RELEASE_MS) {
                                            controller.fling(vx, vy)
                                        } else {
                                            controller.requestBounds()
                                        }
                                    }
                                    dragging = false
                                    change.consume()
                                }
                                PointerEventType.Scroll -> {
                                    val change = event.changes.firstOrNull() ?: continue
                                    val delta = change.scrollDelta
                                    controller.wheelBy(delta.x, delta.y)
                                    change.consume()
                                }
                                else -> Unit
                            }
                        }
                    }
                },
        ) {
            // 世界层：相机平移/缩放在这里，所有海报按世界坐标布局
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = controller.camera.value.x * density.density
                        translationY = controller.camera.value.y * density.density
                        scaleX = controller.camera.value.scale
                        scaleY = controller.camera.value.scale
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
            ) {
                if (measured && total > 0) {
                    for (instance in drawnInstances) {
                        val tile = tiles.getOrNull(instance.queueIndex) ?: continue
                        val rect = renderedRect(instance)
                        val isFocused = focusedId == instance.instanceId
                        val isExpanded = active?.first?.instanceId == instance.instanceId
                        val isCurrent = tile.queueIndex == currentTile?.queueIndex && tile.id == currentTile.id
                        val key = "${instance.instanceId}|${tile.id}"
                        key(key) {
                            LatticePosterCard(
                                tile = tile,
                                rect = rect,
                                viewportWidthDp = viewportW,
                                boundsAtMount = controller.bounds.value,
                                gap = POSTER_GAP,
                                expanded = isExpanded,
                                focused = isFocused,
                                isCurrent = isCurrent,
                                snapshot = snapshot,
                                currentTimeMs = currentTimeMs,
                                clock = clock,
                                settings = settings,
                                activeTheme = activeTheme,
                                subtitleSettings = subtitleSettings,
                                lyrics = if (isCurrent) lyrics else null,
                                wordColors = wordColors,
                                keywordColoringEnabled = keywordColoringEnabled,
                                reducedMotion = reducedMotion,
                                isDaylight = isDaylight,
                                lightsOn = lightsOn,
                                posterTintEnabled = posterTintEnabled,
                                posterTintUseCustomColor = posterTintUseCustomColor,
                                posterTintColor = posterTintColor,
                                posterTintIntensity = posterTintIntensity,
                                badgeCurrentOnly = badgeCurrentOnly,
                                favoriteIds = favoriteIds,
                                slotActions = slotActions,
                                loadCover = loadCover,
                                onExpand = { expandPoster(instance.instanceId) },
                                onPlay = { onPlay(tile) },
                                onPlayFromWall = { onPlayFromWall(tile) },
                                onTogglePlayback = onTogglePlayback,
                                onSeek = onSeek,
                                onOpenPlayer = onOpenPlayer,
                                        textMeasurer = textMeasurer,
                                onCameraShift = { dx, dy ->
                                    // 重排后旧卡让位导致画面位移时，把相机补偿回去（major seatedRef）
                                    val cam = controller.camera.value
                                    controller.applyCamera(
                                        cam.copy(
                                            x = cam.x - dx * cam.scale,
                                            y = cam.y - dy * cam.scale,
                                        ),
                                        updateBounds = true,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 空队列
        if (tiles.isEmpty()) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "队列是空的",
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.7.sp,
                )
                Text(
                    text = "开始播放任意歌曲后，队列会在这里铺开。",
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LatticePosterCard(
    tile: LatticeTileUi,
    rect: dev.folia.domain.model.ReflowTile,
    viewportWidthDp: Float,
    boundsAtMount: WallBounds,
    gap: Float,
    expanded: Boolean,
    focused: Boolean,
    isCurrent: Boolean,
    snapshot: PlaybackSnapshot,
    currentTimeMs: Long,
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
    badgeCurrentOnly: Boolean,
    favoriteIds: Set<String>,
    slotActions: CapsuleSlotActions,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onExpand: () -> Unit,
    onPlay: () -> Unit,
    onPlayFromWall: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    textMeasurer: TextMeasurer,
    onCameraShift: (Float, Float) -> Unit,
) {
    val density = LocalDensity.current
    val springSpec = remember { spring<Float>(dampingRatio = LATTICE_REFLOW_DAMPING_RATIO, stiffness = LATTICE_REFLOW_STIFFNESS) }
    val x by animateFloatAsState(rect.x, springSpec, label = "poster-x")
    val y by animateFloatAsState(rect.y, springSpec, label = "poster-y")
    val w by animateFloatAsState(rect.width, springSpec, label = "poster-w")
    val h by animateFloatAsState(rect.height, springSpec, label = "poster-h")

    // 入场
    val delayAtMount = remember(Unit) {
        if (expanded) 0f else min(
            0.34f,
            (
                (max(0f, rect.x - boundsAtMount.left) + max(0f, rect.y - boundsAtMount.top)) / 136f
                ) * 0.03f,
        )
    }
    val entrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reducedMotion) {
            entrance.snapTo(1f)
        } else {
            if (delayAtMount > 0.001f) {
                kotlinx.coroutines.delay((delayAtMount * 1000f).toLong())
            }
            entrance.animateTo(1f, tween(durationMillis = 260, easing = LatticeEaseOut))
        }
    }
    val enterP by rememberUpdatedState(entrance.value)

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var touchOpen by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (!expanded) touchOpen = false }
    val revealed = expanded && (hovered || touchOpen)
    // wall.css：悬停 `filter: saturate(1.08) brightness(1.05)`、阴影抬升 600ms ease；展开时 filter:none。
    val hoverFilter by animateFloatAsState(
        targetValue = if (hovered && !expanded) 1f else 0f,
        animationSpec = tween(600),
        label = "poster-hover-filter",
    )
    val lift by animateFloatAsState(
        targetValue = when {
            expanded -> 42f
            focused -> 12f
            else -> 0f
        },
        animationSpec = tween(600),
        label = "poster-elevation",
    )
    val popped = !expanded && (hovered || focused)
    val popX = if (popped && rect.width > 0f) (rect.width + gap * 2f) / rect.width else 1f
    val popY = if (popped && rect.height > 0f) (rect.height + gap * 2f) / rect.height else 1f
    val popAnim by animateFloatAsState(if (popped) 1f else 0f, spring(stiffness = 500f, dampingRatio = 0.8f), label = "poster-pop")

    // 展开停稳（1000ms 兜底；歌词/控制条等它）
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, reducedMotion) {
        if (!expanded) {
            settled = false
        } else if (reducedMotion) {
            settled = true
        } else {
            kotlinx.coroutines.delay(1000)
            settled = true
        }
    }

    val showLyrics = expanded && settled && isCurrent && lyrics != null && lyrics.lines.isNotEmpty()

    val copyLeft = if (expanded) 32f else 17f
    val copyRight = if (expanded) 32f else 17f
    // LatticeChrome.css @media (max-width:640px)：展开海报文案底距 220。
    val copyBottom = if (expanded) {
        if (viewportWidthDp <= 640f) 220f else 152f
    } else {
        17f
    }
    val controlsLeft = 32f
    val controlsRight = 24f
    val controlsBottom = 28f
    val shade = if (isDaylight) Color.White else Color.Black
    val tintSuppressed = isCurrent || focused || hovered || (!lightsOn && !isCurrent)
    val tintsAlpha = if (posterTintEnabled && !tintSuppressed) {
        posterTintIntensity * if (isDaylight) 0.72f else 1f
    } else 0f

    val coverSize = remember(rect.width) {
        min(1024, max(96, ceil(rect.width * density.density).toInt()))
    }
    val coverBitmap by rememberLoadedCover(tile.albumId, coverSize, loadCover)

    // 与正常墙面 `BravaisStage.WallLayer` 同一个世界放置方式：固定尺寸测量 + 世界坐标 place，
    // 不受父级（屏幕大小）max 约束夹窄——展开卡在任何窗口方向上都是 808×808 世界 dp。
    Layout(
        modifier = Modifier.zIndex(if (expanded) 20f else if (focused) 4f else if (hovered) 3f else 0f),
        content = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val e = enterP
                        translationY = (1f - e) * -90f * density.density
                        val enterScale = 0.88f + 0.12f * e
                        scaleX = enterScale * (1f + (popX - 1f) * popAnim)
                        scaleY = enterScale * (1f + (popY - 1f) * popAnim)
                        alpha = e
                        shadowElevation = lift * density.density
                        this.shape = RectangleShape
                        clip = false
                    }
                    .drawWithCache {
                        val paint = Paint()
                        val matrix = ColorMatrix()
                        paint.colorFilter = ColorFilter.colorMatrix(matrix)
                        val layerBounds = Rect(0f, 0f, size.width, size.height)
                        onDrawWithContent {
                            val hv = hoverFilter
                            if (hv <= 0.001f) {
                                drawContent()
                            } else {
                                matrix.setToSaturation(1f + 0.08f * hv)
                                val b = 1f + 0.05f * hv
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
                    }
                    .semantics {
                        if (!expanded) role = Role.Button
                        contentDescription = "${tile.title} · ${tile.artist}"
                    }
                    .hoverable(interaction)
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            if (expanded) {
                                touchOpen = !touchOpen
                            } else {
                                onExpand()
                            }
                        },
                        onDoubleClick = { onPlayFromWall() },
                    )
                    .drawWithContent {
                        drawContent()
                        // 焦点环画在卡外（wall.css 的 box-shadow 多环）：黑/白发丝 + 4px 主色 + 外发丝。
                        if (focused && !isCurrent) {
                            val px = density.density
                            fun ring(inner: Float, outer: Float, color: Color) {
                                val inset = (inner + outer) / 2f * px
                                drawRect(
                                    color = color,
                                    topLeft = Offset(-inset, -inset),
                                    size = Size(size.width + inset * 2f, size.height + inset * 2f),
                                    style = Stroke(width = (outer - inner) * px),
                                )
                            }
                            ring(
                                4f,
                                5f,
                                if (isDaylight) Color.White.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.38f),
                            )
                            ring(0f, 4f, Color(activeTheme.primary))
                            ring(
                                0f,
                                1f,
                                if (isDaylight) Color.White.copy(alpha = 0.78f) else Color.Black.copy(alpha = 0.62f),
                            )
                        }
                    },
            ) {
                Box(Modifier.fillMaxSize().clipToBounds()) {
            LatticeCoverImage(coverBitmap, tile.id, Modifier.fillMaxSize())

            // 底部 / 展开渐变遮罩
            if (expanded) {
                // wall.css：linear-gradient(0deg, 86% 0, 62% 14%, 26% 30%, 0 46%)——自下而上。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.54f to Color.Transparent,
                                0.70f to shade.copy(alpha = 0.26f),
                                0.86f to shade.copy(alpha = 0.62f),
                                1f to shade.copy(alpha = 0.86f),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to shade.copy(alpha = 0.88f),
                                0.52f to shade.copy(alpha = 0.50f),
                                1f to shade.copy(alpha = 0.08f),
                            ),
                        ),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to shade.copy(alpha = 0.05f),
                                0.34f to shade.copy(alpha = 0.05f),
                                0.56f to shade.copy(alpha = 0.24f),
                                1f to shade.copy(alpha = 0.92f),
                            ),
                        ),
                )
            }

            // 叠色
            if (tintsAlpha > 0f) {
                if (posterTintUseCustomColor) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(posterTintColor.copy(alpha = tintsAlpha)),
                    )
                } else {
                    val c1 = mixColor(
                        Color(activeTheme.background),
                        Color(activeTheme.accent),
                        0.22f,
                    )
                    val c2 = mixColor(
                        Color(activeTheme.background),
                        Color(activeTheme.secondary),
                        0.16f,
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(c1.copy(alpha = tintsAlpha), c2.copy(alpha = tintsAlpha)),
                                ),
                            ),
                    )
                }
            }

            // 角标
            if (!(badgeCurrentOnly && !isCurrent)) {
                val badgeText = buildString {
                    if (isCurrent) append("正在播放 · ")
                    append((tile.queueIndex + 1).toString().padStart(2, '0'))
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 14.dp)
                        .background(shade.copy(alpha = if (isCurrent) 0.78f else 0.62f))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = badgeText,
                        color = if (isCurrent) Color(activeTheme.accent) else FoliaTheme.colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.3.sp,
                        maxLines = 1,
                    )
                }
            }

            // 快速动作：悬停或展开时可见（CSS hover:none 下展开常驻）。
            if (expanded || hovered) {
                LatticeQuickActions(
                    tile = tile,
                    expanded = expanded,
                    widthDp = w,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            top = if (expanded) 22.dp else 14.dp,
                            end = if (expanded) 22.dp else 14.dp,
                        ),
                )
            }

            // 歌词覆盖层 / 普通文案
            if (showLyrics) {
                LatticeLyricsLayer(
                    lyrics = lyrics,
                    theme = activeTheme,
                    subtitleTheme = resolveLyricSubtitleTheme(activeTheme),
                    showTranslation = subtitleSettings.visible && subtitleSettings.contentMode != dev.folia.domain.model.SubtitleContentMode.ROMANIZATION,
                    romanization = subtitleSettings.visible && subtitleSettings.contentMode == dev.folia.domain.model.SubtitleContentMode.ROMANIZATION,
                    wordColors = wordColors,
                    keywordColoringEnabled = keywordColoringEnabled,
                    reducedMotion = reducedMotion,
                    clock = clock,
                    radio = false,
                    cardWidthDp = rect.width,
                    viewportWidthDp = viewportWidthDp,
                    title = tile.title,
                    artist = tile.artist,
                    modifier = Modifier.align(Alignment.TopStart),
                )
            } else {
                PosterCopy(
                    title = tile.title,
                    artist = tile.artist,
                    rectWidth = w,
                    viewportWidth = viewportWidthDp,
                    expanded = expanded,
                    radio = false,
                    textMeasurer = textMeasurer,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = copyLeft.dp, end = copyRight.dp, bottom = copyBottom.dp),
                )
            }

            // 当前卡描边（wall.css .is-current::before：内描边 + 发丝 + 内发光；聚焦时加强发光）
            if (isCurrent) {
                Canvas(Modifier.fillMaxSize()) {
                    val px = density.density
                    val accent = Color(activeTheme.accent)
                    val shadeInk = if (isDaylight) Color.White else Color.Black
                    fun ring(insetDp: Float, widthDp: Float, color: Color) {
                        val inset = insetDp * px
                        val w = widthDp * px
                        val half = w / 2f
                        val left = inset + half
                        drawRect(
                            color = color,
                            topLeft = Offset(left, left),
                            size = Size(size.width - left * 2f, size.height - left * 2f),
                            style = Stroke(width = w),
                        )
                    }
                    ring(2f, 1f, shadeInk.copy(alpha = if (focused) 0.62f else 0.52f))
                    ring(0f, 2f, accent)
                    ring(2.5f, 2f, accent.copy(alpha = if (focused) 0.26f else 0.14f))
                }
            }
            // 聚焦高光（wall.css .is-focused::after）
            if (focused) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.10f),
                                0.60f to Color.Transparent,
                                1f to Color.Transparent,
                            ),
                        ),
                )
            }

            // 控制条
            if (expanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(
                            start = controlsLeft.dp,
                            end = controlsRight.dp,
                            bottom = controlsBottom.dp,
                        ),
                ) {
                    LatticePlaybackControls(
                        tile = tile,
                        snapshot = snapshot,
                        isCurrent = isCurrent,
                        revealed = revealed,
                        currentTimeMs = currentTimeMs,
                        favoriteIds = favoriteIds,
                        settings = settings,
                        isFm = false,
                        slotActions = slotActions,
                        onPlay = onPlay,
                        onTogglePlayback = onTogglePlayback,
                        onSeek = onSeek,
                        onOpenPlayer = onOpenPlayer,
                        cardWidthDp = rect.width,
                        viewportWidthDp = viewportWidthDp,
                    )
                }
            }
            // 熄灯层（wall.css .lattice-poster-lights-out）：盖住整张卡（含文案与角标），正在播放的不熄。
            if (!lightsOn && !isCurrent) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)))
            }
                }
            }
        },
    ) { measurables, constraints ->
        val px = density.density
        val xPx = (x * px).roundToInt()
        val yPx = (y * px).roundToInt()
        val wPx = (w * px).roundToInt().coerceAtLeast(1)
        val hPx = (h * px).roundToInt().coerceAtLeast(1)
        val placeables = measurables.map { it.measure(Constraints.fixed(wPx, hPx)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEach { it.place(xPx, yPx) }
        }
    }
}

private fun resolveLyricSubtitleTheme(theme: DomainFoliaTheme): DomainFoliaTheme = theme

/** 文案块：标题 3 行拟合 + 歌手；radio 展开时 1 行 22px。 */
@Composable
fun PosterCopy(
    title: String,
    artist: String,
    rectWidth: Float,
    viewportWidth: Float,
    expanded: Boolean,
    radio: Boolean,
    textMeasurer: TextMeasurer,
    modifier: Modifier = Modifier,
    titleFontWeight: Int = 800,
) {
    val density = LocalDensity.current
    val colors = FoliaTheme.colors
    val widest = when {
        radio && expanded -> rectWidth  - 0f
        expanded -> (rectWidth - 64f) * 0.76f
        else -> (rectWidth - 34f)
    }.coerceAtLeast(1f)
    val fontSizePx: Float
    val lineHeightRatio: Float
    val maxLines: Int
    val titleMaxWidthPx: Float
    when {
        radio && expanded -> {
            fontSizePx = 22f
            lineHeightRatio = 1.2f
            maxLines = 1
            titleMaxWidthPx = widest
        }
        expanded -> {
            fontSizePx = if (viewportWidth <= 640f) 44f else clampF(viewportWidth * 0.06f, 48f, 82f)
            lineHeightRatio = 0.95f
            maxLines = 3
            titleMaxWidthPx = widest
        }
        else -> {
            fontSizePx = clampF(viewportWidth * 0.02f, 22f, 36f)
            lineHeightRatio = 0.96f
            maxLines = 3
            titleMaxWidthPx = widest
        }
    }
    val fsSp = cssPxToSp(fontSizePx, density)
    val lhSp = cssPxToSp(fontSizePx * lineHeightRatio, density)
    val style = TextStyle(
        fontSize = fsSp,
        lineHeight = lhSp,
        fontWeight = FontWeight(titleFontWeight.coerceIn(100, 900)),
        fontFamily = FontFamily.SansSerif,
        letterSpacing = cssPxToSp(-0.045f * fontSizePx, density),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
    val fitted = remember(title, fontSizePx, titleMaxWidthPx, expanded, radio) {
        fitTitleText(
            text = title,
            style = style,
            maxLines = maxLines,
            maxWidthPx = titleMaxWidthPx * density.density,
            measurer = textMeasurer,
        )
    }
    val artistSizePx = when {
        radio && expanded -> 13f
        radio -> 13f
        expanded -> 17f
        else -> 13f
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = fitted,
            color = colors.primary,
            fontSize = fsSp,
            lineHeight = lhSp,
            fontWeight = FontWeight(titleFontWeight.coerceIn(100, 900)),
            fontFamily = FontFamily.SansSerif,
            letterSpacing = cssPxToSp(-0.045f * fontSizePx, density),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(if (expanded && !radio) 0.76f else 1f),
        )
        Spacer(Modifier.height(if (expanded && !radio) 7.dp else 2.dp))
        Text(
            text = artist,
            color = colors.primary.copy(alpha = 0.78f),
            fontSize = cssPxToSp(artistSizePx, density),
            fontWeight = FontWeight(650),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
