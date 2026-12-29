package dev.folia.domain.model

/**
 * 墙的双模式（`BravaisLayer.mode`）：
 * - [INFINITE]：无限循环拼贴（默认）；
 * - [FINITE]：有限拼贴（过滤 / 批量 / 只看隐藏 / 搜索等）——严格 rank，不重复，空 slot 在透明档是窗。
 */
enum class BravaisWallMode { INFINITE, FINITE }

/**
 * 透光档（设计稿 §11）的纯规则，逐条对齐 major `bravaisLook.ts`：
 * 保留位 / 空 slot 的面 / 透着的内容磁贴 / 翻牌比较用的「面」的身份。
 */
object BravaisLook {
    /** 内容要跳过的保留位数：只有部分透明档有结构窗。 */
    fun resolveReservedPerBlock(look: LibraryWallLook, windowsPerBlock: Int): Int =
        if (look == LibraryWallLook.PARTIAL) LibraryWallLookRules.clampWindowsPerBlock(windowsPerBlock) else 0

    fun resolveReservedPerBlock(state: LibraryWallLookState): Int =
        resolveReservedPerBlock(state.look, state.windowsPerBlock)

    /**
     * 没有内容的 slot 是窗还是空画框。`reserved` = 它是部分透明的结构位。
     * 有限墙（过滤 / 搜索）剩下的空 slot 在透明档也是窗；无限墙没有内容只会是层还没加载到，画成空画框。
     */
    fun resolveEmptySlotKind(
        look: LibraryWallLook,
        reserved: Boolean,
        mode: BravaisWallMode,
    ): BravaisTileKind = when {
        reserved -> BravaisTileKind.WINDOW
        look != LibraryWallLook.SOLID && mode == BravaisWallMode.FINITE -> BravaisTileKind.WINDOW
        else -> BravaisTileKind.WALL
    }

    /** 全透明档：墙上的内容磁贴不画封面、只留标题（也是窗）；聚焦卡（展开的那张）照常画封面。 */
    fun isSeeThroughFace(look: LibraryWallLook, kind: BravaisTileKind, expanded: Boolean): Boolean =
        look == LibraryWallLook.CLEAR && kind == BravaisTileKind.CONTENT && !expanded

    /**
     * 一张磁贴「面」的身份：翻牌状态机按它比较前后（换档 / 换窗数时开或关窗的 slot 也要翻）。
     * 墙面为 null，窗是 `window`，透着的内容在条目 key 前加 `~`。
     */
    fun faceKey(itemKey: String?, kind: BravaisTileKind, seeThrough: Boolean): String? = when {
        kind == BravaisTileKind.WINDOW -> "window"
        kind == BravaisTileKind.WALL || itemKey == null -> null
        seeThrough -> "~$itemKey"
        else -> itemKey
    }
}
