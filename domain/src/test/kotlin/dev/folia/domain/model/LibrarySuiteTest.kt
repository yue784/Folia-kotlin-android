package dev.folia.domain.model

import dev.folia.domain.library.SwitchLibrarySuite
import dev.folia.domain.repository.LibrarySuiteRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 11 号 §2：「默认 suite / 初始选择 / 生效 suite」三个量不能混。 */
class LibrarySuiteTest {

    @Test
    fun `resolveId 对不可用 suite 回退默认`() {
        // available 只含 GRID 时 BRAVAIS 就是「本构建没有的 suite」（等价于 sonnet 的构建期裁剪）。
        val index = LibrarySuiteIndex(
            available = listOf(LibrarySuiteId.GRID),
            defaultSuite = LibrarySuiteId.GRID,
        )
        assertEquals(LibrarySuiteId.GRID, index.resolveId(LibrarySuiteId.BRAVAIS))
        assertEquals(LibrarySuiteId.GRID, index.resolveId(LibrarySuiteId.GRID))
        assertFalse(index.has(LibrarySuiteId.BRAVAIS))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `默认 suite 必须在可用集合内`() {
        LibrarySuiteIndex(
            available = listOf(LibrarySuiteId.BRAVAIS),
            defaultSuite = LibrarySuiteId.GRID,
        )
    }

    @Test
    fun `激活判断只认 id`() {
        assertTrue(isGridActive(LibrarySuiteId.GRID))
        assertFalse(isGridActive(LibrarySuiteId.BRAVAIS))
        assertTrue(isBravaisActive(LibrarySuiteId.BRAVAIS))
        assertFalse(isBravaisActive(LibrarySuiteId.GRID))
    }
}

class SwitchLibrarySuiteTest {

    private class FakeRepository(initial: LibrarySuiteId) : LibrarySuiteRepository {
        private val state = MutableStateFlow(initial)
        val writes = mutableListOf<LibrarySuiteId>()

        override val selection: Flow<LibrarySuiteId> = state

        override suspend fun select(id: LibrarySuiteId) {
            writes += id
            state.value = id
        }
    }

    private fun index() = LibrarySuiteIndex(
        available = listOf(LibrarySuiteId.GRID, LibrarySuiteId.BRAVAIS),
        defaultSuite = LibrarySuiteId.GRID,
    )

    @Test
    fun `切到当前生效的 suite 不写入`() = runTest {
        val repo = FakeRepository(LibrarySuiteId.BRAVAIS)
        var flushed = 0
        val switcher = SwitchLibrarySuite(index(), repo, flushSession = { flushed++ })

        switcher.switch(LibrarySessionKeys.HOME, LibrarySuiteId.BRAVAIS)

        assertTrue(repo.writes.isEmpty())
        assertEquals(0, flushed)
    }

    @Test
    fun `切换先 flush 再写选择`() = runTest {
        val repo = FakeRepository(LibrarySuiteId.GRID)
        val events = mutableListOf<String>()
        val switcher = SwitchLibrarySuite(
            index = index(),
            repository = repo,
            flushSession = { key -> events += "flush:$key" },
            resetTransitions = listOf({ events += "reset" }),
        )

        switcher.switch(LibrarySessionKeys.HOME, LibrarySuiteId.BRAVAIS)

        assertEquals(listOf("flush:home", "reset"), events)
        assertEquals(LibrarySuiteId.BRAVAIS, repo.writes.single())
    }

    @Test
    fun `不可用的目标什么都不做`() = runTest {
        val repo = FakeRepository(LibrarySuiteId.GRID)
        // 这个 index 里 BRAVAIS 不可用（构建期裁剪场景）。
        val switcher = SwitchLibrarySuite(
            index = LibrarySuiteIndex(
                available = listOf(LibrarySuiteId.GRID),
                defaultSuite = LibrarySuiteId.GRID,
            ),
            repository = repo,
        )

        switcher.switch(LibrarySessionKeys.HOME, LibrarySuiteId.BRAVAIS)

        assertTrue(repo.writes.isEmpty())
    }

    @Test
    fun `存的是本构建没有的 suite 时按生效值比较`() = runTest {
        // 存储里留着 BRAVAIS，但本构建可用集只有 GRID → 生效的是 GRID → 切 GRID 不算一次切换。
        val repo = FakeRepository(LibrarySuiteId.BRAVAIS)
        val switcher = SwitchLibrarySuite(
            index = LibrarySuiteIndex(
                available = listOf(LibrarySuiteId.GRID),
                defaultSuite = LibrarySuiteId.GRID,
            ),
            repository = repo,
        )

        switcher.switch(LibrarySessionKeys.HOME, LibrarySuiteId.GRID)

        assertTrue(repo.writes.isEmpty())
    }
}
