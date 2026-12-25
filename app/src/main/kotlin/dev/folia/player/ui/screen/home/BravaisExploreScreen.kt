package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track
import dev.folia.domain.playback.QueueOrder
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisScopeLabels
import dev.folia.player.ui.feature.bravais.BravaisSeamShell
import dev.folia.player.ui.feature.bravais.BravaisSeamTab
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.bravais.rememberBravaisWallLocateState
import dev.folia.player.ui.feature.bravais.SeamActionButton
import dev.folia.player.ui.feature.bravais.SeamBackButton
import dev.folia.player.ui.feature.bravais.SeamIconButton
import dev.folia.player.ui.feature.bravais.SeamPlayScope
import dev.folia.player.ui.feature.bravais.VerticalText
import dev.folia.player.ui.feature.explore.ExploreViewModel
import dev.folia.player.ui.feature.explore.RecommendationPreferencesDialog
import dev.folia.player.ui.feature.playerpanel.ScratchpadSheet
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 探索页 · bravais 版本。
 *
 * 「墙面永远是墙面」：分区（推荐歌单 / 每日推荐 / 私人 FM）是缝上的页签，每个分区铺成一面墙；
 * 点一张卡就是播一首 / 进一张集合。不切回网格的横向卡片流。
 *
 * 缝用本文件里的轻量 [ExploreSeam]（复用公共 [BravaisSeamShell] / Seam* 零件）：四种形态——
 * 竖完整（300）/ 竖书脊（64）/ 横完整（212，<600 收成两行、动作只留图标）/ 横书脊（52）。
 * 分区页签、返回、播放全部｜随机、「换一批」（更多）、「推荐偏好」（设置）都在缝上。
 */
