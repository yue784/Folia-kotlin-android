package dev.folia.player.ui.feature.hexgrid.view

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.geometry.Rect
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
import dev.folia.player.ui.feature.hexgrid.geometry.HexWallMotion
import dev.folia.player.ui.feature.hexgrid.geometry.buildHexCoordKeyIndex
import dev.folia.player.ui.feature.hexgrid.geometry.computeDragBounds
import dev.folia.player.ui.feature.hexgrid.geometry.computeHexCardFrame
import dev.folia.player.ui.feature.hexgrid.geometry.deriveHexWallLayout
import dev.folia.player.ui.feature.hexgrid.geometry.fitGridViewCardBoxToViewport
import dev.folia.player.ui.feature.hexgrid.geometry.resolveGridViewCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.squareGridCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.resolveHexGridCoords
import dev.folia.player.ui.feature.hexgrid.geometry.resolveVisibleHexIndexes
import dev.folia.player.ui.feature.hexgrid.geometry.screenToCube
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.feature.hexgrid.state.HexGridCameraState
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.morph.MorphFlight
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMorph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** 相机位移的单对象转换器：两轴同一个 Animatable，帧内原子写入。 */
private val HexDragConverter = TwoWayConverter<Offset, AnimationVector2D>(
    convertToVector = { AnimationVector2D(it.x, it.y) },
    convertFromVector = { Offset(it.v1, it.v2) },
)

/** 手势期间的挂起任务引用（拖拽开始要清掉挂起提交与惯性）。 */
private class HexGestureJobs {
    var fling: Job? = null
    var bounce: Job? = null
    var commit: Job? = null
}

/** 单卡入场方式（major `GridView.tsx:1084-1130` / `ArtistGridView.tsx:1196-1214` 的路径）。 */
internal sealed interface HexCardEntrance {
    /** 移形换影 / 级联：从原点卡径向推进就位（500ms、0.94→1、不倾斜）。 */
    data class RadialFlyIn(val dx: Float, val dy: Float, val delayMs: Long) : HexCardEntrance

    /** 无入场计划的新卡：翻面入场（420ms、opacity 0 / scale 0.98 / rotateY −90）。 */
    data object CardFlipIn : HexCardEntrance

    /** 歌手页非简介卡：scale 0.96→1、220ms（`ArtistGridView.tsx:1213`）。 */
    data object ArtistCardIn : HexCardEntrance

    /** 歌手页简介卡：延迟 120ms，opacity 300ms、scale 420ms、0.985→1（`ArtistGridView.tsx:1104-1110`）。 */
    data object ArtistBioIn : HexCardEntrance

    /**
     * 移形换影落点卡：先隐藏，等飞行落地 + 70ms 后按同图/异图显形或翻入 260ms
     * （major `standInHandover.ts`）。
     */
    data class HeroHandover(val sequence: Int) : HexCardEntrance

    /** 中心卡（替身覆盖）或本会话已入场过的卡：直接落位。 */
    data object None : HexCardEntrance
}

/** 网格入场风格：集合/目录走 cascade/flip；歌手页按 artist 的异构入场（简介淡入、其余径向、头像静止）。 */
enum class HexEntranceStyle { COLLECTION, ARTIST }

/** 退场中的卡片快照（从 `items` 消失后继续画 360ms 退场）。 */
private data class HexExitingCard(
    val item: HexGridItemUi,
    val coord: HexGridCoord,
    val key: Int,
)

