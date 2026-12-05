package dev.folia.domain.update

/**
 * 版本号比较（点分数字，允许 `v` 前缀与预发布后缀）。
 *
 * 为什么不用 `semver` 库：这里只需要回答一个问题——「发布页上的版本比我这台机器上的新吗」。
 * 项目版本是 `0.1.10` 这种纯点分数字，加一个 40 行的纯函数就能说清楚，
 * 也方便单测覆盖 `0.1.10 > 0.1.9`（字符串比较会得出相反的答案）这类坑。
 *
 * 规则：
 * - 去掉前缀 `v` / `V`；
 * - 去掉 `-` 之后的预发布段（`0.2.0-beta.1` 当作 `0.2.0`，对侧载用户来说它仍是「有新版本」）；
 * - 逐段按数字比，缺的段按 0 补齐（`0.2` == `0.2.0`）；
 * - 段里混了非数字（`1.0.0-rc` 的 rc、或 `nightly`）就按 0 处理，不抛异常——
 *   版本号格式不合规时宁可「判不分新旧」，也不能让检查更新把界面搞崩。
 */
object VersionCompare {

    /** 返回 >0 表示 [a] 更新，<0 表示 [b] 更新，0 表示相同。 */
    fun compare(a: String, b: String): Int {
        val left = segments(a)
        val right = segments(b)
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val diff = (left.getOrNull(index) ?: 0) - (right.getOrNull(index) ?: 0)
            if (diff != 0) return diff
        }
        return 0
    }

    /** [candidate] 是否比 [current] 新。 */
    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    private fun segments(version: String): List<Int> =
        version
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
