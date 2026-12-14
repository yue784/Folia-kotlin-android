package dev.folia.domain.lyrics.tempera

/**
 * 凝彩（tempera）的确定性散列与选择（上游 `temperaRandom.ts` / `visualizerSeedHash.ts`）。
 *
 * 与 [dev.folia.domain.lyrics.sonnet.SonnetRandom] 同一套 32 位无符号语义：
 * 所有结果落在 0..2^32-1 的 Long 里，`% n`、比较都按无符号数做，避免负数选错分支。
 */
object TemperaRandom {

    /** FNV-1a 32 位字符串散列（按 UTF-16 code unit）。 */
    fun hash(value: String): Long {
        var hash = 2166136261L
        for (ch in value) {
            hash = hash xor ch.code.toLong()
            hash = (hash * 16777619L) and 0xFFFFFFFFL
        }
        return hash
    }

    /** `Math.imul((Math.trunc(seed) ^ salt) >>> 0, 2654435761) >>> 0`。 */
    fun mix(seed: Long, salt: Long): Long =
        ((((seed and 0xFFFFFFFFL) xor (salt and 0xFFFFFFFFL)) and 0xFFFFFFFFL) * 2654435761L) and 0xFFFFFFFFL

    /** `visualizerHash01(seed, index, salt)`：0..1 的确定性抖动。 */
    fun hash01(seed: Long, index: Int, salt: Long): Double {
        // JS: seed + Math.imul(index + 1, 97) 再交给 mix 做 ToInt32。
        val advanced = (seed + (index + 1L) * 97L) and 0xFFFFFFFFL
        return mix(advanced, salt) / 4294967296.0
    }

    /** `chooseWithoutRepeat`：从 [choices] 里按下标起向后找第一个不是 [previous] 的项。 */
    fun <T> chooseWithoutRepeat(choices: List<T>, seedKey: String, previous: T?): T {
        val start = (hash(seedKey) % choices.size.toLong()).toInt()
        for (offset in choices.indices) {
            val candidate = choices[(start + offset) % choices.size]
            if (candidate != previous) return candidate
        }
        return choices[start]
    }
}
