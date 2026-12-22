package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 集合页 Cut-in 信息面板（契约 02 §1.5–§1.6，sonnet `GridView.tsx:1859-2188`）。
 *
 * 位置/动作都是原版的投影：左侧 320dp 玻璃卡（`left-6 top-24 w-80 p-6 rounded-3xl`），
 * 内容自上而下 = 封面 → 标题 → 创建者 → 计数 →（专辑：艺人链接）→ 描述 → 分隔线 → 按钮区。
 *
 * 与 sonnet 的差异只落在**数据可达性**上：本地库没有播放量/订阅状态，故不画对应行；
 * 订阅 / 重扫 / 编辑 / 导出 / 删除这些需要在线或写入链路的按钮，等对应链路（③/④）落地后再挂，
 * 这里不摆假按钮。
 */
@Composable
fun CollectionInfoPanel(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onEnqueue: () -> Unit,
    modifier: Modifier = Modifier,
    /** 专辑页的艺人链接（压歌手页）；null = 不显示链接，只显示名字。 */
    onOpenArtist: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val coverAlbumId = card.coverAlbumId.takeIf { it >= 0 }
        ?: tracks.firstOrNull()?.albumId?.takeIf { it >= 0 }
        ?: -1
    val primaryArtist = tracks.firstOrNull()?.artist?.takeIf { it.isNotBlank() }
    val totalMs = tracks.sumOf { it.durationMs }
    val glass = if (colors.isDark) FoliaPanelColors.glassDark else FoliaPanelColors.glassLight
    val shape = RoundedCornerShape(24.dp)

    Column(
        modifier = modifier
            .widthIn(max = 320.dp)
            .shadow(16.dp, shape)
            .clip(shape)
            .background(glass.copy(alpha = 0.86f))
            .border(
                1.dp,
                if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight,
                shape,
            )
            .verticalScroll(rememberScrollState())
            .padding(FoliaSpacing.lg),
    ) {
        // 封面（aspect-square rounded-2xl mb-4）
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.coverPlaceholder),
        ) {
            if (coverAlbumId >= 0) {
                FoliaCover(
                    key = coverAlbumId,
                    load = { loadCover(coverAlbumId, 512) },
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    contentDescription = card.name,
                )
            }
        }
        Spacer(Modifier.height(FoliaSpacing.md))

        Text(
            text = card.name,
            color = colors.primary,
            fontSize = 20.sp, // text-xl
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        // 创建者行（头像 + 昵称 opacity-60）：本地库只有曲目艺人可用。
        val creator = when (card.type) {
            HomeCardType.ALBUM, HomeCardType.ARTIST -> primaryArtist
            HomeCardType.FOLDER -> "本地文件夹"
            HomeCardType.PLAYLIST -> "本地歌单"
            // 在线歌单不走这个面板（点开是在线歌单页），这里只兜底。
            HomeCardType.ONLINE_PLAYLIST, HomeCardType.ONLINE_ALBUM, HomeCardType.ONLINE_DAILY, HomeCardType.PERSONAL_FM -> ""
            HomeCardType.ALL_SONGS -> "本地资料库"
        }
        if (!creator.isNullOrBlank()) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = creator.take(1),
                        color = colors.primary.copy(alpha = 0.7f),
                        fontSize = FoliaType.tag,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = creator,
                    color = colors.primary.copy(alpha = 0.6f),
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.xs))
        Text(
            text = buildString {
                append(tracks.size)
                append(" 首")
                if (totalMs > 0) {
                    append(" · ")
                    append(formatTime(totalMs))
                }
            },
            color = colors.primary.copy(alpha = 0.4f),
            fontSize = FoliaType.tag,
        )

        // 专辑信息（text-xs opacity-60，艺人可点 → 歌手页）：对齐 GridView.tsx:1955-1969。
        if (card.type == HomeCardType.ALBUM && !primaryArtist.isNullOrBlank()) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                Text(
                    text = "专辑艺人",
                    color = colors.primary.copy(alpha = 0.4f),
                    fontSize = FoliaType.tag,
                )
                Text(
                    text = primaryArtist,
                    color = colors.primary.copy(alpha = 0.75f),
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (onOpenArtist != null) TextDecoration.Underline else null,
                    modifier = if (onOpenArtist != null) {
                        Modifier.foliaClickable(onClick = onOpenArtist)
                    } else {
                        Modifier
                    },
                )
            }
        }

        // 描述（text-xs opacity-65 max-h-40 overflow-y-auto）
        val description = card.description.takeIf { it.isNotBlank() && it != card.name }
        if (description != null) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(
                text = description,
                color = colors.primary.copy(alpha = 0.65f),
                fontSize = FoliaType.tag,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(max = 160.dp),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.md))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.primary.copy(alpha = 0.12f)),
        )
        Spacer(Modifier.height(FoliaSpacing.md))

        // 主按钮行：播放全部（flex-1）+ 随机（右半）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.primary)
                    .foliaClickable(onClick = onPlayAll)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = FoliaIcons.PlayArrow,
                    contentDescription = null,
                    tint = colors.background,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(FoliaSpacing.xs))
                Text(
                    text = "播放全部",
                    color = colors.background,
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.size(FoliaSpacing.sm))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.1f))
                    .foliaClickable(onClick = onShuffleAll)
                    .padding(10.dp),
            ) {
                Icon(
                    imageVector = FoliaIcons.Shuffle,
                    contentDescription = "随机播放",
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.primary.copy(alpha = 0.10f))
                .foliaClickable(onClick = onEnqueue)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "加入队列",
                color = colors.primary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
