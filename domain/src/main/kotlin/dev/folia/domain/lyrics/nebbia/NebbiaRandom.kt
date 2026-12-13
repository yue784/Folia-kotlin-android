package dev.folia.domain.lyrics.nebbia

/**
 * 上游 `src/components/visualizer/visualizerSeedHash.ts` 的 Kotlin 移植。
 *
 * 全部按 Int 的 32 位补码溢出语义实现，与 JS 的 `Math.imul` / `>>> 0` 逐位一致：
 * 同一份歌词、同一块屏幕，无论在真机、seek 之后还是重建，都得到完全相同的排版抖动。
 * 这是「展现效果一致」的前提，不能用 `kotlin.random.Random` 替代。
 */
object NebbiaRandom {

    /** FNV-1a 32 位字符串散列（`hashVisualizerSeed`）。 */
    fun hashSeed(value: String): Int {
        var hash = -2128831035 // 2166136261
        for (ch in value) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash
    }

    /** 数字种子与盐混合（`mixVisualizerSeed`）。 */
    fun mixSeed(seed: Int, salt: Int): Int = (seed xor salt) * -1640531535 // 2654435761

    /** 按元素下标取 0..1 抖动（`visualizerHash01`）。 */
    fun hash01(seed: Int, index: Int, salt: Int): Double =
        unsignedToUnit(mixSeed(seed + (index + 1) * 97, salt))

    /** mulberry32 随机流（`createVisualizerRng`），字符串种子先散列。 */
    fun rng(seed: String): () -> Double = rng(hashSeed(seed))

    /** mulberry32 随机流（`createVisualizerRng`），数字种子直接当状态。 */
    fun rng(seed: Int): () -> Double {
        var state = seed
        return {
            state += 0x6d2b79f5
            var t = (state xor (state ushr 15)) * (1 or state)
            t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
            unsignedToUnit(t xor (t ushr 14))
        }
    }

    private fun unsignedToUnit(value: Int): Double =
        (value.toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
}
