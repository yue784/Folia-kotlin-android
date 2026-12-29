package dev.folia.domain.navigation

import dev.folia.domain.model.LibraryCollectionDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 契约 01 / 04 的导航栈纯规则自检：
 * push/back/noop 四情形、popTo 三态、面包屑折叠。逐条对照 sonnet `collectionNavigation.ts` /
 * `bravaisCrumbs.ts`。
 */
class CollectionNavigationTest {

    private fun local(id: String, type: String = "playlist", name: String = id) =
        LibraryCollectionDescriptor.Local(id = id, name = name, type = type, songIds = emptyList())

    private fun online(id: String, provider: String, type: String = "album", name: String = id) =
        LibraryCollectionDescriptor.Online(id = id, name = name, type = type, providerId = provider)

    // —— resolveCollectionPush ——

    @Test
    fun `空快照进入集合返回 Noop`() {
        assertTrue(resolveCollectionPush(null, local("a")) is CollectionPushDecision.Noop)
        val empty = CollectionNavigationSnapshot(CollectionOrigin.HOME, emptyList())
        assertTrue(resolveCollectionPush(empty, local("a")) is CollectionPushDecision.Noop)
    }

    @Test
    fun `目标等于栈顶返回 Noop`() {
        val snap = openRootCollection(CollectionOrigin.HOME, local("a"))
        assertTrue(resolveCollectionPush(snap, local("a")) is CollectionPushDecision.Noop)
    }

    @Test
    fun `目标等于倒数第二层折叠为 Back`() {
        val snap = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        val decision = resolveCollectionPush(snap, local("a"))
        assertTrue(decision is CollectionPushDecision.Back)
        assertEquals(listOf("a"), (decision as CollectionPushDecision.Back).to.stack.map { it.id })
    }

    @Test
    fun `新集合压栈为 Push`() {
        val snap = openRootCollection(CollectionOrigin.HOME, local("a"))
        val decision = resolveCollectionPush(snap, local("b"))
        assertTrue(decision is CollectionPushDecision.Push)
        assertEquals(listOf("a", "b"), (decision as CollectionPushDecision.Push).snapshot.stack.map { it.id })
    }

    @Test
    fun `不同 provider 的同 id 视为不同集合`() {
        val snap = openRootCollection(CollectionOrigin.HOME, online("1", "kugou"))
        // 同一 id、不同 provider：collectionKey 不同 → 压栈，而非 noop。
        assertTrue(resolveCollectionPush(snap, online("1", "netease")) is CollectionPushDecision.Push)
    }

    // —— resolveCollectionPopTo ——

    @Test
    fun `跳到第 0 层等于关闭`() {
        val snap = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        assertTrue(resolveCollectionPopTo(snap, 0) is PopToResult.Closed)
    }

    @Test
    fun `非法深度返回 Invalid`() {
        val snap = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        assertTrue(resolveCollectionPopTo(snap, 2) is PopToResult.Invalid) // depth == 栈深
        assertTrue(resolveCollectionPopTo(snap, -1) is PopToResult.Invalid) // 负数
        assertTrue(resolveCollectionPopTo(null, 0) is PopToResult.Invalid) // 无快照
    }

    @Test
    fun `跳到第 N 层保留 N 层`() {
        val snap = CollectionNavigationSnapshot(
            CollectionOrigin.HOME,
            listOf(local("a"), local("b"), local("c")),
        )
        val result = resolveCollectionPopTo(snap, 2)
        assertTrue(result is PopToResult.Next)
        assertEquals(listOf("a", "b"), (result as PopToResult.Next).snapshot.stack.map { it.id })
    }

    // —— projectNavigationTrail ——

    @Test
    fun `导航栈投影为面包屑层`() {
        val snap = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        assertEquals(listOf("a", "b"), projectNavigationTrail(snap).map { it.name })
        assertTrue(projectNavigationTrail(null).isEmpty())
    }

    // —— isSameCollectionPath / isSameCollectionVisit ——

    @Test
    fun `同路径判定与同根访问判定`() {
        val a = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        val b = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a"), local("b")))
        val c = CollectionNavigationSnapshot(CollectionOrigin.HOME, listOf(local("a")))

        assertTrue(isSameCollectionPath(a, b))
        assertFalse(isSameCollectionPath(a, c))
        // 同 origin、同根（a）→ 同一次浏览，与深度无关。
        assertTrue(isSameCollectionVisit(a, c))
        assertFalse(isSameCollectionVisit(null, c))
    }

    // —— buildBravaisCrumbs ——

    @Test
    fun `中间层折叠只留紧邻当前层`() {
        val trail = listOf(
            LibraryNavigationCrumb("a", "A", "album"),
            LibraryNavigationCrumb("b", "B", "album"),
            LibraryNavigationCrumb("c", "C", "album"),
        )
        val crumbs = buildBravaisCrumbs(
            BravaisCrumbsInput(
                rootLabel = "书库",
                depth = 3,
                trail = trail,
                layerKey = "c",
                currentLabel = "C",
            ),
        )
        // [root, more([A]), layer(B), current(C)]
        assertEquals(4, crumbs.size)
        assertTrue(crumbs[0] is BravaisCrumb.Root)
        assertTrue(crumbs[1] is BravaisCrumb.More)
        assertEquals(listOf("A"), (crumbs[1] as BravaisCrumb.More).hidden.map { it.label })
        assertEquals("B", (crumbs[2] as BravaisCrumb.Layer).label)
        assertTrue(crumbs[3] is BravaisCrumb.Current)
    }

    @Test
    fun `trail 与当前层不匹配时只画不可点的省略号`() {
        val crumbs = buildBravaisCrumbs(
            BravaisCrumbsInput(
                rootLabel = "书库",
                depth = 2,
                trail = null,
                layerKey = "x",
                currentLabel = "X",
            ),
        )
        // [root, more(empty), current]
        assertEquals(3, crumbs.size)
        assertTrue(crumbs[1] is BravaisCrumb.More)
        assertTrue((crumbs[1] as BravaisCrumb.More).hidden.isEmpty())
    }

    @Test
    fun `展开后不再折叠中间层`() {
        val trail = listOf(
            LibraryNavigationCrumb("a", "A", "album"),
            LibraryNavigationCrumb("b", "B", "album"),
            LibraryNavigationCrumb("c", "C", "album"),
        )
        val crumbs = buildBravaisCrumbs(
            BravaisCrumbsInput(
                rootLabel = "书库",
                depth = 3,
                trail = trail,
                layerKey = "c",
                currentLabel = "C",
                expanded = true,
            ),
        )
        // [root, layer(A), layer(B), current(C)]
        assertEquals(4, crumbs.size)
        assertEquals("A", (crumbs[1] as BravaisCrumb.Layer).label)
        assertEquals("B", (crumbs[2] as BravaisCrumb.Layer).label)
        assertTrue(crumbs[3] is BravaisCrumb.Current)
    }

    @Test
    fun `只有搜索与播放页打开集合算入场来源`() {
        assertTrue(CollectionOrigin.SEARCH.isEntranceSource)
        assertTrue(CollectionOrigin.PLAYER.isEntranceSource)
        assertFalse(CollectionOrigin.HOME.isEntranceSource)
        assertFalse(CollectionOrigin.DIRECTORY.isEntranceSource)
    }
}
