package dev.folia.player.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.player.monet.MonetLyricsViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 设置 → 歌词里的「AI 歌词分词」手动面板（对齐上游歌词分词 surface 的常用动作）：
 * 用当前 AI 连接分词、复制提示词到外部模型、粘贴 JSON / 纯文本结果导入、重置已保存分词。
 * 自动触发仍由「AI 自动断句」开关负责；这里给手动重跑/修正的出口。
 */
@Composable
fun LyricSegmentationTools() {
    val viewModel: MonetLyricsViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.segmentationNotice.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors
    val context = LocalContext.current
    var localNotice by remember { mutableStateOf<String?>(null) }

    val ready = state as? MonetLyricsViewModel.State.Ready
    val lineCount = ready?.lyrics?.lines?.count { it.text.isNotBlank() } ?: 0
    val hasLines = lineCount > 0

    FoliaSettingsGroup(title = "AI 歌词分词") {
        FoliaSettingRow(
            title = "当前歌曲分词",
            subtitle = if (hasLines) "已加载 $lineCount 行歌词；只影响按词排版的歌词样式（花火）" else "先播放一首歌并等歌词加载完成，再回来分词",
            sub = true,
            stacked = true,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    FoliaTextButton(
                        text = "用 AI 分词",
                        onClick = {
                            localNotice = null
                            viewModel.runManualSegmentation()
                        },
                        enabled = hasLines,
                        color = colors.onAccent,
                        container = colors.accent,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                    FoliaTextButton(
                        text = "复制提示词",
                        onClick = {
                            val prompt = viewModel.buildSegmentationPromptForCurrentSong()
                            if (prompt == null) {
                                localNotice = "当前没有可用的歌词行"
                            } else {
                                copyToClipboard(context, prompt)
                                localNotice = "已复制分词提示词（含歌词行），可粘贴到外部 AI 工具"
                            }
                        },
                        enabled = hasLines,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    FoliaTextButton(
                        text = "粘贴结果导入",
                        onClick = {
                            val raw = readClipboard(context)
                            if (raw.isNullOrBlank()) {
                                localNotice = "剪贴板为空"
                            } else {
                                localNotice = null
                                viewModel.importSegmentation(raw)
                            }
                        },
                        enabled = hasLines,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                    FoliaTextButton(
                        text = "重置分词",
                        onClick = {
                            localNotice = null
                            viewModel.resetSegmentation()
                        },
                        enabled = hasLines,
                        color = colors.textSecondary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                }
                val message = localNotice ?: notice
                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        color = colors.textSecondary,
                        fontSize = FoliaType.hint,
                    )
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("Folia Segmentation Prompt", text))
}

private fun readClipboard(context: Context): String? {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
