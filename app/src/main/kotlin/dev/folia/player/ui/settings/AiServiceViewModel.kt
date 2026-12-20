package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.ai.AiAdapter
import dev.folia.domain.ai.AiConnectionConfig
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.ai.AiProviderRegistry
import dev.folia.domain.ai.AiProtocol
import dev.folia.domain.ai.AiSettingsKeys
import dev.folia.domain.repository.AiConnectionTestResult
import dev.folia.domain.repository.AiErrorKind
import dev.folia.domain.repository.AiModelInfo
import dev.folia.domain.repository.AiServiceRepository
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject

/**
 * 设置 → 连接 → AI 服务的表单控制器（对应上游 `AiProviderSettings.tsx` + `useAiModels.ts`）。
 *
 * 草稿先留在本地，点「保存」才写设置；连接测试与模型列表用草稿值（不必先保存），
 * 这样用户能先验证再落盘。OpenAI 兼容与 Gemini 是两套独立槽位（密钥、模型、地址、温度、
 * 流式互不覆盖）；切换服务商时表单各保留一份草稿，切回来不丢未保存的编辑。
 */
@HiltViewModel
class AiServiceViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val ai: AiServiceRepository,
) : ViewModel() {

    data class UiState(
        val loaded: Boolean = false,
        val provider: String = AiSettingsKeys.PROVIDER_OPENAI,
        val presetId: String = "openai",
        val apiUrl: String = "",
        val endpointId: String = "default",
        val draftKey: String = "",
        val savedKey: String = "",
        /** 已保存密钥所属的连接：换了服务商 / 站点后旧密钥不再显示为可用，也不会被发出去。 */
        val savedProvider: String = "",
        val savedKeyEndpoint: String = "",
        val clearSavedKey: Boolean = false,
        val model: String = "",
        val temperature: Float? = null,
        val stream: Boolean = true,
        val models: List<AiModelInfo> = emptyList(),
        val modelsLoading: Boolean = false,
        val modelsError: String? = null,
        val modelsErrorKind: AiErrorKind? = null,
        val suggestedModels: List<String> = emptyList(),
        val testing: Boolean = false,
        val testResult: AiConnectionTestResult? = null,
        val notice: String? = null,
        val dirty: Boolean = false,
    ) {
        /** 已保存的密钥只对它保存时的服务商 / OpenAI 兼容站点有效。 */
        val savedKeyApplies: Boolean get() = savedKey.isNotBlank() && !clearSavedKey &&
            provider == savedProvider &&
            (provider == AiSettingsKeys.PROVIDER_GEMINI ||
                apiUrl.trim().ifEmpty { AiProviderRegistry.preset(presetId).baseUrl }.let {
                    AiConnectionResolver.openAIEndpointOf(it) == savedKeyEndpoint
                })
        val hasSavedKey: Boolean get() = savedKeyApplies
        val effectiveKey: String get() = draftKey.trim().ifBlank { if (savedKeyApplies) savedKey else "" }
    }

    private data class OpenAiForm(
        val presetId: String,
        val apiUrl: String,
        val endpointId: String,
        val model: String,
        val temperature: Float?,
        val stream: Boolean,
        val draftKey: String,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var modelsJob: Job? = null
    private var modelsRequestSeq = 0
    private var testRequestSeq = 0

    /** OpenAI 兼容侧的表单草稿（切到 Gemini 时保留，切回来恢复）。 */
    private var openAiForm: OpenAiForm? = null
    /** Gemini 模型草稿（切到 OpenAI 兼容时保留）。 */
    private var geminiModel: String = ""

    private var openAiSavedKey: String = ""
    private var openAiSavedEndpoint: String = ""
    private var geminiSavedKey: String = ""
    /** 旧版单槽位里当前 provider=gemini 的密钥：保存 Gemini 时把它迁到 Gemini 槽并清掉旧键。 */
    private var legacyGeminiKeyOnly: Boolean = false

    init {
        viewModelScope.launch { loadInitial() }
    }

    private suspend fun loadInitial() {
        val values = settings.values.first()
        val provider = values[AiSettingsKeys.PROVIDER]?.trim().orEmpty().ifEmpty { AiSettingsKeys.PROVIDER_OPENAI }
        val isGemini = provider != AiSettingsKeys.PROVIDER_OPENAI
        val legacyKey = values[AiSettingsKeys.API_KEY].orEmpty().trim()
        val legacyModel = values[AiSettingsKeys.API_MODEL].orEmpty().trim()
        val hasGeminiKeySlot = values.containsKey(AiSettingsKeys.GEMINI_API_KEY)
        val hasGeminiModelSlot = values.containsKey(AiSettingsKeys.GEMINI_MODEL)

        geminiSavedKey = when {
            hasGeminiKeySlot -> values[AiSettingsKeys.GEMINI_API_KEY].orEmpty().trim()
            isGemini -> legacyKey
            else -> ""
        }
        legacyGeminiKeyOnly = isGemini && !hasGeminiKeySlot && legacyKey.isNotBlank()
        openAiSavedKey = when {
            !isGemini -> legacyKey
            // 新槽位已存在时，旧 API_KEY 只可能是 OpenAI 侧留下的（Gemini 保存会清掉旧槽）。
            hasGeminiKeySlot -> legacyKey
            else -> ""
        }
        geminiModel = when {
            hasGeminiModelSlot -> values[AiSettingsKeys.GEMINI_MODEL].orEmpty().trim()
            isGemini -> legacyModel
            else -> ""
        }

        // 还原 OpenAI 兼容侧的表单（当前是 Gemini 时也不丢）。
        val legacyModelIsGemini = isGemini && !hasGeminiModelSlot
        val openAiValues = if (legacyModelIsGemini) {
            values + mapOf(AiSettingsKeys.PROVIDER to AiSettingsKeys.PROVIDER_OPENAI, AiSettingsKeys.API_MODEL to "")
        } else {
            values + mapOf(AiSettingsKeys.PROVIDER to AiSettingsKeys.PROVIDER_OPENAI)
        }
        val openAiConfig = AiConnectionResolver.resolve(openAiValues)
        val openAiAdapter = openAiConfig.adapter
        val openAiDisplayUrl = displayUrl(openAiConfig)
        openAiForm = OpenAiForm(
            presetId = openAiConfig.presetId,
            apiUrl = openAiDisplayUrl,
            endpointId = endpointIdFor(openAiAdapter, openAiDisplayUrl),
            model = openAiConfig.model,
            temperature = openAiAdapter.temperature?.let { range ->
                (openAiConfig.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE)
                    .toFloat().coerceIn(range.min.toFloat(), range.max.toFloat())
            },
            stream = openAiConfig.stream,
            draftKey = "",
        )
        openAiSavedEndpoint = values[AiSettingsKeys.KEY_ENDPOINT]?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (openAiSavedKey.isNotBlank()) AiConnectionResolver.openAIEndpointOf(openAiConfig.apiUrl) else ""

        val config = AiConnectionResolver.resolve(values)
        val adapter = config.adapter
        val displayUrl = if (isGemini) adapter.baseUrl else displayUrl(config)
        _state.value = UiState(
            loaded = true,
            provider = if (isGemini) AiSettingsKeys.PROVIDER_GEMINI else AiSettingsKeys.PROVIDER_OPENAI,
            presetId = if (isGemini) "gemini" else config.presetId,
            apiUrl = displayUrl,
            endpointId = if (isGemini) "default" else endpointIdFor(adapter, displayUrl),
            savedKey = if (isGemini) geminiSavedKey else openAiSavedKey,
            savedProvider = if (isGemini) AiSettingsKeys.PROVIDER_GEMINI else AiSettingsKeys.PROVIDER_OPENAI,
            savedKeyEndpoint = if (isGemini) "" else openAiSavedEndpoint,
            model = if (isGemini) geminiModel.ifEmpty { config.model } else (legacyModel.ifEmpty { openAiForm!!.model }),
            temperature = if (isGemini) null else openAiForm!!.temperature,
            stream = if (isGemini) false else openAiForm!!.stream,
            suggestedModels = suggestedFor(adapter),
            dirty = false,
        )
    }

    private fun displayUrl(config: AiConnectionConfig): String = when {
        config.protocol == AiProtocol.GEMINI -> config.adapter.baseUrl
        config.apiUrl.isNotBlank() || config.presetId == "custom" -> config.apiUrl
        else -> AiProviderRegistry.preset(config.presetId).baseUrl
    }

    private fun endpointIdFor(adapter: AiAdapter, url: String): String {
        val address = AiConnectionResolver.requestAddressOf(url)
        return adapter.endpoints.firstOrNull { AiConnectionResolver.requestAddressOf(it.baseUrl) == address }?.id
            ?: "default"
    }

    private fun suggestedFor(adapter: AiAdapter): List<String> {
        val out = LinkedHashSet<String>()
        adapter.recommendedModel?.let { out += it }
        out += adapter.suggestedModels
        adapter.defaultModel?.let { out += it }
        return out.filter { it.isNotBlank() }
    }

    private fun draftConfig(s: UiState = _state.value): AiConnectionConfig {
        // 表单草稿与已保存设置走同一套解析：URL host 决定适配器与协议，预设只决定显示。
        // 这样连接测试、模型发现与真正生成请求不会各用各的适配器。
        return AiConnectionResolver.resolveForm(
            provider = s.provider,
            presetId = s.presetId,
            // 与上游表单一致：已列出的预设地址留空时回落到该预设默认站点；custom 保留空值以提示必填。
            apiUrl = if (s.provider == "gemini" || s.presetId == "custom") {
                s.apiUrl
            } else {
                s.apiUrl.trim().ifEmpty { AiProviderRegistry.preset(s.presetId).baseUrl }
            },
            apiKey = s.effectiveKey,
            model = s.model,
            temperature = s.temperature?.toDouble(),
            stream = s.stream,
        )
    }

    /** 保存/测试前校验：模型有效（或可回退默认）、自定义必须有 http(s) 地址。 */
    fun isConnectionReady(s: UiState = _state.value): Boolean {
        val config = draftConfig(s)
        val url = s.apiUrl.trim()
        val urlOk = url.isBlank() || isHttpUrl(url)
        val customNeedsUrl = s.presetId == "custom" || config.presetId == "custom"
        return config.model.isNotBlank() && urlOk && (!customNeedsUrl || url.isNotBlank())
    }

    private fun isHttpUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        return (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
    }

    fun selectPreset(presetId: String) {
        val preset = AiProviderRegistry.preset(presetId)
        val current = _state.value
        val adapter = AiProviderRegistry.adapter(presetId)
        val targetProvider = if (preset.protocol == AiProtocol.GEMINI) {
            AiSettingsKeys.PROVIDER_GEMINI
        } else {
            AiSettingsKeys.PROVIDER_OPENAI
        }

        // 先把当前表单存进它所属 provider 的草稿槽。
        if (current.provider == AiSettingsKeys.PROVIDER_GEMINI) {
            geminiModel = current.model
        } else {
            openAiForm = OpenAiForm(
                presetId = current.presetId,
                apiUrl = current.apiUrl,
                endpointId = current.endpointId,
                model = current.model,
                temperature = current.temperature,
                stream = current.stream,
                draftKey = current.draftKey,
            )
        }

        if (targetProvider != current.provider) {
            val next = if (targetProvider == AiSettingsKeys.PROVIDER_GEMINI) {
                UiState(
                    loaded = true,
                    provider = AiSettingsKeys.PROVIDER_GEMINI,
                    presetId = "gemini",
                    apiUrl = adapter.baseUrl,
                    endpointId = "default",
                    savedKey = geminiSavedKey,
                    savedProvider = AiSettingsKeys.PROVIDER_GEMINI,
                    savedKeyEndpoint = "",
                    model = geminiModel.ifEmpty { adapter.recommendedModel ?: adapter.defaultModel.orEmpty() },
                    temperature = null,
                    stream = false,
                    suggestedModels = suggestedFor(adapter),
                    dirty = true,
                )
            } else {
                val form = openAiForm
                val useForm = form != null && form.presetId == presetId
                val url = when {
                    useForm -> form!!.apiUrl
                    presetId == "custom" -> form?.apiUrl.orEmpty()
                    else -> preset.baseUrl
                }
                val model = if (useForm) {
                    form!!.model
                } else {
                    preset.recommendedModel ?: preset.defaultModel ?: form?.model.orEmpty()
                }
                UiState(
                    loaded = true,
                    provider = AiSettingsKeys.PROVIDER_OPENAI,
                    presetId = presetId,
                    apiUrl = url,
                    endpointId = endpointIdFor(adapter, url),
                    savedKey = openAiSavedKey,
                    savedProvider = AiSettingsKeys.PROVIDER_OPENAI,
                    savedKeyEndpoint = openAiSavedEndpoint,
                    model = model,
                    temperature = adapter.temperature?.let { range ->
                        ((if (useForm) form!!.temperature else null) ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat())
                            .coerceIn(range.min.toFloat(), range.max.toFloat())
                    },
                    stream = if (adapter.stream) (form?.stream ?: false) else false,
                    suggestedModels = suggestedFor(adapter),
                    dirty = true,
                )
            }
            update { next }
            if (_state.value.effectiveKey.isNotBlank()) refreshModels()
            return
        }

        if (current.provider == AiSettingsKeys.PROVIDER_GEMINI) return

        // 同一 provider（OpenAI 兼容）内换预设：沿用原逻辑，密钥槽不变，站点变了旧密钥自然失效。
        val nextUrl = if (presetId == "custom") current.apiUrl else preset.baseUrl
        val nextModel = if (presetId == "custom" && current.model.isNotBlank() && current.presetId == "custom") {
            current.model
        } else {
            preset.recommendedModel ?: preset.defaultModel ?: current.model
        }
        val nextTemperature = adapter.temperature?.let { range ->
            (current.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat())
                .coerceIn(range.min.toFloat(), range.max.toFloat())
        }
        update {
            it.copy(
                provider = AiSettingsKeys.PROVIDER_OPENAI,
                presetId = presetId,
                apiUrl = nextUrl,
                endpointId = endpointIdFor(adapter, nextUrl),
                model = nextModel,
                temperature = nextTemperature,
                // 与上游一致：流式是显式开关，换预设不会把它自动打开。
                stream = if (adapter.stream) current.stream else false,
                // 密钥属于服务商/站点：换预设后清掉正在输入的新密钥，旧保存密钥由
                // savedKeyApplies 按服务商+站点判断是否仍可用，不再复用给另一家。
                draftKey = "",
                clearSavedKey = false,
                suggestedModels = suggestedFor(adapter),
                models = emptyList(),
                modelsError = null,
                modelsErrorKind = null,
                testResult = null,
                notice = null,
            )
        }
        if (_state.value.effectiveKey.isNotBlank()) refreshModels()
    }

    fun selectEndpoint(endpointId: String) {
        val preset = AiProviderRegistry.preset(_state.value.presetId)
        val endpoint = preset.endpoints.firstOrNull { it.id == endpointId } ?: return
        update { it.copy(apiUrl = endpoint.baseUrl, endpointId = endpointId, testResult = null, notice = null) }
        if (_state.value.effectiveKey.isNotBlank()) refreshModels()
    }

    /** 改地址即时按 host 重算适配器 / 预设 / 建议模型 / 温度 / 流式，表单显示与测试保存保持一致。 */
    fun setApiUrl(value: String) {
        val current = _state.value
        if (current.provider == AiSettingsKeys.PROVIDER_GEMINI) return
        val inferred = AiProviderRegistry.inferProviderFromUrl(value)
        // 自定义预设即使填了已知站点地址也保留在表单上（地址的 host 仍决定适配器）。
        val resolvedPreset = if (current.presetId == "custom") "custom" else inferred
        val adapter = AiProviderRegistry.adapter(inferred)
        update {
            it.copy(
                apiUrl = value,
                presetId = resolvedPreset,
                endpointId = endpointIdFor(adapter, value),
                suggestedModels = suggestedFor(adapter),
                temperature = adapter.temperature?.let { range ->
                    (it.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat())
                        .coerceIn(range.min.toFloat(), range.max.toFloat())
                },
                stream = if (adapter.stream) it.stream else false,
                testResult = null,
                notice = null,
            )
        }
    }

    /** 地址输入完成后按当前地址刷新模型列表（表单已随输入更新）。 */
    fun onApiUrlCommitted() {
        if (_state.value.provider == AiSettingsKeys.PROVIDER_GEMINI) return
        refreshModels()
    }

    fun setDraftKey(value: String) {
        update { it.copy(draftKey = value, clearSavedKey = false, testResult = null, notice = null) }
    }

    fun clearSavedKey() {
        update { it.copy(draftKey = "", savedKey = "", clearSavedKey = true, testResult = null, notice = null) }
    }

    fun setModel(value: String) {
        update { it.copy(model = value, testResult = null, notice = null) }
    }

    fun setTemperature(value: Float) {
        update { it.copy(temperature = value, notice = null) }
    }

    fun setStream(enabled: Boolean) {
        update { it.copy(stream = enabled, notice = null) }
    }

    fun refreshModels() {
        val snapshot = _state.value
        val config = draftConfig(snapshot)
        if (config.apiKey.isBlank()) {
            update {
                it.copy(
                    models = emptyList(),
                    modelsLoading = false,
                    modelsError = "填写 API 密钥后可获取模型列表",
                    modelsErrorKind = AiErrorKind.CONFIG,
                    suggestedModels = suggestedFor(config.adapter),
                )
            }
            return
        }
        if (config.adapterId == "custom" && config.apiUrl.isBlank()) {
            update {
                it.copy(
                    models = emptyList(),
                    modelsLoading = false,
                    modelsError = "自定义服务需要填写接口地址",
                    modelsErrorKind = AiErrorKind.CONFIG,
                    suggestedModels = suggestedFor(config.adapter),
                )
            }
            return
        }
        if (!config.adapter.listsModels) {
            update {
                it.copy(
                    models = emptyList(),
                    modelsLoading = false,
                    modelsError = "该服务商不提供模型列表，请从建议模型中选择或手动输入",
                    modelsErrorKind = AiErrorKind.EMPTY,
                    suggestedModels = suggestedFor(config.adapter),
                )
            }
            return
        }
        val seq = ++modelsRequestSeq
        modelsJob?.cancel()
        update {
            it.copy(
                modelsLoading = true,
                modelsError = null,
                modelsErrorKind = null,
                suggestedModels = suggestedFor(config.adapter),
            )
        }
        modelsJob = viewModelScope.launch {
            val result = ai.listModels(config)
            if (seq != modelsRequestSeq) return@launch
            update {
                it.copy(
                    modelsLoading = false,
                    models = result.models.orEmpty(),
                    modelsError = if (result.ok) null else result.error,
                    modelsErrorKind = if (result.ok) null else result.errorKind,
                    suggestedModels = if (result.suggestedModels.isNotEmpty()) result.suggestedModels else it.suggestedModels,
                )
            }
        }
    }

    fun testConnection() {
        val snapshot = _state.value
        if (snapshot.testing) return
        if (!isConnectionReady(snapshot)) {
            update { it.copy(testResult = null, notice = "请先填写有效的模型与接口地址") }
            return
        }
        val config = draftConfig(snapshot)
        val seq = ++testRequestSeq
        update { it.copy(testing = true, testResult = null, notice = null) }
        viewModelScope.launch {
            val result = ai.testConnection(config)
            // 测试期间改了表单：旧连接的结果不能贴到新表单上。
            if (seq != testRequestSeq) return@launch
            update { it.copy(testing = false, testResult = result) }
        }
    }

    fun save() {
        val s = _state.value
        if (!isConnectionReady(s)) {
            update { it.copy(notice = "请先填写有效的模型与接口地址") }
            return
        }
        val config = draftConfig(s)
        val adapter = config.adapter
        val isGemini = s.provider == AiSettingsKeys.PROVIDER_GEMINI
        viewModelScope.launch {
            if (isGemini) {
                saveGemini(s)
            } else {
                saveOpenAi(s, config, adapter)
            }
        }
    }

    private suspend fun saveGemini(s: UiState) {
        val keyToWrite = when {
            s.clearSavedKey -> s.draftKey.trim()
            s.draftKey.isNotBlank() -> s.draftKey.trim()
            s.savedKey.isNotBlank() -> s.savedKey
            else -> ""
        }
        val modelToWrite = s.model.trim()
        val entries = LinkedHashMap<String, String>()
        entries[AiSettingsKeys.PROVIDER] = AiSettingsKeys.PROVIDER_GEMINI
        entries[AiSettingsKeys.PRESET] = "gemini"
        // 即使 key 为空也写 Gemini 槽：空串表示「明确没有 Gemini 密钥」，阻断旧单槽回退。
        entries[AiSettingsKeys.GEMINI_API_KEY] = keyToWrite
        entries[AiSettingsKeys.GEMINI_MODEL] = modelToWrite
        val clearLegacy = legacyGeminiKeyOnly
        if (clearLegacy) {
            // 旧单槽里的密钥/模型是 Gemini 的：迁走后清掉，免得切到 OpenAI 时被误用。
            entries[AiSettingsKeys.API_KEY] = ""
            entries[AiSettingsKeys.API_MODEL] = ""
        }
        settings.setAll(entries)
        if (clearLegacy) {
            // 旧绑定也清掉（属于 OpenAI 兼容侧）。
            settings.set(AiSettingsKeys.KEY_ENDPOINT, null)
        }
        geminiSavedKey = keyToWrite
        geminiModel = modelToWrite
        legacyGeminiKeyOnly = false
        if (clearLegacy) {
            openAiSavedKey = ""
            openAiSavedEndpoint = ""
        }
        val current = _state.value
        val sameDraft = current.provider == s.provider && current.presetId == s.presetId &&
            current.apiUrl == s.apiUrl && current.model == s.model && current.draftKey == s.draftKey &&
            current.clearSavedKey == s.clearSavedKey && current.temperature == s.temperature && current.stream == s.stream
        _state.value = current.copy(
            savedKey = keyToWrite,
            savedProvider = AiSettingsKeys.PROVIDER_GEMINI,
            savedKeyEndpoint = "",
            apiUrl = AiProviderRegistry.preset("gemini").baseUrl,
            draftKey = if (sameDraft) "" else current.draftKey,
            clearSavedKey = if (sameDraft) false else current.clearSavedKey,
            notice = if (sameDraft) "AI 设置已保存" else "AI 设置已保存（保存期间的新输入尚未保存）",
            dirty = !sameDraft,
        )
    }

    private suspend fun saveOpenAi(s: UiState, config: AiConnectionConfig, adapter: AiAdapter) {
        val effectiveUrl = when {
            s.presetId != "custom" && s.apiUrl.isBlank() -> AiProviderRegistry.preset(s.presetId).baseUrl
            else -> s.apiUrl.trim()
        }
        // 已保存密钥仍绑定在旧站点、这次又没输入新密钥时：保留旧密钥与旧绑定（用户把地址改回去
        // 还能用），只更新地址；解析层会因绑定不符而不把它发给新站点。
        val keepOldKeyUnbound = s.savedKey.isNotBlank() && !s.clearSavedKey &&
            s.draftKey.isBlank() && !s.savedKeyApplies &&
            s.provider == s.savedProvider && s.savedKeyEndpoint.isNotBlank()
        val writeKey = !keepOldKeyUnbound
        val keyToWrite = when {
            s.clearSavedKey -> s.draftKey.trim()
            s.draftKey.isNotBlank() -> s.draftKey.trim()
            s.savedKeyApplies -> s.savedKey
            else -> ""
        }
        val entries = LinkedHashMap<String, String>()
        entries[AiSettingsKeys.PROVIDER] = AiSettingsKeys.PROVIDER_OPENAI
        entries[AiSettingsKeys.PRESET] = s.presetId
        entries[AiSettingsKeys.API_URL] = effectiveUrl
        if (writeKey) entries[AiSettingsKeys.API_KEY] = keyToWrite
        entries[AiSettingsKeys.API_MODEL] = s.model.trim()
        // 密钥绑定站点：换地址保存后旧密钥不再被读到（清掉绑定时同时清掉旧密钥绑定）。
        val bindsEndpoint = writeKey && keyToWrite.isNotBlank()
        if (bindsEndpoint) {
            entries[AiSettingsKeys.KEY_ENDPOINT] = AiConnectionResolver.openAIEndpointOf(effectiveUrl)
        } else if (keepOldKeyUnbound) {
            // 旧版密钥可能没有绑定：保留它时把绑定补成旧站点，防止解析层把「无绑定」当成
            // 旧数据而放行到新地址。
            entries[AiSettingsKeys.KEY_ENDPOINT] = s.savedKeyEndpoint
        }
        if (adapter.temperature != null && s.temperature != null) {
            entries[AiSettingsKeys.TEMPERATURE] = String.format(java.util.Locale.US, "%.2f", s.temperature)
        } else {
            entries[AiSettingsKeys.TEMPERATURE] = ""
        }
        entries[AiSettingsKeys.STREAM] = if (adapter.stream) s.stream.toString() else "false"
        settings.setAll(entries)
        if (!bindsEndpoint && !keepOldKeyUnbound) {
            // 清除 / 无密钥时不保留旧站点绑定。放在 setAll 之后单独删，避免中间态出现
            // 「有密钥但没有绑定」而被别的读取方当成旧版数据放行。
            settings.set(AiSettingsKeys.KEY_ENDPOINT, null)
        }
        if (entries[AiSettingsKeys.TEMPERATURE].isNullOrEmpty()) {
            settings.set(AiSettingsKeys.TEMPERATURE, null)
        }

        val nextSavedKey = if (writeKey) keyToWrite else s.savedKey
        val nextSavedEndpoint = when {
            !writeKey -> s.savedKeyEndpoint
            keyToWrite.isNotBlank() -> AiConnectionResolver.openAIEndpointOf(effectiveUrl)
            else -> ""
        }
        openAiSavedKey = nextSavedKey
        openAiSavedEndpoint = nextSavedEndpoint
        openAiForm = OpenAiForm(
            presetId = s.presetId,
            apiUrl = effectiveUrl,
            endpointId = endpointIdFor(adapter, effectiveUrl),
            model = s.model.trim(),
            temperature = s.temperature,
            stream = s.stream,
            draftKey = "",
        )
        val current = _state.value
        val sameDraft = current.provider == s.provider && current.presetId == s.presetId &&
            current.apiUrl == s.apiUrl && current.model == s.model && current.draftKey == s.draftKey &&
            current.clearSavedKey == s.clearSavedKey && current.temperature == s.temperature && current.stream == s.stream
        _state.value = current.copy(
            // 保存期间又改了地址：保留新输入，别被本次保存的地址盖回去。
            apiUrl = if (sameDraft) effectiveUrl else current.apiUrl,
            endpointId = if (sameDraft) endpointIdFor(adapter, effectiveUrl) else current.endpointId,
            savedKey = nextSavedKey,
            savedProvider = AiSettingsKeys.PROVIDER_OPENAI,
            savedKeyEndpoint = nextSavedEndpoint,
            draftKey = if (sameDraft) "" else current.draftKey,
            clearSavedKey = if (sameDraft) false else current.clearSavedKey,
            notice = if (sameDraft) "AI 设置已保存" else "AI 设置已保存（保存期间的新输入尚未保存）",
            dirty = !sameDraft,
        )
    }

    private fun update(transform: (UiState) -> UiState) {
        val previous = _state.value
        val next = transform(previous)
        val identityChanged = next.provider != previous.provider ||
            next.presetId != previous.presetId ||
            next.apiUrl != previous.apiUrl ||
            next.draftKey != previous.draftKey ||
            next.clearSavedKey != previous.clearSavedKey
        val connectionChanged = identityChanged ||
            next.model != previous.model ||
            next.temperature != previous.temperature ||
            next.stream != previous.stream
        var adjusted = next
        if (connectionChanged) {
            // 表单改了指纹不同的连接：作废在途的连接测试；模型列表属于旧连接，也一起清掉，
            // 避免旧服务商的列表/测试结果贴到新表单上（上游 useAiModels/useAiConnectionTest 同义）。
            testRequestSeq += 1
            if (identityChanged) {
                modelsRequestSeq += 1
                modelsJob?.cancel()
                modelsJob = null
                adjusted = next.copy(
                    models = emptyList(),
                    modelsLoading = false,
                    modelsError = null,
                    modelsErrorKind = null,
                )
            }
            adjusted = adjusted.copy(testing = false, testResult = null)
        }
        _state.value = adjusted.copy(dirty = previous.dirty || connectionChanged)
    }
}
