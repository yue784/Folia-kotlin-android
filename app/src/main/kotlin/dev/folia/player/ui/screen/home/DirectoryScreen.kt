package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.kit.FoliaTextInputDialog
import dev.folia.player.ui.screen.command.DirectoryAction
import dev.folia.player.ui.screen.command.LocalDirectorySurface
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 目录页（契约 02 §3 · grid 的 `directory` surface，对应 major `grid/directory/GridMap.tsx`）。
 *
 * 一张全屏六边形墙，铺开**曲库里的全部集合**（所有专辑 + 所有歌手，见 `LocalCollections.allCollections`），
 * 点卡压栈进对应集合。数据、封面通道、批量动作回调都由宿主传入（与 Bravais/集合页同源），
 * 本页不另读曲库、不建缓存。
 *
 * 结构对齐 major GridMap：
 * - 顶部 Chrome：返回圆钮 + 中央标题胶囊（点击开合批选面板，带开合箭头）+ 副标题；
 *   标题长按 = 命令面板（触摸端没有 Ctrl+K，由宿主传入 [onOpenCommands]）；
 * - 卡片沿用集合页的相纸卡（`HexGridView` / `PolaroidCard`，布局参数与集合页读同一组设置）；
 * - 右下「列表」按钮（major `GridListSearchButton`）打开列表 + 搜索 Sheet；筛选词同时作用于墙面
 *   与批选作用域（major 的「可见 → 筛选 → 选中」）；
 * - 批选面板走 [GridMapBatchSheet]（[FoliaSheet] + [FoliaListRow] + [FoliaCheckbox]），
 *   全选/清空、播放/入队/建歌单接现有真实回调 [onPlaySelection]/[onEnqueueSelection]/[onCreatePlaylist]。
 *
 * 缺能力不画（差异记录）：隐藏管理 / 目录树 / 重扫导入根 / 移除导入根 / 从曲库删除——本端本地库是
 * MediaStore 直读聚合，没有导入根与隐藏歌单实体，也没有删除管线；这些按钮与命令都不出现。
 * 同时把这套动作发布到 `LocalDirectorySurface`，命令面板与面板读同一个可用集。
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
    /** 标题长按 = 打开命令面板（触摸端没有 Ctrl+K）；null = 不接。 */
    onOpenCommands: (() -> Unit)? = null,
    /** 目录数据读取失败时的文案；null = 正常（本地聚合为同步数据，默认不进入错误态）。 */
    loadError: String? = null,
    /** 「重试」：仅在 [loadError] 非空时画在右上角；null = 不画。 */
    onReload: (() -> Unit)? = null,
    /** 底部共享播放条（与首页/集合/歌手同一个 [HomePlayerBar]）；打开播放页。 */
    onOpenPlayer: () -> Unit = {},
    /** 播放条右端账户钮；null = 不画。 */
    onOpenAccount: (() -> Unit)? = null,
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
) {
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    // 网格视觉参数与集合页读同一组键（契约 21/23 主页组）：目录页与集合页观感必须一致。
    val fullBleed = settings["grid_view_full_bleed_cover"] == "true"
    val squareCards = settings["grid_view_square_card"] == "true"
    val minCardScale = settings["grid_view_min_card_scale"]?.toFloatOrNull() ?: FoliaHexGrid.minScaleDefault
    val minCardOpacity = settings["grid_view_min_card_opacity"]?.toFloatOrNull() ?: FoliaHexGrid.minOpacityDefault
    val layoutMode = if (fullBleed) PolaroidLayout.FULL_BLEED else PolaroidLayout.POLAROID
    // major：方卡只在全出血封面下生效（`gridViewSquareCards && fullBleedCover`）。
    val effectiveSquareCards = squareCards && fullBleed

    val colors = FoliaTheme.colors
    // 相机按固定键恢复：从目录进集合再返回，目录仍停在离开时的位置（与集合层相机记忆同源）。
    val camera = rememberHexGridCamera("directory")
    val albumCount = remember(descriptors) { descriptors.count { it.type == LocalCollections.TYPE_ALBUM } }
    val artistCount = remember(descriptors) { descriptors.count { it.type == LocalCollections.TYPE_ARTIST } }

    // 选中集存 ArrayList：rememberSaveable 只认 Bundle 能装下的类型，Set 会抛
    // IllegalArgumentException（进程重建后批选状态直接丢，比不保存更糟）。
    var selectedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var showBatch by rememberSaveable { mutableStateOf(false) }
    var showList by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    // 筛选词与 major 的命令过滤同一条作用域：先筛卡片，批选只作用于筛后的可见集。
    val keyword = query.trim()
    val visibleDescriptors = remember(descriptors, keyword) {
        if (keyword.isEmpty()) {
            descriptors
        } else {
            descriptors.filter { descriptor ->
                descriptor.name.contains(keyword, ignoreCase = true) ||
                    descriptor.description?.contains(keyword, ignoreCase = true) == true ||
                    directoryDetail(descriptor).contains(keyword, ignoreCase = true)
            }
        }
    }
    val availableKeys = remember(descriptors) { descriptors.map { it.batchKey() } }
    val visibleKeys = remember(visibleDescriptors) { visibleDescriptors.map { it.batchKey() } }
    // 集合被重扫移除后，选中集不能残留幽灵项（否则"播放选中"里少几首、计数却对不上）。
    val selection = remember(selectedKeys, availableKeys) {
        DirectorySelection(selectedKeys.toSet()).retain(availableKeys)
    }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    // 作用域 = 可见（筛选后）∩ 选中，与 major 的 `useLibraryDirectoryScope` 同一条规则。
    val batch = remember(visibleDescriptors, selection, tracksById) {
        resolveDirectoryBatchTracks(visibleDescriptors, selection, tracksById)
    }
    val visibleSelectedCount = remember(visibleDescriptors, selection) {
        visibleDescriptors.count { selection.contains(it.batchKey()) }
    }
    val allVisibleSelected = visibleKeys.isNotEmpty() && visibleSelectedCount == visibleKeys.size
    // 同步回 state（retain 之后的集合才是真实选中集）；同一帧内写回不会多触发一轮重组。
    SideEffect {
        if (selection.keys.size != selectedKeys.size) selectedKeys = ArrayList(selection.keys)
    }

    fun exitSelection() {
        showBatch = false
        naming = false
        selectedKeys = arrayListOf()
    }

    fun toggleItem(key: String) {
        selectedKeys = ArrayList(selection.toggle(key).keys)
    }

    fun toggleAllVisible() {
        selectedKeys = if (allVisibleSelected) {
            ArrayList(selection.keys - visibleKeys.toSet())
        } else {
            ArrayList(selection.selectAll(visibleKeys).keys)
        }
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
        naming = true
    }

    // 返回键阶梯（major `resolveGridMapEscapeAction`）：先清筛选，再退出页面；弹层自己消费返回。
    BackHandler(enabled = !showBatch && !showList && !naming) {
        if (query.isNotBlank()) query = "" else onBack()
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
            }
            if (visibleKeys.any { it !in selection.keys }) {
                add(DirectoryAction.SELECT_ALL)
            }
            if (selection.keys.isNotEmpty()) {
                add(DirectoryAction.CLEAR_SELECTION)
            }
        }
        val handler: (DirectoryAction) -> Unit = { action ->
            when (action) {
                DirectoryAction.PLAY_SELECTION -> playSelection()
                DirectoryAction.ENQUEUE_SELECTION -> enqueueSelection()
                DirectoryAction.CREATE_PLAYLIST -> beginPlaylist()
                DirectoryAction.SELECT_ALL -> {
                    showBatch = true
                    selectedKeys = ArrayList(selection.selectAll(visibleKeys).keys)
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

    val errorText = loadError?.takeIf { it.isNotBlank() }
    val subtitle = if (keyword.isNotEmpty()) {
        "筛选：$keyword · ${visibleDescriptors.size} 张"
    } else {
        "$albumCount 张专辑 · $artistCount 位歌手"
    }

    val items = remember(visibleDescriptors) {
        visibleDescriptors.map { descriptor ->
            HexGridItemUi(
                id = directoryDescriptorKey(descriptor),
                name = descriptor.name,
                subtitle = directorySubtitle(descriptor),
                detail = directoryDetail(descriptor),
                coverAlbumId = descriptor.coverAlbumId,
                isTrack = false,
            )
        }
    }

    // 右上槽位：读取失败时是「重试」（对应 major 的右上同步/重试胶囊），否则有筛选词时是「清除筛选」。
    val chromeTrailing: (@Composable () -> Unit)? = when {
        errorText != null && onReload != null -> {
            {
                FoliaPillButton(
                    text = "重试",
                    icon = FoliaIcons.Refresh,
                    kind = FoliaPillKind.Glass,
                    compact = true,
                    contentDescription = "重新加载",
                    onClick = { onReload?.invoke() },
                )
            }
        }

        query.isNotBlank() -> {
            {
                FoliaPillButton(
                    text = "清除筛选",
                    icon = FoliaIcons.Close,
                    kind = FoliaPillKind.Glass,
                    compact = true,
                    contentDescription = "清除筛选",
                    onClick = { query = "" },
                )
            }
        }

        else -> null
    }

    val backdrop = rememberFoliaBackdrop()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // sonnet 日 rgba(250,249,246,0.95) / 夜 rgba(9,9,11,0.95)；本端是独立全屏页，用不透明主题底色。
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .foliaBackdropSource(backdrop),
        ) {
        val wideFab = this@BoxWithConstraints.maxWidth >= 600.dp
        if (errorText != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "加载失败：$errorText",
                    color = colors.primary.copy(alpha = 0.40f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else {
            HexGridView(
                items = items,
                camera = camera,
                loadCover = loadCover,
                // 焦点卡点击 → 进对应集合；批选走面板里的复选列表（不要求先居中）。
                onSelect = { index ->
                    visibleDescriptors.getOrNull(index)?.let(onOpenCollection)
                },
                emptyMessage = if (keyword.isNotEmpty()) "没有匹配的卡片" else "曲库里还没有专辑或歌手",
                layoutMode = layoutMode,
                minCardScale = minCardScale,
                minCardOpacity = minCardOpacity,
                squareCards = effectiveSquareCards,
            )
            // 右下「列表 / 筛选」（major `GridListSearchButton`）：打开列表 + 搜索 Sheet。
            if (visibleDescriptors.isNotEmpty()) {
                FoliaPillButton(
                    // major `GridListSearchButton` 的 listTitle（`playlist.viewCollections` = 查看合集）；窄屏只留图标。
                    text = if (wideFab) "查看合集" else null,
                    icon = FoliaIcons.List,
                    kind = FoliaPillKind.Glass,
                    contentDescription = "查看合集与搜索",
                    onClick = { showList = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        // 让出底部共享播放条（8 + 56 + 8 = 72），与集合/歌手页同一高度基准。
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 80.dp),
                )
            }
        }

        }
        // 底部共享播放条：与首页/集合/歌手同一个组件。
        HomePlayerBar(
            onOpenPlayer = onOpenPlayer,
            backdrop = backdrop,
            showWallLook = false,
            onOpenAccount = onOpenAccount,
            accountAvatarUrl = accountAvatarUrl,
            accountSignedIn = accountSignedIn,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        // 顶部 Chrome（collection 的同一套组件）：返回 / 标题（点开合批选面板）/ 清除筛选。
        HexGridChrome(
            title = "目录",
            subtitle = subtitle,
            onBack = onBack,
            onTitleClick = {
                if (showBatch) exitSelection() else showBatch = true
            },
            titlePanelOpen = showBatch,
            onTitleLongClick = onOpenCommands,
            trailing = chromeTrailing,
        )
    }

    // ---- 批选面板（major GridMapBatchPanel）----
    GridMapBatchSheet(
        open = showBatch,
        title = "目录",
        descriptors = visibleDescriptors,
        selection = selection,
        trackCount = batch.size,
        onDismiss = ::exitSelection,
        onToggleAll = ::toggleAllVisible,
        onToggleItem = ::toggleItem,
        onClear = { selectedKeys = arrayListOf() },
        onPlay = ::playSelection,
        onEnqueue = ::enqueueSelection,
        onCreatePlaylist = ::beginPlaylist,
    )

    // ---- 列表 / 筛选（major GridListSearchButton + SidePanelList）----
    GridMapListSheet(
        open = showList,
        title = "目录",
        subtitle = "$albumCount 张专辑 · $artistCount 位歌手",
        descriptors = visibleDescriptors,
        query = query,
        onQueryChange = { query = it },
        loadCover = loadCover,
        onDismiss = { showList = false },
        onOpenCollection = onOpenCollection,
    )

    // ---- 建歌单（major TextInputDialog）：走 kit 单行输入弹窗 ----
    FoliaTextInputDialog(
        open = naming,
        title = "新建歌单",
        description = "把选中的 ${batch.size} 首建成一张本地歌单",
        placeholder = "歌单名称",
        confirmLabel = "创建",
        cancelLabel = "取消",
        onConfirm = { name ->
            if (batch.isNotEmpty()) onCreatePlaylist(name, batch)
            naming = false
            exitSelection()
        },
        onDismissRequest = { naming = false },
    )
}
