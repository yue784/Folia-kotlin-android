package dev.folia.player.ui.feature.hexgrid.view

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import dev.folia.domain.model.GridMorph
import dev.folia.player.ui.feature.hexgrid.geometry.DragBounds
import dev.folia.player.ui.feature.hexgrid.geometry.GridCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.HexFrameOptions
import dev.folia.player.ui.feature.hexgrid.geometry.HexGridCoord
import dev.folia.player.ui.feature.hexgrid.geometry.HexHull
import dev.folia.player.ui.feature.hexgrid.geometry.buildHexCoordKeyIndex
import dev.folia.player.ui.feature.hexgrid.geometry.computeDragBounds
import dev.folia.player.ui.feature.hexgrid.geometry.deriveHexWallLayout
import dev.folia.player.ui.feature.hexgrid.geometry.resolveGridViewCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.squareGridCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.resolveHexGridCoords
import dev.folia.player.ui.feature.hexgrid.geometry.resolveVisibleHexIndexes
import dev.folia.player.ui.feature.hexgrid.geometry.screenToCube
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.feature.hexgrid.state.HexGridCameraState
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** 手势期间的挂起任务引用（§5.5：拖拽开始要清掉挂起提交）。 */
private class HexGestureJobs {
    var fling: Job? = null
    var commit: Job? = null
}

/**
 * 网格主题宿主：hex 六边形墙（契约 10 号 §5/§6/§8）。
 *
 * - **窗口化渲染**（§6 硬要求）：只挂载可见下标两层过滤（ring + 像素）命中的卡；
 * - **单一集中式帧驱动**：相机位移是两个 Float 快照状态，卡片在 offset/graphicsLayer
 *   内延迟读取——拖拽帧只走 placement + draw，不重组；可见窗口用 derivedStateOf
 *   结构相等去重，只在窗口真正变化时重组（§6 的 Compose 等价）；
 * - **焦点**：帧内只写 `nearestIndexRef`（不 setState），拖拽结束 50ms + 140ms 后提交（§5.5）；
 * - 拖拽：越过 touch slop 才接管；卡片 tap 不受影响；边界 clamp（§5.2 dragBounds）；
 *   惯性按 timeConstant 220ms 指数衰减（§8.1 dragTransition 的帧级实现）；
 * - 居中：spring(220, 28)（§5.3）。
 *
 * 与原版差异（移动端判定不适用，差异表 H3）：
 * 滚轮平移（§5.4）与方向键最近邻（§8.2）不绑定；dragElastic 0.05 的越界弹性
 * 用硬边界 clamp 表达；键盘 Escape 阶梯由页面 BackHandler 承担。
 */
