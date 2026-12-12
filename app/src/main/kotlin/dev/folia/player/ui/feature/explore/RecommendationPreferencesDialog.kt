package dev.folia.player.ui.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.RecommendationPreference
import dev.folia.domain.model.RecommendationPreferencesEditor
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 推荐偏好面板。
 *
 * 一套渲染同时服务两种来源：平台声明的偏好（[PreferencesUiState.fromPlatform]）与本端偏好。
 * 类型只有「选项式」和「滑杆式」两种，平台以后加第三种时会被 [RecommendationPreferencesEditor]
 * 丢掉——不认识的项不显示、也不回写，比显示一个控件却存不上去好。
 */
@Composable
fun RecommendationPreferencesDialog(
    state: PreferencesUiState,
    onSave: (Map<String, PreferenceValue>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val draft = remember(state.items) {
        mutableStateMapOf<String, PreferenceValue>().apply {
            state.items.forEach { item ->
                put(
                    item.key,
                    when (item) {
                        is RecommendationPreference.Choice -> PreferenceValue.Text(item.value)
                        is RecommendationPreference.Ratio -> PreferenceValue.Number(item.value)
                    },
                )
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(FoliaRadius.window))
                .padding(FoliaSpacing.lg),
        ) {
            Text(
                text = if (state.fromPlatform) "推荐偏好 · 平台" else "推荐偏好 · 本机",
                color = colors.primary,
                fontSize = FoliaType.rowEmphasis,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(FoliaSpacing.xs))
            Text(
                text = state.note ?: "调整探索页的推荐口味。",
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
            )
            Spacer(Modifier.height(FoliaSpacing.md))

            if (state.loading) {
                Text("正在读取偏好…", color = colors.textTertiary, fontSize = FoliaType.row)
            } else {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
                ) {
                    state.items.forEach { item ->
                        when (item) {
                            is RecommendationPreference.Choice -> ChoiceRow(
                                item = item,
                                value = (draft[item.key] as? PreferenceValue.Text)?.value ?: item.value,
                                onSelect = { draft[item.key] = PreferenceValue.Text(it) },
                            )

                            is RecommendationPreference.Ratio -> RatioRow(
                                item = item,
                                value = (draft[item.key] as? PreferenceValue.Number)?.value ?: item.value,
                                onChange = { draft[item.key] = PreferenceValue.Number(it) },
                            )
                        }
                    }
                }
            }

            if (state.message != null) {
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(state.message, color = colors.accent, fontSize = FoliaType.hint)
            }

            Spacer(Modifier.height(FoliaSpacing.md))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FoliaTextButton(text = "恢复默认", onClick = onReset, enabled = !state.saving)
                Spacer(Modifier.weight(1f))
                FoliaTextButton(text = "取消", onClick = onDismiss)
                FoliaTextButton(
                    text = if (state.saving) "保存中…" else "保存",
                    enabled = !state.saving && !state.loading,
                    onClick = {
                        val changes = RecommendationPreferencesEditor.changes(state.items, draft)
                        onSave(changes)
                    },
                    color = colors.onAccent,
                    container = colors.accent,
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    item: RecommendationPreference.Choice,
    value: String,
    onSelect: (String) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        Text(item.label, color = colors.primary, fontSize = FoliaType.row)
        Spacer(Modifier.height(FoliaSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            item.options.forEach { option ->
                val active = option.value == value
                Text(
                    text = option.label,
                    color = if (active) colors.onAccent else colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(if (active) colors.accent else colors.fill2)
                        .foliaClickable { onSelect(option.value) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun RatioRow(
    item: RecommendationPreference.Ratio,
    value: Float,
    onChange: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(item.label, color = colors.primary, fontSize = FoliaType.row)
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    value <= item.min + (item.max - item.min) * 0.34f -> "少"
                    value >= item.min + (item.max - item.min) * 0.66f -> "多"
                    else -> "默认"
                },
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = item.min..item.max,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
