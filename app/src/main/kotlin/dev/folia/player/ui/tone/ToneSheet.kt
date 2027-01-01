package dev.folia.player.ui.tone

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.EffectParam
import dev.folia.domain.model.MasterParam
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.TonePreset
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextInputDialog
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.roundToInt

/**
 * 音频效果面板：对照上游 Folium major 的 `AudioEqualizerDialog`，
 * 全部以滑杆调整——十段固定推子 + 效果链 + 前级母带 + 预设与自定义方案，没有"添加频段"。
 *
 * 界面只发 [ToneEdit] 意图，所有夹取与联动由 `ToneReducer` 裁决；
 * 所有配色与组件均来自 `FoliaTheme` 语义色与 kit。
 */
@Composable
fun ToneSheet(
    snapshot: PlaybackSnapshot,
    onDismiss: () -> Unit,
    viewModel: ToneViewModel = hiltViewModel(),
) {
    val raw by viewModel.state.collectAsStateWithLifecycle()
    val prescription = remember(raw) { raw.sanitized() }
    val rawLibrary by viewModel.schemes.collectAsStateWithLifecycle()
    val library = remember(rawLibrary) { rawLibrary.normalized() }
    val dispatch = viewModel::dispatch
    val colors = FoliaTheme.colors

    var createDialog by rememberSaveable { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var resetDialog by rememberSaveable { mutableStateOf(false) }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "音频效果",
        subtitle = if (prescription.enabled) "十段均衡 · 效果链 · 母带" else "原声直通",
        size = FoliaSheetSize.L,
        fill = true,
        headerActions = {
            FoliaToggle(
                checked = prescription.enabled,
                onCheckedChange = { dispatch(ToneEdit.SetEnabled(it)) },
                contentDescription = "调音总开关",
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TonePreset.entries.forEach { preset ->
                    FoliaChip(
                        label = preset.label,
                        selected = prescription.copy(enabled = true) == preset.prescription.sanitized(),
                        onClick = { dispatch(ToneEdit.ApplyPreset(preset)) },
                    )
                }
                FoliaChip(
                    label = "+ 新建方案",
                    selected = false,
                    onClick = { createDialog = true },
                )
            }
            if (library.schemes.size > 1 || !prescription.isNeutral) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "我的方案",
                        color = colors.textTertiary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = FoliaSpacing.xs),
                    )
                    library.schemes.forEach { scheme ->
                        FoliaChip(
                            label = scheme.name,
                            selected = scheme.id == library.activeId,
                            onClick = { viewModel.selectScheme(scheme.id) },
                        )
                    }
                }
            }

            ToneEqFaders(prescription.gains) { index, db ->
                dispatch(ToneEdit.SetBandGain(index, db))
            }

            FoliaSettingsGroup(title = "效果链", first = true) {
                EffectParam.entries.forEach { param ->
                    ToneSliderRow(
                        title = effectLabel(param),
                        valueText = effectValueText(param, prescription.effectsValue(param)),
                        fraction = effectFraction(param, prescription.effectsValue(param)),
                    ) { fraction ->
                        dispatch(ToneEdit.SetEffect(param, effectFromFraction(param, fraction)))
                    }
                }
            }

            FoliaSettingsGroup(title = "前级与输出") {
                MasterParam.entries.forEach { param ->
                    ToneSliderRow(
                        title = masterLabel(param),
                        valueText = masterValueText(param, prescription.masterValue(param)),
                        fraction = masterFraction(param, prescription.masterValue(param)),
                    ) { fraction ->
                        dispatch(ToneEdit.SetMaster(param, masterFromFraction(param, fraction)))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaTextButton(text = "重命名方案", onClick = { renameId = library.activeId })
                FoliaTextButton(
                    text = "删除方案",
                    onClick = { deleteId = library.activeId },
                    enabled = library.schemes.size > 1,
                )
                FoliaTextButton(text = "恢复默认", onClick = { resetDialog = true })
                Row(modifier = Modifier.weight(1f)) {}
                Text(
                    text = "RG ${formatSignedDb(prescription.replayGainDb)} dB · ${snapshot.latencyMs} ms · 欠载 ${snapshot.xruns}",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                )
            }
        }
    }

    FoliaTextInputDialog(
        open = createDialog,
        title = "新建方案",
        initialValue = SchemeLibrary.defaultSchemeName(library.schemes.size + 1),
        onConfirm = { name -> viewModel.createScheme(name) },
        onDismissRequest = { createDialog = false },
    )
    FoliaTextInputDialog(
        open = renameId != null,
        title = "重命名方案",
        initialValue = library.schemes.firstOrNull { it.id == renameId }?.name.orEmpty(),
        onConfirm = { name -> renameId?.let { viewModel.renameScheme(it, name) } },
        onDismissRequest = { renameId = null },
    )
    FoliaConfirmDialog(
        open = deleteId != null,
        title = "删除方案",
        description = library.schemes.firstOrNull { it.id == deleteId }?.name?.let { "确定删除「$it」吗？此操作不可撤销。" },
        confirmText = "删除",
        danger = true,
        onConfirm = {
            deleteId?.let(viewModel::deleteScheme)
            deleteId = null
        },
        onDismissRequest = { deleteId = null },
    )
    FoliaConfirmDialog(
        open = resetDialog,
        title = "恢复默认",
        description = "当前方案的全部滑杆回到中性位置，并关闭调音总开关。",
        confirmText = "恢复",
        onConfirm = {
            dispatch(ToneEdit.Reset)
            resetDialog = false
        },
        onDismissRequest = { resetDialog = false },
    )
}

