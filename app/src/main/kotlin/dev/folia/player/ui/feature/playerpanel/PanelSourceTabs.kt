package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 歌词页签要展示的一组状态：当前歌词从哪儿来（本地 sidecar 文件 / 在线匹配 / 无歌词）、
 * 命中的文件与格式、行数，以及是否正在读取/重新匹配。
 */
data class LyricPanelStatus(
    val loading: Boolean = false,
    val sourceLabel: String = "无",
    val detail: String = "",
)

/** 本地歌词格式循环切换的顺序（与设置项 `local_lyric_format_order` 的可选值一致）。 */
private val LYRIC_FORMAT_CYCLE = listOf("lrc", "vtt", "ttml", "qrc", "yrc", "krc")

private fun nextLyricFormat(current: String): String {
    val index = LYRIC_FORMAT_CYCLE.indexOf(current.lowercase())
    return LYRIC_FORMAT_CYCLE[(index + 1).mod(LYRIC_FORMAT_CYCLE.size)]
}

private fun signedMs(value: Int): String = when {
    value > 0 -> "+$value ms"
    else -> "$value ms"
}

/**
 * 歌词页签（对齐 major `OnlineLyricsTab` / `SourceTab` 的歌词组，只保留本端真实能力）：
 *
 * 1. 歌词来源行：当前歌词的真实来源（本地 sidecar 文件名 · 格式 · 行数 / 在线匹配 / 无歌词）；
 * 2. 本地歌词优先：`local_lyrics_priority` 设置（本地 / 在线），缺一份时自动用另一份；
 * 3. 时间轴偏移：`global_lyric_timeline_offset_ms`（±250 ms 步进，重置回 0）；
 * 4. 首选本地歌词格式：`local_lyric_format_order`（点击循环切换）；
 * 5. 「重新匹配歌词」按钮：清缓存后按当前设置重走一遍 sidecar / 在线匹配。
 *
 * 歌词文件导入 / 清空覆盖 / ReplayGain / 每曲偏移在本端没有对应能力，不画假入口。
 */
@Composable
fun PanelLyricTab(
    status: LyricPanelStatus,
    offsetMs: Int,
    localPriority: String,
    formatOrder: String,
    onOffsetChange: (Int) -> Unit,
    onLocalPriorityChange: (String) -> Unit,
    onFormatOrderChange: (String) -> Unit,
    onRematch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val format = formatOrder.lowercase()
    Column(modifier = modifier.fillMaxWidth()) {
        PanelRow(
            label = "歌词",
            hint = status.detail.ifBlank { null },
            trailing = {
                Text(
                    text = status.sourceLabel,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 140.dp),
                )
            },
        )
        PanelRow(
            label = "本地歌词优先",
            hint = "缺一份时自动用另一份",
            trailing = {
                FoliaSegmented(
                    options = listOf("local", "online"),
                    selected = localPriority,
                    onSelect = onLocalPriorityChange,
                    label = { if (it == "local") "本地" else "在线" },
                    fill = false,
                )
            },
        )
        PanelRow(
            label = "时间轴偏移",
            hint = "步进 250 ms，全局生效",
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (offsetMs != 0) {
                        PanelIconButton(
                            icon = FoliaIcons.RotateCcw,
                            contentDescription = "重置歌词偏移",
                            onClick = { onOffsetChange(0) },
                            size = PanelSize.s,
                            iconSize = 13.dp,
                        )
                    }
                    PanelIconButton(
                        icon = FoliaIcons.Minus,
                        contentDescription = "歌词提前 250 毫秒",
                        onClick = { onOffsetChange((offsetMs - 250).coerceIn(-3000, 3000)) },
                        size = PanelSize.s,
                        iconSize = 13.dp,
                    )
                    Text(
                        text = signedMs(offsetMs),
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.width(56.dp),
                    )
                    PanelIconButton(
                        icon = FoliaIcons.Add,
                        contentDescription = "歌词延后 250 毫秒",
                        onClick = { onOffsetChange((offsetMs + 250).coerceIn(-3000, 3000)) },
                        size = PanelSize.s,
                        iconSize = 13.dp,
                    )
                }
            },
        )
        PanelRow(
            label = "首选本地歌词格式",
            hint = "多种同名文件时优先",
            trailing = {
                PanelQuietButton(
                    text = format.uppercase(),
                    onClick = { onFormatOrderChange(nextLyricFormat(format)) },
                )
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            PanelButton(
                text = if (status.loading) "正在匹配…" else "重新匹配歌词",
                icon = FoliaIcons.Search,
                onClick = onRematch,
                enabled = !status.loading,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Navidrome 页签（来源页的在线分支，对齐 major `NaviTab` / `SourceTab` 的结构）：
 * 平台 / 服务器 / 账号 / 状态（`FactList`）与「搜索在线曲库」按钮。
 * 未登录时这一页不在页签栏里（[PanelTab.visible] 决定）。
 */
@Composable
fun PanelNaviTab(
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
    accountViewModel: AccountViewModel = hiltViewModel(),
) {
    val state by accountViewModel.state.collectAsStateWithLifecycle()
    val navidrome = state.navidrome
    val config = navidrome.config
    val statusText = when {
        navidrome.authExpired -> "登录已过期"
        navidrome.signedIn -> "已登录"
        else -> "未配置"
    }
    val facts = listOf(
        PanelFact("平台", "Navidrome"),
        PanelFact("服务器", config?.serverUrl?.trimEnd('/')?.ifBlank { "—" } ?: "—"),
        PanelFact("账号", config?.username?.ifBlank { "—" } ?: "—"),
        PanelFact("状态", statusText),
    )
    Column(modifier = modifier.fillMaxWidth()) {
        PanelFactList(facts = facts)
        PanelGroupLine()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            PanelButton(
                text = "搜索在线曲库",
                icon = FoliaIcons.Search,
                onClick = onSearchOnline,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
