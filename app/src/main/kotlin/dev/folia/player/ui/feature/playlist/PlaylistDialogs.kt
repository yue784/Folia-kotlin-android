package dev.folia.player.ui.feature.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetButtonVariant
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaThemedDialog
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
 * 起名 / 改名对话框（major `TextInputDialog` 形态：`s` 弹窗 + 单行输入 + 取消/确认）。
 *
 * [onDelete] 非空时左侧多一个「删除歌单」——删除只出现在重命名入口里，不放在列表上：
 * 列表上的删除按钮太容易误触，而删歌单是不可撤销的。
 * Enter 提交、空串不提交；点遮罩 / 系统返回 / 取消都关闭。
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
    val fieldFocus = remember { FocusRequester() }
    val trimmed = name.trim()

    fun submit() {
        if (trimmed.isNotEmpty()) {
            onConfirm(trimmed)
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { fieldFocus.requestFocus() }
    }

    FoliaThemedDialog(
        open = true,
        onDismissRequest = onDismiss,
        title = title,
        size = FoliaSheetSize.S,
        autoFocus = false,
        footerNote = if (onDelete != null) {
            {
                FoliaTextButton(
                    text = "删除歌单",
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    color = colors.error,
                    container = Color.Transparent,
                    horizontalPadding = 6.dp,
                    verticalPadding = 4.dp,
                )
            }
        } else {
            null
        },
        footer = {
            FoliaSheetButton(text = "取消", onClick = onDismiss)
            FoliaSheetButton(
                text = confirmText,
                onClick = { submit() },
                variant = FoliaSheetButtonVariant.Primary,
                enabled = trimmed.isNotEmpty(),
            )
        },
    ) {
        FoliaTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            height = 36.dp,
            onDone = { submit() },
            contentDescription = title,
            focusRequester = fieldFocus,
        )
    }
}

/**
 * 导出格式选择（`.folia` 完整 / `.m3u` 通用）。
 *
 * 两个皮肤的导出入口共用这一份：格式差异属于数据层语义，不该各写一遍文案。
 * 选择格式由调用方关闭弹窗并启动导出（与旧实现一致）。
 */
@Composable
fun PlaylistExportDialog(
    onFolia: () -> Unit,
    onM3u: () -> Unit,
    onDismiss: () -> Unit,
) {
    FoliaThemedDialog(
        open = true,
        onDismissRequest = onDismiss,
        title = "导出歌单",
        description = "`.folia` 保留来源与封面，换机、备份用它；`.m3u` 通用，但只保留本地曲目。",
        size = FoliaSheetSize.S,
        footer = {
            FoliaSheetButton(text = "取消", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FoliaButton(
                text = "导出 .folia（完整）",
                variant = FoliaButtonVariant.Fill,
                modifier = Modifier.fillMaxWidth(),
                onClick = onFolia,
            )
            FoliaButton(
                text = "导出 .m3u（通用）",
                variant = FoliaButtonVariant.Fill,
                modifier = Modifier.fillMaxWidth(),
                onClick = onM3u,
            )
        }
    }
}

/**
 * 歌单管理菜单（两个皮肤共用：bravais 收在缝的「更多」里，网格收在标题栏的「更多」里）。
 *
 * [canDelete] 为假时（「我喜欢的音乐」）不画删除项——把不能做的事摆出来再置灰，
 * 只会让人以为界面坏了。
 *
 * 保留旧的 AlertDialog 形态给 grid 使用；Bravais 的「更多」已改用 FoliaMenu，不再走这里。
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
