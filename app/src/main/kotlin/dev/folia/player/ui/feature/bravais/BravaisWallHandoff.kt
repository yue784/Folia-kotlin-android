package dev.folia.player.ui.feature.bravais

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisWallHandoff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 资料库墙 ↔ Lattice 的翻牌交接控制器（对齐 major `useBravaisWallHandoff` / `useWallHandoffStore`）。
 *
 * 上游把两面墙同时挂在视口里；本端一次只挂一屏，所以两段紧凑衔接，绝不留「旧屏已翻完、新屏还没挂」的空窗：
 * 1. `CLOSING`：离开的那面墙缝合上、透光窗盖 veil、倾斜 quickOut 回正；
 * 2. `FLIPPING`：旧屏逐格翻出半圈（0→±90°）或 Lattice 整屏翻出，到点立即换屏；
 * 3. `OPENING`：新屏从 ∓90° 翻回 0，结束后 [session] 归 null，并强制把翻牌角复位，避免留在 90° 变空屏。
 * 降级（降低动态效果 / 换层转场降级）时只做短淡入淡出，不翻牌、不把 alpha 降到 0。
 */
@Stable
class BravaisHandoffController {
    /** 这一面墙此刻要摆成的样子（对齐 major `resolveBravaisWallHandoffState`）。 */
    data class WallState(
        val role: BravaisWallHandoff.Role? = null,
        val phase: BravaisWallHandoff.Phase? = null,
        /** 缝的开口要合上。 */
        val seamClosed: Boolean = false,
        /** 透光档墙面之下垫一层实色 veil（窗关上）。 */
        val veilOn: Boolean = false,
        /** 颗粒与暗角交给 Lattice 画。 */
        val overlaysOff: Boolean = false,
        /** 磁贴先藏着，等开翻。 */
        val hold: Boolean = false,
        /** 进 Lattice 的 closing：倾斜回正换成 0.36s（major `quickOut`）。 */
        val quickOut: Boolean = false,
    )

    var session by mutableStateOf<BravaisWallHandoff.Session?>(null)
        private set

    /** 交接被打断时也要通知宿主撤掉离开侧。 */
    private var finishHook: (() -> Unit)? = null

    /** Lattice 那一屏此刻的翻牌角（deg）与透明度。 */
    var latticeRotationY by mutableFloatStateOf(0f)
        private set
    var latticeAlpha by mutableFloatStateOf(1f)
        private set

    private var job: Job? = null
    private var nextId = 1

    /**
     * 某一侧此刻要摆成的样子。[side] 必须是这一侧墙的真实身份：
     * 资料库墙传 [BravaisWallHandoff.Side.HOME]，Lattice 里的拼贴墙传 [BravaisWallHandoff.Side.LATTICE]。
     * 只给离开（OUT）的那一侧合缝；进来（IN）的一侧一律不遮挡内容。
     * 不盖实色 veil：本端一次只挂一屏，离开侧翻出时背后就是自己的墙，不会露出新屏，
     * 盖了 veil 反而把 WINDOW 磁贴变成纯色块，逐格翻牌会被整屏吞掉。
     */
    fun wallState(side: BravaisWallHandoff.Side = BravaisWallHandoff.Side.HOME): WallState {
        val s = session ?: return WallState()
        val role = BravaisWallHandoff.resolveRole(s, side)
        val flip = s.mode == BravaisWallHandoff.Mode.FLIP
        val phase = s.phase
        val leaving = role == BravaisWallHandoff.Role.OUT
        val closed = flip && leaving &&
            (phase == BravaisWallHandoff.Phase.CLOSING || phase == BravaisWallHandoff.Phase.FLIPPING)
        return WallState(
            role = role,
            phase = phase,
            seamClosed = closed,
            veilOn = false,
            overlaysOff = flip && leaving && phase == BravaisWallHandoff.Phase.FLIPPING,
            hold = false,
            quickOut = flip && leaving && phase == BravaisWallHandoff.Phase.CLOSING,
        )
    }

