package dev.folia.domain.search

/**
 * 「全部」来源的流式合并规则（对齐 sonnet `useSearchNavigationStore.ts:307-388`）。
 *
 * 多路结果**按桶轮流穿插**而不是一路接一路：先到的平台不会把后到的整段压到列表末尾，
 * 用户滚动时看到的是「各来源都有」的混合结果；同名同艺人只留先到的那条。
 *
 * 纯函数，不依赖协程与平台类型，便于单测与跨端复用。
 */
object SearchMerge {

    /**
     * 轮流取每个桶的第 i 条，直到全部取完；[keyOf] 相同的只保留第一次出现。
     * 空桶不占位（不会产生空洞）。
     */
    fun <T> interleave(buckets: List<List<T>>, keyOf: (T) -> String): List<T> {
        if (buckets.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<T>()
        val maxSize = buckets.maxOf { it.size }
        for (i in 0 until maxSize) {
            for (bucket in buckets) {
                val item = bucket.getOrNull(i) ?: continue
                if (seen.add(keyOf(item))) out += item
            }
        }
        return out
    }

    /** 去重键：名字 + 艺人，去空白、忽略大小写（同名不同版本仍会合并，与原版一致）。 */
    fun songKey(name: String, artist: String): String =
        name.trim().lowercase() + "\u0000" + artist.trim().lowercase()
}
