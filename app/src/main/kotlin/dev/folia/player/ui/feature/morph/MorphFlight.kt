package dev.folia.player.ui.feature.morph

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.GridMorph
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.LocalReducedMorph
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 网格「移形换影」（major `CollectionMorphOverlay.tsx` 的 Compose 等价）：
 * 首页卡片的封面从实测起飞矩形飞到集合页的中心卡，返回时从中心卡飞回首页卡。
 *
 * 原生端没有 DOM 的 `getBoundingClientRect`，但 Compose 有等价的 `boundsInRoot`：
 * - 起飞点：[MorphFlightController.launch] / [MorphFlightController.armExit] 带上实测矩形；
 * - 落点：集合/歌手页 [HexGridView] 的落点卡与首页 [GridSlider] 的焦点卡分别上报实测矩形；
 * - 曲线：[GridMorph.flightProgress]（major `morphFlight.ts` 的阻尼弹簧，460ms）；
 * - 换页：起落两张封面不同时在 [GridMorph.FLIGHT_TURN_FROM]..[GridMorph.FLIGHT_TURN_TO]
 *   区间交叉淡化（major `flightTurn`）；
 * - 替身交接（major `standInHandover.ts`）：飞行落地 70ms 后，落点卡是同一张图则原地显形
 *   （替身淡出 140ms），不同图则替身翻出 140ms、落点卡翻入 260ms；无落点时原地缩到 0.86 淡出；
 * - 观察窗 [GridMorph.OBSERVATION_WINDOW_MS] 内没拿到落点，原地缩到 0.86 淡出（主要发生在目标页无卡时）。
 *
 * 覆盖层挂在导航根上，不随页面切换销毁，所以两屏之间能连起来。
 * 说明：标题不是独立图层（Compose 卡片整体绘制），所以不迁移 DOM 的标题随飞行；
 * 卡片自身的标题随卡片显隐，避免覆盖层标题与真实标题双影。
 */
data class MorphFlight(
    val coverAlbumId: Long,
    val from: Rect,
    val to: Rect? = null,
    /** 落点卡（中心卡 / 歌手头像）的封面所属专辑：用于判定同图、以及换页交叉淡化的第二张图。 */
    val toCoverAlbumId: Long? = null,
    /** 同一张封面连点两次也要重新起飞。 */
    val sequence: Int = 0,
    val direction: Direction = Direction.IN,
    /** 嵌套集合层之间的返程（major `armNestedExit`）：落点由上一层中心卡提供，而非首页卡。 */
    val nested: Boolean = false,
    /** 首页起飞卡 id（major `lastHome.sourceKey`）：返程精确落回这张卡，而非恢复后的默认焦点卡。 */
    val homeSourceId: String? = null,
) {
    enum class Direction { IN, OUT }
}

/** 飞行落地后的替身让位方式（major `standInHandover.ts` 的 `StandInHandoverKind`）。 */
enum class MorphHandover {
    /** 尚未落地 / 返程飞行（无替身）。 */
    NONE,

    /** 落点卡是同一张图：落点卡直接显形，替身淡出 140ms。 */
    PLAIN,

    /** 不同图：替身翻出 140ms，落点卡翻入 260ms。 */
    TURN,

    /** 没有落点卡：替身独自淡出 260ms。 */
    ALONE,
}

@Stable
class MorphFlightController {
    var flight by mutableStateOf<MorphFlight?>(null)
        private set

    /** 覆盖层在飞行落地那一刻写入；落点卡与覆盖层据此决定交接方式（0 = 尚未落地）。 */
    var landedSequence by mutableIntStateOf(0)
        private set

    /** 落地后锁定的交接方式（[MorphHandover.NONE] = 飞行中或已结束）。 */
    var handover by mutableStateOf(MorphHandover.NONE)
        private set

    private var sequence = 0

    /**
     * 最近一次由首页卡片起飞的封面（major `collectionMorphStore.lastHome`）：
     * 去程播放结束后仍保留，供用户稍后从集合页返回时武装返程飞行；返程结束才释放。
     * 没有这条记录就说明当前集合不是从首页的移形换影进入的，返回时不该飞。
     */
    var lastHomeCoverAlbumId: Long? = null
        private set

    /** 最近一次由首页起飞的卡片 id（major `lastHome.sourceKey`）。 */
    var lastHomeSourceId: String? = null
        private set

    /** 起飞去集合页：记下卡片此刻的屏幕矩形与 id（返程精确落回它）。 */
    fun launch(coverAlbumId: Long, from: Rect, sourceId: String? = null) {
        if (from.width <= 0f || from.height <= 0f) return
        sequence += 1
        lastHomeCoverAlbumId = coverAlbumId
        lastHomeSourceId = sourceId
        landedSequence = 0
        handover = MorphHandover.NONE
        flight = MorphFlight(
            coverAlbumId = coverAlbumId,
            from = from,
            sequence = sequence,
            homeSourceId = sourceId,
        )
    }

