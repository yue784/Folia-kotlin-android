package dev.folia.player.ui.screen.lattice

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.AlbumPalette
import dev.folia.domain.model.FoliaTheme
import dev.folia.domain.model.FontStyle
import dev.folia.domain.model.Track
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier

/** 队列墙上的一张海报：一行队列对应一张（当前曲目标为 NOW）。 */
enum class LatticeTileSection { NOW, PLAYED, UPCOMING }

@Immutable
data class LatticeTileUi(
    val id: String,
    val queueIndex: Int,
    val section: LatticeTileSection,
    val track: Track,
    val title: String,
    val artist: String,
    val coverUrl: String?,
) {
    val albumId: Long get() = track.albumId
    val durationMs: Long get() = track.durationMs
    val isNow: Boolean get() = section == LatticeTileSection.NOW
}

/** 当前曲在队列里的位置：优先用播放器给的 queueIndex，同 id 重复时不会指错。 */
fun resolveQueueIndex(queue: List<Track>, currentTrack: Track?, queueIndex: Int): Int {
    if (currentTrack == null) return -1
    if (queueIndex in queue.indices && queue[queueIndex].id == currentTrack.id) return queueIndex
    return queue.indexOfFirst { it.id == currentTrack.id }
}

fun buildLatticeTiles(queue: List<Track>, currentIndex: Int): List<LatticeTileUi> =
    queue.mapIndexed { index, track ->
        val section = when {
            currentIndex < 0 -> LatticeTileSection.UPCOMING
            index == currentIndex -> LatticeTileSection.NOW
            index < currentIndex -> LatticeTileSection.PLAYED
            else -> LatticeTileSection.UPCOMING
        }
        LatticeTileUi(
            id = track.id,
            queueIndex = index,
            section = section,
            track = track,
            title = track.title.ifBlank { "Unknown" },
            artist = track.artist.ifBlank { track.album.ifBlank { "Unknown artist" } },
            coverUrl = track.coverUrl,
        )
    }

/** 卡片/控件统一的弹簧：major `WALL_REFLOW_SPRING`（300 / 34 / mass 1）。 */
const val LATTICE_REFLOW_STIFFNESS = 300f
const val LATTICE_REFLOW_DAMPING_RATIO = 0.981f

/** 折线缓动（供标题/细节入场等短动画）。 */
fun easeOutCubic(t: Float): Float = 1f - (1f - t).let { it * it * it }

val LatticeEaseOut: Easing = Easing { t -> 1f - (1f - t).let { it * it * it } }

/** major `clamp`。 */
fun clampF(value: Float, low: Float, high: Float): Float = min(high, max(low, value))

/** 无封面时的按 id 稳定渐变（hue = 字符和 % 360，145° 斜向）。 */
fun fallbackCoverBrushColors(id: String): Pair<Color, Color> {
    var sum = 0
    for (ch in id) sum += ch.code
    val hue = (sum and Int.MAX_VALUE) % 360
    return Color.hsl(hue.toFloat(), 0.68f, 0.58f) to
        Color.hsl(((hue + 52) % 360).toFloat(), 0.62f, 0.18f)
}

/** major `fallbackTint`：背面取样前的兜底色。 */
fun fallbackRadioTint(id: String): Color {
    var sum = 0
    for (ch in id) sum += ch.code
    val hue = (sum and Int.MAX_VALUE) % 360
    return Color.hsl(hue.toFloat(), 0.52f, 0.40f)
}

/** 把 domain 主题的 ARGB Long 转 Compose Color。 */
fun Long.toComposeColor(): Color = Color(this)

fun FontStyle.toComposeFontFamily(): FontFamily = when (this) {
    FontStyle.SANS -> FontFamily.SansSerif
    FontStyle.SERIF -> FontFamily.Serif
    FontStyle.MONO -> FontFamily.Monospace
}

fun FontStyle.toComposeFontStyle(): ComposeFontStyle = ComposeFontStyle.Normal

/** CSS px（≈ dp）转 Compose sp：抵消系统字体缩放，让画面尺寸与布局预算一致。 */
fun cssPxToSp(px: Float, density: Density): androidx.compose.ui.unit.TextUnit =
    with(density) { (px / fontScale).sp }

fun themeFontFamily(theme: FoliaTheme): FontFamily = theme.fontStyle.toComposeFontFamily()

/**
 * 标题 3 行拟合（对齐 major `fitSettledTitle`）：
 * 放得下就原文；放不下就按字素前缀 + `…` 找到最多能放下的前缀。
 */
