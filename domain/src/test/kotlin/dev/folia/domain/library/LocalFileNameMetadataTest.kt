package dev.folia.domain.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalFileNameMetadataTest {

    @Test
    fun `去掉扩展名后整串当标题`() {
        assertEquals(FileNameMetadata("晴天", null), LocalFileNameMetadata.parse("晴天.mp3"))
        assertEquals(FileNameMetadata("晴天", null), LocalFileNameMetadata.parse("晴天.FLAC"))
    }

    @Test
    fun `带空格的短横切成歌手与标题`() {
        assertEquals(
            FileNameMetadata(title = "晴天", artist = "周杰伦"),
            LocalFileNameMetadata.parse("周杰伦 - 晴天.flac"),
        )
    }

    @Test
    fun `去掉开头序号再切`() {
        assertEquals(
            FileNameMetadata(title = "晴天", artist = "周杰伦"),
            LocalFileNameMetadata.parse("01. 周杰伦 - 晴天.mp3"),
        )
        assertEquals(
            FileNameMetadata(title = "晴天", artist = "周杰伦"),
            LocalFileNameMetadata.parse("1-03 周杰伦 - 晴天.mp3"),
        )
        assertEquals(
            FileNameMetadata(title = "晴天", artist = "周杰伦"),
            LocalFileNameMetadata.parse("01 - 周杰伦 - 晴天.mp3"),
        )
    }

    @Test
    fun `没有空格短横时前半当标题后半当歌手`() {
        assertEquals(
            FileNameMetadata(title = "晴天", artist = "周杰伦"),
            LocalFileNameMetadata.parse("晴天-周杰伦.mp3"),
        )
    }

    @Test
    fun `结尾短横不算分隔符`() {
        assertEquals(
            FileNameMetadata(title = "晴天-", artist = null),
            LocalFileNameMetadata.parse("晴天-.mp3"),
        )
    }

    @Test
    fun `三段以上不按空格短横切`() {
        // 上游只在恰好两段时采用 " - " 规则，三段走最后一个短横的分支。
        val parsed = LocalFileNameMetadata.parse("A - B - C.mp3")
        assertEquals("A - B", parsed.title)
        assertEquals("C", parsed.artist)
    }

    @Test
    fun `不含扩展名也照常解析`() {
        val parsed = LocalFileNameMetadata.parse("周杰伦 - 晴天")
        assertEquals("晴天", parsed.title)
        assertEquals("周杰伦", parsed.artist)
    }

    @Test
    fun `无歌手时 artist 为 null`() {
        assertNull(LocalFileNameMetadata.parse("demo track.wav").artist)
    }
}