@Composable
fun HexGridView(
    items: List<HexGridItemUi>,
    camera: HexGridCameraState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onSelect: (Int) -> Unit,
    emptyMessage: String,
    modifier: Modifier = Modifier,
    layoutMode: PolaroidLayout = PolaroidLayout.FULL_BLEED,
    /** 正在播放的条目 id（契约 21 号 §4.3）：对应卡勾强调色描边。 */
    currentId: String? = null,
    /** 卡片最小缩放 / 最小透明度（设置项 `grid_view_min_card_scale/opacity`）。 */
    minCardScale: Float = FoliaHexGrid.minScaleDefault,
    minCardOpacity: Float = FoliaHexGrid.minOpacityDefault,
    /** 方形卡片（设置项 `grid_view_square_card`）。 */
    squareCards: Boolean = false,
    /** 卡面歌手行点击（tracks 模式），参数是条目 id；null = 不可点。 */
    onOpenArtist: ((String) -> Unit)? = null,
    /** 卡面专辑行点击（tracks 模式），参数是条目 id；null = 不可点。 */
    onOpenAlbum: ((String) -> Unit)? = null,
    /**
     * 自定义坐标（歌手页的异构布局）：**dp 世界**坐标，内部按 density 换算成 px。
     * null = 普通曲目墙的单螺旋。
     */
    coordsOverride: List<HexGridCoord>? = null,
    /** 布局包络盒（dp 值）；异构卡尺寸时由调用方给最大卡尺寸。null = 断点表 + 方卡开关。 */
    boxOverride: GridCardBox? = null,
    /** 首次进入时居中的下标（歌手页是简介卡，普通墙是 0）。 */
    initialFocusIndex: Int = 0,
    /** 批选模式（目录页）：非焦点卡也直接触发 [onSelect]（用于切换选中），不再先居中。 */
    tapSelects: Boolean = false,
    /** 已选中的条目 id：画强调描边与勾选角标。 */
    selectedIds: Set<String> = emptySet(),
    /** 页面定位：要居中显示的下标（命中请求时由宿主递增 [revealNonce] 触发平滑居中）。 */
    revealIndex: Int? = null,
    revealNonce: Int = 0,
) {
    if (items.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = emptyMessage,
                color = FoliaTheme.colors.primary.copy(alpha = 0.4f),
                fontSize = FoliaType.row,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val densityScale = density.density
        val containerWidthPx = constraints.maxWidth.toFloat()
        val containerHeightPx = constraints.maxHeight.toFloat()
        val scope = rememberCoroutineScope()
        val jobs = remember { HexGestureJobs() }

        // ---- §3.1 断点：视口宽 dp（08 号规范 1 CSS px = 1 dp），几何全部转 px ----
        val box: GridCardBox = remember(maxWidth.value, squareCards, boxOverride) {
            boxOverride ?: resolveGridViewCardBox(maxWidth.value).let { if (squareCards) squareGridCardBox(it) else it }
        }
        val boxPx = remember(box, densityScale) {
            GridCardBox(
                cardWidth = box.cardWidth * densityScale,
                cardHeight = box.cardHeight * densityScale,
                spacingX = box.spacingX * densityScale,
                spacingY = box.spacingY * densityScale,
                maxDistance = box.maxDistance * densityScale,
                lodStart = box.lodStart * densityScale,
                lodEnd = box.lodEnd * densityScale,
            )
        }
        // ---- §3.2 半径派生（顺序固定）----
        val layout = remember(boxPx, containerWidthPx, containerHeightPx) {
            deriveHexWallLayout(
                box = boxPx,
                containerWidth = containerWidthPx,
                containerHeight = containerHeightPx,
                clipRadiusExtra = FoliaHexGrid.clipRadiusExtraPx * densityScale,
                renderBufferFactor = FoliaHexGrid.renderBufferFactor,
            )
        }
        // ---- §2.4 螺旋坐标（同一 index 永远同一 cube；数量/间距变化才重建）----
        val coords = remember(items.size, boxPx, coordsOverride, densityScale) {
            coordsOverride?.map {
                it.copy(baseX = it.baseX * densityScale, baseY = it.baseY * densityScale)
            } ?: resolveHexGridCoords(items.size, boxPx.spacingX, boxPx.spacingY)
        }
        val coordByKey = remember(coords) { buildHexCoordKeyIndex(coords) }
        // ---- §5.2 拖拽边界 ----
        val bounds = remember(coords, containerWidthPx, containerHeightPx, boxPx) {
            computeDragBounds(coords, containerWidthPx, containerHeightPx, boxPx)
        }
        // 六边形约束：矩形包围盒的四角在六边形外是空的，相机落上去只剩背景。
        // 再收进外接六边形（最大环 − 0.5），保证任何可达位置周围都有卡。
        val hull = remember(coords, boxPx) { HexHull.of(coords, boxPx.spacingX, boxPx.spacingY) }
        val clampBuf = remember { FloatArray(2) }
        // ---- §4.2 帧计算入参（Token 组装；§4.1 默认值全部来自 FoliaHexGrid）----
        val frameOptions = remember(layout, containerWidthPx, containerHeightPx) {
            HexFrameOptions(
                // 衰减距离至少覆盖"视口边缘的卡"。
                // 断点表给的 420dp 比手机视口半径（约 487dp）还小，导致视口内
                // 每一张卡都被压到最小缩放 0.45 / 最低透明度 0.4，在深色背景上
                // 几乎看不见——这正是"只有中间一块、其余像背景"的观感来源。
                // 取视口半径 + 半卡宽后，视口内的卡 progress < 1，衰减是渐进的。
                maxDistance = maxOf(boxPx.maxDistance, layout.viewportRadius + boxPx.cardWidth / 2f),
                clipRadius = layout.clipRadius,
                viewportHalfWidth = containerWidthPx / 2f,
                viewportHalfHeight = containerHeightPx / 2f,
                cardHalfWidth = boxPx.cardWidth / 2f,
                cardHalfHeight = boxPx.cardHeight / 2f,
                visibilityBuffer = FoliaHexGrid.cardVisibilityBufferPx * densityScale,
                centerScale = FoliaHexGrid.centerScale,
                minScale = minCardScale,
                minOpacity = minCardOpacity,
                lodStart = boxPx.lodStart,
                lodEnd = boxPx.lodEnd,
                playRevealRadius = FoliaHexGrid.playRevealRadiusPx * densityScale,
                playMinScale = FoliaHexGrid.playMinScale,
                zCenter = FoliaHexGrid.zCenter,
                zFalloff = FoliaHexGrid.zFalloff,
            )
        }

        // ---- §2.5 可见下标两层过滤；derivedStateOf 结构相等去重，窗口不变不重组 ----
        val visibleIndexesState = remember(coords, coordByKey, layout, camera) {
            derivedStateOf {
                val worldX = -camera.dragX
                val worldY = -camera.dragY
                val center = screenToCube(worldX, worldY, boxPx.spacingX, boxPx.spacingY)
                resolveVisibleHexIndexes(center, layout.renderRing, coordByKey, coords, worldX, worldY, layout.clipRadius)
            }
        }
        val visibleIndexes by visibleIndexesState

        // ---- §6 焦点跟踪：帧内只写 ref（nearestIndexRef），不 setState ----
        val nearestIndexState = remember(coords, camera) {
            derivedStateOf {
                var best = -1
                var bestDistanceSq = Float.MAX_VALUE
                for (index in visibleIndexesState.value) {
                    val coord = coords[index]
                    val dx = coord.baseX + camera.dragX
                    val dy = coord.baseY + camera.dragY
                    val distanceSq = dx * dx + dy * dy
                    if (distanceSq < bestDistanceSq) {
                        bestDistanceSq = distanceSq
                        best = index
                    }
                }
                best
            }
        }
        LaunchedEffect(nearestIndexState) {
            snapshotFlow { nearestIndexState.value }.collect { nearest ->
                if (nearest >= 0) camera.nearestIndexRef = nearest
            }
        }

        // ---- §13.2 D5 封面预加载：按可见下标批量预载（替代逐卡 produceState）----
        // loadCover 若是方法引用 / lambda，每次重组都是新对象；把它当 remember key 会让
        // 缓存实例反复重建、位图反复清空。这里固定缓存实例，内部转发到最新的 loadCover。
        val latestLoadCover = rememberUpdatedState(loadCover)
        val cache = remember { HexCoverCache { albumId, sizePx -> latestLoadCover.value(albumId, sizePx) } }
        // attach 与 preload 必须在**同一个** effect 里：分开时若预载 effect 先跑，
        // scope 还是空，封面会一直不加载。
        LaunchedEffect(cache, visibleIndexes) {
            cache.attach(this)
            val visibleItems = visibleIndexes.map { items[it] }
            // 有远端 URL 的走 URL 直取通道；其余（本地专辑卡）走专辑 id 通道。
            // 两条通道互斥，避免同一张封面被请求两次。
            cache.preload(
                visibleItems.filter { it.coverUrl.isNullOrBlank() }
                    .map { it.coverAlbumId }.filter { it >= 0 },
                FoliaHexGrid.coverRequestPx,
            )
            cache.preloadUrls(
                visibleItems.mapNotNull { it.coverUrl?.takeIf(String::isNotBlank) },
                FoliaHexGrid.coverRequestPx,
            )
        }

        // ---- §5.6 首次定位只允许一次（shouldApplyInitialGridFocus）----
        // 绑定相机实例：换歌手页会换一台相机，首轮定位必须重新执行。
        var appliedInitialFocus by remember(camera) { mutableStateOf(false) }
        LaunchedEffect(coords.isNotEmpty()) {
            if (!appliedInitialFocus && coords.isNotEmpty()) {
                appliedInitialFocus = true
                if (!camera.restored) {
                    centerOnIndex(
                        jobs, scope, camera, bounds, hull, coords,
                        initialFocusIndex.coerceIn(0, coords.lastIndex),
                        animated = false,
                    )
                }
            }
        }

        // 页面定位（PR #67 B9）：每次请求命中这里的条目就平滑居中。
        LaunchedEffect(revealNonce) {
            if (revealNonce <= 0) return@LaunchedEffect
            val index = revealIndex ?: return@LaunchedEffect
            if (coords.isNotEmpty() && index in coords.indices) {
                centerOnIndex(jobs, scope, camera, bounds, hull, coords, index, animated = true)
            }
        }

        // ---- 级联入场（契约 18 号 §4.5 / 21 号 §3.3）----
        // 推进距离取 min(视口推导值, 卡高 × 0.55)：整墙大推进在手机上会像「翻页」而不是「浮入」。
        val cascadeTravelPx = remember(layout, containerWidthPx, containerHeightPx) {
            minOf(
                GridMorph.entranceTravel(containerWidthPx, containerHeightPx),
                layout.box.cardHeight * 0.55f,
            )
        }
        // 同一集合会话只播一轮；滚动新进视野的卡靠这个集合去重，不重播。
        val revealedIds = remember(items.firstOrNull()?.id) { mutableSetOf<String>() }

        val canvasModifier = Modifier
            .fillMaxSize()
            // §9.1 根容器 overflow hidden 等价：卡片画出画布即裁剪。
            .clipToBounds()
            .pointerInput(bounds, coords) {
                val touchSlopPx = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragging = false
                    var sampleX = down.position.x
                    var sampleY = down.position.y
                    var sampleTimeMs = down.uptimeMillis
                    var lastX = down.position.x
                    var lastY = down.position.y
                    var lastTimeMs = down.uptimeMillis
                    var velocityX = 0f
                    var velocityY = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!dragging) {
                            val totalX = change.position.x - down.position.x
                            val totalY = change.position.y - down.position.y
                            if (totalX * totalX + totalY * totalY > touchSlopPx * touchSlopPx) {
                                // §8.1：拖拽开始清掉挂起提交与惯性。
                                dragging = true
                                jobs.fling?.cancel()
                                jobs.commit?.cancel()
                            } else if (change.changedToUp()) {
                                break // tap：交给卡片点击
                            } else {
                                continue
                            }
                        }
                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            // 内容跟手：dragX += delta（§5.1 世界坐标 = −drag）。
                            // 先矩形 clamp（保证 X/Y 各自可达），再收进六边形（消除空角）。
                            hull.clampDragInto(
                                bounds.clampX(camera.dragX + delta.x),
                                bounds.clampY(camera.dragY + delta.y),
                                clampBuf,
                            )
                            camera.setDrag(clampBuf[0], clampBuf[1])
                            val nowMs = change.uptimeMillis
                            val elapsed = nowMs - sampleTimeMs
                            if (elapsed >= FoliaHexGrid.velocitySampleWindowMs) {
                                velocityX = (change.position.x - sampleX) / elapsed * 1000f
                                velocityY = (change.position.y - sampleY) / elapsed * 1000f
                                sampleX = change.position.x
                                sampleY = change.position.y
                                sampleTimeMs = nowMs
                            }
                            lastX = change.position.x
                            lastY = change.position.y
                            lastTimeMs = nowMs
                            change.consume()
                        }
                        if (change.changedToUp()) break
                    }
                    if (dragging) {
                        // 终速：最后采样点到抬起点的位移（px/s）。
                        val tailMs = lastTimeMs - sampleTimeMs
                        if (tailMs > 0) {
                            velocityX = (lastX - sampleX) / tailMs * 1000f
                            velocityY = (lastY - sampleY) / tailMs * 1000f
                        }
                        if (abs(velocityX) >= FoliaHexGrid.flingStopVelocityPx || abs(velocityY) >= FoliaHexGrid.flingStopVelocityPx) {
                            jobs.fling = scope.launch {
                                runFling(camera, bounds, hull, velocityX, velocityY)
                            }
                        }
                        // §5.5：拖拽结束 50ms 后解除拖拽态并 schedule(140)。
                        jobs.commit = scope.launch {
                            delay(FoliaHexGrid.dragEndDelayMs.toLong())
                            delay(FoliaHexGrid.dragCommitDelayMs.toLong())
                            val commitIndex = camera.nearestIndexRef
                            if (commitIndex >= 0) camera.commitFocusedIndex(commitIndex)
                        }
                    }
                }
            }

        Box(modifier = canvasModifier) {
            visibleIndexes.forEach { index ->
                key(items[index].id) {
                    val coord = coords[index]
                    HexCardFrame(
                        coord = coord,
                        item = items[index],
                        layout = layout,
                        frameOptions = frameOptions,
                        camera = camera,
                        cache = cache,
                        containerCenterX = containerWidthPx / 2f,
                        containerCenterY = containerHeightPx / 2f,
                        isFocused = index == camera.focusedIndex,
                        layoutMode = layoutMode,
                        onCenter = { centerOnIndex(jobs, scope, camera, bounds, hull, coords, index, animated = true) },
                        onSelect = { onSelect(index) },
                        onOpenArtist = onOpenArtist?.let { open -> { open(items[index].id) } },
                        onOpenAlbum = onOpenAlbum?.let { open -> { open(items[index].id) } },
                        cascadeTravelPx = cascadeTravelPx,
                        revealedIds = revealedIds,
                        isCurrent = items[index].id == currentId,
                        isSelected = items[index].id in selectedIds,
                        tapSelects = tapSelects,
                    )
                }
            }
        }
    }
}

