package dev.folia.player.ui.settings

import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.analysis.FeatureCacheStats
import dev.folia.domain.config.ConfigCodec
import dev.folia.player.analysis.AnalysisStage
import dev.folia.player.platform.StorageAccess
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 存储页的真实子组（契约 11 §2.2）。
 *
 * 1. **在线缓存**：展示「缓存了多少首 / 占多大」，并提供带二次确认的清空按钮。
 *    统计与删除都走 [dev.folia.domain.repository.OnlineAudioCache]，与播放共用同一实例。
 * 2. **曲库扫描**：自动扫描开关在上面的 [SpecList]（`local_library_auto_scan`），
 *    这里只补「上次扫描」与「立即重扫」——状态要看得见，否则用户不知道监听有没有在工作。
 * 3. **歌词文件访问**：同名歌词文件只能按路径读，「所有文件访问」未开时这里给一个跳系统设置的入口
 *    （API 33 起 `READ_MEDIA_AUDIO` 只覆盖音频本身，见 [StorageAccess]）。
 * 4. **配置码**：把本端全部设置项编成一段可复制的文本，换机时贴回来。
 *    sonnet 的 `ConfigTransferRows` 还带主题与三十组可视化参数，本端没有那套 store，
 *    所以只带真实存在的设置表；导入前先列差异，用户确认后才写。
 */
