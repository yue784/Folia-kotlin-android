package dev.folia.player.ui.feature.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.state.home.HomeCard
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 首页网格卡片（Grid3DSlider.tsx:836-885 逐条对应）。
 *
 * 两种样式（PC 设置项 grid3dCardStyle，默认 card）：
 *  - card（polaroid，默认）：rounded-xl 边框卡，内嵌圆角封面 + 粗体标题 + 半透明副标题；
 *  - image：整面封面 rounded-2xl，焦点卡 2px 白描边（ring-2 ring-white/30）。
 *
 * 无封面时显示半透明唱片图标（PC Disc 64px opacity-20）。纯组合组件，无 Canvas。
 */

/** 卡片封面：按 [HomeCard.coverAlbumId] 异步加载；无封面显示唱片占位（对齐 PC 无 coverUrl 分支）。 */
@Composable
private fun CardCover(
    card: HomeCard,
    loadCover: suspend (Long, Int) -> Bitmap?,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = card.coverUrl,
        key2 = card.coverAlbumId,
    ) {
        value = when {
            // 在线歌单没有本地专辑：封面只有远端地址。
            !card.coverUrl.isNullOrBlank() -> RemoteCoverLoader.load(card.coverUrl, 256)
            card.coverAlbumId >= 0 -> loadCover(card.coverAlbumId, 256)
            else -> null
        }
    }
    Box(modifier = modifier) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = card.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxSize().background(FoliaTheme.colors.coverPlaceholder), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = FoliaIcons.Album,
                    contentDescription = null,
                    tint = FoliaTheme.colors.primary.copy(alpha = 0.2f),
                    modifier = Modifier.size(64.dp),
                )
            }
        }
    }
}

/** card（polaroid）样式卡：宽 = coverSize，内部封面正方形 + 文本区。 */
@Composable
fun GridCard(
    card: HomeCard,
    coverSize: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    modifier: Modifier = Modifier,
    /** 正在播放（契约 21 号 §4.3）：2dp 强调色描边 + 内发光，替代普通发丝线。 */
    isCurrent: Boolean = false,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            .width(coverSize)
            .clip(RoundedCornerShape(FoliaRadius.xl))
            .border(
                width = if (isCurrent) 2.dp else 1.dp,
                color = if (isCurrent) colors.accent else colors.line2,
                shape = RoundedCornerShape(FoliaRadius.xl),
            )
            .background(
                if (isCurrent) {
                    Brush.horizontalGradient(
                        0f to colors.accent.copy(alpha = 0.14f),
                        0.2f to Color.Transparent,
                    )
                } else {
                    Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                },
            )
            .padding(16.dp),
    ) {
        CardCover(
            card = card,
            loadCover = loadCover,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(FoliaRadius.lg)),
        )
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                text = card.name,
                color = colors.primary,
                fontSize = FoliaType.cardTitle,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.description.isNotEmpty()) {
                Text(
                    text = card.description,
                    color = colors.primary.copy(alpha = 0.5f),
                    fontSize = FoliaType.cardSubtitle,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
