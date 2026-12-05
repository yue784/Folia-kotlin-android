package dev.folia.domain.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchMergeTest {

    @Test
    fun `不同桶轮流穿插`() {
        val merged = SearchMerge.interleave(
            listOf(listOf("l1", "l2", "l3"), listOf("o1", "o2")),
            keyOf = { it },
        )
        assertEquals(listOf("l1", "o1", "l2", "o2", "l3"), merged)
    }

    @Test
    fun `同名同艺人只留先到的`() {
        val merged = SearchMerge.interleave(
            listOf(listOf("晴天|周杰伦"), listOf(" 晴天 | 周杰伦 ", "夜曲|周杰伦")),
            keyOf = { it.split("|").let { p -> SearchMerge.songKey(p[0], p[1]) } },
        )
        assertEquals(listOf("晴天|周杰伦", "夜曲|周杰伦"), merged)
    }

    @Test
    fun `空桶不产生空洞`() {
        val merged = SearchMerge.interleave(
            listOf(emptyList(), listOf("a", "b"), listOf("c")),
            keyOf = { it },
        )
        assertEquals(listOf("a", "c", "b"), merged)
    }

    @Test
    fun `全空返回空`() {
        assertEquals(emptyList<String>(), SearchMerge.interleave(emptyList<List<String>>(), keyOf = { it }))
    }
}
