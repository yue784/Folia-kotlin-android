package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.CutFilter
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.tone.RepairCuts
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 调音台的其余 6 页（契约 06 §4.4）。
 *
 * 设计底线：**每一根滑杆都必须写进 `Prescription` 且被引擎的某个模块消费**。
 * sonnet 的「修复 / 压缩 / 混响 / 饱和 / 母带」各有一套原生算法，本端引擎只有
 * 10 节 DSP（`AudioChain.order`）。所以这里不按 sonnet 的字段抄一遍界面，
 * 而是把这些页接到链上语义最近的节点，并在每页页脚写清「sonnet 的哪颗算法没有、
 * 现在这根滑杆实际控制什么」。这样 8 页全部可操作，也不会出现拖了没反应的假控件。
 */

// ---------------------------------------------------------------------------
// 页骨架
// ---------------------------------------------------------------------------

@Composable
internal fun ConsolePaneFrame(
    title: String,
    hint: String,
    chain: String,
    note: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(colors.primary.copy(alpha = 0.05f))
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = colors.primary,
                    fontSize = FoliaType.rowEmphasis,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = chain,
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
            Text(
                text = hint,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                lineHeight = FoliaType.tagLineHeight,
            )
        }

        content()

        Spacer(Modifier.height(FoliaSpacing.sm))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        Text(
            text = note,
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
        )
        Spacer(Modifier.height(FoliaSpacing.md))
    }
}

/** 标签 + 读数 + 原生滑杆。不用自绘轨道，沿用 [FoliaSlider] 的 accent 取色。 */
@Composable
private fun ConsoleSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = colors.primary.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = FoliaType.rowEmphasis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = colors.textSecondary.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = FoliaType.tag,
            )
        }
        Spacer(Modifier.height(2.dp))
        FoliaSlider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
        )
    }
}

/** 开关行：说明在左，原生 Switch 在右。 */
@Composable
private fun ConsoleSwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    first: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    FoliaSettingRow(
        title = title,
        subtitle = supporting,
        first = first,
        trailing = { FoliaToggle(checked = checked, onCheckedChange = onChange) },
    )
}

// ---------------------------------------------------------------------------
// 修复
// ---------------------------------------------------------------------------

@Composable
internal fun RepairPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "修复",
        hint = "把瑕疵挡在链首：低频隆隆、直流、喷麦气流与高频嘶声，用两只截止滤波器处理。",
        chain = "链首 · PEQ 段",
        note = "sonnet 这一页还有噪声门、去齿音、去喷麦、去咔嗒、去嗡声与降噪；" +
            "本端引擎没有这些检测器与门限算法，所以没有画它们的滑杆。" +
            "低频/高频截止是 sonnet 调音台唯一保留的两颗效果，也是本端真实存在的 biquad，" +
            "在均衡器「高级」里能看到同两只段。",
        modifier = modifier,
    ) {
        CutSection(cut = CutFilter.HIGH_PASS, prescription = prescription, onEdit = onEdit, first = true)
        CutSection(cut = CutFilter.LOW_PASS, prescription = prescription, onEdit = onEdit, first = false)
    }
}

