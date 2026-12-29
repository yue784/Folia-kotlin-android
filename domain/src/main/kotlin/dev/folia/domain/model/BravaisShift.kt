package dev.folia.domain.model

import dev.folia.domain.navigation.CollectionOrigin

/**
 * 换层的种类（设计稿 §7 转场语法，B11 补齐来源；对齐 major `bravaisShift.ts`）：
 * - [PUSH] / [BACK]：深度变深 / 变浅，从起点磁贴 / 缝翻牌；
 * - [REPLACE]：同一深度换了层（首页换页签，整墙出场 → 入场）；
 * - [ENTER]：从搜索页或播放页打开集合（origin 为 search / player，下面没有首页墙）——整墙入场到集合层；
 * - [EXIT]：从这样打开的集合回到来源（深度回到 0）——整墙出场。
 */
enum class BravaisShiftKind { PUSH, BACK, REPLACE, ENTER, EXIT }

/** 从这里打开的集合下面没有首页墙（搜索页 / 播放页）。 */
val CollectionOrigin.isSourceOrigin: Boolean
    get() = this == CollectionOrigin.SEARCH || this == CollectionOrigin.PLAYER

/** 深度变化 → 换层种类；origin 分别是换层前与换层后的导航来源。 */
fun resolveBravaisShiftKind(
    fromDepth: Int,
    toDepth: Int,
    fromOrigin: CollectionOrigin?,
    toOrigin: CollectionOrigin?,
): BravaisShiftKind = when {
    toDepth > fromDepth -> if (fromDepth == 0 && toOrigin?.isSourceOrigin == true) {
        BravaisShiftKind.ENTER
    } else {
        BravaisShiftKind.PUSH
    }
    toDepth < fromDepth -> if (toDepth == 0 && fromOrigin?.isSourceOrigin == true) {
        BravaisShiftKind.EXIT
    } else {
        BravaisShiftKind.BACK
    }
    else -> BravaisShiftKind.REPLACE
}

/**
 * 打开一张磁贴时记下的起点（对齐 major `BravaisPendingOrigin` / `bravaisStageStore.ts`）：
 * [fromLayerKey] 是记下起点时正画着的那一层，[slotKey] 为 null 表示这次明确没有起点磁贴
 * （缝里的直达入口打开集合，新层不读布局记忆、以缝为中心翻）。
 */
data class BravaisPendingOrigin(
    val fromLayerKey: String,
    val slotKey: String?,
)

/**
 * 压栈之前记下起点磁贴（对齐 major `recordPushOrigin`）：
 * 已经有这一层记下的起点（点了磁贴）就不动；否则取当前键盘焦点所在的 slot；没有焦点则清掉别的层留下的起点。
 */
fun recordBravaisPushOrigin(
    pending: BravaisPendingOrigin?,
    fromLayerKey: String?,
    focusedSlotKey: String?,
): BravaisPendingOrigin? {
    if (fromLayerKey == null) return pending
    if (pending?.fromLayerKey == fromLayerKey) return pending
    return focusedSlotKey?.let { BravaisPendingOrigin(fromLayerKey, it) }
}

/** 校验待用的起点：只有记下时的那一层正是换层前的那一层才算数（对齐 `takeBravaisPendingOrigin`）。 */
fun takeBravaisPushOrigin(
    pending: BravaisPendingOrigin?,
    fromLayerKey: String?,
): BravaisPendingOrigin? = pending?.takeIf { it.fromLayerKey == fromLayerKey }

/**
 * 导航此刻的那一层是否就是 [layerKey] 对应的层（对齐 `layerMatchesNavigation`）：
 * 深度 0 是首页层；否则栈顶键必须等于 [layerKey]。
 * 只有对得上时，「键没变、深度变了」才算换层（栈里可以有重复集合 A › B › A）。
 */
fun bravaisLayerMatchesNavigation(
    surface: BravaisSurface,
    layerKey: String,
    depth: Int,
    trail: List<String>,
): Boolean = if (depth == 0) {
    surface == BravaisSurface.HOME
} else {
    surface != BravaisSurface.HOME && trail.getOrNull(depth - 1) == layerKey
}
