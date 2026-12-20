package dev.folia.data.ai

import dev.folia.domain.ai.AiAdapter
import dev.folia.domain.ai.AiAttempt
import dev.folia.domain.ai.AiConnectionConfig
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.ai.AiModelNextPage
import dev.folia.domain.ai.AiProtocol
import dev.folia.domain.ai.AiProviderRegistry
import dev.folia.domain.ai.AiTask
import dev.folia.domain.ai.AiTokenField
import dev.folia.domain.ai.AnthropicStructuredOutput
import dev.folia.domain.ai.ThemeAiJsonParser
import dev.folia.domain.ai.ThemeAiPrompt
import dev.folia.domain.ai.ThemeAiProtocol
import dev.folia.domain.lyrics.MiniJson
import dev.folia.domain.lyrics.segmentation.LyricSegmentationPrompt
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.repository.AiConnectionTestResult
import dev.folia.domain.repository.AiErrorKind
import dev.folia.domain.repository.AiModelInfo
import dev.folia.domain.repository.AiModelListResult
import dev.folia.domain.repository.AiServiceRepository
import dev.folia.domain.repository.AiThemeOutcome
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * 统一的 AI 服务客户端：OpenAI 兼容 / Gemini 原生 / Anthropic 原生三条协议，共用
 * 「尝试阶梯 + 推理预算 + 能力缓存 + 空响应诊断 + 模型目录」。
 *
 * 对应上游 `electron/aiTextClient.cjs` + `electron/ai/anthropicClient.cjs` +
 * `electron/ai/modelDiscovery.cjs` + `shared/ai/attemptRunner.mjs` +
 * `shared/ai/compatibleBody.mjs` + `shared/openAICompatibleRequest.mjs`。
 */
class AiServiceClient : AiServiceRepository {