@Composable
fun BravaisExploreScreen(
    onBack: () -> Unit,
    onOpenCollection: (providerId: String, playlistId: String, name: String) -> Unit,
    /** 点某首歌：把**当前分区里的歌**整批入队，从点的那首开始播。 */
    onPlaySongs: (songs: List<OnlineSong>, startIndex: Int) -> Unit,
    onOpenPlayer: () -> Unit,
    /** 聚焦卡「加入队列」：单曲入队（MainActivity 传 `viewModel::enqueueOnline`）。 */
    onEnqueueSongs: (List<OnlineSong>) -> Unit = {},
    currentTrackId: String? = null,
    /** 正在播放：聚焦卡把播放键画成暂停 / 继续。 */
    isPlaying: Boolean = false,
    /** 播放队列里的曲目 id。 */
    queueTrackIds: Set<String> = emptySet(),
    /** 当前曲暂停 / 继续；null = 不切换。 */
    onTogglePlayback: (() -> Unit)? = null,
    loadCover: suspend (Long, Int) -> Bitmap?,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    reduceTransitionOverlay: Boolean =
        dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    /** 「收藏到速记簿」：null = 屏幕内复用 ScratchpadSheet；上层可接管（主线程回调）。 */
    onCollectSong: ((OnlineSong) -> Unit)? = null,
    /** 「收藏到歌单」：null = 屏幕内复用 PlaylistPickerDialog（写在线引用）。 */
    onSaveToPlaylistSong: ((OnlineSong) -> Unit)? = null,
    viewModel: ExploreViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val scratchpadNotes by playerViewModel.scratchpadNotes.collectAsStateWithLifecycle()
    val scratchpadTags by playerViewModel.scratchpadTags.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()
    val playlistMessage by playlistViewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current.density
    // 工具按钮上方的定位钮：Stage 写「当前曲在不在墙上」，HomePlayerBar 画按钮；同一份状态同时交给两边。
    val wallLocate = rememberBravaisWallLocateState()
    // 收藏到歌单 / 新建歌单的结果提示走同一个 PlaylistViewModel 的一次性 message。
    LaunchedEffect(playlistMessage) {
        playlistMessage?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (playlistMessage != null) playlistViewModel.clearMessage()
    }

    var sectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    // 收藏到速记簿 / 收藏到歌单（屏幕内兜底时用）。
    var collectTrack by remember { mutableStateOf<Track?>(null) }
    var saveTarget by remember { mutableStateOf<PlaylistAddTarget?>(null) }

    // 分区换了一批（换音源 / 换一批）后，尽量停在同名分区上；它没了就回第一个。
    // 选中分区时顺手补一页（分区末尾挂着游标才有效）：墙上的卡越多越好逛。
    val sections = state.sections
    val selected = sections.firstOrNull { it.id == sectionId } ?: sections.firstOrNull()
    LaunchedEffect(selected?.id) {
        if (selected != null) {
            if (selected.id != sectionId) sectionId = selected.id
            viewModel.loadMore(selected.id)
        }
    }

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
    BackHandler(onBack = dismiss)

    // 卡与数据项成对保存：卡 id 要能与「正在播放」的队列曲目 id 对上（熄灯用），
    // 而歌与集合的 id 规则不同，所以不在点击时反推类型。
    val cards: List<Pair<BravaisCardUi, ExploreItem>> = remember(selected?.items, queueTrackIds) {
        selected?.items?.map { it.toBravaisCard(queueTrackIds) }.orEmpty()
    }
    val items = cards.map { it.first }
    // 探索的在线歌曲：按需拉一次已喜欢列表，聚焦卡喜欢按钮显示真实状态。
    LaunchedEffect(cards) {
        selected?.items?.forEach { item ->
            if (item is ExploreItem.Song) playerViewModel.ensureLikesLoaded(item.song.toScratchpadTrack())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        when {
            state.loading -> FoliaEmptyState(
                message = "正在挑选…",
                actionLabel = null,
                onAction = dismiss,
                modifier = Modifier.fillMaxSize(),
            )

            selected == null -> FoliaEmptyState(
                message = state.error ?: "这个音源这次没给出推荐",
                actionLabel = "换一批",
                onAction = viewModel::reload,
                modifier = Modifier.fillMaxSize(),
            )

            else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
                )
                val songs = selected.items.mapNotNull { (it as? ExploreItem.Song)?.song }

                // 点卡：歌 = 整批入队并从这首起播（点中的先放队首，其余同级推荐打乱一次）；集合 = 进层。
                val activate: (BravaisCardUi) -> Unit = { card ->
                    when (val item = cards.firstOrNull { it.first.id == card.id }?.second) {
                        is ExploreItem.Song -> {
                            val index = songs.indexOfFirst { it.id == item.song.id }
                            onPlaySongs(
                                QueueOrder.pickFirst(songs, if (index >= 0) index else 0),
                                0,
                            )
                        }
                        is ExploreItem.Collection -> onOpenCollection(
                            item.playlist.providerId,
                            item.playlist.id,
                            item.playlist.name,
                        )
                        // 卡片只从上面这两类生成，理论上不可达。
                        null -> Unit
                    }
                }

                val providerName = state.providers.firstOrNull { it.id == state.providerId }?.name
                val meta = buildString {
                    if (providerName != null) append(providerName)
                    if (isNotEmpty()) append(" · ")
                    append("${selected.items.size} 个推荐")
                }
                val tabs = sections.map { BravaisSeamTab(key = it.id, label = it.title) }
                val seamModel = ExploreSeamModel(
                    title = "探索",
                    meta = meta,
                    tabs = tabs,
                    selectedTabKey = selected.id,
                    scopeLabels = BravaisScopeLabels(),
                )
                val seamActions = ExploreSeamActions(
                    onBack = dismiss,
                    onSelectTab = { key ->
                        sectionId = key
                        // 补页交给 LaunchedEffect(selected?.id)：切换分区 / 首次进入都会顺手取下一页。
                    },
                    onPlay = {
                        if (songs.isNotEmpty()) {
                            onPlaySongs(QueueOrder.pickFirst(songs, 0), 0)
                        }
                    },
                    onShuffle = {
                        if (songs.isNotEmpty()) {
                            onPlaySongs(QueueOrder.pickFirst(songs.shuffled(), 0), 0)
                        }
                    },
                    onRefresh = viewModel::reload,
                    // 换一批进行中：按钮置灰，避免连点叠多次请求（major 的探索工具 / 换一批同一语义）。
                    refreshEnabled = !state.refreshing,
                    onPreferences = viewModel::openPreferences,
                    onToggleLevel = {
                        levelOverride = when (level) {
                            BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                            else -> BravaisSeamLevel.FULL.ordinal
                        }
                    },
                )
                // 内容身份：层（探索）+ 形态；换分区 / 数据条数变化不翻。
                val contentKey = "${target.variant.name}|explore"

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { card -> activate(card) },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = "探索",
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seamTarget = target,
                    onPlayItem = { card ->
                        if (card.id == currentTrackId && onTogglePlayback != null) {
                            onTogglePlayback.invoke()
                        } else {
                            activate(card)
                        }
                    },
                    onEnqueueItem = { card ->
                        val item = cards.firstOrNull { it.first.id == card.id }?.second
                        if (item is ExploreItem.Song) onEnqueueSongs(listOf(item.song))
                    },
                    // 歌曲磁贴 / 聚焦卡右上角：收进速记簿、收藏到歌单（集合卡没有这两个动作，canCollect 保持 false）。
                    onCollectItem = { card ->
                        val song = (cards.firstOrNull { it.first.id == card.id }?.second as? ExploreItem.Song)?.song
                        if (song != null) {
                            if (onCollectSong != null) onCollectSong.invoke(song) else collectTrack = song.toScratchpadTrack()
                        }
                    },
                    onSaveToPlaylistItem = { card ->
                        val song = (cards.firstOrNull { it.first.id == card.id }?.second as? ExploreItem.Song)?.song
                        if (song != null) {
                            if (onSaveToPlaylistSong != null) {
                                onSaveToPlaylistSong.invoke(song)
                            } else {
                                saveTarget = PlaylistAddTarget.Online(song)
                            }
                        }
                    },
                    likedCardIds = favoriteIds,
                    canLikeItem = { card ->
                        val song = (cards.firstOrNull { it.first.id == card.id }?.second as? ExploreItem.Song)?.song
                        song != null && playerViewModel.canLike(song.toScratchpadTrack())
                    },
                    onLikeItem = { card ->
                        val song = (cards.firstOrNull { it.first.id == card.id }?.second as? ExploreItem.Song)?.song
                        if (song != null) playerViewModel.toggleFavorite(song.toScratchpadTrack())
                    },
                    onEnterPlayer = onOpenPlayer,
                    onBack = dismiss,
                    isPlaying = isPlaying,
                    togglesCurrent = onTogglePlayback != null,
                    wallLocate = wallLocate,
                    seam = {
                        ExploreSeam(
                            target = target,
                            model = seamModel,
                            actions = seamActions,
                            look = wallLook,
                            contentKey = contentKey,
                        )
                    },
                )
            }
        }

        if (state.sections.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                // Bravais 墙：右下独立 48dp 工具钮 + 上方 40dp 定位钮（major 墙面布局）。
                wallToolsMode = HomePlayerBarToolsMode.Standalone,
                wallLocate = wallLocate,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    if (preferences.open) {
        RecommendationPreferencesDialog(
            state = preferences,
            onSave = viewModel::savePreferences,
            onReset = viewModel::resetPreferences,
            onDismiss = viewModel::closePreferences,
        )
    }

    // 「收藏到速记簿」：复用播放页同一个 Sheet 与存储（在线曲目按 `online:平台:媒体 id` 存，和播放中的曲子对得上）。
    collectTrack?.let { track ->
        val exploreTracks = remember(selected?.items) {
            selected?.items?.mapNotNull { (it as? ExploreItem.Song)?.song?.toScratchpadTrack() }.orEmpty()
        }
        ScratchpadSheet(
            track = track,
            tracks = exploreTracks,
            notes = scratchpadNotes,
            noteFlow = playerViewModel::noteFlow,
            onSave = playerViewModel::saveNote,
            onDismiss = { collectTrack = null },
            tagState = scratchpadTags,
            onAddTag = playerViewModel::addTag,
            onRemoveTag = playerViewModel::removeTag,
        )
    }

    // 「收藏到歌单」：应用的歌单选择器（含新建歌单）；探索里的歌是在线曲目，写在线引用。
    saveTarget?.let { target ->
        PlaylistPickerDialog(
            title = target.title,
            playlists = playlists,
            onAdd = { playlistId ->
                playlistViewModel.add(playlistId, target)
                saveTarget = null
            },
            onCreate = { name ->
                playlistViewModel.create(name) { id -> playlistViewModel.add(id, target) }
                saveTarget = null
            },
            onDismiss = { saveTarget = null },
        )
    }
}

