package dev.folia.player.ui.feature.walltools

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.ListEnd
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Trash2
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.Track
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.insets.LocalPhoneInsets
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.rememberWindowBlurBehind
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs

/**
 * 墙面右下角工具按钮的锚定层：面板（[WallToolsPanel]）与队列浮岛（[WallToolsQueueIsland]）。
 *
 * 位置对齐 major `WallToolsButton.css` / `WallToolsQueueIsland.css`：
 * - 两块玻璃同宽 `min(296, 视口 - 32)`、右边距 16（≤640 档），从下往上「面板 → 浮岛」，间距 8；
 * - 面板底边到按钮根的距离由调用方（`HomePlayerBar`）算好传进来：内嵌形态让开 56 高胶囊，
 *   独立形态让开 48 工具钮 + 16，上面还有定位钮时再让 12 + 40；
 * - 小高度 / 横屏：顶部至少留出状态栏 + 12（major `--wall-tools-top-reserve` 48 的等价），
 *   先把浮岛压到最小 112，再不够才让面板内部滚动（[WallToolsPanel] 的 `maxHeight`）。
 *
 * 键与焦点：打开时焦点进 Popup 根（Esc 收起面板；系统返回由 Popup 的 `onDismissRequest` 收起）；
 * 浮岛内部（搜索 / 命名 / 清空待确认）先在浮岛根的 `onPreviewKeyEvent` 里用掉 Esc，不关面板。
 *
 * 面板与队列浮岛的开合状态不在这里（在 `HomePlayerBar` 的 `rememberSaveable`）：Dock 只在面板打开时进组合。
 */
