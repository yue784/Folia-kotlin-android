package dev.folia.player.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.ai.AiProtocol
import dev.folia.domain.ai.AiProviderRegistry
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import java.util.Locale

/**
 * 设置 → 连接 → AI 服务（复刻上游 `AiProviderSettings.tsx`）：
 * 服务商预设 + 站点 + 接口地址 + 密钥（已保存占位 / 清除）+ 模型选择与手动输入 +
 * 温度 / 流式 + 连接测试 + 保存。
 */
@Composable
fun AiServiceSettingsSection(viewModel: AiServiceViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors
    // 表单显示的预设按上游 resolveAiProviderPreset；请求形态按地址 host 推断的适配器。
    val resolved = AiConnectionResolver.resolveForm(
        provider = state.provider,
        presetId = state.presetId,
        apiUrl = state.apiUrl,
        apiKey = state.effectiveKey,
        model = state.model,
        temperature = state.temperature?.toDouble(),
        stream = state.stream,
    )
    val preset = AiProviderRegistry.preset(resolved.presetId)
    val adapter = resolved.adapter
    val retiredHint = adapter.retiredHint(state.model)
    val alwaysThinks = adapter.alwaysThinks(state.model)
    val connectionReady = viewModel.isConnectionReady(state)
    val siteMatched = preset.endpoints.firstOrNull {
        AiConnectionResolver.requestAddressOf(it.baseUrl) == AiConnectionResolver.requestAddressOf(resolved.apiUrl)
    }
    val unlistedSite = state.provider != "gemini" && preset.endpoints.size > 1 &&
        resolved.apiUrl.isNotBlank() && siteMatched == null

    val presetLabel: (String) -> String = { id ->
        when (id) {
            "custom" -> "自定义（OpenAI 兼容）"
            else -> AiProviderRegistry.preset(id).label
        }
    }
    val presetOptions = AiProviderRegistry.presets.map { FoliaSelectOption(it.id, presetLabel(it.id)) }

    FoliaSettingsGroup(title = "AI 服务", first = true) {
        FoliaSettingBlock(
            title = "服务商",
            subtitle = "选择预设会带出默认站点与推荐模型；接口地址的域名会决定实际请求协议与适配器",
            first = true,
        ) {
            FoliaSelect(
                value = state.presetId,
                options = presetOptions,
                onSelect = viewModel::selectPreset,
                modifier = Modifier.fillMaxWidth(),
                enabled = state.loaded,
            )
        }

        if (state.provider != "gemini" && preset.endpoints.size > 1) {
            FoliaSettingBlock(title = "站点") {
                val options = buildList {
                    if (unlistedSite) add(FoliaSelectOption("__unlisted__", "当前地址 · ${resolved.apiUrl}"))
                    addAll(preset.endpoints.map { endpoint ->
                        FoliaSelectOption(endpoint.id, "${endpointLabel(endpoint.id)} · ${endpoint.baseUrl}")
                    })
                }
                FoliaSelect(
                    value = if (unlistedSite) "__unlisted__" else siteMatched?.id ?: state.endpointId,
                    options = options,
                    onSelect = { id -> if (id != "__unlisted__") viewModel.selectEndpoint(id) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        FoliaSettingBlock(
            title = "接口地址",
            subtitle = when {
                state.provider == "gemini" -> "Gemini 使用 Google Generative Language 原生接口（Base URL）"
                state.presetId == "custom" -> "OpenAI 兼容服务的 Base URL 或完整 /chat/completions 地址（必填）"
                else -> "默认 ${preset.baseUrl}；可填 Base URL 或完整 /chat/completions 地址"
            },
        ) {
            if (state.provider == "gemini") {
                Text(
                    text = state.apiUrl,
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                )
            } else {
                FoliaTextField(
                    value = state.apiUrl,
                    onValueChange = viewModel::setApiUrl,
                    placeholder = preset.baseUrl.ifEmpty { "https://api.example.com/v1" },
                    keyboardType = KeyboardType.Uri,
                )
                Row(
                    modifier = Modifier.padding(top = FoliaSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FoliaTextButton(
                        text = "刷新模型列表",
                        onClick = viewModel::onApiUrlCommitted,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 6.dp,
                    )
                    Text(
                        text = "地址按域名即时生效；点一下按当前地址刷新模型列表",
                        color = colors.textTertiary,
                        fontSize = FoliaType.hint,
                    )
                }
            }
        }

        FoliaSettingBlock(
            title = "API 密钥",
            subtitle = when {
                state.hasSavedKey && state.draftKey.isBlank() -> "已保存密钥（不在此回显）；输入新密钥可替换，或点「清除」删除"
                state.savedKey.isNotBlank() && !state.savedKeyApplies -> "已保存的密钥属于其它服务商 / 站点，当前地址不会使用它；改回原地址可恢复，或输入新密钥"
                else -> "只保存在本机设置里，界面上不回显"
            },
        ) {
            FoliaTextField(
                value = state.draftKey,
                onValueChange = viewModel::setDraftKey,
                placeholder = if (state.hasSavedKey) "已保存（留空保持不变）" else "sk-…",
                isPassword = true,
                keyboardType = KeyboardType.Password,
            )
            if (state.hasSavedKey || state.clearSavedKey) {
                Row(
                    modifier = Modifier.padding(top = FoliaSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.clearSavedKey) {
                        Text("已清除保存的密钥（保存后生效）", color = colors.warn, fontSize = FoliaType.hint)
                    } else {
                        FoliaTextButton(
                            text = "清除已保存密钥",
                            onClick = viewModel::clearSavedKey,
                            color = colors.textSecondary,
                            container = colors.fill,
                            horizontalPadding = 10.dp,
                            verticalPadding = 5.dp,
                        )
                    }
                }
            }
        }

        FoliaSettingBlock(
            title = "模型",
            subtitle = if (state.modelsLoading) "正在获取模型列表…" else when {
                state.modelsError != null -> "模型列表不可用：${state.modelsError}（可直接手动输入）"
                state.models.isNotEmpty() -> "已获取 ${state.models.size} 个模型，也可手动输入"
                else -> "可点下方「刷新模型列表」，或直接手动输入模型名"
            },
        ) {
            val modelOptions = buildModelOptions(state.models, state.suggestedModels, state.model)
            if (modelOptions.isNotEmpty()) {
                FoliaSelect(
                    value = state.model,
                    options = modelOptions,
                    onSelect = viewModel::setModel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (adapter.listsModels) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = FoliaSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FoliaTextButton(
                        text = if (state.modelsLoading) "获取中…" else "刷新模型列表",
                        onClick = viewModel::refreshModels,
                        enabled = !state.modelsLoading,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 6.dp,
                    )
                }
            }
            FoliaTextField(
                value = state.model,
                onValueChange = viewModel::setModel,
                modifier = Modifier.padding(top = FoliaSpacing.sm),
                placeholder = preset.defaultModel ?: "手动输入模型名",
            )
            if (retiredHint != null) {
                Text(
                    text = "模型「${state.model}」已退役，建议改用 $retiredHint",
                    color = colors.warn,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.padding(top = FoliaSpacing.xs),
                )
            }
            if (alwaysThinks) {
                Text(
                    text = "该模型无法关闭思考，生成请求会自动为思考预留输出预算",
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.padding(top = FoliaSpacing.xs),
                )
            }
        }

        val temperatureRange = adapter.temperature
        if (temperatureRange != null) {
            FoliaSettingRow(
                title = "温度",
                subtitle = String.format(
                    Locale.US,
                    "%.2f（范围 %.2f–%.2f）；越低越稳，越高越发散",
                    state.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat(),
                    temperatureRange.min,
                    temperatureRange.max,
                ),
                sub = true,
                stacked = true,
            ) {
                FoliaSlider(
                    value = state.temperature ?: AiConnectionResolver.DEFAULT_TEMPERATURE.toFloat(),
                    onValueChange = viewModel::setTemperature,
                    valueRange = temperatureRange.min.toFloat()..temperatureRange.max.toFloat(),
                )
            }
        }

        if (adapter.stream) {
            FoliaSettingRow(
                title = "流式响应",
                subtitle = "请求时开启 stream；长回答会边生成边回传（连接测试同样走这条路径）",
                sub = true,
            ) {
                FoliaToggle(checked = state.stream, onCheckedChange = viewModel::setStream)
            }
        }

        FoliaSettingRow(
            title = "连接测试",
            subtitle = "用当前表单里的配置发送一句 hello，验证密钥、地址、模型与请求参数是否真的可用",
            sub = true,
        ) {
            FoliaTextButton(
                text = if (state.testing) "测试中…" else "测试连接",
                onClick = viewModel::testConnection,
                enabled = state.loaded && !state.testing && connectionReady,
                color = colors.onAccent,
                container = colors.accent,
                horizontalPadding = 14.dp,
                verticalPadding = 7.dp,
            )
        }

        state.testResult?.let { result ->
            FoliaSettingRow(
                title = when {
                    !result.ok -> "连接失败"
                    !result.text.isNullOrBlank() -> "连接成功"
                    result.emptyReason == "reasoning" -> "连接成功（回复为空：输出预算花在思考上）"
                    else -> "连接成功（回复为空）"
                },
                subtitle = buildString {
                    append("耗时 ${result.durationMs} ms")
                    result.status?.let { append(" · HTTP $it") }
                    result.model?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    result.emptyReason?.let { append(" · 空响应原因：$it") }
                },
                sub = true,
                stacked = true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = FoliaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = when {
                            !result.ok -> result.error.orEmpty()
                            !result.text.isNullOrBlank() -> "模型回复：${result.text}"
                            result.emptyReason == "reasoning" ->
                                "接口与参数已通过，只是这次回复没有文本（预算被思考占用）；可正常使用或换一个不思考的模型"
                            else -> "接口与参数已通过，但模型没有返回文本"
                        },
                        color = if (result.ok) colors.ok else colors.error,
                        fontSize = FoliaType.hint,
                    )
                }
            }
        }

        FoliaSettingRow(
            title = "保存 AI 设置",
            subtitle = state.notice ?: if (connectionReady) {
                "AI 歌词分词、AI 主题生成与连接测试都使用这份连接"
            } else {
                "请先填写有效的模型与接口地址"
            },
            sub = true,
        ) {
            FoliaTextButton(
                text = if (state.dirty) "保存" else "已保存",
                onClick = viewModel::save,
                enabled = state.loaded && state.dirty && connectionReady,
                color = colors.onAccent,
                container = colors.accent,
                horizontalPadding = 14.dp,
                verticalPadding = 7.dp,
            )
        }
    }
}

private fun endpointLabel(id: String): String = when (id) {
    "cn" -> "国内"
    "global" -> "国际"
    "singapore" -> "新加坡"
    "us" -> "美国"
    "hongkong" -> "中国香港"
    else -> "默认"
}

private fun buildModelOptions(
    models: List<dev.folia.domain.repository.AiModelInfo>,
    suggested: List<String>,
    current: String,
): List<FoliaSelectOption> {
    val out = LinkedHashMap<String, String>()
    // 与上游 AiModelPicker 一致：空模型显示「默认 / 请选择」；手输模型不在列表里也作为当前项显示，
    // 不能让下拉回退到第一条建议、看起来像已经选了别的模型。
    if (current.isBlank()) out[""] = "默认 / 请选择"
    if (current.isNotBlank()) out[current] = current
    suggested.forEach { id -> if (id.isNotBlank()) out.putIfAbsent(id, id) }
    models.forEach { model ->
        val label = if (model.name.isNotBlank() && model.name != model.id) "${model.name} · ${model.id}" else model.id
        out.putIfAbsent(model.id, label)
    }
    return out.map { (id, label) -> FoliaSelectOption(id, label) }
}
