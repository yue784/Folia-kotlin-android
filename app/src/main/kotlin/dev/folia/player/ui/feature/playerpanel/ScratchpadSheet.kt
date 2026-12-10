package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.Track
import dev.folia.player.ui.screen.command.LocalScratchpadSurface
import dev.folia.player.ui.screen.command.ScratchpadAction
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.flow.Flow
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 速记簿（契约 06 附决策 3 / 契约 01 scratchpad）。
 *
 * sonnet 的速记簿不是面板页签，是一块独立的画布；kt 原来把它做成了 `NOTE` 页签。
 * 现在收回到独立 Sheet：左缘纸边把手、队列页签的「速记簿」出口都开这一扇，
 * 面板页签栏回到 sonnet 的 6+2 集合。
 *
 * 内容按曲目 id 存（一条曲子一张纸），这里把「写过东西的曲子」列成横向 chips，
 * 方便在几首之间来回对照；当前曲目永远在第一位。
 */
@Composable
fun ScratchpadSheet(
    track: Track?,
    tracks: List<Track>,
    notes: Map<String, String>,
    noteFlow: (String) -> Flow<String>,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    // 有便签的曲子（按队列/曲库顺序），当前曲目排最前。
    val noted = remember(notes, tracks, track?.id) {
        val listed = tracks.filter { notes[it.id]?.isNotBlank() == true }
        val current = track
        buildList {
            if (current != null) add(current)
            listed.forEach { if (it.id != current?.id) add(it) }
        }
    }
    var selectedId by rememberSaveable(track?.id) { mutableStateOf(track?.id) }
    val selected = noted.firstOrNull { it.id == selectedId } ?: noted.firstOrNull()

    // 命令面板的「清空当前速记」：存储置空 + 这个 tick 让输入框一起重置。
    var resetTick by remember { mutableIntStateOf(0) }
    val selectedIndex = noted.indexOfFirst { it.id == selected?.id }

    // 速记簿作用域：关闭 / 上一篇 / 下一篇 / 清空当前。Dialog 卸载即撤销。
    val scratchScope = LocalScratchpadSurface.current
    val scratchToken = remember { Any() }
    DisposableEffect(scratchScope, scratchToken) {
        onDispose { scratchScope?.detach(scratchToken) }
    }
    LaunchedEffect(scratchScope, scratchToken, selected?.id, selectedIndex, noted.size, notes) {
        scratchScope?.attach(
            token = scratchToken,
            title = selected?.title ?: "速记簿",
            detail = buildString {
                append("${notes.count { it.value.isNotBlank() }} 首写过")
                if (noted.isNotEmpty()) append(" · 第 ${selectedIndex + 1}/${noted.size} 篇")
            },
            available = buildSet {
                add(ScratchpadAction.CLOSE)
                if (selectedIndex > 0) add(ScratchpadAction.PREV_TRACK)
                if (selectedIndex >= 0 && selectedIndex < noted.size - 1) add(ScratchpadAction.NEXT_TRACK)
                if (selected != null) add(ScratchpadAction.CLEAR_CURRENT)
            },
            currentKey = "",
            handler = { action ->
                when (action) {
                    ScratchpadAction.CLOSE -> onDismiss()
                    ScratchpadAction.PREV_TRACK ->
                        if (selectedIndex > 0) selectedId = noted[selectedIndex - 1].id
                    ScratchpadAction.NEXT_TRACK ->
                        if (selectedIndex in 0 until noted.size - 1) selectedId = noted[selectedIndex + 1].id
                    ScratchpadAction.CLEAR_CURRENT -> {
                        selected?.let { onSave(it.id, "") }
                        resetTick++
                    }
                }
            },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.lg)
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 560.dp)
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(FoliaRadius.window))
                    .background(colors.window)
                    .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.window))
                    .foliaTap(onClick = {})
                    .padding(FoliaSpacing.lg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "速记簿",
                            color = colors.primary,
                            fontSize = FoliaType.headline,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "停手 0.7 秒自动保存 · ${notes.count { it.value.isNotBlank() }} 首写过",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }
                    FoliaIconButton(
                        icon = FoliaIcons.Close,
                        contentDescription = "关闭速记簿",
                        onClick = onDismiss,
                        size = 28.dp,
                        iconSize = 16.dp,
                        tint = colors.textSecondary,
                    )
                }

                if (noted.isEmpty()) {
                    Text(
                        text = "还没有可写的曲目：先在播放页播一首，再来这里写。",
                        color = colors.textSecondary,
                        fontSize = FoliaType.row,
                        modifier = Modifier.padding(vertical = FoliaSpacing.lg),
                    )
                    return@Column
                }

                Spacer(Modifier.size(FoliaSpacing.sm))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                ) {
                    noted.take(24).forEach { item ->
                        FoliaChip(
                            label = item.title,
                            selected = item.id == selected?.id,
                            onClick = { selectedId = item.id },
                        )
                    }
                }

                Spacer(Modifier.size(FoliaSpacing.sm))
                if (selected != null) {
                    PanelNoteTab(
                        track = selected,
                        note = remember(selected.id) { noteFlow(selected.id) },
                        onSave = { text -> onSave(selected.id, text) },
                        resetSignal = resetTick,
                    )
                }
            }
        }
    }
}
