package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 便签标签的纯规则：规范化、全局顺序、歌单顺序、移除后回收空标签、按标签取最早曲目。 */
class ScratchpadTagsTest {

    @Test
    fun `标签写法去掉井号与多余空白并保留大小写`() {
        assertEquals("Rock", ScratchpadTags.normalizeName("  #Rock  "))
        assertEquals("深夜 爵士", ScratchpadTags.normalizeName("＃ 深夜   爵士"))
        assertNull(ScratchpadTags.normalizeName(" #  "))
        assertNull(ScratchpadTags.normalizeName("   "))
        assertEquals("rock", ScratchpadTags.keyOf(ScratchpadTags.normalizeName("#ROCK")!!))
    }

    @Test
    fun `标签名按码点截断而不拆代理对`() {
        val long = "a".repeat(ScratchpadTags.MAX_TAG_LENGTH + 5)
        assertEquals(ScratchpadTags.MAX_TAG_LENGTH, ScratchpadTags.normalizeName(long)!!.length)
        val emoji = "😀".repeat(ScratchpadTags.MAX_TAG_LENGTH + 3)
        val cut = ScratchpadTags.normalizeName(emoji)!!
        assertEquals(ScratchpadTags.MAX_TAG_LENGTH, cut.codePointCount(0, cut.length))
    }

    @Test
    fun `一首歌多标签与全局创建顺序`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "#Rock")
        state = ScratchpadTags.addTag(state, "b", "Jazz")
        state = ScratchpadTags.addTag(state, "a", "jazz")
        assertEquals(listOf("Rock", "Jazz"), state.order.map { it.name })
        assertEquals(listOf("Rock", "Jazz"), state.tagsOf("a").map { it.name })
        // 同一标签下按「打上标签的先后」：b 先加 Jazz，随后 a 也加 Jazz，所以是 b → a。
        assertEquals(listOf("b", "a"), ScratchpadTags.tracksWithTag(state, "#jazz"))
    }

    @Test
    fun `重复标签与空曲目不会重复计入且不变时返回原对象`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "Rock")
        val same = ScratchpadTags.addTag(state, "a", "ROCK")
        assertSame(state, same)
        assertSame(state, ScratchpadTags.addTag(state, "a", "  "))
        assertSame(state, ScratchpadTags.addTag(state, "", "Jazz"))
        assertEquals(1, state.tracksByTag.getValue("rock").size)
    }

    @Test
    fun `移除最后一首后标签从全局表与曲目表一起回收`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "Rock")
        state = ScratchpadTags.addTag(state, "b", "Rock")
        state = ScratchpadTags.addTag(state, "a", "Jazz")
        state = ScratchpadTags.removeTag(state, "a", "rock")
        assertEquals(listOf("b"), state.tracksByTag.getValue("rock"))
        assertEquals(listOf("Rock", "Jazz"), state.order.map { it.name })
        state = ScratchpadTags.removeTag(state, "b", "Rock")
        assertEquals(listOf("Jazz"), state.order.map { it.name })
        assertTrue("rock" !in state.tracksByTag)
        assertTrue(state.tagsOf("a").none { it.key == "rock" })
    }

    @Test
    fun `按标签取最早打上的曲目并跳过已不存在的曲目`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "old", "Road")
        state = ScratchpadTags.addTag(state, "mid", "Road")
        state = ScratchpadTags.addTag(state, "new", "Road")
        assertEquals("old", ScratchpadTags.earliestTrackOf(state, "#road"))
        assertEquals("mid", ScratchpadTags.earliestTrackOf(state, "road", available = setOf("mid", "new")))
        assertNull(ScratchpadTags.earliestTrackOf(state, "road", available = setOf("gone")))
    }

    @Test
    fun `标签分组按全局顺序并跳过没有可用曲目的标签`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "Rock")
        state = ScratchpadTags.addTag(state, "b", "Jazz")
        state = ScratchpadTags.addTag(state, "c", "Rock")
        val groups = ScratchpadTags.tagGroups(state, available = setOf("b", "c"))
        assertEquals(listOf("Rock", "Jazz"), groups.map { it.tag.name })
        assertEquals(listOf("c"), groups.first().trackIds)
        assertEquals(listOf("b"), groups.last().trackIds)
        assertTrue(ScratchpadTags.tagGroups(state, available = setOf("none")).isEmpty())
    }

    @Test
    fun `一首歌的标签数量有上限`() {
        var state = ScratchpadTagState()
        repeat(ScratchpadTags.MAX_TAGS_PER_TRACK + 5) { index ->
            state = ScratchpadTags.addTag(state, "a", "tag$index")
        }
        assertEquals(ScratchpadTags.MAX_TAGS_PER_TRACK, state.tagsOf("a").size)
        assertEquals(ScratchpadTags.MAX_TAGS_PER_TRACK, state.order.size)
    }

    @Test
    fun `改名同 key 只更新写法，撞名则合并到已有标签`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "Rock")
        state = ScratchpadTags.addTag(state, "b", "Jazz")
        state = ScratchpadTags.addTag(state, "c", "Rock")
        val cased = ScratchpadTags.renameTag(state, "rock", "ROCK")
        assertEquals("ROCK", cased.order.first().name)
        assertEquals(listOf("a", "c"), ScratchpadTags.tracksWithTag(cased, "rock"))

        val merged = ScratchpadTags.renameTag(cased, "jazz", "rock")
        assertEquals(listOf("ROCK"), merged.order.map { it.name })
        assertEquals(listOf("a", "c", "b"), ScratchpadTags.tracksWithTag(merged, "rock"))
    }

    @Test
    fun `删除标签只清标签不删评论，挪动只改顺序`() {
        var state = ScratchpadTagState()
        state = ScratchpadTags.addTag(state, "a", "One")
        state = ScratchpadTags.addTag(state, "b", "Two")
        state = ScratchpadTags.addTag(state, "c", "Three")
        state = ScratchpadTags.moveTag(state, "three", -1)
        assertEquals(listOf("One", "Three", "Two"), state.order.map { it.name })
        assertEquals(state, ScratchpadTags.moveTag(state, "one", -1))
        state = ScratchpadTags.deleteTag(state, "three")
        assertEquals(listOf("One", "Two"), state.order.map { it.name })
        assertEquals(emptyList<String>(), ScratchpadTags.tracksWithTag(state, "three"))
        assertTrue(state.tagsOf("c").isEmpty())
    }
}