private fun Prescription.effectsValue(param: EffectParam): Float = when (param) {
    EffectParam.HIGHPASS_HZ -> effects.highpassHz
    EffectParam.LOWPASS_HZ -> effects.lowpassHz
    EffectParam.DRIVE -> effects.drive
    EffectParam.CRUSH -> effects.crush
    EffectParam.WOW -> effects.wow
    EffectParam.NOISE -> effects.noise
    EffectParam.WIDTH -> effects.width
    EffectParam.SPACE -> effects.space
    EffectParam.PUNCH -> effects.punch
}

private fun Prescription.masterValue(param: MasterParam): Float = when (param) {
    MasterParam.PREAMP_DB -> master.preampDb
    MasterParam.CLARITY -> master.clarity
    MasterParam.LOUDNESS -> master.loudness
    MasterParam.CROSSFEED -> master.crossfeed
    MasterParam.BALANCE -> master.balance
    MasterParam.LIMITER_THRESHOLD_DB -> master.limiterThresholdDb
    MasterParam.OUTPUT_CEILING_DB -> master.outputCeilingDb
    MasterParam.DITHER -> master.dither
}

private fun effectLabel(param: EffectParam): String = when (param) {
    EffectParam.HIGHPASS_HZ -> "高通频率"
    EffectParam.LOWPASS_HZ -> "低通频率"
    EffectParam.DRIVE -> "饱和"
    EffectParam.CRUSH -> "位深压缩"
    EffectParam.WOW -> "抖晃"
    EffectParam.NOISE -> "黑胶底噪"
    EffectParam.WIDTH -> "立体声宽度"
    EffectParam.SPACE -> "空间混响"
    EffectParam.PUNCH -> "动态冲击"
}

private fun effectValueText(param: EffectParam, value: Float): String = when (param) {
    EffectParam.HIGHPASS_HZ ->
        if (value <= ToneLimits.HIGHPASS_NEUTRAL_HZ + 1f) "旁路" else formatHzText(value)
    EffectParam.LOWPASS_HZ ->
        if (value >= ToneLimits.LOWPASS_NEUTRAL_HZ - 1f) "旁路" else formatHzText(value)
    EffectParam.WIDTH -> "${(value * 100f).roundToInt()}%"
    else -> formatAmountText(value)
}

private fun effectFraction(param: EffectParam, value: Float): Float = when (param) {
    EffectParam.HIGHPASS_HZ ->
        logFreqToFraction(value, ToneLimits.HIGHPASS_HZ.start, ToneLimits.HIGHPASS_HZ.endInclusive)
    EffectParam.LOWPASS_HZ ->
        logFreqToFraction(value, ToneLimits.LOWPASS_HZ.start, ToneLimits.LOWPASS_HZ.endInclusive)
    EffectParam.WIDTH -> (value / ToneLimits.WIDTH.endInclusive).coerceIn(0f, 1f)
    else -> value.coerceIn(0f, 1f)
}