/**
 * 网格主题宿主：hex 六边形墙（对照 major `GridView.tsx` / `ArtistGridView.tsx` / `GridMap.tsx`）。
 *
 * - **窗口化渲染**：只挂载可见下标两层过滤（ring + 像素）命中的卡；
 * - **单一集中式帧驱动**：相机位移是两个 Float 快照状态，卡片在 offset/graphicsLayer
 *   内延迟读取——拖拽帧只走 placement + draw，不重组；可见窗口 derivedStateOf 去重；
 * - **焦点**：帧内只写 `nearestIndexRef`（不 setState），拖拽结束 50ms + 140ms 后提交；
 * - **惯性物理**（`HexWallMotion.kt`）：Framer `dragElastic=0.05` 越界跟手 +
 *   `dragTransition={power:0.16, timeConstant:220}` 精确积分 + `bounceStiffness 500 / damping 10` 越界回弹；
 *   六边形约束 [HexHull] 是 Android 侧的空角修复，作用在弹性/惯性的每一帧；
 * - **居中**：spring(220, 28)；断点/间距变化时按当前焦点重定位相机（major useEffect spacingX/Y）；
 * - **入场**：有移形换影计划时走径向就位（[HexCardEntrance.RadialFlyIn]），否则走卡片翻入
 *   （[HexCardEntrance.CardFlipIn]）；移除曲目走 180° 翻出。
 *
 * 与原版差异（触屏适配）：滚轮与方向键最近邻不绑定；Escape 阶梯由页面 BackHandler 承担。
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
    /**
     * 焦点卡点击 = 选择（major `openWhenFocusedOnCardClick`）。
     * 默认 true 保持歌手页 / 目录页既有语义；集合页按 major 传 false —— 点卡只居中，
     * 播放走右下播放钮（播放钮只在卡心距视口中心 < 40dp 时出现/可点）。
     */
    openWhenFocusedOnCardClick: Boolean = true,
    /** 当前曲的播放钮画成暂停 / 继续；需要同时给 [onTogglePlayback]。 */
    isPlaying: Boolean = false,
    /** 当前曲的暂停 / 继续；null = 不切换（播放钮仍是「立即播放」）。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 单曲加入队列（参数是条目下标）；null = 不画入队钮。 */
    onAddQueue: ((Int) -> Unit)? = null,
    /** 收进速记簿；null = 不画右上那颗。 */
    onCollect: ((Int) -> Unit)? = null,
    /** 收藏到歌单；null = 不画右上那颗。 */
    onSaveToPlaylist: ((Int) -> Unit)? = null,
    /** 编辑模式（major `isEditMode`）：显示移除钮、隐藏播放/入队/悬浮钮，点卡不触发选择。 */
    isEditMode: Boolean = false,
    /** 编辑模式的移除钮（参数是条目下标）；null = 该类卡没有移除能力，不画。 */
    onRemoveTrack: ((Int) -> Unit)? = null,
    /** 正在播放 180° 翻出动画的条目 id（major `removingTrackKeys`）。 */
    removingIds: Set<String> = emptySet(),
    /**
     * 定位正在播放：把 [locateIndex] 这张卡居中（[locateNonce] 变化才再次执行，同一下标可重复点）。
     * null = 没有定位目标（不执行）。
     */
    locateIndex: Int? = null,
    locateNonce: Int = 0,
    /** 移形换影落点回调：报告当前中心卡的实测矩形，供导航根上的飞行层承接。 */
    onHeroBounds: ((Rect) -> Unit)? = null,
    /** 入场风格：集合/目录默认 cascade/flip；歌手页用 [HexEntranceStyle.ARTIST]。 */
    entranceStyle: HexEntranceStyle = HexEntranceStyle.COLLECTION,
    /** 径向入场与散开的原点下标（null = 当前焦点 / 初始焦点卡；歌手页传 0 = 头像）。 */
    radialOriginIndex: Int? = null,
    /** 移形换影落点卡下标（null = 与 [radialOriginIndex] 相同；歌手页传 0 = 头像）。 */
    morphLandingIndex: Int? = null,
    /** 返程散开触发：每次递增；0 = 不触发（`morphScatter.ts`）。 */
    scatterNonce: Int = 0,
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
        // 横竖屏比例适配：断点表按视口宽选档后，若焦点卡高超过视口高度的 70%（800×360 这类横屏手机），
        // 整只卡盒等比缩小——不在这里单独改 maxDistance / 间距（那会让衰减与密度和 major 失配）。
        // 调用方给了 boxOverride（歌手页异构卡）时不缩放：那套坐标由调用方按自己的盒算好。
        val box: GridCardBox = remember(maxWidth.value, maxHeight.value, squareCards, boxOverride) {
            boxOverride ?: resolveGridViewCardBox(maxWidth.value)
                .let { if (squareCards) squareGridCardBox(it) else it }
                .let { fitGridViewCardBoxToViewport(it, maxHeight.value, FoliaHexGrid.centerScale) }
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
                // major `GridView.tsx:384`：maxDistance 就是断点表那一档的值，不在视图层二次覆盖。
                maxDistance = boxPx.maxDistance,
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
        val latestLoadCover = rememberUpdatedState(loadCover)
        val cache = remember { HexCoverCache { albumId, sizePx -> latestLoadCover.value(albumId, sizePx) } }
        val preloadScope = rememberCoroutineScope()
        DisposableEffect(cache, preloadScope) {
            cache.attach(preloadScope)
            onDispose { cache.detach(preloadScope) }
        }
        LaunchedEffect(cache, visibleIndexes) {
            val visibleItems = visibleIndexes.map { items[it] }
            val albumIds = visibleItems.filter { it.coverUrl.isNullOrBlank() }
                .map { it.coverAlbumId }.filter { it >= 0 }
            val urls = visibleItems.mapNotNull { it.coverUrl?.takeIf(String::isNotBlank) }
            cache.retainVisible(albumIds.toSet(), urls.toSet())
            cache.preload(albumIds, FoliaHexGrid.coverRequestPx)
            cache.preloadUrls(urls, FoliaHexGrid.coverRequestPx)
        }

        // ---- §5.6 首次定位只允许一次（shouldApplyInitialGridFocus）----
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

        // ---- 断点 / 间距变化时保持焦点居中（GridView.tsx:895-903 useEffect spacingX/Y）----
        // 窗口跨断点时 baseCoords 整体换了间距，旧 dragX/dragY 会指向别处；瞬移到当前焦点卡。
        LaunchedEffect(boxPx.spacingX, boxPx.spacingY) {
            val focus = camera.focusedIndex.takeIf { it in coords.indices }
                ?: camera.nearestIndexRef.takeIf { it in coords.indices }
            if (focus != null && coords.isNotEmpty()) {
                val coord = coords[focus]
                val (tx, ty) = hull.clampDrag(bounds.clampX(-coord.baseX), bounds.clampY(-coord.baseY))
                camera.setDrag(tx, ty)
            }
        }

        // ---- 定位正在播放（major GridLocateButton → centerOnIndex）：nonce 变化才重新居中 ----
        val latestLocateIndex = rememberUpdatedState(locateIndex)
        LaunchedEffect(locateNonce) {
            if (locateNonce > 0) {
                val target = latestLocateIndex.value
                if (target != null && target in coords.indices) {
                    centerOnIndex(jobs, scope, camera, bounds, hull, coords, target, animated = true)
                }
            }
        }

        // ---- 入场计划（major `GridView.tsx:1084-1130` / `ArtistGridView.tsx:987-1214`）----
        // 首屏进入恒有入场计划（去程为 'morph'、其余为 'cascade'）：非落点卡按距原点的径向距离错峰就位；
        // 落点卡在 'morph' 时由替身接管（[HexCardEntrance.HeroHandover]，等飞行落地后显形或翻入）。
        // 歌手页：头像卡是落点/原点且本身不做入场，简介卡延迟淡入，其余卡径向就位。
        // 墙挂载后新出现的卡才走翻面入场（opacity 0 / scale 0.98 / rotateY −90）。useProgressiveItemEntrance：每卡只播一次。
        // 每张卡的入场方式在它第一次进入这面墙时定下并固定（major `useProgressiveItemEntrance`：每卡只播一次）。
        // 不能直接拿 hasMorphPlan / morphSeq 当 remember 的 key 整表重算：去程飞行结束、计划从 'morph' 清空时，
        // 已就位的卡会被重新判成翻面入场，于是「先渲染完，再集体翻一次面」。
        val assignedEntrances = remember(items.firstOrNull()?.id, camera) { HashMap<String, HexCardEntrance>() }
        val focusHeroIndex = camera.focusedIndex.takeIf { it in coords.indices }
            ?: initialFocusIndex.coerceIn(0, coords.lastIndex)
        val radialIndex = (radialOriginIndex ?: focusHeroIndex).coerceIn(0, coords.lastIndex)
        val landingIndex = (morphLandingIndex ?: radialIndex).coerceIn(0, coords.lastIndex)
        val morph = LocalMorphFlight.current
        val reducedMorph = LocalReducedMorph.current
        // 只有去程移形换影计划才让落点卡由替身接管、其余卡径向就位；无计划时走翻面/歌手入场。
        val hasMorphPlan = morph?.flight?.direction == MorphFlight.Direction.IN
        val morphSeq = morph?.flight?.sequence ?: 0
        val entranceById = remember(
            items,
            coords,
            boxPx,
            containerWidthPx,
            containerHeightPx,
            radialIndex,
            landingIndex,
            hasMorphPlan,
            morphSeq,
            entranceStyle,
        ) {
            val result = HashMap<String, HexCardEntrance>(items.size)
            val origin = coords.getOrNull(radialIndex)
            val firstPass = assignedEntrances.isEmpty()
            val reach = GridMorph.entranceTravel(containerWidthPx, containerHeightPx)
            val spacing = maxOf(boxPx.spacingX, boxPx.spacingY)
            fun radial(index: Int, item: HexGridItemUi): HexCardEntrance? {
                val base = origin ?: return null
                if (!(hasMorphPlan || firstPass)) return null
                val flyIn = HexWallMotion.flyInOf(
                    cardX = coords[index].baseX,
                    cardY = coords[index].baseY,
                    originX = base.baseX,
                    originY = base.baseY,
                    spacing = spacing,
                    reach = reach,
                    seed = GridMorph.seedFor(item.id),
                )
                return HexCardEntrance.RadialFlyIn(
                    dx = flyIn.x,
                    dy = flyIn.y,
                    delayMs = (flyIn.delay * 1000f).toLong(),
                )
            }
            for (index in coords.indices) {
                val item = items.getOrNull(index) ?: break
                // 已分配过的卡直接沿用，绝不因飞行结束而换成另一种入场。
                val assigned = assignedEntrances[item.id] ?: when {
                    // 落点卡（集合中心卡 / 歌手头像）：飞行未到前隐藏，由替身交接显形。
                    index == landingIndex && hasMorphPlan -> HexCardEntrance.HeroHandover(morphSeq)
                    // 歌手页：头像静止、简介独立淡入、其余卡径向；无径向可用时退化翻面。
                    entranceStyle == HexEntranceStyle.ARTIST -> when (item.kind) {
                        HexItemKind.AVATAR -> HexCardEntrance.None
                        HexItemKind.BIO -> HexCardEntrance.ArtistBioIn
                        else -> radial(index, item) ?: HexCardEntrance.ArtistCardIn
                    }
                    else -> radial(index, item) ?: HexCardEntrance.CardFlipIn
                }.also { assignedEntrances[item.id] = it }
                result[item.id] = assigned
            }
            result
        }
        val latestOnHeroBounds = rememberUpdatedState(onHeroBounds)

        // ---- 退场动画：从 items 消失的屏内卡继续画 360ms（major AnimatePresence exit）----
        // 坐标必须用「items 变化前最后一帧」的快照：新 items 重算的 coords 已按新下标映射，
        // 过滤/排序后旧 id 可能落到别的坐标甚至消失。removingIds 的卡已由 180° 翻出负责，
        // 不能在这里再发一遍 360° 退场。
        val exitCards = remember(camera) { mutableStateListOf<HexExitingCard>() }
        val coordsByIdNow = remember { HashMap<String, HexGridCoord>() }
        for (index in coords.indices) {
            val item = items.getOrNull(index) ?: break
            coordsByIdNow[item.id] = coords[index]
        }
        val coordsByIdBefore = remember(camera) { HashMap<String, HexGridCoord>() }
        val dragBefore = remember(camera) { floatArrayOf(0f, 0f) }
        val flippedOutIds = remember(camera) { mutableStateListOf<String>() }
        LaunchedEffect(removingIds) {
            for (id in removingIds) {
                if (id !in flippedOutIds) flippedOutIds.add(id)
            }
        }
        val previousItems = remember(camera) { arrayOf(items) }
        var exitSeq = remember(camera) { intArrayOf(0) }
        LaunchedEffect(items) {
            val prev = previousItems[0]
            if (prev === items) {
                coordsByIdBefore.clear()
                coordsByIdBefore.putAll(coordsByIdNow)
                dragBefore[0] = camera.dragX
                dragBefore[1] = camera.dragY
                return@LaunchedEffect
            }
            val newIds = items.mapTo(HashSet(items.size)) { it.id }
            if (!reducedMorph) {
                for (old in prev) {
                    if (old.id in newIds || old.id in flippedOutIds) continue
                    val coord = coordsByIdBefore[old.id] ?: continue
                    val frame = computeHexCardFrame(coord, dragBefore[0], dragBefore[1], frameOptions)
                    if (frame.opacity <= 0.05f) continue
                    exitSeq[0] += 1
                    exitCards.add(HexExitingCard(old, coord, exitSeq[0]))
                }
            }
            flippedOutIds.removeAll { it !in newIds }
            coordsByIdBefore.clear()
            coordsByIdBefore.putAll(coordsByIdNow)
            dragBefore[0] = camera.dragX
            dragBefore[1] = camera.dragY
            previousItems[0] = items
        }

        // ---- 返程散开：其余可见卡沿径向推出（major `scatterCards`）----
        val scatterSpecs = remember(camera) { mutableStateMapOf<String, HexWallMotion.ScatterPush>() }
        LaunchedEffect(scatterNonce) {
            if (scatterNonce <= 0) return@LaunchedEffect
            scatterSpecs.clear()
            if (reducedMorph) return@LaunchedEffect
            val origin = coords.getOrNull(radialIndex) ?: return@LaunchedEffect
            val originX = origin.baseX + camera.dragX
            val originY = origin.baseY + camera.dragY
            val reach = GridMorph.entranceTravel(containerWidthPx, containerHeightPx)
            val candidates = visibleIndexes
                .asSequence()
                .filter { it != radialIndex && it in items.indices }
                .map { index ->
                    val c = coords[index]
                    Triple(items[index].id, c, hypot(c.baseX + camera.dragX - originX, c.baseY + camera.dragY - originY))
                }
                .sortedBy { it.third }
                .take(GridMorph.SCATTER_MOST)
                .toList()
            val farthest = candidates.maxOfOrNull { it.third } ?: 1f
            for ((id, coord, _) in candidates) {
                scatterSpecs[id] = HexWallMotion.scatterPushOf(
                    cardX = coord.baseX + camera.dragX,
                    cardY = coord.baseY + camera.dragY,
                    originX = originX,
                    originY = originY,
                    reach = reach,
                    farthest = farthest,
                    seed = GridMorph.seedFor(id),
                )
            }
        }

        val canvasModifier = Modifier
            .fillMaxSize()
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
                                // §8.1：拖拽开始清掉挂起提交与惯性/回弹。
                                dragging = true
                                jobs.fling?.cancel()
                                jobs.bounce?.cancel()
                                jobs.commit?.cancel()
                            } else if (change.changedToUp()) {
                                break // tap：交给卡片点击
                            } else {
                                continue
                            }
                        }
                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            // 内容跟手：dragX += delta；越界部分按 dragElastic 0.05 跟手，
                            // 再收进六边形（Android 侧的空角约束，不让它落进空角）。
                            val rawX = camera.dragX + delta.x
                            val rawY = camera.dragY + delta.y
                            hull.clampDragInto(rawX, rawY, clampBuf)
                            val overX = rawX - clampBuf[0]
                            val overY = rawY - clampBuf[1]
                            camera.setDrag(
                                clampBuf[0] + overX * HexWallMotion.DRAG_ELASTIC,
                                clampBuf[1] + overY * HexWallMotion.DRAG_ELASTIC,
                            )
                            val nowMs = change.uptimeMillis
                            val elapsed = nowMs - sampleTimeMs
                            if (elapsed >= HexWallMotion.VELOCITY_SAMPLE_WINDOW_MS) {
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
                        val tailMs = lastTimeMs - sampleTimeMs
                        if (tailMs > 0) {
                            velocityX = (lastX - sampleX) / tailMs * 1000f
                            velocityY = (lastY - sampleY) / tailMs * 1000f
                        }
                        // 松手时若停在弹性越界区：spring(500, 10) 接回边界（Framer inertia checkCatchBoundary）。
                        hull.clampDragInto(camera.dragX, camera.dragY, clampBuf)
                        val outOfBounds = abs(camera.dragX - clampBuf[0]) > 0.5f ||
                            abs(camera.dragY - clampBuf[1]) > 0.5f
                        if (outOfBounds) {
                            jobs.bounce = scope.launch {
                                bounceToBounds(camera, clampBuf[0], clampBuf[1], velocityX, velocityY)
                            }
                        } else if (abs(velocityX) >= HexWallMotion.MIN_FLING_VELOCITY_PX ||
                            abs(velocityY) >= HexWallMotion.MIN_FLING_VELOCITY_PX
                        ) {
                            jobs.fling = scope.launch {
                                runFling(camera, hull, velocityX, velocityY)
                            }
                        }
                        // §5.5：拖拽结束 50ms + 140ms 后提交焦点。
                        jobs.commit = scope.launch {
                            delay(HexWallMotion.DRAG_END_DELAY_MS.toLong())
                            delay(HexWallMotion.DRAG_COMMIT_DELAY_MS.toLong())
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
                    val item = items[index]
                    val isCurrentItem = item.id == currentId
                    val playbackMark = if (isCurrentItem && onTogglePlayback != null) {
                        if (isPlaying) CardPlaybackMark.Playing else CardPlaybackMark.Paused
                    } else {
                        null
                    }
                    HexCardFrame(
                        coord = coord,
                        item = item,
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
                        onOpenArtist = onOpenArtist?.let { open -> { open(item.id) } },
                        onOpenAlbum = onOpenAlbum?.let { open -> { open(item.id) } },
                        entrance = entranceById[item.id] ?: HexCardEntrance.None,
                        removing = item.id in removingIds,
                        scatterKey = scatterNonce,
                        scatter = scatterSpecs[item.id],
                        onHeroBounds = if (index == landingIndex) {
                            { rect ->
                                latestOnHeroBounds.value?.invoke(rect)
                                // 去程落点：连同落点卡封面一起交给飞行层（判定同图 / 换页图）。
                                morph?.land(rect, item.coverAlbumId)
                                // 嵌套返程落点：上一层恢复后的中心卡（major armNestedExit → probeMorphTarget）。
                                val outbound = morph?.flight
                                if (outbound?.direction == MorphFlight.Direction.OUT && outbound.nested) {
                                    morph.landReturn(rect, item.coverAlbumId)
                                }
                            }
                        } else {
                            null
                        },
                        isCurrent = isCurrentItem,
                        isSelected = item.id in selectedIds,
                        tapSelects = tapSelects,
                        playbackMark = playbackMark,
                        onTogglePlayback = onTogglePlayback,
                        onAddQueue = onAddQueue?.let { add -> { add(index) } },
                        onCollect = onCollect?.let { collect -> { collect(index) } },
                        onSaveToPlaylist = onSaveToPlaylist?.let { save -> { save(index) } },
                        isEditMode = isEditMode,
                        onRemoveTrack = onRemoveTrack?.let { remove -> { remove(index) } },
                        openWhenFocusedOnCardClick = openWhenFocusedOnCardClick,
                        isCurrentPlaying = isCurrentItem && isPlaying,
                    )
                }
            }
            // 退场卡（360ms）：画在可见卡之上，动画结束由回调从列表移除。
            exitCards.forEach { card ->
                key("exit-${card.key}") {
                    HexCardFrame(
                        coord = card.coord,
                        item = card.item,
                        layout = layout,
                        frameOptions = frameOptions,
                        camera = camera,
                        cache = cache,
                        containerCenterX = containerWidthPx / 2f,
                        containerCenterY = containerHeightPx / 2f,
                        isFocused = false,
                        layoutMode = layoutMode,
                        onCenter = {},
                        onSelect = {},
                        exiting = true,
                        onExitFinished = { exitCards.removeAll { it.key == card.key } },
                    )
                }
            }
        }
    }
}

