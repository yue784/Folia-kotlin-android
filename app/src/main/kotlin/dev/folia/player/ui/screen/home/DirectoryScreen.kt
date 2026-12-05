package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.DirectorySelection
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.domain.model.batchKey
import dev.folia.domain.model.resolveDirectoryBatchTracks
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.ui.feature.hexgrid.state.rememberHexGridCamera
import dev.folia.player.ui.feature.hexgrid.view.HexGridChrome
import dev.folia.player.ui.feature.hexgrid.view.HexGridItemUi
import dev.folia.player.ui.feature.hexgrid.view.HexGridView
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.screen.command.DirectoryAction
import dev.folia.player.ui.screen.command.LocalDirectorySurface
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 目录页（契约 02 §3 · grid 的 `directory` surface，对应 sonnet `GridMap.tsx`）。
 *
 * 一张全屏六边形墙，铺开**曲库里的全部集合**（所有专辑 + 所有歌手，见 [LocalCollections.allCollections]），
 * 点卡压栈进对应集合。这是导航里此前唯一空缺的 surface——专辑 / 歌手 / 全部歌曲都能从首页卡与
 * 曲目行进入，但没有"一屏看全所有集合"的入口。
 *
 * 视觉与 sonnet `GridMap` 对齐：
 * - 根层 `fixed inset-0` 全屏、日 / 夜底色（`backgroundColor`，本端不再叠在首页上，故用不透明底）；
 * - 顶部 header = 返回圆钮 + 中央标题胶囊（`HexGridChrome`，与集合页同一个）；
 * - 卡片沿用集合页的相纸卡（`HexGridView` / `PolaroidCard`，fullBleed 或 polaroid 由设置决定）。
 *
 * ## 批选（sonnet `GridMapBatchPanel` 的触摸端等价）
 * 触摸端没有 Shift 点选，所以：标题右侧的「选择」进入批选 → 点卡切换选中（不再要求先居中）
 * → 底部浮出一条动作栏（播放 / 入队 / 建歌单 / 全选 / 清空）。选中集是 [DirectorySelection]，
 * 曲目解析走 [resolveDirectoryBatchTracks]（按卡片顺序、跨集合去重）。
 *
 * 同时把这套动作发布到 `LocalDirectorySurface`，命令面板里才会出现 sonnet `directoryCommands`
 * 中本端有宿主的五条——面板与动作栏读同一个可用集，不会一边能点一边不能点。
 */
