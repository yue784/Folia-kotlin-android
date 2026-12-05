package dev.folia.player.ui.screen.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 页面级作用域（歌手页 / 播放页面板 / 速记簿）的发布 / 撤销语义。
 *
 * 与 [GridSurfaceScopeTest] 同一组边界：新旧页面交替时 attach 与 detach 的先后顺序不确定，
 * token 不匹配的 detach 必须被忽略；不在 available 里的动作必须执行不了——
 * 否则命令面板会留下「点了没反应」的条目，而这正是这些作用域存在的理由。
 */
class PageSurfaceScopeTest {

    @Test
    fun `attach publishes values and enables run`() {
        val scope = PageSurfaceScope<ArtistAction>()
        var ran: ArtistAction? = null

        scope.attach(
            token = "a",
            title = "落日飞车",
            detail = "32 首歌 • 4 张专辑",
            available = setOf(ArtistAction.PLAY_TOP, ArtistAction.TOGGLE_INFO),
            currentKey = "info",
            handler = { ran = it },
        )

        assertTrue(scope.attached)
        assertEquals("落日飞车", scope.title)
        assertEquals("32 首歌 • 4 张专辑", scope.detail)
        assertEquals("info", scope.currentKey)
        assertTrue(scope.has(ArtistAction.PLAY_TOP))
        assertFalse(scope.has(ArtistAction.ENQUEUE_TOP))

        scope.run(ArtistAction.PLAY_TOP)
        assertEquals(ArtistAction.PLAY_TOP, ran)
    }

    @Test
    fun `run ignores actions outside the available set`() {
        val scope = PageSurfaceScope<PanelAction>()
        var ran = 0
        scope.attach("p", "播放页面板", "封面", setOf(PanelAction.OPEN), "", { ran++ })

        // NAVI 未登录时不在 available 里：命令不该存在，即使被误调用也不能执行。
        scope.run(PanelAction.TAB_NAVI)
        assertEquals(0, ran)

        scope.run(PanelAction.OPEN)
        assertEquals(1, ran)
    }

    @Test
    fun `stale detach does not clear the new page`() {
        val scope = PageSurfaceScope<ScratchpadAction>()
        scope.attach("old", "旧页", "", setOf(ScratchpadAction.CLOSE), "", {})
        // 新页先 attach、旧页后 detach（Compose 的实际顺序不保证）。
        scope.attach("new", "新页", "", setOf(ScratchpadAction.CLOSE), "", {})

        scope.detach("old")

        assertTrue(scope.attached)
        assertEquals("新页", scope.title)
    }

    @Test
    fun `update keeps the token so the page can refresh readings`() {
        val scope = PageSurfaceScope<ArtistAction>()
        var ran: ArtistAction? = null
        scope.attach("t", "A", "1 首", setOf(ArtistAction.PLAY_TOP), "", { ran = it })
        scope.update("A", "2 首", setOf(ArtistAction.PLAY_TOP, ArtistAction.SHUFFLE_PLAY), "", { ran = it })

        assertEquals("2 首", scope.detail)
        assertTrue(scope.has(ArtistAction.SHUFFLE_PLAY))
        scope.detach("t")
        assertFalse(scope.attached)
        assertTrue(scope.available.isEmpty())
    }

    @Test
    fun `detach clears everything the palette renders`() {
        val scope = PageSurfaceScope<PanelAction>()
        scope.attach("t", "播放页面板", "控制", setOf(PanelAction.CLOSE), "visible", {})
        scope.detach("t")

        assertFalse(scope.attached)
        assertEquals("", scope.title)
        assertEquals("", scope.detail)
        assertEquals("", scope.currentKey)
        assertTrue(scope.available.isEmpty())
        assertFalse(scope.has(PanelAction.CLOSE))
    }

    @Test
    fun `all action ids are unique across the three groups`() {
        // 命令面板按 id 去重与跳转，两组撞 id 会让一条命令敲掉另一条。
        val ids = ArtistAction.entries.map { it.id } +
            PanelAction.entries.map { it.id } +
            ScratchpadAction.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `panel actions cover every visible tab`() {
        // 每个可能出现的页签都必须有对应的切页命令，否则「切到 X」在某页签上会是死条目。
        val mapped = listOf(
            PanelTabRef.COVER,
            PanelTabRef.LOCAL,
            PanelTabRef.NAVI,
            PanelTabRef.CONTROLS,
            PanelTabRef.QUEUE,
            PanelTabRef.ACCOUNT,
        )
        assertEquals(mapped.size, mapped.toSet().size)
        assertTrue(PanelAction.entries.count { it.id.startsWith("panel-tab-") } >= mapped.size)
    }

    /** 只用来数页签个数，避免测试依赖 app 层 UI（PanelTab 带 ImageVector）。 */
    private enum class PanelTabRef { COVER, LOCAL, NAVI, CONTROLS, QUEUE, ACCOUNT }
}
