package dev.folia.data.online

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * QQ 简介归一（上游 `normalizeQqDescription`）：
 * 旧接口把简介塞成 HTML 片段，直接展示会看到字面的 `<br>` 与 `&nbsp;`。
 */
class QqDescriptionTest {

    @Test
    fun `br tags and crlf become newlines and nbsp becomes space`() {
        val raw = "第一行<br>第二行<br />第三行\r\n第四行&nbsp;结尾"
        assertEquals("第一行\n第二行\n第三行\n第四行 结尾", normalizeQqDescription(raw))
    }

    @Test
    fun `named and numeric entities decode once`() {
        assertEquals("a & b < c > d \"e\" 'f'", normalizeQqDescription("a &amp; b &lt; c &gt; d &quot;e&quot; &apos;f&apos;"))
        assertEquals("A B &", normalizeQqDescription("&#65;&#x20;&#66;&#x20;&amp;"))
        // 只解一轮：&amp;lt; 还原成 &lt; 而不再变成 <
        assertEquals("&lt;", normalizeQqDescription("&amp;lt;"))
    }

    @Test
    fun `invalid code points are left alone`() {
        assertEquals("&#0; &#xD800; &#x110000;", normalizeQqDescription("&#0; &#xD800; &#x110000;"))
    }

    @Test
    fun `multiple blank lines collapse and surrounding whitespace trims`() {
        val raw = "\n\n第一段\n \n\t\n第二段\n\n\n&nbsp;\n第三段\n\n"
        assertEquals("第一段\n\n第二段\n\n第三段", normalizeQqDescription(raw))
    }

    @Test
    fun `null and blank input become empty string`() {
        assertEquals("", normalizeQqDescription(null))
        assertEquals("", normalizeQqDescription("   \n  "))
    }
}
