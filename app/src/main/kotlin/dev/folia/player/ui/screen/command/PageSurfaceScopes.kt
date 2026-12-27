package dev.folia.player.ui.screen.command

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 页面级命令作用域（sonnet `use*SurfaceRegistration` 的 Android 等价）。
 *
 * 与 [GridSurfaceScope] 同一套思路：**页面把「我能做什么、现在是什么值」发布到一个宿主对象，
 * 命令面板只读它**。页面走了就 [detach]，命令随之消失——不会留下点了没反应的条目。
 *
 * 为什么抽成泛型：[GridSurfaceScope] 之外还有三处宿主（歌手页、播放页面板、速记簿），
 * 它们的动作集合各不相同但生命周期语义完全一致。再写三份 attach/update/detach 只会让
 * 「新页 attach、旧页 detach 的乱序」这类边界在三处各错一遍。
 *
 * 读写分离：[attached] / [title] / [available] 等是 `mutableStateOf`（读它的地方自动重组），
 * 真正的 handler 走普通字段，执行时才取最新值，避免每帧新 lambda 触发无谓重组。
 */
@Stable
class PageSurfaceScope<A : Enum<A>> {

    /** 是否真有页面在屏上。命令面板据此整组出现 / 消失。 */
    var attached by mutableStateOf(false)
        private set

    /** 作用对象名（命令 detail 用，让用户确认这些命令作用在哪一层）。 */
    var title by mutableStateOf("")
        private set

    /** 一行补充读数（歌手页：N 首 / 面板：当前页签 / 速记簿：写过 N 首）。 */
    var detail by mutableStateOf("")
        private set

    /** 当前真正可执行的动作子集（同一个页面在不同数据下能力不同）。 */
    var available by mutableStateOf<Set<A>>(emptySet())
        private set

    /** 当前选中项（排序档 / 页签名），命令文案用；空串 = 无选中概念。 */
    var currentKey by mutableStateOf("")
        private set

    /** 当前页面的身份，防止「新页 attach、旧页 detach」的乱序把作用域清掉。 */
    private var token: Any? = null
    private var handler: ((A) -> Unit)? = null

    fun attach(
        token: Any,
        title: String,
        detail: String,
        available: Set<A>,
        currentKey: String,
        handler: (A) -> Unit,
    ) {
        this.token = token
        this.title = title
        this.detail = detail
        this.available = available
        this.currentKey = currentKey
        this.handler = handler
        attached = true
    }

    /** 同步读数（选中项 / 可用集变化）：不换 token，只更新值。 */
    fun update(
        title: String,
        detail: String,
        available: Set<A>,
        currentKey: String,
        handler: (A) -> Unit,
    ) {
        this.title = title
        this.detail = detail
        this.available = available
        this.currentKey = currentKey
        this.handler = handler
    }

    fun detach(token: Any) {
        if (this.token !== token) return
        this.token = null
        handler = null
        attached = false
        available = emptySet()
        title = ""
        detail = ""
        currentKey = ""
    }

    /** 命令面板的唯一入口：命令里不必再判 attached / available，[has] 已经在过滤。 */
    fun run(action: A) {
        if (!has(action)) return
        handler?.invoke(action)
    }

    fun has(action: A): Boolean = attached && action in available
}

/**
 * 歌手页能做的动作（sonnet `artistCommands` 中**本端有宿主**的子集）。
 *
 * 「编辑歌手」「设置头像」「订阅」等需要写库 / 在线服务，本端没有对应能力，不在这里放假枚举。
 */
enum class ArtistAction(val id: String) {
    PLAY_TOP("artist-play-top"),
    SHUFFLE_PLAY("artist-shuffle-play"),
    ENQUEUE_TOP("artist-enqueue-top"),
    OPEN_ALL_SONGS("artist-open-all-songs"),
    TOGGLE_INFO("artist-toggle-info"),
}

/**
 * 播放页面板能做的动作（sonnet `panelCommands` 的子集）。
 *
 * 切页签的六条只在页签**可见**时才进 available：`NAVI` 未登录时不出现，
 * 这样命令面板不会给出「切到在线页」这种点了没反应的条目。
 */
enum class PanelAction(val id: String) {
    OPEN("panel-open"),
    CLOSE("panel-close"),
    TAB_COVER("panel-tab-cover"),
    TAB_LYRICS("panel-tab-lyrics"),
    TAB_NAVI("panel-tab-navi"),
    TAB_CONTROLS("panel-tab-controls"),
    TAB_QUEUE("panel-tab-queue"),
    TAB_ACCOUNT("panel-tab-account"),
    OPEN_CONSOLE("panel-open-console"),
    OPEN_SCRATCHPAD("panel-open-scratchpad"),
}

/**
 * 目录页能做的动作（sonnet `directoryCommands` 中本端有宿主的子集）。
 *
 * 去掉的四条：隐藏歌单 / 重扫导入根 / 移除导入根 / 恢复忽略目录——本端没有「隐藏歌单」
 * 与「导入根」这两类实体；「从曲库删除」也没有对应的删除管线（MediaStore 只读聚合）。
 * 剩下五条都是页面上真有的按钮：播放 / 入队 / 建成歌单 / 全选 / 清空。
 */
enum class DirectoryAction(val id: String) {
    PLAY_SELECTION("directory-play-selection"),
    ENQUEUE_SELECTION("directory-enqueue-selection"),
    CREATE_PLAYLIST("directory-create-playlist"),
    SELECT_ALL("directory-select-all"),
    CLEAR_SELECTION("directory-clear-selection"),
}

/** 速记簿能做的动作（sonnet `scratchpadCommands` 的子集；导出需要文件系统选择器，不在本端）。 */
enum class ScratchpadAction(val id: String) {
    CLOSE("scratchpad-close"),
    PREV_TRACK("scratchpad-prev-track"),
    NEXT_TRACK("scratchpad-next-track"),
    CLEAR_CURRENT("scratchpad-clear-current"),
}

/** 宿主挂在导航根上，歌手页 / 播放页在 `DisposableEffect` 里 attach。 */
val LocalArtistSurface = compositionLocalOf<PageSurfaceScope<ArtistAction>?> { null }
val LocalPanelSurface = compositionLocalOf<PageSurfaceScope<PanelAction>?> { null }
val LocalScratchpadSurface = compositionLocalOf<PageSurfaceScope<ScratchpadAction>?> { null }
val LocalDirectorySurface = compositionLocalOf<PageSurfaceScope<DirectoryAction>?> { null }
