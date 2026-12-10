package dev.folia.data.online.lx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 音源脚本的静态处理。
 *
 * 这一层决定「导入」这一步是否可信：不是音源脚本要当场说清楚，而不是等运行超时后
 * 给用户一句「加载失败」——那时他只会以为是网络问题。
 */
class LxSourceParserTest {

    private val goodScript = """
        /**
         * @name 示例音源
         * @version 1.2.0
         * @author 某位作者
         * @homepage https://example.com/lx
         * @description 酷我 / 酷狗 的免费直链
         */
        const { EVENT_NAMES, request, on, send } = globalThis.lx
        on(EVENT_NAMES.request, ({ action, info }) => {
          if (action !== 'musicUrl') return Promise.reject(new Error('no'))
          return request('https://example.com/api', {}).then(res => res.body.url)
        })
        send(EVENT_NAMES.inited, { sources: { kw: { name: '示例', actions: ['musicUrl'] } } })
    """.trimIndent()

    @Test
    fun `头部注释里的元信息会被抽出来`() {
        val source = LxSourceParser.header(goodScript)
        assertEquals("示例音源", source.name)
        assertEquals("1.2.0", source.version)
        assertEquals("某位作者", source.author)
        assertEquals("https://example.com/lx", source.homepage)
        assertEquals("酷我 / 酷狗 的免费直链", source.description)
    }

    @Test
    fun `没有注释就叫未命名音源`() {
        val source = LxSourceParser.header("globalThis.lx.on('request', () => {})")
        assertEquals("未命名音源", source.name)
        assertEquals("", source.version)
    }

    @Test
    fun `网页与过短内容在导入时就被挡住`() {
        runCatching { LxSourceParser.validate("<html><body>404</body></html>") }
            .onSuccess { fail("网页不该被当成脚本") }
            .onFailure { assertTrue(it.message.orEmpty().contains("网页")) }

        runCatching { LxSourceParser.validate("var a = 1") }
            .onSuccess { fail("过短内容不该通过") }
            .onFailure { assertTrue(it.message.orEmpty().contains("过短")) }
    }

    @Test
    fun `没有音源特征的内容会被拒绝`() {
        val text = "这是一段很长的文字，长度足够，但里面没有任何脚本该有的东西，".repeat(3)
        runCatching { LxSourceParser.validate(text) }
            .onSuccess { fail("该拒绝") }
            .onFailure { assertTrue(it.message.orEmpty().contains("特征")) }
    }

    @Test
    fun `正常的音源脚本能通过校验`() {
        LxSourceParser.validate(goodScript)
    }

    @Test
    fun `JSON 包装的脚本会剥出 script 字段`() {
        val wrapped = """{"name":"x","script":"globalThis.lx.send('inited', {})"}"""
        assertEquals("globalThis.lx.send('inited', {})", LxSourceParser.normalize(wrapped))
    }

    @Test
    fun `纯 JS 原样返回`() {
        assertEquals(goodScript, LxSourceParser.normalize(goodScript))
    }

    @Test
    fun `落盘往返保留启用状态、平台与错误`() {
        val original = LxSourceParser.header(goodScript).copy(
            enabled = false,
            sourceUrl = "https://example.com/lx.js",
            importedAt = 1234L,
            platforms = listOf("kw", "kg"),
            lastError = "接口 401",
        )
        val decoded = LxSourceParser.decode(LxSourceParser.encode(listOf(original))).single()
        assertEquals(original, decoded)
        assertFalse(decoded.enabled)
        assertEquals(listOf("kw", "kg"), decoded.platforms)
    }

    @Test
    fun `坏存档当作没有音源`() {
        assertTrue(LxSourceParser.decode("not json").isEmpty())
        assertTrue(LxSourceParser.decode(null).isEmpty())
    }
}