@Composable
fun WallToolsDock(
    open: Boolean,
    /**
     * 队列浮岛开合（major 的 `wallToolsQueueIslandOpen` 偏好）：提升到调用方持有（`rememberSaveable`），
     * 面板关掉再开不丢；面板打开时若为 true，浮岛随面板一起出现。
     */
    queueOpen: Boolean = false,
    onQueueOpenChange: (Boolean) -> Unit = {},
    look: LibraryWallLook,
    posterTint: Boolean,
    volume: Float,
    muted: Boolean,
    queue: List<Track>,
    currentIndex: Int,
    canShuffle: Boolean,
    hasCurrent: Boolean,
    onDismiss: () -> Unit,
    onShuffle: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    /** 「移到末尾」（major 队列行的 ListEnd 动作）。 */
    onMoveToEnd: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    /** 拖拽 / Alt+↑↓ 的队列重排：from → to（移动完成后它所在的下标），走 `PlayerViewModel.reorder`。 */
    onMove: (Int, Int) -> Unit,
    onClearQueue: () -> Unit,
    onOpenPlayer: () -> Unit,
    /** 面板里的「墙面外观 → 透光」这一行是否出现（网格主题没有墙）。 */
    showWallLook: Boolean = true,
    /** 快捷排里的「队列拼贴」格；null = 这一格不画。 */
    onOpenQueue: (() -> Unit)? = null,
    /** 快捷排去处格改成「主页」（Lattice 已在队列页上时）。 */
    onGoHome: (() -> Unit)? = null,
    /** 面板里的附加动作行 / 开关行（Lattice 独有的墙面形态、自动聚焦）。 */
    extraActions: List<WallToolsActionEntry> = emptyList(),
    extraToggles: List<WallToolsToggleEntry> = emptyList(),
    /** 打开设置；null = 外壳没给动作（组件探针），这一格不画。 */
    onOpenSettings: (() -> Unit)? = null,
    /** 墙面灯光：面板底部「开灯 / 关灯」。 */
    lightsOn: Boolean = true,
    onToggleLights: () -> Unit = {},
    /** 「操作提示」的行（说明 + 标签）。 */
    helpRows: List<WallToolsHelpRow> = emptyList(),
    /**
     * 面板/浮岛底边到屏幕底边的距离（由 `HomePlayerBar` 按形态算）。
     * 内嵌 = 胶囊 56 + 底留白 8 + 间距 24 + 导航栏；独立 = 8 + 工具钮 48 + 16（+ 定位钮 12 + 40）+ 导航栏。
     */
    bottomInset: Dp = 88.dp,
    onCycleLook: () -> Unit,
    onTogglePosterTint: () -> Unit,
    onVolumePreview: (Float) -> Unit,
    onVolumeCommit: (Float) -> Unit,
    onToggleMute: () -> Unit,
    /** 快捷排「主题」格：正在为当前曲生成封面取色主题（major `themeBusy`）。 */
    themeBusy: Boolean = false,
    /** 有正在播放的歌曲，可生成主题。 */
    canGenerateTheme: Boolean = false,
    onGenerateTheme: () -> Unit = {},
    /** 当前队列能不能存成一张本地歌单（major `canSaveQueueAsPlaylist`）。 */
    canSaveQueue: Boolean = false,
    /** 存为本地歌单：参数是输入的歌单名；null = 不画「存为歌单」。 */
    onSaveQueueAsPlaylist: ((String) -> Unit)? = null,
    /** 外部舞台播放等只读态：只能点歌播，不能编辑队列（major `activePlaybackContext === 'stage'`）。 */
    queueReadOnly: Boolean = false,
    /**
     * 面板/浮岛到屏幕右边的留白：默认 16（major ≤640 档）；独立形态下由 `HomePlayerBar` 加上横屏挖孔的安全区宽度，
     * 与右下工具按钮的右缘对齐（Popup 是独立窗口，拿不到宿主窗口的 displayCutout，所以由调用方传进来）。
     */
    endInset: Dp = DockEndInset,
    /** 横屏横向并排时左侧的留白（面板 / 浮岛始终贴右，这里只用来算可用宽度）。 */
    startInset: Dp = DockEndInset,
) {
    if (!open) return
    val density = LocalDensity.current
    val safeTopPx = LocalPhoneInsets.current.top
    val safeTopDp = with(density) { safeTopPx.toDp() }
    // 顶部保留：major 写死 48（标题栏 32 + 16）；本端没有 Electron 标题栏，至少留 48，并让开状态栏。
    val topReserve = maxOf(48f, safeTopDp.value + 12f).dp
    val rootFocus = remember { FocusRequester() }
    // Popup 是独立窗口：宿主窗口的 FoliaBackdrop 图层跨不过来，改用 Android 12+ 的 blur-behind
    //（上游 `backdrop-filter: blur(24px)` 的等价物）。窗口紧贴面板 / 浮岛，只会糊到它们背后的内容。
    val windowBlur = rememberWindowBlurBehind(FoliaPanelColors.WALL_BLUR_DP.dp)
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp
    val screenHeight = configuration.screenHeightDp.dp
    // 矮横屏（手机横屏）：不再上下堆叠着往上弹，面板与浮岛改成左右并排的横向排布；
    // 竖屏保持原来的「面板 → 浮岛」自下而上堆叠。
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp &&
        configuration.screenHeightDp < PanelGeometry.SHORT_MAX_HEIGHT
    // 横屏排布尺寸：Android 横屏没有桌面标题栏，顶部只留投影余量 12；高度上限吃到「底边到按钮栏之上」。
    val landTopPad = 12.dp
    val landBottomPad = bottomInset.coerceAtLeast(8.dp)
    val landscapeMaxHeight = (screenHeight - landBottomPad - landTopPad).coerceAtLeast(0.dp)
    val landscapeAvailable = (screenWidth - startInset - endInset).coerceAtLeast(0.dp)
    val landscapePanelWidth = if (queueOpen) {
        minOf(PanelWidth, ((landscapeAvailable - StackGap) / 2).coerceAtLeast(0.dp))
    } else {
        minOf(PanelWidth, landscapeAvailable)
    }

    Popup(
        // 一级位置不变：面板 / 浮岛始终贴右下展开（横屏时浮岛排在面板左侧，整组仍贴右）。
        alignment = Alignment.BottomEnd,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val keyModifier = Modifier
            .focusRequester(rootFocus)
            .onKeyEvent { event ->
                // 浮岛里没被用掉的 Esc 到这里：收起面板（与 major 的 document 冒泡监听一致）。
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .focusable()
            // 点面板 / 浮岛的空底不当作点外部（只消费指针，不加点击语义、不进焦点顺序）。
            .pointerInput(Unit) { detectTapGestures { } }

        // 窗口四周的 padding（bottomInset / endInset / ShadowRoom）是为了把面板定在胶囊上方、
        // 给投影留位置，它们仍属于 Popup 窗口：落在这一片死区的点击既不会触发 onDismissRequest
        // （没出窗口），也传不到宿主窗口——正好盖住胶囊右端的叉号和播放条右段。
        // 因此给整窗（padding 之前）补一层「点死区＝点外部」：点叉号收起面板，点播放条先收起面板，
        // 下一次点击即可正常操作控制栏。面板 / 浮岛内容区由上面 keyModifier 的 consume 拦下，不会误关。
        val deadZoneDismiss = Modifier.pointerInput(Unit) {
            detectTapGestures { onDismiss() }
        }

        val island: @Composable () -> Unit = {
            WallToolsQueueIsland(
                queue = queue,
                currentIndex = currentIndex,
                onPlayAt = onPlayAt,
                onMoveToNext = onMoveToNext,
                onMoveToEnd = onMoveToEnd,
                onRemoveAt = onRemoveAt,
                onMove = onMove,
                onClear = onClearQueue,
                readOnly = queueReadOnly,
                canSave = canSaveQueue,
                onSaveAsPlaylist = onSaveQueueAsPlaylist,
                windowBlur = windowBlur,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val panel: @Composable () -> Unit = {
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(tween(200)) + scaleIn(
                    tween(200),
                    initialScale = 0.9f,
                    transformOrigin = TransformOrigin(1f, 1f),
                ),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f),
            ) {
                WallToolsPanel(
                    look = look,
                    showWallLook = showWallLook,
                    posterTint = posterTint,
                    volume = volume,
                    muted = muted,
                    queueOpen = queueOpen,
                    canShuffle = canShuffle,
                    hasCurrent = hasCurrent,
                    onShuffle = onShuffle,
                    onToggleQueue = { onQueueOpenChange(!queueOpen) },
                    // 收起面板由面板自己按 keepOpen 决定：洗牌 / 主题 / 透光 / 队列留下，其余动作点了收起。
                    onOpenQueue = onOpenQueue,
                    onGoHome = onGoHome,
                    extraActions = extraActions,
                    extraToggles = extraToggles,
                    onOpenPlayer = onOpenPlayer,
                    onOpenSettings = onOpenSettings,
                    onCycleLook = onCycleLook,
                    onTogglePosterTint = onTogglePosterTint,
                    onVolumePreview = onVolumePreview,
                    onVolumeCommit = onVolumeCommit,
                    onToggleMute = onToggleMute,
                    lightsOn = lightsOn,
                    onToggleLights = onToggleLights,
                    helpRows = helpRows,
                    themeBusy = themeBusy,
                    canGenerateTheme = canGenerateTheme,
                    onGenerateTheme = onGenerateTheme,
                    onDismiss = onDismiss,
                    maxHeight = if (landscape) landscapeMaxHeight else {
                        val stackMax = (screenHeight - bottomInset - topReserve).coerceAtLeast(0.dp)
                        if (queueOpen) (stackMax - IslandMinHeight - StackGap).coerceAtLeast(0.dp) else stackMax
                    },
                    windowBlur = windowBlur,
                )
            }
        }

        if (landscape) {
            Row(
                modifier = Modifier
                    .then(deadZoneDismiss)
                    .padding(
                        start = ShadowRoom,
                        top = landTopPad,
                        end = endInset,
                        bottom = landBottomPad,
                    )
                    .heightIn(max = landscapeMaxHeight)
                    .then(keyModifier),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(StackGap),
            ) {
                LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
                // 横屏并排：队列浮岛在左、工具面板贴右（与竖屏「浮岛在上、面板在下」同侧，只换排布方向）。
                if (queueOpen) {
                    Box(
                        modifier = Modifier
                            .width(landscapePanelWidth)
                            .heightIn(max = landscapeMaxHeight),
                    ) { island() }
                }
                Box(Modifier.width(landscapePanelWidth)) { panel() }
            }
        } else {
            val stackMax = (screenHeight - bottomInset - topReserve).coerceAtLeast(0.dp)
            val dockWidth = minOf(PanelWidth, (screenWidth - DockEndInset - endInset).coerceAtLeast(0.dp))
            // Popup 窗口紧贴内容才能让 blur-behind 只糊面板背后的界面；左侧 / 顶部留一点边给投影（不超出屏幕）。
            val shadowStart = (screenWidth - endInset - dockWidth - DockEndInset).coerceIn(0.dp, ShadowRoom)
            Column(
                modifier = Modifier
                    .then(deadZoneDismiss)
                    .padding(start = shadowStart, top = ShadowTopRoom, end = endInset, bottom = bottomInset)
                    .width(dockWidth)
                    // 高度上限：面板与浮岛一起不出视口；内容自己按需滚动 / 压缩。
                    .heightIn(max = stackMax)
                    .then(keyModifier),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(StackGap, Alignment.Bottom),
            ) {
                LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
                if (queueOpen) {
                    // 浮岛在面板上方；weight(fill=false) 让它在本列剩余空间里收缩，
                    // 面板先按自己的高度量（外部有 panelMaxHeight 上限），剩下的才给浮岛。
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        island()
                    }
                }
                panel()
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------
// 队列浮岛
// ------------------------------------------------------------------------------------------------

/**
 * 队列浮岛（对应 major `WallToolsQueueIsland` + `WallToolsQueueIslandHeader` + `WallToolsQueueRow`）。
 *
 * 结构：头部 36dp（「播放队列 · N 首」、只读锁、搜索、存为歌单、清空两步确认）+ 列表（行 40dp）。
 * 高度 = 上下边框 2 + 头部 36 + min(n, 8) × 40，最小 112（与 major `queueIslandHeight` 一致）；
 * 外部高度受限（横屏 / 小窗口）时由父布局压缩，列表自己滚动。
 *
 * 补上的能力（PR66 记录 §5.4）：
 * - **搜索**：头部的放大镜把标题行换成搜索框（自动聚焦），按标题 / 歌手 / 专辑做多词全匹配；
 *   筛选中按队列下标映射行动作，禁止拖拽；新的搜索词从顶上看起，清掉后把当前曲滚回中间。
 * - **存为本地歌单**：头部软盘进内联命名框，Enter 调 `HomePlayerBar` 的保存回调
 *   （`PlaylistViewModel.create` + `addEntries`，在线曲带显示快照）；空名不提交；只读 / 队列空时不画。
 * - **拖拽排序**：手柄长按后拖动（4px 门槛对齐 major 的 `QUEUE_DRAG_THRESHOLD_PX`），行按落点让位、
 *   手指跟到底；指针靠上下边缘 32dp 内自动滚动；松手按队列下标调 `onMove`（`PlayerViewModel.reorder`）。
 *   只读 / 搜索筛选中没有手柄；拖拽中 Esc 只撤拖拽。
 * - **只读态**：`readOnly` 时只能点行播放；没有保存 / 清空 / 行动作 / 手柄，头部挂锁说明原因。
 * - **行操作**：下一首播放、移到末尾、从队列移除；正在播放的那一行只有「移到末尾」
 *   （不能移除 / 下一首，对应 major 的保护）。
 * - **键盘 / 返回 / 可访问性**：行主按钮可聚焦，Enter 播放、Delete 移除（只读 / 当前行也吃掉，不漏给墙）、
 *   Alt+↑↓ 挪一位并经 live region 播报；Esc 分层（拖拽 → 命名 → 搜索 → 清空待确认 → 面板）；
 *   行有「正在播放」状态描述，手柄 / 头部按钮都有可访问名。
 */
@Composable
fun WallToolsQueueIsland(
    queue: List<Track>,
    currentIndex: Int,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onMoveToEnd: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    canSave: Boolean = false,
    onSaveAsPlaylist: ((String) -> Unit)? = null,
    /** 所在窗口是否启用 blur-behind（Popup 独立窗口）。 */
    windowBlur: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val dark = colors.isDark
    val density = LocalDensity.current
    val rowHeightPx = with(density) { IslandRowHeight.toPx() }
    val reducedMotion = LocalReducedMotion.current

    var clearPending by remember { mutableStateOf(false) }
    var clearPendingSince by remember { mutableStateOf(0L) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var announcement by remember { mutableStateOf("") }
    var liveNonce by remember { mutableIntStateOf(0) }
    fun announce(text: String) {
        announcement = text
        liveNonce += 1
    }

    // 搜索：与 major 同一条规则（每个词都出现在标题 / 歌手 / 专辑里才算匹配）；空词 = 不筛。
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    val matches: List<Int>? = if (searchOpen && words.isNotEmpty()) {
        queue.mapIndexedNotNull { index, track ->
            val haystack = "${track.title} ${track.artist} ${track.album}".lowercase()
            if (words.all { haystack.contains(it) }) index else null
        }
    } else {
        null
    }
    val searching = matches != null
    val rowCount = matches?.size ?: queue.size
    val currentRow = if (matches != null) matches.indexOf(currentIndex) else currentIndex

    val searchFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val listCoords = remember { mutableStateOf<LayoutCoordinates?>(null) }

    // 打开 / 搜索 / 命名时把焦点交给输入框。
    LaunchedEffect(searchOpen) { if (searchOpen) runCatching { searchFocus.requestFocus() } }
    LaunchedEffect(naming) { if (naming) runCatching { nameFocus.requestFocus() } }

    // 打开时把当前曲滚到中间（量到高度后 align center）；切歌 / 清掉搜索词再滚回。
    LaunchedEffect(currentIndex, queue.size, searchOpen) {
        if (!searchOpen && queue.isNotEmpty()) {
            val row = currentRow.coerceAtLeast(0)
            listState.scrollToItem((row - 3).coerceAtLeast(0))
        }
    }
    LaunchedEffect(query, searchOpen) {
        if (searchOpen && rowCount > 0) listState.scrollToItem(0)
    }

    // 清空两步确认：3 秒窗口 + 刚进确认态 400ms 内的点击不算（挡住双击 / 手抖连点）。
    LaunchedEffect(clearPending) {
        if (clearPending) {
            delay(CLEAR_CONFIRM_MS)
            clearPending = false
        }
    }
    LaunchedEffect(queue.size) { if (queue.isEmpty()) clearPending = false }

    fun submitName() {
        val name = draftName.trim()
        if (name.isEmpty() || onSaveAsPlaylist == null) return
        onSaveAsPlaylist.invoke(name)
        naming = false
        draftName = ""
        announce("已存为歌单「$name」")
    }

    fun handleClearClick() {
        if (clearPending) {
            if (SystemClock.uptimeMillis() - clearPendingSince < CLEAR_CONFIRM_GUARD_MS) return
            clearPending = false
            onClear()
            announce("已清空播放队列")
        } else {
            clearPendingSince = SystemClock.uptimeMillis()
            clearPending = true
            announce("再点一次清空")
        }
    }

    // ---- 拖拽排序 ----
    var drag by remember { mutableStateOf<QueueDrag?>(null) }
    var dragPointerY by remember { mutableFloatStateOf(0f) }
    val latestRowCount = rememberUpdatedState(rowCount)
    val latestQueue = rememberUpdatedState(queue)

    val beginDrag: (Int, Offset, LayoutCoordinates?) -> Unit = { index, local, handle ->
        if (drag == null) {
            val y = listViewportY(handle, local, listCoords.value)
            if (y != null) {
                drag = QueueDrag(index, index)
                dragPointerY = y
            }
        }
    }
    val dragTo: (Offset, LayoutCoordinates?) -> Unit = { local, handle ->
        val current = drag
        if (current != null) {
            val y = listViewportY(handle, local, listCoords.value)
            if (y != null) {
                dragPointerY = y
                val target = dropIndexAt(y, listState.layoutInfo.visibleItemsInfo, latestRowCount.value)
                if (target != current.to) drag = current.copy(to = target)
            }
        }
    }
    val endDrag: () -> Unit = {
        val current = drag
        drag = null
        val list = latestQueue.value
        if (current != null && current.from != current.to && current.from in list.indices && current.to in list.indices) {
            onMove(current.from, current.to)
            announce("已移到第 ${current.to + 1} 首")
        }
    }
    val cancelDrag: () -> Unit = { drag = null }

    // 拖拽中改搜索词 / 开搜索：落点按的是换过的列表，撤掉这次拖拽（major 同一条）。
    LaunchedEffect(searching) { if (searching) drag = null }

    // 指针贴近列表上下边缘 32dp 内自动滚动（最快约 12dp / 帧），滚动后重新算落点。
    val dragging = drag != null
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        val edge = with(density) { 32.dp.toPx() }
        val maxSpeed = with(density) { 12.dp.toPx() }
        while (isActive && drag != null) {
            val info = listState.layoutInfo
            val top = info.viewportStartOffset.toFloat()
            val bottom = info.viewportEndOffset.toFloat()
            val zone = minOf(edge, (bottom - top) / 2f)
            val y = dragPointerY
            val delta = when {
                zone <= 0f -> 0f
                y < top + zone -> -maxSpeed * ((top + zone - y) / zone).coerceIn(0f, 1f)
                y > bottom - zone -> maxSpeed * ((y - (bottom - zone)) / zone).coerceIn(0f, 1f)
                else -> 0f
            }
            if (delta != 0f) {
                listState.scrollBy(delta)
                val current = drag
                if (current != null) {
                    val target = dropIndexAt(dragPointerY, listState.layoutInfo.visibleItemsInfo, latestRowCount.value)
                    if (target != current.to) drag = current.copy(to = target)
                }
            }
            delay(16)
        }
    }

    // 行的键盘动作：Enter 播放、Delete 移除、Alt+↑↓ 挪一位；用掉的都吃掉。
    val handleRowKeyDown: (Int, Int, Key, Boolean) -> Boolean = { row, index, key, alt ->
        when {
            key == Key.Enter -> {
                onPlayAt(index)
                true
            }
            key == Key.Delete -> {
                // 只读 / 当前行也吃掉，免得漏给墙上别的 Delete 处理。
                if (!readOnly && index != currentIndex) {
                    onRemoveAt(index)
                    announce("已从队列移除")
                }
                true
            }
            alt && key == Key.DirectionUp -> {
                if (!readOnly && matches == null && index > 0) {
                    onMove(index, index - 1)
                    announce("已移到第 $index 首")
                }
                true
            }
            alt && key == Key.DirectionDown -> {
                if (!readOnly && matches == null && index < queue.lastIndex) {
                    onMove(index, index + 1)
                    announce("已移到第 ${index + 2} 首")
                }
                true
            }
            else -> false
        }
    }

    val islandHeight = if (queue.isEmpty()) {
        IslandMinHeight
    } else {
        maxOf(IslandMinHeight, IslandBorder + IslandHeaderHeight + IslandRowHeight * minOf(queue.size, IslandMaxRows))
    }

    // 拖拽中每行的位移：被拖的那行跟手指，其余行按落点让位（对齐 major queueRowShift）。
    val visibleOffsets = listState.layoutInfo.visibleItemsInfo.associate { it.index to it.offset }
    val islandFill = if (dark) {
        FoliaPanelColors.wallFillDark.copy(alpha = FoliaPanelColors.WALL_FILL_ALPHA_DARK)
    } else {
        FoliaPanelColors.wallFillLight.copy(alpha = FoliaPanelColors.WALL_FILL_ALPHA_LIGHT)
    }
    val islandFallback = when {
        windowBlur -> islandFill
        dark -> FoliaPanelColors.solidDark
        else -> FoliaPanelColors.solidLight
    }

    FoliaGlassBox(
        backdrop = null,
        blurRadius = FoliaPanelColors.WALL_BLUR_DP.dp,
        fill = islandFill,
        fallbackFill = islandFallback,
        shape = IslandShape,
        borderColor = if (dark) FoliaPanelColors.wallEdgeDark else FoliaPanelColors.wallEdgeLight,
        borderWidth = 1.dp,
        shadowElevation = 24.dp,
        shadowColor = if (dark) Color.Black.copy(alpha = 0.42f) else Color(0xFF2A231B).copy(alpha = 0.18f),
        modifier = modifier
            .fillMaxWidth()
            .height(islandHeight),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.key != Key.Escape) return@onPreviewKeyEvent false
                when {
                    drag != null -> {
                        drag = null
                        true
                    }
                    naming -> {
                        naming = false
                        draftName = ""
                        true
                    }
                    searchOpen -> {
                        searchOpen = false
                        query = ""
                        true
                    }
                    clearPending -> {
                        clearPending = false
                        true
                    }
                    else -> false
                }
            },
        ) {
        // ---- 头部 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IslandHeaderHeight)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            when {
                searchOpen -> {
                    FoliaTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "在 ${queue.size} 首里搜索",
                        height = 30.dp,
                        leadingIcon = FoliaIcons.Search,
                        contentDescription = "搜索队列",
                        focusRequester = searchFocus,
                        onDone = {
                            // Enter：播第一首匹配（major 搜索框里的 Enter）。
                            if (query.isNotBlank()) {
                                val first = matches?.firstOrNull()
                                if (first != null) onPlayAt(first)
                            }
                        },
                    )
                    HeaderIcon(FoliaIcons.Close, "关闭搜索") {
                        searchOpen = false
                        query = ""
                    }
                }
                naming -> {
                    FoliaTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "输入歌单名",
                        height = 30.dp,
                        contentDescription = "歌单名",
                        focusRequester = nameFocus,
                        onDone = { submitName() },
                    )
                    HeaderIcon(FoliaIcons.Close, "取消保存") {
                        naming = false
                        draftName = ""
                    }
                }
                else -> {
                    Text(
                        text = "播放队列 · ${queue.size} 首",
                        color = colors.primary.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (readOnly) {
                        Box(
                            modifier = Modifier.size(28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Lucide.Lock,
                                contentDescription = "外部舞台正在播放：可以点歌，不能编辑队列",
                                tint = colors.primary.copy(alpha = 0.55f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    if (queue.isNotEmpty()) {
                        HeaderIcon(FoliaIcons.Search, "搜索队列") {
                            clearPending = false
                            searchOpen = true
                        }
                    }
                    if (canSave && !readOnly && onSaveAsPlaylist != null) {
                        HeaderIcon(Lucide.Save, "存为歌单") {
                            clearPending = false
                            naming = true
                            draftName = ""
                        }
                    }
                    if (!readOnly && queue.isNotEmpty()) {
                        if (clearPending) {
                            FoliaButton(
                                onClick = { handleClearClick() },
                                text = "再点一次清空",
                                icon = Lucide.Trash2,
                                variant = FoliaButtonVariant.Primary,
                                contentDescription = "再点一次清空",
                            )
                        } else {
                            HeaderIcon(Lucide.Trash2, "清空队列") { handleClearClick() }
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)),
        )
        // ---- 列表 ----
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                queue.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("队列是空的", color = colors.primary.copy(alpha = 0.45f), fontSize = 12.sp)
                }
                rowCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有符合的歌曲", color = colors.primary.copy(alpha = 0.45f), fontSize = 12.sp)
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { listCoords.value = it },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    userScrollEnabled = drag == null,
                ) {
                    items(count = rowCount, key = { row -> matches?.getOrNull(row) ?: row }) { row ->
                        val index = matches?.getOrNull(row) ?: row
                        val track = queue.getOrNull(index) ?: return@items
                        val current = drag
                        val isSource = current != null && current.from == index
                        val shiftPx = if (current != null) {
                            queueRowShift(index, current.from, current.to, rowHeightPx)
                        } else {
                            0f
                        }
                        val sourceOffsetPx = if (isSource) {
                            visibleOffsets[row]?.let { top -> dragPointerY - top - rowHeightPx / 2f }
                        } else {
                            null
                        }
                        val targetShift = sourceOffsetPx ?: shiftPx
                        val animatedShift by animateFloatAsState(
                            targetValue = targetShift,
                            animationSpec = if (sourceOffsetPx != null) {
                                androidx.compose.animation.core.snap()
                            } else {
                                tween(durationMillis = if (reducedMotion) 0 else 140)
                            },
                            label = "queueRowShift",
                        )
                        val translationY = sourceOffsetPx ?: animatedShift
                        val handleCoords = remember { mutableStateOf<LayoutCoordinates?>(null) }
                        QueueIslandRow(
                            track = track,
                            queueIndex = index,
                            current = index == currentIndex,
                            playing = index == currentIndex,
                            readOnly = readOnly,
                            searching = searching,
                            dragEnabled = !readOnly && !searching,
                            rowCountKey = rowCount,
                            handleCoords = handleCoords,
                            onBeginDrag = { local, handle -> beginDrag(index, local, handle) },
                            onDragMove = dragTo,
                            onDragEnd = endDrag,
                            onDragCancel = cancelDrag,
                            onPlay = { onPlayAt(index) },
                            onPlayNext = { onMoveToNext(index) },
                            onMoveToEnd = { onMoveToEnd(index) },
                            onRemove = { onRemoveAt(index) },
                            onKeyDown = { key, alt -> handleRowKeyDown(row, index, key, alt) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isSource) 1f else 0f)
                                .graphicsLayer { this.translationY = translationY },
                        )
                    }
                }
            }
        }
        // 读屏播报（aria-live polite 的近似）：换一句话时换一个不可见的子节点，同一句连说两次也会再读。
        Box(
            modifier = Modifier
                .size(1.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                text = if (liveNonce % 2 == 0) announcement else "$announcement\u200B",
                color = Color.Transparent,
                fontSize = 1.sp,
                maxLines = 1,
            )
        }
        }
    }
}

