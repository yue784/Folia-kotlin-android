package dev.folia.player.ui.tone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.MonoMode
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 高级层：同样是无状态面板，与简单层共享 [Prescription]。
 * 宽度在这里再出现一次不是重复，而是"同一份状态的两个投影"的现场证明。
 */
@Composable
internal fun AdvancedTonePanel(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ToneSection(
            title = "立体声宽度",
            supporting = "与简单层是同一个字段：在任一层改，另一层立即同步。",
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
            title = "频率响应",
            supporting = "曲线即引擎实际频响。拖动圆点改该段的频率与增益；默认 20Hz–20kHz 对数轴，±24dB。",
        ) {
            EqCurveEditor(prescription = prescription, onEdit = onEdit)
        }

        val colors = FoliaTheme.colors
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Text(
                text = "参数均衡 (PEQ)",
                fontSize = FoliaType.groupTitle,
                lineHeight = FoliaType.groupTitleLineHeight,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${prescription.peq.size}/${ToneLimits.MAX_PEQ_BANDS}",
                fontSize = FoliaType.tag,
                color = colors.textTertiary,
                maxLines = 1,
            )
            FoliaButton(
                text = "添加",
                onClick = { onEdit(ToneEdit.AddBand()) },
                enabled = prescription.peq.size < ToneLimits.MAX_PEQ_BANDS,
            )
        }

        if (prescription.peq.isEmpty()) {
            Text(
                text = "还没有 EQ 段。添加后拖动频率/增益/Q，改动即时生效。",
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                color = colors.textSecondary,
            )
        } else {
            prescription.peq.forEachIndexed { index, band ->
                BandEditor(index = index, band = band, onEdit = onEdit)
            }
        }

        // ---- 输出保护与空间处理（报告 §9A.3 调音链剩余缺口）----
        ToneSection(
            title = "响度补偿",
            supporting = "小音量下提升高/低频，补偿人耳等响曲线的听感塌陷；0 为关闭。",
        ) {
            ToneSliderRow(
                label = "强度",
                valueText = formatPercent((prescription.loudnessAmount * 100f).roundToInt()),
                value = prescription.loudnessAmount,
                valueRange = ToneLimits.LOUDNESS_AMOUNT,
                onChange = { onEdit(ToneEdit.SetLoudnessAmount(it)) },
            )
        }

        ToneSection(
            title = "声道矩阵",
            supporting = "单声道/仅左/仅右用于特定听音场景；平衡调整左右声像，0 为居中。",
        ) {
            MonoModeSelector(
                current = prescription.monoMode,
                onSelect = { onEdit(ToneEdit.SetMonoMode(it)) },
            )
            ToneSliderRow(
                label = "左右平衡",
                valueText = formatBalance(prescription.balance),
                value = prescription.balance,
                valueRange = ToneLimits.BALANCE,
                onChange = { onEdit(ToneEdit.SetBalance(it)) },
            )
        }

        ToneSection(
            title = "输出保护",
            supporting = "限幅防止 EQ + 前级增益叠加削波；抖动打散 16-bit 量化失真。",
        ) {
            ToneToggleRow(
                title = "真峰限幅",
                supporting = "峰值超过阈值时自动衰减，避免削波爆音。",
                checked = prescription.limiterEnabled,
                onCheckedChange = { onEdit(ToneEdit.SetLimiterEnabled(it)) },
            )
            if (prescription.limiterEnabled) {
                ToneSliderRow(
                    label = "限幅阈值",
                    valueText = formatDb(prescription.limiterThresholdDb),
                    value = prescription.limiterThresholdDb,
                    valueRange = ToneLimits.LIMITER_THRESHOLD_DB,
                    onChange = { onEdit(ToneEdit.SetLimiterThresholdDb(it)) },
                )
            }
            ToneToggleRow(
                title = "抖动 (Dither)",
                supporting = "链尾注入极微弱噪声，减少低音量下的量化失真。",
                checked = prescription.ditherEnabled,
                onCheckedChange = { onEdit(ToneEdit.SetDitherEnabled(it)) },
            )
        }
    }
}

