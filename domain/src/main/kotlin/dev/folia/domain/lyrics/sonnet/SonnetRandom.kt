package dev.folia.domain.lyrics.sonnet

/**
 * 上游 `visualizerSeedHash.ts` 的 32 位无符号语义。
 *
 * 注意：`hashSonnetSeed` / `mixSonnetSeed` 在 JS 里都是 `>>> 0` 的无符号 32 位数，
 * 直接参与 `% n`、`seed % 2` 等分支；用 Kotlin 有符号 Int 会在负数时选错变体。
 * 所以这里统一返回 0..2^32-1 的 Long，shotSeed 再按原版做 `sceneSeed + shotIndex*97`。
 */
object SonnetRandom {

    fun hash(value: String): Long {
        var hash = 2166136261L
        for (ch in value) {
            hash = hash xor ch.code.toLong()
            hash = (hash * 16777619L) and 0xFFFFFFFFL
        }
        return hash
    }

    /** `Math.imul((seed ^ salt) >>> 0, 2654435761) >>> 0`。 */
    fun mix(seed: Long, salt: Long): Long =
        (((seed xor salt) and 0xFFFFFFFFL) * 2654435761L) and 0xFFFFFFFFL

    /** `visualizerHash01(seed, index, salt)`，输入 seed 为无符号语义。 */
    fun hash01(seed: Long, index: Int, salt: Long): Double =
        mix(seed + (index + 1L) * 97L, salt) / 4294967296.0
}
