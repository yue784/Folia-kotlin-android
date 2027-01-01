package dev.folia.player.ui.tone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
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
import dev.folia.domain.tone.ToneLibraryCodec
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSettingsTabs
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetButtonVariant
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaTextInputDialog
import dev.folia.player.ui.kit.FoliaThemedDialog
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 音频效果面板：对照上游 Folium major 的 `AudioEqualizerDialog`——
 * 标题「音频效果器」、副标题「频段均衡与音频效果」、头部总开关、预设 chips、
 * 「频段增益」十推子卡（上游 EqualizerBandGrid）与「效果链」滑杆网格（上游 AudioEffectGrid）
 * 的结构与样式全部对齐；母带为 Android 特有分组，沿用同一套卡片与滑杆样式。
 *
 * 上游是单页，Android 侧功能更多（母带与方案库），按功能自加页签：
 * 均衡 / 音效 / 母带 / 方案——卡片、滑杆、chips 均复用 kit 与 [FoliaTheme]，风格与全应用一致。
 *
 * 界面只发 [ToneEdit] 意图，所有夹取与联动由 `ToneReducer` 裁决。
 */
private enum class ToneTab(val label: String) {
    EQ("均衡"),
    EFFECTS("音效"),
    MASTER("母带"),
    SCHEMES("方案"),
}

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

    var tab by rememberSaveable { mutableStateOf(ToneTab.EQ.name) }
    var createDialog by rememberSaveable { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var resetDialog by rememberSaveable { mutableStateOf(false) }
    var importOpen by rememberSaveable { mutableStateOf(false) }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "音频效果器",
        subtitle = "频段均衡与音频效果",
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
            modifier = Modifier.fillMaxSize(),
        ) {
            FoliaSettingsTabs(
                tabs = ToneTab.entries.map { it.name to it.label },
                activeId = tab,
                onSelect = { tab = it },
            )
            // 上游同款变淡：处理关闭时参数区仍可点（编辑会自动打开总开关），但明显退后一层。
            val dim = if (prescription.enabled) 1f else 0.4f
            Box(Modifier.fillMaxSize().alpha(dim)) {
                when (tab) {
                    ToneTab.EQ.name -> ToneEqPage(prescription.gains) { index, db ->
                        dispatch(ToneEdit.SetBandGain(index, db))
                    }
                    ToneTab.EFFECTS.name -> ToneEffectsPage(prescription) { param, value ->
                        dispatch(ToneEdit.SetEffect(param, value))
                    }
                    ToneTab.MASTER.name -> ToneMasterPage(prescription, snapshot) { param, value ->
                        dispatch(ToneEdit.SetMaster(param, value))
                    }
                    else -> ToneSchemesPage(
                        prescription = prescription,
                        library = library,
                        onApplyPreset = { dispatch(ToneEdit.ApplyPreset(it)) },
                        onSelectScheme = viewModel::selectScheme,
                        onCreateScheme = { createDialog = true },
                        onRenameScheme = { renameId = library.activeId },
                        onDeleteScheme = { deleteId = library.activeId },
                        onReset = { resetDialog = true },
                        onOpenImport = { importOpen = true },
                    )
                }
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
    ImportSchemeDialog(
        open = importOpen,
        onImport = viewModel::importScheme,
        onDismissRequest = { importOpen = false },
    )
}

// ---- 页：均衡 ----

/**
 * 「频段增益」页（上游 EqualizerBandGrid）。
 * 竖屏时卡片撑满剩余高度、推子尽量长；横屏可用高度不足时退回滚动 + 最小推子高度。
 */
@Composable
private fun ToneEqPage(
    gains: List<Float>,
    onBandGain: (Int, Float) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxHeight >= 300.dp) {
            FoliaSettingsGroup(
                title = "频段增益",
                first = true,
                modifier = Modifier.fillMaxSize(),
            ) {
                ToneEqFaders(gains, Modifier.fillMaxSize(), onBandGain = onBandGain)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                FoliaSettingsGroup(title = "频段增益", first = true) {
                    ToneEqFaders(gains, Modifier.fillMaxWidth(), onBandGain = onBandGain)
                }
            }
        }
    }
}

