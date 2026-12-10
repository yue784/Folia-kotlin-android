package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.tone.AdvancedTonePanel
import dev.folia.player.ui.tone.SimpleTonePanel
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 调音台 Sheet（契约 06 §4，对应 sonnet `AudioEqualizerDialog`）。
 *
 * 结构逐项对齐：标题「音频效果」+ 右上总开关 → 方案条 → **4 大类 / 8 页签**两级导航 → 内容区。
 * 均衡器页按 sonnet 分成「图形 / 参数」两层：图形层是 31 Hz–16 kHz 的十根定频推子（与 sonnet 的
 * 十段 EQ 同一组频点），参数层保留 kt 的可变段 PEQ（曲线 + 增删段 + Q）。两层不是两套参数：
 * 推子写的就是那 10 段 PEAK，切换、落盘、下发都走同一份 `Prescription`。
 * 其余 7 页按引擎真实存在的 10 节 DSP 接线：
 * 修复=低频/高频截止（PEQ 的低通/高通段）、压缩=前级+限幅、混响=宽度+交叉馈送、
 * 饱和=前级+链末限幅、母带=响度+前级+限幅+抖动、后置均衡=音调 shelf、播放=链路读数。
 * 每页页脚都写清 sonnet 的哪颗算法本端没有、当前滑杆实际控制什么。
 *
 * 调音页（原 `ToneScreen`）整页并进这里：方案管理、简单/高级两层、预设都在这张 Sheet 内，
 * 不再有「面板里点一下跳到另一个整页」的那层多余跳转。
 */