/**
 * 居中到 index 卡（§5.3）：target = (−baseX, −baseY)；
 * snap=true 走 spring(stiffness 220, damping 28)，snap=false 直接 set（瞬移）。
 */
private fun centerOnIndex(
    jobs: HexGestureJobs,
    scope: kotlinx.coroutines.CoroutineScope,
    camera: HexGridCameraState,
    bounds: DragBounds,
    hull: HexHull,
    coords: List<HexGridCoord>,
    index: Int,
    animated: Boolean,
) {
    if (index !in coords.indices) return
    jobs.fling?.cancel()
    jobs.commit?.cancel()
    val coord = coords[index]
    // 先矩形 clamp，再收进六边形：最外圈卡可能被内缩 0.5 环，
    // 但仍落在视口内且可选（不会像空角那样整屏空白）。
    val (targetX, targetY) = hull.clampDrag(
        bounds.clampX(-coord.baseX),
        bounds.clampY(-coord.baseY),
    )
    if (!animated) {
        camera.setDrag(targetX, targetY)
        camera.commitFocusedIndex(index)
        return
    }
    jobs.fling = scope.launch {
        val x = Animatable(camera.dragX)
        val y = Animatable(camera.dragY)
        val springSpec = spring<Float>(
            dampingRatio = FoliaHexGrid.centerSpringDampingRatio,
            stiffness = FoliaHexGrid.centerSpringStiffness,
        )
        coroutineScope {
            launch { x.animateTo(targetX, springSpec) { camera.setDrag(value, camera.dragY) } }
            launch { y.animateTo(targetY, springSpec) { camera.setDrag(camera.dragX, value) } }
        }
        camera.commitFocusedIndex(index)
    }
}

