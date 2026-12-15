package dev.folia.domain.lyrics.tune

import kotlin.math.floor

/**
 * 调谐（上游 `tune`）用到的数值小工具，语义对齐 JavaScript：
 *  - `Math.round` 对 .5 向 +∞ 取整（Kotlin 的 `round` 是银行家舍入，不能直接用）；
 *  - `hashVisualizerSeed` 是 FNV-1a（UTF-16 码元），返回 0..2^32-1；
 *  - 32 位乘法用 Int 溢出即 `Math.imul` 的低 32 位语义。
 */
internal object TuneMath {

    /** `Math.floor(x + 0.5)`。 */
    fun jsRound(x: Double): Int = floor(x + 0.5).toInt()

    /** `Math.floor(x + 0.5)`，保持 double（用于参与后续浮点运算）。 */
    fun jsRoundD(x: Double): Double = floor(x + 0.5)

    /** 上游 `hashVisualizerSeed`（`visualizerSeedHash.ts`）：FNV-1a，返回无符号 32 位值。 */
    fun hashVisualizerSeed(value: String): Long {
        var hash = 0x811C9DC5.toInt()
        for (i in value.indices) {
            hash = hash xor value[i].code
            hash *= 16777619
        }
        return hash.toLong() and 0xFFFFFFFFL
    }

    /** 有符号 32 位视图（给 mulberry32 当初始状态用，等价 `hash >>> 0`）。 */
    fun hashVisualizerSeedBits(value: String): Int = hashVisualizerSeed(value).toInt()

    /** 0..1 夹取。 */
    fun clamp01(v: Double): Double = if (v < 0.0) 0.0 else if (v > 1.0) 1.0 else v

    /** JS 的 `Math.sign`（0 返回 0）。 */
    fun sign(v: Double): Int = if (v > 0) 1 else if (v < 0) -1 else 0

    /** JS 的 `x % m`（对双精度取截断余数，Kotlin 的 `%` 与之一致，这里仅作语义提示）。 */
    fun mod(x: Double, m: Double): Double = x % m
}
