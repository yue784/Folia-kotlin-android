package dev.folia.player.state.collection

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.folia.domain.model.BravaisPendingOrigin
import dev.folia.domain.model.BravaisShiftKind
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.recordBravaisPushOrigin
import dev.folia.domain.model.resolveBravaisShiftKind
import dev.folia.domain.model.takeBravaisPushOrigin
import dev.folia.domain.navigation.CollectionNavigationSnapshot
import dev.folia.domain.navigation.CollectionOrigin
import dev.folia.domain.navigation.CollectionPushDecision
import dev.folia.domain.navigation.LibraryNavigationCrumb
import dev.folia.domain.navigation.PopToResult
import dev.folia.domain.navigation.isEntranceSource
import dev.folia.domain.navigation.openRootCollection
import dev.folia.domain.navigation.projectNavigationTrail
import dev.folia.domain.navigation.resolveCollectionPopTo
import dev.folia.domain.navigation.resolveCollectionPush

/**
 * 集合导航栈的 Compose 状态持有者。
 *
 * 全部**规则**都在 domain 的 `CollectionNavigation.kt`（与 sonnet `collectionNavigation.ts` 逐行对齐），
 * 这里只做三件事：持有可变快照、把规则结果写回、暴露给界面读。**不在此处写任何判定逻辑**，
 * 否则规则会出现两份，迟早分叉（这正是契约 01 §6 要求的结构）。
 *
 * 与 sonnet 的差异（有意为之，非缩水）：
 * - sonnet 在 Web 上还有第二套弹栈来源（浏览器 popstate）。安卓没有浏览器历史，
 *   栈只有「应用内返回」一条路，所以 [push] 的 `Back` 分支在这里**直接写回**弹栈后的快照；
 *   在 sonnet 里该分支不写 store、由导航层走 `history.back()`，两边最终状态一致。
 *
 * 一个栈装三种集合（专辑 / 歌手 / 歌单…），渲染层按 `descriptor.type` 分派到对应 surface，
 * 与 sonnet `GridViewOverlayHost.tsx:141-142` 的 `transitionSurface` 判定同一套逻辑。
 */
