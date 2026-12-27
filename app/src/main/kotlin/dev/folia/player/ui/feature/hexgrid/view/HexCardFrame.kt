package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import dev.folia.domain.model.GridMorph
import dev.folia.player.ui.feature.hexgrid.geometry.HexFrameOptions
import dev.folia.player.ui.feature.hexgrid.geometry.HexGridCoord
import dev.folia.player.ui.feature.hexgrid.geometry.HexWallLayout
import dev.folia.player.ui.feature.hexgrid.geometry.computeHexCardFrame
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.feature.hexgrid.state.HexGridCameraState
import dev.folia.player.ui.theme.LocalReducedMorph
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 单卡渲染帧的 Compose 封装（契约 10 号 §6「渲染循环」的 Compose 等价实现）：
 *
 * - 帧值由纯函数 [computeHexCardFrame] 直接算出（§13.4 门禁：禁止在 Composable 里重写公式）；
 * - **offset / graphicsLayer 内延迟读取**相机位移：拖拽帧只触发 placement + draw，不触发重组；
 * - zIndex 是 50 档整数离散值，单独派生，只在整数变化时才重组；
 * - 可见窗口由 HexGridView 的可见下标（renderedIndexes 等价物）控制，窗口外不挂载。
 */
@Composable
internal fun HexCardFrame(
    coord: HexGridCoord,
    item: HexGridItemUi,
    layout: HexWallLayout,
    frameOptions: HexFrameOptions,
    camera: HexGridCameraState,
    cache: HexCoverCache,
    containerCenterX: Float,
    containerCenterY: Float,
    isFocused: Boolean,
    layoutMode: PolaroidLayout,
    onCenter: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    /** 级联入场的推进距离（px），由外层按容器尺寸算好（契约 18 号 §4.5）。 */
    cascadeTravelPx: Float = 0f,
    /** 已播过入场的 id 集合：滚动回视野的卡不再重播。null = 不做级联。 */
    revealedIds: MutableSet<String>? = null,
    /** 是否是正在播放的那一条。 */
    isCurrent: Boolean = false,
    /** 卡面歌手/专辑链接（见 PolaroidCard）。 */
    onOpenArtist: (() -> Unit)? = null,
    onOpenAlbum: (() -> Unit)? = null,
    /** 目录页批选：已选中（画勾选角标）/ 点卡即切换（不再要求先居中）。 */
    isSelected: Boolean = false,
    tapSelects: Boolean = false,
    /** 当前曲的播放钮画成暂停 / 继续（major `playbackMark`）。 */
    playbackMark: CardPlaybackMark? = null,
    /** 当前曲的暂停 / 继续。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 单曲加入队列（null = 不画入队钮）。 */
    onAddQueue: (() -> Unit)? = null,
    /** 收进速记簿（null = 不画）。 */
    onCollect: (() -> Unit)? = null,
    /** 收藏到歌单（null = 不画）。 */
    onSaveToPlaylist: (() -> Unit)? = null,
    /** 编辑模式：显示移除钮、隐藏播放/入队/悬浮钮。 */
    isEditMode: Boolean = false,
    /** 编辑模式的移除钮（null = 不给移除，不画）。 */
    onRemoveTrack: (() -> Unit)? = null,
    /** 焦点卡点击 = 选择（major `openWhenFocusedOnCardClick`）。 */
    openWhenFocusedOnCardClick: Boolean = true,
    /** 当前卡正在播放（双击不再触发播放）。 */
    isCurrentPlaying: Boolean = false,
) {
    val density = LocalDensity.current
    // 异构节点（歌手页的头像 / 简介）自带尺寸；普通卡沿用整墙卡盒。
    val cardWidthPx = item.widthDp?.let { with(density) { it.dp.toPx() } } ?: layout.box.cardWidth
    val cardHeightPx = item.heightDp?.let { with(density) { it.dp.toPx() } } ?: layout.box.cardHeight
    val cardWidth: Dp = with(density) { cardWidthPx.toDp() }
    val cardHeight: Dp = with(density) { cardHeightPx.toDp() }

    // 级联入场（契约 18 号 §4.5 / 21 号 §3.3）：短推进 + 轻微缩放 + 紧错峰，**不倾斜**。
    // 环距越远起步越晚；种子来自卡 id，跨重组稳定。滚动新进视野只播一次。
    val reducedMorph = LocalReducedMorph.current
    val ringDistance = maxOf(abs(coord.cube.x), abs(coord.cube.y), abs(coord.cube.z))
    val cascadeEased = (ringDistance / 5f).coerceIn(0f, 1f)
    val reveal = remember {
        Animatable(if (reducedMorph || revealedIds == null || item.id in revealedIds) 1f else 0f)
    }
    val cascadeEasing = remember { CubicBezierEasing(0.2f, 0f, 0.2f, 1f) }
    LaunchedEffect(revealedIds, item.id, reducedMorph) {
        val ids = revealedIds
        if (reducedMorph || ids == null || item.id in ids) {
            ids?.add(item.id)
            reveal.snapTo(1f)
            return@LaunchedEffect
        }
        ids.add(item.id)
        val delayMs = (GridMorph.cascadeDelayS(cascadeEased, GridMorph.seedFor(item.id)) * 1000f).toLong()
        delay(delayMs)
        reveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = GridMorph.CASCADE_MS, easing = cascadeEasing),
        )
    }

    // 每卡帧（derivedStateOf：读相机位移，结构相等去重）。
    val frameState = remember(coord, frameOptions, camera) {
        derivedStateOf {
            computeHexCardFrame(
                coord = coord,
                dragX = camera.dragX,
                dragY = camera.dragY,
                options = frameOptions,
            )
        }
    }
    // zIndex 整数离散（§4.2：中心 50 → 远端 1）：只在整数变化时触发重组。
    val zIndexState = remember(frameState) { derivedStateOf { frameState.value.zIndex } }
    // 播放钮（距离 < 40 才出现）与入队钮（lodStart..lodEnd 之外不可点）的指针开关：
    // 只在「是否可点」翻转时重组，逐帧透明度仍走 draw 阶段（见 PolaroidCard 的 graphicsLayer）。
    val playVisible by remember(frameState) { derivedStateOf { frameState.value.playOpacity > 0f } }
    val queueVisible by remember(frameState) { derivedStateOf { frameState.value.queueOpacity > 0f } }

    Box(
        modifier = modifier
            .offset {
                // 延迟读取：只触发 placement pass，不触发重组（§6 性能关键）。
                val frame = frameState.value
                IntOffset(
                    (containerCenterX + frame.centerX - cardWidthPx / 2f).roundToInt(),
                    (containerCenterY + frame.centerY - cardHeightPx / 2f).roundToInt(),
                )
            }
            .zIndex(zIndexState.value.toFloat())
            .graphicsLayer {
                val frame = frameState.value
                val progress = reveal.value
                // 级联：自下而上浮入 travel × (1 − p)，缩放从 CASCADE_MIN_SCALE 长到 1。
                val cascadeScale = GridMorph.CASCADE_MIN_SCALE +
                    (1f - GridMorph.CASCADE_MIN_SCALE) * progress
                translationY = (1f - progress) * cascadeTravelPx * GridMorph.CASCADE_FROM_BELOW
                scaleX = frame.scale * cascadeScale
                scaleY = frame.scale * cascadeScale
                // 前 20% 快速淡入，避免半透明卡在错峰期间互相透出。
                alpha = frame.opacity * (progress / 0.2f).coerceIn(0f, 1f)
                // §9.2 transformOrigin: center center；perspective 1200px 仅 morph 转场用，一期不实现。
                transformOrigin = TransformOrigin.Center
            },
    ) {
        when (item.kind) {
            HexItemKind.AVATAR -> ArtistAvatarCard(
                item = item,
                size = cardWidth,
                cache = cache,
                isFocused = isFocused,
                onCenter = onCenter,
                onSelect = onSelect,
            )

            HexItemKind.BIO -> ArtistBioCard(
                item = item,
                width = cardWidth,
                height = cardHeight,
                isFocused = isFocused,
                onCenter = onCenter,
                onSelect = onSelect,
            )

            HexItemKind.CARD -> PolaroidCard(
                item = item,
                layout = layoutMode,
                cardWidth = cardWidth,
                cardHeight = cardHeight,
                cache = cache,
                isFocused = isFocused,
                isCurrent = isCurrent,
                onCenter = onCenter,
                onSelect = onSelect,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                isSelected = isSelected,
                tapSelects = tapSelects,
                playbackMark = playbackMark,
                onTogglePlayback = onTogglePlayback,
                onAddQueue = onAddQueue,
                onCollect = onCollect,
                onSaveToPlaylist = onSaveToPlaylist,
                isEditMode = isEditMode,
                onRemoveTrack = onRemoveTrack,
                openWhenFocusedOnCardClick = openWhenFocusedOnCardClick,
                isCurrentPlaying = isCurrentPlaying,
                // 拖拽帧值只在 draw 阶段读（graphicsLayer lambda），不触发重组。
                playOpacity = { frameState.value.playOpacity },
                playScale = { frameState.value.playScale },
                queueOpacity = { frameState.value.queueOpacity },
                playVisible = playVisible,
                queueVisible = queueVisible,
            )
        }
    }
}
