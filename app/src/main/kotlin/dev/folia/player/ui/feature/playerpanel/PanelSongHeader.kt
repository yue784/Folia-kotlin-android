package dev.folia.player.ui.feature.playerpanel

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 面板顶部歌曲头（对齐 major `shell/SongHeader.tsx`）：
 *
 * - 封面页签：大封面（边长 `clamp(96, 面板可给高度 − 下方信息, 面板内宽)`）+ 标题 / 歌手 / 专辑 + 操作行；
 * - 其他页签：折叠成 48dp 一行（小封面 48 + 标题/歌手 + 心形），点这一行回到封面页签。
 *
 * 两种形态共用一个插槽高度：封面页签占满 [coverRoom]，其余页签固定 [PanelMetrics.FoldedHeight]。
 */
@Composable
fun PanelSongHeader(
    track: Track?,
    isBig: Boolean,
    coverRoom: Dp,
    surfaceWidth: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onShowCover: () -> Unit,
    onNavigateHome: () -> Unit,
    modifier: Modifier = Modifier,
    onLocate: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    if (isBig) {
        SongHeaderBig(
            track = track,
            coverRoom = coverRoom,
            surfaceWidth = surfaceWidth,
            loadCover = loadCover,
            liked = liked,
            onToggleLike = onToggleLike,
            onLocate = onLocate,
            onNavigateHome = onNavigateHome,
            onOpenSettings = onOpenSettings,
            modifier = modifier,
        )
    } else {
        SongHeaderFolded(
            track = track,
            loadCover = loadCover,
            liked = liked,
            onToggleLike = onToggleLike,
            onShowCover = onShowCover,
            modifier = modifier,
        )
    }
}

@Composable
private fun SongHeaderBig(
    track: Track?,
    coverRoom: Dp,
    surfaceWidth: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onLocate: (() -> Unit)?,
    onNavigateHome: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val clipboard = LocalClipboardManager.current
    val coverHeight = PanelMetrics.coverHeight(coverRoom, surfaceWidth)
    val coverShape = RoundedCornerShape(PanelMetrics.CoverRadius)
    val copyLine = listOfNotNull(
        track?.title?.takeIf { it.isNotBlank() },
        track?.artist?.takeIf { it.isNotBlank() },
        track?.album?.takeIf { it.isNotBlank() },
    ).joinToString(" - ")

    Column(modifier = modifier.fillMaxWidth()) {
        FoliaCover(
            key = track?.coverIdentity(),
            load = { loadTrackCover(track, loadCover, 512) },
            modifier = Modifier
                .fillMaxWidth()
                .height(coverHeight)
                .clip(coverShape),
            contentDescription = track?.title,
            placeholder = sampleCoverFor(track?.albumId),
        )
        Spacer(Modifier.height(PanelMetrics.CoverGap))

        Text(
            text = track?.title ?: "未在播放",
            color = colors.primary,
            fontSize = FoliaType.songTitle,
            lineHeight = FoliaType.songTitleLineHeight,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (copyLine.isNotEmpty()) {
                        Modifier.foliaClickable { clipboard.setText(AnnotatedString(copyLine)) }
                    } else {
                        Modifier
                    },
                ),
        )
        if (!track?.artist.isNullOrBlank()) {
            Spacer(Modifier.height(FoliaSize.panelDockInset))
            Text(
                text = track?.artist.orEmpty(),
                color = colors.textSecondary,
                fontSize = FoliaType.songArtist,
                lineHeight = FoliaType.songArtistLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!track?.album.isNullOrBlank()) {
            Text(
                text = track?.album.orEmpty(),
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.md))
        Row(
            modifier = Modifier.fillMaxWidth().height(FoliaSize.panelAction),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SongActionButton(
                icon = if (liked) FoliaIcons.Favorite else FoliaIcons.FavoriteBorder,
                contentDescription = if (liked) "取消收藏" else "收藏",
                onClick = onToggleLike,
                tint = if (liked) PanelSkins.of(colors.isDark).like else colors.textSecondary,
                container = if (liked) colors.fill else Color.Transparent,
            )
            if (onLocate != null) {
                Spacer(Modifier.width(FoliaSpacing.xs))
                SongActionButton(
                    icon = FoliaIcons.Crosshair,
                    contentDescription = "定位当前曲目",
                    onClick = onLocate,
                )
            }
            Spacer(Modifier.weight(1f))
            SongActionButton(
                icon = FoliaIcons.Home,
                contentDescription = "回到首页",
                onClick = onNavigateHome,
            )
            if (onOpenSettings != null) {
                Spacer(Modifier.width(FoliaSpacing.xs))
                SongActionButton(
                    icon = FoliaIcons.Settings,
                    contentDescription = "设置",
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun SongHeaderFolded(
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onShowCover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(PanelMetrics.FoldedHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(PanelMetrics.FoldedHeight)
                .foliaClickable(onClick = onShowCover),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaCover(
                key = track?.coverIdentity(),
                load = { loadTrackCover(track, loadCover, 160) },
                modifier = Modifier
                    .size(PanelMetrics.FoldedHeight)
                    .clip(RoundedCornerShape(PanelMetrics.FoldedCoverRadius)),
                contentDescription = track?.title,
                placeholder = sampleCoverFor(track?.albumId),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "未在播放",
                    color = colors.primary,
                    fontSize = FoliaType.row,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track?.displaySubtitle ?: "—",
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(FoliaSpacing.xs))
        SongActionButton(
            icon = if (liked) FoliaIcons.Favorite else FoliaIcons.FavoriteBorder,
            contentDescription = if (liked) "取消收藏" else "收藏",
            onClick = onToggleLike,
            tint = if (liked) skin.like else colors.textSecondary,
            container = if (liked) colors.fill else Color.Transparent,
        )
    }
}

/** 面板内 32dp 图标操作钮（sonnet `PanelIconButton`：圆角 8、图标 17；对齐时用 16 的整数 token）。 */
@Composable
private fun SongActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color? = null,
    container: Color = Color.Transparent,
) {
    FoliaIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        size = FoliaSize.panelAction,
        iconSize = FoliaSize.iconButton / 2,
        tint = tint ?: FoliaTheme.colors.textSecondary,
        container = container,
    )
}

/**
 * 在线曲/本地曲封面统一走共享入口（D4）：远端封面地址直接交给 [CoverRepository]（url@size key，
 * 与其它屏共享缓存）；本地曲仍走 `loadCover` → AppCoverLoader → 同一份 CoverRepository。
 */
private suspend fun loadTrackCover(
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    size: Int,
): Bitmap? {
    if (track == null) return null
    return if (!track.coverUrl.isNullOrBlank()) {
        CoverRepository.load(track.albumId, track.coverUrl, size)
    } else {
        loadCover(track.albumId, size)
    }
}

private fun Track.coverIdentity(): Any? = if (!coverUrl.isNullOrBlank()) coverUrl else albumId