@Composable
fun DirectoryScreen(
    descriptors: List<LibraryCollectionDescriptor.Local>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onOpenCollection: (LibraryCollectionDescriptor.Local) -> Unit,
    tracks: List<Track> = emptyList(),
    onPlaySelection: (List<Track>) -> Unit = {},
    onEnqueueSelection: (List<Track>) -> Unit = {},
    onCreatePlaylist: (String, List<Track>) -> Unit = { _, _ -> },
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    // 网格视觉参数与集合页读同一组键（契约 21/23 主页组）：目录页与集合页观感必须一致。
    val fullBleed = settings["grid_view_full_bleed_cover"] == "true"
    val squareCards = settings["grid_view_square_card"] == "true"
    val minCardScale = settings["grid_view_min_card_scale"]?.toFloatOrNull() ?: 0.45f
    val minCardOpacity = settings["grid_view_min_card_opacity"]?.toFloatOrNull() ?: 0.4f
    val layoutMode = if (fullBleed) PolaroidLayout.FULL_BLEED else PolaroidLayout.POLAROID

    val colors = FoliaTheme.colors
    // 相机按固定键恢复：从目录进集合再返回，目录仍停在离开时的位置（与集合层相机记忆同源）。
    val camera = rememberHexGridCamera("directory")
    val albumCount = remember(descriptors) { descriptors.count { it.type == LocalCollections.TYPE_ALBUM } }
    val artistCount = remember(descriptors) { descriptors.count { it.type == LocalCollections.TYPE_ARTIST } }

    // 选中集存 ArrayList：rememberSaveable 只认 Bundle 能装下的类型，Set 会抛
    // IllegalArgumentException（进程重建后批选状态直接丢，比不保存更糟）。
    var selectedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var playlistName by rememberSaveable { mutableStateOf("") }

    val availableKeys = remember(descriptors) { descriptors.map { it.batchKey() } }
    // 集合被重扫移除后，选中集不能残留幽灵项（否则"播放选中"里少几首、计数却对不上）。
    val selection = remember(selectedKeys, availableKeys) {
        DirectorySelection(selectedKeys.toSet()).retain(availableKeys)
    }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val batch = remember(descriptors, selection, tracksById) {
        resolveDirectoryBatchTracks(descriptors, selection, tracksById)
    }
    // 同步回 state（retain 之后的集合才是真实选中集）；同一帧内写回不会多触发一轮重组。
    SideEffect {
        if (selection.keys.size != selectedKeys.size) selectedKeys = ArrayList(selection.keys)
    }

    fun exitSelection() {
        selecting = false
        selectedKeys = arrayListOf()
    }

    fun playSelection() {
        if (batch.isEmpty()) return
        onPlaySelection(batch)
        exitSelection()
    }

    fun enqueueSelection() {
        if (batch.isEmpty()) return
        onEnqueueSelection(batch)
        exitSelection()
    }

    fun beginPlaylist() {
        if (batch.isEmpty()) return
        playlistName = "选中 ${batch.size} 首"
        naming = true
    }

    // ---- 命令作用域：把当前能力发布给命令面板（面板只读，不自己判断）----
    val surface = LocalDirectorySurface.current
    if (surface != null) {
        val token = remember { Any() }
        val available = buildSet {
            if (batch.isNotEmpty()) {
                add(DirectoryAction.PLAY_SELECTION)
                add(DirectoryAction.ENQUEUE_SELECTION)
                add(DirectoryAction.CREATE_PLAYLIST)
                add(DirectoryAction.CLEAR_SELECTION)
            }
            if (availableKeys.any { it !in selection.keys } && availableKeys.isNotEmpty()) {
                add(DirectoryAction.SELECT_ALL)
            }
        }
        val handler: (DirectoryAction) -> Unit = { action ->
            when (action) {
                DirectoryAction.PLAY_SELECTION -> playSelection()
                DirectoryAction.ENQUEUE_SELECTION -> enqueueSelection()
                DirectoryAction.CREATE_PLAYLIST -> beginPlaylist()
                DirectoryAction.SELECT_ALL -> {
                    selecting = true
                    selectedKeys = ArrayList(selection.selectAll(availableKeys).keys)
                }
                DirectoryAction.CLEAR_SELECTION -> selectedKeys = arrayListOf()
            }
        }
        val detail = "$albumCount 张专辑 · $artistCount 位歌手 · 已选 ${batch.size} 首"
        DisposableEffect(surface, token) {
            surface.attach(token, "目录", detail, available, "", handler)
            onDispose { surface.detach(token) }
        }
        SideEffect { surface.update("目录", detail, available, "", handler) }
    }

    Box(
        Modifier
            .fillMaxSize()
            // sonnet 日 rgba(250,249,246,0.95) / 夜 rgba(9,9,11,0.95)；本端是独立全屏页，用不透明主题底色。
            .background(colors.background),
    ) {
        if (descriptors.isEmpty()) {
            DirectoryEmpty()
        } else {
            val items = remember(descriptors) {
                descriptors.map { descriptor ->
                    HexGridItemUi(
                        id = descriptorKey(descriptor),
                        name = descriptor.name,
                        subtitle = directorySubtitle(descriptor),
                        detail = directoryDetail(descriptor),
                        coverAlbumId = descriptor.coverAlbumId,
                        isTrack = false,
                    )
                }
            }
            HexGridView(
                items = items,
                camera = camera,
                loadCover = loadCover,
                // 焦点卡点击 → 进对应集合；批选时任何一张卡都切换选中。
                onSelect = { index ->
                    val descriptor = descriptors.getOrNull(index)
                    if (descriptor != null) {
                        if (selecting) {
                            selectedKeys = ArrayList(selection.toggle(descriptor.batchKey()).keys)
                        } else {
                            onOpenCollection(descriptor)
                        }
                    }
                },
                emptyMessage = "曲库里还没有专辑或歌手",
                layoutMode = layoutMode,
                minCardScale = minCardScale,
                minCardOpacity = minCardOpacity,
                squareCards = squareCards,
                tapSelects = selecting,
                selectedIds = remember(descriptors, selection) {
                    descriptors.filter { selection.contains(it.batchKey()) }.map { descriptorKey(it) }.toSet()
                },
            )
            HexGridChrome(
                title = if (selecting) "已选 ${batch.size} 张" else "目录",
                subtitle = if (selecting) {
                    "${batch.size} 首曲目 · 点卡片继续选择"
                } else {
                    "$albumCount 张专辑 · $artistCount 位歌手"
                },
                onBack = { if (selecting) exitSelection() else onBack() },
                trailing = {
                    ChoicePill(
                        text = if (selecting) "完成" else "选择",
                        onClick = { if (selecting) exitSelection() else selecting = true },
                    )
                },
            )
            if (selecting) {
                DirectoryBatchBar(
                    count = batch.size,
                    canSelectAll = availableKeys.any { it !in selection.keys },
                    onPlay = ::playSelection,
                    onEnqueue = ::enqueueSelection,
                    onCreatePlaylist = ::beginPlaylist,
                    onSelectAll = { selectedKeys = ArrayList(selection.selectAll(availableKeys).keys) },
                    onClear = { selectedKeys = arrayListOf() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
                )
            }
        }
    }

    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("新建歌单", color = colors.primary, fontSize = FoliaType.rowEmphasis) },
            text = {
                Column {
                    Text(
                        text = "把选中的 ${batch.size} 首建成一张本地歌单",
                        color = colors.textSecondary,
                        fontSize = FoliaType.tag,
                    )
                    Spacer(Modifier.width(FoliaSpacing.sm))
                    BasicTextField(
                        value = playlistName,
                        onValueChange = { playlistName = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.row),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = FoliaSpacing.sm)
                            .clip(RoundedCornerShape(FoliaRadius.md))
                            .background(colors.fill2)
                            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
                    )
                }
            },
            confirmButton = {
                FoliaTextButton(
                    text = "创建",
                    enabled = playlistName.isNotBlank() && batch.isNotEmpty(),
                    onClick = {
                        val name = playlistName.trim()
                        if (name.isNotEmpty()) onCreatePlaylist(name, batch)
                        naming = false
                        exitSelection()
                    },
                )
            },
            dismissButton = {
                FoliaTextButton(text = "取消", onClick = { naming = false })
            },
            containerColor = colors.window,
        )
    }
}

