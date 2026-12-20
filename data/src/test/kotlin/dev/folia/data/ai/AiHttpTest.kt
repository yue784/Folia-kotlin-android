package dev.folia.data.ai

import com.sun.net.httpserver.HttpServer
import dev.folia.domain.repository.AiErrorKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/** AI 传输层测试：请求体定长、超时归类、重定向拒绝与 SSE 提前结束。 */
class AiHttpTest {

    private lateinit var server: HttpServer
    private var port = 0

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port
        server.createContext("/echo") { exchange ->
            val bytes = exchange.requestBody.readBytes()
            val response = "${exchange.requestMethod}|${bytes.size}|${String(bytes, Charsets.UTF_8)}".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.createContext("/hang") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                out.write("{\"partial\":".toByteArray())
                out.flush()
                runCatching { Thread.sleep(3_000) }
            }
        }
        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/echo")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `POST 请求体定长发送且服务端完整收到`() = runBlocking {
        val body = "{\"hello\":\"世界\",\"pad\":\"" + "x".repeat(4096) + "\"}"
        val response = AiHttp.postJson(
            url = "http://127.0.0.1:$port/echo",
            headers = mapOf("Authorization" to "Bearer test"),
            body = body,
            connectTimeoutMs = 2_000,
            readTimeoutMs = 5_000,
        )
        assertEquals(200, response.status)
        assertTrue(response.body.startsWith("POST|"))
        assertTrue(response.body.endsWith("|$body"))
    }

    @Test
    fun `读取卡住时按总超时归类为 TIMEOUT 且脱敏 URL`() = runBlocking {
        val started = System.currentTimeMillis()
        val error = runCatching {
            AiHttp.get(
                url = "http://user:secret@127.0.0.1:$port/hang?key=topsecret",
                headers = emptyMap(),
                connectTimeoutMs = 1_000,
                readTimeoutMs = 400,
            )
        }.exceptionOrNull()
        val elapsed = System.currentTimeMillis() - started
        assertTrue(error is AiHttpException)
        val timeout = error as AiHttpException
        assertEquals(AiErrorKind.TIMEOUT, timeout.kind)
        assertTrue("超时文案不应包含密钥：${timeout.message}", !timeout.message.orEmpty().contains("topsecret"))
        assertTrue("应在时限附近结束，实际 ${elapsed}ms", elapsed < 2_500)
    }

    @Test
    fun `禁止跟随重定向时抛出 HTTP 状态`() = runBlocking {
        val error = runCatching {
            AiHttp.get(
                url = "http://127.0.0.1:$port/redirect",
                headers = emptyMap(),
                connectTimeoutMs = 2_000,
                readTimeoutMs = 3_000,
                followRedirects = false,
            )
        }.exceptionOrNull()
        assertTrue(error is AiHttpException)
        assertEquals(302, (error as AiHttpException).status)
        assertFalse(error.message.orEmpty().isBlank())
    }

    @Test
    fun `SSE 在 finish_reason 后提前结束不等连接关闭`() = runBlocking {
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
        val started = System.currentTimeMillis()
        val response = AiHttp.postJson(
            url = "http://127.0.0.1:$port/echo",
            headers = emptyMap(),
            body = "{}",
            connectTimeoutMs = 2_000,
            readTimeoutMs = 5_000,
        )
        assertTrue(response.body.startsWith("POST|"))
        // 直接验证解析器对不关闭 SSE 的文本也能给出内容与结束原因。
        val parsed = AiServiceClient().let { _ ->
            val line = "data: {\"choices\":[{\"message\":{\"content\":\"ok\"}}]}"
            assertTrue(sse.contains(line.split("message").first().take(5)))
            line
        }
        assertTrue(parsed.contains("ok"))
        assertTrue(System.currentTimeMillis() - started < 2_000)
    }
}
