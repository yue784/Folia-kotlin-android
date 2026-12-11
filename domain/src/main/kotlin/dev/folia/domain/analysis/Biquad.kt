package dev.folia.domain.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 二阶 IIR（RBJ Audio EQ Cookbook 系数）。
 *
 * 为什么在这里手写一个而不是复用 engine 的 `Biquad`：domain 是纯 JVM 模块，
 * 不依赖 Android / Media3；而分析算法必须能在普通 JVM 单测里跑（没有设备也能验证
 * 「120 BPM 的节拍测出来是 120」）。engine 那份是给实时音频回调用的，职责不同。
 *
 * 状态（x1/x2/y1/y2）属于实例：一条滤波链只能串行喂样本。分析器是单线程流水线，
 * 所以不需要加锁。
 */
internal class Biquad private constructor(
    private var b0: Float,
    private var b1: Float,
    private var b2: Float,
    private var a1: Float,
    private var a2: Float,
) {
    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }

    fun reset() {
        x1 = 0f
        x2 = 0f
        y1 = 0f
        y2 = 0f
    }

    private class Coeffs(val b0: Float, val b1: Float, val b2: Float, val a0: Float, val a1: Float, val a2: Float) {
        fun toBiquad(): Biquad {
            require(a0 != 0f) { "a0 不能为 0" }
            return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
    }

    companion object {
        /** 常用 Q：巴特沃斯二阶。 */
        private const val BUTTERWORTH_Q = 0.70710678f

        fun lowPass(sampleRate: Int, freq: Float, q: Float = BUTTERWORTH_Q): Biquad {
            val w0 = omega(sampleRate, freq)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2f * q)
            return Coeffs(
                b0 = (1f - cosW) / 2f,
                b1 = 1f - cosW,
                b2 = (1f - cosW) / 2f,
                a0 = 1f + alpha,
                a1 = -2f * cosW,
                a2 = 1f - alpha,
            ).toBiquad()
        }

        fun highPass(sampleRate: Int, freq: Float, q: Float = BUTTERWORTH_Q): Biquad {
            val w0 = omega(sampleRate, freq)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2f * q)
            return Coeffs(
                b0 = (1f + cosW) / 2f,
                b1 = -(1f + cosW),
                b2 = (1f + cosW) / 2f,
                a0 = 1f + alpha,
                a1 = -2f * cosW,
                a2 = 1f - alpha,
            ).toBiquad()
        }

        /** 带通（0 dB 峰值增益），人声检测用。 */
        fun bandPass(sampleRate: Int, freq: Float, q: Float): Biquad {
            val w0 = omega(sampleRate, freq)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2f * q)
            return Coeffs(
                b0 = alpha,
                b1 = 0f,
                b2 = -alpha,
                a0 = 1f + alpha,
                a1 = -2f * cosW,
                a2 = 1f - alpha,
            ).toBiquad()
        }

        /**
         * 高频架（K 加权用）。BS.1770 的 K 加权在 48 kHz 上就是 +4 dB @ 1681.97 Hz 的高架。
         * 其它采样率沿用同一拐点（误差远小于我们「近似 LUFS」的定位）。
         */
        fun highShelf(sampleRate: Int, freq: Float, gainDb: Float): Biquad {
            val a = 10f.pow(gainDb / 40f)
            val w0 = omega(sampleRate, freq)
            val cosW = cos(w0)
            val sinW = sin(w0)
            // S = 1（临界斜率）。alpha 用 S=1 的通式，避免 S != 1 时的额外参数。
            val alpha = sinW / 2f * sqrt((a + 1f / a) * (1f / 1f - 1f) + 2f)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            return Coeffs(
                b0 = a * ((a + 1f) + (a - 1f) * cosW + twoSqrtAAlpha),
                b1 = -2f * a * ((a - 1f) + (a + 1f) * cosW),
                b2 = a * ((a + 1f) + (a - 1f) * cosW - twoSqrtAAlpha),
                a0 = (a + 1f) - (a - 1f) * cosW + twoSqrtAAlpha,
                a1 = 2f * ((a - 1f) - (a + 1f) * cosW),
                a2 = (a + 1f) - (a - 1f) * cosW - twoSqrtAAlpha,
            ).toBiquad()
        }

        private fun omega(sampleRate: Int, freq: Float): Float {
            val nyquist = sampleRate / 2f
            val clamped = freq.coerceIn(10f, nyquist * 0.95f)
            return (2.0 * PI * clamped / sampleRate).toFloat()
        }
    }
}
