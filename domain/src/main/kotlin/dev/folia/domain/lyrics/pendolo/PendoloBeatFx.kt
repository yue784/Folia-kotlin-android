package dev.folia.domain.lyrics.pendolo

import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import kotlin.math.exp
import kotlin.math.sin

/**
 * 时计的智能动感（上游 `pendoloBeatFx.ts` / `usePendoloBeatFx.ts`，效果 `pendolo.drumhead`）。
 *
 * 上游在拿到整曲鼓点后把表盘当鼓面：底鼓把整个表盘鼓起、重的震屏；军鼓打偏、重的朝那边倾；
 * 镲片只点亮刻度；底鼓 / 军鼓按强度点亮中心光晕。节拍表驱动的旧效果已停用（`PENDOLO_BEAT_LIST_FX`）。
 * 本端按当前时间从鼓点表直接重算各包络（可安全拖动进度）。
 */
object PendoloBeatFx {

    private const val KICK = 0
    private const val SNARE = 1
    private const val HAT = 2

    const val SWELL = 0.035
    const val BREATH_HZ = 6.0
    const val BREATH_SECONDS = 0.15
    const val SHAKE_SHARE = 0.6
    const val GLOW_FALL_SECONDS = 0.15
    const val GLOW_SCALE = 0.55
    const val HAT_LIGHT = 0.7
    const val TILT_SHARE = 0.4
    const val TILT_PX = 10.0
    const val TILT_HZ = 8.0
    const val TILT_DECAY = 9.0
    const val SHAKE_PX = 8.0

    /** 一帧鼓面状态（各量已按效果强度缩放；0 表示未启用或无鼓点）。 */
    data class Frame(
        /** 底鼓命中强度（用于整体鼓起与震屏判断）。 */
        val kick: Double = 0.0,
        /** 军鼓命中强度（用于偏置倾斜与光晕）。 */
        val snare: Double = 0.0,
        /** 镲片命中强度（用于点亮刻度）。 */
        val hat: Double = 0.0,
        /** 表盘整体缩放倍率（1 = 原样）。 */
        val swellScale: Double = 1.0,
        /** 表盘倾斜（像素偏移，左右）。 */
        val tiltPx: Double = 0.0,
        /** 整屏抖动（像素，x/y 交替）。 */
        val shakeX: Double = 0.0,
        val shakeY: Double = 0.0,
        /** 中心光晕亮度 0..1。 */
        val glow: Double = 0.0,
        /** 刻度点亮 0..1。 */
        val tickLight: Double = 0.0,
    )

    fun frame(hits: TemperaDrumHits?, timeSec: Double, strength: Float): Frame {
        val s = if (strength.isFinite()) strength.toDouble().coerceIn(0.0, 2.0) else 0.0
        if (hits == null || s <= 0.0) return Frame()
        var kick = 0.0
        var kickHit = 0.0
        var snare = 0.0
        var snareHit = 0.0
        var hat = 0.0
        val times = hits.times
        var i = firstAtOrBefore(times, timeSec)
        while (i >= 0) {
            val dt = timeSec - times[i]
            if (dt > 0.5) break
            val kind = if (i < hits.kinds.size) hits.kinds[i] else -1
            val hit = if (i < hits.strengths.size) hits.strengths[i].coerceIn(0.0, 1.0) else 0.0
            when (kind) {
                KICK -> {
                    val env = hit * exp(-dt / GLOW_FALL_SECONDS)
                    if (env > kick) {
                        kick = env
                        kickHit = hit
                    }
                }
                SNARE -> {
                    val env = hit * exp(-dt / GLOW_FALL_SECONDS)
                    if (env > snare) {
                        snare = env
                        snareHit = hit
                    }
                }
                HAT -> {
                    val env = hit * exp(-dt / 0.12)
                    if (env > hat) hat = env
                }
            }
            i -= 1
        }
        val kickEnv = (kick * s).coerceIn(0.0, 1.0)
        val snareEnv = (snare * s).coerceIn(0.0, 1.0)
        val hatEnv = (hat * s).coerceIn(0.0, 1.0)

        // 底鼓鼓起：按衰减 × 6Hz 摆动。
        val swell = SWELL * kickEnv
        val swellScale = 1.0 + swell * sin(timeSec * Math.PI * 2 * BREATH_HZ * 0.5 + 0.6)

        // 军鼓偏移：强于 0.4 才倾斜（按原命中强度判断），倾斜量再乘效果强度。
        val tiltShare = if (snareHit >= TILT_SHARE) (snareHit - TILT_SHARE) / (1.0 - TILT_SHARE) else 0.0
        val tiltPx = if (tiltShare > 0.0) TILT_PX * tiltShare * s * sin(timeSec * Math.PI * 2 * TILT_HZ) else 0.0

        // 底鼓够重（≥0.6）才震屏。
        val shakeShare = if (kickHit >= SHAKE_SHARE) (kickHit - SHAKE_SHARE) / (1.0 - SHAKE_SHARE) else 0.0
        val shakeEnv = shakeShare * kickEnv
        val shakeX = if (shakeEnv > 0.0) SHAKE_PX * shakeEnv * sin(timeSec * Math.PI * 2 * 7.0) else 0.0
        val shakeY = if (shakeEnv > 0.0) SHAKE_PX * shakeEnv * sin(timeSec * Math.PI * 2 * 9.0 + 1.1) else 0.0

        val glow = maxOf(kickEnv, snareEnv)
        val tickLight = hatEnv * HAT_LIGHT
        return Frame(
            kick = kickEnv,
            snare = snareEnv,
            hat = hatEnv,
            swellScale = swellScale,
            tiltPx = tiltPx,
            shakeX = shakeX,
            shakeY = shakeY,
            glow = glow,
            tickLight = tickLight,
        )
    }

    private fun firstAtOrBefore(times: DoubleArray, timeSec: Double): Int {
        var low = 0
        var high = times.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) / 2
            if (times[mid] <= timeSec) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }
}
