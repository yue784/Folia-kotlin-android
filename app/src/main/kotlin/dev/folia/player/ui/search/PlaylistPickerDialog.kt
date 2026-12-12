package dev.folia.player.ui.search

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 「加入歌单」选择器。
 *
 * 只负责选目标 / 起名字，不负责写入：写入走 [dev.folia.player.ui.feature.playlist.PlaylistViewModel]，
 * 由它统一给出「已加入 / 已在歌单里」的结果。这样搜索页、集合页、播放页三个入口
 * 不需要各自再写一遍去重逻辑。
 *
 * 「已在」不再在列表上逐项判断：摘要不含条目，为了显示这两个字去读每张歌单的全部条目
 * 会让弹窗卡一下。重复由仓储的唯一索引兜底，结果通过一次性提示告诉用户。
 */
@Composable
fun PlaylistPickerDialog(
    title: String,
    playlists: List<FoliaPlaylistSummary>,
    onAdd: (playlistId: String) -> Unit,
    onCreate: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    var creating by rememberSaveable { mutableStateOf(playlists.isEmpty()) }
    var name by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (creating) "新建歌单" else "加入歌单",
                color = colors.primary,
                fontSize = FoliaType.rowEmphasis,
            )
        },
        text = {
            Column {
                Text(
                    text = title,
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                if (creating) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.row),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(FoliaRadius.md))
                            .background(colors.fill2)
                            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(playlists, key = { it.id }) { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(FoliaRadius.md))
                                    .foliaClickable { onAdd(playlist.id) }
                                    .padding(horizontal = FoliaSpacing.sm, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        color = colors.primary,
                                        fontSize = FoliaType.row,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = "${playlist.entryCount} 首",
                                        color = colors.textTertiary,
                                        fontSize = FoliaType.tag,
                                    )
                                }
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(FoliaRadius.md))
                                    .foliaClickable { creating = true }
                                    .padding(horizontal = FoliaSpacing.sm, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    FoliaIcons.Add,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.width(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "新建歌单",
                                    color = colors.accent,
                                    fontSize = FoliaType.row,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) {
                FoliaTextButton(
                    text = "创建",
                    onClick = {
                        val trimmed = name.trim()
                        if (trimmed.isNotEmpty()) onCreate(trimmed)
                    },
                )
            }
        },
        dismissButton = {
            FoliaTextButton(
                text = "取消",
                onClick = onDismiss,
            )
        },
    )
}