/** 探索条目 → 磁贴：歌与集合用同一套卡，靠角标区分（时长 / 曲目数）。 */
private fun ExploreItem.toBravaisCard(queuedIds: Set<String> = emptySet()): Pair<BravaisCardUi, ExploreItem> = toCard(queuedIds) to this

private fun ExploreItem.toCard(queuedIds: Set<String> = emptySet()): BravaisCardUi = when (this) {
    is ExploreItem.Song -> BravaisCardUi(
        // 与队列里的 Track.id 同一规则：墙上的「正在播放」才能对得上这张卡。
        id = "online:${song.sourceRef.providerId}:${song.sourceRef.mediaId}",
        name = song.name,
        subtitle = song.artistText.ifBlank { "未知歌手" },
        tag = formatTime(song.durationMs),
        coverAlbumId = -1,
        coverUrl = song.album?.coverUrl?.takeIf { it.isNotBlank() },
        trackCount = 1,
        isTrack = true,
        artists = listOf(song.artistText.ifBlank { "未知歌手" }),
        album = song.album?.name?.takeIf { it.isNotBlank() },
        durationText = formatTime(song.durationMs),
        queued = "online:${song.sourceRef.providerId}:${song.sourceRef.mediaId}" in queuedIds,
        // 探索里的歌曲卡都能收进速记簿 / 收藏到歌单（major explore-collect / explore-save-to-playlist）；
        // 集合卡不在这个范围（canCollect / canSaveToPlaylist 保持默认 false）。
        canCollect = true,
        canSaveToPlaylist = true,
    )

    is ExploreItem.Collection -> BravaisCardUi(
        id = key,
        name = playlist.name,
        subtitle = playlist.creator?.takeIf { it.isNotBlank() }
            ?: if (isMix) "混合推荐" else "${playlist.trackCount} 首",
        tag = if (isMix) "精选" else "${playlist.trackCount} 首",
        coverAlbumId = -1,
        coverUrl = playlist.coverUrl?.takeIf { it.isNotBlank() },
        trackCount = playlist.trackCount,
    )
}

