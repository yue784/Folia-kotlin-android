package dev.folia.domain.ponder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PonderTest {

    @Test
    fun `seen 编解码往返`() {
        val seen = setOf("home-basics", "player-basics")
        val raw = PonderSeenCodec.serialize(seen)
        assertEquals(seen, PonderSeenCodec.parse(raw))
    }

    @Test
    fun `seen 读坏了当作没看过`() {
        assertTrue(PonderSeenCodec.parse(null).isEmpty())
        assertTrue(PonderSeenCodec.parse("").isEmpty())
        assertEquals(setOf("a"), PonderSeenCodec.parse(" a , , "))
    }

    @Test
    fun `seen 去重并忽略空 id`() {
        val base = setOf("a")
        assertNull(PonderSeenCodec.plus(base, "a"))
        assertNull(PonderSeenCodec.plus(base, " "))
        assertEquals(setOf("a", "b"), PonderSeenCodec.plus(base, "b"))
    }

    @Test
    fun `seen 超过上限时保留最近的`() {
        val seen = (1..128).map { "t$it" }.toSet()
        val next = PonderSeenCodec.plus(seen, "t129")
        assertNotNull(next)
        assertEquals(128, next!!.size)
        assertTrue("t129" in next)
        assertFalse("t1" in next)
    }

    @Test
    fun `提示门控三种策略`() {
        val seen = setOf("known")
        assertTrue(PonderHintGate.shouldHint(PonderHintVisibility.ALWAYS, seen, "known"))
        assertTrue(PonderHintGate.shouldHint(PonderHintVisibility.ALWAYS, seen, "new"))
        assertFalse(PonderHintGate.shouldHint(PonderHintVisibility.UNSEEN, seen, "known"))
        assertTrue(PonderHintGate.shouldHint(PonderHintVisibility.UNSEEN, seen, "new"))
        assertFalse(PonderHintGate.shouldHint(PonderHintVisibility.OFF, emptySet(), "new"))
    }

    @Test
    fun `提示可见性解析容错`() {
        assertEquals(PonderHintVisibility.ALWAYS, PonderHintVisibility.of("always"))
        assertEquals(PonderHintVisibility.OFF, PonderHintVisibility.of("OFF"))
        assertEquals(PonderHintVisibility.UNSEEN, PonderHintVisibility.of("nonsense"))
        assertEquals(PonderHintVisibility.UNSEEN, PonderHintVisibility.of(null))
    }

    @Test
    fun `内建教程 id 唯一且都有章节`() {
        val ids = PonderLibrary.targets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        PonderLibrary.targets.forEach { target ->
            assertTrue("${target.id} 没有章节", target.chapters.isNotEmpty())
            assertTrue("${target.id} 没有步骤", target.stepCount > 0)
            assertTrue("${target.id} 标题为空", target.title.isNotBlank())
            assertTrue("${target.id} 摘要为空", target.summary.isNotBlank())
            val chapterIds = target.chapters.map { it.id }
            assertEquals("${target.id} 章节 id 重复", chapterIds.size, chapterIds.toSet().size)
            target.chapters.forEach { chapter ->
                chapter.steps.forEach { step ->
                    assertTrue("${target.id}/${chapter.id} 有空白步骤", step.text.isNotBlank())
                }
            }
        }
    }

    @Test
    fun `内建教程的锚点属于已知锚点集合`() {
        val known = PonderAnchorIds::class.java.declaredFields
            .filter { it.type == String::class.java }
            .mapNotNull { field ->
                runCatching {
                    field.isAccessible = true
                    field.get(null) as? String
                }.getOrNull()
            }
            .toSet()
        val used = PonderLibrary.targets
            .flatMap { it.chapters }
            .flatMap { it.steps }
            .mapNotNull { it.anchorId }
            .toSet()
        assertTrue("未知锚点：${used - known}", known.containsAll(used))
    }

    @Test
    fun `按分类分组不出现空组`() {
        val groups = PonderLibrary.byCategory()
        assertTrue(groups.isNotEmpty())
        groups.forEach { (_, targets) -> assertTrue(targets.isNotEmpty()) }
        assertEquals(PonderLibrary.targets.size, groups.sumOf { it.second.size })
    }

    @Test
    fun `页面到教程的映射`() {
        assertEquals("home-basics", PonderLibrary.targetForPage("home"))
        assertEquals("player-basics", PonderLibrary.targetForPage("player"))
        assertEquals("settings-basics", PonderLibrary.targetForPage("settings"))
        assertEquals("explore-basics", PonderLibrary.targetForPage("explore"))
        assertNull(PonderLibrary.targetForPage("unknown"))
        assertNotNull(PonderLibrary.find("ponder-basics"))
    }
}
