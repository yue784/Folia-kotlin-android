package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaCheckbox
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/** 首页目录批量模式的一行（当前 section 的一张集合卡）。 */
data class BravaisHomeBatchRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean,
)

/**
 * 首页内批量面板（major `BravaisDirectoryPanel` 的批量部分；本端数据只有 MediaStore 的集合卡，
 * 因此是平铺多选而不是导入根目录树）。
 *
 * 面板只读、只调：选择 / 全选 / 清空 / 播放 / 入队 / 建歌单都由 [BravaisHomeSurface] 投影进来。
 */
class BravaisHomeBatchPanelUi(
    val title: String,
    val meta: String,
    val rows: List<BravaisHomeBatchRow>,
    val emptyLabel: String = "这一页还没有可选择的集合",
    /** 面板底部的操作结果提示（major `BravaisDirectoryPanel` 的 `panel.notice`）。 */
    val notice: BravaisSeamNotice? = null,
    val creating: Boolean = false,
    val name: String = "",
    val onNameChange: (String) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onSelectAll: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onEnqueue: () -> Unit = {},
    val onStartCreate: () -> Unit = {},
    val onCreate: () -> Unit = {},
    val onCancelCreate: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** 批量面板本体：挂在首页缝的 PANEL 形态里（宽 min(420, 视口-52)，竖向）。 */
@Composable
internal fun BravaisHomeBatchPanel(
    panel: BravaisHomeBatchPanelUi,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val selectedCount = panel.rows.count { it.selected }
    val summary = "${panel.meta} · 已选 $selectedCount"
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 标题行：返回（关面板）/ 标题 / 已选计数。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FoliaIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "退出批量",
                onClick = panel.onClose,
                size = 32.dp,
                iconSize = 16.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = panel.title,
                    color = colors.primary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BravaisSeamFlipText(flipKey = summary) {
                    Text(
                        text = summary,
                        color = colors.textSecondary,
                        fontSize = FoliaType.tag,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FoliaChip(
                label = if (selectedCount == panel.rows.size && panel.rows.isNotEmpty()) "取消全选" else "全选",
                selected = selectedCount == panel.rows.size && panel.rows.isNotEmpty(),
                onClick = {
                    if (selectedCount == panel.rows.size && panel.rows.isNotEmpty()) panel.onClear() else panel.onSelectAll()
                },
            )
        }

        // 列表：复用 kit 的列表组 / 行 / 勾选，滚动区独立，不把底部动作挤出面板。
        if (panel.rows.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = panel.emptyLabel,
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                FoliaListGroup {
                    panel.rows.forEach { row ->
                        FoliaListRow(
                            title = row.title,
                            subtitle = row.subtitle,
                            leading = {
                                FoliaCheckbox(
                                    checked = row.selected,
                                    onCheckedChange = { panel.onToggle(row.id) },
                                    contentDescription = "选择 ${row.title}",
                                )
                            },
                            onClick = { panel.onToggle(row.id) },
                        )
                    }
                }
            }
        }

        // 底部动作：播放 / 入队 /「建歌单 ↔ 新建输入框」整块翻牌（major `BravaisSeamFormView` 的 BravaisSeamFlip axis="x"）。
        // 选中为 0 时播放 / 入队 / 建歌单禁用，不假装能执行；空名不提交。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FoliaButton(
                text = "播放",
                onClick = panel.onPlay,
                enabled = selectedCount > 0,
                modifier = Modifier.weight(1f),
            )
            FoliaButton(
                text = "入队",
                onClick = panel.onEnqueue,
                enabled = selectedCount > 0,
                modifier = Modifier.weight(1f),
            )
            BravaisSeamFlip(
                flipKey = if (panel.creating) "creating" else "list",
                axis = BravaisSeamFlipAxis.X,
                modifier = Modifier.weight(1f),
            ) {
                if (panel.creating) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    ) {
                        FoliaTextField(
                            value = panel.name,
                            onValueChange = panel.onNameChange,
                            placeholder = "输入歌单名",
                            modifier = Modifier.weight(1f),
                            onDone = { if (panel.name.isNotBlank() && selectedCount > 0) panel.onCreate() },
                            contentDescription = "批量建歌单的名称",
                        )
                        FoliaButton(
                            text = "创建",
                            onClick = panel.onCreate,
                            enabled = panel.name.isNotBlank() && selectedCount > 0,
                        )
                        FoliaButton(
                            text = "取消",
                            onClick = panel.onCancelCreate,
                            variant = FoliaButtonVariant.Quiet,
                        )
                    }
                } else {
                    FoliaButton(
                        text = "建歌单",
                        onClick = panel.onStartCreate,
                        enabled = selectedCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FoliaButton(
                text = "清空选择",
                onClick = panel.onClear,
                enabled = selectedCount > 0,
                variant = FoliaButtonVariant.Quiet,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "点卡片也可勾选",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        BravaisSeamNoticeView(notice = panel.notice, modifier = Modifier.fillMaxWidth())
    }
}