/**
 * 在线歌 → 速记簿用的显示曲目：id 与播放队列里的 `online:平台:媒体 id` 同一规则，
 * 这样在探索页给某首歌写下的速记，播放到这首时播放页 / 速记簿能对上同一条。
 * 只用于速记簿的曲目列表与存储键，不用于播放（不等同于播放队列里的 Track）。
 */
private fun OnlineSong.toScratchpadTrack(): Track = Track(
    id = "online:${sourceRef.providerId}:${sourceRef.mediaId}",
    uri = "",
    title = name,
    artist = artistText.ifBlank { "未知歌手" },
    album = album?.name.orEmpty(),
    durationMs = durationMs,
    albumId = -1L,
    coverUrl = album?.coverUrl?.takeIf { it.isNotBlank() },
)

// ---------------------------------------------------------------------------
// 轻量探索缝（Bravais 墙面用）
// ---------------------------------------------------------------------------

private class ExploreSeamModel(
    val title: String,
    val meta: String,
    val tabs: List<BravaisSeamTab>,
    val selectedTabKey: String?,
    val scopeLabels: BravaisScopeLabels = BravaisScopeLabels(),
)

private class ExploreSeamActions(
    val onBack: () -> Unit = {},
    val onSelectTab: (String) -> Unit = {},
    val onPlay: () -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** 换一批是否可点（刷新中置灰）。 */
    val refreshEnabled: Boolean = true,
    val onPreferences: () -> Unit = {},
    val onToggleLevel: () -> Unit = {},
)

/** 横条窄于它时（手机竖屏）收成紧凑排法（与集合缝同一断点）。 */
private val ExploreRowCompactWidth = 600.dp

/** 竖缝矮于它时（手机横屏）收紧间距与底部占位。 */
private val ExploreShortHeight = 560.dp

@Composable
private fun ExploreSeam(
    target: BravaisSeamTarget,
    model: ExploreSeamModel,
    actions: ExploreSeamActions,
    look: LibraryWallLookState,
    contentKey: Any?,
) {
    if (target.variant == BravaisSeamVariant.NONE) return
    BravaisSeamShell(target = target, look = look, contentKey = contentKey) {
        when {
            target.variant == BravaisSeamVariant.FULL && target.axis == BravaisSeamAxis.Y ->
                ExploreFullRow(model, actions)

            target.variant == BravaisSeamVariant.FULL -> ExploreFullColumn(model, actions)
            target.axis == BravaisSeamAxis.Y -> ExploreSpineRow(model, actions)
            else -> ExploreSpineColumn(model, actions)
        }
    }
}