@Composable
fun StorageExtras(
    values: Map<String, String>,
    onSetAll: (Map<String, String>) -> Unit,
    lastScanAt: Long?,
    scanning: Boolean,
    onRescan: () -> Unit,
    cacheViewModel: StorageCacheViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val clipboard = LocalClipboardManager.current

    val cacheStats by cacheViewModel.stats.collectAsStateWithLifecycle()
    val clearing by cacheViewModel.clearing.collectAsStateWithLifecycle()
    val lastCleared by cacheViewModel.lastCleared.collectAsStateWithLifecycle()
    val featureStats by cacheViewModel.featureStats.collectAsStateWithLifecycle()
    val featureClearing by cacheViewModel.featureClearing.collectAsStateWithLifecycle()
    val featureCleared by cacheViewModel.featureCleared.collectAsStateWithLifecycle()
    val analysisState by cacheViewModel.analysisState.collectAsStateWithLifecycle()
    var confirmingClear by remember { mutableStateOf(false) }
    var confirmingFeatureClear by remember { mutableStateOf(false) }

    // 每次打开存储页都重算：用户可能刚从播放页退回来，缓存数已经变了。
    LaunchedEffect(Unit) { cacheViewModel.refresh() }

    var exported by remember { mutableStateOf<String?>(null) }
    var importText by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<List<ConfigCodec.Diff>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val cacheEnabled = values["enable_media_cache"] != "false"
    // 模型开关默认关：关着时不要显示「N 首待算」让人以为只是还没轮到。
    val beatModelOn = values["beat_model_enabled"] == "true"

    // 「所有文件访问」是跳系统设置授权的，用户回来后页面不会重建，得自己重查一次。
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var allFilesGranted by remember { mutableStateOf(StorageAccess.isAllFilesGranted()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allFilesGranted = StorageAccess.isAllFilesGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    FoliaSettingsGroup(title = "在线缓存") {
        FoliaSettingRow(
            title = "已缓存歌曲",
            // 开关关掉后这行不能还写着「会缓存」：用户刚拨的开关就在上面两行。
            subtitle = if (cacheEnabled) {
                "听过的在线歌曲会在 Wi-Fi 下按 320k 加密缓存到本机，再次播放不再走网络；移动数据下不下载"
            } else {
                "缓存已关闭：不再新增下载，已缓存的部分仍可播放"
            },
            first = true,
        ) {
            val stats = cacheStats
            Text(
                text = when {
                    stats == null -> "统计中…"
                    stats.songs == 0 -> "暂无缓存"
                    else -> "${stats.songs} 首 · ${formatBytes(stats.bytes)}"
                },
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        FoliaSettingRow(
            title = "清除缓存",
            subtitle = when {
                clearing -> "正在删除…"
                confirmingClear -> "删除后不可恢复；正在播放的这首会继续放完"
                else -> "释放缓存占用的全部空间，下次播放重新下载"
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                if (confirmingClear) {
                    FoliaTextButton(
                        text = "取消",
                        color = colors.textSecondary,
                        onClick = { confirmingClear = false },
                    )
                    FoliaTextButton(
                        text = "确认",
                        color = colors.accent,
                        onClick = {
                            confirmingClear = false
                            cacheViewModel.clear()
                        },
                    )
                } else {
                    FoliaTextButton(
                        text = if (clearing) "清除中" else "清除",
                        enabled = !clearing && (cacheStats?.songs ?: 0) > 0,
                        onClick = { confirmingClear = true },
                    )
                }
            }
        }
        lastCleared?.takeIf { it.songs > 0 }?.let { cleared ->
            Text(
                text = "已清除 ${cleared.songs} 首，释放 ${formatBytes(cleared.bytes)}",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(horizontal = FoliaSpacing.sm, vertical = 6.dp),
            )
        }
    }

    FoliaSettingsGroup(title = "音轨分析数据") {
        FoliaSettingRow(
            title = "已分析曲目",
            subtitle = buildString {
                append("过渡靠它对齐鼓点、跳过首尾静音、判断低频厚不厚；没分析过的曲子会退化为固定时长。")
                if (beatModelOn) {
                    append("拍点一首约十几秒到半分钟，播到哪首就先算哪首、顺带算后面两首")
                } else {
                    append("节拍模型当前关闭：只用轻量追踪器算 BPM + 段落，拍点/重拍不写入；可在「播放页」打开")
                }
                val s = featureStats
                if (s != null && s.separated > 0) append("；其中 ${s.separated} 首做过四轨分离")
            },
            first = true,
        ) {
            val s = featureStats
            val a = analysisState
            val cached = cacheStats?.songs ?: 0
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = when {
                        s == null -> "统计中…"
                        a.running -> buildString {
                            append("分析中 ${a.done}/${a.total}")
                            val stage = when (a.stage) {
                                AnalysisStage.LOADING_MODEL -> "加载模型"
                                AnalysisStage.DECODING -> "解码"
                                AnalysisStage.INFERRING -> "推理"
                                AnalysisStage.IDLE -> null
                            }
                            if (stage != null) append(" · $stage")
                        }
                        s.tracks == 0 && cached > 0 -> "0 首已分析（已缓存 $cached 首）"
                        s.tracks == 0 -> "暂无"
                        else -> "${s.tracks} 首中 ${s.analyzed} 首 · ${formatBytes(s.bytes)}" +
                            beatBreakdown(s, beatModelOn)
                    },
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
                if (!a.running && a.lastError != null) {
                    Text(
                        text = "上次失败：${a.lastError}",
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                }
            }
        }
        FoliaSettingRow(
            title = "立即分析",
            subtitle = if (beatModelOn) {
                "不等后台调度，现在就把已缓存歌曲的 BPM 与拍点算出来；每首十几秒到半分钟"
            } else {
                "不等后台调度，现在就把已缓存歌曲的 BPM、段落与首尾静音算出来（节拍模型关闭，不算拍点）"
            },
        ) {
            FoliaTextButton(
                text = if (analysisState.running) "分析中…" else "开始",
                color = if (analysisState.running) colors.textTertiary else colors.textSecondary,
                onClick = { cacheViewModel.analyzeNow() },
            )
        }
        FoliaSettingRow(
            title = "清除分析数据",
            subtitle = when {
                featureClearing -> "正在删除…"
                confirmingFeatureClear -> "删除后不可恢复；下次播放会重新分析，首播时过渡会退化为固定时长"
                else -> "只删 BPM / 拍点 / 静音 / 分离结果，不动歌本身与在线缓存"
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                if (confirmingFeatureClear) {
                    FoliaTextButton(
                        text = "取消",
                        color = colors.textSecondary,
                        onClick = { confirmingFeatureClear = false },
                    )
                    FoliaTextButton(
                        text = "确认",
                        color = colors.accent,
                        onClick = {
                            confirmingFeatureClear = false
                            cacheViewModel.clearFeatures()
                        },
                    )
                } else {
                    FoliaTextButton(
                        text = if (featureClearing) "清除中" else "清除",
                        enabled = !featureClearing && (featureStats?.isEmpty == false),
                        onClick = { confirmingFeatureClear = true },
                    )
                }
            }
        }
        featureCleared?.takeIf { !it.isEmpty }?.let { cleared ->
            Text(
                // 补一句「正在重新分析」：清完会立刻重排任务，统计里的曲目数很快又涨回来，
                // 不说明的话用户会以为「清了但没清掉」。
                text = "已清除 ${cleared.tracks} 首的分析结果，释放 ${formatBytes(cleared.bytes)}；正在重新分析",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(horizontal = FoliaSpacing.sm, vertical = 6.dp),
            )
        }
    }

    FoliaSettingsGroup(title = "歌词文件访问") {
        FoliaSettingRow(
            title = "同名歌词文件",
            subtitle = when {
                allFilesGranted ->
                    "已可读取歌曲同目录下的 .lrc / .vtt / .ttml / .qrc / .yrc 及 *.t.lrc 翻译文件"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    "系统只给读音频本身，同目录的歌词文件读不到；开「所有文件访问」后才能识别本地歌词"
                else ->
                    "当前系统版本按路径读文件不受限，无需额外授权"
            },
            first = true,
        ) {
            if (allFilesGranted) {
                Text(
                    text = "已授权",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            } else {
                FoliaTextButton(
                    text = "去授权",
                    onClick = {
                        StorageAccess.openAllFilesSettings(context)
                        // 打开设置页本身失败时不改状态：用户回来时 ON_RESUME 会再查一次真值。
                    },
                )
            }
        }
    }

    FoliaSettingsGroup(title = "曲库扫描") {
        FoliaSettingRow(
            title = "上次扫描",
            subtitle = if (autoScanHint(values)) "媒体库变化时自动重扫" else "自动扫描已关闭，只在启动与手动时扫描",
            first = true,
        ) {
            Text(
                text = lastScanAt?.let { formatTime(it) } ?: "还没扫过",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        FoliaSettingRow(
            title = "立即重扫",
            subtitle = if (scanning) "正在读媒体库…" else "按当前媒体库重新生成曲目列表",
        ) {
            FoliaTextButton(
                text = if (scanning) "扫描中" else "重扫",
                onClick = onRescan,
                enabled = !scanning,
            )
        }
    }

    FoliaSettingsGroup(title = "配置码（备份与导入）") {
        FoliaSettingRow(
            title = "导出设置",
            subtitle = "把 ${values.count { !dev.folia.domain.config.ConfigCodec.isSecretKey(it.key) }} 项已保存的设置编成一段码，可复制到另一台设备（不含 AI 密钥）",
            first = true,
        ) {
            FoliaTextButton(
                text = "生成",
                onClick = {
                    exported = ConfigCodec.encode(values)
                    notice = "已生成，点下面的码可全选复制"
                },
            )
        }
        exported?.let { code ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FoliaSpacing.sm, vertical = 6.dp)
                    .clip(RoundedCornerShape(FoliaRadius.md))
                    .background(colors.fill2)
                    .padding(FoliaSpacing.sm),
            ) {
                SelectionContainer {
                    Text(
                        text = code,
                        color = colors.textSecondary,
                        fontSize = FoliaType.tag,
                        lineHeight = FoliaType.tagLineHeight,
                    )
                }
                Spacer(Modifier.height(6.dp))
                FoliaTextButton(
                    text = "复制",
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        notice = "配置码已复制"
                    },
                )
            }
        }

        FoliaSettingRow(
            title = "导入设置",
            subtitle = "粘贴一段配置码；先看会改动哪些项，确认后再写",
        ) {
            FoliaTextButton(
                text = "检查",
                enabled = importText.isNotBlank(),
                onClick = {
                    val decoded = ConfigCodec.decode(importText)
                    if (decoded == null) {
                        notice = "这段码读不了：确认复制完整，或换一段再试"
                        pending = null
                    } else {
                        val diff = ConfigCodec.diff(values, decoded)
                        pending = diff
                        notice = if (diff.isEmpty()) "与当前设置一致，没有要改的" else null
                    }
                },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.sm, vertical = 6.dp)
                .clip(RoundedCornerShape(FoliaRadius.md))
                .background(colors.fill2)
                .padding(horizontal = FoliaSpacing.sm, vertical = 10.dp),
        ) {
            BasicTextField(
                value = importText,
                onValueChange = {
                    importText = it
                    pending = null
                    notice = null
                },
                textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.tag),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                decorationBox = { inner ->
                    if (importText.isEmpty()) {
                        Text(
                            "FOLIA-CFG-1:…",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }
                    inner()
                },
            )
        }

        pending?.takeIf { it.isNotEmpty() }?.let { diff ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FoliaSpacing.sm, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "将改动 ${diff.size} 项",
                    color = colors.primary,
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.SemiBold,
                )
                // 逐条列出，最多 8 条：足够让用户认出「这是不是我想导的那份」。
                diff.take(8).forEach { item ->
                    Text(
                        text = "${item.key}：${item.current ?: "（无）"} → ${item.incoming ?: "（无）"}",
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                }
                if (diff.size > 8) {
                    Text(
                        "…另有 ${diff.size - 8} 项",
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                }
                FoliaTextButton(
                    text = "应用这 ${diff.size} 项",
                    color = colors.accent,
                    onClick = {
                        // 只覆盖码里真有的键；`incoming == null` 表示当前侧多出来的项，不动它。
                        onSetAll(diff.mapNotNull { d -> d.incoming?.let { d.key to it } }.toMap())
                        notice = "已应用 ${diff.size} 项"
                        pending = null
                        importText = ""
                    },
                )
            }
        }

        notice?.let {
            Text(
                text = it,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(horizontal = FoliaSpacing.sm, vertical = 6.dp),
            )
        }
    }
}

private fun autoScanHint(values: Map<String, String>): Boolean =
    values["local_library_auto_scan"] == "true"

/**
 * 节拍链的分解：有模型拍点 / 待算 / 失败。
 *
 * 三者分开显示，是因为它们的含义完全不同——「待算」还会自己往前跑，
 * 「失败」则永远不会变；只报一个「已分析 N 首」会让「模型没工作」看起来像「还没轮到」。
 */
private fun beatBreakdown(stats: FeatureCacheStats, modelEnabled: Boolean): String {
    val parts = buildList {
        if (stats.beatReady > 0) add("${stats.beatReady} 首有模型拍点")
        if (stats.beatPending > 0) {
            add(if (modelEnabled) "${stats.beatPending} 首待算" else "${stats.beatPending} 首未算（模型关闭）")
        }
        if (stats.beatFailed > 0) add("${stats.beatFailed} 首失败")
    }
    return if (parts.isEmpty()) "" else "（${parts.joinToString("，")}）"
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

/**
 * 字节数 → 人读的大小。
 *
 * 用二进制单位（1024）而不是磁盘厂商标称的十进制：用户在这里关心的是
 * 「缓存占了多少」，与系统设置里显示的数值口径一致才不会对不上。
 */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024)
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