/**
 * 居中到 index 卡（GridView.tsx:906-921）：target = (−baseX, −baseY)；
 * snap=true 走 spring(220, 28)，snap=false 直接 set（瞬移）。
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
    jobs.bounce?.cancel()
    jobs.commit?.cancel()
    val coord = coords[index]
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
        // 单 Animatable(Offset) 驱动两轴：避免双协程分别读写 camera.dragX/dragY 的帧内竞态。
        val springSpec = spring<Offset>(
            dampingRatio = HexWallMotion.CENTER_SPRING_DAMPING / (2f * sqrt(HexWallMotion.CENTER_SPRING_STIFFNESS)),
            stiffness = HexWallMotion.CENTER_SPRING_STIFFNESS,
            visibilityThreshold = Offset(0.1f, 0.1f),
        )
        Animatable(Offset(camera.dragX, camera.dragY), HexDragConverter).animateTo(
            Offset(targetX, targetY),
            springSpec,
        ) {
            camera.setDrag(value.x, value.y)
        }
        camera.commitFocusedIndex(index)
    }
}

/**
 * 拖拽惯性（motion-dom `inertia.ts` 精确积分）：
 * `amplitude = power × velocity`，`target = origin + amplitude`，
 * `value(t) = target − amplitude·e^(−t/timeConstant)`；撞到六边形边界时转 spring(500, 10) 回弹。
 */
