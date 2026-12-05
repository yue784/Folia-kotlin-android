package dev.folia.player.ui.screen.command

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection

/**
 * 集合页真的能执行的动作（sonnet `types/gridCommandSurface.ts` 的 `GridSurfaceActionId` 子集）。
 *
 * 只列**本端有宿主**的：本地集合的排序四档、信息面板开合、整集合随机播放。
 * 其余（重扫目录、导出 m3u8、编辑实体、设置封面、编辑模式、在线重载 / 订阅、曲目侧栏、
 * 收进速记簿）本端没有对应能力，逐条登记在契约 11 §1.4，不在这里放假枚举。
 */
enum class GridAction(val id: String) {
    SORT_FILE_NAME("sort-file-name"),
    SORT_MODIFIED_DATE("sort-modified-date"),
    SORT_ALBUM_TRACK("sort-album-track"),
    TOGGLE_SORT_DIRECTION("sort-toggle-direction"),
    TOGGLE_INFO_PANEL("toggle-info-panel"),
    SHUFFLE_PLAY("shuffle-play-filtered"),
}

/**
 * 集合页向命令面板发布的作用域（sonnet `useGridSurfaceRegistration` 的 Android 等价）。
 *
 * 为什么是"发布"而不是把状态提到导航层：排序、信息面板、集合曲目都是**这一屏的本地状态**，
 * 提到上层会让每次拖网格都重算整个 AppNav。这里反过来——页面把「我能做什么、当前是什么值」
 * 写进一个宿主对象，命令面板只读它。页面走了就撤：命令随之消失，不会留下点了没反应的条目。
 *
 * 读写分离：状态字段全是 `mutableStateOf`（读的地方会自动重组），[run] 走普通字段，
 * 执行时才取最新 handler，避免每帧生成的新 lambda 触发无谓重组。
 */
@Stable
class GridSurfaceScope {

    /** 是否真有集合页在屏上。命令面板据此整组出现 / 消失。 */
    var attached by mutableStateOf(false)
        private set

    /** 集合名（命令 detail 用，让用户确认这些命令作用在哪一层）。 */
    var collectionName by mutableStateOf("")
        private set

    var trackCount by mutableIntStateOf(0)
        private set

    var available by mutableStateOf<Set<GridAction>>(emptySet())
        private set

    var sortField by mutableStateOf(LocalSortField.FILE_NAME)
        private set

    var sortDirection by mutableStateOf(SortDirection.ASC)
        private set

    var infoPanelOpen by mutableStateOf(false)
        private set

    /** 当前页面的身份，防止「新页 attach、旧页 detach」的乱序把作用域清掉。 */
    private var token: Any? = null
    private var handler: ((GridAction) -> Unit)? = null

    fun attach(
        token: Any,
        collectionName: String,
        trackCount: Int,
        available: Set<GridAction>,
        sortField: LocalSortField,
        sortDirection: SortDirection,
        infoPanelOpen: Boolean,
        handler: (GridAction) -> Unit,
    ) {
        this.token = token
        this.handler = handler
        this.collectionName = collectionName
        this.trackCount = trackCount
        this.available = available
        this.sortField = sortField
        this.sortDirection = sortDirection
        this.infoPanelOpen = infoPanelOpen
        attached = true
    }

    /** 同步值（排序 / 面板开关变化）：不换 token，只更新读数。 */
    fun update(
        trackCount: Int,
        available: Set<GridAction>,
        sortField: LocalSortField,
        sortDirection: SortDirection,
        infoPanelOpen: Boolean,
        handler: (GridAction) -> Unit,
    ) {
        this.trackCount = trackCount
        this.available = available
        this.sortField = sortField
        this.sortDirection = sortDirection
        this.infoPanelOpen = infoPanelOpen
        this.handler = handler
    }

    fun detach(token: Any) {
        if (this.token !== token) return
        this.token = null
        handler = null
        attached = false
        available = emptySet()
    }

    fun run(action: GridAction) {
        handler?.invoke(action)
    }
}

/**
 * 宿主挂在导航根上（与 [dev.folia.player.ui.feature.morph.LocalMorphFlight] 同一个位置），
 * 集合页在 [androidx.compose.runtime.DisposableEffect] 里 attach，命令面板读它。
 */
val LocalGridSurface = compositionLocalOf<GridSurfaceScope?> { null }
