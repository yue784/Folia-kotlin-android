package dev.folia.player.ui.feature.bravais

import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.domain.navigation.BravaisCrumb

/**
 * Bravais 缝的数据模型（对齐 major `bravaisHomeModels.ts` / `bravaisSeamModels.ts`）。
 *
 * 规则（B10）：缝里的入口、页签、菜单一律由宿主投影进来（`BravaisSeamModel`），组件只读、只调，
 * 不自己发明导航；首页与集合两套缝共用同一组基础类型。
 */

/** 一枚页签 / 二级切换（major `BravaisSeamTab` / `BravaisHomeSection`）。 */
data class BravaisSeamTab(
    val key: String,
    val label: String,
    /** 放不下全名时的一字短形（major `bravaisSeamTabLabels`）。 */
    val short: String = label,
    val disabled: Boolean = false,
)

/** 动作入口（页面直达入口 / `⋯` 菜单项，major `BravaisHomeEntry` / `BravaisSeamMenuItem`）。 */
data class BravaisMenuItem(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val disabled: Boolean = false,
    /** 开关型菜单项是否选中（major `menuitemcheckbox` 的 `aria-checked` / `is-pressed`）。 */
    val pressed: Boolean = false,
    /** 在菜单里前插一道分隔线。 */
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

/** 首页缝底部 / 本页工具格的一格（major `BravaisHomeTool`）。 */
data class BravaisHomeTool(
    val id: String,
    val label: String,
    val icon: ImageVector,
    /** 占一整行宽格时的短名（舞台入口）；null = 普通方格。 */
    val shortLabel: String? = null,
    val pressed: Boolean = false,
    val disabled: Boolean = false,
    val onClick: () -> Unit,
)

/** 首页的全局搜索框（major `BravaisHomeSearch`）：点击搜索后整条缝换成搜索形态。 */
data class BravaisHomeSearchUi(
    val title: String = "搜索",
    val placeholder: String = "搜索在线平台",
    val hint: String = "搜的是在线平台，结果去搜索页",
    val submitLabel: String = "搜索",
    val query: String,
    val onQueryChange: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onClose: () -> Unit,
)

/** 首页窄缝的直达入口（特殊集合；major `BravaisHomeShortcut`）。 */
data class BravaisHomeShortcut(
    val id: String,
    val label: String,
    /** 缝里显示的短名（「我喜欢」「全部」…）。 */
    val short: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** 过滤当前页（major `BravaisSeamFilter` + `BravaisSeamFilterField`）。 */
class BravaisFilterUi(
    val query: String,
    val onQueryChange: (String) -> Unit,
    val placeholder: String = "过滤当前页",
    /** 「匹配 / 总数」。空 = 不显示。 */
    val matchLabel: String = "",
    /** 正在输入：书脊 / 折叠的缝要临时展开成完整信息条（major `filterEditing`）。 */
    val editing: Boolean = false,
    val onEditingChange: (Boolean) -> Unit = {},
    val onClear: () -> Unit = { onQueryChange("") },
)

/** 首页账户入口（major `BravaisHomeAccount`）：一个头像 / 人形按钮，点了打开登录窗口。 */
data class BravaisAccountUi(
    val label: String,
    val onClick: () -> Unit,
)

/**
 * 管理隐藏视图（major `BravaisHomeManage`）：视图模式，不是导航。
 *
 * 缝里「管理隐藏」标题 +「只看隐藏」开关 +「完成」；进入后墙上显示全部卡片、眼睛按钮常驻、
 * 已隐藏的卡置灰；「只看隐藏」只留隐藏的卡；「完成」回到浏览。窄缝 / 横条 / 宽信息条各排各的。
 */
class BravaisHomeManageUi(
    /** 是否「只看隐藏」（major `visibilityMode === 'manage-hidden-only'`）。 */
    val hiddenOnly: Boolean,
    val title: String = "管理隐藏",
    val hiddenOnlyLabel: String = "只看隐藏",
    val doneLabel: String = "完成",
    val onToggleHiddenOnly: () -> Unit,
    val onDone: () -> Unit,
)

/** 首页缝的模型（major `BravaisHomeSeam`）。 */
data class BravaisHomeSeamModel(
    /** 页头「书库」小字，同时是页签列的无障碍名。 */
    val title: String = "书库",
    /** 一级页签（组：Folia / 在线 / 本地）。 */
    val tabs: List<BravaisSeamTab> = emptyList(),
    val selectedTabKey: String? = null,
    /** 二级切换（本地三行 / 在线页 / Folia 两页）。 */
    val sections: List<BravaisSeamTab> = emptyList(),
    val selectedSectionKey: String? = null,
    /** 直达入口（特殊集合；没有特殊集合时为空）。 */
    val shortcuts: List<BravaisHomeShortcut> = emptyList(),
    /** 本页工具格（目录 / 刷新 / 新建歌单 / 导入…，优先在工具格上方直接成格）。 */
    val pageTools: List<BravaisHomeTool> = emptyList(),
    /** 「⋯」菜单项（本页放不下的工具 + app 级入口）。 */
    val menu: List<BravaisMenuItem> = emptyList(),
    /** 账户入口：在线组在窄缝 / 横条 / 宽信息条里都画。 */
    val account: BravaisAccountUi? = null,
    /**
     * 只在首页宽信息条（HOME_WIDE）里画的账户入口：Folia 等非在线组也给（major 的 `wideAccount`）；
     * 窄缝与横条不画。有 [account] 时以 [account] 为准。
     */
    val wideAccount: BravaisAccountUi? = null,
    /** 管理隐藏视图（浏览时为 null）。 */
    val manage: BravaisHomeManageUi? = null,
    val filter: BravaisFilterUi? = null,
    /** 扫描进度（本地导入 / 重扫时）。 */
    val scan: String? = null,
    /** 状态行（加载 / 错误 / 空）。 */
    val status: String? = null,
    /** 全局搜索（只在 variant == SEARCH 时用）。 */
    val search: BravaisHomeSearchUi? = null,
)

/** 首页缝的固定动作（搜索 / 设置 / 队列 / 更多 / 开合）。 */
class BravaisHomeSeamActions(
    /** 收起（完整 → 书脊）。 */
    val onToggleLevel: () -> Unit = {},
    /** 折叠到屏幕侧边（hidden）；默认退化为 onToggleLevel。 */
    val onFold: () -> Unit = { onToggleLevel() },
    /** 从书脊展开（compact 末尾的展开键 / 书脊上的「⋯」）；默认退化为 onToggleLevel。 */
    val onExpand: () -> Unit = { onToggleLevel() },
    val onSelectTab: (String) -> Unit = {},
    val onSelectSection: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onQueue: () -> Unit = {},
    val onOpenPlayer: () -> Unit = {},
)

/** 集合操作按钮的文案（major `scopeLabels`）。 */
data class BravaisScopeLabels(
    val play: String = "播放全部",
    val shuffle: String = "随机播放",
    val enqueue: String = "加入队列",
)

/** 缝底操作结果提示的色调（major `BravaisSeamNotice.tone`）。 */
enum class BravaisSeamNoticeTone { INFO, ERROR }

/** 缝底的操作结果提示小块（major `BravaisSeamNotice`）：集合缝 / 批量面板底部显示，4.2s 后自动撤掉。 */
data class BravaisSeamNotice(
    val text: String,
    val tone: BravaisSeamNoticeTone = BravaisSeamNoticeTone.INFO,
)

/** 集合缝的模型（major `BravaisSeamModel` + `BravaisSeamCollection`）。 */
data class BravaisCollectionSeamModel(
    val title: String,
    val meta: String = "",
    val crumbs: List<BravaisCrumb> = emptyList(),
    /** 面包屑是否处于展开态（major `BravaisSeamCrumbs` 的 `expanded`）：展开出来的中间层依次左入。 */
    val crumbsExpanded: Boolean = false,
    /** 集合描述（标题下方可展开，major `BravaisSeamAbout`）。 */
    val description: String? = null,
    val status: String? = null,
    /** 缝底的操作结果提示（major `collection.notice`）；null = 不显示。 */
    val notice: BravaisSeamNotice? = null,
    val filter: BravaisFilterUi? = null,
    /** 「⋯ 更多」菜单（列表 / 收藏 / 重新拉取 / 折叠…）。 */
    val menu: List<BravaisMenuItem> = emptyList(),
    /** 「列表」入口标题；null = 这个集合没有列表面板。 */
    val listLabel: String? = null,
    val scopeLabels: BravaisScopeLabels = BravaisScopeLabels(),
)

/** 集合缝的动作。 */
class BravaisCollectionSeamActions(
    val onBack: () -> Unit = {},
    /** 收起（完整 → 书脊）或展开（书脊 → 完整）。 */
    val onToggleLevel: () -> Unit = {},
    /** 折叠到屏幕侧边（hidden）。 */
    val onFold: () -> Unit = {},
    val onPopTo: (Int) -> Unit = {},
    val onExpandCrumbs: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onEnqueue: () -> Unit = {},
    /** 打开列表面板；null = 没有。 */
    val onOpenList: (() -> Unit)? = null,
)

/** 列表面板里的一行（major `BravaisListPanel` 的 `BravaisItem` 投影）。 */
data class BravaisListPanelItem(
    val key: String,
    val badge: String,
    val title: String,
    val subtitle: String = "",
    val time: String = "",
    val current: Boolean = false,
)

/** 列表面板（major `BravaisListPanel`）：缝加宽到 min(420, 视口 − 52)，标题、过滤、可滚列表与底部播放 / 入队。 */
data class BravaisListPanelModel(
    val title: String,
    val meta: String = "",
    val items: List<BravaisListPanelItem>,
    val emptyLabel: String = "这里还没有内容",
    val onClose: () -> Unit,
    val onPlay: (String) -> Unit,
)
