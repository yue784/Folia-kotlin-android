package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BravaisCoverFlight
import dev.folia.domain.model.BravaisMotion
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.kit.FoliaCover
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 专辑封面飞行的最上层叠加层（对齐 major `bravaisCoverFlight.ts`）：
 * 点开专辑时，被点磁贴的封面飞到海报封面的位置；返回时从海报飞回墙上原来那一格。
 *
 * 飞行图盖在最上层、不碰墙与海报的结构；去程时海报自己的封面先藏着，落地同一帧露出；
 * 回程落地后飞行图在 200ms 内淡掉。降低动态效果时不飞。
 */
@Stable
class BravaisCoverFlightState {
    enum class Landing { SWAP, FADE }

    data class Source(
        val cardKey: String,
        val coverUrl: String?,
        val coverAlbumId: Long,
        val quad: BravaisCoverFlight.Quad,
        val atMs: Long,
    )

    data class Flight(
        val coverUrl: String?,
        val coverAlbumId: Long,
        val from: BravaisCoverFlight.Quad,
        val target: () -> BravaisCoverFlight.Quad?,
        val durationMs: Int,
        val landing: Landing,
        val onDone: (() -> Unit)? = null,
        val lost: (() -> Boolean)? = null,
        /** 终点还没量到时最多等这么久（回程要等上一层墙挂载并量好那一格）。 */
        val waitForTargetMs: Long = BravaisMotion.COVER_READY_GRACE_MS,
    )

    /** 海报卸载（返回）时留下的回程起点；上一层墙重新挂载后由 Stage 消费。 */
    data class BackOrigin(
        val cardKey: String,
        val slotKey: String?,
        val coverUrl: String?,
        val coverAlbumId: Long,
        val coverQuad: BravaisCoverFlight.Quad? = null,
    )

    /** 点磁贴时记下的起点（海报挂载时取走，1.5s 内、封面相同才算）。 */
    var source: Source? by mutableStateOf(null)
        private set

    /** 海报卸载时留下的回程起点（对齐 major `parkCoverBackOrigin`）。 */
    var backOrigin: BackOrigin? by mutableStateOf(null)
        private set

    /** 当前在飞的那一程；null = 没有飞行。 */
    var flight: Flight? by mutableStateOf(null)
        private set

    /** 去程时海报自己的封面先藏着，落地同一帧露出。 */
    var posterHidden: Boolean by mutableStateOf(false)
        private set

    /** 墙上磁贴此刻在窗口里的位置（按 cardKey），由 Stage 写入；回程每帧读它当终点。 */
    val tileQuads = mutableMapOf<String, BravaisCoverFlight.Quad>()

    /** 由 Stage 注册：按 cardKey 返回这一格此刻在屏幕上的位置（回程每帧量终点）。 */
    val cardQuadProvider: (String) -> BravaisCoverFlight.Quad? = { tileQuads[it] }

    /** 由海报封面注册：它此刻在屏幕上的位置（去程每帧量终点）。 */
    var posterQuad: BravaisCoverFlight.Quad? by mutableStateOf(null)

    fun noteSource(
        cardKey: String,
        coverUrl: String?,
        coverAlbumId: Long,
        quad: BravaisCoverFlight.Quad,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (coverUrl.isNullOrBlank() && coverAlbumId < 0L) return
        source = Source(cardKey, coverUrl, coverAlbumId, quad, nowMs)
    }

