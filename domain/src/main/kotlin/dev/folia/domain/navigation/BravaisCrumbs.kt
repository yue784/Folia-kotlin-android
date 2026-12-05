package dev.folia.domain.navigation

/**
 * bravais 缝里面包屑的纯计算（契约 04 §3.2，对齐 sonnet `bravaisCrumbs.ts`）。
 *
 * 「书库 › 中间层… › 当前层（› 列表）」。纯计算，组件只在 BravaisSeamCrumbs 里渲染。
 * - 根 / 中间层给 onPopTo 的 depth（保留的层数，按导航栈位置算）；
 * - 中间层多于 1 层时折叠成「…」，只留紧挨当前层的那一层；
 * - 中间层名字来自宿主的 trail（导航栈投影）。
 */

/** 折叠时保留紧挨当前层的几层中间层（`bravaisCrumbs.ts:12`）。 */
const val BRAVAIS_CRUMB_VISIBLE_LAYERS: Int = 1

/** 折叠起来的中间层里的目标（`bravaisCrumbs.ts:14`）。 */
data class BravaisCrumbTarget(val label: String, val depth: Int)

/**
 * bravais 面包屑的一项（对齐 sonnet `BravaisCrumb`，`bravaisCrumbs.ts:16-26`）。
 */
sealed interface BravaisCrumb {
    /** 根：depth 0 = 整个关掉（回书库首页，或从搜索 / 播放页打开时回到那里）。 */
    data class Root(val label: String) : BravaisCrumb

    /** 中间层：退到第 [depth] 层（保留 depth 层）。 */
    data class Layer(val label: String, val depth: Int) : BravaisCrumb

    /** 折叠起来的中间层；[hidden] 为空表示名字未知（不可点）。 */
    data class More(val hidden: List<BravaisCrumbTarget>) : BravaisCrumb

    /** 正在看的这一层；面板开着时点它关面板。 */
    data class Current(val label: String, val closesPanel: Boolean) : BravaisCrumb

    /** 面板（「列表」「目录」「搜索」）。 */
    data class Panel(val label: String) : BravaisCrumb
}

/**
 * [buildBravaisCrumbs] 的输入（对齐 `bravaisCrumbs.ts:28-40`）。
 */
data class BravaisCrumbsInput(
    val rootLabel: String,
    /** 导航深度（首页为 0）。 */
    val depth: Int,
    val trail: List<LibraryNavigationCrumb>?,
    /** 正在画的那一层的键（集合 / 歌手页是 collectionKey）。 */
    val layerKey: String,
    val currentLabel: String,
    /** 面板开着时它的名字（「列表」）；没有面板为 null。 */
    val panelLabel: String? = null,
    /** 用户点开了「…」。 */
    val expanded: Boolean = false,
)

/** trail 是不是正描述着这一层（栈顶就是它，长度与深度一致）。`bravaisCrumbs.ts:43-45` */
private fun trailMatches(trail: List<LibraryNavigationCrumb>?, depth: Int, layerKey: String): Boolean =
    trail != null && trail.size == depth && depth > 0 && trail[depth - 1].key == layerKey

/**
 * 面包屑的各项（自左向右），精确对齐 `buildBravaisCrumbs`（`bravaisCrumbs.ts:48-70`）。
 */
fun buildBravaisCrumbs(input: BravaisCrumbsInput): List<BravaisCrumb> {
    val crumbs = mutableListOf<BravaisCrumb>(BravaisCrumb.Root(input.rootLabel))

    if (trailMatches(input.trail, input.depth, input.layerKey)) {
        val trail = input.trail!!
        // 中间层 = 除栈顶以外的层，depth 从 1 起（按位置算，重复集合各占一项）。
        val middle = trail.subList(0, input.depth - 1).mapIndexed { index, crumb ->
            BravaisCrumbTarget(crumb.name, index + 1)
        }
        val folded = !input.expanded && middle.size > BRAVAIS_CRUMB_VISIBLE_LAYERS
        val hidden = if (folded) {
            middle.subList(0, middle.size - BRAVAIS_CRUMB_VISIBLE_LAYERS)
        } else {
            emptyList()
        }
        if (hidden.isNotEmpty()) crumbs.add(BravaisCrumb.More(hidden))
        for (target in middle.subList(hidden.size, middle.size)) {
            crumbs.add(BravaisCrumb.Layer(target.label, target.depth))
        }
    } else if (input.depth > 1) {
        // trail 与正在画的那层对不上（缝翻转途中）：中间层只画一个不可点的「…」。
        crumbs.add(BravaisCrumb.More(emptyList()))
    }

    crumbs.add(BravaisCrumb.Current(input.currentLabel, input.panelLabel != null))
    if (input.panelLabel != null) crumbs.add(BravaisCrumb.Panel(input.panelLabel))
    return crumbs
}