fun fitTitleText(
    text: String,
    style: TextStyle,
    maxLines: Int,
    maxWidthPx: Float,
    measurer: TextMeasurer,
): String {
    if (text.isEmpty()) return text
    val width = max(1, maxWidthPx.roundToInt())
    fun fits(candidate: String): Boolean {
        val result = measurer.measure(
            text = candidate,
            style = style,
            overflow = TextOverflow.Clip,
            maxLines = maxLines,
            constraints = Constraints(maxWidth = width),
        )
        return result.lineCount <= maxLines && !result.hasVisualOverflow
    }
    if (!fits(text)) {
        // 先看看去掉多余字符后自然行数；截断一定比原文短，所以二分/线性都能收敛。
        val graphemes = dev.folia.domain.lyrics.style.LatticeLyricsMath.splitGraphemes(text)
        if (graphemes.size > 1) {
            var best = ""
            var low = 1
            var high = graphemes.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val candidate = graphemes.subList(0, mid).joinToString("").trimEnd() + "…"
                if (fits(candidate)) {
                    best = candidate
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            if (best.isNotEmpty()) return best
        }
        // 单字也放不下：交给 ellipsis 兜底。
        return graphemes.first().trimEnd() + "…"
    }
    return text
}

/** 卡片文字是否显示 `…` 由 Text 的 overflow 处理；这里只提供拟合后的串。 */

data class CoverSample(
    val color: Color?,
    val veil: ImageBitmap?,
)

/** 电台卡封面取样缓存（major `useRadioCoverTint` 的 96px 取样 + 12px 面纱）。 */
object LatticeCoverSamples {
    private const val MAX_REMEMBERED = 200
    private const val VEIL_SIZE = 12
    private val cache = object : LinkedHashMap<String, CoverSample>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverSample>?): Boolean =
            size > MAX_REMEMBERED
    }

    fun get(key: String): CoverSample? = synchronized(cache) { cache[key] }

    fun sample(key: String, bitmap: Bitmap?): CoverSample {
        if (bitmap == null) return CoverSample(null, null)
        synchronized(cache) { cache[key] }?.let { return it }
        val result = runCatching { buildSample(bitmap) }.getOrDefault(CoverSample(null, null))
        synchronized(cache) { cache[key] = result }
        return result
    }

    private fun buildSample(bitmap: Bitmap): CoverSample {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return CoverSample(null, null)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val hex = AlbumPalette.extractThemeColors(pixels, 1).firstOrNull()
        val color = hex?.let { parseHexColor(it) }

        val veil = Bitmap.createBitmap(VEIL_SIZE, VEIL_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(veil)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix().apply {
                    setSaturation(0.55f)
                    postConcat(ColorMatrix().apply { setScale(0.85f, 0.85f, 0.85f, 1f) })
                },
            )
        }
        canvas.drawBitmap(
            bitmap,
            null,
            android.graphics.Rect(0, 0, VEIL_SIZE, VEIL_SIZE),
            paint,
        )
        return CoverSample(color, veil.asImageBitmap())
    }

    private fun parseHexColor(hex: String): Color? {
        val raw = hex.removePrefix("#")
        if (raw.length != 6 && raw.length != 8) return null
        val value = raw.toLongOrNull(16) ?: return null
        val argb = if (raw.length == 6) 0xFF000000L or value else value
        return Color(argb.toInt())
    }
}

@Composable
fun rememberCoverSample(key: String, bitmap: Bitmap?): CoverSample? {
    return remember(key, bitmap) {
        if (bitmap == null) null else LatticeCoverSamples.sample(key, bitmap)
    }
}

/** 颜色混合（sRGB，与 CSS color-mix 近似）。 */
fun mixColor(from: Color, to: Color, amount: Float, alpha: Float = 1f): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = (from.alpha + (to.alpha - from.alpha) * t) * alpha,
    )
}

fun Color.withAlpha(alpha: Float): Color = copy(alpha = alpha.coerceIn(0f, 1f))

fun parseTintHex(text: String?, fallback: Color): Color {
    val raw = text?.trim()?.removePrefix("#") ?: return fallback
    if (raw.length != 6 && raw.length != 8) return fallback
    val value = raw.toLongOrNull(16) ?: return fallback
    val argb = if (raw.length == 6) 0xFF000000L or value else value
    return Color(argb.toInt())
}

fun Int.toColor(): Color = Color(this)
