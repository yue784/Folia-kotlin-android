package dev.folia.domain.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 点一首 → 置首 + 打乱。
 *
 * 重点是「点的那项必须在队首」——这条一旦破了，用户会以为点击没生效或者点错了，
 * 而这在界面上一闪而过，很难复述清楚，所以用测试钉住。
 */
class QueueOrderTest {

    private val items = listOf("a", "b", "c", "d", "e")

    @Test
    fun `点中的那项固定在第一`() {
        for (index in items.indices) {
            val queue = QueueOrder.pickFirst(items, index, Random(1))
            assertEquals(items[index], queue.first())
        }
    }

    @Test
    fun `打乱后不丢项也不重复`() {
        val queue = QueueOrder.pickFirst(items, 2, Random(7))
        assertEquals(items.size, queue.size)
        assertEquals(items.sorted(), queue.sorted())
    }

    @Test
    fun `其余项的顺序确实被打乱`() {
        // 固定种子把「原顺序原样返回」这种退化情况钉出来：把 shuffled 写成 sorted
        // 或干脆不动列表，都会让这条失败。
        val queue = QueueOrder.pickFirst(items, 0, Random(3))
        assertNotEquals(items, queue)
    }

    @Test
    fun `单项集合原样返回`() {
        assertEquals(listOf("only"), QueueOrder.pickFirst(listOf("only"), 0))
    }

    @Test
    fun `空集合返回空队列`() {
        assertTrue(QueueOrder.pickFirst(emptyList<String>(), 0).isEmpty())
    }

    @Test
    fun `越界索引夹回合法范围，不会崩`() {
        assertEquals(items.first(), QueueOrder.pickFirst(items, -3, Random(1)).first())
        assertEquals(items.last(), QueueOrder.pickFirst(items, 99, Random(1)).first())
    }

    @Test
    fun `同一随机种子得到同一顺序`() {
        val a = QueueOrder.pickFirst(items, 1, Random(42))
        val b = QueueOrder.pickFirst(items, 1, Random(42))
        assertEquals(a, b)
    }

    @Test
    fun `对任意类型都成立，不只是在线歌`() {
        // 歌单页传的是本地 Track：这里用 Int 证明实现没有偷偷依赖具体类型。
        val numbers = listOf(10, 20, 30, 40)
        val queue = QueueOrder.pickFirst(numbers, 2, Random(5))
        assertEquals(30, queue.first())
        assertEquals(numbers.sorted(), queue.sorted())
    }

    @Test
    fun `不改原列表`() {
        val original = items.toList()
        QueueOrder.pickFirst(items, 1, Random(9))
        assertEquals(original, items)
    }
}
