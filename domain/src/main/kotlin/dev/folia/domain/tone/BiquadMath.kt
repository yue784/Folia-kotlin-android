package dev.folia.domain.tone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * RBJ Audio EQ Cookbook 系数（b0/b1/b2/a1/a2，a0 已归一为 1；passthrough = 直通）。
 *
 * 十段均衡器第 0 段为低架、第 9 段为高架、其余为峰值，与上游
 * `audioEqualizerBandShape` 一致；曲线与引擎共用本文件的系数公式。
 */
data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
    val passthrough: Boolean = false,
) {
    companion object {
        val PASSTHROUGH = BiquadCoeffs(1.0, 0.0, 0.0, 0.0, 0.0, true)
    }
}

/** 全部滤波器系数的唯一生成处；`fill*` 零分配版本供音频线程复用同一块 DoubleArray(5)。 */
object BiquadMath {

    const val GAIN_EPSILON_DB = 1e-4

    private const val OUT_B0 = 0
    private const val OUT_B1 = 1
    private const val OUT_B2 = 2
    private const val OUT_A1 = 3
    private const val OUT_A2 = 4

    private fun usable(sr: Double, freq: Double, q: Double): Boolean =
        sr > 0.0 && freq.isFinite() && freq > 0.0 && freq < 0.49 * sr && q.isFinite() && q > 0.0

    private fun writeNormalized(
        b0: Double, b1: Double, b2: Double,
        a0: Double, a1: Double, a2: Double,
        out: DoubleArray,
    ): Boolean {
        if (!a0.isFinite() || a0 == 0.0) return false
        val inv = 1.0 / a0
        out[OUT_B0] = b0 * inv
        out[OUT_B1] = b1 * inv
        out[OUT_B2] = b2 * inv
        out[OUT_A1] = a1 * inv
        out[OUT_A2] = a2 * inv
        return true
    }

    /** 峰值滤波器。返回 false = 直通（out 不保证被写入）。 */
    fun fillPeaking(sr: Double, freq: Double, gainDb: Double, q: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, q) || !gainDb.isFinite() || abs(gainDb) < GAIN_EPSILON_DB) return false
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val a = 10.0.pow(gainDb / 40.0)
        val alpha = sw / (2.0 * q)
        return writeNormalized(
            1.0 + alpha * a, -2.0 * cw, 1.0 - alpha * a,
            1.0 + alpha / a, -2.0 * cw, 1.0 - alpha / a,
            out,
        )
    }

    /** 低架滤波器（S=1 斜率，与 Web Audio lowshelf 一致）。 */
    fun fillLowShelf(sr: Double, freq: Double, gainDb: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, ToneConstants.FILTER_Q) || !gainDb.isFinite() || abs(gainDb) < GAIN_EPSILON_DB) {
            return false
        }
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val a = 10.0.pow(gainDb / 40.0)
        val sqrtA = sqrt(a)
        val alpha = sw / 2.0 * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrtA * alpha
        return writeNormalized(
            a * ((a + 1.0) - (a - 1.0) * cw + twoSqrtAAlpha),
            2.0 * a * ((a - 1.0) - (a + 1.0) * cw),
            a * ((a + 1.0) - (a - 1.0) * cw - twoSqrtAAlpha),
            (a + 1.0) + (a - 1.0) * cw + twoSqrtAAlpha,
            -2.0 * ((a - 1.0) + (a + 1.0) * cw),
            (a + 1.0) + (a - 1.0) * cw - twoSqrtAAlpha,
            out,
        )
    }

    /** 高架滤波器（S=1 斜率）。 */
    fun fillHighShelf(sr: Double, freq: Double, gainDb: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, ToneConstants.FILTER_Q) || !gainDb.isFinite() || abs(gainDb) < GAIN_EPSILON_DB) {
            return false
        }
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val a = 10.0.pow(gainDb / 40.0)
        val sqrtA = sqrt(a)
        val alpha = sw / 2.0 * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrtA * alpha
        return writeNormalized(
            a * ((a + 1.0) + (a - 1.0) * cw + twoSqrtAAlpha),
            -2.0 * a * ((a - 1.0) + (a + 1.0) * cw),
            a * ((a + 1.0) + (a - 1.0) * cw - twoSqrtAAlpha),
            (a + 1.0) - (a - 1.0) * cw + twoSqrtAAlpha,
            2.0 * ((a - 1.0) - (a + 1.0) * cw),
            (a + 1.0) - (a - 1.0) * cw - twoSqrtAAlpha,
            out,
        )
    }

    /** 十段均衡器的第 [index] 段：0 为低架、末尾为高架、其余峰值。返回 false = 直通。 */
    fun fillEqBand(sr: Double, index: Int, gainDb: Double, out: DoubleArray): Boolean {
        val freq = ToneConstants.EQ_FREQUENCIES_HZ.getOrNull(index) ?: return false
        val q = ToneConstants.EQ_Q
        return when (index) {
            0 -> fillLowShelf(sr, freq, gainDb, out)
            ToneConstants.EQ_FREQUENCIES_HZ.lastIndex -> fillHighShelf(sr, freq, gainDb, out)
            else -> fillPeaking(sr, freq, gainDb, q, out)
        }
    }

    fun fillLowPass(sr: Double, freq: Double, q: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, q)) return false
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val alpha = sw / (2.0 * q)
        return writeNormalized(
            (1.0 - cw) / 2.0, 1.0 - cw, (1.0 - cw) / 2.0,
            1.0 + alpha, -2.0 * cw, 1.0 - alpha,
            out,
        )
    }

    fun fillHighPass(sr: Double, freq: Double, q: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, q)) return false
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val alpha = sw / (2.0 * q)
        return writeNormalized(
            (1.0 + cw) / 2.0, -(1.0 + cw), (1.0 + cw) / 2.0,
            1.0 + alpha, -2.0 * cw, 1.0 - alpha,
            out,
        )
    }

    fun fillBandpass(sr: Double, freq: Double, q: Double, out: DoubleArray): Boolean {
        if (!usable(sr, freq, q)) return false
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val alpha = sw / (2.0 * q)
        return writeNormalized(
            alpha, 0.0, -alpha,
            1.0 + alpha, -2.0 * cw, 1.0 - alpha,
            out,
        )
    }

    // ---- 对象版本（UI 曲线 / 测试用）----

    private fun toCoeffs(active: Boolean, out: DoubleArray): BiquadCoeffs =
        if (!active) BiquadCoeffs.PASSTHROUGH
        else BiquadCoeffs(out[0], out[1], out[2], out[3], out[4], false)

    fun eqBand(sr: Double, index: Int, gainDb: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillEqBand(sr, index, gainDb, out), out)
    }

    fun peaking(sr: Double, freq: Double, gainDb: Double, q: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillPeaking(sr, freq, gainDb, q, out), out)
    }

    fun lowShelf(sr: Double, freq: Double, gainDb: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillLowShelf(sr, freq, gainDb, out), out)
    }

    fun highShelf(sr: Double, freq: Double, gainDb: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillHighShelf(sr, freq, gainDb, out), out)
    }

    fun lowPass(sr: Double, freq: Double, q: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillLowPass(sr, freq, q, out), out)
    }

    fun highPass(sr: Double, freq: Double, q: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillHighPass(sr, freq, q, out), out)
    }

    fun bandpass(sr: Double, freq: Double, q: Double): BiquadCoeffs {
        val out = DoubleArray(5)
        return toCoeffs(fillBandpass(sr, freq, q, out), out)
    }
}
