package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 歌手页的左侧切入信息面板（对应 major `ArtistGridInfoCutInPanel.tsx`）：
 * 圆角 24 的玻璃面板，标题 + 关闭钮、方形封面、统计（N 首歌 • M 张专辑）、简介。
 *
 * - 宽 320dp（major `w-80`）；窄屏由调用方按 `视口宽 − 32` 收窄，不固定 320dp 盖满整屏；
 * - 高度由调用方按 `视口高 − 顶部让位 − 底部安全区` 约束（`fillMaxHeight`），内容可滚动，
 *   横屏也不会把封面/简介挤出屏外；
 * - major 底部的「编辑歌手实体」需要本地实体记录，本端本地库是 MediaStore 直读聚合，
 *   没有可编辑实体 —— 该按钮不画（记录在差异里）。
 */
@Composable
internal fun GridArtistInfoPanel(
    visible: Boolean,
    artistName: String,
    coverAlbumId: Long,
    loadCover: suspend (Long, Int) -> Bitmap?,
    trackCount: Int?,
    albumCount: Int?,
    description: String,
    panelWidth: Dp,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(24.dp)
    val stats = buildList {
        if (trackCount != null) add("$trackCount 首歌")
        if (albumCount != null) add("$albumCount 张专辑")
    }.joinToString(" • ")

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(FoliaMotion.unfoldMs)) +
            slideInHorizontally(tween(FoliaMotion.unfoldMs)) { -it / 3 },
        exit = fadeOut(tween(FoliaMotion.fastMs)) +
            slideOutHorizontally(tween(FoliaMotion.fastMs)) { -it / 3 },
    ) {
        Column(
            modifier = Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .clip(shape)
                .background(colors.card.copy(alpha = if (colors.isDark) 0.82f else 0.90f))
                .border(1.dp, colors.line2, shape)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            // `mb-4 flex items-center justify-between gap-2`：名称 + 关闭圆钮。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = artistName,
                    color = colors.primary,
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FoliaCircleIconButton(
                    icon = FoliaIcons.Close,
                    contentDescription = "关闭",
                    onClick = onClose,
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = colors.textSecondary,
                )
            }
            Spacer(Modifier.height(8.dp))

            // `aspect-square w-full rounded-2xl`：封面或占位唱片。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceVariant.copy(alpha = 0.20f)),
            ) {
                if (coverAlbumId >= 0) {
                    FoliaCover(
                        key = "artist-info-$coverAlbumId",
                        load = { loadCover(coverAlbumId, 512) },
                        contentDescription = artistName,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = FoliaIcons.Album,
                        contentDescription = null,
                        tint = colors.primary.copy(alpha = 0.20f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(64.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            // `space-y-3`：统计行 + 简介。
            if (stats.isNotBlank()) {
                Text(
                    text = stats,
                    color = colors.primary.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (description.isNotBlank()) {
                if (stats.isNotBlank()) Spacer(Modifier.height(12.dp))
                Text(
                    text = description,
                    color = colors.primary.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}
