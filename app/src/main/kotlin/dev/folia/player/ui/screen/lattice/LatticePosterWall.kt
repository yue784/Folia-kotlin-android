package dev.folia.player.ui.screen.lattice

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisWallHandoff
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.SubtitleContentMode
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.bravais.BravaisWallLocateState
import dev.folia.player.ui.player.CapsuleSlotActions

/**
 * 队列拼贴海报墙：直接复用主界面 [BravaisStage] 的相机、捏合缩放、拖动惯性、
 * 裁剪渲染、就地展开与逐格翻牌交接（`handoffSide = LATTICE`）。
 *
 * 这里只负责把队列投影成卡片，并把展开卡的歌词 / 播放控件接上；
 * 不再另起一套相机、手势与渲染循环。
 */
@Composable
fun LatticePosterWall(
    tiles: List<LatticeTileUi>,
    currentTile: LatticeTileUi?,
    currentTrack: dev.folia.domain.model.Track?,
    snapshotState: State<PlaybackSnapshot>,
    positionState: State<Long>,
    clock: State<Long>,
    settings: Map<String, String>,
    activeTheme: DomainFoliaTheme,
    subtitleSettings: SubtitleSettings,
    lyrics: ParsedLyrics?,
    wordColors: List<WordColor>,
    keywordColoringEnabled: Boolean,
    reducedMotion: Boolean,
    favoriteIds: Set<String>,
    slotActions: CapsuleSlotActions,
    wallLook: LibraryWallLookState,
    locateState: BravaisWallLocateState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: (LatticeTileUi) -> Unit,
    onPlayFromWall: (LatticeTileUi) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = remember(tiles) {
        tiles.mapIndexed { index, tile ->
            BravaisCardUi(
                id = tile.id,
                name = tile.title,
                subtitle = tile.artist,
                tag = "%02d".format(index + 1),
                coverAlbumId = tile.albumId,
                // 在线曲直接带远端地址，墙上优先用它（冷启动恢复的队列无需进程内登记）。
                coverUrl = tile.coverUrl,
                trackCount = 1,
                isTrack = true,
                artists = listOf(tile.artist),
                durationText = tile.durationMs.takeIf { it > 0 }?.let { formatWallDuration(it) },
            )
        }
    }
    val currentId = currentTrack?.id
    val showTranslation = subtitleSettings.visible &&
        subtitleSettings.contentMode != SubtitleContentMode.ROMANIZATION
    val romanization = subtitleSettings.visible &&
        subtitleSettings.contentMode == SubtitleContentMode.ROMANIZATION

    BravaisStage(
        items = items,
        look = wallLook,
        loadCover = loadCover,
        onSelectItem = { card ->
            val tile = tiles.firstOrNull { it.id == card.id } ?: return@BravaisStage
            if (card.id == currentId) {
                onTogglePlayback()
            } else {
                onPlayFromWall(tile)
            }
        },
        surface = BravaisSurface.COLLECTION,
        seamLevel = BravaisSeamLevel.HIDDEN,
        seam = {},
        scalePolicy = BravaisScalePolicy.LATTICE,
        layoutStyle = BravaisLayoutStyle.SCATTER,
        modifier = modifier,
        currentCardId = currentId,
        autoExpandCardId = currentId,
        followPlayingSong = settings["lattice_auto_focus_on_song_change"] != "false",
        reducedMotion = reducedMotion,
        dynamicBackground = false,
        isPlaying = snapshotState.value.status == dev.folia.domain.model.PlaybackStatus.PLAYING,
        likedCardIds = favoriteIds,
        canLikeItem = { true },
        onLikeItem = { card -> onToggleFavorite(card.id) },
        onEnterPlayer = onOpenPlayer,
        onPlayItem = { card ->
            tiles.firstOrNull { it.id == card.id }?.let(onPlayFromWall)
        },
        onTogglePlayback = onTogglePlayback,
        onBack = onBack,
        wallLocate = locateState,
        handoffSide = BravaisWallHandoff.Side.LATTICE,
        expandedOverlay = { cardId, _ ->
            if (cardId != currentId || lyrics == null) return@BravaisStage
            val tile = currentTile ?: tiles.firstOrNull { it.id == cardId }
            LatticeLyricsLayer(
                lyrics = lyrics,
                theme = activeTheme,
                subtitleTheme = activeTheme,
                showTranslation = showTranslation,
                romanization = romanization,
                wordColors = wordColors,
                keywordColoringEnabled = keywordColoringEnabled,
                reducedMotion = reducedMotion,
                clock = clock,
                radio = false,
                cardWidthDp = 808f,
                title = tile?.title.orEmpty(),
                artist = tile?.artist.orEmpty(),
            )
        },
        expandedChrome = { cardId, _ ->
            val tile = tiles.firstOrNull { it.id == cardId } ?: currentTile ?: return@BravaisStage
            LatticePlaybackControls(
                tile = tile,
                snapshot = snapshotState.value,
                isCurrent = cardId == currentId,
                revealed = true,
                currentTimeMs = positionState.value,
                favoriteIds = favoriteIds,
                settings = settings,
                isFm = false,
                slotActions = slotActions,
                onPlay = { onPlay(tile) },
                onTogglePlayback = onTogglePlayback,
                onSeek = onSeek,
                onOpenPlayer = onOpenPlayer,
                cardWidthDp = 808f,
            )
        },
    )
}

private fun formatWallDuration(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}
