package dev.folia.domain.lyrics.sonnet

import kotlin.math.exp

/**
 * 商籁的智能动感（上游 `sonnetBeatFx.ts`，效果 `sonnet.lensTear`）纯包络数学。
 *
 * 上游由 beatFxLive 的节拍时钟驱动：拍 / 重拍各自按指数衰减（拍 160ms、重拍 200ms），
 * 强度（0..2）已乘在两个包络上；本端在渲染侧按当前时间从节拍表直接重算同一包络（可安全拖动进度）。
 * 逐字图标弹跳与 MG 行闪需要音频频段 / 段落 cue，本端先只接节拍驱动的镜头推近、轻摆、撕裂与辉光。
 */
object SonnetBeatFx {

    const val ZOOM_PERCENT = 6.0
    const val ROTATION_DEG = 0.6
    const val DOWNBEAT_ZOOM_PERCENT = 5.0
    const val TEAR = 0.6
    const val TEAR_RATE = 24.0
    const val FLARE = 0.7
    const val LINE_BASE_ALPHA = 0.78

    /** 一拍后的包络（未乘强度），与上游节拍时钟同一衰减曲线。 */
    fun beatEnvelope(beatsMs: List<Long>, timeSec: Double): Double =
        envelope(beatsMs, timeSec, 0.16)

    /** 重拍包络（未乘强度）。 */
    fun downbeatEnvelope(beatsMs: List<Long>, downbeatsMs: List<Long>, timeSec: Double): Double {
        if (downbeatsMs.isEmpty()) return 0.0
        return envelope(downbeatsMs, timeSec, 0.20)
    }

    /**
     * 衰减窗内取最大包络。先二分到最后一条 <= 当前时间，再只回看 1.2s 窗口，
     * 避免每帧把当前时间之后的整段拍表都扫一遍（旧实现是 O(n)）。
     */
    private fun envelope(timesMs: List<Long>, timeSec: Double, decaySec: Double): Double {
        if (timesMs.isEmpty()) return 0.0
        val ms = timeSec * 1000.0
        var i = lastIndexAtOrBefore(timesMs, ms)
        if (i < 0) return 0.0
        var best = 0.0
        while (i >= 0) {
            val at = timesMs[i].toDouble()
            val dt = (ms - at) / 1000.0
            if (dt > 1.2) break
            val value = exp(-dt / decaySec * 2.3)
            if (value > best) best = value
            i -= 1
        }
        return if (best < 1e-4) 0.0 else best
    }

    private fun lastIndexAtOrBefore(timesMs: List<Long>, ms: Double): Int {
        var low = 0
        var high = timesMs.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (timesMs[mid] <= ms) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    /** 一帧动感包络（强度已乘入，0 表示未启用/无拍）。 */
    data class Frame(
        /** 镜头缩放倍率（1 = 原样）。 */
        val zoom: Double = 1.0,
        /** 额外镜头旋转（弧度）。 */
        val rotationRad: Double = 0.0,
        /** 重拍撕裂量 0..0.6。 */
        val tear: Double = 0.0,
        /** 重拍辉光增量 0..0.7。 */
        val flare: Double = 0.0,
    )

    fun frame(
        beatsMs: List<Long>,
        downbeatsMs: List<Long>,
        timeSec: Double,
        strength: Float,
    ): Frame {
        val s = if (strength.isFinite()) strength.toDouble().coerceIn(0.0, 2.0) else 0.0
        if (s <= 0.0 || beatsMs.isEmpty()) return Frame()
        val beat = beatEnvelope(beatsMs, timeSec) * s
        val down = downbeatEnvelope(beatsMs, downbeatsMs, timeSec) * s
        val index = lastBeatIndex(beatsMs, timeSec)
        val sign = if ((index + 1) % 2 == 0) 1.0 else -1.0
        return Frame(
            zoom = 1.0 + ZOOM_PERCENT / 100.0 * beat + DOWNBEAT_ZOOM_PERCENT / 100.0 * down,
            rotationRad = if (beat > 0.0) ROTATION_DEG * Math.PI / 180.0 * beat * sign else 0.0,
            tear = if (down > 0.02) TEAR * down else 0.0,
            flare = FLARE * down,
        )
    }

    private fun lastBeatIndex(beatsMs: List<Long>, timeSec: Double): Int =
        lastIndexAtOrBefore(beatsMs, timeSec * 1000.0)

    /** MG 行层透明度（上游 `resolveSonnetLineFlashAlpha`）。本端暂未接音频频段，lifts 传 0。 */
    fun lineAlpha(lift: Double): Double {
        val clamped = lift.coerceIn(0.0, 1.0)
        return LINE_BASE_ALPHA + (1 - LINE_BASE_ALPHA) * clamped
    }

    /** 撕裂位移像素：按墙面时间以固定频率换种子，避免抖动过密。 */
    fun tearOffset(tear: Double, wallSec: Double, row: Int): Double {
        if (tear <= 0.0) return 0.0
        val seed = (kotlin.math.floor(wallSec * TEAR_RATE).toLong() % 997L).toInt()
        val noise = ((seed * 1103515245L + row * 12345L) ushr 16 and 0x7FFF).toDouble() / 32768.0 - 0.5
        return noise * 2.0 * tear * 18.0
    }
}
