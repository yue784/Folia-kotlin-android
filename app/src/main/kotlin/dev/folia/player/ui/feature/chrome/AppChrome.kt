package dev.folia.player.ui.feature.chrome

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全应用共用的导航动作（应用外壳提供，任何一屏都能取到）。
 *
 * 存在的理由：底部胶囊与它右端的墙面工具面板要**全应用**一套 —— 胶囊在首页、墙面、集合页、
 * 播放页（队列拼贴）都要出现，面板里的「打开设置」「打开播放页」也得在任何一屏点得动。
 * 这些动作只有 [dev.folia.player.MainActivity] 的导航栈知道，逐屏往下传一遍既啰嗦又容易漏，
 * 所以由外壳放进 CompositionLocal，组件按需取。
 *
 * 对应 sonnet：`App` 层的 `onOpenSettings` / `onOpenLattice` / `onOpenPlayer` 交给
 * `wallToolsHost`（`useWallToolsCommonActions` 从宿主拿公共动作），组件不自己拼导航。
 */
data class AppChrome(
    /** 进播放页（左滑封面 / 面板里的「播放器」格）。 */
    val openPlayer: () -> Unit,
    /** 进设置。 */
    val openSettings: () -> Unit,
    /** 进队列拼贴（Lattice）—— 面板里的「队列」格在快捷排上另有浮岛，这里是「去队列页」。 */
    val openQueue: () -> Unit,
    /** 进搜索/命令面板（面板里没有格子，留给后续快捷格）。 */
    val openSearch: (() -> Unit)? = null,
)

/** 外壳提供的动作表；不在外壳里（组件探针）时为 null，调用方按「这一格不画」处理。 */
val LocalAppChrome = staticCompositionLocalOf<AppChrome?> { null }