/** 竖缝的分区页签（竖排全名；书脊 compact 用短字）。 */
@Composable
private fun ExploreColumnTabs(
    tabs: List<BravaisSeamTab>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    compact: Boolean,
) {
    val colors = FoliaTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        tabs.forEach { tab ->
            val selected = tab.key == selectedKey
            val fontSize = if (compact) 12.sp else 14.sp
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .semantics { contentDescription = tab.label }
                    .foliaClickable(enabled = !tab.disabled) { onSelect(tab.key) }
                    .padding(horizontal = if (compact) 3.dp else 6.dp, vertical = if (compact) 6.dp else 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                VerticalText(
                    text = if (compact) tab.short else tab.label,
                    color = if (selected) colors.primary else colors.primary.copy(alpha = 0.55f),
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (fontSize.value * 1.18f).sp,
                )
            }
        }
    }
}

/** 横缝的分区页签（横排；可横滑）。 */
@Composable
private fun ExploreRowTabs(
    tabs: List<BravaisSeamTab>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { tab ->
            val selected = tab.key == selectedKey
            Text(
                text = tab.label,
                color = if (selected) colors.primary else colors.primary.copy(alpha = 0.55f),
                fontSize = if (compact) 12.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .semantics { contentDescription = tab.label }
                    .foliaClickable(enabled = !tab.disabled) { onSelect(tab.key) }
                    .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** 竖完整探索缝（300dp）：返回 + 标题 → 竖排分区页签 / 计数 → 播放全部｜随机 → 换一批 / 推荐偏好。 */
@Composable
private fun ExploreFullColumn(model: ExploreSeamModel, actions: ExploreSeamActions) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val short = maxHeight < ExploreShortHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 22.dp, end = 22.dp, top = if (short) 12.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SeamBackButton(onClick = actions.onBack)
                Text(
                    text = model.title,
                    color = primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.5.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp),
            ) {
                ExploreColumnTabs(
                    tabs = model.tabs,
                    selectedKey = model.selectedTabKey,
                    onSelect = actions.onSelectTab,
                    compact = false,
                )
                if (model.meta.isNotBlank()) {
                    Text(
                        text = model.meta,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            SeamPlayScope(
                labels = model.scopeLabels,
                onPlay = actions.onPlay,
                onShuffle = actions.onShuffle,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SeamActionButton(
                    text = "换一批",
                    icon = FoliaIcons.Refresh,
                    onClick = actions.onRefresh,
                    enabled = actions.refreshEnabled,
                )
                SeamActionButton(text = "推荐偏好", icon = FoliaIcons.Settings, onClick = actions.onPreferences)
            }
            Spacer(Modifier.height(if (short) 52.dp else 88.dp))
        }
    }
}

/** 竖书脊探索缝（64dp）：返回 + 竖排短页签（可滚）+ 换一批 / 偏好 / 播放 / 展开。 */
@Composable
private fun ExploreSpineColumn(model: ExploreSeamModel, actions: ExploreSeamActions) {
    val primary = FoliaTheme.colors.primary
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val short = maxHeight < ExploreShortHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 8.dp, top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp),
        ) {
            SeamIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = 34.dp,
                iconSize = 16.dp,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExploreColumnTabs(
                    tabs = model.tabs,
                    selectedKey = model.selectedTabKey,
                    onSelect = actions.onSelectTab,
                    compact = true,
                )
            }
            SeamIconButton(
                icon = FoliaIcons.Refresh,
                contentDescription = "换一批",
                onClick = actions.onRefresh,
                enabled = actions.refreshEnabled,
                size = 30.dp,
                iconSize = 15.dp,
                tint = primary.copy(alpha = 0.66f),
            )
            SeamIconButton(
                icon = FoliaIcons.Settings,
                contentDescription = "推荐偏好",
                onClick = actions.onPreferences,
                size = 30.dp,
                iconSize = 15.dp,
                tint = primary.copy(alpha = 0.66f),
            )
            SeamIconButton(
                icon = FoliaIcons.PlayArrow,
                contentDescription = model.scopeLabels.play,
                onClick = actions.onPlay,
                size = 34.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onToggleLevel,
                size = 34.dp,
                iconSize = 16.dp,
            )
            Spacer(Modifier.height(if (short) 52.dp else 72.dp))
        }
    }
}

