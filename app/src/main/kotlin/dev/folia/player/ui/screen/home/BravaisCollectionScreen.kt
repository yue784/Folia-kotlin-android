package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.Track
import dev.folia.domain.navigation.BravaisCrumb
import dev.folia.player.state.home.HomeCard
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeam
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamActions
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamModel
import dev.folia.player.ui.feature.bravais.BravaisFilterUi
import dev.folia.player.ui.feature.bravais.BravaisListPanelItem
import dev.folia.player.ui.feature.bravais.BravaisListPanelModel
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.bravais.BravaisScopeLabels
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 集合页 · bravais 版本（契约 13 号 §7）。
 *
 * **点歌单不切主题**：这一屏仍是 bravais 的墙，只是从 home 层翻到 collection 层，
 * 整层倾斜 −4°（[BravaisSurface.COLLECTION]）。缝的形态（竖完整 300 / 竖书脊 64 / 横完整 212 / 横书脊 52 /
 * 列表面板）由 [BravaisSeamSpec.resolveTarget] 按视口、等级、方向与过滤 / 面板 / 折叠状态算出来，
 * 内容由 [BravaisCollectionSeam] 按 [dev.folia.domain.model.BravaisSeamTarget] 排版。
 *
 * 本组件负责：缝等级（含折叠 HIDDEN）、列表面板开合、当前页过滤，以及这些状态到缝模型 / 动作 /
 * Stage 聚焦卡动作的投影。播放 / 随机 / 入队按**未过滤**的整列走，列表行与聚焦卡按原下标定位。
 *
 * 与 grid 的 [CollectionScreen] 并列：两者只共享 `card / tracks / onBack / onPlay` 这组参数，
 * 谁也不 import 谁的内部实现。
 */
