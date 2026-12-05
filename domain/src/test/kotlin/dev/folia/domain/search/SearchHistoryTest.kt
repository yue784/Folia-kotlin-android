package dev.folia.domain.search

import org.junit.Assert.assertEquals
import org.junit.Test

/** 对齐 sonnet `utils/searchHistory.ts` 的规则：置顶、去重、淘汰、长度与空白处理。 */
class SearchHistoryTest {

    @Test
    fun `新词置顶并保留最近顺序`() {
        var history = emptyList<String>()
        history = SearchHistory.withQuery(history, "晴天")
        history = SearchHistory.withQuery(history, "七里香")
        assertEquals(listOf("七里香", "晴天"), history)
    }

    @Test
    fun `重复词提到最前而不是出现两次`() {
        var history = listOf("A", "B", "C")
        history = SearchHistory.withQuery(history, "b")
        assertEquals(listOf("b", "A", "C"), history)
    }

    @Test
    fun `超过上限从尾部淘汰`() {
        var history = emptyList<String>()
        repeat(SearchHistory.LIMIT + 3) { history = SearchHistory.withQuery(history, "q$it") }
        assertEquals(SearchHistory.LIMIT, history.size)
        assertEquals("q${SearchHistory.LIMIT + 2}", history.first())
        assertEquals("q3", history.last())
    }

    @Test
    fun `空白归一化后视为同一个词`() {
        var history = listOf("周杰伦 晴天")
        history = SearchHistory.withQuery(history, "  周杰伦   晴天 ")
        assertEquals(listOf("周杰伦 晴天"), history)
    }

    @Test
    fun `空词与超长词不记`() {
        val history = listOf("A")
        assertEquals(history, SearchHistory.withQuery(history, "   "))
        assertEquals(history, SearchHistory.withQuery(history, "x".repeat(SearchHistory.MAX_QUERY_LENGTH + 1)))
    }

    @Test
    fun `删除不分大小写`() {
        assertEquals(listOf("A", "C"), SearchHistory.withoutQuery(listOf("A", "b", "C"), "B"))
    }

    @Test
    fun `解码容错`() {
        assertEquals(emptyList<String>(), SearchHistory.decode(null))
        assertEquals(emptyList<String>(), SearchHistory.decode("  "))
        assertEquals(listOf("a", "b"), SearchHistory.decode("a\nb\n\na"))
    }

    @Test
    fun `编码解码往返`() {
        val history = listOf("晴天", "七里香", "夜曲")
        assertEquals(history, SearchHistory.decode(SearchHistory.encode(history)))
    }
}