@Composable
private fun HeaderIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    FoliaIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        size = 28.dp,
        iconSize = 15.dp,
        corner = 9.dp,
        tint = FoliaTheme.colors.primary.copy(alpha = 0.72f),
        minTouchTarget = false,
    )
}

/**
 * 一行（40dp）：手柄、当前曲竖条、歌名 / 歌手；右侧动作（下一首播放、移到末尾、移除）。
 * 只读时没有手柄与动作；搜索筛选中没有手柄；正在播放的那一行只有「移到末尾」。
 */
@Composable
private fun QueueIslandRow(
    track: Track,
    queueIndex: Int,
    current: Boolean,
    playing: Boolean,
    readOnly: Boolean,
    searching: Boolean,
    dragEnabled: Boolean,
    rowCountKey: Int,
    handleCoords: MutableState<LayoutCoordinates?>,
    onBeginDrag: (Offset, LayoutCoordinates?) -> Unit,
    onDragMove: (Offset, LayoutCoordinates?) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
    onKeyDown: (Key, Boolean) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .height(IslandRowHeight)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (current) {
                    if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
                } else {
                    Color.Transparent
                },
            )
            // 只读 / 搜索筛选中没有手柄：内容左让 6（major `[data-queue-readonly] / [data-queue-filtering]` 的 padding-left）。
            .padding(start = if (dragEnabled) 0.dp else 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dragEnabled) {
            // 手柄：长按后拖动排序；触屏没有悬停，手柄常显 0.4（major `@media (hover: none)`）。
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .height(32.dp)
                    .onGloballyPositioned { handleCoords.value = it }
                    .pointerInput(queueIndex, dragEnabled, rowCountKey) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { local -> onBeginDrag(local, handleCoords.value) },
                            onDrag = { change, _ ->
                                onDragMove(change.position, handleCoords.value)
                                change.consume()
                            },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragCancel() },
                        )
                    }
                    .semantics { contentDescription = "拖动排序" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.GripVertical,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.4f),
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .semantics { if (current) stateDescription = "正在播放" }
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        onKeyDown(event.key, event.nativeKeyEvent.isAltPressed)
                    } else {
                        false
                    }
                }
                .foliaTap(onClick = onPlay)
                .padding(start = 2.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 当前曲的强调色竖条（3×18，圆角 2）。
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (current) colors.accent else Color.Transparent),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = colors.primary,
                    fontSize = 12.5.sp,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.displaySubtitle,
                    color = colors.primary.copy(alpha = 0.52f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!readOnly) {
            if (!playing) RowAction(FoliaIcons.PlaylistAdd, "下一首播放", onPlayNext)
            RowAction(Lucide.ListEnd, "移到末尾", onMoveToEnd)
            if (!playing) RowAction(Lucide.Trash2, "从队列移除", onRemove)
        }
    }
}