private suspend fun runFling(
    camera: HexGridCameraState,
    hull: HexHull,
    velocityX: Float,
    velocityY: Float,
) {
    val ampX = HexWallMotion.inertiaAmplitude(velocityX)
    val ampY = HexWallMotion.inertiaAmplitude(velocityY)
    val originX = camera.dragX
    val originY = camera.dragY
    var elapsedMs = 0f
    var lastNanos = withFrameNanos { it }
    val buf = FloatArray(2)
    while (!HexWallMotion.inertiaDone(elapsedMs, ampX) || !HexWallMotion.inertiaDone(elapsedMs, ampY)) {
        val collision = withFrameNanos { now ->
            val dtMs = (now - lastNanos) / 1_000_000f
            lastNanos = now
            elapsedMs += dtMs
            val rawX = HexWallMotion.inertiaPosition(originX, ampX, elapsedMs)
            val rawY = HexWallMotion.inertiaPosition(originY, ampY, elapsedMs)
            hull.clampDragInto(rawX, rawY, buf)
            val boundaryX = buf[0]
            val boundaryY = buf[1]
            val hit = abs(boundaryX - rawX) > 0.5f || abs(boundaryY - rawY) > 0.5f
            // 越界部分按 dragElastic 0.05 跟手，再交给 spring(500, 10) 弹回边界（Framer checkCatchBoundary）。
            camera.setDrag(
                boundaryX + (rawX - boundaryX) * HexWallMotion.DRAG_ELASTIC,
                boundaryY + (rawY - boundaryY) * HexWallMotion.DRAG_ELASTIC,
            )
            hit
        }
        if (collision) {
            hull.clampDragInto(camera.dragX, camera.dragY, buf)
            bounceToBounds(
                camera,
                buf[0],
                buf[1],
                HexWallMotion.inertiaVelocity(elapsedMs, ampX),
                HexWallMotion.inertiaVelocity(elapsedMs, ampY),
            )
            return
        }
    }
}

/** 越界回弹（Framer inertia.ts bounceStiffness 500 / bounceDamping 10）。 */
private suspend fun bounceToBounds(
    camera: HexGridCameraState,
    targetX: Float,
    targetY: Float,
    velocityX: Float,
    velocityY: Float,
) {
    val spec = spring<Offset>(
        dampingRatio = HexWallMotion.bounceSpringDampingRatio,
        stiffness = HexWallMotion.BOUNCE_STIFFNESS,
        visibilityThreshold = Offset(0.1f, 0.1f),
    )
    Animatable(Offset(camera.dragX, camera.dragY), HexDragConverter).animateTo(
        Offset(targetX, targetY),
        spec,
        initialVelocity = Offset(velocityX, velocityY),
    ) {
        camera.setDrag(value.x, value.y)
    }
}
