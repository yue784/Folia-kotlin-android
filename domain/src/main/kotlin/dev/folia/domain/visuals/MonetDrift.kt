package dev.folia.domain.visuals

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * 莫奈背景的「漂移」关键帧算法 —— 逐条照搬上游 `monetBackgroundDrift.ts`。
 *
 * 上游把一段 240 秒、156 段的分形噪声采样成关键帧交给浏览器合成器播放；
 * 本端同样预计算这段轨道，Compose 侧只按进度线性插值即可，不逐帧算噪声。
 *
 * 纯 Kotlin、无 Android 依赖，可用 JVM 单测直接验证：
 *  - [build] 的采样点数、归一化极值、留白比例；
 *  - [MonetDriftTrack.poseAt] 在 0 与 1 处闭合（无缝循环）。
 */
object MonetDrift {

    /** 噪点栅格跑一整圈的时间（秒）：足够长，循环不易被察觉。 */
    private const val DRIFT_LOOP_SECONDS = 240

    /** 一圈的栅格点数。间距约 4.6s，即每约 9s 一次「抖动」。 */
    private const val DRIFT_LATTICE_POINTS = 76

    /** 一圈采样数。每个栅格三次，分段线性回放才没有可见折角。 */
    private const val DRIFT_SAMPLE_COUNT = 156

    /** 强度为 1 时的最大位移（自身宽高的百分比）。 */
    private const val DRIFT_MAX_TRAVEL_PERCENT = 3.4f

    /** 强度为 1 时的「呼吸」缩放幅度。 */
    private const val DRIFT_BREATH_AMPLITUDE = 0.035f

    /** 在几何最小缩放之上留的余量，防止舍入让边缘露出。 */
    private const val DRIFT_OVERSCAN_MARGIN = 0.01f

    // 三条通道各用不同种子，避免 x、y、scale 同步移动。
    private const val DRIFT_SEED_X = 12.9898
    private const val DRIFT_SEED_Y = 78.233
    private const val DRIFT_SEED_SCALE = 39.425

    /**
     * 构造一条漂移轨道。`strength` 会被夹到 0..1。
     *
     * 轨道预缩放超过最大位移的两倍，正是这一步保证平移永远不会把图片边缘拖进画面。
     */
    fun build(strength: Float): MonetDriftTrack {
        val clamped = strength.coerceIn(0f, 1f)
        val travelPercent = DRIFT_MAX_TRAVEL_PERCENT * clamped
        val minScale = 1f + (travelPercent / 100f) * 2f + DRIFT_OVERSCAN_MARGIN
        val breath = DRIFT_BREATH_AMPLITUDE * clamped

        val rawX = FloatArray(DRIFT_SAMPLE_COUNT + 1)
        val rawY = FloatArray(DRIFT_SAMPLE_COUNT + 1)
        val rawScale = FloatArray(DRIFT_SAMPLE_COUNT + 1)
        for (index in 0..DRIFT_SAMPLE_COUNT) {
            val t = (DRIFT_LATTICE_POINTS.toDouble() * index) / DRIFT_SAMPLE_COUNT
            rawX[index] = periodicFbm(t, DRIFT_SEED_X)
            rawY[index] = periodicFbm(t, DRIFT_SEED_Y)
            rawScale[index] = periodicFbm(t, DRIFT_SEED_SCALE)
        }

        return MonetDriftTrack(
            xs = normalize(rawX),
            ys = normalize(rawY),
            scales = normalize(rawScale),
            travelPercent = travelPercent,
            minScale = minScale,
            breath = breath,
        )
    }

    /** 取模到 `[0, modulus)`，与上游 `wrap` 一致。 */
    private fun wrap(value: Int, modulus: Int): Int = ((value % modulus) + modulus) % modulus

