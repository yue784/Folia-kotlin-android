package dev.folia.data.ai

import com.sun.net.httpserver.HttpServer
import dev.folia.domain.ai.AiConnectionConfig
import dev.folia.domain.ai.AiProtocol
import dev.folia.domain.model.DualTheme
import dev.folia.domain.repository.AiErrorKind
import dev.folia.domain.repository.AiThemeOutcome
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** 用本机 HttpServer 验证统一 AI 客户端的协议请求、尝试阶梯与结果解析（不打真实外网）。 */
class AiServiceClientTest {

    private lateinit var server: HttpServer
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()
    private val headers = CopyOnWriteArrayList<Map<String, String>>()
    @Volatile
    private var responder: (path: String, body: String, callIndex: Int) -> Pair<Int, String> = { _, _, _ ->
        500 to "{}"
    }
    /** 非空时 `/.../hang` 路径会回一段不关闭的 SSE，用来验证客户端在 finish_reason 后提前结束。 */
    @Volatile
    private var hangingSse: String? = null
    private var callIndex = 0

    @Before
    fun setUp() {
        AiServiceClient.resetLearnedForTest()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            val path = exchange.requestURI.path
            requests += path to body
            headers += exchange.requestHeaders.entries.associate { (k, v) -> k.lowercase() to v.joinToString(",") }
            val hanging = hangingSse
            if (hanging != null && path.endsWith("/hang")) {
                exchange.responseHeaders.add("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.use { out ->
                    out.write(hanging.toByteArray(Charsets.UTF_8))
                    out.flush()
                    runCatching { Thread.sleep(4_000) }
                }
                return@createContext
            }
            val index = callIndex++
            val (status, response) = responder(path, body, index)
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private val baseUrl: String get() = "http://127.0.0.1:${server.address.port}/v1"

    private fun themeJson(lightName: String = "晨雾", darkName: String = "夜航"): String = """
        {
          "light": {"name":"$lightName","description":"清晨的雾里有汽水味","backgroundColor":"#fff","primaryColor":"#111111","accentColor":"#ff8800","secondaryColor":"#555555","wordColors":[{"word":"梦","color":"#ff0000"}],"lyricsIcons":["Star"]},
          "dark": {"name":"$darkName","description":"夜色里的航行与星","backgroundColor":"#000","primaryColor":"#eeeeee","accentColor":"#88ccff","secondaryColor":"#999999","wordColors":[{"word":"梦","color":"#ff0000"}],"lyricsIcons":["Star"]}
        }
    """.trimIndent()

    private fun openAiResponse(content: String, finishReason: String = "stop", reasoningTokens: Int = 0): String =
        JSONObject().apply {
            put("model", "test-model")
            put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().apply {
                        put("finish_reason", finishReason)
                        put("message", JSONObject().put("role", "assistant").put("content", content))
                    },
                ),
            )
            put(
                "usage",
                JSONObject().apply {
                    put("completion_tokens", 50)
                    put("completion_tokens_details", JSONObject().put("reasoning_tokens", reasoningTokens))
                },
            )
        }.toString()

    private fun customConfig(url: String = baseUrl, model: String = "test-model", stream: Boolean = false) =
        AiConnectionConfig(
            provider = "openai",
            presetId = "custom",
            adapterId = "custom",
            protocol = AiProtocol.OPENAI,
            apiUrl = url,
            apiKey = "sk-test",
            model = model,
            temperature = 0.7,
            stream = stream,
        )

    @Test
    fun `OpenAI 兼容主题生成发送 user 消息并解析双主题`() = runBlocking {
        responder = { _, _, _ -> 200 to openAiResponse(themeJson()) }
        val result = AiServiceClient().generateTheme(customConfig(), "一段歌词", isPureMusic = false, songTitle = "歌名")
        assertTrue(result is AiThemeOutcome.Success)
        val success = result as AiThemeOutcome.Success
        assertEquals("晨雾", success.dualTheme.light.name)
        assertEquals("#ffffff", success.dualTheme.light.backgroundColor)
        assertEquals("Custom (OpenAI compatible)", success.dualTheme.light.provider)

        val (path, body) = requests.single()
        assertEquals("/v1/chat/completions", path)
        val json = JSONObject(body)
        assertEquals("test-model", json.getString("model"))
        assertEquals("Bearer sk-test", headers.single()["authorization"])
        val messages = json.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertTrue(messages.getJSONObject(1).getString("content").contains("一段歌词"))
        assertEquals("json_object", json.getJSONObject("response_format").getString("type"))
        assertTrue(json.has("max_tokens"))
        assertEquals(0.7, json.getDouble("temperature"), 0.0001)
        assertFalse(json.has("stream"))
    }

    @Test
    fun `OpenAI 按参数名拒绝 reasoning_effort 时降级到下一阶`() = runBlocking {
        responder = { _, _, index ->
            if (index == 0) {
                400 to """{"error":{"message":"Unsupported parameter: 'reasoning_effort' is not supported with this model.","param":"reasoning_effort","type":"invalid_request_error"}}"""
            } else {
                200 to openAiResponse(themeJson())
            }
        }
        val config = customConfig().copy(
            presetId = "openai",
            adapterId = "openai",
            apiUrl = "http://127.0.0.1:${server.address.port}/v1",
            apiKey = "k",
            model = "gpt-5-unknown",
            temperature = null,
        )
        val result = AiServiceClient().generateTheme(config, "歌词", false, null)
        assertTrue(result.toString(), result is AiThemeOutcome.Success)
        assertEquals(2, requests.size)
        val first = JSONObject(requests[0].second)
        assertEquals("low", first.getString("reasoning_effort"))
        assertTrue(first.has("max_completion_tokens"))
        assertTrue(first.has("response_format"))
        assertEquals("json_schema", first.getJSONObject("response_format").getString("type"))
        val second = JSONObject(requests[1].second)
        assertFalse(second.has("reasoning_effort"))
        // 记住可用形态：第二次请求直接命中第二阶
        val again = AiServiceClient().generateTheme(config, "歌词", false, null)
        assertTrue(again is AiThemeOutcome.Success)
        assertEquals(3, requests.size)
        assertFalse(JSONObject(requests[2].second).has("reasoning_effort"))
    }

    @Test
    fun `OpenAI 不支持 response_format 时自动重试去掉它`() = runBlocking {
        responder = { _, body, _ ->
            if (JSONObject(body).has("response_format")) {
                400 to """{"error":{"message":"Unsupported parameter: response_format","param":"response_format"}}"""
            } else {
                200 to openAiResponse(themeJson())
            }
        }
        val result = AiServiceClient().generateTheme(customConfig(), "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Success)
        assertEquals(2, requests.size)
        assertTrue(JSONObject(requests[0].second).has("response_format"))
        assertFalse(JSONObject(requests[1].second).has("response_format"))
    }

    @Test
    fun `认证错误不降级直接失败`() = runBlocking {
        responder = { _, _, _ -> 401 to """{"error":{"message":"Incorrect API key provided"}}""" }
        val result = AiServiceClient().generateTheme(customConfig(), "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Failure)
        val failure = result as AiThemeOutcome.Failure
        assertEquals(AiErrorKind.AUTH, failure.kind)
        assertTrue(failure.message.contains("401"))
        assertEquals(1, requests.size)
    }

    @Test
    fun `Gemini 原生接口发送 systemInstruction 与 responseSchema`() = runBlocking {
        responder = { _, _, _ ->
            val root = JSONObject().apply {
                put("modelVersion", "gemini-3-flash-preview")
                put(
                    "candidates",
                    org.json.JSONArray().put(
                        JSONObject().apply {
                            put("finishReason", "STOP")
                            put(
                                "content",
                                JSONObject().put(
                                    "parts",
                                    org.json.JSONArray().put(JSONObject().put("text", themeJson())),
                                ),
                            )
                        },
                    ),
                )
            }
            200 to root.toString()
        }
        val config = AiConnectionConfig(
            provider = "gemini",
            presetId = "gemini",
            adapterId = "gemini",
            protocol = AiProtocol.GEMINI,
            apiUrl = "http://127.0.0.1:${server.address.port}/v1beta",
            apiKey = "gem-key",
            model = "gemini-3-flash-preview",
        )
        val result = AiServiceClient().generateTheme(config, "歌词内容", false, "标题")
        assertTrue(result is AiThemeOutcome.Success)
        val success = result as AiThemeOutcome.Success
        assertEquals("Google Gemini", success.dualTheme.dark.provider)
        val (path, body) = requests.single()
        assertEquals("/v1beta/models/gemini-3-flash-preview:generateContent", path)
        assertEquals("gem-key", headers.single()["x-goog-api-key"])
        val json = JSONObject(body)
        assertTrue(json.has("systemInstruction"))
        val configJson = json.getJSONObject("generationConfig")
        assertEquals("application/json", configJson.getString("responseMimeType"))
        assertEquals("OBJECT", configJson.getJSONObject("responseSchema").getString("type"))
        assertEquals("low", configJson.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertTrue(configJson.has("maxOutputTokens"))
    }

    @Test
    fun `Anthropic 原生接口带版本头与 output_config format`() = runBlocking {
        responder = { _, _, _ ->
            val root = JSONObject().apply {
                put("model", "claude-haiku-5-5")
                put("stop_reason", "end_turn")
                put(
                    "content",
                    org.json.JSONArray().put(JSONObject().put("type", "text").put("text", themeJson())),
                )
            }
            200 to root.toString()
        }
        val config = AiConnectionConfig(
            provider = "openai",
            presetId = "anthropic",
            adapterId = "anthropic",
            protocol = AiProtocol.ANTHROPIC,
            apiUrl = "http://127.0.0.1:${server.address.port}/v1",
            apiKey = "ant-key",
            model = "claude-sonnet-5-5",
        )
        val result = AiServiceClient().generateTheme(config, "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Success)
        val (path, body) = requests.single()
        assertEquals("/v1/messages", path)
        assertEquals("ant-key", headers.single()["x-api-key"])
        assertEquals("2023-06-01", headers.single()["anthropic-version"])
        val json = JSONObject(body)
        assertEquals("claude-sonnet-5-5", json.getString("model"))
        assertTrue(json.has("max_tokens"))
        assertEquals("json_schema", json.getJSONObject("output_config").getJSONObject("format").getString("type"))
        assertFalse(json.has("response_format"))
    }

    @Test
    fun `连接测试诊断把预算耗在思考上的空响应`() = runBlocking {
        responder = { _, _, _ -> 200 to openAiResponse("", finishReason = "length", reasoningTokens = 400) }
        // 上游语义：连接本身通了，只是没有文本 → ok=true + emptyReason，由 UI 当成"成功但有提示"。
        val result = AiServiceClient().testConnection(customConfig())
        assertTrue(result.ok)
        assertEquals("reasoning", result.emptyReason)
        assertTrue(result.text.isNullOrEmpty())
    }

    @Test
    fun `模型发现解析并过滤非聊天模型`() = runBlocking {
        responder = { path, _, _ ->
            assertEquals("/v1/models", path)
            val data = org.json.JSONArray().apply {
                put(JSONObject().put("id", "gpt-5.6-luna"))
                put(JSONObject().put("id", "text-embedding-3-small"))
                put(JSONObject().put("id", "gpt-5-pro"))
                put(JSONObject().put("id", "gpt-4.1-mini"))
            }
            200 to JSONObject().put("data", data).toString()
        }
        // custom 适配器按上游不按型号过滤（只要服务端返回就全部列出）。
        val custom = AiServiceClient().listModels(customConfig())
        assertTrue(custom.ok)
        assertEquals(4, custom.models.orEmpty().size)

        val openAiConfig = customConfig().copy(
            presetId = "openai",
            adapterId = "openai",
            apiKey = "k",
            model = "gpt-5.6-luna",
        )
        val result = AiServiceClient().listModels(openAiConfig)
        assertTrue(result.ok)
        val ids = result.models.orEmpty().map { it.id }
        assertEquals(listOf("gpt-5.6-luna", "gpt-4.1-mini"), ids)
        assertFalse(ids.contains("text-embedding-3-small"))
        assertFalse(ids.contains("gpt-5-pro"))
        assertEquals(2, requests.size)

        val noKey = AiServiceClient().listModels(customConfig().copy(apiKey = ""))
        assertFalse(noKey.ok)
        assertEquals(AiErrorKind.CONFIG, noKey.errorKind)
    }

    @Test
    fun `分词请求解析 lines 数组`() = runBlocking {
        responder = { _, _, _ ->
            200 to openAiResponse("""{"lines":[["今天","天气","真好"],["走","吧"]]}""")
        }
        val rows = AiServiceClient().segmentLines(customConfig(), listOf("今天天气真好", "走吧"))
        assertEquals(listOf(listOf("今天", "天气", "真好"), listOf("走", "吧")), rows)
        val body = JSONObject(requests.single().second)
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
    }

    @Test
    fun `空密钥时主题生成返回配置错误`() = runBlocking {
        val result = AiServiceClient().generateTheme(customConfig().copy(apiKey = ""), "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Failure)
        assertEquals(AiErrorKind.CONFIG, (result as AiThemeOutcome.Failure).kind)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `流式响应按 SSE 累加内容`() = runBlocking {
        val json = themeJson()
        val stream = buildString {
            append("data: ")
            append(
                JSONObject()
                    .put("model", "test-model")
                    .put(
                        "choices",
                        org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("content", json.take(40)))),
                    ),
            )
            append("\n\n")
            append("data: ")
            append(
                JSONObject().put(
                    "choices",
                    org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("content", json.drop(40)))),
                ),
            )
            append("\n\n")
            append("data: [DONE]\n\n")
        }
        responder = { _, _, _ -> 200 to stream }
        val result = AiServiceClient().generateTheme(customConfig(stream = true), "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Success)
        assertTrue(JSONObject(requests.single().second).getBoolean("stream"))
    }

    @Test
    fun `流式响应在 finish_reason 后立即结束不等连接关闭`() = runBlocking {
        val json = themeJson()
        hangingSse = "data: " + JSONObject()
            .put("model", "test-model")
            .put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject()
                        .put("delta", JSONObject().put("content", json))
                        .put("finish_reason", "stop"),
                ),
            )
            .toString() + "\n\n"
        val started = System.currentTimeMillis()
        val result = withTimeout(3_000) {
            AiServiceClient().generateTheme(
                customConfig(url = "$baseUrl/hang", stream = true),
                "歌词",
                false,
                null,
            )
        }
        val elapsed = System.currentTimeMillis() - started
        assertTrue(result is AiThemeOutcome.Success)
        assertTrue("应在连接保持时提前返回，实际耗时 ${elapsed}ms", elapsed < 2_500)
    }

    @Test
    fun `主题生成系统提示词包含 json 字样与 schema`() = runBlocking {
        responder = { _, _, _ -> 200 to openAiResponse(themeJson()) }
        val result = AiServiceClient().generateTheme(customConfig(), "一段歌词", isPureMusic = false, songTitle = "歌名")
        assertTrue(result is AiThemeOutcome.Success)
        val json = JSONObject(requests.single().second)
        val system = json.getJSONArray("messages").getJSONObject(0).getString("content")
        // json_object 模式的提供商（Kimi / DeepSeek / GLM / MiMo / 自定义）要求 messages 含 json 字样；
        // 缺了会 400，且重试逻辑不会降级。
        assertTrue("system prompt 应包含 json 字样", system.contains("json", ignoreCase = true))
        assertTrue("system prompt 应包含 JSON Schema", system.contains("JSON Schema"))
    }

    @Test
    fun `Anthropic 请求不跟随重定向`() = runBlocking {
        responder = { _, _, _ -> 302 to "{}" }
        val config = AiConnectionConfig(
            provider = "openai",
            presetId = "anthropic",
            adapterId = "anthropic",
            protocol = AiProtocol.ANTHROPIC,
            apiUrl = baseUrl,
            apiKey = "ant-key",
            model = "claude-haiku-5-5",
        )
        val result = AiServiceClient().generateTheme(config, "歌词", false, null)
        assertTrue(result is AiThemeOutcome.Failure)
        assertEquals(1, requests.size)
    }
}
