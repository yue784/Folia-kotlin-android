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
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.ScratchpadTags
import dev.folia.domain.model.Track
import dev.folia.player.ui.screen.command.LocalScratchpadSurface
import dev.folia.player.ui.screen.command.ScratchpadAction
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextField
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
    /** 全部便签标签（全局表 + 标签下曲目）；默认空 = 旧调用方不显示标签编辑，保持兼容。 */
    tagState: ScratchpadTagState = ScratchpadTagState(),
    /** 给当前曲目加标签；由调用方接到仓库（失败/重复由规则忽略）。 */
    onAddTag: (String, String) -> Unit = { _, _ -> },
    /** 从当前曲目移除标签。 */
    onRemoveTag: (String, String) -> Unit = { _, _ -> },
    /** 打开时选中的标签（首页 Folia「标签」页点卡进入）。 */
    initialTag: String? = null,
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
    // 标签视图：首页点标签卡（initialTag）或速记簿里点标签 chip，进入「这个标签下有哪些歌」。
    val allTracks = remember(tracks, track) {
        (listOfNotNull(track) + tracks).distinctBy { it.id }
    }
    val allTrackIds = remember(allTracks) { allTracks.map { it.id }.toSet() }
    val tagGroups = remember(tagState, allTrackIds) {
        ScratchpadTags.tagGroups(tagState, allTrackIds)
    }
    val initialTagKey = remember(initialTag) {
        initialTag?.let(ScratchpadTags::normalizeName)?.let(ScratchpadTags::keyOf)
    }
    var activeTagKey by rememberSaveable { mutableStateOf(initialTagKey) }
    LaunchedEffect(initialTagKey) {
        if (initialTagKey != null) activeTagKey = initialTagKey
    }
    val activeTagGroup = tagGroups.firstOrNull { it.tag.key == activeTagKey }
    val tagTracks = remember(activeTagGroup, allTracks) {
        activeTagGroup?.trackIds?.mapNotNull { id -> allTracks.firstOrNull { it.id == id } }.orEmpty()
    }
    var selectedId by rememberSaveable(track?.id) { mutableStateOf(track?.id) }
    LaunchedEffect(activeTagKey, activeTagGroup) {
        if (activeTagKey != null) {
            val ids = activeTagGroup?.trackIds.orEmpty()
            if (selectedId !in ids) selectedId = ids.firstOrNull() ?: selectedId
        }
    }
    val selected = if (activeTagKey != null) {
        tagTracks.firstOrNull { it.id == selectedId } ?: tagTracks.firstOrNull() ?: noted.firstOrNull()
    } else {
        noted.firstOrNull { it.id == selectedId } ?: noted.firstOrNull()
    }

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
                // 标签筛选：全部 / 每个标签（按全局创建顺序）；点标签切到该标签下的曲目。
                if (tagGroups.isNotEmpty() || activeTagKey != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    ) {
                        FoliaChip(
                            label = "全部",
                            selected = activeTagKey == null,
                            onClick = { activeTagKey = null },
                        )
                        tagGroups.forEach { group ->
                            FoliaChip(
                                label = "#${group.tag.name}",
                                selected = activeTagKey == group.tag.key,
                                onClick = {
                                    activeTagKey = group.tag.key
                                    selectedId = group.trackIds.firstOrNull() ?: selectedId
                                },
                            )
                        }
                    }
                    Spacer(Modifier.size(FoliaSpacing.xs))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                ) {
                    val chips = if (activeTagKey != null) tagTracks else noted
                    if (chips.isEmpty() && activeTagKey != null) {
                        Text(
                            text = "这个标签下还没有可显示的曲目",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }
                    chips.take(24).forEach { item ->
                        FoliaChip(
                            label = item.title,
                            selected = item.id == selected?.id,
                            onClick = { selectedId = item.id },
                        )
                    }
                }

                // 标签编辑：当前曲的标签（点按移除）+ 输入新标签（kit 输入框/按钮）。
                if (selected != null) {
                    val selectedTags = tagState.tagsOf(selected.id)
                    var tagInput by rememberSaveable(selected.id) { mutableStateOf("") }
                    Spacer(Modifier.size(FoliaSpacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    ) {
                        Text(
                            text = "标签",
                            color = colors.textSecondary,
                            fontSize = FoliaType.tag,
                        )
                        if (selectedTags.isEmpty()) {
                            Text(
                                text = "还没有标签",
                                color = colors.textTertiary,
                                fontSize = FoliaType.tag,
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                            ) {
                                selectedTags.forEach { tag ->
                                    FoliaChip(
                                        label = "#${tag.name} ×",
                                        selected = true,
                                        onClick = { onRemoveTag(selected.id, tag.key) },
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    ) {
                        FoliaTextField(
                            value = tagInput,
                            onValueChange = { tagInput = it.take(ScratchpadTags.MAX_TAG_LENGTH + 8) },
                            placeholder = "加标签（回车确认）",
                            modifier = Modifier.weight(1f),
                            onDone = {
                                ScratchpadTags.normalizeName(tagInput)?.let { name ->
                                    onAddTag(selected.id, name)
                                    tagInput = ""
                                }
                            },
                            contentDescription = "新标签",
                        )
                        FoliaButton(
                            text = "添加",
                            onClick = {
                                ScratchpadTags.normalizeName(tagInput)?.let { name ->
                                    onAddTag(selected.id, name)
                                    tagInput = ""
                                }
                            },
                            enabled = ScratchpadTags.normalizeName(tagInput) != null,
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