@Composable
private fun RowAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    FoliaIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        size = 26.dp,
        iconSize = 14.dp,
        corner = 7.dp,
        tint = FoliaTheme.colors.primary.copy(alpha = 0.7f),
        minTouchTarget = false,
    )
}

/**
 * 胶囊右端的挂件按钮（对应 sonnet `SlideActionButton` 的 **docked 档**）——内嵌形态用（网格 / Lattice）。
 *
 * 照 `SlideActionButton.tsx` 的 docked 分支抄：
 * - `w-12 h-12` 48dp 的盒子再 `scale-[0.8333] origin-right` → 视觉 **40dp**，正好填满胶囊的 `w-10` 挂件位；
 * - **没有自己的底色**（`bg-transparent`）、没有描边、没有投影 —— 它站在胶囊的玻璃上，只画一个图标；
 * - 图标 `size={20}` 随缩放落到 17dp；未打开是 `Settings2`，打开换成 `X`；
 * - 文字色 = 主题前景色（日光 `text-zinc-900` / 夜间 `text-white`）。
 */
@Composable
fun WallToolsButton(
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    FoliaIconButton(
        icon = if (open) FoliaIcons.Close else FoliaIcons.Settings2,
        contentDescription = if (open) "收起面板" else "打开面板",
        onClick = onClick,
        modifier = modifier,
        size = ButtonVisualSize,
        iconSize = ButtonIconSize,
        tint = colors.primary.copy(alpha = 0.92f),
        circular = true,
        minTouchTarget = false,
    )
}