// ---- 页：音效 ----

/**
 * 「效果链」页（上游 AudioEffectGrid）：九项滑杆按可用宽度自适应分列
 * （宽窗三列、窄窗一列），命名与上游一致，噪声项带「噪声」标记。
 */
@Composable
private fun ToneEffectsPage(
    prescription: Prescription,
    onEffect: (EffectParam, Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        FoliaSettingsGroup(
            title = "效果链",
            first = true,
            action = {
                Text(
                    text = "在频段之后处理",
                    color = FoliaTheme.colors.textTertiary,
                    fontSize = 12.sp,
                )
            },
            foot = "「噪声」标记的滑块本身会产生噪声，音乐越安静越明显。",
        ) {
            ToneSliderGrid(itemCount = EffectParam.entries.size) { index ->
                val param = EffectParam.entries[index]
                val value = prescription.effectsValue(param)
                ToneSliderRow(
                    title = effectLabel(param),
                    valueText = effectValueText(param, value),
                    fraction = effectFraction(param, value),
                    noisy = param == EffectParam.CRUSH || param == EffectParam.NOISE,
                    noisyActive = abs(value - effectNeutral(param)) > Prescription.EPSILON,
                    onChange = { fraction -> onEffect(param, effectFromFraction(param, fraction)) },
                )
            }
        }
    }
}

// ---- 页：母带 ----

/** 「前级与输出」页（Android 特有，样式与效果链一致）：八条母带滑杆 + 引擎状态读数。 */
@Composable
private fun ToneMasterPage(
    prescription: Prescription,
    snapshot: PlaybackSnapshot,
    onMaster: (MasterParam, Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        FoliaSettingsGroup(
            title = "前级与输出",
            first = true,
            foot = "RG ${formatSignedDb(prescription.replayGainDb)} dB · ${snapshot.latencyMs} ms · 欠载 ${snapshot.xruns}",
        ) {
            ToneSliderGrid(itemCount = MasterParam.entries.size) { index ->
                val param = MasterParam.entries[index]
                val value = prescription.masterValue(param)
                ToneSliderRow(
                    title = masterLabel(param),
                    valueText = masterValueText(param, value),
                    fraction = masterFraction(param, value),
                    onChange = { fraction -> onMaster(param, masterFromFraction(param, fraction)) },
                )
            }
        }
    }
}

// ---- 页：方案 ----

/** 「方案」页：出厂预设与我的方案（上游 PresetChips 的 chips 形态）+ 方案管理动作。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneSchemesPage(
    prescription: Prescription,
    library: SchemeLibrary,
    onApplyPreset: (TonePreset) -> Unit,
    onSelectScheme: (String) -> Unit,
    onCreateScheme: () -> Unit,
    onRenameScheme: () -> Unit,
    onDeleteScheme: () -> Unit,
    onReset: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        FoliaSettingsGroup(title = "出厂预设", first = true) {
            FlowRow(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TonePreset.entries.forEach { preset ->
                    FoliaChip(
                        label = preset.label,
                        selected = prescription.copy(enabled = true) == preset.prescription.sanitized(),
                        onClick = { onApplyPreset(preset) },
                    )
                }
            }
        }
        FoliaSettingsGroup(
            title = "我的方案",
            action = { FoliaTextButton(text = "新建", onClick = onCreateScheme) },
        ) {
            FlowRow(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                library.schemes.forEach { scheme ->
                    FoliaChip(
                        label = scheme.name,
                        selected = scheme.id == library.activeId,
                        onClick = { onSelectScheme(scheme.id) },
                    )
                }
            }
            FlowRow(
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FoliaTextButton(text = "重命名", onClick = onRenameScheme)
                FoliaTextButton(
                    text = "删除",
                    onClick = onDeleteScheme,
                    enabled = library.schemes.size > 1,
                )
                FoliaTextButton(text = "导入", onClick = onOpenImport)
                FoliaTextButton(
                    text = "导出",
                    onClick = {
                        val active = library.active
                        clipboard.setText(
                            AnnotatedString(
                                ToneLibraryCodec.encode(
                                    SchemeLibrary(schemes = listOf(active), activeId = active.id),
                                ),
                            ),
                        )
                        copied = true
                    },
                )
                FoliaTextButton(text = "恢复默认", onClick = onReset)
            }
            if (copied) {
                Text(
                    text = "当前方案已复制到剪贴板",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}

// ---- 网格 ----

/**
 * 滑杆网格（上游 `grid-cols-[repeat(auto-fit,minmax(200px,1fr))]` 的同义实现）：
 * 可用宽度每 200dp 一列，最多三列，窄屏单列。
 */
