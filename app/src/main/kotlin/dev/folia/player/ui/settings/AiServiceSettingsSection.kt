package dev.folia.player.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.segmentation.AiServiceSettings
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 设置 → 连接 → AI 服务（对应上游 `AiProviderSettings.tsx` 的最小可用子集）。
 *
 * 三项共用一份 OpenAI 兼容连接（接口地址 / API 密钥 / 模型），歌词页的「AI 自动断句」
 * 就读这三项。字段先落到本地草稿，按「保存」才写进 DataStore——逐字写会在输入过程中
 * 触发设置流回写、打断输入框的光标。
 */
@Composable
fun AiServiceSettingsSection(
    values: Map<String, String>,
    onSet: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    val savedUrl = values[AiServiceSettings.API_URL].orEmpty()
    val savedKey = values[AiServiceSettings.API_KEY].orEmpty()
    val savedModel = values[AiServiceSettings.API_MODEL].orEmpty()

    var apiUrl by remember(savedUrl) { mutableStateOf(savedUrl) }
    var apiKey by remember(savedKey) { mutableStateOf(savedKey) }
    var model by remember(savedModel) { mutableStateOf(savedModel) }
    val dirty = apiUrl.trim() != savedUrl || apiKey.trim() != savedKey || model.trim() != savedModel

    FoliaSettingsGroup(title = "AI 服务", first = true) {
        FoliaSettingRow(
            title = "接口地址",
            subtitle = "OpenAI 兼容接口的地址：填基础地址（如 https://api.openai.com/v1）或完整的 /chat/completions 地址；留空用 OpenAI 官方地址",
            sub = true,
            stacked = true,
        ) {
            FoliaTextField(
                value = apiUrl,
                onValueChange = { apiUrl = it },
                placeholder = AiServiceSettings.DEFAULT_API_URL,
                keyboardType = KeyboardType.Uri,
            )
        }
        FoliaSettingRow(
            title = "API 密钥",
            subtitle = "只保存在本机设置里，界面上不回显。DeepSeek / 通义千问 / OpenRouter / Ollama 等兼容服务都填各自平台的密钥",
            sub = true,
            stacked = true,
        ) {
            FoliaTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                placeholder = "sk-…",
                isPassword = true,
                keyboardType = KeyboardType.Password,
            )
        }
        FoliaSettingRow(
            title = "模型",
            subtitle = "留空用默认模型。不同服务商的模型名不同（如 deepseek-chat），以服务商文档为准",
            sub = true,
            stacked = true,
        ) {
            FoliaTextField(
                value = model,
                onValueChange = { model = it },
                placeholder = AiServiceSettings.DEFAULT_MODEL,
            )
        }
        FoliaSettingRow(
            title = "保存 AI 设置",
            subtitle = "歌词页的「AI 自动断句」使用这份连接；改完记得保存。",
            sub = true,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaTextButton(
                    text = if (dirty) "保存" else "已保存",
                    onClick = {
                        onSet(AiServiceSettings.API_URL, apiUrl.trim())
                        onSet(AiServiceSettings.API_KEY, apiKey.trim())
                        onSet(AiServiceSettings.API_MODEL, model.trim())
                    },
                    enabled = dirty,
                    color = colors.onAccent,
                    container = colors.accent,
                    horizontalPadding = 14.dp,
                    verticalPadding = 7.dp,
                )
            }
        }
    }
}