/** 声道模式选择：用一行按钮表达四种模式，避免引入额外的下拉菜单依赖。 */
@Composable
private fun MonoModeSelector(
    current: MonoMode,
    onSelect: (MonoMode) -> Unit,
) {
    FoliaSegmented(
        options = MonoMode.entries,
        selected = current,
        onSelect = onSelect,
        label = ::modeLabel,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun modeLabel(mode: MonoMode): String = when (mode) {
    MonoMode.STEREO -> "立体声"
    MonoMode.MONO -> "单声道"
    MonoMode.LEFT -> "仅左"
    MonoMode.RIGHT -> "仅右"
}

private fun formatBalance(value: Float): String = when {
    value == 0f -> "居中"
    value < 0f -> "左 ${(kotlin.math.abs(value) * 100f).roundToInt()}%"
    else -> "右 ${(value * 100f).roundToInt()}%"
}

@Composable
private fun BandEditor(
    index: Int,
    band: PeqBand,
    onEdit: (ToneEdit) -> Unit,
) {
    val colors = FoliaTheme.colors
    val cardShape = RoundedCornerShape(FoliaControl.cardRadius)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.fill)
            .border(FoliaControl.hairline, colors.line, cardShape),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                Text(
                    text = "第 ${index + 1} 段",
                    fontSize = FoliaType.groupTitle,
                    lineHeight = FoliaType.groupTitleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FoliaToggle(
                    checked = band.enabled,
                    onCheckedChange = { onEdit(ToneEdit.SetBandEnabled(index, it)) },
                )
                FoliaButton(
                    text = "删除",
                    onClick = { onEdit(ToneEdit.RemoveBand(index)) },
                )
            }

            TypePicker(
                current = band.type,
                onSelect = { onEdit(ToneEdit.SetBandType(index, it)) },
            )

            ToneSliderRow(
                label = if (band.type == FilterType.LOW_PASS || band.type == FilterType.HIGH_PASS) {
                    "截止频率"
                } else {
                    "频率"
                },
                valueText = formatHz(band.freqHz),
                value = freqToSlider(band.freqHz),
                valueRange = 0f..1f,
                onChange = { onEdit(ToneEdit.SetBandFrequency(index, sliderToFreq(it))) },
            )
            // 低通/高通的 gain 在 C++ 里根本不参与系数计算（只读 freq 与 q），
            // 所以这里不画增益滑杆——修复页创建的两只截止段打开后也不会出现假控件。
            if (band.type != FilterType.LOW_PASS && band.type != FilterType.HIGH_PASS) {
                ToneSliderRow(
                    label = "增益",
                    valueText = formatDb(band.gainDb),
                    value = band.gainDb,
                    valueRange = ToneLimits.BAND_GAIN_DB,
                    onChange = { onEdit(ToneEdit.SetBandGain(index, it)) },
                )
            }
            ToneSliderRow(
                label = "Q",
                valueText = formatQ(band.q),
                value = qToSlider(band.q),
                valueRange = 0f..1f,
                onChange = { onEdit(ToneEdit.SetBandQ(index, sliderToQ(it))) },
            )
        }
    }
}

@Composable
private fun TypePicker(current: FilterType, onSelect: (FilterType) -> Unit) {
    FoliaSelect(
        value = current.name,
        options = FilterType.entries.map { FoliaSelectOption(it.name, it.label()) },
        onSelect = { key -> FilterType.entries.firstOrNull { it.name == key }?.let(onSelect) },
        contentDescription = "滤波器类型",
    )
}

private fun FilterType.label(): String = when (this) {
    FilterType.PEAK -> "峰值 Peak"
    FilterType.LOW_SHELF -> "低架 Low Shelf"
    FilterType.HIGH_SHELF -> "高架 High Shelf"
    FilterType.LOW_PASS -> "低通 Low Pass"
    FilterType.HIGH_PASS -> "高通 High Pass"
}

// 频率/ Q 用对数滑杆：线性滑杆在 20–20k 上几乎无法精细调低频。
private val FREQ_MIN = ToneLimits.BAND_FREQ_HZ.start
private val FREQ_MAX = ToneLimits.BAND_FREQ_HZ.endInclusive
private val FREQ_RATIO = FREQ_MAX / FREQ_MIN

private fun freqToSlider(hz: Float): Float =
    (ln(hz.coerceIn(FREQ_MIN, FREQ_MAX) / FREQ_MIN) / ln(FREQ_RATIO)).coerceIn(0f, 1f)

private fun sliderToFreq(t: Float): Float = FREQ_MIN * FREQ_RATIO.pow(t.coerceIn(0f, 1f))

private val Q_MIN = ToneLimits.BAND_Q.start
private val Q_MAX = ToneLimits.BAND_Q.endInclusive
private val Q_RATIO = Q_MAX / Q_MIN

private fun qToSlider(q: Float): Float =
    (ln(q.coerceIn(Q_MIN, Q_MAX) / Q_MIN) / ln(Q_RATIO)).coerceIn(0f, 1f)

private fun sliderToQ(t: Float): Float = Q_MIN * Q_RATIO.pow(t.coerceIn(0f, 1f))