@Composable
fun BravaisCollectionScreen(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlayer: () -> Unit,
    /** 整列加入队列（缝上的「加入队列」与聚焦卡的单曲入队）；默认什么都不做。 */
    onEnqueue: (List<Track>) -> Unit = {},
    /** 正在播放的曲目 id：对应磁贴勾描边（契约 18 号 §5.1 `.is-current`）。 */
    currentTrackId: String? = null,
    /** 正在播放：聚焦卡把播放键画成暂停 / 继续。 */
    isPlaying: Boolean = false,
    /** 播放队列里的曲目 id：聚焦卡显示「✓ 已在队列」。 */
    queueTrackIds: Set<String> = emptySet(),
    /** 当前曲暂停 / 继续；null = 不切换。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 「降低拼贴动态」 / 「禁用首页动态背景」：与首页墙面同一套开关。 */
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    /** 「降低转场覆盖动画」：进出层不再淡入淡出，直接切换。 */
    reduceTransitionOverlay: Boolean = dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    /** 面包屑（契约 04 §3.2）：多级集合时由宿主算好后传进来，单层时为空。 */
    crumbs: List<BravaisCrumb> = emptyList(),
    /** 面包屑点击：退到第 N 层（0 = 回书库）。 */
    onPopTo: (Int) -> Unit = {},
    /** 面包屑「…」展开。 */
    onExpandCrumbs: () -> Unit = {},
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val resolved = remember(card.trackIds, tracks) {
        card.trackIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
    }
    val totalMs = remember(resolved) { resolved.sumOf { it.durationMs } }
    val density = LocalDensity.current.density

    // -1 = 跟随视口默认（<900 书脊 / 宽屏完整信息条）；HIDDEN = 折叠到侧边。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    // 折叠 / 重开时恢复的上一档（SPINE / FULL）。
    var lastOpenLevel by rememberSaveable { mutableStateOf(BravaisSeamLevel.SPINE.ordinal) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var filterEditing by rememberSaveable { mutableStateOf(false) }

    // 进/出层交接（契约 18 号 §4.6 D6）：Lattice 不在本期，先按允许的降级做整层淡入淡出。
    val scope = rememberCoroutineScope()
    val fade = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (reduceTransitionOverlay) fade.snapTo(1f)
        else fade.animateTo(1f, tween(BravaisMotion.HANDOFF_IN_MS))
    }
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                if (reduceTransitionOverlay) fade.snapTo(0f)
                else fade.animateTo(0f, tween(BravaisMotion.HANDOFF_OUT_MS))
                onBack()
            }
        }
    }

    BackHandler {
        when {
            panelOpen -> panelOpen = false
            filterEditing -> filterEditing = false
            levelOverride == BravaisSeamLevel.HIDDEN.ordinal -> levelOverride = lastOpenLevel
            else -> dismiss()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        if (resolved.isEmpty()) {
            FoliaEmptyState(
                message = "这个歌单还没有曲目",
                actionLabel = null,
                onAction = dismiss,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = constraints.maxWidth / density
                val heightDp = constraints.maxHeight / density
                val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride.coerceIn(0, 2)]
                val horizontal = LibraryWallLookRules.resolveSeamHorizontal(
                    wallLook.seamDirection,
                    LibraryWallLookRules.isPortraitWall(widthDp, heightDp),
                )
                val target = BravaisSeamSpec.resolveTarget(
                    surface = BravaisSurface.COLLECTION,
                    level = level,
                    viewportWidthDp = widthDp,
                    horizontal = horizontal,
                    homeWide = wallLook.homeWideSeam,
                    panelOpen = panelOpen,
                    filterOpen = filterEditing,
                )

                // 当前页过滤：只按标题 / 歌手收窄这面墙，不发请求；播放仍按未过滤的整列与原始下标走。
                val query = filterQuery.trim()
                val indexed = remember(resolved) { resolved.mapIndexed { index, track -> index to track } }
                val filtered = remember(indexed, query) {
                    if (query.isEmpty()) {
                        indexed
                    } else {
                        indexed.filter { (_, track) ->
                            track.title.contains(query, ignoreCase = true) ||
                                track.displaySubtitle.contains(query, ignoreCase = true)
                        }
                    }
                }
                val items = remember(filtered, queueTrackIds) {
                    filtered.map { (index, track) -> track.toBravaisUi(index, queueTrackIds) }
                }
                val meta = if (query.isEmpty()) {
                    "${resolved.size} 首 · ${formatTime(totalMs)}"
                } else {
                    "${filtered.size} / ${resolved.size} 首"
                }
                val playId: (String) -> Unit = { id ->
                    val index = filtered.firstOrNull { it.second.id == id }?.first
                    if (index != null) onPlay(resolved, index)
                }

                val filter = BravaisFilterUi(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it },
                    matchLabel = if (query.isNotEmpty()) "${filtered.size} / ${resolved.size}" else "",
                    editing = filterEditing,
                    onEditingChange = { filterEditing = it },
                    onClear = { filterQuery = "" },
                )
                // 菜单只放「过滤当前页」；「折叠到侧边」由缝自己追加在末尾（带分隔线）。
                val seamModel = BravaisCollectionSeamModel(
                    title = card.name,
                    meta = meta,
                    crumbs = crumbs,
                    filter = filter,
                    menu = listOf(
                        BravaisMenuItem(
                            id = "filter-current",
                            label = "过滤当前页",
                            icon = FoliaIcons.ListFilter,
                            onClick = { filterEditing = true },
                        ),
                    ),
                    listLabel = "列表",
                    scopeLabels = BravaisScopeLabels(),
                )
                val seamActions = BravaisCollectionSeamActions(
                    onBack = dismiss,
                    onToggleLevel = {
                        filterEditing = false
                        val next = when (level) {
                            BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE
                            else -> BravaisSeamLevel.FULL
                        }
                        lastOpenLevel = next.ordinal
                        levelOverride = next.ordinal
                    },
                    onFold = {
                        lastOpenLevel = if (level == BravaisSeamLevel.HIDDEN) lastOpenLevel else level.ordinal
                        levelOverride = BravaisSeamLevel.HIDDEN.ordinal
                        panelOpen = false
                        filterEditing = false
                    },
                    onPopTo = onPopTo,
                    onExpandCrumbs = onExpandCrumbs,
                    onPlay = { if (resolved.isNotEmpty()) onPlay(resolved, 0) },
                    onShuffle = { if (resolved.isNotEmpty()) onPlay(resolved.shuffled(), 0) },
                    onEnqueue = { if (resolved.isNotEmpty()) onEnqueue(resolved) },
                    onOpenList = {
                        filterEditing = false
                        panelOpen = true
                    },
                )
                val panelModel = BravaisListPanelModel(
                    title = card.name,
                    meta = meta,
                    items = filtered.map { (index, track) ->
                        BravaisListPanelItem(
                            key = track.id,
                            badge = (index + 1).toString().padStart(2, '0'),
                            title = track.title,
                            subtitle = track.displaySubtitle,
                            time = formatTime(track.durationMs),
                            current = track.id == currentTrackId,
                        )
                    },
                    onClose = { panelOpen = false },
                    onPlay = { key -> playId(key) },
                )
                // 内容身份：层（集合卡 id）+ 形态；过滤词 / 元数据变化不翻。
                val contentKey = "${target.variant.name}|${card.id}"

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { selected -> playId(selected.id) },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = card.name,
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seamTarget = target,
                    // 折叠（hidden）时边缘标签点一下恢复上一档；被拖出屏（collapsed）时交给 Stage 在当前视口重开。
                    onRestoreSeam = if (level == BravaisSeamLevel.HIDDEN) {
                        { levelOverride = lastOpenLevel }
                    } else {
                        null
                    },
                    onPlayItem = { selected ->
                        // 正在播放的那一首：播放键是暂停 / 继续（宿主给了开关时）。
                        if (selected.id == currentTrackId && onTogglePlayback != null) {
                            onTogglePlayback.invoke()
                        } else {
                            playId(selected.id)
                        }
                    },
                    onEnqueueItem = { selected ->
                        val index = filtered.firstOrNull { it.second.id == selected.id }?.first
                        if (index != null) onEnqueue(listOf(resolved[index]))
                    },
                    onEnterPlayer = onOpenPlayer,
                    onBack = dismiss,
                    isPlaying = isPlaying,
                    togglesCurrent = onTogglePlayback != null,
                    seam = {
                        BravaisCollectionSeam(
                            target = target,
                            model = seamModel,
                            actions = seamActions,
                            panel = panelModel,
                            look = wallLook,
                            contentKey = contentKey,
                        )
                    },
                )
            }

            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            )
        }
    }
}

/** 曲目 → 磁贴：角标是时长，标题是曲名，副标题是歌手。 */
private fun Track.toBravaisUi(index: Int, queuedIds: Set<String> = emptySet()): BravaisCardUi = BravaisCardUi(
    // id 保持曲目 id：墙上「正在播放」按它对齐；集合内曲目 id 唯一。
    id = id,
    name = title,
    subtitle = displaySubtitle,
    tag = formatTime(durationMs),
    coverAlbumId = albumId,
    // 在线条目带远端封面地址：墙上优先用它，不依赖进程内登记表。
    coverUrl = coverUrl,
    trackCount = 1,
    isTrack = true,
    artists = listOf(displaySubtitle),
    album = album.ifBlank { null },
    durationText = formatTime(durationMs),
    queued = id in queuedIds,
)
