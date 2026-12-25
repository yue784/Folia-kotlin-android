package dev.folia.player.ui.feature.playlist

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 调整歌单顺序（major `FoliaPlaylistOrderDialog` 的「排歌单」用法）。
 *
 * 只排非收藏歌单：打开时取一份快照，「我喜欢的音乐」固定在最前、不进列表。
 * 保存时由仓储按当前库里的歌单集合校验；编辑期间若歌单有增减，仓储不写并返回 false，
 * 这里提示冲突且不再允许保存（要重新打开）——不会用旧快照盖掉新列表。
 *
 * 与 major 的差异：major 是桌面拖拽编辑器（拖动、多选、暂存区、撤销/重做、按名称排序、
 * 行内封面）；Android 触屏这里用每行上移 / 下移（44dp 热区）完成同一件事：只重排歌单先后。
 * 底部保存 / 取消走 kit 的胶囊按钮（保证 44dp 触控；major 是 32px 的 SheetButton）。
 * 弹窗的安全区与横竖屏由 [FoliaSheet]（`WindowInsets.safeDrawing` + 最大高度）负责。
 */
@Composable
fun PlaylistOrderDialog(
    /** 打开时的歌单摘要（已按当前顺序；收藏歌单自动排除）；弹窗内部只在首次组合时读取快照。 */
    playlists: List<FoliaPlaylistSummary>,
    /** 保存：拿到非收藏歌单 id 的新顺序，结果通过回调返回（Saved / Stale / Failed）。 */
    onSave: (orderedIds: List<String>, onResult: (PlaylistReorderOutcome) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    // 打开那一刻的快照：编辑期间上游摘要流再变，也不改这份草稿（集合变了由保存校验说）。
    // 收藏歌单固定置顶、不进编辑器；即使调用方把完整摘要传进来，这里也只取非收藏。
    val reorderable = remember { playlists.filterNot { it.isFavorite } }
    val initialOrder = remember { reorderable.map { it.id } }
    val playlistsById = remember { reorderable.associateBy { it.id } }
    var order by remember { mutableStateOf(initialOrder) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<PlaylistOrderError?>(null) }
    val changed = order != initialOrder
    val canSave = !saving && error != PlaylistOrderError.Changed && changed

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (saving || target !in order.indices) return
        val next = order.toMutableList()
        val id = next.removeAt(index)
        next.add(target, id)
        order = next
    }

    fun save() {
        if (!canSave) return
        saving = true
        error = null
        onSave(order) { outcome ->
            saving = false
            when (outcome) {
                PlaylistReorderOutcome.Saved -> onDismiss()
                PlaylistReorderOutcome.Stale -> error = PlaylistOrderError.Changed
                PlaylistReorderOutcome.Failed -> error = PlaylistOrderError.Failed
            }
        }
    }

    val footerNote: (@Composable () -> Unit)? = when {
        error == PlaylistOrderError.Changed -> {
            { OrderNote("歌单有增减，请重新打开编辑器以载入最新顺序。", colors.error) }
        }
        error == PlaylistOrderError.Failed -> {
            { OrderNote("保存失败，请重试。", colors.error) }
        }
        changed -> {
            { OrderNote("顺序已改动，尚未保存", colors.textSecondary) }
        }
        else -> null
    }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "调整歌单顺序",
        subtitle = "Folia 歌单 · ${initialOrder.size} 张",
        size = FoliaSheetSize.L,
        fill = true,
        closeDisabled = saving,
        footerNote = footerNote,
        footer = {
            FoliaPillButton(
                text = "取消",
                onClick = onDismiss,
                kind = FoliaPillKind.Glass,
                enabled = !saving,
            )
            FoliaPillButton(
                text = if (saving) "正在保存…" else "保存",
                onClick = { save() },
                kind = FoliaPillKind.Primary,
                enabled = canSave,
            )
        },
    ) {
        if (initialOrder.isEmpty()) {
            FoliaEmptyState(message = "没有可调整顺序的歌单")
            return@FoliaSheet
        }
        FoliaListGroup(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(order, key = { _, id -> id }) { index, id ->
                    val playlist = playlistsById[id]
                    if (playlist != null) {
                        FoliaListRow(
                            title = playlist.name,
                            subtitle = "${playlist.entryCount} 首",
                            titleWeight = FontWeight.Medium,
                            leading = {
                                Text(
                                    text = "${index + 1}",
                                    color = colors.textTertiary,
                                    fontSize = FoliaType.tag,
                                    lineHeight = FoliaType.tagLineHeight,
                                    modifier = Modifier.width(22.dp),
                                )
                            },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FoliaIconButton(
                                        icon = FoliaIcons.KeyboardArrowUp,
                                        contentDescription = "上移「${playlist.name}」",
                                        onClick = { move(index, -1) },
                                        enabled = !saving && index > 0,
                                        size = 32.dp,
                                        iconSize = 18.dp,
                                    )
                                    FoliaIconButton(
                                        icon = FoliaIcons.KeyboardArrowDown,
                                        contentDescription = "下移「${playlist.name}」",
                                        onClick = { move(index, 1) },
                                        enabled = !saving && index < order.lastIndex,
                                        size = 32.dp,
                                        iconSize = 18.dp,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 底部按钮左侧的状态 / 错误提示。 */
@Composable
private fun OrderNote(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = FoliaType.hint,
        lineHeight = FoliaType.hintLineHeight,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

private enum class PlaylistOrderError { Changed, Failed }
