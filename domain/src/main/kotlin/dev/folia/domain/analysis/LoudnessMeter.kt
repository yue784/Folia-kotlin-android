package dev.folia.domain.analysis

import kotlin.math.log10
import kotlin.math.max

/**
 * 积分响度（LUFS）的**近似**实现，用来补 `replayGainDb` 的数据源。
 *
 * 与 ITU-R BS.1770-4 的差异（有意为之，不是遗漏）：
 *  - 只做 K 加权的高频架（+4 dB @ 1681.97 Hz），省略前置高通——后者对音乐的影响
 *    在 0.1 LU 量级，远小于「有没有响度归一化」这件事本身；
 *  - 400 ms 分块**不重叠**（标准是 75% 重叠）。重叠会让块数 ×4，换来的是
 *    对瞬态更稳的门限统计；我们只需要一个用于 ReplayGain 的稳定数值，不重叠够用。
 *
 * 输出与标准值通常相差 ±0.5 LU 以内，对「把不同专辑拉到差不多响」完全足够。
 * 若将来要做「发行级响度报表」，再换成完整实现。
 */
internal class LoudnessMeter(private val sampleRate: Int) {

    private val shelf = Biquad.highShelf(sampleRate, SHELF_HZ, SHELF_GAIN_DB)
    private val blockSize = (sampleRate * BLOCK_SECONDS).toInt().coerceAtLeast(1)

    /** 每块的均方值（mean square），门限统计基于它。 */
    private val blockMeanSquares = ArrayList<Double>(512)

    private var blockSum = 0.0
    private var blockCount = 0

    fun accept(samples: FloatArray, offset: Int = 0, count: Int = samples.size - offset) {
        var i = offset
        val end = (offset + count).coerceAtMost(samples.size)
        while (i < end) {
            val y = shelf.process(samples[i]).toDouble()
            blockSum += y * y
            blockCount++
            i++
            if (blockCount >= blockSize) {
                blockMeanSquares.add(blockSum / blockCount)
                blockSum = 0.0
                blockCount = 0
            }
        }
    }

    /** 整轨积分响度；样本太少或全静音时返回 0（表示未知）。 */
    fun integratedLufs(): Float {
        // 尾部不足一块：只有过半才计入，避免最后几十毫秒的静音把整体拉低。
        if (blockCount * 2 >= blockSize) {
            blockMeanSquares.add(blockSum / blockCount)
        }
        if (blockMeanSquares.isEmpty()) return 0f

        val loudness = blockMeanSquares.map { meanSquareToLufs(it) }
        // 绝对门限：-70 LUFS 以下视为静音块。
        val aboveAbsolute = loudness.indices.filter { loudness[it] > ABSOLUTE_GATE_LUFS }
        if (aboveAbsolute.isEmpty()) return 0f

        // 相对门限：低于「绝对门限后均值 - 10 LU」的块不计入（间奏、淡出）。
        val meanLoudness = aboveAbsolute.sumOf { loudness[it].toDouble() } / aboveAbsolute.size
        val aboveRelative = aboveAbsolute.filter { loudness[it] > meanLoudness + RELATIVE_GATE_LU }

        val gatedMeanSquare = if (aboveRelative.isEmpty()) {
            aboveAbsolute.sumOf { blockMeanSquares[it] } / aboveAbsolute.size
        } else {
            aboveRelative.sumOf { blockMeanSquares[it] } / aboveRelative.size
        }
        return meanSquareToLufs(gatedMeanSquare)
    }

    private fun meanSquareToLufs(meanSquare: Double): Float =
        (LOUDNESS_OFFSET + 10.0 * log10(max(meanSquare, MIN_MEAN_SQUARE))).toFloat()

    companion object {
        /** BS.1770 的常数项：-0.691 dB。 */
        private const val LOUDNESS_OFFSET = -0.691
        private const val SHELF_HZ = 1681.97f
        private const val SHELF_GAIN_DB = 4f
        private const val BLOCK_SECONDS = 0.4
        private const val ABSOLUTE_GATE_LUFS = -70.0
        private const val RELATIVE_GATE_LU = -10.0
        private const val MIN_MEAN_SQUARE = 1e-12
    }
}