    override suspend fun testConnection(config: AiConnectionConfig): AiConnectionTestResult {
        val started = System.currentTimeMillis()
        if (!config.hasKey) {
            return AiConnectionTestResult(
                ok = false,
                durationMs = 0,
                error = "尚未填写 API 密钥",
                errorKind = AiErrorKind.CONFIG,
            )
        }
        if (config.presetId == "custom" && config.apiUrl.isBlank()) {
            return AiConnectionTestResult(
                ok = false,
                durationMs = 0,
                error = "自定义服务需要填写接口地址",
                errorKind = AiErrorKind.CONFIG,
            )
        }
        return try {
            val completion = execute(
                config = config,
                task = AiTask.TEST,
                systemPrompt = null,
                sourcePrompt = AI_TEST_PROMPT,
                schema = null,
                schemaName = null,
                geminiSchema = null,
                answerTokens = AI_TEST_MAX_TOKENS,
                timeoutMs = TEST_TIMEOUT_MS,
            )
            val duration = System.currentTimeMillis() - started
            val text = redactSecrets(completion.text.trim(), config.apiKey).take(TEST_MAX_REPLY_CHARS)
            // 与上游一致：空回答也算「连接成功」，但带 emptyReason 提示（思考吃光预算 / 空响应）。
            if (text.isEmpty()) {
                AiConnectionTestResult(
                    ok = true,
                    status = completion.status,
                    durationMs = duration,
                    model = completion.model ?: config.model,
                    text = "",
                    emptyReason = completion.emptyReason ?: "empty",
                )
            } else {
                AiConnectionTestResult(
                    ok = true,
                    status = completion.status,
                    durationMs = duration,
                    model = completion.model ?: config.model,
                    text = text,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiHttpException) {
            AiConnectionTestResult(
                ok = false,
                status = error.status,
                durationMs = System.currentTimeMillis() - started,
                model = config.model,
                emptyReason = error.emptyReason,
                error = error.message ?: "连接失败",
                errorKind = error.kind,
            )
        } catch (error: Exception) {
            AiConnectionTestResult(
                ok = false,
                durationMs = System.currentTimeMillis() - started,
                model = config.model,
                error = error.message ?: error.javaClass.simpleName,
                errorKind = AiErrorKind.NETWORK,
            )
        }
    }

    override suspend fun listModels(config: AiConnectionConfig): AiModelListResult {
        val adapter = config.adapter
        val suggested = suggestedFor(adapter)
        val catalogue = adapter.models
            ?: return AiModelListResult(
                ok = false,
                suggestedModels = suggested,
                error = "该服务商不提供模型列表，请从建议模型中选择或手动输入",
                errorKind = AiErrorKind.EMPTY,
            )
        if (!config.hasKey) {
            return AiModelListResult(
                ok = false,
                suggestedModels = suggested,
                error = "尚未填写 API 密钥",
                errorKind = AiErrorKind.CONFIG,
            )
        }
        if (config.presetId == "custom" && config.apiUrl.isBlank()) {
            return AiModelListResult(
                ok = false,
                suggestedModels = suggested,
                error = "自定义服务需要填写接口地址",
                errorKind = AiErrorKind.CONFIG,
            )
        }
        val startedAt = System.currentTimeMillis()
        val models = LinkedHashMap<String, AiModelInfo>()
        val cursors = HashSet<String>()
        var url = AiConnectionResolver.modelsUrl(config)
        try {
            var page = 0
            while (page < MAX_PAGES) {
                val elapsed = System.currentTimeMillis() - startedAt
                val remaining = (MODELS_TIMEOUT_MS - elapsed).coerceAtLeast(1_000).toInt()
                val response = AiHttp.get(
                    url = url,
                    headers = authHeaders(config),
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = remaining,
                    followRedirects = false,
                    maxBodyBytes = MAX_CATALOGUE_BYTES,
                )
                if (response.status !in 200..299) {
                    val kind = if (response.status == 401 || response.status == 403) AiErrorKind.AUTH else AiErrorKind.HTTP
                    return AiModelListResult(
                        ok = false,
                        suggestedModels = suggested,
                        error = "获取模型列表失败（HTTP ${response.status}）",
                        errorKind = kind,
                    )
                }
                val data = runCatching { jsonMap(MiniJson.parse(response.body)) }.getOrNull()
                    ?: return invalidCatalogue(suggested)
                val rows = catalogue.rows(data) ?: return invalidCatalogue(suggested)
                rows.forEach { row ->
                    val rawId = catalogue.id(row) ?: return@forEach
                    val id = rawId.replace(Regex("^models/"), "").trim()
                    if (id.isEmpty() || id.length > MAX_MODEL_ID_CHARS || CONTROL_CHARS.containsMatchIn(id)) {
                        return@forEach
                    }
                    if (!catalogue.keep(row, id)) return@forEach
                    // 服务端把密钥回显进目录时不要带出来；含密钥的 id 也无法用于请求。
                    if (config.apiKey.isNotEmpty() && id.contains(config.apiKey)) return@forEach
                    val rawName = catalogue.name(row)
                    val name = if (rawName is String) rawName else id
                    val safeName = if (config.apiKey.isNotEmpty()) {
                        name.replace(config.apiKey, "***")
                    } else name
                    models[id] = AiModelInfo(id, safeName.take(MAX_MODEL_ID_CHARS))
                }
                if (models.size > MAX_MODELS) return invalidCatalogue(suggested)
                val cursor = catalogue.next(data, rows, page)
                if (cursor == null) {
                    return if (models.isEmpty()) {
                        AiModelListResult(
                            ok = false,
                            suggestedModels = suggested,
                            error = "服务商返回了空模型列表",
                            errorKind = AiErrorKind.EMPTY,
                        )
                    } else {
                        AiModelListResult(ok = true, models = models.values.toList(), suggestedModels = suggested)
                    }
                }
                if (cursor.value.isEmpty() || cursors.contains(cursor.value)) return invalidCatalogue(suggested)
                cursors += cursor.value
                if (page == MAX_PAGES - 1) return invalidCatalogue(suggested)
                url = appendQueryParam(url, cursor.param, cursor.value)
                page += 1
            }
            return invalidCatalogue(suggested)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiHttpException) {
            return AiModelListResult(
                ok = false,
                suggestedModels = suggested,
                error = error.message ?: "获取模型列表失败",
                errorKind = error.kind,
            )
        } catch (error: Exception) {
            return AiModelListResult(
                ok = false,
                suggestedModels = suggested,
                error = error.message ?: error.javaClass.simpleName,
                errorKind = AiErrorKind.NETWORK,
            )
        }
    }

    private fun invalidCatalogue(suggested: List<String>) = AiModelListResult(
        ok = false,
        suggestedModels = suggested,
        error = "模型列表响应格式异常",
        errorKind = AiErrorKind.INVALID,
    )

    override suspend fun generateTheme(
        config: AiConnectionConfig,
        sourceText: String,
        isPureMusic: Boolean,
        songTitle: String?,
    ): AiThemeOutcome {
        if (!config.hasKey) {
            return AiThemeOutcome.Failure("尚未配置 AI 服务：请填写 API 密钥", AiErrorKind.CONFIG)
        }
        if (config.presetId == "custom" && config.apiUrl.isBlank()) {
            return AiThemeOutcome.Failure("自定义服务需要填写接口地址", AiErrorKind.CONFIG)
        }
        val snippet = ThemeAiPrompt.snippetOf(if (isPureMusic) (songTitle ?: sourceText) else sourceText)
        if (snippet.isBlank()) {
            return AiThemeOutcome.Failure("没有可用于生成主题的歌词或标题", AiErrorKind.INVALID)
        }
        return try {
            val completion = execute(
                config = config,
                task = AiTask.THEME,
                systemPrompt = ThemeAiPrompt.buildSystemPrompt(includeSchemaText = true),
                sourcePrompt = ThemeAiPrompt.buildSourcePrompt(snippet, isPureMusic, songTitle),
                schema = JSONObject(ThemeAiProtocol.JSON_SCHEMA).toMap(),
                schemaName = ThemeAiProtocol.SCHEMA_NAME,
                geminiSchema = ThemeAiProtocol.GEMINI_SCHEMA,
                answerTokens = ThemeAiProtocol.MAX_OUTPUT_TOKENS,
            )
            if (completion.text.isBlank()) {
                throw AiHttpException(
                    AiErrorKind.EMPTY,
                    completion.emptyMessage ?: "模型返回了空响应",
                    emptyReason = completion.emptyReason ?: "empty",
                )
            }
            val parsed = ThemeAiJsonParser.parseDualTheme(completion.text)
                ?: return AiThemeOutcome.Failure("AI 返回的主题不是合法的双主题 JSON", AiErrorKind.INVALID)
            val providerLabel = when (config.protocol) {
                AiProtocol.GEMINI -> "Google Gemini"
                AiProtocol.ANTHROPIC -> "Anthropic"
                AiProtocol.OPENAI -> config.adapter.label
            }
            val normalized = ThemeSanitizer.sanitizeDualTheme(
                parsed.copy(
                    light = parsed.light.copy(
                        fontStyle = dev.folia.domain.model.FontStyle.SANS,
                        animationIntensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                        provider = providerLabel,
                    ),
                    dark = parsed.dark.copy(
                        fontStyle = dev.folia.domain.model.FontStyle.SANS,
                        animationIntensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                        provider = providerLabel,
                    ),
                ),
            )
            AiThemeOutcome.Success(normalized, completion.model ?: config.model)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiHttpException) {
            AiThemeOutcome.Failure(error.message ?: "生成主题失败", error.kind)
        } catch (error: Exception) {
            AiThemeOutcome.Failure(error.message ?: error.javaClass.simpleName, AiErrorKind.NETWORK)
        }
    }

    override suspend fun segmentLines(config: AiConnectionConfig, lines: List<String>): List<List<String>?> {
        if (!config.hasKey) {
            throw AiHttpException(AiErrorKind.CONFIG, "尚未配置 AI 服务：请填写 API 密钥")
        }
        if (config.presetId == "custom" && config.apiUrl.isBlank()) {
            throw AiHttpException(AiErrorKind.CONFIG, "自定义服务需要填写接口地址")
        }
        val completion = execute(
            config = config,
            task = AiTask.SEGMENTATION,
            systemPrompt = LyricSegmentationPrompt.systemPrompt(),
            sourcePrompt = LyricSegmentationPrompt.buildSourcePrompt(lines),
            schema = SEGMENTATION_SCHEMA.toMap(),
            schemaName = SEGMENTATION_SCHEMA_NAME,
            geminiSchema = SEGMENTATION_GEMINI_SCHEMA,
            answerTokens = SEGMENTATION_MAX_OUTPUT_TOKENS,
        )
        if (completion.text.isBlank()) {
            throw AiHttpException(
                AiErrorKind.EMPTY,
                completion.emptyMessage ?: "模型返回了空响应",
                emptyReason = completion.emptyReason ?: "empty",
            )
        }
        val cleaned = LyricSegmentationPrompt.stripCodeFence(completion.text)
        val rowsJson = parseRowsJson(cleaned)
            ?: throw AiHttpException(AiErrorKind.INVALID, "AI 响应不是合法的分词 JSON")
        return jsonRowsToRows(rowsJson)
    }

    // ---------------------------------------------------------------------------------------
    // 尝试阶梯与单次请求
    // ---------------------------------------------------------------------------------------

    private data class Completion(
        val text: String,
        val model: String?,
        val status: Int? = null,
        val emptyReason: String? = null,
        val emptyMessage: String? = null,
        val exhausted: Boolean = false,
    )

    private suspend fun execute(
        config: AiConnectionConfig,
        task: AiTask,
        systemPrompt: String?,
        sourcePrompt: String,
        schema: Map<String, Any?>?,
        schemaName: String?,
        geminiSchema: String?,
        answerTokens: Int,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): Completion {
        val adapter = config.adapter
        val model = config.model.ifBlank { adapter.defaultModel.orEmpty() }
        if (model.isBlank()) {
            throw AiHttpException(AiErrorKind.CONFIG, "请选择或填写模型")
        }
        if (config.protocol == AiProtocol.GEMINI && !GEMINI_MODEL_PATTERN.matches(model)) {
            throw AiHttpException(AiErrorKind.CONFIG, "Gemini 模型名不合法：$model")
        }
        if (config.protocol == AiProtocol.ANTHROPIC && !anthropicModelValid(model)) {
            throw AiHttpException(AiErrorKind.CONFIG, "Anthropic 模型名不合法：$model")
        }
        val attempts = adapter.attemptsFor(task, model).ifEmpty { listOf(AiAttempt("plain", reasoningOff = true)) }
        val url = requestUrl(config)
        val cacheKey = attemptCacheKey(adapter.id, task, url, model)
        // 连接测试每次都用完整阶梯试一遍（上游 cache: null），不读也不写已学到的形态。
        val learned = if (task == AiTask.TEST) {
            0
        } else {
            learnedAttempts[cacheKey]?.takeIf { it in attempts.indices } ?: 0
        }
        var lastError: AiHttpException? = null

        var index = learned
        while (index < attempts.size) {
            val attempt = attempts[index]
            val isLast = index == attempts.lastIndex

            // 单阶发送：OpenAI 协议内部会按能力缓存做 response_format / token 字段的有限重试。
            val result = when (config.protocol) {
                AiProtocol.OPENAI -> sendOpenAiAttempt(
                    config = config,
                    adapter = adapter,
                    task = task,
                    model = model,
                    attempt = attempt,
                    systemPrompt = systemPrompt,
                    sourcePrompt = sourcePrompt,
                    schema = schema,
                    schemaName = schemaName,
                    answerTokens = answerTokens,
                    timeoutMs = timeoutMs,
                    url = url,
                )

                AiProtocol.GEMINI -> sendGeminiAttempt(
                    config = config,
                    adapter = adapter,
                    task = task,
                    model = model,
                    attempt = attempt,
                    systemPrompt = systemPrompt,
                    sourcePrompt = sourcePrompt,
                    geminiSchema = geminiSchema,
                    answerTokens = answerTokens,
                    timeoutMs = timeoutMs,
                    url = url,
                )

                AiProtocol.ANTHROPIC -> sendAnthropicAttempt(
                    config = config,
                    adapter = adapter,
                    task = task,
                    model = model,
                    attempt = attempt,
                    systemPrompt = systemPrompt,
                    sourcePrompt = sourcePrompt,
                    schema = schema,
                    answerTokens = answerTokens,
                    timeoutMs = timeoutMs,
                    url = url,
                )
            }

            if (!result.ok) {
                val error = result.error!!
                val status = error.status
                val body = error.body ?: error.message.orEmpty()
                val rejected = (status == 400 || status == 422) && attempt.knobs.any { knob ->
                    adapter.rejectsParameter(status, body, knob)
                }
                if (!isLast && rejected) {
                    lastError = error
                    index += 1
                    continue
                }
                throw error
            }

            val completion = result.completion!!
            if (completion.text.isNotBlank()) {
                if (task != AiTask.TEST) learnedAttempts[cacheKey] = index
                return completion
            }
            // 回答为空：只有「推理吃光预算」才会换下一阶，其余空响应直接作为结果返回。
            if (!isLast && completion.exhausted) {
                lastError = AiHttpException(
                    AiErrorKind.EMPTY,
                    completion.emptyMessage ?: "模型返回了空响应",
                    status = completion.status,
                    emptyReason = completion.emptyReason ?: "reasoning",
                )
                index += 1
                continue
            }
            return completion
        }
        throw lastError ?: AiHttpException(AiErrorKind.INVALID, "AI 请求失败")
    }

    private data class AttemptOutcome(
        val completion: Completion? = null,
        val error: AiHttpException? = null,
    ) {
        val ok: Boolean get() = error == null
    }

    private suspend fun sendOpenAiAttempt(
        config: AiConnectionConfig,
        adapter: AiAdapter,
        task: AiTask,
        model: String,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        schema: Map<String, Any?>?,
        schemaName: String?,
        answerTokens: Int,
        timeoutMs: Int,
        url: String,
    ): AttemptOutcome {
        val capabilityKey = "$url|$model"
        val state = capabilityCache.getOrPut(capabilityKey) { CapabilityState() }
        val isOpenAi = adapter.id == "openai"
        val stream = config.stream && adapter.stream
        var droppedFormat = false
        var forceCompletionTokens = false

        // 上游 compatible body：test 是裸的 hello（只有 user 消息，无 temperature / response_format）。
        val bare = task == AiTask.TEST
        val includeFormat = !bare && !(state.noResponseFormat && !isOpenAi)
        var tokenField = if (!isOpenAi && state.completionTokens && adapter.tokenField == AiTokenField.MAX_TOKENS) {
            forceCompletionTokens = true
            AiTokenField.MAX_COMPLETION_TOKENS
        } else {
            adapter.tokenField
        }

        while (true) {
            val body = buildOpenAiBody(
                config = config,
                adapter = adapter,
                task = task,
                model = model,
                attempt = attempt,
                systemPrompt = systemPrompt,
                sourcePrompt = sourcePrompt,
                schema = schema,
                schemaName = schemaName,
                includeFormat = includeFormat && !droppedFormat,
                tokenField = tokenField,
                answerTokens = answerTokens,
                stream = stream,
            )
            val response = try {
                AiHttp.postJson(
                    url = url,
                    headers = authHeaders(config),
                    body = body.toString(),
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = timeoutMs,
                    stream = stream,
                )
            } catch (error: AiHttpException) {
                throw error
            }

            if (response.status in 200..299) {
                if (!isOpenAi) {
                    if (droppedFormat) state.noResponseFormat = true
                    if (body.has("max_completion_tokens")) state.completionTokens = true
                }
                val completion = try {
                    parseOpenAiCompletion(response, model, adapter)
                } catch (error: AiHttpException) {
                    return AttemptOutcome(error = error)
                }
                return AttemptOutcome(completion = completion)
            }

            // 只有非 openai 本体才会就 response_format / max_tokens 再协商一次。
            if (!isOpenAi && (response.status == 400 || response.status == 422)) {
                val text = response.body
                val rejectsFormat = responseHasFormat(body) && (
                    adapter.rejectsParameter(response.status, text, "response_format") ||
                        adapter.rejectsParameter(response.status, text, "json_schema")
                    )
                if (rejectsFormat) {
                    droppedFormat = true
                    continue
                }
                if (body.has("max_tokens") &&
                    dev.folia.domain.ai.AiParameterRejection.rejectsCompatibleParameter(response.status, text, "max_tokens")
                ) {
                    tokenField = AiTokenField.MAX_COMPLETION_TOKENS
                    forceCompletionTokens = true
                    continue
                }
            }
            return AttemptOutcome(error = httpError(response, config))
        }
    }

    private fun responseHasFormat(body: JSONObject): Boolean =
        body.has("response_format") && !body.isNull("response_format")

    private suspend fun sendGeminiAttempt(
        config: AiConnectionConfig,
        adapter: AiAdapter,
        task: AiTask,
        model: String,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        geminiSchema: String?,
        answerTokens: Int,
        timeoutMs: Int,
        url: String,
    ): AttemptOutcome {
        val body = buildGeminiBody(
            task = task,
            attempt = attempt,
            systemPrompt = systemPrompt,
            sourcePrompt = sourcePrompt,
            geminiSchema = geminiSchema,
            answerTokens = answerTokens,
        )
        val response = try {
            AiHttp.postJson(
                url = url,
                headers = authHeaders(config),
                body = body.toString(),
                connectTimeoutMs = 15_000,
                readTimeoutMs = timeoutMs,
                stream = false,
            )
        } catch (error: AiHttpException) {
            throw error
        }
        if (response.status !in 200..299) return AttemptOutcome(error = httpError(response, config))
        return try {
            AttemptOutcome(completion = parseGeminiCompletion(response, model))
        } catch (error: AiHttpException) {
            AttemptOutcome(error = error)
        }
    }

    private suspend fun sendAnthropicAttempt(
        config: AiConnectionConfig,
        adapter: AiAdapter,
        task: AiTask,
        model: String,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        schema: Map<String, Any?>?,
        answerTokens: Int,
        timeoutMs: Int,
        url: String,
    ): AttemptOutcome {
        val body = buildAnthropicBody(
            task = task,
            model = model,
            attempt = attempt,
            systemPrompt = systemPrompt,
            sourcePrompt = sourcePrompt,
            schema = schema,
            answerTokens = answerTokens,
        )
        val response = try {
            AiHttp.postJson(
                url = url,
                headers = authHeaders(config),
                body = body.toString(),
                connectTimeoutMs = 15_000,
                readTimeoutMs = timeoutMs,
                stream = false,
                // 与上游 Anthropic 客户端一致：不跟随重定向，避免 x-api-key 被带到别的主机。
                followRedirects = false,
            )
        } catch (error: AiHttpException) {
            throw error
        }
        if (response.status !in 200..299) return AttemptOutcome(error = httpError(response, config))
        return try {
            AttemptOutcome(completion = parseAnthropicCompletion(response, model))
        } catch (error: AiHttpException) {
            AttemptOutcome(error = error)
        }
    }

    // ---------------------------------------------------------------------------------------
    // 请求体构建
    // ---------------------------------------------------------------------------------------

    private fun budgetFor(task: AiTask, answerTokens: Int, attempt: AiAttempt): Int =
        if (answerTokens <= 0) 0
        else answerTokens + if (attempt.reasoningOff) 0 else task.reasoningAllowance

    private fun buildOpenAiBody(
        config: AiConnectionConfig,
        adapter: AiAdapter,
        task: AiTask,
        model: String,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        schema: Map<String, Any?>?,
        schemaName: String?,
        includeFormat: Boolean,
        tokenField: AiTokenField,
        answerTokens: Int,
        stream: Boolean,
    ): JSONObject {
        val body = JSONObject()
        body.put("model", model)
        val bare = task == AiTask.TEST
        val messages = JSONArray()
        if (!bare && systemPrompt != null) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.put(JSONObject().put("role", "user").put("content", sourcePrompt))
        body.put("messages", messages)

        if (!bare) {
            adapter.temperatureFor(model, attempt, config.temperature)?.let { body.put("temperature", it) }
        }
        val budget = budgetFor(task, answerTokens, attempt)
        if (budget > 0) body.put(tokenField.wireName, budget)

        attempt.params.forEach { (key, value) -> body.put(key, toJsonValue(value)) }

        if (stream) {
            body.put("stream", true)
            adapter.streamExtras.forEach { (key, value) -> body.put(key, toJsonValue(value)) }
        }
        if (!bare) {
            if (includeFormat) {
                val format = adapter.responseFormat?.invoke(model, schema, schemaName)
                    ?: mapOf("type" to "json_object")
                body.put("response_format", toJsonValue(format))
            }
        }
        return body
    }

    private fun buildGeminiBody(
        task: AiTask,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        geminiSchema: String?,
        answerTokens: Int,
    ): JSONObject {
        val body = JSONObject()
        val bare = task == AiTask.TEST
        if (!bare && systemPrompt != null) {
            body.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt)),
                ),
            )
        }
        body.put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", sourcePrompt))),
            ),
        )
        val generationConfig = JSONObject()
        if (!bare) {
            generationConfig.put("responseMimeType", "application/json")
            if (geminiSchema != null) {
                runCatching { generationConfig.put("responseSchema", JSONObject(geminiSchema)) }
            }
        }
        val budget = budgetFor(task, answerTokens, attempt)
        if (budget > 0) generationConfig.put("maxOutputTokens", budget)
        val thinking = attempt.params.filterKeys { it != "reasoning_effort" }
        if (thinking.isNotEmpty()) {
            generationConfig.put("thinkingConfig", toJsonValue(thinking))
        }
        body.put("generationConfig", generationConfig)
        return body
    }

    private fun buildAnthropicBody(
        task: AiTask,
        model: String,
        attempt: AiAttempt,
        systemPrompt: String?,
        sourcePrompt: String,
        schema: Map<String, Any?>?,
        answerTokens: Int,
    ): JSONObject {
        val body = JSONObject()
        val bare = task == AiTask.TEST
        body.put("model", model)
        val budget = budgetFor(task, answerTokens, attempt)
        body.put("max_tokens", if (budget > 0) budget else FALLBACK_MAX_TOKENS)
        if (!bare && systemPrompt != null) body.put("system", systemPrompt)
        body.put(
            "messages",
            JSONArray().put(JSONObject().put("role", "user").put("content", sourcePrompt)),
        )
        val outputConfig = JSONObject()
        attempt.params.forEach { (key, value) ->
            when (key) {
                "output_config" -> toJsonObject(value)?.let { nested ->
                    nested.keys().forEach { k -> outputConfig.put(k, nested.get(k)) }
                }
                else -> body.put(key, toJsonValue(value))
            }
        }
        if (!bare && schema != null) {
            // 与上游一致：schema 不被 Anthropic 接受时直接失败，不偷偷退回原 schema 发出一个
            // 必然被拒的请求。
            val structured = try {
                AnthropicStructuredOutput.schema(schema)
            } catch (error: IllegalArgumentException) {
                throw AiHttpException(
                    AiErrorKind.INVALID,
                    error.message ?: "Anthropic 结构化输出不支持该 JSON Schema",
                )
            }
            outputConfig.put(
                "format",
                JSONObject()
                    .put("type", "json_schema")
                    .put("schema", toJsonValue(structured)),
            )
        }
        if (outputConfig.length() > 0) body.put("output_config", outputConfig)
        return body
    }

    private fun authHeaders(config: AiConnectionConfig): Map<String, String> = when (config.protocol) {
        AiProtocol.OPENAI -> mapOf(
            "Authorization" to "Bearer ${config.apiKey}",
            "Accept" to "application/json",
        )
        AiProtocol.GEMINI -> mapOf(
            "x-goog-api-key" to config.apiKey,
            "Accept" to "application/json",
        )
        AiProtocol.ANTHROPIC -> mapOf(
            "x-api-key" to config.apiKey,
            "anthropic-version" to "2023-06-01",
            "Accept" to "application/json",
        )
    }

    // ---------------------------------------------------------------------------------------
    // 响应解析与空响应诊断
    // ---------------------------------------------------------------------------------------

    private fun parseOpenAiCompletion(
        response: AiHttpResponse,
        fallbackModel: String,
        adapter: AiAdapter,
    ): Completion {
        val body = response.body
        val trimmed = body.trim()
        val isSse = response.contentType.contains("text/event-stream", ignoreCase = true) ||
            trimmed.startsWith("data:") ||
            body.contains("\ndata:")
        val policy = OpenAiParsePolicy(adapter)
        if (isSse) {
            return policy.parseStream(body, fallbackModel, response.status)
        }
        val root = parseRoot(body)
        errorMessageOf(root)?.let { throw AiHttpException(AiErrorKind.INVALID, it) }
        val model = root.optString("model").takeIf { it.isNotBlank() } ?: fallbackModel
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
            ?: throw AiHttpException(AiErrorKind.INVALID, "AI 响应缺少 choices")
        val message = choice.optJSONObject("message")
        val messageRefusal = message?.opt("refusal") as? String
        if (!messageRefusal.isNullOrBlank()) {
            throw AiHttpException(AiErrorKind.INVALID, "Model refused request: $messageRefusal")
        }
        val content = extractOpenAiContent(message)
        val finishReason = choice.opt("finish_reason") as? String
        val usage = root.optJSONObject("usage")
        val reasoningTokens = policy.reasoningTokensOf(usage)
        val reasoningContent = message?.opt("reasoning_content") as? String
        val exhausted = policy.exhaustedByReasoning(finishReason, usage, reasoningContent)
        val text = content
        return if (text.isBlank()) {
            Completion(
                text = "",
                model = model,
                status = response.status,
                emptyReason = if (exhausted) "reasoning" else "empty",
                emptyMessage = policy.describeEmpty(model, finishReason, reasoningTokens, reasoningContent, exhausted),
                exhausted = exhausted,
            )
        } else {
            Completion(text = text, model = model, status = response.status, exhausted = exhausted)
        }
    }

    /** 上游 `OpenAI 兼容` 的 SSE 累加器 / `exhaustedByReasoning` / 空响应文案。 */
    private inner class OpenAiParsePolicy(private val adapter: AiAdapter) {

        fun reasoningTokensOf(usage: JSONObject?): Int {
            if (usage == null) return 0
            return usage.optJSONObject("completion_tokens_details")?.optInt("reasoning_tokens", 0) ?: 0
        }

        fun cutOff(finishReason: String?): Boolean =
            finishReason == "length" || (finishReason != null && finishReason in adapter.truncationReasons)

        fun exhaustedByReasoning(finishReason: String?, usage: JSONObject?, reasoningContent: String?): Boolean {
            val hasReasoning = reasoningTokensOf(usage) > 0 || !reasoningContent.isNullOrBlank()
            return hasReasoning && cutOff(finishReason)
        }

        fun parseStream(body: String, fallbackModel: String, status: Int): Completion {
            var content = StringBuilder()
            var refusal = StringBuilder()
            var reasoning = StringBuilder()
            var finishReason: String? = null
            var usage: JSONObject? = null
            var model: String? = null
            var sawData = false
            var done = false
            val foreign = StringBuilder()

            fun handleData(payloadText: String) {
                sawData = true
                if (done) return
                if (payloadText == "[DONE]") {
                    done = true
                    return
                }
                val payload = runCatching { JSONObject(payloadText) }.getOrNull() ?: return
                if (payload.has("error") && !payload.isNull("error")) {
                    val message = errorMessageOf(payload) ?: payload.optJSONObject("error")?.toString() ?: "unknown error"
                    throw AiHttpException(AiErrorKind.INVALID, "OpenAI compatible API error (stream): $message")
                }
                payload.optJSONObject("usage")?.let { usage = it }
                (payload.opt("model") as? String)?.takeIf { it.isNotEmpty() }?.let { model = it }
                val choice = payload.optJSONArray("choices")?.optJSONObject(0) ?: return
                val delta = choice.optJSONObject("delta")
                if (delta != null) {
                    (delta.opt("content") as? String)?.let { content.append(it) }
                    (delta.opt("refusal") as? String)?.let { refusal.append(it) }
                    (delta.opt("reasoning_content") as? String)?.let { reasoning.append(it) }
                }
                val fr = choice.opt("finish_reason") as? String
                if (!fr.isNullOrEmpty()) finishReason = fr
            }

            body.lineSequence().forEach { rawLine ->
                val line = rawLine.trimEnd('\r')
                if (line.isEmpty() || line.startsWith(":")) return@forEach
                if (line.startsWith("data:")) {
                    handleData(line.removePrefix("data:").trim())
                } else if (line.startsWith("event:") || line.startsWith("id:") || line.startsWith("retry:")) {
                    // SSE 元数据行，忽略
                } else if (!sawData) {
                    foreign.append(line).append('\n')
                }
            }

            if (!sawData && foreign.isNotBlank()) {
                val parsed = runCatching { JSONObject(foreign.toString()) }.getOrNull()
                if (parsed != null && parsed.has("error") && !parsed.isNull("error")) {
                    val message = errorMessageOf(parsed) ?: parsed.optJSONObject("error")?.toString() ?: "unknown error"
                    throw AiHttpException(AiErrorKind.INVALID, "OpenAI compatible API error (stream): $message")
                }
                val choice = parsed?.optJSONArray("choices")?.optJSONObject(0)
                if (choice != null) {
                    val message = choice.optJSONObject("message")
                    (message?.opt("refusal") as? String)?.takeIf { it.isNotBlank() }?.let {
                        throw AiHttpException(AiErrorKind.INVALID, "Model refused request: $it")
                    }
                    val text = extractOpenAiContent(message)
                    val finish = choice.opt("finish_reason") as? String
                    val parsedUsage = parsed.optJSONObject("usage")
                    val parsedModel = (parsed.opt("model") as? String)?.takeIf { it.isNotBlank() } ?: fallbackModel
                    val exhausted = exhaustedByReasoning(finish, parsedUsage, message?.opt("reasoning_content") as? String)
                    return if (text.isBlank()) {
                        Completion(
                            text = "",
                            model = parsedModel,
                            status = status,
                            emptyReason = if (exhausted) "reasoning" else "empty",
                            emptyMessage = describeEmpty(
                                parsedModel, finish, reasoningTokensOf(parsedUsage),
                                message?.opt("reasoning_content") as? String, exhausted,
                            ),
                            exhausted = exhausted,
                        )
                    } else {
                        Completion(text = text, model = parsedModel, status = status, exhausted = exhausted)
                    }
                }
            }

            if (refusal.isNotEmpty()) {
                throw AiHttpException(AiErrorKind.INVALID, "Model refused request: ${refusal.toString()}")
            }
            val shownModel = model ?: fallbackModel
            val reasoningText = reasoning.toString()
            val exhausted = exhaustedByReasoning(finishReason, usage, reasoningText)
            val text = content.toString()
            return if (text.isBlank()) {
                Completion(
                    text = "",
                    model = shownModel,
                    status = status,
                    emptyReason = if (exhausted) "reasoning" else "empty",
                    emptyMessage = describeEmpty(shownModel, finishReason, reasoningTokensOf(usage), reasoningText, exhausted),
                    exhausted = exhausted,
                )
            } else {
                Completion(text = text, model = shownModel, status = status, exhausted = exhausted)
            }
        }

        fun describeEmpty(
            model: String,
            finishReason: String?,
            reasoningTokens: Int,
            reasoningContent: String?,
            exhausted: Boolean,
        ): String {
            val verdict = exhausted || ((reasoningTokens > 0 || !reasoningContent.isNullOrBlank()) && finishReason == "length")
            if (verdict) {
                val tokens = if (reasoningTokens > 0) "（$reasoningTokens 个思考 token）" else ""
                val advice = "这是推理模型在做机械任务。建议换用非推理模型，或在服务商忽略 reasoning_effort 时提高输出上限。"
                return if (finishReason != null && finishReason != "length") {
                    "模型「$model」在仍在思考时停止$tokens（finish_reason: $finishReason），没有返回答案。$advice"
                } else {
                    "模型「$model」把全部输出预算用在思考上$tokens，没有返回答案。$advice"
                }
            }
            if (finishReason == "length") {
                return "模型「$model」在完成回答前触达输出上限。"
            }
            return if (finishReason != null) {
                "模型「$model」返回了空响应（finish_reason: $finishReason）。"
            } else {
                "模型「$model」返回了空响应。"
            }
        }
    }

    private fun parseGeminiCompletion(response: AiHttpResponse, fallbackModel: String): Completion {
        val root = parseRoot(response.body)
        errorMessageOf(root)?.let { throw AiHttpException(AiErrorKind.INVALID, it) }
        val feedback = root.optJSONObject("promptFeedback")
        val blockReason = feedback?.optString("blockReason").orEmpty()
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
        val finishReason = candidate?.opt("finishReason") as? String
        val text = buildString {
            val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.opt("thought") == true) continue
                    (part.opt("text") as? String)?.let { append(it) }
                }
            }
        }
        val usage = root.optJSONObject("usageMetadata")
        val thoughts = usage?.optInt("thoughtsTokenCount", 0) ?: 0
        val model = root.optString("modelVersion").takeIf { it.isNotBlank() } ?: fallbackModel
        val exhausted = finishReason == "MAX_TOKENS" && thoughts > 0
        if (text.isBlank()) {
            val message = when {
                exhausted -> "模型「$model」把全部输出预算用在思考上（$thoughts 个思考 token），没有返回答案。"
                finishReason == "MAX_TOKENS" -> "模型「$model」在完成回答前触达输出上限。"
                finishReason != null && finishReason != "STOP" ->
                    "模型「$model」返回了空响应（finishReason: $finishReason）。"
                blockReason.isNotBlank() -> "模型「$model」返回了空响应（blockReason: $blockReason）。"
                else -> "模型「$model」返回了空响应。"
            }
            return Completion(
                text = "",
                model = model,
                status = response.status,
                // 连接测试里 MAX_TOKENS 的空回答按上游口径算 reasoning（预算被思考/截断用掉）。
                emptyReason = if (exhausted || finishReason == "MAX_TOKENS") "reasoning" else "empty",
                emptyMessage = message,
                exhausted = exhausted,
            )
        }
        return Completion(text = text, model = model, status = response.status, exhausted = exhausted)
    }

    private fun parseAnthropicCompletion(response: AiHttpResponse, fallbackModel: String): Completion {
        val root = parseRoot(response.body)
        val error = root.opt("error")
        if (error is JSONObject) {
            val message = error.optString("message").ifBlank { error.toString() }
            val type = error.optString("type")
            throw AiHttpException(AiErrorKind.INVALID, if (type.isNotEmpty()) "$type: $message" else message)
        }
        val stopReason = (root.opt("stop_reason") as? String)?.takeIf { it.isNotBlank() }
        val content = root.optJSONArray("content")
        val text = buildString {
            if (content != null) {
                for (i in 0 until content.length()) {
                    val block = content.optJSONObject(i) ?: continue
                    if (block.opt("type") == "text") append(block.opt("text") as? String ?: "")
                }
            }
        }
        val thought = content != null && (0 until content.length()).any { i ->
            val type = content.optJSONObject(i)?.opt("type") as? String
            type == "thinking" || type == "redacted_thinking"
        }
        val model = root.optString("model").takeIf { it.isNotBlank() } ?: fallbackModel
        val cut = stopReason == "max_tokens"
        val refused = stopReason == "refusal"
        if (refused) {
            val details = root.optJSONObject("stop_details")
            val category = details?.opt("category") as? String ?: ""
            val explanation = details?.opt("explanation") as? String ?: ""
            val suffix = buildString {
                if (category.isNotEmpty()) append("（$category）")
                if (explanation.isNotEmpty()) append("：$explanation")
            }
            throw AiHttpException(AiErrorKind.INVALID, "Model refused request$suffix")
        }
        // max_tokens：即使有部分文本也不算可用回答；exhausted 只在「截断且已经思考」时成立。
        val usable = if (cut) "" else text
        val exhausted = cut && thought
        if (usable.isBlank()) {
            val message = when {
                exhausted -> "模型「$model」把全部输出预算用在思考上，没有完成回答。建议选择可关闭思考的模型，或默认 effort 更低的模型。"
                cut -> "模型「$model」在完成回答前触达输出上限。"
                stopReason != null -> "模型「$model」返回了空响应（stop_reason: $stopReason）。"
                else -> "模型「$model」返回了空响应。"
            }
            return Completion(
                text = "",
                model = model,
                status = response.status,
                emptyReason = if (exhausted || cut) "reasoning" else "empty",
                emptyMessage = message,
                exhausted = exhausted,
            )
        }
        return Completion(text = usable, model = model, status = response.status, exhausted = exhausted)
    }

    private fun parseRoot(body: String): JSONObject = try {
        JSONObject(body)
    } catch (_: Exception) {
        throw AiHttpException(AiErrorKind.INVALID, "AI 接口返回的不是 JSON")
    }

    private fun extractOpenAiContent(message: JSONObject?): String {
        if (message == null) return ""
        val content = message.opt("content") ?: return ""
        return when (content) {
            is String -> content
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i) ?: continue
                    if (part.opt("type") == "text") append(part.opt("text") as? String ?: "")
                }
            }
            else -> ""
        }
    }

    // ---------------------------------------------------------------------------------------
    // 错误判定与工具
    // ---------------------------------------------------------------------------------------

    private fun httpError(response: AiHttpResponse, config: AiConnectionConfig): AiHttpException {
        val detail = errorMessageOfText(response.body, config.apiKey)
        val status = response.status
        val hint = config.adapter.errorHints[status]
        val base = when (status) {
            401, 403 -> "AI 服务认证失败（HTTP $status）：请检查 API 密钥"
            404 -> "AI 接口或模型不存在（HTTP 404）"
            408, 504 -> "AI 接口超时（HTTP $status）"
            429 -> "AI 接口限流（HTTP 429）"
            in 500..599 -> "AI 服务暂时不可用（HTTP $status）"
            else -> "AI 接口返回 HTTP $status"
        }
        val message = buildString {
            append(base)
            if (!detail.isNullOrBlank()) append("：").append(detail)
            if (hint != null) append("（").append(hint).append("）")
        }
        val kind = when (status) {
            401, 403 -> AiErrorKind.AUTH
            408, 504 -> AiErrorKind.TIMEOUT
            400, 404, 409, 422 -> AiErrorKind.INVALID
            else -> AiErrorKind.HTTP
        }
        return AiHttpException(kind = kind, message = message, status = status, body = response.body)
    }

    private fun errorMessageOf(json: JSONObject): String? {
        val error = json.opt("error")
        return when (error) {
            null -> json.optString("message").takeIf { it.isNotBlank() }
            is String -> error.takeIf { it.isNotBlank() }
            is JSONObject -> error.optString("message").takeIf { it.isNotBlank() } ?: error.toString()
            else -> json.optString("message").takeIf { it.isNotBlank() }
        }
    }

    private fun errorMessageOfText(body: String, apiKey: String): String? {
        if (body.isBlank()) return null
        val parsed = runCatching { JSONObject(body) }.getOrNull()
        val text = parsed?.let { errorMessageOf(it) } ?: body.trim()
        // 先脱敏再截断：反过来会把密钥截成半截而匹配不上。
        val redacted = redactSecrets(text, apiKey)
        return if (redacted.length > 300) redacted.take(300) + "…" else redacted
    }

    private fun redactSecrets(text: String, apiKey: String): String {
        var out = text
        if (apiKey.length >= 4) out = out.replace(apiKey, "***")
        out = out.replace(Regex("sk-[A-Za-z0-9_-]{8,}"), "sk-***")
        out = out.replace(Regex("(?i)(bearer\\s+)[^\\s\"',;]+"), "$1***")
        // 服务商可能把请求头原样回显（Anthropic / Gemini 的密钥头、URL 查询串里的 key）。
        out = out.replace(Regex("(?i)((?:x-api-key|x-goog-api-key)[\"']?\\s*[:=]\\s*[\"']?)[^\\s\"',;]+"), "$1***")
        out = out.replace(Regex("(?i)([?&](?:key|api[_-]?key|token|access_token)=)[^&\\s\"']+"), "$1***")
        return out
    }

    private fun parseRowsJson(text: String): JSONArray? {
        if (text.isEmpty()) return null
        fun fromText(value: String): JSONArray? = try {
            when (val parsed = JSONTokener(value).nextValue()) {
                is JSONArray -> parsed
                is JSONObject -> parsed.optJSONArray("lines")
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        fromText(text)?.let { return it }
        val candidates = listOf(
            text.indexOf('{') to text.lastIndexOf('}'),
            text.indexOf('[') to text.lastIndexOf(']'),
        )
        for ((start, end) in candidates) {
            if (start < 0 || end <= start) continue
            fromText(text.substring(start, end + 1))?.let { return it }
        }
        return null
    }

    private fun jsonRowsToRows(rowsJson: JSONArray): List<List<String>?> {
        val rows = ArrayList<List<String>?>(rowsJson.length())
        for (index in 0 until rowsJson.length()) {
            val row = rowsJson.optJSONArray(index)
            if (row == null) {
                rows += null
                continue
            }
            val boundaries = ArrayList<String>(row.length())
            for (part in 0 until row.length()) {
                val value = row.opt(part)
                boundaries += if (value == null || value == JSONObject.NULL) "" else value.toString()
            }
            rows += boundaries
        }
        return rows
    }

    private fun suggestedFor(adapter: AiAdapter): List<String> {
        val out = LinkedHashSet<String>()
        adapter.suggestedModels.forEach { out += it }
        return out.filter { it.isNotBlank() }
    }

    private fun appendQueryParam(url: String, name: String, value: String): String {
        val encoded = URLEncoder.encode(value, Charsets.UTF_8.name())
        val separator = if (url.contains('?')) "&" else "?"
        return "$url$separator$name=$encoded"
    }

    private fun toJsonValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is JSONObject, is JSONArray -> value
        is Map<*, *> -> JSONObject().also { obj ->
            value.forEach { (k, v) -> if (k != null) obj.put(k.toString(), toJsonValue(v)) }
        }
        is Iterable<*> -> JSONArray().also { array -> value.forEach { array.put(toJsonValue(it)) } }
        is Boolean, is Number, is String -> value
        else -> value.toString()
    }

    private fun toJsonObject(value: Any?): JSONObject? = when (value) {
        is JSONObject -> value
        is Map<*, *> -> toJsonValue(value) as? JSONObject
        else -> null
    }

    private fun JSONObject.toMap(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        keys().forEach { key ->
            out[key] = when (val value = opt(key)) {
                is JSONObject -> value.toMap()
                is JSONArray -> (0 until value.length()).map { index ->
                    when (val item = value.opt(index)) {
                        is JSONObject -> item.toMap()
                        is JSONArray -> (0 until item.length()).map { idx ->
                            val inner = item.opt(idx)
                            if (inner is JSONObject) inner.toMap() else inner
                        }
                        else -> item
                    }
                }
                else -> value
            }
        }
        return out
    }

    @Suppress("UNCHECKED_CAST")
    private fun jsonMap(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    private fun attemptCacheKey(adapterId: String, task: AiTask, url: String, model: String): String =
        "$adapterId|${task.id}|$url|$model"

    private fun requestUrl(config: AiConnectionConfig): String = when (config.protocol) {
        AiProtocol.OPENAI -> AiConnectionResolver.chatCompletionsUrl(config)
        AiProtocol.GEMINI -> AiConnectionResolver.generateContentUrl(config)
        AiProtocol.ANTHROPIC -> AiConnectionResolver.anthropicMessagesUrl(config)
    }

    private fun anthropicModelValid(model: String): Boolean =
        model.isNotEmpty() && model.length <= 256 && !model.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }

    private class CapabilityState {
        @Volatile var noResponseFormat: Boolean = false
        @Volatile var completionTokens: Boolean = false
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 120_000

        /** 上游 `AI_TEST_TIMEOUT_MS = 30s`；这里留到 60s 以容纳首字很慢的推理模型。 */
        private const val TEST_TIMEOUT_MS = 60_000
        private const val AI_TEST_PROMPT = "hello"
        private const val AI_TEST_MAX_TOKENS = 512
        private const val TEST_MAX_REPLY_CHARS = 500
        private const val MAX_PAGES = 20
        private const val MAX_MODELS = 2_000
        private const val MAX_MODEL_ID_CHARS = 256
        private const val MAX_CATALOGUE_BYTES = 2_000_000
        private const val MODELS_TIMEOUT_MS = 30_000
        private const val FALLBACK_MAX_TOKENS = 8192
        private const val SEGMENTATION_MAX_OUTPUT_TOKENS = 8192
        private const val SEGMENTATION_SCHEMA_NAME = "lyric_word_segmentation"
        private val GEMINI_MODEL_PATTERN = Regex("^[\\w.-]{1,256}$")
        private val CONTROL_CHARS = Regex("[\\u0000-\\u001f]")

        /** 进程内能力/尝试记忆（只在本进程有效；测试可重置）。 */
        private val learnedAttempts = ConcurrentHashMap<String, Int>()
        private val capabilityCache = ConcurrentHashMap<String, CapabilityState>()

        fun resetLearnedForTest() {
            learnedAttempts.clear()
            capabilityCache.clear()
        }

        private val SEGMENTATION_SCHEMA: JSONObject = JSONObject(
            """
            {
              "type": "object",
              "additionalProperties": false,
              "properties": {
                "lines": {
                  "type": "array",
                  "items": {"type": "array", "items": {"type": "string"}}
                }
              },
              "required": ["lines"]
            }
            """.trimIndent(),
        )

        private const val SEGMENTATION_GEMINI_SCHEMA = """
        {
          "type": "OBJECT",
          "properties": {
            "lines": {
              "type": "ARRAY",
              "description": "One entry per input line, in order; each is that line split into words.",
              "items": {
                "type": "ARRAY",
                "description": "The segments of one lyric line, which concatenate back to it exactly.",
                "items": {"type": "STRING"}
              }
            }
          },
          "required": ["lines"]
        }
        """
    }
}