/** 顶部右侧的胶囊按钮（选择 / 完成）：与 chrome 返回钮同一底色，避免在封面上抢视线。 */
@Composable
private fun ChoicePill(text: String, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    val background = if (colors.isDark) {
        androidx.compose.ui.graphics.Color.White.copy(alpha = 0.08f)
    } else {
        androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.05f)
    }
    Box(
        Modifier
            .clip(FoliaRadius.pill)
            .background(background)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
    ) {
        Text(text, color = colors.primary, fontSize = FoliaType.hint, fontWeight = FontWeight.Medium)
    }
}

/**
 * 底部批选动作栏：sonnet `GridMapBatchPanel` 的按钮排（只保留本端有实现的四类动作）。
 *
 * 横向可滚：五个按钮在窄屏一行放不下时能滑，而不是把文字压成省略号。
 */
@Composable
private fun DirectoryBatchBar(
    count: Int,
    canSelectAll: Boolean,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.xl)
    Row(
        modifier = modifier
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.md)
            .clip(shape)
            .background(colors.window.copy(alpha = 0.94f))
            .border(1.dp, colors.line2, shape)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$count 首",
            color = if (count > 0) colors.accent else colors.textTertiary,
            fontSize = FoliaType.tag,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = FoliaSpacing.xs),
        )
        FoliaTextButton("播放", onPlay, enabled = count > 0, color = colors.accent)
        FoliaTextButton("入队", onEnqueue, enabled = count > 0)
        FoliaTextButton("建歌单", onCreatePlaylist, enabled = count > 0)
        FoliaTextButton("全选", onSelectAll, enabled = canSelectAll)
        FoliaTextButton("清空", onClear, enabled = count > 0)
    }
}

/** 集合卡的稳定 key：与导航栈的 `collectionKey` 同源规则（source|type|id），避免同名专辑冲突。 */
private fun descriptorKey(descriptor: LibraryCollectionDescriptor.Local): String =
    "${descriptor.source.name}|${descriptor.type}|${descriptor.id}"

/** 卡片副标题：专辑显示歌手名 + 曲目数；歌手显示专辑数 + 曲目数。 */
private fun directorySubtitle(descriptor: LibraryCollectionDescriptor.Local): String =
    when (descriptor.type) {
        LocalCollections.TYPE_ALBUM -> listOfNotNull(
            descriptor.description?.takeIf { it.isNotBlank() },
            "${descriptor.trackCount ?: 0} 首",
        ).joinToString(" · ")

        LocalCollections.TYPE_ARTIST ->
            "${descriptor.albumCount ?: 0} 张专辑 · ${descriptor.trackCount ?: 0} 首"

        else -> "${descriptor.trackCount ?: 0} 首"
    }

/** 卡片角标类型（fullBleed 的 detail 行）。 */
private fun directoryDetail(descriptor: LibraryCollectionDescriptor.Local): String =
    when (descriptor.type) {
        LocalCollections.TYPE_ALBUM -> "专辑"
        LocalCollections.TYPE_ARTIST -> "歌手"
        else -> ""
    }

/** 空态：曲库无专辑也无歌手（首次扫描未完成或空库）。 */
@Composable
private fun DirectoryEmpty() {
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "曲库里还没有专辑或歌手",
            color = FoliaTheme.colors.primary.copy(alpha = 0.4f),
            fontSize = FoliaType.row,
            fontWeight = FontWeight.Medium,
        )
    }
}
