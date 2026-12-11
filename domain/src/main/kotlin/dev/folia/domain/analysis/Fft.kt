package dev.folia.domain.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 定长 radix-2 复数 FFT（迭代版 Cooley-Tukey）。
 *
 * 为什么自己写而不是引依赖：整条链路只用**一个固定长度**（4096，SCNet 的 `n_fft`），
 * 一个 80 行、无分配、可单测的实现，比引入一个通用 FFT 库更划算——后者通常带
 * 大量用不到的窗函数/实数优化，还会让 `domain` 多一个第三方依赖。
 *
 * 表在构造时一次性算好：4096 点的旋转因子有 2048 项，每帧都重算会把这些
 * 三角函数调用放大到几十万次（一首歌几百帧 × 4096 点），是纯浪费。
 */
class Fft(val size: Int) {

    init {
        require(size > 1 && (size and (size - 1)) == 0) { "FFT 长度必须是 2 的幂：$size" }
    }

    private val cosTable = FloatArray(size / 2) { cos(-2.0 * PI * it / size).toFloat() }
    private val sinTable = FloatArray(size / 2) { sin(-2.0 * PI * it / size).toFloat() }

    /** 位反转表：`reverse[i]` 是 i 在 log2(size) 位下的比特翻转。 */
    private val reverse = IntArray(size) { i ->
        Integer.reverse(i) ushr (Integer.SIZE - Integer.numberOfTrailingZeros(size))
    }

    /** 原地变换。[re] / [im] 长度必须为 [size]。 */
    fun transform(re: FloatArray, im: FloatArray) {
        require(re.size == size && im.size == size) {
            "FFT 输入长度必须是 $size，实际 ${re.size}/${im.size}"
        }

        // 1) 位反转重排
        var i = 0
        while (i < size) {
            val j = reverse[i]
            if (j > i) {
                var tmp = re[i]; re[i] = re[j]; re[j] = tmp
                tmp = im[i]; im[i] = im[j]; im[j] = tmp
            }
            i++
        }

        // 2) 逐级蝶形：len = 2, 4, 8 ... size
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var start = 0
            while (start < size) {
                var k = 0
                while (k < half) {
                    val wr = cosTable[k * step]
                    val wi = sinTable[k * step]
                    val a = start + k
                    val b = a + half
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    k++
                }
                start += len
            }
            len = len shl 1
        }
    }
}