/**
 * 拖拽惯性（§8.1 dragTransition：timeConstant 220ms 的指数衰减，帧级实现）：
 * v ← v·e^(−dt/0.22)，位置 ← 位置 + v·dt，clamp 在 [DragBounds] 内。
 */
private suspend fun runFling(
    camera: HexGridCameraState,
    bounds: DragBounds,
    hull: HexHull,
    velocityX: Float,
    velocityY: Float,
) {
    var vx = velocityX
    var vy = velocityY
    val timeConstantSeconds = FoliaHexGrid.dragTimeConstantMs / 1000f
    var lastNanos = withFrameNanos { it }
    var prevX = camera.dragX
    var prevY = camera.dragY
    val buf = FloatArray(2)
    while (abs(vx) >= FoliaHexGrid.flingStopVelocityPx || abs(vy) >= FoliaHexGrid.flingStopVelocityPx) {
        withFrameNanos { now ->
            val dt = (now - lastNanos) / 1_000_000_000f
            lastNanos = now
            val decay = exp(-dt / timeConstantSeconds)
            vx *= decay
            vy *= decay
            hull.clampDragInto(
                bounds.clampX(camera.dragX + vx * dt),
                bounds.clampY(camera.dragY + vy * dt),
                buf,
            )
            val nextX = buf[0]
            val nextY = buf[1]
            camera.setDrag(nextX, nextY)
            // 双轴同时被边界吃掉：停止，避免死循环。
            if (nextX == prevX && nextY == prevY) {
                vx = 0f
                vy = 0f
            }
            prevX = nextX
            prevY = nextY
        }
    }
}