/**
 * 墙右下角独立 48dp 圆形工具按钮（major `SlideActionButton` 的非 docked 形态 + `WallToolsButton`）。
 *
 * - 外观：48dp 圆、玻璃底（夜间黑 40% / 日光白 70%）、10dp 投影、20dp 图标；
 *   未打开是 `Settings2`，打开换成 `X`；
 * - 点按：开合面板（[onClick]）；向左滑：收起面板、打开命令面板（[onSlide]，`LocalAppChrome.openSearch`）；
 * - 手势只在 **初始 pass** 上看：横滑超过 `touchSlop` 才接管、向左 36dp 且横向占优触发；接管后消费移动，
 *   `FoliaIconButton` 自己的点按随之取消（不会既滑又点）。拖的时候按钮跟手左移（最多 44dp），
 *   背后露出 96dp 滑轨与左端的命令面板图标（major 的 guide line）。
 */
@Composable
fun WallToolsStandaloneButton(
    open: Boolean,
    onClick: () -> Unit,
    onSlide: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val dark = colors.isDark
    val density = LocalDensity.current
    val triggerPx = with(density) { 36.dp.toPx() }
    val maxDragPx = with(density) { 44.dp.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var fired by remember { mutableStateOf(false) }
    // 滑出去之后这一下松手不再当点按（即使内层 clickable 没被消费取消，也不会「滑完又开面板」）。
    var suppressClick by remember { mutableStateOf(false) }
    val trackShape = RoundedCornerShape(percent = 50)
    val progress = (-dragX / triggerPx).coerceIn(0f, 1f)

    Box(
        modifier = modifier.size(ToolButtonSize),
        contentAlignment = Alignment.CenterEnd,
    ) {
        // 滑轨：只在拖的时候出现，宽 96、高 48，左端是命令面板图标（major 的 96px guide line）。
        if (dragging) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(96.dp)
                    .height(ToolButtonSize)
                    .clip(trackShape)
                    .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
                    .border(
                        1.dp,
                        if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.10f),
                        trackShape,
                    ),
            ) {
                Icon(
                    imageVector = FoliaIcons.Command,
                    contentDescription = null,
                    tint = if (fired) colors.accent else colors.primary.copy(alpha = 0.45f + 0.4f * progress),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 14.dp)
                        .size(14.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = dragX }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        suppressClick = false
                        var grabbed = false
                        var firedHere = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!grabbed && (abs(dx) > viewConfiguration.touchSlop || abs(dy) > viewConfiguration.touchSlop)) {
                                grabbed = true
                                dragging = true
                            }
                            if (grabbed) {
                                dragX = dx.coerceIn(-maxDragPx, 0f)
                                if (!firedHere && dx <= -triggerPx && abs(dx) > abs(dy) * 1.2f) {
                                    firedHere = true
                                    fired = true
                                    suppressClick = true
                                    onSlide()
                                }
                                // 初始 pass 里消费移动：内层 FoliaIconButton 的点击随之取消。
                                change.consume()
                            }
                        }
                        if (grabbed) {
                            dragX = 0f
                            dragging = false
                            fired = false
                        }
                    }
                },
        ) {
            // 上游 `SlideActionButton` 非 docked：`shadow-lg backdrop-blur-md bg-black/40`（日光 `bg-white/70`）。
            FoliaGlassBox(
                backdrop = backdrop,
                blurRadius = FoliaPanelColors.ROUND_BLUR_DP.dp,
                fill = if (dark) {
                    FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.ROUND_ALPHA_DARK)
                } else {
                    FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.ROUND_ALPHA_LIGHT)
                },
                fallbackFill = if (dark) FoliaPanelColors.solidDark else FoliaPanelColors.solidLight,
                shape = CircleShape,
                shadowElevation = 10.dp,
                shadowColor = Color.Black.copy(alpha = 0.24f),
                modifier = Modifier.size(ToolButtonSize),
            ) {
                FoliaIconButton(
                    icon = if (open) FoliaIcons.Close else FoliaIcons.Settings2,
                    contentDescription = if (open) "收起墙面工具面板" else "墙面工具",
                    onClick = {
                        if (suppressClick) {
                            suppressClick = false
                        } else {
                            onClick()
                        }
                    },
                    size = ToolButtonSize,
                    iconSize = 20.dp,
                    tint = colors.primary.copy(alpha = 0.92f),
                    container = Color.Transparent,
                    circular = true,
                    minTouchTarget = false,
                )
            }
        }
    }
}

