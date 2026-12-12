package dev.folia.domain.playback

import kotlin.random.Random

/**
 * 「点一首 → 从它开始接着放」的队列顺序。
 *
 * 语义是「以我点的这首开场，然后随便放点什么」：
 *  - 点中的那首**固定在第一**，不能让随机把它挤到后面——用户点它是想现在听它；
 *  - 其余同级内容打散一次，避免每次都从同一首听起、也避免整列按平台给的顺序播下去。
 *
 * 泛型是因为两个入口共用同一套语义：探索页的推荐分区（[dev.folia.domain.model.OnlineSong]）
 * 与歌单详情（本地 `Track`）。顺序错了用户很难描述清楚（「第一首怎么不是我刚点的」），
 * 所以放在 domain 写成纯函数，用固定种子测得住。
 */
object QueueOrder {

    /**
     * 把 [startIndex] 那项提到队首，其余打乱。
     *
     * @param random 传入固定种子可在测试里复现；界面调用走默认随机。
     */
    fun <T> pickFirst(
        items: List<T>,
        startIndex: Int,
        random: Random = Random.Default,
    ): List<T> {
        if (items.isEmpty()) return emptyList()
        val index = startIndex.coerceIn(0, items.lastIndex)
        val picked = items[index]
        val rest = items.filterIndexed { i, _ -> i != index }.shuffled(random)
        return buildList(items.size) {
            add(picked)
            addAll(rest)
        }
    }
}
