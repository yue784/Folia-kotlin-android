package dev.folia.player.ui.screen.lattice

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.CancellationException

/**
 * 取封面：在线曲优先直接用 [coverUrl]（与 Bravais / 播放页同一条 [CoverRepository] 通道）：
 * 只靠合成 `albumId` 时，进程重启后从历史/恢复队列重建的曲目可能没在
 * [dev.folia.player.integration.OnlineCoverStore] 登记过，整面墙就取不到封面。
 */
@Composable
fun rememberLoadedCover(
    albumId: Long,
    coverUrl: String?,
    sizePx: Int,
    loadCover: (suspend (Long, Int) -> Bitmap?)? = null,
): State<Bitmap?> {
    val url = coverUrl?.takeIf { it.isNotBlank() }
    val loader = rememberUpdatedState(loadCover)
    return produceState<Bitmap?>(initialValue = null, key1 = albumId, key2 = url, key3 = sizePx) {
        value = if (url == null && albumId < 0) {
            null
        } else {
            try {
                val custom = loader.value
                when {
                    url != null -> CoverRepository.load(albumId, url, sizePx)
                    custom != null -> custom(albumId, sizePx)
                    else -> CoverRepository.load(albumId, sizePx)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/** 封面 / 无封面渐变底（`FoliaCover` 的轻量版本，允许调用方自己拿 bitmap 做取样）。 */
@Composable
fun LatticeCoverImage(
    bitmap: Bitmap?,
    fallbackId: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        val (a, b) = fallbackCoverBrushColors(fallbackId)
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(a, b))),
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** 文案块：标题 3 行拟合 + 歌手；radio 展开时 1 行 22px。 */
@Composable
fun PosterCopy(
    title: String,
    artist: String,
    rectWidth: Float,
    viewportWidth: Float,
    expanded: Boolean,
    radio: Boolean,
    textMeasurer: TextMeasurer,
    modifier: Modifier = Modifier,
    titleFontWeight: Int = 800,
) {
    val density = LocalDensity.current
    val colors = FoliaTheme.colors
    val widest = when {
        radio && expanded -> rectWidth
        expanded -> (rectWidth - 64f) * 0.76f
        else -> rectWidth - 34f
    }.coerceAtLeast(1f)
    val fontSizePx: Float
    val lineHeightRatio: Float
    val maxLines: Int
    val titleMaxWidthPx: Float
    when {
        radio && expanded -> {
            fontSizePx = 22f
            lineHeightRatio = 1.2f
            maxLines = 1
            titleMaxWidthPx = widest
        }
        expanded -> {
            fontSizePx = if (viewportWidth <= 640f) 44f else clampF(viewportWidth * 0.06f, 48f, 82f)
            lineHeightRatio = 0.95f
            maxLines = 3
            titleMaxWidthPx = widest
        }
        else -> {
            fontSizePx = clampF(viewportWidth * 0.02f, 22f, 36f)
            lineHeightRatio = 0.96f
            maxLines = 3
            titleMaxWidthPx = widest
        }
    }
    val fsSp = cssPxToSp(fontSizePx, density)
    val lhSp = cssPxToSp(fontSizePx * lineHeightRatio, density)
    val style = TextStyle(
        fontSize = fsSp,
        lineHeight = lhSp,
        fontWeight = FontWeight(titleFontWeight.coerceIn(100, 900)),
        fontFamily = FontFamily.SansSerif,
        letterSpacing = cssPxToSp(-0.045f * fontSizePx, density),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
    val fitted = remember(title, fontSizePx, titleMaxWidthPx, expanded, radio) {
        fitTitleText(
            text = title,
            style = style,
            maxLines = maxLines,
            maxWidthPx = titleMaxWidthPx * density.density,
            measurer = textMeasurer,
        )
    }
    val artistSizePx = when {
        radio && expanded -> 13f
        radio -> 13f
        expanded -> 17f
        else -> 13f
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = fitted,
            color = colors.primary,
            fontSize = fsSp,
            lineHeight = lhSp,
            fontWeight = FontWeight(titleFontWeight.coerceIn(100, 900)),
            fontFamily = FontFamily.SansSerif,
            letterSpacing = cssPxToSp(-0.045f * fontSizePx, density),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(if (expanded && !radio) 0.76f else 1f),
        )
        Spacer(Modifier.height(if (expanded && !radio) 7.dp else 2.dp))
        Text(
            text = artist,
            color = colors.primary.copy(alpha = 0.78f),
            fontSize = cssPxToSp(artistSizePx, density),
            fontWeight = FontWeight(650),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
