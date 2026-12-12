package dev.folia.player.ui.feature.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/** 新建歌单。 */
@Composable
fun PlaylistCreateDialog(
    onConfirm: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    PlaylistNameDialog(
        title = "新建歌单",
        initial = "",
        confirmText = "创建",
        onConfirm = onConfirm,
        onDelete = null,
        onDismiss = onDismiss,
    )
}

/**
 * 起名 / 改名对话框。
 *
 * [onDelete] 非空时底部多一个「删除歌单」——删除只出现在重命名入口里，不放在列表上：
 * 列表上的删除按钮太容易误触，而删歌单是不可撤销的。
 */
@Composable
fun PlaylistNameDialog(
    title: String,
    initial: String,
    confirmText: String,
    onConfirm: (name: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    var name by rememberSaveable { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = colors.primary, fontSize = FoliaType.rowEmphasis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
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
                if (onDelete != null) {
                    FoliaTextButton(
                        text = "删除歌单",
                        color = colors.error,
                        onClick = {
                            onDelete()
                            onDismiss()
                        },
                    )
                }
            }
        },
        confirmButton = {
            FoliaTextButton(
                text = confirmText,
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                        onDismiss()
                    }
                },
            )
        },
        dismissButton = {
            FoliaTextButton(text = "取消", onClick = onDismiss)
        },
    )
}

/**
 * 导出格式选择（`.folia` 完整 / `.m3u` 通用）。
 *
 * 两种皮肤的导出入口共用这一份：格式差异属于数据层语义，不该各写一遍文案。
 */
@Composable
fun PlaylistExportDialog(
    onFolia: () -> Unit,
    onM3u: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出歌单", color = colors.primary, fontSize = FoliaType.rowEmphasis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                Text(
                    "`.folia` 保留来源与封面，换机、备份用它；`.m3u` 通用，但只保留本地曲目。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                )
                FoliaTextButton(text = "导出 .folia（完整）", onClick = onFolia)
                FoliaTextButton(text = "导出 .m3u（通用）", onClick = onM3u)
            }
        },
        confirmButton = {
            FoliaTextButton(text = "取消", onClick = onDismiss)
        },
    )
}

/**
 * 歌单管理菜单（两个皮肤共用：bravais 收在缝的「更多」里，网格收在标题栏的「更多」里）。
 *
 * [canDelete] 为假时（「我喜欢的音乐」）不画删除项——把不能做的事摆出来再置灰，
 * 只会让人以为界面坏了。
 */
@Composable
fun PlaylistManageDialog(
    canDelete: Boolean,
    onAdd: () -> Unit,
    onManageTracks: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("歌单", color = colors.primary, fontSize = FoliaType.rowEmphasis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                FoliaTextButton(
                    text = "添加曲目",
                    onClick = {
                        onDismiss()
                        onAdd()
                    },
                )
                FoliaTextButton(
                    text = "管理曲目（移动 / 移除）",
                    onClick = {
                        onDismiss()
                        onManageTracks()
                    },
                )
                FoliaTextButton(
                    text = "导出",
                    onClick = {
                        onDismiss()
                        onExport()
                    },
                )
                FoliaTextButton(
                    text = "重命名",
                    onClick = {
                        onDismiss()
                        onRename()
                    },
                )
                if (canDelete) {
                    FoliaTextButton(
                        text = "删除歌单",
                        color = colors.error,
                        onClick = {
                            onDismiss()
                            onDelete()
                        },
                    )
                }
            }
        },
        confirmButton = {
            FoliaTextButton(text = "取消", onClick = onDismiss)
        },
    )
}
