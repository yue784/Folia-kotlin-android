package dev.folia.domain.model

/**
 * 同一层的数据更新规则与移除判定，逐行对齐 major：
 * - `bravaisDisplayUpdate.ts`（decideDataUpdate / sameWall）
 * - `bravaisRemoval.ts`（MAX_REMOVED_ENTRIES / detectRemovedEntries）
 *
 * 只比较「条目 key 序列」与墙规则（模式 / 规划条数 / 过滤词），不碰 UI：
 * - refresh：墙上的内容规则没变（只是缝里的东西、回调、正在播放 / 队列标记变了），不比较、不翻牌；
 * - filter：进出有限态或过滤词变了——屏内内容变了的 slot 都翻，从缝的两侧边缘开始；
 * - removal：一次移除（消失 1..4 条、新增不多于消失、留下项相对顺序不变）——先翻成墙面，再换上新数据；
 * - update：其余（数据到达、排序、重新拉取）只翻变了的 slot。
 */
object BravaisDisplayRules {
    /** 一次更新里最多这么多条消失才算「移除」；再多是整表替换，直接翻。 */
    const val MAX_REMOVED_ENTRIES = 4

    /** 首页目录的隐藏视图（major `LibraryDirectoryVisibilityMode`）。 */
    enum class HomeVisibility(val token: String) {
        BROWSE("browse"),
        MANAGE("manage"),
        MANAGE_HIDDEN_ONLY("manage-hidden-only"),
    }

    /** 首页墙此刻的拼贴模式与过滤身份（major `resolveHomeWallMode` 的结果）。 */
    data class HomeWallSpec(
        val mode: BravaisWallMode,
        val filterKey: String,
    )

    sealed interface DataUpdate {
        data object Refresh : DataUpdate
        data object Filter : DataUpdate
        data class Removal(val removed: Set<String>) : DataUpdate
        data object Update : DataUpdate
    }

    /**
     * 墙层的内容规则。Kotlin 端没有补页的周期数（`periodCount` 恒等价于 0），这里只比 [planCount] 与 [filterKey]。
     */
    data class WallSpec(
        val planCount: Int? = null,
        val filterKey: String = "",
    )

    fun sameWall(a: WallSpec, b: WallSpec): Boolean =
        (a.planCount ?: 0) == (b.planCount ?: 0) && a.filterKey == b.filterKey

    /**
     * 前后两份条目 key 列表之间是不是一次移除：有 1..MAX 条消失、新增的不多于消失的、留下来的条目相对顺序不变。
     * 是就按旧列表顺序返回消失的 key，否则 null。
     */
    fun detectRemovedEntries(before: List<String>, after: List<String>): Set<String>? {
        if (before == after || before.isEmpty()) return null
        val afterKeys = after.toSet()
        val beforeKeys = before.toSet()
        val removed = LinkedHashSet<String>()
        for (key in before) if (key !in afterKeys) removed.add(key)
        if (removed.isEmpty() || removed.size > MAX_REMOVED_ENTRIES) return null
        val added = after.count { it !in beforeKeys }
        if (added > removed.size) return null
        val kept = before.filter { it in afterKeys }
        val keptAfter = after.filter { it in beforeKeys }
        if (kept.size != keptAfter.size) return null
        for (index in kept.indices) if (kept[index] != keptAfter[index]) return null
        return removed
    }

    /**
     * 首页某一页的墙模式与过滤身份，逐行对齐 major `bravaisHomeProjection.ts` 的 `resolveHomeWallMode`：
     * - 批量（目录树面板打开）与「只看隐藏」怕重复，退化为有限拼贴；
     * - 当前页过滤中退化为有限拼贴；
     * - 浏览与「管理隐藏」平常是无限拼贴，设置「首页只用有限墙」（[finiteOnly]）开着时是有限拼贴。
     *
     * 过滤身份（`filterKey`）里带上二级切换的 [section]，所以切页签内的二级页、进出管理隐藏 / 批量都从缝的两侧边缘整面翻。
     */
    fun resolveHomeWallMode(
        section: String,
        visibilityMode: HomeVisibility,
        batch: Boolean,
        query: String,
        finiteOnly: Boolean = false,
    ): HomeWallSpec {
        val text = query.trim()
        if (batch) return HomeWallSpec(BravaisWallMode.FINITE, "$section|batch|$text")
        if (visibilityMode == HomeVisibility.MANAGE_HIDDEN_ONLY) {
            return HomeWallSpec(BravaisWallMode.FINITE, "$section|hidden-only" + if (text.isNotEmpty()) "|$text" else "")
        }
        if (text.isNotEmpty()) {
            return HomeWallSpec(BravaisWallMode.FINITE, "$section|${visibilityMode.token}|filter|$text")
        }
        val mode = if (finiteOnly) BravaisWallMode.FINITE else BravaisWallMode.INFINITE
        if (visibilityMode == HomeVisibility.MANAGE) return HomeWallSpec(mode, "$section|manage")
        return HomeWallSpec(mode, section)
    }

    fun decideDataUpdate(
        beforeItemKeys: List<String>,
        beforeMode: BravaisWallMode,
        beforeWall: WallSpec,
        afterItemKeys: List<String>,
        afterMode: BravaisWallMode,
        afterWall: WallSpec,
    ): DataUpdate {
        if (beforeItemKeys == afterItemKeys && beforeMode == afterMode && sameWall(beforeWall, afterWall)) {
            return DataUpdate.Refresh
        }
        if (beforeMode != afterMode || beforeWall.filterKey != afterWall.filterKey) return DataUpdate.Filter
        val removed = detectRemovedEntries(beforeItemKeys, afterItemKeys)
        return if (removed != null) DataUpdate.Removal(removed) else DataUpdate.Update
    }
}
