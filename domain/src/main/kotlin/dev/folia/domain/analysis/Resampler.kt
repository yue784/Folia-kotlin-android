package dev.folia.domain.analysis

import kotlin.math.roundToInt

/**
 * 采样率转换。
 *
 * 为什么必须有：SCNet 的输入形状是按 **44.1 kHz** 写死的（476 帧 × hop 1024 = 11 秒），
 * 而手机上的音频大量是 48 kHz（AAC 默认、视频音轨、部分流媒体）。
 * 不重采样直接喂，等于把 11 秒的 48k 音频当成 44.1k 理解——音高被拉低 8.8%，
 * 鼓点位置整体错位，BPM 也会偏。
 *
 * 用**线性插值**而不是窗函数 sinc：这是给「起音点/能量包络」用的，不是给人耳听的。
 * 线性插值的高频衰减（下采样时）会让 8 kHz 以上略软，但鼓点的瞬态包络几乎不受影响；
 * 换来的是零延迟、无 ringing、可单测的简单实现。
 */
object Resampler {

    /**
     * 把 [input]（采样率 [fromRate]）转成 [toRate]。
     *
     * @return 长度为 `round(input.size * toRate / fromRate)` 的新数组。
     */
    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        require(fromRate > 0 && toRate > 0) { "采样率必须为正：$fromRate → $toRate" }
        if (input.isEmpty()) return FloatArray(0)
        if (fromRate == toRate) return input.copyOf()

        val outLength = (input.size.toLong() * toRate / fromRate.toDouble()).roundToInt()
            .coerceAtLeast(1)
        val out = FloatArray(outLength)
        val step = fromRate.toDouble() / toRate

        for (i in 0 until outLength) {
            val position = i * step
            val index = position.toInt()
            if (index >= input.size - 1) {
                // 末尾落在最后一个样本上（或越界一丁点）：直接取边界值，
                // 不再插值——否则会用 0 去插，尾音被拉出一个假的衰减。
                out[i] = input[input.size - 1]
                continue
            }
            val fraction = (position - index).toFloat()
            out[i] = input[index] + (input[index + 1] - input[index]) * fraction
        }
        return out
    }
}
