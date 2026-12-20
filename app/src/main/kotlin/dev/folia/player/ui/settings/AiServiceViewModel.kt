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
import dev.folia.domain.repository.AiModelInfo
import dev.folia.domain.repository.AiServiceRepository
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置 → 连接 → AI 服务的表单控制器（对应上游 `AiProviderSettings.tsx` + `useAiModels.ts`）。
 *
 * 草稿先留在本地，点「保存」才写设置；连接测试与模型列表用草稿值（不必先保存），
 * 这样用户能先验证再落盘。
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
        val clearSavedKey: Boolean = false,
        val model: String = "",
        val temperature: Float? = null,
        val stream: Boolean = true,
        val models: List<AiModelInfo> = emptyList(),
        val modelsLoading: Boolean = false,
        val modelsError: String? = null,
        val suggestedModels: List<String> = emptyList(),
        val testing: Boolean = false,
        val testResult: AiConnectionTestResult? = null,
        val notice: String? = null,
        val dirty: Boolean = false,
    ) {
        val hasSavedKey: Boolean get() = savedKey.isNotBlank() && !clearSavedKey
        val effectiveKey: String get() = draftKey.trim().ifBlank { if (clearSavedKey) "" else savedKey }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var modelsJob: Job? = null
    private var modelsRequestSeq = 0

    init {
        viewModelScope.launch {
            val values = settings.values.first()
            val config = AiConnectionResolver.resolve(values)
            val adapter = config.adapter
            val endpointId = adapter.endpoints.firstOrNull { it.baseUrl == config.apiUrl }?.id ?: "default"
            _state.value = UiState(
                loaded = true,
                provider = config.provider,
                presetId = config.presetId,
                apiUrl = when {
                    config.protocol == AiProtocol.GEMINI -> adapter.baseUrl
                    // 已列出的预设地址为空时显示并沿用它的默认站点；custom 才要求手填。
                    config.apiUrl.isNotBlank() || config.presetId == "custom" -> config.apiUrl
                    else -> AiProviderRegistry.preset(config.presetId).baseUrl
                },
                endpointId = endpointId,
                savedKey = config.apiKey,
                model = config.model,
                temperature = adapter.temperature?.let { range ->
                    (config.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE)
                        .toFloat().coerceIn(range.min.toFloat(), range.max.toFloat())
                },
                stream = config.stream,
                suggestedModels = suggestedFor(adapter),
                dirty = false,
            )
        }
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
        val config = AiConnectionResolver.resolveForm(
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
        return config
    }

    fun selectPreset(presetId: String) {
        val preset = AiProviderRegistry.preset(presetId)
        val current = _state.value
        val isGemini = preset.protocol == AiProtocol.GEMINI
        val nextUrl = when {
            isGemini -> preset.baseUrl
            presetId == "custom" -> current.apiUrl
            else -> preset.baseUrl
        }
        val nextModel = when {
            presetId == "custom" && current.model.isNotBlank() && current.presetId == "custom" -> current.model
            preset.recommendedModel != null -> preset.recommendedModel!!
            preset.defaultModel != null -> preset.defaultModel!!
            else -> current.model
        }
        val adapter = AiProviderRegistry.adapter(presetId)
        val nextTemperature = adapter.temperature?.let { range ->
            (current.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat())
                .coerceIn(range.min.toFloat(), range.max.toFloat())
        }
        update {
            it.copy(
                provider = if (isGemini) AiSettingsKeys.PROVIDER_GEMINI else AiSettingsKeys.PROVIDER_OPENAI,
                presetId = presetId,
                apiUrl = nextUrl,
                endpointId = preset.endpoints.firstOrNull()?.id ?: "default",
                model = nextModel,
                temperature = nextTemperature,
                // 与上游一致：流式是显式开关，换预设不会把它自动打开。
                stream = if (adapter.stream) current.stream else false,
                suggestedModels = suggestedFor(adapter),
                models = emptyList(),
                modelsError = null,
                testResult = null,
                notice = null,
            )
        }
        refreshModels()
    }

    fun selectEndpoint(endpointId: String) {
        val preset = AiProviderRegistry.preset(_state.value.presetId)
        val endpoint = preset.endpoints.firstOrNull { it.id == endpointId } ?: return
        update { it.copy(apiUrl = endpoint.baseUrl, endpointId = endpointId, testResult = null, notice = null) }
        refreshModels()
    }

    fun setApiUrl(value: String) {
        update { it.copy(apiUrl = value, testResult = null, notice = null) }
    }

    fun onApiUrlCommitted() {
        val current = _state.value
        if (current.provider == "gemini") return
        val inferred = AiProviderRegistry.inferProviderFromUrl(current.apiUrl)
        // 与上游一致：自定义预设即使填了已知站点地址也保留在表单上（地址的 host 仍决定适配器）。
        val resolvedPreset = if (current.presetId == "custom") "custom" else inferred
        if (resolvedPreset != current.presetId && AiProviderRegistry.adapterOrNull(inferred) != null) {
            val adapter = AiProviderRegistry.adapter(inferred)
            update {
                it.copy(
                    presetId = resolvedPreset,
                    endpointId = adapter.endpoints.firstOrNull { ep -> ep.baseUrl == it.apiUrl.trim() }?.id ?: "default",
                    suggestedModels = suggestedFor(adapter),
                    temperature = adapter.temperature?.let { range ->
                        (it.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat())
                            .coerceIn(range.min.toFloat(), range.max.toFloat())
                    } ?: null,
                    stream = if (adapter.stream) it.stream else false,
                )
            }
        }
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
            update { it.copy(models = emptyList(), modelsError = "填写 API 密钥后可获取模型列表", suggestedModels = suggestedFor(config.adapter)) }
            return
        }
        if (config.adapterId == "custom" && config.apiUrl.isBlank()) {
            update { it.copy(models = emptyList(), modelsError = "自定义服务需要填写接口地址", suggestedModels = suggestedFor(config.adapter)) }
            return
        }
        val seq = ++modelsRequestSeq
        modelsJob?.cancel()
        update { it.copy(modelsLoading = true, modelsError = null, suggestedModels = suggestedFor(config.adapter)) }
        modelsJob = viewModelScope.launch {
            val result = ai.listModels(config)
            if (seq != modelsRequestSeq) return@launch
            update {
                it.copy(
                    modelsLoading = false,
                    models = result.models.orEmpty(),
                    modelsError = if (result.ok) null else result.error,
                    suggestedModels = if (result.suggestedModels.isNotEmpty()) result.suggestedModels else it.suggestedModels,
                )
            }
        }
    }

    fun testConnection() {
        val snapshot = _state.value
        if (snapshot.testing) return
        val config = draftConfig(snapshot)
        update { it.copy(testing = true, testResult = null, notice = null) }
        viewModelScope.launch {
            val result = ai.testConnection(config)
            update { it.copy(testing = false, testResult = result) }
        }
    }

    fun save() {
        val s = _state.value
        val config = draftConfig(s)
        val adapter = config.adapter
        val keyToWrite = when {
            s.clearSavedKey || s.savedKey.isBlank() -> s.draftKey.trim()
            s.draftKey.isNotBlank() -> s.draftKey.trim()
            else -> s.savedKey
        }
        val entries = LinkedHashMap<String, String>()
        entries[AiSettingsKeys.PROVIDER] = s.provider
        entries[AiSettingsKeys.PRESET] = if (s.provider == "gemini") "gemini" else s.presetId
        entries[AiSettingsKeys.API_URL] = when {
            s.provider == "gemini" -> adapter.baseUrl
            s.presetId != "custom" && s.apiUrl.isBlank() -> AiProviderRegistry.preset(s.presetId).baseUrl
            else -> s.apiUrl.trim()
        }
        entries[AiSettingsKeys.API_KEY] = keyToWrite
        entries[AiSettingsKeys.API_MODEL] = s.model.trim()
        if (adapter.temperature != null && s.temperature != null) {
            entries[AiSettingsKeys.TEMPERATURE] = String.format(java.util.Locale.US, "%.2f", s.temperature)
        } else {
            entries.remove(AiSettingsKeys.TEMPERATURE)
        }
        entries[AiSettingsKeys.STREAM] = if (adapter.stream) (s.stream).toString() else "false"
        viewModelScope.launch {
            settings.setAll(entries)
            if (adapter.temperature == null) settings.set(AiSettingsKeys.TEMPERATURE, null)
            _state.value = _state.value.copy(
                savedKey = keyToWrite,
                draftKey = "",
                clearSavedKey = false,
                notice = "AI 设置已保存",
                dirty = false,
            )
        }
    }

    private fun update(transform: (UiState) -> UiState) {
        val previous = _state.value
        val next = transform(previous)
        val dirty = next.provider != previous.provider ||
            next.presetId != previous.presetId ||
            next.apiUrl != previous.apiUrl ||
            next.draftKey != previous.draftKey ||
            next.clearSavedKey != previous.clearSavedKey ||
            next.model != previous.model ||
            next.temperature != previous.temperature ||
            next.stream != previous.stream
        _state.value = next.copy(dirty = previous.dirty || dirty)
    }
}
