package dev.folia.player.ui.feature.playerpanel

import android.graphics.Bitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 面板顶部歌曲头（对齐 major `shell/SongHeader.tsx` + `SongActions.tsx`）：
 *
 * - 封面页签：大封面（`clamp(96, room − 下方预留, 整宽)`，圆角 10，1px 内描边；无封面画 `Disc 40`）
 *   + 标题 18/26 semibold（可点复制 `歌名 - 歌手 - 专辑`）+ 艺人 13/20 t2 + 专辑 12/18 t3
 *   + 操作行（32 高）：红心（实心心形，点亮色 `like`，实底）/ 可选定位 / Home / 可选 Settings（图标均 17）；
 * - 其他页签：折叠成 48dp 一行：48 小封面（无封面 `Disc 20`）、标题 14/20 semibold、艺人 12/18 t2、
 *   右侧心形 32；点这一行回到封面页签。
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
    val skin = PanelSkins.of(colors.isDark)
    val clipboard = LocalClipboardManager.current
    val coverHeight = PanelMetrics.coverHeight(coverRoom, surfaceWidth)
    val coverShape = RoundedCornerShape(PanelMetrics.CoverRadius)
    val copyLine = listOfNotNull(
        track?.title?.takeIf { it.isNotBlank() },
        track?.artist?.takeIf { it.isNotBlank() },
        track?.album?.takeIf { it.isNotBlank() },
    ).joinToString(" - ")

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(coverHeight)
                .clip(coverShape)
                .border(1.dp, colors.line, coverShape),
        ) {
            FoliaCover(
                key = track?.coverIdentity(),
                load = { loadTrackCover(track, loadCover, 512) },
                modifier = Modifier.fillMaxWidth().height(coverHeight),
                contentDescription = track?.title,
                placeholder = colors.fill,
                placeholderContent = {
                    Icon(
                        imageVector = FoliaIcons.Disc,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(40.dp),
                    )
                },
            )
        }
        Spacer(Modifier.height(PanelMetrics.CoverGap))

        Text(
            text = track?.title ?: "未在播放",
            color = colors.primary,
            fontSize = 18.sp,
            lineHeight = 26.sp,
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
            Text(
                text = track?.artist.orEmpty(),
                color = colors.textSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!track?.album.isNullOrBlank()) {
            Text(
                text = track?.album.orEmpty(),
                color = colors.textTertiary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PanelIconButton(
                icon = if (liked) FoliaIcons.FavoriteFilled else FoliaIcons.FavoriteBorder,
                contentDescription = if (liked) "取消收藏" else "收藏",
                onClick = onToggleLike,
                filled = true,
                size = PanelSize.m,
                iconSize = 17.dp,
                tint = if (liked) skin.like else null,
            )
            if (onLocate != null) {
                PanelIconButton(
                    icon = FoliaIcons.Crosshair,
                    contentDescription = "定位当前曲目",
                    onClick = onLocate,
                    size = PanelSize.m,
                    iconSize = 17.dp,
                )
            }
            Spacer(Modifier.weight(1f))
            PanelIconButton(
                icon = FoliaIcons.Home,
                contentDescription = "回到首页",
                onClick = onNavigateHome,
                size = PanelSize.m,
                iconSize = 17.dp,
            )
            if (onOpenSettings != null) {
                PanelIconButton(
                    icon = FoliaIcons.Settings,
                    contentDescription = "设置",
                    onClick = onOpenSettings,
                    size = PanelSize.m,
                    iconSize = 17.dp,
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
            Box(
                modifier = Modifier
                    .size(PanelMetrics.FoldedHeight)
                    .clip(RoundedCornerShape(PanelMetrics.FoldedCoverRadius))
                    .border(1.dp, colors.line, RoundedCornerShape(PanelMetrics.FoldedCoverRadius)),
            ) {
                FoliaCover(
                    key = track?.coverIdentity(),
                    load = { loadTrackCover(track, loadCover, 160) },
                    modifier = Modifier.size(PanelMetrics.FoldedHeight),
                    contentDescription = track?.title,
                    placeholder = colors.fill,
                    placeholderContent = {
                        Icon(
                            imageVector = FoliaIcons.Disc,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "未在播放",
                    color = colors.primary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track?.artist.orEmpty(),
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PanelIconButton(
            icon = if (liked) FoliaIcons.FavoriteFilled else FoliaIcons.FavoriteBorder,
            contentDescription = if (liked) "取消收藏" else "收藏",
            onClick = onToggleLike,
            filled = false,
            size = PanelSize.m,
            iconSize = 17.dp,
            tint = if (liked) skin.like else null,
        )
    }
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
