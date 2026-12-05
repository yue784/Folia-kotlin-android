package dev.folia.player.ui.screen.command

import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 集合作用域的发布 / 撤销语义。
 *
 * 重点不是"能存值"，而是**新旧页面交替时不会互相踩**：push 下一层时，新页 attach 与旧页
 * detach 的先后顺序由 Compose 决定，token 不匹配的 detach 必须被忽略，否则集合页在屏上、
 * 命令却整组消失。
 */
class GridSurfaceScopeTest {

    private fun attach(
        scope: GridSurfaceScope,
        token: Any,
        name: String = "专辑",
        field: LocalSortField = LocalSortField.FILE_NAME,
        direction: SortDirection = SortDirection.ASC,
        actions: Set<GridAction> = setOf(GridAction.SORT_FILE_NAME, GridAction.TOGGLE_INFO_PANEL),
        onRun: (GridAction) -> Unit = {},
    ) = scope.attach(
        token = token,
        collectionName = name,
        trackCount = 7,
        available = actions,
        sortField = field,
        sortDirection = direction,
        infoPanelOpen = false,
        handler = onRun,
    )

    @Test
    fun `attach publishes the current values`() {
        val scope = GridSurfaceScope()
        attach(scope, Any(), name = "全部歌曲", field = LocalSortField.ALBUM_TRACK, direction = SortDirection.DESC)

        assertTrue(scope.attached)
        assertEquals("全部歌曲", scope.collectionName)
        assertEquals(7, scope.trackCount)
        assertEquals(LocalSortField.ALBUM_TRACK, scope.sortField)
        assertEquals(SortDirection.DESC, scope.sortDirection)
        assertTrue(GridAction.SORT_FILE_NAME in scope.available)
    }

    @Test
    fun `run forwards to the latest attached handler`() {
        val scope = GridSurfaceScope()
        val seen = mutableListOf<GridAction>()
        attach(scope, Any(), onRun = { seen += it })

        scope.run(GridAction.TOGGLE_INFO_PANEL)
        assertEquals(listOf(GridAction.TOGGLE_INFO_PANEL), seen)
    }

    @Test
    fun `a stale detach does not clear the page that replaced it`() {
        val scope = GridSurfaceScope()
        val oldPage = Any()
        val newPage = Any()
        attach(scope, oldPage, name = "歌手")
        attach(scope, newPage, name = "专辑")

        // Compose 可能先组合新页、后释放旧页。
        scope.detach(oldPage)

        assertTrue(scope.attached)
        assertEquals("专辑", scope.collectionName)
        assertTrue(GridAction.SORT_FILE_NAME in scope.available)
    }

    @Test
    fun `detaching the current page retires every command`() {
        val scope = GridSurfaceScope()
        val page = Any()
        attach(scope, page)

        scope.detach(page)

        assertFalse(scope.attached)
        assertTrue(scope.available.isEmpty())
    }

    @Test
    fun `update keeps attached and swaps only the readings`() {
        val scope = GridSurfaceScope()
        val page = Any()
        attach(scope, page)

        scope.update(
            trackCount = 3,
            available = setOf(GridAction.SHUFFLE_PLAY),
            sortField = LocalSortField.MODIFIED,
            sortDirection = SortDirection.DESC,
            infoPanelOpen = true,
            handler = {},
        )

        assertTrue(scope.attached)
        assertEquals(3, scope.trackCount)
        assertEquals(setOf(GridAction.SHUFFLE_PLAY), scope.available)
        assertEquals(LocalSortField.MODIFIED, scope.sortField)
        assertTrue(scope.infoPanelOpen)
    }
}
