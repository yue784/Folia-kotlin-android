package dev.folia.player.ui.tone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.TonePreset
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.roundToInt

/**
 * 简单层：无状态面板。只接收当前配方和"发意图"的函数，
 * 不持有状态、不 import ViewModel/存储/引擎——因此可独立预览与复用。
 */
@Composable
internal fun SimpleTonePanel(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    onOpenAdvanced: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthPercent = prescription.widthPercent.coerceIn(
        ToneLimits.WIDTH_PERCENT.first,
        ToneLimits.WIDTH_PERCENT.last,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 十段图形均衡放在最上面：这是"调 EQ"最常用的入口，
        // 不该藏在「高级 → 参数曲线」里。下面是音调 / 宽度 / 前级这些整体音色。
        GraphicEqPanel(prescription = prescription, onEdit = onEdit)

        ToneSection(
            title = "原声直通",
            supporting = "开启后整条 DSP 链不参与，输出逐位等于原文件。调整任一参数会自动关闭直通。",
        ) {
            ToneToggleRow(
                title = "直通",
                supporting = if (prescription.passthrough) "当前不处理" else "当前处理中",
                checked = prescription.passthrough,
                onCheckedChange = { onEdit(ToneEdit.SetPassthrough(it)) },
            )
        }

        ToneSection(
            title = "出厂预设",
            supporting = "一键套用；之后仍可继续微调，预设只是配方模板。",
        ) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                TonePreset.entries.forEach { preset ->
                    FoliaButton(
                        text = preset.label,
                        onClick = { onEdit(ToneEdit.ApplyPreset(preset)) },
                    )
                }
            }
        }

        ToneSection(
            title = "音调",
            supporting = "低频/高频 shelf，0 dB 不改变声音；调任一滑块自动关闭直通。",
        ) {
            ToneSliderRow(
                label = "低音",
                valueText = formatDb(prescription.bassDb),
                value = prescription.bassDb,
                valueRange = ToneLimits.BASS_DB,
                onChange = { onEdit(ToneEdit.SetBassDb(it)) },
            )
            ToneSliderRow(
                label = "高音",
                valueText = formatDb(prescription.trebleDb),
                value = prescription.trebleDb,
                valueRange = ToneLimits.TREBLE_DB,
                onChange = { onEdit(ToneEdit.SetTrebleDb(it)) },
            )
        }

        ToneSection(
            title = "交叉馈送",
            supporting = "把对侧中低频少量混入本侧，缓解耳机听感的头中效应；0 为关闭。",
        ) {
            ToneSliderRow(
                label = "强度",
                valueText = formatPercent((prescription.crossfeed * 100f).roundToInt()),
                value = prescription.crossfeed,
                valueRange = ToneLimits.CROSSFEED,
                onChange = { onEdit(ToneEdit.SetCrossfeed(it)) },
            )
        }

        ToneSection(
            title = "立体声宽度",
            supporting = "100% 为原始声场，200% 更宽，0% 收成单声道。高级层看到的是同一个值。",
        ) {
            ToneSliderRow(
                label = "宽度",
                valueText = formatPercent(widthPercent),
                value = widthPercent.toFloat(),
                valueRange = ToneLimits.WIDTH_PERCENT.first.toFloat()..ToneLimits.WIDTH_PERCENT.last.toFloat(),
                onChange = { onEdit(ToneEdit.SetWidthPercent(it.roundToInt())) },
            )
        }

        ToneSection(
            title = "前级增益",
            supporting = "整体电平微调；正增益可能削波，建议配合 ReplayGain 使用。",
        ) {
            ToneSliderRow(
                label = "前级",
                valueText = formatDb(prescription.preampDb),
                value = prescription.preampDb,
                valueRange = ToneLimits.PREAMP_DB,
                onChange = { onEdit(ToneEdit.SetPreampDb(it)) },
            )
        }

        ToneSection(title = "高级层") {
            Text(
                text = "PEQ 共 ${prescription.peq.size} 段，其中 ${prescription.peq.count { it.enabled }} 段启用。",
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                color = FoliaTheme.colors.textSecondary,
            )
            FoliaButton(text = "去高级层逐段调整", onClick = onOpenAdvanced)
        }
    }
}
