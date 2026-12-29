package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同层数据更新与移除判定（major `bravaisDisplayUpdate.ts` / `bravaisRemoval.ts`）。 */
class BravaisDisplayRulesTest {

    private val wall = BravaisDisplayRules.WallSpec(planCount = 10, filterKey = "")

    @Test
    fun `same items mode and wall is a refresh`() {
        val update = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a", "b"),
            beforeMode = BravaisWallMode.INFINITE,
            beforeWall = wall,
            afterItemKeys = listOf("a", "b"),
            afterMode = BravaisWallMode.INFINITE,
            afterWall = wall.copy(),
        )
        assertEquals(BravaisDisplayRules.DataUpdate.Refresh, update)
    }

    @Test
    fun `changing mode or filter key is a filter`() {
        val modeChange = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a", "b"),
            beforeMode = BravaisWallMode.INFINITE,
            beforeWall = wall,
            afterItemKeys = listOf("a"),
            afterMode = BravaisWallMode.FINITE,
            afterWall = wall,
        )
        assertEquals(BravaisDisplayRules.DataUpdate.Filter, modeChange)

        val filterChange = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a"),
            beforeMode = BravaisWallMode.FINITE,
            beforeWall = wall.copy(filterKey = "x"),
            afterItemKeys = listOf("a"),
            afterMode = BravaisWallMode.FINITE,
            afterWall = wall.copy(filterKey = "xy"),
        )
        assertEquals(BravaisDisplayRules.DataUpdate.Filter, filterChange)
    }

    @Test
    fun `plain content update when items change without removal shape`() {
        val update = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a", "b"),
            beforeMode = BravaisWallMode.INFINITE,
            beforeWall = wall,
            afterItemKeys = listOf("a", "b", "c"),
            afterMode = BravaisWallMode.INFINITE,
            afterWall = wall,
        )
        assertEquals(BravaisDisplayRules.DataUpdate.Update, update)
    }

    @Test
    fun `same keys but changed plan count is not a refresh`() {
        val update = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a", "b"),
            beforeMode = BravaisWallMode.FINITE,
            beforeWall = BravaisDisplayRules.WallSpec(planCount = 10, filterKey = "q"),
            afterItemKeys = listOf("a", "b"),
            afterMode = BravaisWallMode.FINITE,
            afterWall = BravaisDisplayRules.WallSpec(planCount = 12, filterKey = "q"),
        )
        assertEquals(BravaisDisplayRules.DataUpdate.Update, update)
    }

    @Test
    fun `detect removal accepts up to four vanished keys with in-order survivors`() {
        assertEquals(setOf("b"), BravaisDisplayRules.detectRemovedEntries(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(setOf("a", "c"), BravaisDisplayRules.detectRemovedEntries(listOf("a", "b", "c"), listOf("b")))
        // 每日推荐「不喜欢」：删一条补一条不算移除。
        assertEquals(setOf("b"), BravaisDisplayRules.detectRemovedEntries(listOf("a", "b", "c"), listOf("a", "d", "c")))
        assertNull(BravaisDisplayRules.detectRemovedEntries(listOf("a", "b", "c"), listOf("a", "c", "d", "e")))
        // 相对顺序变了 → 不是移除。
        assertNull(BravaisDisplayRules.detectRemovedEntries(listOf("a", "b", "c"), listOf("c", "a")))
        // 消失 5 条超过上限。
        assertNull(
            BravaisDisplayRules.detectRemovedEntries(
                listOf("a", "b", "c", "d", "e", "f"),
                listOf("a"),
            ),
        )
        assertNull(BravaisDisplayRules.detectRemovedEntries(listOf("a", "b"), listOf("a", "b")))
        assertNull(BravaisDisplayRules.detectRemovedEntries(emptyList(), listOf("a")))
    }

    @Test
    fun `detect removal keeps the removed keys in before order`() {
        val removed = BravaisDisplayRules.detectRemovedEntries(listOf("z", "a", "m", "b"), listOf("a", "b"))
        assertEquals(listOf("z", "m"), removed?.toList())
    }

    @Test
    fun `home wall mode follows major resolveHomeWallMode`() {
        val browse = BravaisDisplayRules.HomeVisibility.BROWSE
        val manage = BravaisDisplayRules.HomeVisibility.MANAGE
        val hiddenOnly = BravaisDisplayRules.HomeVisibility.MANAGE_HIDDEN_ONLY

        // 浏览：默认无限；首页只用有限墙开着时有限；filterKey 就是 section。
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.INFINITE, "folders"),
            BravaisDisplayRules.resolveHomeWallMode("folders", browse, batch = false, query = ""),
        )
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.FINITE, "folders"),
            BravaisDisplayRules.resolveHomeWallMode("folders", browse, batch = false, query = "", finiteOnly = true),
        )
        // 管理隐藏：不是有限，filterKey 带 manage。
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.INFINITE, "folders|manage"),
            BravaisDisplayRules.resolveHomeWallMode("folders", manage, batch = false, query = ""),
        )
        // 过滤中：有限，身份带词（消失后回到 section）。
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.FINITE, "folders|browse|filter|abc"),
            BravaisDisplayRules.resolveHomeWallMode("folders", browse, batch = false, query = " abc "),
        )
        // 只看隐藏：有限，带词时接在后面。
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.FINITE, "folders|hidden-only"),
            BravaisDisplayRules.resolveHomeWallMode("folders", hiddenOnly, batch = false, query = ""),
        )
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.FINITE, "folders|hidden-only|abc"),
            BravaisDisplayRules.resolveHomeWallMode("folders", hiddenOnly, batch = false, query = "abc"),
        )
        // 批量：永远有限，身份带 batch 与词（不管隐藏视图）。
        assertEquals(
            BravaisDisplayRules.HomeWallSpec(BravaisWallMode.FINITE, "folders|batch|abc"),
            BravaisDisplayRules.resolveHomeWallMode("folders", manage, batch = true, query = "abc"),
        )
    }

    @Test
    fun `decide returns removal with the removed keys`() {
        val update = BravaisDisplayRules.decideDataUpdate(
            beforeItemKeys = listOf("a", "b", "c"),
            beforeMode = BravaisWallMode.FINITE,
            beforeWall = wall,
            afterItemKeys = listOf("a", "c"),
            afterMode = BravaisWallMode.FINITE,
            afterWall = wall,
        )
        assertTrue(update is BravaisDisplayRules.DataUpdate.Removal)
        assertEquals(setOf("b"), (update as BravaisDisplayRules.DataUpdate.Removal).removed)
    }
}
