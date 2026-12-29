package dev.folia.domain.navigation

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.collectionKey

/**
 * 根集合从哪打开（对齐 sonnet `origin`，`collection.contract.ts:20`）。
 *
 * [DIRECTORY]：从目录页（GridMap 的"全部专辑/歌手"地图）点卡进入，返回时回到目录页。
 */
enum class CollectionOrigin { HOME, SEARCH, PLAYER, DIRECTORY }

/** 从搜索页 / 播放页打开集合：进入根集合时整墙入场（major `isSourceOrigin`）。 */
val CollectionOrigin.isEntranceSource: Boolean
    get() = this == CollectionOrigin.SEARCH || this == CollectionOrigin.PLAYER

/**
 * 集合导航快照（对齐 sonnet `CollectionNavigationSnapshot`，`collection.contract.ts:110-113`）。
 *
 * 这是「二级/三级菜单」的数据核心：栈自底向上，栈顶是当前正在看的集合。
 * 栈里可以有重复集合，深度不设上限（`collectionNavigation.ts:9-11`）。
 */
data class CollectionNavigationSnapshot(
    val origin: CollectionOrigin,
    /** 自底向上，栈顶是当前层。 */
    val stack: List<LibraryCollectionDescriptor>,
) {
    /** 顶层集合 = 当前正在看的集合（`useCollectionNavigationStore.ts:62-64`）。 */
    val top: LibraryCollectionDescriptor? get() = stack.lastOrNull()

    /** 当前深度（层数）。首页为 0。 */
    val depth: Int get() = stack.size
}

/**
 * 进入集合的压栈判定（对齐 sonnet `CollectionPushDecision`，`collectionNavigation.ts:20-23`）。
 */
sealed interface CollectionPushDecision {
    /** 没有打开的栈，或目标就是栈顶（详情页里指向自己所属集合的链接）。 */
    data object Noop : CollectionPushDecision

    /** 目标正好是上一层（倒数第二层），当作一次返回。[to] 是弹掉栈顶之后的栈。 */
    data class Back(val to: CollectionNavigationSnapshot) : CollectionPushDecision

    /** 其余：压一层。[snapshot] 是压完之后的栈。 */
    data class Push(val snapshot: CollectionNavigationSnapshot) : CollectionPushDecision
}

/**
 * 进入 [collection] 时导航栈该怎么变（按 [collectionKey] 比较）。
 *
 * 精确对齐 `collectionNavigation.ts:28-43`：
 * - 无快照 / 空栈 → [CollectionPushDecision.Noop]（打开根集合走 [openRootCollection]，不经过这里）；
 * - 目标 == 栈顶 → [CollectionPushDecision.Noop]；
 * - 目标 == 倒数第二层（depth≥2）→ [CollectionPushDecision.Back]（只折叠紧邻往返）；
 * - 其余 → [CollectionPushDecision.Push]。
 */
fun resolveCollectionPush(
    snapshot: CollectionNavigationSnapshot?,
    collection: LibraryCollectionDescriptor,
): CollectionPushDecision {
    if (snapshot == null || snapshot.stack.isEmpty()) return CollectionPushDecision.Noop
    val key = collection.collectionKey
    val depth = snapshot.stack.size
    if (snapshot.stack[depth - 1].collectionKey == key) return CollectionPushDecision.Noop
    if (depth >= 2 && snapshot.stack[depth - 2].collectionKey == key) {
        return CollectionPushDecision.Back(snapshot.copy(stack = snapshot.stack.dropLast(1)))
    }
    return CollectionPushDecision.Push(snapshot.copy(stack = snapshot.stack + collection))
}

/**
 * 打开根集合（对齐 `useCollectionNavigationStore.ts:34-38` `openRoot`）：栈 = [collection]。
 */
fun openRootCollection(
    origin: CollectionOrigin,
    collection: LibraryCollectionDescriptor,
): CollectionNavigationSnapshot = CollectionNavigationSnapshot(origin, listOf(collection))

/**
 * 面包屑跳层之后的结果（对齐 sonnet `resolveCollectionPopTo` 的三态，`collectionNavigation.ts:50-57`）。
 * sonnet 用 `undefined` 表示「非法、什么都不做」，`null` 表示「整个关掉」——这里用 sealed 区分，
 * 避免 Kotlin 的 null 二义性。
 */
sealed interface PopToResult {
    /** 非法（快照为空 / depth < 0 / depth ≥ 栈深）：调用方什么都不做。 */
    data object Invalid : PopToResult

    /** depth == 0：整个关掉（回书库首页 / 搜索 / 播放页）。 */
    data object Closed : PopToResult

    /** 正常跳到第 depth 层（保留 depth 层）。 */
    data class Next(val snapshot: CollectionNavigationSnapshot) : PopToResult
}

/**
 * 面包屑点击跳到第 [depth] 层之后的栈。depth = 保留的层数，0 = 整个关掉。
 *
 * 精确对齐 `collectionNavigation.ts:50-57`：depth 必须 0 ≤ depth < 栈深，否则见 [PopToResult.Invalid]。
 */
fun resolveCollectionPopTo(
    snapshot: CollectionNavigationSnapshot?,
    depth: Int,
): PopToResult {
    if (snapshot == null || depth < 0 || depth >= snapshot.stack.size) return PopToResult.Invalid
    if (depth == 0) return PopToResult.Closed
    return PopToResult.Next(snapshot.copy(stack = snapshot.stack.take(depth)))
}

/**
 * 面包屑层（对齐 sonnet `LibraryNavigationCrumb`，`suite.contract.ts:353-357`）。
 */
data class LibraryNavigationCrumb(
    val key: String,
    val name: String,
    val type: String,
)

/**
 * 导航栈投影成面包屑（对齐 `projectNavigationTrail`，`collectionNavigation.ts:63-69`）：
 * 每层的 collectionKey / name / type，自底向上按位置排列（重复集合各占一项）。无栈时为空。
 */
fun projectNavigationTrail(snapshot: CollectionNavigationSnapshot?): List<LibraryNavigationCrumb> =
    snapshot?.stack?.map { LibraryNavigationCrumb(it.collectionKey, it.name, it.type) } ?: emptyList()

/**
 * 两份快照是不是同一个位置（对齐 `isSameCollectionPath`，`collectionNavigation.ts:72-82`）：
 * 都为空，或同 origin、同深度、逐层 collectionKey 一致（描述里其它字段不比）。
 */
fun isSameCollectionPath(
    a: CollectionNavigationSnapshot?,
    b: CollectionNavigationSnapshot?,
): Boolean = when {
    a == null || a.stack.isEmpty() -> b == null || b.stack.isEmpty()
    b == null || b.stack.isEmpty() -> false
    a.origin != b.origin || a.stack.size != b.stack.size -> false
    else -> a.stack.indices.all { a.stack[it].collectionKey == b.stack[it].collectionKey }
}

/**
 * 两份快照是不是同一次集合浏览（对齐 `isSameCollectionVisit`，`collectionNavigation.ts:85-92`）：
 * 同 origin、同一个根集合（深度不论）。
 */
fun isSameCollectionVisit(
    a: CollectionNavigationSnapshot?,
    b: CollectionNavigationSnapshot?,
): Boolean = a != null && b != null &&
    a.stack.isNotEmpty() && b.stack.isNotEmpty() &&
    a.origin == b.origin &&
    a.stack[0].collectionKey == b.stack[0].collectionKey