    /** 海报挂载取走起点；超时或封面不同都作废。 */
    fun takeSource(
        coverUrl: String?,
        coverAlbumId: Long,
        reduced: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Source? {
        val taken = source
        source = null
        backOrigin = null
        if (reduced || taken == null) return null
        if (nowMs - taken.atMs > BravaisMotion.COVER_SOURCE_TTL_MS) return null
        if (!BravaisCoverFlight.sameCover(taken.coverUrl, taken.coverAlbumId, coverUrl, coverAlbumId)) return null
        return taken
    }

    fun clearSource() {
        source = null
    }

    /** 海报卸载时记下从哪儿飞回来（同一层缝换样子时不记，交给调用方 park）。 */
    fun noteBackOrigin(origin: BackOrigin) {
        backOrigin = origin
    }

    fun takeBackOrigin(): BackOrigin? {
        val taken = backOrigin
        backOrigin = null
        return taken
    }

    fun start(flight: Flight) {
        this.flight = flight
        this.posterHidden = flight.landing == Landing.SWAP
    }

    fun clearFlight() {
        flight = null
        posterHidden = false
    }

    /** 终点没了（去程飞到一半就返回了）：不再调用 onDone，由 overlay 就地淡掉。 */
    fun abandon() {
        val current = flight ?: return
        flight = current.copy(landing = Landing.FADE, onDone = null, lost = null)
    }
}

internal val LocalBravaisCoverFlight = staticCompositionLocalOf { BravaisCoverFlightState() }

/** 把 Compose 的窗口坐标矩形换算成飞行用的屏幕四边形。 */
internal fun Rect.toFlightQuad(angleDeg: Float = 0f): BravaisCoverFlight.Quad =
    BravaisCoverFlight.Quad(
        center = BravaisCoverFlight.Point((left + right) / 2f, (top + bottom) / 2f),
        width = width,
        height = height,
        angleDeg = angleDeg,
    )

/** 顶层飞行图：一段到底，位置 / 尺寸 / 角度每帧向最新终点插值，抬起时带软阴影与渐长的硬阴影。 */
@Composable
internal fun BravaisCoverFlightOverlay(state: BravaisCoverFlightState) {
    val flight = state.flight ?: return
    val density = LocalDensity.current
    var t by remember(flight) { mutableFloatStateOf(0f) }
    var fade by remember(flight) { mutableFloatStateOf(1f) }
    var lastQuad by remember(flight) { mutableStateOf(flight.from) }

    LaunchedEffect(flight) {
        val startedAt = System.currentTimeMillis()
        var targetReached = false
        while (isActive) {
            val elapsed = System.currentTimeMillis() - startedAt
            val rawT = (elapsed.toFloat() / flight.durationMs).coerceIn(0f, 1f)
            val eased = BravaisCoverFlight.easeInOut(rawT)
            val sampled = flight.target()
            if (sampled != null) lastQuad = sampled
            t = eased
            if (flight.lost?.invoke() == true) {
                state.abandon()
                return@LaunchedEffect
            }
            // 与上游 ready 一致：到点了但终点还没量到，最多再等 waitForTargetMs。
            val waiting = rawT >= 1f && sampled == null && elapsed < flight.durationMs + flight.waitForTargetMs
            if (rawT >= 1f && !waiting) {
                targetReached = true
                break
            }
            delay(16L)
        }
        if (!isActive) return@LaunchedEffect
        // 兜底超时：无论终点是否就绪，飞行层必须撤掉，绝不能一直盖在界面上。
        if (System.currentTimeMillis() - startedAt > flight.durationMs + flight.waitForTargetMs * 2) {
            state.clearFlight()
            return@LaunchedEffect
        }
        if (targetReached) flight.onDone?.invoke()
        if (flight.landing == BravaisCoverFlightState.Landing.FADE) {
            val fadeStart = System.currentTimeMillis()
            while (isActive) {
                fade = 1f - ((System.currentTimeMillis() - fadeStart).toFloat() / BravaisMotion.COVER_LANDING_FADE_MS).coerceIn(0f, 1f)
                if (fade <= 0f) break
                delay(16L)
            }
        }
        state.clearFlight()
    }

    val quad = BravaisCoverFlight.lerpQuad(flight.from, lastQuad, t)
    val lift = BravaisCoverFlight.lift(t)
    val scale = BravaisCoverFlight.scale(t)
    // 去程长到海报那道 12dp 的墨色硬阴影；回程从 12dp 收回墙上的 0。
    val hardOffset = if (flight.landing == BravaisCoverFlightState.Landing.SWAP) 12f * t else 12f * (1f - t)
    val hardAlpha = BravaisCoverFlight.hardShadowAlpha(t)
    val w = with(density) { quad.width.toDp() }.coerceAtLeast(1.dp)
    val h = with(density) { quad.height.toDp() }.coerceAtLeast(1.dp)
    val x = with(density) { quad.center.x.toDp() } - w / 2f
    val y = with(density) { quad.center.y.toDp() } - h / 2f
    Box(
        modifier = Modifier
            .absoluteOffset(x = x, y = y)
            .size(w, h)
            .graphicsLayer {
                rotationZ = quad.angleDeg
                scaleX = scale
                scaleY = scale
                alpha = fade
                shadowElevation = lift * BravaisMotion.COVER_LIFT_SHADOW_BLUR.dp.toPx()
                translationY = lift * BravaisMotion.COVER_LIFT_SHADOW_Y.dp.toPx()
            },
    ) {
        if (hardAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = hardOffset.dp, y = hardOffset.dp)
                    .background(Color(0xFF141210).copy(alpha = hardAlpha)),
            )
        }
        FoliaCover(
            key = flight.coverUrl ?: flight.coverAlbumId.toString(),
            load = {
                if (flight.coverAlbumId < 0L && flight.coverUrl.isNullOrBlank()) {
                    null
                } else {
                    CoverRepository.load(flight.coverAlbumId, flight.coverUrl, 512)
                }
            },
            modifier = Modifier.fillMaxSize(),
            contentDescription = null,
            placeholder = Color(0xFF222222),
        )
    }
}