    /**
     * 落点卡实测矩形 → 去程落点。
     * @param heroCoverAlbumId 落点卡（中心卡 / 歌手头像）的封面专辑 id；-1 = 无封面。
     */
    fun land(container: Rect, heroCoverAlbumId: Long? = null) {
        val current = flight ?: return
        if (current.to != null || current.direction != MorphFlight.Direction.IN) return
        if (container.width <= 0f || container.height <= 0f) return
        flight = current.copy(to = container, toCoverAlbumId = heroCoverAlbumId)
    }

    /**
     * 返程起飞（major `armExit` / `armNestedExit`）：
     * - 顶层（[nested] = false）：从首页卡进入的根集合才飞回那张首页卡；
     * - 嵌套（[nested] = true）：从集合页正在离开的中心卡飞回上一层中心卡，不依赖 `lastHome`。
     */
    fun armExit(coverAlbumId: Long, from: Rect, nested: Boolean = false): Boolean {
        if (!nested && lastHomeCoverAlbumId == null) return false
        if (from.width <= 0f || from.height <= 0f) return false
        sequence += 1
        landedSequence = 0
        handover = MorphHandover.NONE
        flight = MorphFlight(
            coverAlbumId = coverAlbumId,
            from = from,
            sequence = sequence,
            direction = MorphFlight.Direction.OUT,
            nested = nested,
            homeSourceId = if (nested) null else lastHomeSourceId,
        )
        return true
    }

    /** 首页起飞卡 / 上一层中心卡的实测矩形 → 返程落点。 */
    fun landReturn(target: Rect, coverAlbumId: Long? = null) {
        val current = flight ?: return
        if (current.to != null || current.direction != MorphFlight.Direction.OUT) return
        if (target.width <= 0f || target.height <= 0f) return
        flight = current.copy(to = target, toCoverAlbumId = coverAlbumId ?: current.toCoverAlbumId)
    }

    /**
     * 飞行落地：覆盖层在 460ms 曲线跑完时调用。
     * 去程据落点与封面判定替身交接方式（[MorphHandover]）；返程没有替身。
     */
    fun markLanded(sequence: Int): Boolean {
        val current = flight ?: return false
        if (current.sequence != sequence) return false
        handover = when {
            current.direction == MorphFlight.Direction.OUT -> MorphHandover.NONE
            current.to == null -> MorphHandover.ALONE
            current.toCoverAlbumId != null && current.toCoverAlbumId == current.coverAlbumId -> MorphHandover.PLAIN
            else -> MorphHandover.TURN
        }
        landedSequence = sequence
        return true
    }

    fun clear(sequence: Int) {
        val current = flight ?: return
        if (current.sequence != sequence) return
        // 顶层返程结束（落地或观察窗超时）后才释放 lastHome；
        // 去程与嵌套返程都不释放，嵌套返回后用户最终从根集合退出时还要靠它飞回首页卡。
        if (current.direction == MorphFlight.Direction.OUT && !current.nested) {
            lastHomeCoverAlbumId = null
            lastHomeSourceId = null
        }
        handover = MorphHandover.NONE
        flight = null
    }
}

val LocalMorphFlight = compositionLocalOf<MorphFlightController?> { null }

/** 无落点时原地缩到这个比例并淡出（CollectionMorphOverlay.tsx `NO_LANDING_SCALE`）。 */
private const val NO_LANDING_SCALE = 0.86f

/** 观察轮询步长（CollectionMorphOverlay.tsx `HOLD_LOOK_MS` 的同量级帧步进）。 */
private const val OBSERVE_STEP_MS = 16L

/**
 * 覆盖层：一张封面从 [MorphFlight.from] 飞到 [MorphFlight.to]。
 * - 目标未到时先原地停住（最多 [GridMorph.OBSERVATION_WINDOW_MS]），拿到目标再飞；
 * - 无落点：用 flightEase 在 460ms 内缩到 [NO_LANDING_SCALE] 并淡出；
 * - 有落点：按 [GridMorph.flightProgress] 曲线飞，落地后按 [MorphHandover] 让位。
 */
