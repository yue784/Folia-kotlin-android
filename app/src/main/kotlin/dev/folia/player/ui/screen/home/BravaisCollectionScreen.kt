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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HomeCard
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisSeam
import dev.folia.player.ui.feature.bravais.BravaisSeamActions
import dev.folia.player.ui.feature.bravais.BravaisSeamModel
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime

/**
 * 集合页 · bravais 版本（契约 13 号 §7）。
 *
 * **点歌单不切主题**：这一屏仍是 bravais 的墙，只是从 home 层翻到 collection 层，
 * 整层倾斜 −4°（[BravaisSurface.COLLECTION]）。缝从书脊展开成完整信息条，标题是歌单名。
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
    /** 正在播放的曲目 id：对应磁贴勾描边（契约 18 号 §5.1 `.is-current`）。 */
    currentTrackId: String? = null,
    /** 「降低拼贴动态」 / 「禁用首页动态背景」：与首页墙面同一套开关。 */
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    /** 「降低转场覆盖动画」：进出层不再淡入淡出，直接切换。 */
    reduceTransitionOverlay: Boolean = dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    /** 面包屑（契约 04 §3.2）：多级集合时由宿主算好后传进来，单层时为空。 */
    crumbs: List<dev.folia.domain.navigation.BravaisCrumb> = emptyList(),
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
    val items = remember(resolved) { resolved.mapIndexed { index, track -> track.toBravaisUi(index) } }
    val density = LocalDensity.current.density

    var levelOverride by rememberSaveable { mutableStateOf(-1) }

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

    BackHandler(onBack = dismiss)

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
                val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride]
                val totalMs = resolved.sumOf { it.durationMs }

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { selected ->
                        val index = items.indexOfFirst { it.id == selected.id }
                        if (index >= 0) onPlay(resolved, index)
                    },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = card.name,
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seam = {
                        BravaisSeam(
                            model = BravaisSeamModel(
                                variant = BravaisSeamSpec.variant(BravaisSurface.COLLECTION, level),
                                title = card.name,
                                meta = "${resolved.size} 首 · ${formatTime(totalMs)}",
                                crumbs = crumbs,
                            ),
                            actions = BravaisSeamActions(
                                onBack = dismiss,
                                onPopTo = onPopTo,
                                onExpandCrumbs = onExpandCrumbs,
                                onToggleLevel = {
                                    levelOverride = when (level) {
                                        BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                                        else -> BravaisSeamLevel.FULL.ordinal
                                    }
                                },
                                onPlay = { onPlay(resolved, 0) },
                                onShuffle = { onPlay(resolved.shuffled(), 0) },
                            ),
                            compact = level == BravaisSeamLevel.SPINE,
                            bottomInset = if (level == BravaisSeamLevel.SPINE) 84.dp else 96.dp,
                            seeThrough = wallLook.look != LibraryWallLook.SOLID,
                            seamClear = wallLook.seamClear,
                            // 换档 = 换一屏内容；进层时的首次排版不翻（key 只在首次组合时登记）。
                            contentKey = "${card.id}/${level.name}",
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
private fun Track.toBravaisUi(index: Int): BravaisCardUi = BravaisCardUi(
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
)
