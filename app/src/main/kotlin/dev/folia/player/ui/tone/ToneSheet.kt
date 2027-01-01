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
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 音频效果面板：对齐上游 Folium major 的 `AudioEqualizerDialog` 单页布局——
 * 顶部一排预设 chips（不装卡，上游 PresetChips 形态）→「频段增益」十推子卡 →
 * 「效果链」滑杆卡 → Android 特有的细化与母带分区卡 → 我的方案。
 * 没有页签：分类就是单页里的一张张标题分区卡（上游 EqualizerSection 的框架）。
 *
 * 界面只发 [ToneEdit] 意图，所有夹取与联动由 `ToneReducer` 裁决。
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
    val onEffect: (EffectParam, Float) -> Unit = { param, value -> dispatch(ToneEdit.SetEffect(param, value)) }
    val onMaster: (MasterParam, Float) -> Unit = { param, value -> dispatch(ToneEdit.SetMaster(param, value)) }

    var createDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var resetDialog by remember { mutableStateOf(false) }
    var importOpen by remember { mutableStateOf(false) }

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
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // 上游 PresetChips：不装卡的一排 chips，处理关闭时不变淡。
            TonePresetChips(
                prescription = prescription,
                onApplyPreset = { dispatch(ToneEdit.ApplyPreset(it)) },
            )
            // 上游同款变淡：分区卡在处理关闭时整体退后一层，仍可点（编辑会自动打开总开关）。
            Box(Modifier.fillMaxSize().alpha(if (prescription.enabled) 1f else 0.4f)) {
                Column {
                    FoliaSettingsGroup(
                        title = "频段增益",
                        first = true,
                    ) {
                        ToneEqFaders(prescription.gains, Modifier.fillMaxWidth()) { index, db ->
                            dispatch(ToneEdit.SetBandGain(index, db))
                        }
                    }
                    FoliaSettingsGroup(
                        title = "效果链",
                        foot = "「噪声」标记的滑块本身会产生噪声，音乐越安静越明显。",
                    ) {
                        ToneSliderGrid(itemCount = CHAIN_PARAMS.size) { index ->
                            ToneEffectSlider(prescription, CHAIN_PARAMS[index], onEffect)
                        }
                    }
                    FoliaSettingsGroup(
                        title = "混响细化",
                        foot = "「空间混响」滑杆在效果链里决定湿声比例；这里塑形房间的感觉。",
                    ) {
                        ToneSliderGrid(itemCount = REVERB_FINE_PARAMS.size) { index ->
                            ToneEffectSlider(prescription, REVERB_FINE_PARAMS[index], onEffect)
                        }
                    }
                    FoliaSettingsGroup(
                        title = "压缩细化",
                        foot = "保持「自动」时由效果链里的「动态压缩」强度推导，拉离自动即显式接管。",
                    ) {
                        ToneSliderGrid(itemCount = COMP_FINE_PARAMS.size) { index ->
                            ToneEffectSlider(prescription, COMP_FINE_PARAMS[index], onEffect)
                        }
                    }
                    FoliaSettingsGroup(
                        title = "前级",
                        foot = "RG ${formatSignedDb(prescription.replayGainDb)} dB · ${snapshot.latencyMs} ms · 欠载 ${snapshot.xruns}",
                    ) {
                        ToneSliderGrid(itemCount = PREAMP_PARAMS.size) { index ->
                            ToneMasterSlider(prescription, PREAMP_PARAMS[index], onMaster)
                        }
                    }
                    FoliaSettingsGroup(
                        title = "声像",
                        foot = "戴耳机时用交叉馈送把声场从颅内拉到面前；左右平衡修正声道偏差。",
                    ) {
                        ToneSliderGrid(itemCount = IMAGE_PARAMS.size) { index ->
                            ToneMasterSlider(prescription, IMAGE_PARAMS[index], onMaster)
                        }
                    }
                    FoliaSettingsGroup(
                        title = "输出",
                        foot = "抖动仅在 16-bit 输出生效；限幅与上限双重保护不削波。",
                    ) {
                        ToneSliderGrid(itemCount = OUTPUT_PARAMS.size) { index ->
                            ToneMasterSlider(prescription, OUTPUT_PARAMS[index], onMaster)
                        }
                    }
                    ToneSchemesSection(
                        prescription = prescription,
                        library = library,
                        onSelectScheme = viewModel::selectScheme,
                        onCreateScheme = { createDialog = true },
                        onRenameScheme = { renameDialog = true },
                        onDeleteScheme = { deleteDialog = true },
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
        open = renameDialog,
        title = "重命名方案",
        initialValue = library.active.name,
        onConfirm = { name -> viewModel.renameScheme(library.activeId, name) },
        onDismissRequest = { renameDialog = false },
    )
    FoliaConfirmDialog(
        open = deleteDialog,
        title = "删除方案",
        description = library.active.name.let { "确定删除「$it」吗？此操作不可撤销。" },
        confirmText = "删除",
        danger = true,
        onConfirm = {
            viewModel.deleteScheme(library.activeId)
            deleteDialog = false
        },
        onDismissRequest = { deleteDialog = false },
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

// ---- 顶部预设 chips（上游 PresetChips：不装卡，选中转强调色） ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TonePresetChips(
    prescription: Prescription,
    onApplyPreset: (TonePreset) -> Unit,
) {
    FlowRow(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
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

// ---- 我的方案（Android 特有，跟在母带分区之后） ----

/** 「我的方案」分区：方案 chips + 管理/导入导出动作（沿用出厂预设的 chips 形态）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneSchemesSection(
    prescription: Prescription,
    library: SchemeLibrary,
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

// ---- 网格 ----

/** 效果链/细化分区里的一格滑杆（上游 AudioEffectGrid 的网格项）。 */
@Composable
private fun ToneEffectSlider(
    prescription: Prescription,
    param: EffectParam,
    onEffect: (EffectParam, Float) -> Unit,
) {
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

/** 母带分区里的一格滑杆。 */
@Composable
private fun ToneMasterSlider(
    prescription: Prescription,
    param: MasterParam,
    onMaster: (MasterParam, Float) -> Unit,
) {
    val value = prescription.masterValue(param)
    ToneSliderRow(
        title = masterLabel(param),
        valueText = masterValueText(param, value),
        fraction = masterFraction(param, value),
        onChange = { fraction -> onMaster(param, masterFromFraction(param, fraction)) },
    )
}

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

/** 效果链分区：上游 AudioEffectGrid 的九项滑杆，顺序即上游信号流顺序。 */
private val CHAIN_PARAMS = listOf(
    EffectParam.HIGHPASS_HZ,
    EffectParam.LOWPASS_HZ,
    EffectParam.DRIVE,
    EffectParam.CRUSH,
    EffectParam.WOW,
    EffectParam.NOISE,
    EffectParam.WIDTH,
    EffectParam.SPACE,
    EffectParam.PUNCH,
)

/** 混响细化分区（Android 特有，配合效果链里的「空间混响」）。 */
private val REVERB_FINE_PARAMS = listOf(
    EffectParam.REVERB_ROOM,
    EffectParam.REVERB_DAMP,
    EffectParam.REVERB_PREDELAY_MS,
)

/** 压缩细化分区（Android 特有，配合效果链里的「动态压缩」）。 */
private val COMP_FINE_PARAMS = listOf(
    EffectParam.COMP_THRESHOLD_DB,
    EffectParam.COMP_RATIO,
    EffectParam.COMP_ATTACK_MS,
    EffectParam.COMP_RELEASE_MS,
)

/** 母带三分区的滑杆清单。 */
private val PREAMP_PARAMS = listOf(MasterParam.PREAMP_DB, MasterParam.CLARITY, MasterParam.LOUDNESS)
private val IMAGE_PARAMS = listOf(MasterParam.CROSSFEED, MasterParam.BALANCE)
private val OUTPUT_PARAMS = listOf(
    MasterParam.LIMITER_THRESHOLD_DB, MasterParam.OUTPUT_CEILING_DB, MasterParam.DITHER,
)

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
    EffectParam.REVERB_ROOM -> effects.reverbRoom
    EffectParam.REVERB_DAMP -> effects.reverbDamp
    EffectParam.REVERB_PREDELAY_MS -> effects.reverbPreDelayMs
    EffectParam.COMP_THRESHOLD_DB -> effects.compThresholdDb
    EffectParam.COMP_RATIO -> effects.compRatio
    EffectParam.COMP_ATTACK_MS -> effects.compAttackMs
    EffectParam.COMP_RELEASE_MS -> effects.compReleaseMs
}

private fun effectNeutral(param: EffectParam): Float = when (param) {
    EffectParam.HIGHPASS_HZ -> ToneLimits.HIGHPASS_NEUTRAL_HZ
    EffectParam.LOWPASS_HZ -> ToneLimits.LOWPASS_NEUTRAL_HZ
    EffectParam.WIDTH -> ToneLimits.WIDTH_NEUTRAL
    EffectParam.REVERB_ROOM -> ToneLimits.REVERB_ROOM_DEFAULT
    EffectParam.REVERB_DAMP -> ToneLimits.REVERB_DAMP_DEFAULT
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
    EffectParam.REVERB_ROOM -> "房间大小"
    EffectParam.REVERB_DAMP -> "阻尼"
    EffectParam.REVERB_PREDELAY_MS -> "预延迟"
    EffectParam.COMP_THRESHOLD_DB -> "压缩阈值"
    EffectParam.COMP_RATIO -> "压缩比率"
    EffectParam.COMP_ATTACK_MS -> "启动时间"
    EffectParam.COMP_RELEASE_MS -> "释放时间"
}

private fun effectValueText(param: EffectParam, value: Float): String = when (param) {
    EffectParam.HIGHPASS_HZ ->
        if (value <= ToneLimits.HIGHPASS_NEUTRAL_HZ + 1f) "旁路" else formatHzText(value)
    EffectParam.LOWPASS_HZ ->
        if (value >= ToneLimits.LOWPASS_NEUTRAL_HZ - 1f) "旁路" else formatHzText(value)
    EffectParam.WIDTH -> "${(value * 100f).roundToInt()}%"
    EffectParam.REVERB_ROOM -> "${(value * 100f).roundToInt()}%"
    EffectParam.REVERB_DAMP -> "${(value * 100f).roundToInt()}%"
    EffectParam.REVERB_PREDELAY_MS -> if (value < 0.5f) "0 ms" else "${value.roundToInt()} ms"
    EffectParam.COMP_THRESHOLD_DB ->
        if (value == ToneLimits.COMP_AUTO) "自动" else "${value.roundToInt()} dB"
    EffectParam.COMP_RATIO ->
        if (value == ToneLimits.COMP_AUTO) "自动" else String.format(Locale.US, "%.1f×", value)
    EffectParam.COMP_ATTACK_MS ->
        if (value == ToneLimits.COMP_AUTO) "自动" else "${value.roundToInt()} ms"
    EffectParam.COMP_RELEASE_MS ->
        if (value == ToneLimits.COMP_AUTO) "自动" else "${value.roundToInt()} ms"
    else -> formatAmountText(value)
}

private fun effectFraction(param: EffectParam, value: Float): Float = when (param) {
    EffectParam.HIGHPASS_HZ ->
        logFreqToFraction(value, ToneLimits.HIGHPASS_HZ.start, ToneLimits.HIGHPASS_HZ.endInclusive)
    EffectParam.LOWPASS_HZ ->
        logFreqToFraction(value, ToneLimits.LOWPASS_HZ.start, ToneLimits.LOWPASS_HZ.endInclusive)
    EffectParam.WIDTH -> (value / ToneLimits.WIDTH.endInclusive).coerceIn(0f, 1f)
    EffectParam.REVERB_ROOM ->
        ((value - ToneLimits.REVERB_ROOM.start) /
            (ToneLimits.REVERB_ROOM.endInclusive - ToneLimits.REVERB_ROOM.start))
    EffectParam.REVERB_DAMP -> value.coerceIn(0f, 1f)
    EffectParam.REVERB_PREDELAY_MS -> (value / ToneLimits.REVERB_PREDELAY_MS.endInclusive)
    EffectParam.COMP_THRESHOLD_DB ->
        ((value - ToneLimits.COMP_THRESHOLD_DB.start) /
            (ToneLimits.COMP_THRESHOLD_DB.endInclusive - ToneLimits.COMP_THRESHOLD_DB.start))
    EffectParam.COMP_RATIO ->
        ((value - ToneLimits.COMP_RATIO.start) /
            (ToneLimits.COMP_RATIO.endInclusive - ToneLimits.COMP_RATIO.start))
    EffectParam.COMP_ATTACK_MS ->
        ((value - ToneLimits.COMP_ATTACK_MS.start) /
            (ToneLimits.COMP_ATTACK_MS.endInclusive - ToneLimits.COMP_ATTACK_MS.start))
    EffectParam.COMP_RELEASE_MS ->
        ((value - ToneLimits.COMP_RELEASE_MS.start) /
            (ToneLimits.COMP_RELEASE_MS.endInclusive - ToneLimits.COMP_RELEASE_MS.start))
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
    EffectParam.REVERB_ROOM ->
        (ToneLimits.REVERB_ROOM.start +
            fraction * (ToneLimits.REVERB_ROOM.endInclusive - ToneLimits.REVERB_ROOM.start))
    EffectParam.REVERB_DAMP -> fraction
    EffectParam.REVERB_PREDELAY_MS ->
        (fraction * ToneLimits.REVERB_PREDELAY_MS.endInclusive).roundToInt().toFloat()
    EffectParam.COMP_THRESHOLD_DB ->
        (ToneLimits.COMP_THRESHOLD_DB.start +
            fraction * (ToneLimits.COMP_THRESHOLD_DB.endInclusive - ToneLimits.COMP_THRESHOLD_DB.start))
            .roundToInt().toFloat().coerceIn(ToneLimits.COMP_THRESHOLD_DB.start, ToneLimits.COMP_THRESHOLD_DB.endInclusive)
    EffectParam.COMP_RATIO ->
        (ToneLimits.COMP_RATIO.start +
            fraction * (ToneLimits.COMP_RATIO.endInclusive - ToneLimits.COMP_RATIO.start))
            .let { (it * 10f).roundToInt() / 10f }
    EffectParam.COMP_ATTACK_MS ->
        (ToneLimits.COMP_ATTACK_MS.start +
            fraction * (ToneLimits.COMP_ATTACK_MS.endInclusive - ToneLimits.COMP_ATTACK_MS.start))
            .roundToInt().toFloat()
    EffectParam.COMP_RELEASE_MS ->
        (ToneLimits.COMP_RELEASE_MS.start +
            fraction * (ToneLimits.COMP_RELEASE_MS.endInclusive - ToneLimits.COMP_RELEASE_MS.start))
            .roundToInt().toFloat()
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