@Composable
private fun ToneSliderGrid(
    itemCount: Int,
    item: @Composable (Int) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
    ) {
        val columns = (maxWidth / 200.dp).toInt().coerceIn(1, 3)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            var start = 0
            while (start < itemCount) {
                val end = minOf(start + columns, itemCount)
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    for (index in start until end) {
                        Box(Modifier.weight(1f)) { item(index) }
                    }
                }
                start = end
            }
        }
    }
}

// ---- 导入 ----

/** 导入方案弹窗：粘贴导出的方案代码，解析成功入并为新方案，失败保留弹窗并提示。 */
@Composable
private fun ImportSchemeDialog(
    open: Boolean,
    onImport: (String) -> Boolean,
    onDismissRequest: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }

    LaunchedEffect(open) {
        if (open) {
            text = ""
            error = false
            runCatching { fieldFocus.requestFocus() }
        }
    }

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || onImport(trimmed)) {
            onDismissRequest()
        } else {
            error = true
        }
    }

    FoliaThemedDialog(
        open = open,
        onDismissRequest = onDismissRequest,
        title = "导入方案",
        description = "粘贴在本应用或其他设备上导出的方案代码，将作为新方案加入方案库并激活。",
        size = FoliaSheetSize.S,
        autoFocus = false,
        footer = {
            FoliaSheetButton(text = "取消", onClick = onDismissRequest)
            FoliaSheetButton(
                text = "导入",
                variant = FoliaSheetButtonVariant.Primary,
                enabled = text.isNotBlank(),
                onClick = { submit() },
            )
        },
    ) {
        FoliaTextField(
            value = text,
            onValueChange = {
                text = it
                error = false
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "方案代码",
            height = 36.dp,
            onDone = { submit() },
            contentDescription = "方案代码",
            focusRequester = fieldFocus,
        )
        if (error) {
            Text(
                text = "无法解析方案代码：请粘贴完整的导出内容。",
                color = FoliaTheme.colors.error,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// ---- 参数映射与文案（单一真源在 domain，这里只做滑杆位置与展示的映射） ----

private fun abs(value: Float): Float = kotlin.math.abs(value)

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

private fun effectNeutral(param: EffectParam): Float = when (param) {
    EffectParam.HIGHPASS_HZ -> ToneLimits.HIGHPASS_NEUTRAL_HZ
    EffectParam.LOWPASS_HZ -> ToneLimits.LOWPASS_NEUTRAL_HZ
    EffectParam.WIDTH -> ToneLimits.WIDTH_NEUTRAL
    else -> 0f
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
    EffectParam.HIGHPASS_HZ -> "低频截止"
    EffectParam.LOWPASS_HZ -> "高频截止"
    EffectParam.DRIVE -> "饱和失真"
    EffectParam.CRUSH -> "比特降质"
    EffectParam.WOW -> "抖晃"
    EffectParam.NOISE -> "黑胶噪声"
    EffectParam.WIDTH -> "立体声宽度"
    EffectParam.SPACE -> "空间混响"
    EffectParam.PUNCH -> "动态压缩"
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
