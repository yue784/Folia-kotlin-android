package dev.folia.player.ui.settings.help

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贡献者名单与出题顺序（上游 `contributors.mjs` / `contributorPuzzle.ts`）：
 * 名单必须随包可用（离线不请求 GitHub API），出题顺序必须是名单下标的一个排列。
 */
class ProjectContributorsTest {

    @Test
    fun `embedded roster is populated and well formed`() {
        assertTrue("名单不应为空", PROJECT_CONTRIBUTORS.isNotEmpty())
        PROJECT_CONTRIBUTORS.forEach { person ->
            assertTrue("贡献者姓名不应为空", person.name.isNotBlank())
            person.avatar?.let { assertTrue("头像必须是 http(s)", it.startsWith("https://") || it.startsWith("http://")) }
            person.url?.let { assertTrue("主页必须是 http(s)", it.startsWith("https://") || it.startsWith("http://")) }
        }
        // 名单按上游 CONTRIBUTORS.md 顺序，第一条是仓库作者。
        assertEquals("chthollyphile", PROJECT_CONTRIBUTORS.first().login)
    }

    @Test
    fun `contributor order is a permutation of all indices`() {
        val count = PROJECT_CONTRIBUTORS.size
        repeat(20) { seed ->
            val order = makeContributorOrder(count, Random(seed))
            assertEquals(count, order.size)
            assertEquals((0 until count).toSet(), order.toSet())
        }
    }

    @Test
    fun `contributor order handles empty and single person`() {
        assertTrue(makeContributorOrder(0).isEmpty())
        assertEquals(listOf(0), makeContributorOrder(1, Random(1)))
    }

    @Test
    fun `contributor order actually shuffles`() {
        val count = PROJECT_CONTRIBUTORS.size
        val order = makeContributorOrder(count, Random(2024))
        assertFalse(order == (0 until count).toList())
    }
}
