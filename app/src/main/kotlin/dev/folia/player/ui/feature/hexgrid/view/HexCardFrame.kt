package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.folia.domain.model.GridMorph
import dev.folia.player.ui.feature.hexgrid.geometry.HexFrameOptions
import dev.folia.player.ui.feature.hexgrid.geometry.HexGridCoord
import dev.folia.player.ui.feature.hexgrid.geometry.HexWallLayout
import dev.folia.player.ui.feature.hexgrid.geometry.HexWallMotion
import dev.folia.player.ui.feature.hexgrid.geometry.computeHexCardFrame
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.feature.hexgrid.state.HexGridCameraState
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.morph.MorphHandover
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.LocalReducedMorph
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 单卡渲染帧的 Compose 封装（契约 10 号 §6「渲染循环」的 Compose 等价实现）：
 *
 * - 帧值由纯函数 [computeHexCardFrame] 直接算出；
 * - **offset / graphicsLayer 内延迟读取**相机位移：拖拽帧只触发 placement + draw，不重组；
 * - zIndex 是 50 档整数离散值，单独派生，只在整数变化时才重组；
 * - 可见窗口由 HexGridView 的可见下标控制，窗口外不挂载。
 *
 * 入场/退场按 major `GridView.tsx:1164-1208`、`ArtistGridView.tsx:1104-1215`：
 * - [HexCardEntrance.RadialFlyIn]：移形换影 / 级联时从中心卡径向就位（500ms、0.94→1、不倾斜）；
 * - [HexCardEntrance.CardFlipIn]：无移形换影计划时翻面入场（420ms、rotateY −90→0）；
 * - [HexCardEntrance.ArtistCardIn]：歌手页非简介卡（220ms、scale 0.96）；
 * - [HexCardEntrance.ArtistBioIn]：歌手页简介卡（延迟 120ms；opacity 300ms，scale 420ms、0.985→1）；
 * - [HexCardEntrance.HeroHandover]：落点卡先隐藏，等飞行落地 + 70ms 后按同图/异图显形或翻入 260ms；
 * - [removing]：编辑模式移除曲目 180° 翻出（460ms）；
 * - [exiting]：列表中移除卡的退场（360ms、scale 0.98、rotateY 90）；
 * - [scatter]：返程时其余卡沿径向散开（420ms、错峰 70ms、scale 0.92、微旋转）。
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
    /** 入场方式（major `GridView.tsx:1084-1130` / `ArtistGridView.tsx:1196-1214`）。 */
    entrance: HexCardEntrance = HexCardEntrance.None,
    /** 正在播放 180° 翻出动画（major `removingTrackKeys`）。 */
    removing: Boolean = false,
    /** 整卡退场（从列表移除时 360ms 淡出 + rotateY 90）。 */
    exiting: Boolean = false,
    /** 退场动画结束（宿主从退场列表中移除）。 */
    onExitFinished: (() -> Unit)? = null,
    /** 返程散开：nonce 变化（每轮一次）+ 本卡计算好的推离量。 */
    scatterKey: Int = 0,
    scatter: HexWallMotion.ScatterPush? = null,
    /** 落点卡实测矩形上报（移形换影落点）。 */
    onHeroBounds: ((Rect) -> Unit)? = null,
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
    val cardWidthPx = item.widthDp?.let { with(density) { it.dp.toPx() } } ?: layout.box.cardWidth
    val cardHeightPx = item.heightDp?.let { with(density) { it.dp.toPx() } } ?: layout.box.cardHeight
    val cardWidth: Dp = with(density) { cardWidthPx.toDp() }
    val cardHeight: Dp = with(density) { cardHeightPx.toDp() }

    val reducedMorph = LocalReducedMorph.current
    val morph = LocalMorphFlight.current

    // ---- 入场 ----
    val playEntrance = entrance != HexCardEntrance.None && !reducedMorph
    val reveal = remember(item.id) { Animatable(if (playEntrance) 0f else 1f) }
    // 歌手页简介卡的 opacity 与 scale 是两条不同时长/延迟的曲线（300ms / 420ms）。
    val bioFade = remember(item.id) { Animatable(if (entrance == HexCardEntrance.ArtistBioIn && !reducedMorph) 0f else 1f) }
    LaunchedEffect(item.id, entrance, reducedMorph) {
        if (!playEntrance) {
            reveal.snapTo(1f)
            bioFade.snapTo(1f)
            return@LaunchedEffect
        }
        when (entrance) {
            is HexCardEntrance.RadialFlyIn -> {
                delay(entrance.delayMs)
                reveal.animateTo(1f, tween(GridMorph.FLY_IN_MS, easing = FoliaGridMotion.flightEase))
            }
            HexCardEntrance.CardFlipIn -> {
                reveal.animateTo(1f, tween(GridMorph.CARD_ENTRANCE_MS, easing = FoliaGridMotion.cardEnterEase))
            }
            HexCardEntrance.ArtistCardIn -> {
                reveal.animateTo(1f, tween(GridMorph.ARTIST_CARD_ENTER_MS, easing = FoliaGridMotion.cardEnterEase))
            }
            HexCardEntrance.ArtistBioIn -> {
                reveal.snapTo(0f)
                bioFade.snapTo(0f)
                delay(GridMorph.ARTIST_BIO_DELAY_MS.toLong())
                coroutineScope {
                    launch {
                        reveal.animateTo(1f, tween(GridMorph.ARTIST_BIO_SCALE_MS, easing = FoliaGridMotion.flightEase))
                    }
                    launch {
                        bioFade.animateTo(1f, tween(GridMorph.ARTIST_BIO_FADE_MS, easing = FoliaGridMotion.easeOut))
                    }
                }
            }
            is HexCardEntrance.HeroHandover -> {
                // 落点卡先隐藏（standInHandover.ts 的 hold）：飞行落地 +70ms 后显形或翻入。
                reveal.snapTo(0f)
                val controller = morph
                if (controller == null) {
                    reveal.snapTo(1f)
                } else {
                    val seq = entrance.sequence
                    snapshotFlow {
                        val f = controller.flight
                        f == null || f.sequence != seq || controller.landedSequence == seq
                    }.first { it }
                    val f = controller.flight
                    if (f == null || f.sequence != seq || controller.landedSequence != seq) {
                        reveal.snapTo(1f)
                    } else {
                        delay(GridMorph.GIVES_WAY_AFTER_MS.toLong())
                        if (controller.handover == MorphHandover.TURN) {
                            // 替身翻出 140ms 后，落点卡从 −90° 翻入 260ms。
                            delay(GridMorph.TURN_AWAY_MS.toLong())
                            reveal.animateTo(1f, tween(GridMorph.TURN_IN_MS, easing = FoliaGridMotion.flightEase))
                        } else {
                            reveal.snapTo(1f)
                        }
                    }
                }
            }
            HexCardEntrance.None -> {
                reveal.snapTo(1f)
                bioFade.snapTo(1f)
            }
        }
    }

    // ---- 曲目移除：opacity [1,1,0]、scale [1,0.98,0.96]、rotateY [0,180,180]，times [0,0.72,1] ----
    val removal = remember(item.id) { Animatable(0f) }
    LaunchedEffect(removing, reducedMorph) {
        if (removing && !reducedMorph) {
            removal.animateTo(1f, tween(GridMorph.TRACK_REMOVAL_MS, easing = FoliaGridMotion.trackRemovalEase))
        } else {
            removal.snapTo(0f)
        }
    }

    // ---- 整卡退场（360ms、scale 0.98、rotateY 90，GridView.tsx:1193-1195）----
    val exitProgress = remember(item.id) { Animatable(0f) }
    val latestOnExitFinished = rememberUpdatedState(onExitFinished)
    LaunchedEffect(exiting, reducedMorph) {
        if (!exiting) return@LaunchedEffect
        if (reducedMorph) {
            latestOnExitFinished.value?.invoke()
            return@LaunchedEffect
        }
        exitProgress.snapTo(0f)
        exitProgress.animateTo(1f, tween(GridMorph.CARD_EXIT_MS, easing = FoliaGridMotion.cardExitEase))
        latestOnExitFinished.value?.invoke()
    }

    // ---- 返程散开（morphScatter.ts：420ms、错峰 70ms、scale 0.92、微旋转）----
    val scatterProgress = remember(item.id) { Animatable(0f) }
    LaunchedEffect(scatterKey, scatter, reducedMorph) {
        if (scatterKey <= 0 || scatter == null || reducedMorph) {
            scatterProgress.snapTo(0f)
            return@LaunchedEffect
        }
        scatterProgress.snapTo(0f)
        delay(scatter.delay.toLong())
        scatterProgress.animateTo(1f, tween(GridMorph.SCATTER_MS, easing = FoliaGridMotion.cardEnterEase))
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
    val zIndexState = remember(frameState) { derivedStateOf { frameState.value.zIndex } }
    val playVisible by remember(frameState) { derivedStateOf { frameState.value.playOpacity > 0f } }
    val queueVisible by remember(frameState) { derivedStateOf { frameState.value.queueOpacity > 0f } }

    Box(
        modifier = modifier
            .offset {
                val frame = frameState.value
                IntOffset(
                    (containerCenterX + frame.centerX - cardWidthPx / 2f).roundToInt(),
                    (containerCenterY + frame.centerY - cardHeightPx / 2f).roundToInt(),
                )
            }
            .zIndex(zIndexState.value.toFloat())
            // 必须在 offset 之后测量：onGloballyPositioned 读的是修饰链这一层的坐标，
            // 放在 offset 之前会拿到未偏移的原点矩形，导致移形换影落点错位。
            .onGloballyPositioned { coords ->
                if (!exiting) onHeroBounds?.invoke(coords.boundsInRoot())
            }
            .graphicsLayer {
                val frame = frameState.value
                val p = reveal.value
                val enter = when (entrance) {
                    is HexCardEntrance.RadialFlyIn -> {
                        val scale = GridMorph.FLY_IN_SCALE + (1f - GridMorph.FLY_IN_SCALE) * p
                        EntranceFrame((1f - p) * entrance.dx, (1f - p) * entrance.dy, scale, p, 0f)
                    }
                    HexCardEntrance.CardFlipIn -> EntranceFrame(
                        0f, 0f,
                        0.98f + 0.02f * p,
                        p,
                        (1f - p) * -90f,
                    )
                    HexCardEntrance.ArtistCardIn -> EntranceFrame(
                        0f, 0f,
                        GridMorph.ARTIST_CARD_ENTER_SCALE + (1f - GridMorph.ARTIST_CARD_ENTER_SCALE) * p,
                        p,
                        0f,
                    )
                    HexCardEntrance.ArtistBioIn -> EntranceFrame(
                        0f, 0f,
                        GridMorph.ARTIST_BIO_SCALE_FROM + (1f - GridMorph.ARTIST_BIO_SCALE_FROM) * p,
                        bioFade.value,
                        0f,
                    )
                    is HexCardEntrance.HeroHandover -> EntranceFrame(0f, 0f, 1f, 1f, (1f - p) * -90f)
                    HexCardEntrance.None -> EntranceFrame(0f, 0f, 1f, 1f, 0f)
                }
                val r = removal.value
                val first = (r / 0.72f).coerceIn(0f, 1f)
                val second = ((r - 0.72f) / 0.28f).coerceIn(0f, 1f)
                val removeAlpha = 1f - second
                val removeScale = if (r < 0.72f) 1f - 0.02f * first else 0.98f - 0.02f * second
                val removeRotateY = 180f * first

                val sp = scatterProgress.value
                val push = if (scatter != null) scatter else null
                val scatterScale = 1f - (1f - GridMorph.SCATTER_SCALE) * sp

                val e = exitProgress.value

                translationX = enter.x + (push?.x ?: 0f) * sp
                translationY = enter.y + (push?.y ?: 0f) * sp
                scaleX = frame.scale * enter.scale * removeScale * scatterScale * (1f - (1f - GridMorph.CARD_EXIT_SCALE) * e)
                scaleY = frame.scale * enter.scale * removeScale * scatterScale * (1f - (1f - GridMorph.CARD_EXIT_SCALE) * e)
                rotationY = enter.rotateY + removeRotateY + GridMorph.CARD_EXIT_ROTATE_Y * e
                rotationZ = (push?.rotate ?: 0f) * sp
                alpha = frame.opacity * enter.alpha * removeAlpha * (1f - e)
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
                playOpacity = { frameState.value.playOpacity },
                playScale = { frameState.value.playScale },
                queueOpacity = { frameState.value.queueOpacity },
                playVisible = playVisible,
                queueVisible = queueVisible,
            )
        }
    }
}

private data class EntranceFrame(
    val x: Float,
    val y: Float,
    val scale: Float,
    val alpha: Float,
    val rotateY: Float,
)
