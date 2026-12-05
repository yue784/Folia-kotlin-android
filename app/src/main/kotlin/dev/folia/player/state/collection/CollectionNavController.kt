package dev.folia.player.state.collection

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.navigation.CollectionNavigationSnapshot
import dev.folia.domain.navigation.CollectionOrigin
import dev.folia.domain.navigation.CollectionPushDecision
import dev.folia.domain.navigation.LibraryNavigationCrumb
import dev.folia.domain.navigation.PopToResult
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
        val next = openRootCollection(origin, collection)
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
        val decision = resolveCollectionPush(snapshot, collection)
        when (decision) {
            is CollectionPushDecision.Push -> snapshot = decision.snapshot
            is CollectionPushDecision.Back -> snapshot = decision.to
            CollectionPushDecision.Noop -> Unit
        }
        return decision
    }

    /**
     * 返回上一层。已经是最后一层时清空并返回 false（调用方据此退出集合页面）。
     */
    fun back(): Boolean {
        val current = snapshot ?: return false
        if (current.stack.size <= 1) {
            snapshot = null
            return false
        }
        snapshot = current.copy(stack = current.stack.dropLast(1))
        return true
    }

    /**
     * 面包屑跳层：保留 [depth] 层（0 = 整个关掉）。
     * 对齐 `resolveCollectionPopTo` 三态：Invalid 不动、Closed 清空、Next 截断。
     */
    fun popTo(depth: Int): PopToResult {
        val result = resolveCollectionPopTo(snapshot, depth)
        when (result) {
            is PopToResult.Next -> snapshot = result.snapshot
            PopToResult.Closed -> snapshot = null
            PopToResult.Invalid -> Unit
        }
        return result
    }

    /** 整个关掉（回首页 / 回搜索 / 回播放页）。 */
    fun clear() {
        snapshot = null
    }

    /** 覆盖快照（跨进程恢复用，不做任何判定）。对齐 `restore`。 */
    fun restore(value: CollectionNavigationSnapshot?) {
        snapshot = value
    }
}