private fun effectFromFraction(param: EffectParam, fraction: Float): Float = when (param) {
    EffectParam.HIGHPASS_HZ ->
        logFractionToFreq(fraction, ToneLimits.HIGHPASS_HZ.start, ToneLimits.HIGHPASS_HZ.endInclusive)
            .roundToInt().toFloat()
    EffectParam.LOWPASS_HZ ->
        logFractionToFreq(fraction, ToneLimits.LOWPASS_HZ.start, ToneLimits.LOWPASS_HZ.endInclusive)
            .roundToInt().toFloat()
    EffectParam.WIDTH -> fraction * ToneLimits.WIDTH.endInclusive
    else -> fraction
}

private fun masterLabel(param: MasterParam): String = when (param) {
    MasterParam.PREAMP_DB -> "前级增益"
    MasterParam.CLARITY -> "清晰度"
    MasterParam.LOUDNESS -> "响度补偿"
    MasterParam.CROSSFEED -> "交叉馈送"
    MasterParam.BALANCE -> "左右平衡"
    MasterParam.LIMITER_THRESHOLD_DB -> "限幅阈值"
    MasterParam.OUTPUT_CEILING_DB -> "输出上限"
    MasterParam.DITHER -> "抖动"
}

private fun masterValueText(param: MasterParam, value: Float): String = when (param) {
    MasterParam.PREAMP_DB -> formatDbText(value)
    MasterParam.BALANCE -> formatBalanceText(value)
    MasterParam.LIMITER_THRESHOLD_DB ->
        if (value >= -0.05f) "不限幅" else formatDbText(value)
    MasterParam.OUTPUT_CEILING_DB ->
        if (value >= -0.05f) "不限制" else formatDbText(value)
    else -> formatAmountText(value)
}

private fun masterFraction(param: MasterParam, value: Float): Float = when (param) {
    MasterParam.PREAMP_DB ->
        ((value - ToneLimits.PREAMP_DB.start) / (ToneLimits.PREAMP_DB.endInclusive - ToneLimits.PREAMP_DB.start))
    MasterParam.BALANCE ->
        ((value - ToneLimits.BALANCE.start) / (ToneLimits.BALANCE.endInclusive - ToneLimits.BALANCE.start))
    MasterParam.LIMITER_THRESHOLD_DB ->
        ((value - ToneLimits.LIMITER_THRESHOLD_DB.start) /
            (ToneLimits.LIMITER_THRESHOLD_DB.endInclusive - ToneLimits.LIMITER_THRESHOLD_DB.start))
    MasterParam.OUTPUT_CEILING_DB ->
        ((value - ToneLimits.OUTPUT_CEILING_DB.start) /
            (ToneLimits.OUTPUT_CEILING_DB.endInclusive - ToneLimits.OUTPUT_CEILING_DB.start))
    else -> value.coerceIn(0f, 1f)
}

private fun masterFromFraction(param: MasterParam, fraction: Float): Float = when (param) {
    MasterParam.PREAMP_DB ->
        ToneLimits.PREAMP_DB.start + fraction * (ToneLimits.PREAMP_DB.endInclusive - ToneLimits.PREAMP_DB.start)
    MasterParam.BALANCE ->
        ToneLimits.BALANCE.start + fraction * (ToneLimits.BALANCE.endInclusive - ToneLimits.BALANCE.start)
    MasterParam.LIMITER_THRESHOLD_DB ->
        ToneLimits.LIMITER_THRESHOLD_DB.start +
            fraction * (ToneLimits.LIMITER_THRESHOLD_DB.endInclusive - ToneLimits.LIMITER_THRESHOLD_DB.start)
    MasterParam.OUTPUT_CEILING_DB ->
        ToneLimits.OUTPUT_CEILING_DB.start +
            fraction * (ToneLimits.OUTPUT_CEILING_DB.endInclusive - ToneLimits.OUTPUT_CEILING_DB.start)
    else -> fraction
}