@Composable
private fun CutSection(
    cut: CutFilter,
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    first: Boolean,
) {
    val band = RepairCuts.find(prescription, cut)
    val enabled = band?.enabled == true
    val hz = RepairCuts.frequencyOf(prescription, cut)
    val q = RepairCuts.qOf(prescription, cut)
    val active = RepairCuts.isActive(prescription, cut)

    FoliaSettingsGroup(
        title = "${cut.label} · ${if (active) "参与中" else "中性"}",
        first = first,
    ) {
        ConsoleSwitchRow(
            title = cut.label,
            supporting = cut.supporting,
            checked = enabled,
            first = true,
            onChange = { on ->
                // 打开时若还停在中性端点，直接落到一个能听出差别的默认频率。
                val nextHz = if (on && cut.isNeutralHz(hz)) cut.defaultHz else hz
                onEdit(ToneEdit.ConfigureCut(cut = cut, enabled = on, hz = nextHz, q = q))
            },
        )
        FoliaSettingBlock(
            title = "截止频率",
            subtitle = formatHz(hz),
            enabled = enabled,
        ) {
            FoliaSlider(
                value = logFraction(hz, cut.hz.start, cut.hz.endInclusive),
                onValueChange = { fraction ->
                    onEdit(
                        ToneEdit.ConfigureCut(
                            cut = cut,
                            enabled = true,
                            hz = logValue(fraction, cut.hz.start, cut.hz.endInclusive),
                            q = q,
                        ),
                    )
                },
                valueRange = 0f..1f,
                enabled = enabled,
            )
        }
        FoliaSettingBlock(
            title = "斜率 Q",
            subtitle = formatQ(q),
            enabled = enabled,
        ) {
            FoliaSlider(
                value = q,
                onValueChange = { onEdit(ToneEdit.ConfigureCut(cut, true, hz, it)) },
                valueRange = ToneLimits.CUT_Q,
                enabled = enabled,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 压缩器
// ---------------------------------------------------------------------------

@Composable
internal fun CompressorPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "压缩器",
        hint = "链上真实的动态控制只有两件：前级驱动电平 + 链末真峰限幅。",
        chain = "02 前级 → 09 限幅",
        note = "sonnet 的四段压缩（阈值 / 比率 / 拐点 / 平行混合）在本端没有对应 DSP，" +
            "所以没有画那四组滑杆。下面两根改变的是真实输出：前级整体抬降电平，" +
            "限幅只在峰值越过阈值时衰减。合起来能压住动态，但它不是多段压缩。",
        modifier = modifier,
    ) {
        FoliaSettingsGroup(title = "驱动", first = true) {
            FoliaSettingBlock(
                title = "前级增益",
                subtitle = "${formatDb(prescription.preampDb)} · 推高会让限幅更频繁",
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.preampDb,
                    onValueChange = { onEdit(ToneEdit.SetPreampDb(it)) },
                    valueRange = ToneLimits.PREAMP_DB,
                )
            }
        }
        FoliaSettingsGroup(title = "峰值保护") {
            ConsoleSwitchRow(
                title = "真峰限幅",
                supporting = "所有声道瞬时峰值越界时衰减，attack/release 由引擎内部包络控制。",
                checked = prescription.limiterEnabled,
                first = true,
                onChange = { onEdit(ToneEdit.SetLimiterEnabled(it)) },
            )
            FoliaSettingBlock(
                title = "阈值",
                subtitle = formatDb(prescription.limiterThresholdDb) + " FS",
                enabled = prescription.limiterEnabled,
            ) {
                FoliaSlider(
                    value = prescription.limiterThresholdDb,
                    onValueChange = { onEdit(ToneEdit.SetLimiterThresholdDb(it)) },
                    valueRange = ToneLimits.LIMITER_THRESHOLD_DB,
                    enabled = prescription.limiterEnabled,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 混响
// ---------------------------------------------------------------------------

@Composable
internal fun ReverbPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "混响",
        hint = "没有混响算法；链上的空间处理是交叉馈送与 M/S 宽度，两者都真的改变声场。",
        chain = "04 交叉馈送 → 05 宽度",
        note = "sonnet 的 RT60、阻尼、预延迟、干湿比在本端没有 DSP 承接，画出来拖了也不会变声。" +
            "要更宽或更收的近场感，用下面两根：宽度按 mid/side 缩放，交叉馈送把对侧中低频混入本侧。",
        modifier = modifier,
    ) {
        FoliaSettingsGroup(title = "声场宽度", first = true) {
            FoliaSettingBlock(
                title = "宽度",
                subtitle = formatPercent(prescription.widthPercent) + " · 0% 单声道 / 100% 原始 / 200% 更宽",
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.widthPercent.toFloat(),
                    onValueChange = { onEdit(ToneEdit.SetWidthPercent(it.roundToInt())) },
                    valueRange = ToneLimits.WIDTH_PERCENT.first.toFloat()..ToneLimits.WIDTH_PERCENT.last.toFloat(),
                )
            }
        }
        FoliaSettingsGroup(title = "交叉馈送") {
            FoliaSettingBlock(
                title = "强度",
                subtitle = formatPercent((prescription.crossfeed * 100f).roundToInt()) + " · 缓解耳机头中效应",
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.crossfeed,
                    onValueChange = { onEdit(ToneEdit.SetCrossfeed(it)) },
                    valueRange = ToneLimits.CROSSFEED,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 饱和
// ---------------------------------------------------------------------------

@Composable
internal fun SaturationPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "饱和",
        hint = "没有波形整形器；能做的是把前级推高、让链末限幅接住，得到软削波式的染色。",
        chain = "02 前级 → 09 限幅",
        note = "sonnet 的饱和、比特降质与抖晃在本端引擎没有实现，因此没有对应的滑杆。" +
            "下面是增益 + 限幅的真实组合：推得越狠，限幅越频繁，染色越明显；" +
            "它改变的是电平与峰值，不是波形形状。",
        modifier = modifier,
    ) {
        FoliaSettingsGroup(title = "驱动", first = true) {
            FoliaSettingBlock(
                title = "前级增益",
                subtitle = formatDb(prescription.preampDb) + " · 正增益进入限幅区",
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.preampDb,
                    onValueChange = { onEdit(ToneEdit.SetPreampDb(it)) },
                    valueRange = ToneLimits.PREAMP_DB,
                )
            }
        }
        FoliaSettingsGroup(title = "链末限幅") {
            ConsoleSwitchRow(
                title = "真峰限幅",
                supporting = "接住被前级推高的峰值，避免硬削波。",
                checked = prescription.limiterEnabled,
                first = true,
                onChange = { onEdit(ToneEdit.SetLimiterEnabled(it)) },
            )
            FoliaSettingBlock(
                title = "阈值",
                subtitle = formatDb(prescription.limiterThresholdDb) + " FS",
                enabled = prescription.limiterEnabled,
            ) {
                FoliaSlider(
                    value = prescription.limiterThresholdDb,
                    onValueChange = { onEdit(ToneEdit.SetLimiterThresholdDb(it)) },
                    valueRange = ToneLimits.LIMITER_THRESHOLD_DB,
                    enabled = prescription.limiterEnabled,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 母带
// ---------------------------------------------------------------------------

@Composable
internal fun MasteringPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "母带",
        hint = "链尾四件真实工具：响度补偿、前级、真峰限幅、TPDF 抖动。",
        chain = "07 响度 → 09 限幅 → 10 抖动",
        note = "sonnet 的母带还有多段压缩与响度归一。响度归一需要逐曲扫描数据，" +
            "本端没有这个数据源，ReplayGain 保持中性、不伪造增益；多段压缩没有 DSP。" +
            "下面四件都真实作用于输出，可以直接听出差别。",
        modifier = modifier,
    ) {
        FoliaSettingsGroup(title = "响度", first = true) {
            FoliaSettingBlock(
                title = "响度补偿",
                subtitle = formatPercent((prescription.loudnessAmount * 100f).roundToInt()) +
                    " · 120 Hz / 8 kHz 两端补偿",
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.loudnessAmount,
                    onValueChange = { onEdit(ToneEdit.SetLoudnessAmount(it)) },
                    valueRange = ToneLimits.LOUDNESS_AMOUNT,
                )
            }
        }
        FoliaSettingsGroup(title = "电平与保护") {
            ConsoleSwitchRow(
                title = "真峰限幅",
                supporting = "母带最后一站，防止整体增益把峰值推爆。",
                checked = prescription.limiterEnabled,
                first = true,
                onChange = { onEdit(ToneEdit.SetLimiterEnabled(it)) },
            )
            FoliaSettingBlock(
                title = "限幅阈值",
                subtitle = formatDb(prescription.limiterThresholdDb) + " FS",
                enabled = prescription.limiterEnabled,
            ) {
                FoliaSlider(
                    value = prescription.limiterThresholdDb,
                    onValueChange = { onEdit(ToneEdit.SetLimiterThresholdDb(it)) },
                    valueRange = ToneLimits.LIMITER_THRESHOLD_DB,
                    enabled = prescription.limiterEnabled,
                )
            }
            FoliaSettingBlock(
                title = "前级增益",
                subtitle = formatDb(prescription.preampDb),
            ) {
                FoliaSlider(
                    value = prescription.preampDb,
                    onValueChange = { onEdit(ToneEdit.SetPreampDb(it)) },
                    valueRange = ToneLimits.PREAMP_DB,
                )
            }
            ConsoleSwitchRow(
                title = "抖动 (TPDF)",
                supporting = "链尾注入极微弱噪声，打散 16-bit 量化失真。",
                checked = prescription.ditherEnabled,
                onChange = { onEdit(ToneEdit.SetDitherEnabled(it)) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 后置均衡
// ---------------------------------------------------------------------------

@Composable
internal fun PostEqPaneContent(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConsolePaneFrame(
        title = "后置均衡",
        hint = "链上第二只 EQ：低/高架 shelf，位于参数均衡之后、响度补偿之前。",
        chain = "06 音调 · 200 Hz / 4 kHz",
        note = "sonnet 的 PostEq 是一只独立的自由均衡；本端用它对应引擎的 TONE 节。" +
            "两只 shelf 的中心频率在 `tone.cc` 里固定为 200 Hz 与 4 kHz，所以这里只给增益，" +
            "不画一根改了也没人消费的频率滑杆。",
        modifier = modifier,
    ) {
        FoliaSettingsGroup(title = "低架 · 200 Hz", first = true) {
            FoliaSettingBlock(
                title = "增益",
                subtitle = formatDb(prescription.bassDb),
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.bassDb,
                    onValueChange = { onEdit(ToneEdit.SetBassDb(it)) },
                    valueRange = ToneLimits.BASS_DB,
                )
            }
        }
        FoliaSettingsGroup(title = "高架 · 4 kHz") {
            FoliaSettingBlock(
                title = "增益",
                subtitle = formatDb(prescription.trebleDb),
                first = true,
            ) {
                FoliaSlider(
                    value = prescription.trebleDb,
                    onValueChange = { onEdit(ToneEdit.SetTrebleDb(it)) },
                    valueRange = ToneLimits.TREBLE_DB,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 格式化与对数滑杆
// ---------------------------------------------------------------------------

internal fun formatDb(db: Float): String = String.format(Locale.US, "%+.1f dB", db)

internal fun formatPercent(percent: Int): String = "$percent%"

internal fun formatHz(hz: Float): String =
    if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f)
    else String.format(Locale.US, "%.0f Hz", hz)

internal fun formatQ(q: Float): String = String.format(Locale.US, "Q %.2f", q)

/** 对数轴：20 Hz–20 kHz 上线性的滑杆几乎调不动低频。 */
private fun logFraction(value: Float, min: Float, max: Float): Float {
    val v = value.coerceIn(min, max)
    return (ln(v / min) / ln(max / min)).coerceIn(0f, 1f)
}

private fun logValue(fraction: Float, min: Float, max: Float): Float =
    min * (max / min).pow(fraction.coerceIn(0f, 1f))