@Composable
fun AudioConsoleSheet(
    snapshot: PlaybackSnapshot,
    onDismiss: () -> Unit,
    viewModel: ToneViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val raw by viewModel.state.collectAsStateWithLifecycle()
    // 存储/引擎往返可能带回 NaN，面板里的滑杆不接受非有限值。
    val prescription = remember(raw) { raw.sanitized() }
    val rawLibrary by viewModel.schemes.collectAsStateWithLifecycle()
    val library = remember(rawLibrary) {
        if (rawLibrary.schemes.isEmpty()) rawLibrary.normalized() else rawLibrary
    }

    var tabName by rememberSaveable { mutableStateOf(ConsoleTab.EQUALIZER.name) }
    var dialog by remember { mutableStateOf<SchemeDialog?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    val tab = ConsoleTab.entries.firstOrNull { it.name == tabName } ?: ConsoleTab.EQUALIZER
    // 一级大类不单独存状态：它由当前二级页签反推，避免"进程重建后大类回到基础、
    // 内容却还停在母带"的错位。
    val group = tab.group
    val enabled = !prescription.passthrough

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.52f))
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.lg)
                    .fillMaxWidth(0.96f)
                    .widthIn(max = 880.dp)
                    .fillMaxHeight(0.92f)
                    .clip(RoundedCornerShape(FoliaRadius.window))
                    .background(colors.window)
                    .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.window))
                    // 吃掉点击，避免点到面板上把 Sheet 关掉。
                    .foliaTap(onClick = {})
                    .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.md),
            ) {
                // ---- 标题 + 总开关 ----
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "音频效果",
                            color = colors.primary,
                            fontSize = FoliaType.headline,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "调音台 · 4 大类 ${ConsoleTab.entries.size} 个模块 · 全部接真实 DSP",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }
                    Text(
                        text = if (enabled) "已开启" else "已关闭",
                        color = if (enabled) colors.accent else colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                    Spacer(Modifier.size(FoliaSpacing.xs))
                    FoliaToggle(
                        checked = enabled,
                        onCheckedChange = { on ->
                            // 总开关 = 整链是否参与：关闭即直通，输出逐位等于原文件。
                            viewModel.dispatch(ToneEdit.SetPassthrough(!on))
                        },
                    )
                    Spacer(Modifier.size(FoliaSpacing.sm))
                    FoliaIconButton(
                        icon = FoliaIcons.Close,
                        contentDescription = "关闭调音台",
                        onClick = onDismiss,
                        size = 28.dp,
                        iconSize = 16.dp,
                        tint = colors.textSecondary,
                    )
                }

                Spacer(Modifier.height(FoliaSpacing.sm))

                // ---- 方案条（原调音页整页的头条搬进来）----
                SchemeRow(
                    library = library,
                    menuOpen = menuOpen,
                    onMenuOpenChange = { menuOpen = it },
                    onSelect = viewModel::selectScheme,
                    onCreate = {
                        dialog = SchemeDialog.Create(
                            suggested = SchemeLibrary.defaultSchemeName(library.schemes.size + 1),
                        )
                    },
                    onRename = { dialog = SchemeDialog.Rename(library.active.id, library.active.name) },
                    onDelete = { dialog = SchemeDialog.Delete(library.active.id, library.active.name) },
                    onReset = { confirmReset = true },
                )

                Spacer(Modifier.height(FoliaSpacing.sm))

                // ---- 一级：4 大类 ----
                FoliaSegmented(
                    options = ConsoleGroup.entries,
                    selected = group,
                    onSelect = { next -> tabName = next.tabs.first().name },
                    label = { it.label },
                )

                // ---- 二级：本大类下的页签 ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    group.tabs.forEach { candidate ->
                        FoliaTextButton(
                            text = candidate.label,
                            onClick = { tabName = candidate.name },
                            color = if (candidate == tab) colors.primary else colors.textTertiary,
                            container = if (candidate == tab) colors.fill2 else androidx.compose.ui.graphics.Color.Transparent,
                            horizontalPadding = 10.dp,
                            verticalPadding = 4.dp,
                        )
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))

                // ---- 内容区 ----
                // 总开关关掉时整块压暗（sonnet `AudioEqualizerDialog.tsx:278` 的 opacity-40）：
                // 仍然可以调，调完会自动解开直通，只是此刻听到的不是这些参数。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .alpha(if (enabled) 1f else 0.4f)
                        .padding(top = FoliaSpacing.sm),
                ) {
                    when (tab) {
                        ConsoleTab.EQUALIZER -> EqualizerPane(
                            viewModel = viewModel,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.REPAIR -> RepairPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.COMPRESSOR -> CompressorPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.REVERB -> ReverbPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.SATURATION -> SaturationPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.MASTERING -> MasteringPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.POST_EQ -> PostEqPaneContent(
                            prescription = prescription,
                            onEdit = viewModel::dispatch,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleTab.PLAYBACK -> ConsoleChainPane(
                            snapshot = snapshot,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    // ---- 方案对话框（新建 / 重命名 / 删除 / 恢复默认）----
    when (val current = dialog) {
        null -> Unit

        is SchemeDialog.Create -> NameDialog(
            title = "新建方案",
            initial = current.suggested,
            confirmLabel = "创建",
            onDismiss = { dialog = null },
            onConfirm = { name ->
                viewModel.createScheme(name)
                dialog = null
            },
        )

        is SchemeDialog.Rename -> NameDialog(
            title = "重命名方案",
            initial = current.currentName,
            confirmLabel = "保存",
            onDismiss = { dialog = null },
            onConfirm = { name ->
                viewModel.renameScheme(current.id, name)
                dialog = null
            },
        )

        is SchemeDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("删除方案？") },
            text = { Text("「${current.name}」及其全部调音参数将被删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteScheme(current.id)
                        dialog = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) { Text("取消") }
            },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认？") },
            text = { Text("直通开启、清空所有 EQ 段、宽度回到 100%。只影响当前方案。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.reset()
                        confirmReset = false
                    },
                ) { Text("恢复") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 导航模型
// ---------------------------------------------------------------------------

/** 一级大类（`AudioEqualizerDialog.tsx:59-64`），顺序按信号处理流程排。 */
private enum class ConsoleGroup(val label: String) {
    BASE("基础"),
    COLOR("染色"),
    MASTER("总线"),
    PLAY("播放"),
    ;

    val tabs: List<ConsoleTab>
        get() = ConsoleTab.entries.filter { it.group == this }
}

/** 二级页签（`ConsoleTabId`，8 个）。 */
private enum class ConsoleTab(
    val label: String,
    val group: ConsoleGroup,
) {
    EQUALIZER("均衡器", ConsoleGroup.BASE),
    REPAIR("修复", ConsoleGroup.BASE),
    COMPRESSOR("压缩器", ConsoleGroup.BASE),
    REVERB("混响", ConsoleGroup.COLOR),
    SATURATION("饱和", ConsoleGroup.COLOR),
    MASTERING("母带", ConsoleGroup.MASTER),
    POST_EQ("后置均衡", ConsoleGroup.MASTER),
    PLAYBACK("播放", ConsoleGroup.PLAY),
}

// ---------------------------------------------------------------------------
// 页签内容
// ---------------------------------------------------------------------------

/** 均衡器页：简单 / 高级两层，共用同一份 [ToneViewModel] 状态（原调音页的两个面板）。 */
@Composable
private fun EqualizerPane(
    viewModel: ToneViewModel,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val raw by viewModel.state.collectAsStateWithLifecycle()
    val prescription = remember(raw) { raw.sanitized() }
    var advanced by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        if (!enabled) {
            Text(
                text = "总开关关着：下面的调整会保存，但整条链不参与（输出等于原文件）。",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        FoliaSegmented(
            options = listOf(false, true),
            selected = advanced,
            onSelect = { advanced = it },
            // 「图形」= 十根定频推子（sonnet 的十段 EQ），「参数」= 曲线 + 逐段改频率/Q。
            // 两者读写的是同一份配方：推子推上去，参数页那一段的增益立刻跟着变。
            label = { if (it) "参数" else "图形" },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        if (advanced) {
            AdvancedTonePanel(
                prescription = prescription,
                onEdit = viewModel::dispatch,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            SimpleTonePanel(
                prescription = prescription,
                onEdit = viewModel::dispatch,
                onOpenAdvanced = { advanced = true },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

/**
 * 播放页：本端真实存在的两件事——链路读数与整链直通。
 *
 * sonnet 的 `PlaybackPane` 是播放行为参数（过渡等），那套在 kt 引擎里没有实现；
 * 这里换成玩家真正能操作、也确实改变输出的东西，并在页脚说清楚差异。
 */
@Composable
private fun ConsoleChainPane(
    snapshot: PlaybackSnapshot,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        ConsoleChainContent(snapshot = snapshot)
        Spacer(Modifier.height(FoliaSpacing.sm))
        Text(
            text = "本页对应 sonnet 的「播放」页，但内容按本端能力重写：这里放的是链路读数与直通，" +
                "不是过渡 / 淡入淡出参数——那两个键在引擎里还没有消费者，画出来就是假开关。",
            color = FoliaTheme.colors.textTertiary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
        )
    }
}

/** 缺模块页已撤销：8 页全部接真实 DSP，见 `ConsolePanes.kt`。 */

// ---------------------------------------------------------------------------
// 方案条与对话框（原 ToneScreen 的私有件，随页面一起搬进来）
// ---------------------------------------------------------------------------

@Composable
private fun SchemeRow(
    library: SchemeLibrary,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
    ) {
        library.schemes.forEach { scheme ->
            FoliaChip(
                label = scheme.name,
                selected = scheme.id == library.active.id,
                onClick = { if (scheme.id != library.active.id) onSelect(scheme.id) },
            )
        }
        FoliaTextButton(text = "＋ 新建", onClick = onCreate)
        Box {
            FoliaTextButton(text = "⋯", onClick = { onMenuOpenChange(true) })
            DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                DropdownMenuItem(
                    text = { Text("重命名当前方案") },
                    onClick = {
                        onMenuOpenChange(false)
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text("删除当前方案") },
                    enabled = library.schemes.size > 1,
                    onClick = {
                        onMenuOpenChange(false)
                        onDelete()
                    },
                )
            }
        }
        FoliaTextButton(text = "重置", onClick = onReset, color = FoliaTheme.colors.textSecondary)
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val cleaned = SchemeLibrary.sanitizeName(text)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(SchemeLibrary.MAX_NAME_LENGTH) },
                singleLine = true,
                label = { Text("方案名") },
                supportingText = { Text("最多 ${SchemeLibrary.MAX_NAME_LENGTH} 个字符") },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(cleaned) }, enabled = cleaned.isNotEmpty()) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private sealed interface SchemeDialog {
    data class Create(val suggested: String) : SchemeDialog
    data class Rename(val id: String, val currentName: String) : SchemeDialog
    data class Delete(val id: String, val name: String) : SchemeDialog
}