@Stable
class CollectionNavController(
    initial: CollectionNavigationSnapshot? = null,
    /**
     * 每次快照变化后的回写钩子：宿主用它把快照交给 `rememberSaveable` 持久化
     * （[dev.folia.player.state.collection.CollectionNavSaver]），从而在旋转/进程回收后还原栈。
     */
    private val onChange: ((CollectionNavigationSnapshot?) -> Unit)? = null,
) {

    private var state: CollectionNavigationSnapshot? by mutableStateOf(initial)

    /**
     * 这一层根集合是否需要首次挂载时整墙入场（major `enter`：从搜索页 / 播放页打开集合）。
     * 只放在内存里：旋转 / 进程重建后不重播入场；[consumeEntrance] 后清掉，切后台回来也不重播。
     */
    var entrancePending: Boolean by mutableStateOf(false)
        private set

    fun consumeEntrance() {
        entrancePending = false
    }

    /**
     * 待用的起点磁贴（major `pendingOrigin`）：墙上点磁贴 / 聚焦卡链接已经由 Stage 记下；
     * 没经过墙的打开（命令面板）则由宿主在压栈前用当前焦点 slot 补一个。
     */
    var pendingOrigin: BravaisPendingOrigin? by mutableStateOf(null)
        private set

    /** 最近一次换层的种类（major `resolveShiftKind`：push / back / replace / enter / exit）。 */
    var lastShiftKind: BravaisShiftKind? by mutableStateOf(null)
        private set

    /** 压栈之前记起点：已有这一层的起点就不动；否则用焦点 slot（对齐 `recordPushOrigin`）。 */
    fun notePushOrigin(fromLayerKey: String?, focusedSlotKey: String?) {
        pendingOrigin = recordBravaisPushOrigin(pendingOrigin, fromLayerKey, focusedSlotKey)
    }

    /** 取走起点：只有记下时那一层与换层前一致才有效（对齐 `takeBravaisPendingOrigin`）。 */
    fun takePushOrigin(fromLayerKey: String?): BravaisPendingOrigin? {
        val taken = takeBravaisPushOrigin(pendingOrigin, fromLayerKey)
        pendingOrigin = null
        return taken
    }

    /** 切 suite 时丢掉还没用掉的起点与 shift（对齐 `resetBravaisTransitions`）。 */
    fun resetTransitions() {
        pendingOrigin = null
        lastShiftKind = null
    }

    private fun updateShift(from: CollectionNavigationSnapshot?, to: CollectionNavigationSnapshot?) {
        lastShiftKind = resolveBravaisShiftKind(
            fromDepth = from?.depth ?: 0,
            toDepth = to?.depth ?: 0,
            fromOrigin = from?.origin,
            toOrigin = to?.origin,
        )
    }

    var snapshot: CollectionNavigationSnapshot?
        get() = state
        private set(value) {
            state = value
            onChange?.invoke(value)
        }

    /** 当前正在看的集合（栈顶）。首页时为 null。 */
    val top: LibraryCollectionDescriptor? get() = snapshot?.top

    /** 当前深度（层数）。0 = 没打开任何集合。 */
    val depth: Int get() = snapshot?.depth ?: 0

    /** 面包屑（自底向上，逐层一项，可重复）。 */
    val crumbs: List<LibraryNavigationCrumb> get() = projectNavigationTrail(snapshot)

    /**
     * 打开根集合（首页卡片 / 搜索结果 / 播放页面板都走这里）：栈重置为只有它一层。
     * 对齐 `useCollectionNavigationStore.ts:34-38` `openRoot`。
     */
    fun openRoot(
        collection: LibraryCollectionDescriptor,
        origin: CollectionOrigin,
    ): CollectionNavigationSnapshot {
        val previous = snapshot
        val next = openRootCollection(origin, collection)
        entrancePending = origin.isEntranceSource
        pendingOrigin = null
        updateShift(previous, next)
        snapshot = next
        return next
    }

    /**
     * 进入一个集合（专辑里的歌手链接、歌手页里的专辑链接……）。
     * 判定完全交给 domain；这里只按结果落地：
     * - [CollectionPushDecision.Noop]：什么都不做；
     * - [CollectionPushDecision.Back]：折叠紧邻往返 = 一次返回；
     * - [CollectionPushDecision.Push]：压一层。
     */
    fun push(collection: LibraryCollectionDescriptor): CollectionPushDecision {
        val previous = snapshot
        val decision = resolveCollectionPush(previous, collection)
        when (decision) {
            is CollectionPushDecision.Push -> {
                entrancePending = false
                updateShift(previous, decision.snapshot)
                snapshot = decision.snapshot
            }
            is CollectionPushDecision.Back -> {
                entrancePending = false
                updateShift(previous, decision.to)
                snapshot = decision.to
            }
            CollectionPushDecision.Noop -> Unit
        }
        return decision
    }

    /**
     * 返回上一层。已经是最后一层时清空并返回 false（调用方据此退出集合页面）。
     */
    fun back(): Boolean {
        entrancePending = false
        val current = snapshot ?: return false
        if (current.stack.size <= 1) {
            updateShift(current, null)
            pendingOrigin = null
            snapshot = null
            return false
        }
        val next = current.copy(stack = current.stack.dropLast(1))
        updateShift(current, next)
        snapshot = next
        return true
    }

    /**
     * 面包屑跳层：保留 [depth] 层（0 = 整个关掉）。
     * 对齐 `resolveCollectionPopTo` 三态：Invalid 不动、Closed 清空、Next 截断。
     */
    fun popTo(depth: Int): PopToResult {
        entrancePending = false
        val result = resolveCollectionPopTo(snapshot, depth)
        when (result) {
            is PopToResult.Next -> {
                updateShift(snapshot, result.snapshot)
                snapshot = result.snapshot
            }
            PopToResult.Closed -> {
                updateShift(snapshot, null)
                pendingOrigin = null
                snapshot = null
            }
            PopToResult.Invalid -> Unit
        }
        return result
    }

    /** 整个关掉（回首页 / 回搜索 / 回播放页）。 */
    fun clear() {
        entrancePending = false
        updateShift(snapshot, null)
        pendingOrigin = null
        snapshot = null
    }

    /** 覆盖快照（跨进程恢复用，不做任何判定）。对齐 `restore`。 */
    fun restore(value: CollectionNavigationSnapshot?) {
        entrancePending = false
        snapshot = value
    }
}