/** 拖拽中的落点（队列下标；搜索筛选中不拖拽，所以就是列表行号）。 */
private data class QueueDrag(val from: Int, val to: Int)

/** 拖拽中第 index 行该让开多少（px）：对齐 major `queueRowShift`。 */
private fun queueRowShift(index: Int, from: Int, to: Int, rowHeightPx: Float): Float {
    if (index == from || from == to) return 0f
    if (from < to && index > from && index <= to) return -rowHeightPx
    if (to < from && index >= to && index < from) return rowHeightPx
    return 0f
}

/** 指针在列表视口里的 y（px）：视角落点的坐标（major 用 clientY − 列表顶 + scrollTop，LazyColumn 的
 *  `visibleItemsInfo.offset` 已经含滚动，所以这里只要相对视口顶的 y）。 */
private fun listViewportY(handle: LayoutCoordinates?, pointer: Offset, list: LayoutCoordinates?): Float? {
    if (handle == null || list == null || !handle.isAttached || !list.isAttached) return null
    return runCatching { list.localPositionOf(handle, pointer).y }.getOrNull()
}

/** 指针 y 落在哪一行（列表行号，0..rowCount-1）：对齐 major `resolveDropIndex`，越界夹到首 / 末行。 */
private fun dropIndexAt(y: Float, visible: List<LazyListItemInfo>, rowCount: Int): Int {
    if (rowCount <= 0 || visible.isEmpty()) return 0
    val first = visible.first()
    val last = visible.last()
    if (y <= first.offset) return first.index.coerceIn(0, rowCount - 1)
    if (y >= last.offset + last.size) return last.index.coerceIn(0, rowCount - 1)
    val hit = visible.firstOrNull { y >= it.offset && y < it.offset + it.size }
    return (hit?.index ?: last.index).coerceIn(0, rowCount - 1)
}