/** 横完整探索缝（212dp）：头行（返回 + 标题 + 横排分区页签）/ 主体（计数 + 动作）。 */
@Composable
private fun ExploreFullRow(model: ExploreSeamModel, actions: ExploreSeamActions) {
    val primary = FoliaTheme.colors.primary
    val soft = primary.copy(alpha = 0.55f)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < ExploreRowCompactWidth
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (compact) 14.dp else 24.dp,
                    vertical = if (compact) 8.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 30.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            ) {
                SeamBackButton(onClick = actions.onBack)
                Text(
                    text = model.title,
                    color = primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.5.sp,
                    maxLines = 1,
                )
                ExploreRowTabs(
                    tabs = model.tabs,
                    selectedKey = model.selectedTabKey,
                    onSelect = actions.onSelectTab,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.Start,
                ) {
                    if (model.meta.isNotBlank()) {
                        Text(
                            text = model.meta,
                            color = soft,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (compact) {
                    // 动作只留图标（文字进 contentDescription）。
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SeamIconButton(
                            icon = FoliaIcons.PlayArrow,
                            contentDescription = model.scopeLabels.play,
                            onClick = actions.onPlay,
                            size = 36.dp,
                            iconSize = 16.dp,
                        )
                        SeamIconButton(
                            icon = FoliaIcons.Shuffle,
                            contentDescription = model.scopeLabels.shuffle,
                            onClick = actions.onShuffle,
                            size = 36.dp,
                            iconSize = 16.dp,
                        )
                        SeamIconButton(
                            icon = FoliaIcons.Refresh,
                            contentDescription = "换一批",
                            onClick = actions.onRefresh,
                            enabled = actions.refreshEnabled,
                            size = 36.dp,
                            iconSize = 16.dp,
                        )
                        SeamIconButton(
                            icon = FoliaIcons.Settings,
                            contentDescription = "推荐偏好",
                            onClick = actions.onPreferences,
                            size = 36.dp,
                            iconSize = 16.dp,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SeamPlayScope(
                            labels = model.scopeLabels,
                            onPlay = actions.onPlay,
                            onShuffle = actions.onShuffle,
                        )
                        SeamActionButton(
                            text = "换一批",
                            icon = FoliaIcons.Refresh,
                            onClick = actions.onRefresh,
                            enabled = actions.refreshEnabled,
                        )
                        SeamActionButton(text = "推荐偏好", icon = FoliaIcons.Settings, onClick = actions.onPreferences)
                    }
                }
            }
        }
    }
}

/** 横书脊探索缝（52dp）：返回 + 横排页签（可横滑）+ 换一批 / 偏好 / 播放 / 展开。 */
@Composable
private fun ExploreSpineRow(model: ExploreSeamModel, actions: ExploreSeamActions) {
    val primary = FoliaTheme.colors.primary
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < ExploreRowCompactWidth
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 12.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            SeamIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = 34.dp,
                iconSize = 16.dp,
            )
            ExploreRowTabs(
                tabs = model.tabs,
                selectedKey = model.selectedTabKey,
                onSelect = actions.onSelectTab,
                modifier = Modifier.weight(1f),
                compact = true,
            )
            SeamIconButton(
                icon = FoliaIcons.Refresh,
                contentDescription = "换一批",
                onClick = actions.onRefresh,
                enabled = actions.refreshEnabled,
                size = 30.dp,
                iconSize = 15.dp,
                tint = primary.copy(alpha = 0.66f),
            )
            SeamIconButton(
                icon = FoliaIcons.Settings,
                contentDescription = "推荐偏好",
                onClick = actions.onPreferences,
                size = 30.dp,
                iconSize = 15.dp,
                tint = primary.copy(alpha = 0.66f),
            )
            SeamIconButton(
                icon = FoliaIcons.PlayArrow,
                contentDescription = model.scopeLabels.play,
                onClick = actions.onPlay,
                size = 34.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onToggleLevel,
                size = 34.dp,
                iconSize = 16.dp,
            )
        }
    }
}
