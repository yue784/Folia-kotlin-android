package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * 频响曲线采样：只计算线性时不变部分的 dB 增益（十段 EQ、截止滤波、清晰度、响度补偿）。
 *
 * 与引擎共用 [BiquadMath] 和 [ToneConstants]，保证"画出来的曲线"就是"听到的频响"。
 * 饱和、位深压缩、抖晃、动态、空间、母带电平等非线性/时变处理不画进曲线；直通返回 0 dB。
 */
object EqResponse {

    /** 在 20 Hz ~ 20 kHz 之间做对数分布，供曲线绘制与测试采样。 */
    fun logFrequencies(count: Int): List<Double> {
        val min = 20.0
        val max = 20000.0
        val ratio = max / min
        val logRatio = kotlin.math.ln(ratio)
        return List(count) { index -> min * kotlin.math.exp(logRatio * index / (count - 1).coerceAtLeast(1)) }
    }

    fun sample(prescription: Prescription, freqs: List<Double>): List<Double> =
        freqs.map { magnitudeDb(prescription, it) }

    fun magnitudeDb(prescription: Prescription, freqHz: Double): Double {
        if (!prescription.enabled || freqHz <= 0.0) return 0.0
        val sr = ToneConstants.REFERENCE_SAMPLE_RATE_HZ
        if (freqHz >= 0.49 * sr) return 0.0
        val scratch = DoubleArray(5)

        var db = 0.0
        val activeGains = prescription.activeGains
        for (index in activeGains.indices) {
            if (BiquadMath.fillEqBand(sr, index, activeGains[index].toDouble(), scratch)) {
                db += magnitudeDb(scratch, freqHz, sr)
            }
        }

        val e = prescription.effects
        if (e.highpassHz > ToneLimits.HIGHPASS_NEUTRAL_HZ + 1e-3f &&
            BiquadMath.fillHighPass(sr, e.highpassHz.toDouble(), ToneConstants.FILTER_Q, scratch)
        ) {
            db += magnitudeDb(scratch, freqHz, sr)
        }
        if (e.lowpassHz < ToneLimits.LOWPASS_NEUTRAL_HZ - 1e-3f &&
            BiquadMath.fillLowPass(sr, e.lowpassHz.toDouble(), ToneConstants.FILTER_Q, scratch)
        ) {
            db += magnitudeDb(scratch, freqHz, sr)
        }

        val m = prescription.master
        val clarityDb = ToneConstants.clarityGainDb(m.clarity)
        if (clarityDb > 0.0 && BiquadMath.fillPeaking(
                sr, ToneConstants.CLARITY_PEAK_HZ, clarityDb, ToneConstants.CLARITY_Q, scratch,
            )
        ) {
            db += magnitudeDb(scratch, freqHz, sr)
        }

        val lowDb = ToneConstants.loudnessLowGainDb(m.loudness)
        if (lowDb > 0.0 && BiquadMath.fillLowShelf(sr, ToneConstants.LOUDNESS_LOW_HZ, lowDb, scratch)) {
            db += magnitudeDb(scratch, freqHz, sr)
        }
        val highDb = ToneConstants.loudnessHighGainDb(m.loudness)
        if (highDb > 0.0 && BiquadMath.fillHighShelf(sr, ToneConstants.LOUDNESS_HIGH_HZ, highDb, scratch)) {
            db += magnitudeDb(scratch, freqHz, sr)
        }
        return db
    }

    /** 已归一化 a0 的二阶节在 [freqHz] 处的幅频响应（dB）。 */
    private fun magnitudeDb(c: DoubleArray, freqHz: Double, sr: Double): Double {
        val w = 2.0 * PI * freqHz / sr
        val cw = cos(w)
        val sw = sin(w)
        val c2w = cos(2.0 * w)
        val s2w = sin(2.0 * w)
        val numRe = c[0] + c[1] * cw + c[2] * c2w
        val numIm = -(c[1] * sw + c[2] * s2w)
        val denRe = 1.0 + c[3] * cw + c[4] * c2w
        val denIm = -(c[3] * sw + c[4] * s2w)
        val num = numRe * numRe + numIm * numIm
        val den = denRe * denRe + denIm * denIm
        return 10.0 * log10(num / den)
    }
}