// ---- 数值（WallToolsQueueIsland.css / WallToolsButton.css） ----

private val IslandShape = RoundedCornerShape(20.dp)
private val IslandHeaderHeight = 36.dp
private val IslandRowHeight = 40.dp
private val IslandMaxRows = 8
private val IslandMinHeight = 112.dp
private val IslandBorder = 2.dp

/** 清空的两步确认窗口（ms）与进入确认态后的防连点窗口（major 同名常量）。 */
private const val CLEAR_CONFIRM_MS = 3000L
private const val CLEAR_CONFIRM_GUARD_MS = 400L

/** 挂件按钮的视觉尺寸：48dp × 0.8333 ≈ 40dp（`w-12 h-12 scale-[0.8333]`）。 */
private val ButtonVisualSize = 40.dp

/** 按钮图标：`size={20}` 随 0.8333 缩放 ≈ 17dp。 */
private val ButtonIconSize = 17.dp

/** 独立工具钮 48dp（major `w-12 h-12`）。 */
private val ToolButtonSize = 48.dp

/** `.lattice-tools-stack { bottom: 64px; gap: 8px }`：面板与浮岛之间的缝。 */
private val StackGap = 8.dp

/** 面板与屏幕右 / 下的留白（`@media (max-width: 640px) { right: 16px; bottom: 16px }`）。 */
internal val DockEndInset = 16.dp

/** Popup 紧窗时给投影留的左侧 / 顶部余量（不改变面板相对屏幕的位置）。 */
private val ShadowRoom = 28.dp
private val ShadowTopRoom = 28.dp