@Composable
fun MorphFlightOverlay(
    controller: MorphFlightController,
    loadCover: suspend (Long, Int) -> Bitmap?,
    modifier: Modifier = Modifier,
) {
    val flight = controller.flight ?: return
    val reducedMorph = LocalReducedMorph.current
    val progress = remember(flight.sequence) { Animatable(0f) }
    // 交接让位进度：1 = 完整显示（飞行中），0 = 已让位（替身转走 / 淡完）。
    val present = remember(flight.sequence) { Animatable(1f) }
    val cover by produceState<Bitmap?>(initialValue = null, key1 = flight.coverAlbumId) {
        value = if (flight.coverAlbumId >= 0) loadCover(flight.coverAlbumId, 512) else null
    }
    val arrivalId = flight.toCoverAlbumId?.takeIf { it >= 0 && it != flight.coverAlbumId }
    val toCover by produceState<Bitmap?>(initialValue = null, key1 = arrivalId) {
        value = if (arrivalId != null) loadCover(arrivalId, 512) else null
    }

    LaunchedEffect(flight.sequence, reducedMorph) {
        if (reducedMorph) {
            progress.snapTo(1f)
            controller.clear(flight.sequence)
            return@LaunchedEffect
        }
        var waited = 0L
        while (controller.flight?.to == null && waited < GridMorph.OBSERVATION_WINDOW_MS) {
            delay(OBSERVE_STEP_MS)
            waited += OBSERVE_STEP_MS
        }
        if (controller.flight?.sequence != flight.sequence) return@LaunchedEffect
        if (controller.flight?.to == null) {
            // 没有落点：原地缩到 0.86 + 淡出（CollectionMorphOverlay 的 root 动画）。
            progress.animateTo(1f, tween(GridMorph.FLIGHT_MS, easing = FoliaGridMotion.flightEase))
            controller.clear(flight.sequence)
            return@LaunchedEffect
        }
        progress.animateTo(1f, tween(GridMorph.FLIGHT_MS, easing = LinearEasing))
        if (!controller.markLanded(flight.sequence)) return@LaunchedEffect
        val kind = controller.handover
        // standInHandover.ts：去程替身交接落地后等载体溶解的一半（70ms）再让位；
        // 返程没有替身，落地即开始 140ms 溶解释放（CollectionMorphOverlay.land）。
        if (kind != MorphHandover.NONE) delay(GridMorph.GIVES_WAY_AFTER_MS.toLong())
        when (kind) {
            MorphHandover.TURN -> present.animateTo(
                0f,
                tween(GridMorph.TURN_AWAY_MS, easing = FoliaGridMotion.turnAwayEase),
            )
            MorphHandover.PLAIN -> present.animateTo(
                0f,
                tween(GridMorph.FADE_OVER_HERO_MS, easing = FoliaGridMotion.easeOut),
            )
            MorphHandover.ALONE -> present.animateTo(
                0f,
                tween(GridMorph.FADE_ALONE_MS, easing = FoliaGridMotion.easeOut),
            )
            // 返程落地：cover 在落点卡之上 140ms 溶解释放（major CollectionMorphOverlay 的 HANDOVER_MS）。
            MorphHandover.NONE -> present.animateTo(
                0f,
                tween(GridMorph.HANDOVER_MS, easing = FoliaGridMotion.easeOut),
            )
        }
        controller.clear(flight.sequence)
    }

    val target = flight.to
    val noLanding = target == null
    // 有落点：position 用阻尼弹簧曲线 flightProgress；无落点：progress 本身已按 flightEase 缓动。
    val t = if (noLanding) progress.value else GridMorph.flightProgress(progress.value)
    val landing = target ?: flight.from
    val scale = if (noLanding) 1f - (1f - NO_LANDING_SCALE) * progress.value else 1f
    val alpha = if (noLanding) 1f - progress.value else present.value
    // 不同图：起落两张封面在 TURN 区间交叉淡化（noLanding 时不会走到）。
    val crossfade = target != null && arrivalId != null && toCover != null
    val leavingAlpha = if (crossfade) GridMorph.flightTurnLeaving(progress.value) else 1f
    val arrivingAlpha = if (crossfade) GridMorph.flightTurnArriving(progress.value) else 0f
    // 替身翻出（仅 TURN 交接）：绕竖轴转到 90°（standInHandover.ts）。
    val turnAway = if (controller.handover == MorphHandover.TURN) (1f - present.value) * 90f else 0f
    val left = flight.from.left + (landing.left - flight.from.left) * t
    val top = flight.from.top + (landing.top - flight.from.top) * t
    val width = (flight.from.width + (landing.width - flight.from.width) * t) * scale
    val height = (flight.from.height + (landing.height - flight.from.height) * t) * scale
    val density = LocalDensity.current

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .size(with(density) { width.toDp() }, with(density) { height.toDp() })
                .graphicsLayer {
                    this.alpha = alpha
                    rotationY = turnAway
                    transformOrigin = TransformOrigin.Center
                }
                .clip(RoundedCornerShape((16f * (1f - t) + 10f * t).dp))
                .background(Color.Black.copy(alpha = 0.08f * alpha)),
        ) {
            val bitmap = cover
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    alpha = leavingAlpha,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            val arrival = toCover
            if (arrival != null) {
                Image(
                    bitmap = arrival.asImageBitmap(),
                    contentDescription = null,
                    alpha = arrivingAlpha,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
