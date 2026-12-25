package dev.folia.player.ui.feature.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.home.homeDisplayName
import dev.folia.player.state.home.homeSecondaryText
import dev.folia.player.state.home.homeSummaryText
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 网格首页卡片（major `Grid3DSlider.tsx:836-885` 的两种样式，逐条对齐）：
 *
 * - [GridCardStyle.Card]（默认，相纸卡）：rounded-xl + 1dp 边框 + bg 95% 底，`p-4`；封面 aspect-square
 *   rounded-lg `mb-4`；标题 text-sm bold truncate；副文本 text-xs 50%（文件夹路径可两行）；摘要 text-[10px] 45% 两行。
 * - [GridCardStyle.Image]：整面封面 aspect-square rounded-2xl；焦点 2px ring-white/30；无文字区。
 *
 * 无封面显示 Disc 占位（opacity 20%）。`compact` 是安卓高度不足时的比例缩小档：
 * `p-2`、标题 13sp、副文本单行、无摘要（fit 计算见 GridSlider）。
 * 触控与点击在 GridSlider 的卡片项上（整卡可点），这里只画外观。
 */
enum class GridCardStyle {
    Card,
    Image,
    ;

    companion object {
        /** 设置 `grid3d_card_style`：只有显式 `image` 才走图片样式，无值 / 其他按 major 出厂 `card`。 */
        fun fromSetting(value: String?): GridCardStyle = if (value == "image") Image else Card
    }
}

/** 封面加载：远端 URL 优先，本地卡走曲库封面；都没有时显示 Disc 占位。 */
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
            // 在线歌单 / 在线专辑没有本地专辑：封面只有远端地址。
            !card.coverUrl.isNullOrBlank() -> RemoteCoverLoader.load(card.coverUrl, COVER_LOAD_PX)
            card.coverAlbumId >= 0 -> loadCover(card.coverAlbumId, COVER_LOAD_PX)
            else -> null
        }
    }
    Box(
        modifier = modifier.background(FoliaTheme.colors.coverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = card.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = FoliaIcons.Album,
                contentDescription = null,
                tint = FoliaTheme.colors.primary.copy(alpha = 0.2f),
                modifier = Modifier.size(64.dp),
            )
        }
    }
}

/** 宽度固定为 [coverSize]（卡片与 image 样式同宽，滑轨的居中/间距都按它算）。 */
@Composable
fun GridCard(
    card: HomeCard,
    coverSize: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    style: GridCardStyle,
    modifier: Modifier = Modifier,
    /** 安卓窄/矮视口的比例缩小档（p-2、标题 13sp、副文本单行、无摘要）。 */
    compact: Boolean = false,
    /** 紧凑档是否还显示副文本（极矮时只留标题，cover 才不会被压没）。 */
    showSecondary: Boolean = true,
    /** image 样式焦点卡：2px ring-white/30（major `ring-2 ring-white/30`）。 */
    focused: Boolean = false,
) {
    when (style) {
        GridCardStyle.Image -> ImageStyleCard(card, coverSize, loadCover, focused, modifier)
        GridCardStyle.Card -> PolaroidStyleCard(card, coverSize, loadCover, compact, showSecondary, modifier)
    }
}

@Composable
private fun ImageStyleCard(
    card: HomeCard,
    coverSize: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    focused: Boolean,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .width(coverSize)
            .height(coverSize)
            .shadow(elevation = 18.dp, shape = shape, clip = false)
            .clip(shape)
            .background(FoliaTheme.colors.coverPlaceholder)
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .then(
                if (focused) {
                    Modifier.border(2.dp, Color.White.copy(alpha = 0.30f), shape)
                } else {
                    Modifier
                },
            ),
    ) {
        CardCover(
            card = card,
            loadCover = loadCover,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PolaroidStyleCard(
    card: HomeCard,
    coverSize: Dp,
    loadCover: suspend (Long, Int) -> Bitmap?,
    compact: Boolean,
    showSecondary: Boolean,
    modifier: Modifier,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val horizontalPadding = if (compact) 8.dp else 16.dp
    // major：封面 mb-4（16）+ 文字区 pt-2（8）= 24；安卓紧凑档合并为 8。
    val coverToTextGap = if (compact) 8.dp else 16.dp
    val displayName = card.homeDisplayName()
    val secondary = card.homeSecondaryText()
    val summary = if (compact) "" else card.homeSummaryText()
    val isFolder = card.type == HomeCardType.FOLDER || card.type == HomeCardType.ALL_SONGS

    Column(
        modifier = modifier
            .width(coverSize)
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .border(1.dp, colors.primary.copy(alpha = 0.08f), shape)
            .background(colors.background.copy(alpha = 0.95f))
            .padding(horizontal = horizontalPadding, vertical = horizontalPadding),
    ) {
        CardCover(
            card = card,
            loadCover = loadCover,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(colors.coverPlaceholder),
        )
        Spacer(Modifier.height(coverToTextGap))
        Column(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 8.dp)) {
            Text(
                text = displayName,
                color = colors.primary,
                fontSize = if (compact) 13.sp else FoliaType.cardTitle,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (showSecondary && secondary.isNotEmpty()) {
                Text(
                    text = secondary,
                    color = colors.primary.copy(alpha = 0.5f),
                    fontSize = if (compact) 11.sp else FoliaType.cardSubtitle,
                    lineHeight = if (compact) 14.sp else 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = if (compact) 1 else if (isFolder) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 4.dp),
                )
            }
            if (summary.isNotEmpty()) {
                Text(
                    text = summary,
                    color = colors.primary.copy(alpha = 0.45f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }
}

/** 卡片封面按 512px 取（major 取 `getSizedCoverUrl(coverUrl, coverSize)`；首页最大封面 360dp）。 */
private const val COVER_LOAD_PX = 512
