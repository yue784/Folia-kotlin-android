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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.playback.QueueOrder
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisSeam
import dev.folia.player.ui.feature.bravais.BravaisSeamActions
import dev.folia.player.ui.feature.bravais.BravaisSeamModel
import dev.folia.player.ui.feature.bravais.BravaisSeamTab
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.explore.ExploreViewModel
import dev.folia.player.ui.feature.explore.RecommendationPreferencesDialog
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 探索页 · bravais 版本。
 *
 * 「墙面永远是墙面」：分区（推荐歌单 / 每日推荐 / 私人 FM）变成缝上的竖排页签，
 * 每个分区铺成一面墙；点一张卡就是播一首 / 进一张集合。不切回网格的横向卡片流。
 *
 * 「换一批」放在缝的「更多」，「推荐偏好」放在缝的齿轮——bravais 里所有动作都在缝上，
 * 不额外悬浮一排按钮破坏墙面。
 */
@Composable
fun BravaisExploreScreen(
    onBack: () -> Unit,
    onOpenCollection: (providerId: String, playlistId: String, name: String) -> Unit,
    /** 点某首歌：把**当前分区里的歌**整批入队，从点的那首开始播。 */
    onPlaySongs: (songs: List<OnlineSong>, startIndex: Int) -> Unit,
    onOpenPlayer: () -> Unit,
    currentTrackId: String? = null,
    loadCover: suspend (Long, Int) -> Bitmap?,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    reduceTransitionOverlay: Boolean =
        dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    viewModel: ExploreViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density

    var sectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var levelOverride by rememberSaveable { mutableStateOf(-1) }

    // 分区换了一批（换音源 / 换一批）后，尽量停在同名分区上；它没了就回第一个。
    val sections = state.sections
    val selected = sections.firstOrNull { it.id == sectionId } ?: sections.firstOrNull()
    LaunchedEffect(selected?.id) {
        if (selected != null && selected.id != sectionId) sectionId = selected.id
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
    val cards: List<Pair<BravaisCardUi, ExploreItem>> = remember(selected?.items) {
        selected?.items?.map { it.toBravaisCard() }.orEmpty()
    }
    val items = cards.map { it.first }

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
                val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride]
                val songs = selected.items.mapNotNull { (it as? ExploreItem.Song)?.song }

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { card ->
                        when (val item = cards.firstOrNull { it.first.id == card.id }?.second) {
                            is ExploreItem.Song -> {
                                // 点中的先放到队首，其余同级推荐打乱一次再装进队列。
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
                    },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = "探索",
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seam = {
                        BravaisSeam(
                            model = BravaisSeamModel(
                                variant = BravaisSeamSpec.variant(BravaisSurface.COLLECTION, level),
                                title = "探索",
                                meta = buildString {
                                    val providerName = state.providers
                                        .firstOrNull { it.id == state.providerId }?.name
                                    if (providerName != null) append(providerName)
                                    if (isNotEmpty()) append(" · ")
                                    append("${selected.items.size} 个推荐")
                                },
                                tabs = sections.map { BravaisSeamTab(key = it.id, label = it.title) },
                                selectedTabKey = selected.id,
                                crumbs = emptyList(),
                            ),
                            actions = BravaisSeamActions(
                                onBack = dismiss,
                                onToggleLevel = {
                                    levelOverride = when (level) {
                                        BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                                        else -> BravaisSeamLevel.FULL.ordinal
                                    }
                                },
                                onSelectTab = { key ->
                                    sectionId = key
                                    // 分区末尾还挂着游标时顺手续一页：墙上的卡越多越好逛。
                                    viewModel.loadMore(key)
                                },
                                onPlay = {
                                    if (songs.isNotEmpty()) {
                                        onPlaySongs(QueueOrder.pickFirst(songs, 0), 0)
                                    }
                                },
                                onMore = viewModel::reload,
                                onSettings = viewModel::openPreferences,
                            ),
                            compact = level == BravaisSeamLevel.SPINE,
                            bottomInset = if (level == BravaisSeamLevel.SPINE) 84.dp else 96.dp,
                            seeThrough = wallLook.look != LibraryWallLook.SOLID,
                            seamClear = wallLook.seamClear,
                            contentKey = "${selected.id}/${level.name}/${items.size}",
                        )
                    },
                )
            }
        }

        if (state.sections.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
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
}

/** 探索条目 → 磁贴：歌与集合用同一套卡，靠角标区分（时长 / 曲目数）。 */
private fun ExploreItem.toBravaisCard(): Pair<BravaisCardUi, ExploreItem> = toCard() to this

private fun ExploreItem.toCard(): BravaisCardUi = when (this) {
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