    /**
     * 开一次交接。FLIP 模式下 [onFlipStart] 在开翻那一刻回调，宿主同时挂上离开侧与进来侧，
     * 两面墙按同一个 [startedAt] / [origin] 逐格接力翻满 180°（旧格 0→90°、新格 −90°→0）；
     * [onFinish] 在整段波浪落位或被新的切换打断时回调，宿主撤掉离开侧。
     * FADE 模式仍由 [onSwitch] 直接换屏。
     * [closeWaitMs] 按 `BravaisWallHandoff.handoffCloseWaitMs` 算，实际只领跑至多
     * [BravaisMotion.HANDOFF_CLOSING_LEAD_MS]，其余缝合 / 回正与翻牌并行。
     */
    fun start(
        direction: BravaisWallHandoff.Direction,
        mode: BravaisWallHandoff.Mode,
        origin: BravaisWallHandoff.Point,
        closeWaitMs: Long,
        reduced: Boolean,
        onSwitch: () -> Unit,
        onFlipStart: () -> Unit = onSwitch,
        onFinish: () -> Unit = {},
    ) {
        job?.cancel()
        finishHook?.invoke()
        val id = nextId++
        finishHook = onFinish
        session = BravaisWallHandoff.Session(
            id = id,
            direction = direction,
            mode = mode,
            phase = BravaisWallHandoff.Phase.CLOSING,
            origin = origin,
            seeThrough = null,
        )
        latticeRotationY = 0f
        latticeAlpha = 1f
        var switched = false
        fun doSwitch() {
            if (switched) return
            switched = true
            onSwitch()
        }
        val outMs = BravaisMotion.HANDOFF_FLIP_OUT_MS
        val inMs = BravaisMotion.HANDOFF_FLIP_IN_MS
        val wave = BravaisMotion.HANDOFF_MAX_DELAY_MS
        val totalWait = (wave + outMs + inMs).toLong()
        job = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            try {
                if (mode == BravaisWallHandoff.Mode.FADE || reduced) {
                    val half = BravaisMotion.HANDOFF_FADE_MS.toLong() / 2
                    latticeAlpha = BravaisMotion.HANDOFF_SCREEN_OUT_ALPHA
                    delay(half)
                    doSwitch()
                    val started = android.os.SystemClock.uptimeMillis()
                    while (true) {
                        val t = ((android.os.SystemClock.uptimeMillis() - started).toFloat() / half).coerceIn(0f, 1f)
                        latticeAlpha = BravaisMotion.HANDOFF_SCREEN_OUT_ALPHA +
                            (1f - BravaisMotion.HANDOFF_SCREEN_OUT_ALPHA) * t
                        if (t >= 1f) break
                        delay(16L)
                    }
                } else {
                    // closing 只领跑一小段：缝合 / quickOut 回正与翻牌并行，不等 360ms 落定才开翻。
                    delay(closeWaitMs.coerceAtMost(BravaisMotion.HANDOFF_CLOSING_LEAD_MS.toLong()))
                    session = session?.copy(
                        phase = BravaisWallHandoff.Phase.FLIPPING,
                        startedAt = android.os.SystemClock.uptimeMillis(),
                        homeReady = true,
                        latticeReady = true,
                    )
                    // 两面墙同时挂上，共用 startedAt / origin：每格旧面 0→90° 与新面 −90°→0° 无缝接力，
                    // 翻满 180°，不会在 90° 处突然跳成另一屏。
                    onFlipStart()
                    delay(totalWait)
                }
            } finally {
                // 先让进来侧落位 / 恢复不透明，再撤掉离开侧，避免中间夹一帧空底闪屏。
                doSwitch()
                session = null
                latticeRotationY = 0f
                latticeAlpha = 1f
                onFinish()
                finishHook = null
            }
        }
    }

    fun finish() {
        job?.cancel()
        job = null
        session = null
        latticeRotationY = 0f
        latticeAlpha = 1f
        finishHook?.invoke()
        finishHook = null
    }
}

internal val LocalBravaisHandoff = staticCompositionLocalOf { BravaisHandoffController() }

/**
 * 交接中正在翻进的那一侧：根背景、墙面底色与暗角先透明，
 * 让离开侧逐格翻出透得出来；整段落位后自动恢复（[LocalBravaisHandoff] 的 session 归 null）。
 */
internal val LocalBravaisHandoffIncoming = staticCompositionLocalOf { false }

/** 某张磁贴在这次翻牌交接里的排期（按到起点的屏幕距离；与 Lattice 同一位置拿到同一个延迟）。 */
internal fun BravaisHandoffController.tileHandoff(
    centerX: Float,
    centerY: Float,
    pitchPx: Float,
): BravaisWallHandoff.Spot? {
    val s = session ?: return null
    if (s.mode != BravaisWallHandoff.Mode.FLIP || s.phase != BravaisWallHandoff.Phase.FLIPPING) return null
    val origin = s.origin ?: return null
    return BravaisWallHandoff.spot(
        rect = BravaisWallHandoff.Rect(centerX - 1f, centerY - 1f, 2f, 2f),
        origin = origin,
        pitchPx = pitchPx,
    )
}

/** 缝开口此刻要不要合上（按这一侧的真实身份读）。 */
internal fun handoffSeamClosed(
    controller: BravaisHandoffController,
    side: BravaisWallHandoff.Side = BravaisWallHandoff.Side.HOME,
): Boolean = controller.wallState(side).seamClosed
