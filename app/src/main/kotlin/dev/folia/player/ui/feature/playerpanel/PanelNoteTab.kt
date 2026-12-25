package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.ScratchpadText
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/**
 * 便签页签（契约 01 号 scratchpad）：给当前这首歌写点东西。
 *
 * - 按曲目 id 存：切歌时自动换成那首的便签，不会串味；
 * - 停手 700ms 自动保存（对应设置 `scratchpad_*` 的"随手记"预期，不需要按保存）；
 * - 清空 = 删除这条便签（[ScratchpadText.isBlank] 的语义由仓库保证）。
 */
@Composable
fun PanelNoteTab(
    track: Track?,
    note: Flow<String>,
    onSave: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 「清空当前速记」由命令面板触发：值一变就把输入框重置并撤销未落盘的编辑。 */
    resetSignal: Int = 0,
) {
    val colors = FoliaTheme.colors
    val trackId = track?.id
    // 用 produceState 而不是 collectAsState：切歌时它会把值重置成空串，再收新歌的便签，
    // 不会出现"新歌的输入框里短暂显示上一首内容"。
    val saved by produceState(initialValue = "", key1 = trackId) {
        value = ""
        if (trackId != null) note.collect { value = it }
    }
    // resetSignal 变化 = 外部要求清空：连本地未落盘的草稿一起丢，不能只改存储。
    var text by remember(trackId, resetSignal) { mutableStateOf(if (resetSignal > 0) "" else saved) }
    var dirty by remember(trackId, resetSignal) { mutableStateOf(false) }

    // 存储侧变化（首次读到、或另一处改过）时同步到输入框；正在打字时不抢字。
    LaunchedEffect(saved, trackId) {
        if (!dirty && saved != text) text = saved
    }
    // 停手 700ms 落盘。
    LaunchedEffect(text, trackId) {
        if (dirty) {
            delay(700)
            if (text != saved) onSave(text)
            dirty = false
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "未在播放",
                    color = colors.primary,
                    fontSize = FoliaType.rowEmphasis,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = if (track == null) "先播一首，便有纸可写" else "只属于这首歌的草稿",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
            if (ScratchpadText.charCount(text) > 0) {
                Text(
                    text = "${ScratchpadText.charCount(text)} 字",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.md))

        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 150.dp, max = 260.dp)
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(colors.fill)
                .padding(FoliaSpacing.md),
        ) {
            if (text.isEmpty()) {
                Text(
                    text = "比如：这段贝斯像雨落在铁皮上……",
                    color = colors.textTertiary,
                    fontSize = 13.sp,
                )
            }
            BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    dirty = true
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 240.dp),
                enabled = track != null,
                textStyle = TextStyle(
                    color = colors.primary,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                ),
                cursorBrush = SolidColor(colors.accent),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (text == saved) {
                    if (saved.isEmpty()) "" else "已保存"
                } else {
                    "输入中…"
                },
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
            if (saved.isNotEmpty() || text.isNotEmpty()) {
                Text(
                    text = "清空",
                    color = colors.accent,
                    fontSize = FoliaType.row,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .foliaClickable {
                            text = ""
                            dirty = false
                            onSave("")
                        }
                        .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
                )
            }
        }
    }
}