    /** 一维哈希：把栅格下标映射到 `[0,1)`，与上游 `hash` 同式。 */
    private fun hash(lattice: Int, seed: Double): Double {
        val value = sin(lattice * 127.1 + seed * 311.7) * 43758.5453
        return value - floor(value)
    }

    /** 平滑阶跃，与上游 `smoothstep` 一致。 */
    private fun smoothstep(t: Double): Double = t * t * (3 - 2 * t)

    /** 每 `points` 个栅格精确重复，故轨道可无缝循环。 */
    private fun periodicNoise(t: Double, points: Int, seed: Double): Double {
        val cell = floor(t).toInt()
        val from = hash(wrap(cell, points), seed)
        val to = hash(wrap(cell + 1, points), seed)
        return from + (to - from) * smoothstep(t - cell)
    }

    /** 两层周期性噪声、以 0 为中心；第二层提供更细的抖动。与上游 `periodicFbm` 一致。 */
    private fun periodicFbm(t: Double, seed: Double): Float {
        val base = periodicNoise(t, DRIFT_LATTICE_POINTS, seed)
        val detail = periodicNoise(t * 2, DRIFT_LATTICE_POINTS * 2, seed + 17.31)
        return ((base * 0.68 + detail * 0.32) * 2 - 1).toFloat()
    }

    /** 让某通道的极值恰好落在 ±1，使位移预算精确。与上游 `normalize` 一致。 */
    private fun normalize(samples: FloatArray): FloatArray {
        var peak = 0f
        for (value in samples) peak = maxOf(peak, abs(value))
        return if (peak > 0f) FloatArray(samples.size) { samples[it] / peak } else samples
    }
}

/**
 * 一条预计算好的漂移轨道。三个通道都是归一化到 `[-1,1]`（缩放通道会再经 `(v+1)/2` 映射到 `[0,1]`）。
 *
 * Compose 侧按循环进度 `progress ∈ [0,1)` 调 [poseAt] 取当前姿态即可。
 */
class MonetDriftTrack internal constructor(
    /** x 位移通道，归一化到 `[-1,1]`。 */
    internal val xs: FloatArray,
    /** y 位移通道，归一化到 `[-1,1]`。 */
    internal val ys: FloatArray,
    /** 缩放通道，归一化到 `[-1,1]`。 */
    internal val scales: FloatArray,
    /** 强度对应的最大位移（百分比）。 */
    val travelPercent: Float,
    /** 最小缩放，必须 > 1 + 2*位移/100 才能盖住边缘。 */
    val minScale: Float,
    /** 呼吸缩放幅度。 */
    internal val breath: Float,
) {
    /** 采样点数（含首尾）。 */
    val sampleCount: Int get() = xs.size

    /** 一整圈的时长（毫秒）。 */
    val durationMs: Long get() = LOOP_MS

    /** 在循环进度 [progress]（0..1）处的姿态，段间线性插值，与上游关键帧回放等价。 */
    fun poseAt(progress: Float): MonetDriftPose {
        val p = progress.coerceIn(0f, 1f)
        val lastIndex = xs.size - 1
        val scaled = p * lastIndex
        val i0 = scaled.toInt().coerceIn(0, lastIndex)
        val i1 = (i0 + 1).coerceAtMost(lastIndex)
        val frac = (scaled - i0).coerceIn(0f, 1f)

        val x = lerp(xs[i0], xs[i1], frac) * travelPercent
        val y = lerp(ys[i0], ys[i1], frac) * travelPercent
        val s = (lerp(scales[i0], scales[i1], frac) + 1f) / 2f
        val scale = minScale + breath * s

        return MonetDriftPose(translateXPercent = x, translateYPercent = y, scale = scale)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private companion object {
        const val LOOP_MS = 240_000L
    }
}

/** 漂移姿态：位移以自身尺寸的百分比计，缩放大致在 `[minScale, minScale+breath]` 之间。 */
data class MonetDriftPose(
    val translateXPercent: Float,
    val translateYPercent: Float,
    val scale: Float,
)
