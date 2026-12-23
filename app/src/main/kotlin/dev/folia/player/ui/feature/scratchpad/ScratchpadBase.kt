package dev.folia.player.ui.feature.scratchpad

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Music2
import com.composables.icons.lucide.Play
import dev.folia.domain.model.Track
import java.util.Calendar
import java.util.Random
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** 封面加载口（宿主提供：在线走 RemoteCoverLoader，本地走 player.loadCover）。 */
val LocalScratchpadCoverLoader = compositionLocalOf<suspend (Track, Int) -> Bitmap?> { { _, _ -> null } }

/** 接下来要放的几首歌（信息条装饰用它们的封面裁成几何体）。 */
val LocalScratchpadUpcoming = compositionLocalOf<List<Track>> { emptyList() }

/** 是否触屏环境（触屏上按钮常驻，方便点）。 */
val LocalScratchpadTouch = compositionLocalOf { true }

val LocalScratchpadReducedMotion = compositionLocalOf { false }

// ---------------------------------------------------------------------------
// 交互小工具
// ---------------------------------------------------------------------------

/** 悬停状态 + 交互源：`hoverable` 与 `clickable` 共用一个源。 */
@Composable
fun rememberHoverState(): Pair<MutableInteractionSource, State<Boolean>> {
    val source = remember { MutableInteractionSource() }
    val hovered = source.collectIsHoveredAsState()
    return source to hovered
}

@Composable
fun Modifier.scratchClickable(
    enabled: Boolean = true,
    interaction: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier {
    val source = interaction ?: remember { MutableInteractionSource() }
    return this.hoverable(source).clickable(source, indication = null, enabled = enabled, onClick = onClick)
}

@Composable
fun Modifier.hoverSource(source: MutableInteractionSource): Modifier = this.hoverable(source)

// ---------------------------------------------------------------------------
// 几何体
// ---------------------------------------------------------------------------

/** 几何体在 size×size 里的多边形（与 major `scratchpadShapePolygons` 一致）。 */
fun scratchpadShapePolygons(kind: ScratchpadShapeKind, size: Float): List<List<Offset>> {
    return when (kind) {
        ScratchpadShapeKind.CIRCLE -> {
            val r = size / 2f
            listOf((0 until 36).map { k ->
                val angle = (k / 36.0) * Math.PI * 2.0
                Offset(r + r * cos(angle).toFloat(), r + r * sin(angle).toFloat())
            })
        }
        ScratchpadShapeKind.TRI -> listOf(listOf(Offset(size / 2f, 0f), Offset(size, size), Offset(0f, size)))
        ScratchpadShapeKind.BRACKET -> {
            val stroke = size * 0.2f
            val arm = size * 0.56f
            val leg = size * 0.72f
            listOf(
                listOf(Offset(0f, 0f), Offset(arm, 0f), Offset(arm, stroke), Offset(stroke, stroke), Offset(stroke, leg), Offset(0f, leg)),
                listOf(Offset(size, size), Offset(size - arm, size), Offset(size - arm, size - stroke), Offset(size - stroke, size - stroke), Offset(size - stroke, size - leg), Offset(size, size - leg)),
            )
        }
        ScratchpadShapeKind.CHEV -> {
            val thickness = size * 0.22f
            val width = size * 0.56f
            fun chevron(dx: Float): List<Offset> = listOf(
                Offset(dx, 0f), Offset(dx + thickness, 0f), Offset(dx + width, size / 2f),
                Offset(dx + thickness, size), Offset(dx, size), Offset(dx + width - thickness, size / 2f),
            )
            listOf(chevron(0f), chevron(size - width))
        }
    }
}

fun scratchpadShapePath(kind: ScratchpadShapeKind, size: Float): Path {
    val path = Path()
    for (polygon in scratchpadShapePolygons(kind, size)) {
        if (polygon.isEmpty()) continue
        path.moveTo(polygon[0].x, polygon[0].y)
        for (i in 1 until polygon.size) path.lineTo(polygon[i].x, polygon[i].y)
        path.close()
    }
    return path
}

/** 把内容裁成某个几何体（封面装饰、图片用）。 */
fun scratchpadShapeClip(kind: ScratchpadShapeKind, sizePx: Float) = GenericShape { _, _ ->
    val s = sizePx
    for (polygon in scratchpadShapePolygons(kind, s)) {
        if (polygon.isEmpty()) continue
        moveTo(polygon[0].x, polygon[0].y)
        for (i in 1 until polygon.size) lineTo(polygon[i].x, polygon[i].y)
        close()
    }
}

@Composable
fun ScratchpadShapeIcon(
    kind: ScratchpadShapeKind,
    size: Dp,
    fill: Color,
    modifier: Modifier = Modifier,
    stroke: Color? = null,
    strokeWidth: Dp = 0.dp,
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val path = scratchpadShapePath(kind, s)
        drawPath(path, color = fill)
        val strokePx = strokeWidth.toPx()
        if (stroke != null && strokePx > 0f) {
            drawPath(path, color = stroke, style = Stroke(width = strokePx))
        }
    }
}

/** 斜块（skewX(-14deg)）的矩形底色：外框是 w×h，底边向左斜出 h*tan14°。 */
fun skewBlockPath(w: Float, h: Float): Path {
    val slant = tan(Math.toRadians(14.0)).toFloat() * h
    return Path().apply {
        moveTo(slant, 0f)
        lineTo(w + slant, 0f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
}

// ---------------------------------------------------------------------------
// 封面
// ---------------------------------------------------------------------------

private val SepiaFilter: ColorFilter by lazy {
    val sat = android.graphics.ColorMatrix().apply { setSaturation(0.7f) }
    val sepia = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
    val mixed = FloatArray(20) { i -> sat.array[i] * 0.58f + sepia[i] * 0.42f }
    val contrast = 0.92f
    val brightness = 0.96f
    val out = FloatArray(20) { i ->
        val value = mixed[i]
        if (i < 15 && i % 5 != 4) value * contrast else value
    }
    for (row in 0 until 3) out[row * 5 + 4] = 128f * (1f - contrast) + (brightness - 1f) * 255f
    ColorFilter.colorMatrix(ColorMatrix(out))
}

@Composable
fun ScratchpadCover(
    track: Track,
    sizePx: Int,
    modifier: Modifier = Modifier,
    sepia: Boolean = false,
    placeholderSize: Dp = 16.dp,
) {
    val loader = LocalScratchpadCoverLoader.current
    val bitmap by produceState<Bitmap?>(initialValue = null, track.id, track.coverUrl, track.albumId, sizePx) {
        value = runCatching { loader(track, sizePx) }.getOrNull()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = if (sepia) SepiaFilter else null,
            )
        } else {
            Icon(
                imageVector = Lucide.Music2,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(placeholderSize).alpha(0.5f),
            )
        }
    }
}

/** 播放钮（卡片封面上的米白圆钮 / 展开整页的方角纸钮）。 */
@Composable
fun ScratchpadPlayButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    iconSize: Dp = 13.dp,
    background: Color = Color.White.copy(alpha = 0.92f),
    tint: Color = Color.Black.copy(alpha = 0.85f),
    corner: Dp = size / 2,
) {
    Box(
        modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(corner))
            .background(background)
            .scratchClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

// ---------------------------------------------------------------------------
// 问候
// ---------------------------------------------------------------------------

@Composable
fun ScratchpadGreeting(
    long: Boolean,
    headline: Boolean = false,
    fontSize: Dp? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ScratchpadTheme.colors
    val now = remember { System.currentTimeMillis() }
    val hour = remember(now) {
        Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    }
    val slot = remember(now) { greetingSlotOf(hour) }
    val variantSeed = remember(now) { Random().nextInt(1000) }
    var text by remember(slot) {
        val list = (if (long) ScratchpadStrings.greetingLong else ScratchpadStrings.greetingShort).getValue(slot)
        mutableStateOf(list[variantSeed % list.size])
    }
    LaunchedEffect(slot) {
        // 跨过时段换一句：下一个时段到点时重挑。
        val delay = msUntilNextGreetingSlot(System.currentTimeMillis())
        if (delay in 1..7_200_000L) {
            kotlinx.coroutines.delay(delay)
            val nextSlot = greetingSlotOf(Calendar.getInstance().let { it.timeInMillis = System.currentTimeMillis(); it.get(Calendar.HOUR_OF_DAY) })
            val list = (if (long) ScratchpadStrings.greetingLong else ScratchpadStrings.greetingShort).getValue(nextSlot)
            text = list[Random().nextInt(list.size)]
        }
    }
    val fs = fontSize ?: if (headline) 24.dp else 13.dp
    val style = TextStyle(
        color = Color.Unspecified,
        fontSize = fs.value.sp,
        fontWeight = if (headline) FontWeight.Black else FontWeight.Medium,
        letterSpacing = if (headline) (-0.01).em else 0.sp,
        lineHeight = (fs.value * 1.15f).sp,
    )
    Box(modifier) {
        BasicText(
            text = text,
            style = style.copy(color = colors.text),
            maxLines = if (headline) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(if (headline) 1f else 0.85f),
        )
    }
}


// ---------------------------------------------------------------------------
// 信息条纹理
// ---------------------------------------------------------------------------

@Composable
fun BandTexture(
    tab: ScratchpadTab,
    color: Color,
    modifier: Modifier = Modifier,
    maskStartDp: Float = 0f,
    maskEndDp: Float = 0f,
) {
    val density = LocalDensity.current
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        drawContext.canvas.saveLayer(Rect(0f, 0f, w, h), Paint())
        when (tab) {
            ScratchpadTab.NOTES -> {
                val step = 9.dp.toPx()
                val radius = 1.3.dp.toPx()
                var y = 0f
                while (y <= h) {
                    var x = 0f
                    while (x <= w) {
                        drawCircle(color.copy(alpha = 0.16f), radius, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            ScratchpadTab.HISTORY -> {
                val step = 9.dp.toPx()
                clipRect(0f, 0f, w, h) {
                    rotate(60f) {
                        var x = -h * 2f
                        while (x < w + h * 2f) {
                            drawLine(color.copy(alpha = 0.12f), Offset(x, -h * 2f), Offset(x, h * 3f), strokeWidth = 1.dp.toPx())
                            x += step
                        }
                    }
                }
            }
            ScratchpadTab.QUEUE -> {
                val step = 11.dp.toPx()
                val tick = 3.dp.toPx()
                val stripH = 5.dp.toPx()
                val topY = 6.dp.toPx()
                val bottomY = h - 6.dp.toPx() - stripH
                var x = 0f
                while (x < w) {
                    drawRect(color.copy(alpha = 0.22f), Offset(x, topY), androidx.compose.ui.geometry.Size(tick, stripH))
                    drawRect(color.copy(alpha = 0.22f), Offset(x, bottomY), androidx.compose.ui.geometry.Size(tick, stripH))
                    x += step
                }
            }
            ScratchpadTab.COMMENTS -> {
                var y = 9.dp.toPx()
                while (y < h) {
                    drawLine(color.copy(alpha = 0.13f), Offset(0f, y - 0.5.dp.toPx()), Offset(w, y - 0.5.dp.toPx()), strokeWidth = 1.dp.toPx())
                    y += 9.dp.toPx()
                }
            }
        }
        if (maskEndDp > maskStartDp) {
            val startPx = with(density) { maskStartDp.dp.toPx() }
            val endPx = with(density) { maskEndDp.dp.toPx() }
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Transparent,
                    1f to Color.Black,
                    startX = startPx,
                    endX = endPx,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
        drawContext.canvas.restore()
    }
}

// ---------------------------------------------------------------------------
// 按钮
// ---------------------------------------------------------------------------

@Composable
fun ScratchpadIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 32.dp,
    iconSize: Dp = 15.dp,
    tint: Color = Color.Unspecified,
    confirming: Boolean = false,
    confirmingText: String = "",
) {
    val colors = ScratchpadTheme.colors
    val contentColor = if (tint == Color.Unspecified) colors.text else tint
    val (source, hovered) = rememberHoverState()
    val hover = hovered.value
    if (confirming) {
        Row(
            modifier
                .height(size)
                .background(colors.markWall)
                .scratchClickable(enabled, source, onClick)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription, tint = colors.sheet, modifier = Modifier.size(iconSize))
            BasicText(confirmingText, style = TextStyle(color = colors.sheet, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold))
        }
        return
    }
    Box(
        modifier
            .size(size)
            .background(if (hover && enabled) colors.press else Color.Transparent)
            .scratchClickable(enabled, source, onClick)
            .alpha(if (!enabled) 0.25f else if (hover) 1f else 0.86f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = contentColor, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun ScratchpadPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    solid: Boolean = false,
    iconOnly: Boolean = false,
    enabled: Boolean = true,
    confirming: Boolean = false,
    confirmingText: String = "",
    height: Dp = 32.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 12.sp,
) {
    val colors = ScratchpadTheme.colors
    val (source, hovered) = rememberHoverState()
    val hover = hovered.value
    val bg = when {
        confirming -> colors.markWall
        solid || (hover && enabled) -> colors.text
        else -> Color.Transparent
    }
    val fg = when {
        confirming -> colors.sheet
        solid || hover -> colors.sheet
        else -> colors.text
    }
    val borderColor = if (confirming) colors.markWall else colors.text
    Row(
        modifier
            .height(height)
            .then(if (iconOnly) Modifier.width(height) else Modifier)
            .background(bg)
            .then(
                Modifier.drawBorderRect(borderColor, 2.dp)
            )
            .scratchClickable(enabled, source, onClick)
            .alpha(if (enabled) 1f else 0.35f)
            .padding(horizontal = if (iconOnly) 0.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        }
        if (!iconOnly) {
            BasicText(
                text = if (confirming) confirmingText else text,
                style = TextStyle(color = fg, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.04.em),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (confirming) {
            BasicText(confirmingText, style = TextStyle(color = fg, fontSize = fontSize, fontWeight = FontWeight.ExtraBold), maxLines = 1)
        }
    }
}

/** 方角描边（pill 的 2dp 粗边）。 */
fun Modifier.drawBorderRect(color: Color, width: Dp): Modifier = this.then(
    Modifier.drawBehindCustom { size ->
        val w = width.toPx()
        drawRect(color, Offset(w / 2f, w / 2f), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w))
    }
)

/** 小工具：用 `drawBehind`。 */
fun Modifier.drawBehindCustom(block: androidx.compose.ui.graphics.drawscope.DrawScope.(androidx.compose.ui.geometry.Size) -> Unit): Modifier =
    this.then(Modifier.drawBehind { block(size) })

// ---------------------------------------------------------------------------
// 信息条内容（面板 / 展开整页 / 总览行共用）
// ---------------------------------------------------------------------------

enum class ScratchpadBandVariant { PANEL, FULL, ROW }

@Composable
fun ScratchpadBandFace(
    tab: ScratchpadTab,
    index: String,
    title: String,
    count: Int,
    variant: ScratchpadBandVariant,
    meta: String? = null,
    link: Pair<String, () -> Unit>? = null,
    showActions: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = ScratchpadTheme.colors
    val full = variant == ScratchpadBandVariant.FULL
    val row = variant == ScratchpadBandVariant.ROW
    val wide = full || row
    val shape = tab.shapeKind()
    BoxWithConstraints(modifier.fillMaxSize()) {
    val bandWidth = maxWidth.value
    val decos = remember(tab, variant, bandWidth) {
        when (variant) {
            ScratchpadBandVariant.PANEL -> SCRATCHPAD_PANEL_BAND_DECOS.getValue(tab)
            else -> {
                // 宽条的装饰按纸宽对齐（sheetWidth 取整到 40）
                val snapped = kotlin.math.ceil(bandWidth / 40f) * 40f
                scatterBandDecos(tab, snapped, row = row)
            }
        }
    }
        // 纹理
        BandTexture(
            tab = tab,
            color = colors.ink,
            modifier = Modifier.matchParentSize(),
            maskStartDp = if (wide) (if (full) 720f else 630f) else 160f,
            maskEndDp = if (wide) (if (full) 870f else 780f) else 240f,
        )
        // 墨色斜杠（宽条）
        if (wide) {
            val bandHeight = if (full) BAND_HEIGHT_FULL else BAND_HEIGHT_ROW
            Canvas(Modifier.matchParentSize()) {
                val h = bandHeight.dp.toPx()
                val slant = tan(Math.toRadians(14.0)).toFloat() * h
                val left = 150.dp.toPx()
                val w = 14.dp.toPx()
                val path = Path().apply {
                    moveTo(left, 0f)
                    lineTo(left + w, 0f)
                    lineTo(left + w - slant, h)
                    lineTo(left - slant, h)
                    close()
                }
                drawPath(path, colors.ink)
            }
        }
        // 装饰
        if (decos.isNotEmpty()) {
            ScratchpadBandDecos(shape = shape, decos = decos, covers = LocalScratchpadUpcoming.current)
        }
        // 标题区
        val headLeft = when (variant) {
            ScratchpadBandVariant.PANEL -> 56f
            ScratchpadBandVariant.FULL -> 248f
            ScratchpadBandVariant.ROW -> 248f
        }
        Row(
            modifier = Modifier
                .offset(x = headLeft.dp, y = 0.dp)
                .then(if (variant == ScratchpadBandVariant.PANEL) Modifier.height(57.dp) else Modifier.fillMaxHeight())
                .padding(top = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                when (variant) {
                    ScratchpadBandVariant.PANEL -> 12.dp
                    ScratchpadBandVariant.FULL -> 18.dp
                    ScratchpadBandVariant.ROW -> 14.dp
                }
            ),
        ) {
            // 计数斜块
            val countW = when (variant) {
                ScratchpadBandVariant.PANEL -> 56f
                ScratchpadBandVariant.FULL -> 96f
                ScratchpadBandVariant.ROW -> 64f
            }
            val countH = when (variant) {
                ScratchpadBandVariant.PANEL -> 40f
                ScratchpadBandVariant.FULL -> 80f
                ScratchpadBandVariant.ROW -> 52f
            }
            val countFont = when (variant) {
                ScratchpadBandVariant.PANEL -> 22.sp
                ScratchpadBandVariant.FULL -> 46.sp
                ScratchpadBandVariant.ROW -> 30.sp
            }
            val countBg = if (tab == ScratchpadTab.NOTES) colors.mark else colors.ink
            Box(
                Modifier
                    .widthIn(min = countW.dp)
                    .width(countW.dp)
                    .height(countH.dp)
                    .drawBehindCustom { size ->
                        val path = skewBlockPath(size.width, size.height)
                        drawPath(path, countBg)
                    },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = count.toString(),
                    style = TextStyle(
                        color = colors.paper,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = countFont,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.05).em,
                        lineHeight = countFont * 1f,
                    ),
                    maxLines = 1,
                )
            }
            Column(
                modifier = Modifier.widthIn(max = when (variant) {
                    ScratchpadBandVariant.FULL -> 460.dp
                    ScratchpadBandVariant.ROW -> 380.dp
                    else -> 1000.dp
                }),
                verticalArrangement = Arrangement.spacedBy(if (full) 6.dp else 3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText(
                        text = index,
                        style = TextStyle(
                            color = colors.ink,
                            fontSize = if (wide) 11.sp else 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.22.em,
                            lineHeight = 11.sp,
                        ),
                    )
                    if (link != null) {
                        Column(
                            modifier = Modifier
                                .width(androidx.compose.foundation.layout.IntrinsicSize.Min)
                                .scratchClickable(onClick = link.second),
                        ) {
                            BasicText(
                                text = link.first,
                                style = TextStyle(color = colors.ink, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.1.em),
                                maxLines = 1,
                            )
                            Box(
                                Modifier
                                    .padding(top = 1.dp)
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(colors.mark),
                            )
                        }
                    }
                }
                BasicText(
                    text = title,
                    style = TextStyle(
                        color = colors.ink,
                        fontSize = when (variant) {
                            ScratchpadBandVariant.PANEL -> 20.sp
                            ScratchpadBandVariant.FULL -> 34.sp
                            ScratchpadBandVariant.ROW -> 24.sp
                        },
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.02).em,
                        lineHeight = when (variant) {
                            ScratchpadBandVariant.PANEL -> 20.sp
                            ScratchpadBandVariant.FULL -> 34.sp
                            ScratchpadBandVariant.ROW -> 24.sp
                        },
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (wide && meta != null) {
                    BasicText(
                        text = meta,
                        style = TextStyle(
                            color = colors.ink.copy(alpha = 0.74f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // 宽条右端按钮（纸墨变量互换）
        if (full && showActions) {
            val actionColors = colors.copy(
                text = colors.ink,
                sheet = colors.paper,
                textSoft = colors.ink.copy(alpha = 0.7f),
                markWall = colors.mark,
                press = colors.ink.copy(alpha = 0.08f),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 220.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalScratchpadColors provides actionColors,
                ) {
                    actions()
                }
            }
        }
    }
}

@Composable
fun ScratchpadBandDecos(
    shape: ScratchpadShapeKind,
    decos: List<ScratchpadDeco>,
    covers: List<Track>,
    modifier: Modifier = Modifier,
) {
    val colors = ScratchpadTheme.colors
    var imageIndex = 0
    Box(modifier) {
        val density = LocalDensity.current
        decos.forEach { item ->
            val cover = if (item.style == ScratchpadDecoStyle.IMAGE && covers.isNotEmpty()) {
                covers[imageIndex++ % covers.size]
            } else null
            val rotation = item.rotate
            Box(
                Modifier
                    .offset(item.x.dp, item.y.dp)
                    .size(item.size.dp)
                    .then(
                        if (rotation != 0f) Modifier.graphicsLayerRotate(rotation) else Modifier
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    val sizePx = with(density) { item.size.dp.toPx() }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(scratchpadShapeClip(shape, sizePx))
                            .background(colors.ink),
                    ) {
                        ScratchpadCover(track = cover, sizePx = (item.size * 2).toInt(), modifier = Modifier.fillMaxSize(), placeholderSize = 0.dp)
                    }
                } else {
                    val style = if (item.style == ScratchpadDecoStyle.IMAGE) ScratchpadDecoStyle.INK else item.style
                    val fill = when (style) {
                        ScratchpadDecoStyle.FILL -> colors.mark
                        ScratchpadDecoStyle.INK -> colors.ink
                        ScratchpadDecoStyle.HOLLOW -> colors.hollow
                        else -> Color.Transparent
                    }
                    ScratchpadShapeIcon(
                        kind = shape,
                        size = item.size.dp,
                        fill = fill,
                        stroke = if (style == ScratchpadDecoStyle.WIRE) colors.ink else null,
                        strokeWidth = if (style == ScratchpadDecoStyle.WIRE) 2.dp else 0.dp,
                    )
                }
            }
        }
    }
}

fun Modifier.graphicsLayerRotate(degrees: Float): Modifier =
    this.then(Modifier.graphicsLayer { rotationZ = degrees })

/** 细纸带内容（左端 186-slimShift）。 */
@Composable
fun ScratchpadSlimFace(
    tab: ScratchpadTab,
    index: String,
    title: String,
    countLabel: String,
    showOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    slimShift: Float = 0f,
    height: Float = 36f,
) {
    val colors = ScratchpadTheme.colors
    val shape = tab.shapeKind()
    val decos = remember(tab) { scatterSlimDecos(tab) }
    val (source, hovered) = rememberHoverState()
    val hover = hovered.value
    Box(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .scratchClickable(interaction = source, onClick = onClick),
    ) {
        BandTexture(
            tab = tab,
            color = colors.ink,
            modifier = Modifier.matchParentSize(),
            maskStartDp = 470f - slimShift,
            maskEndDp = 620f - slimShift,
        )
        Box(Modifier.offset(x = (-slimShift).dp, y = 0.dp).fillMaxSize()) {
            ScratchpadBandDecos(shape = shape, decos = decos, covers = emptyList())
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = (186f - slimShift).dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScratchpadShapeIcon(shape, 14.dp, colors.mark)
            BasicText(
                text = index,
                style = TextStyle(color = colors.ink, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.22.em),
            )
            Column(horizontalAlignment = Alignment.Start) {
                BasicText(
                    text = title,
                    style = TextStyle(color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Black),
                    maxLines = 1,
                )
                if (hover) {
                    Box(Modifier.padding(top = 1.dp).width(24.dp).height(2.dp).background(colors.mark))
                }
            }
            BasicText(
                text = countLabel,
                style = TextStyle(color = colors.ink.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            if (showOpen) {
                Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                    BasicText(
                        text = "${ScratchpadStrings.expandPage} ›",
                        style = TextStyle(color = colors.ink, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.12.em),
                        maxLines = 1,
                    )
                    Box(Modifier.padding(top = 1.dp).fillMaxWidth().height(if (hover) 3.dp else 2.dp).background(colors.mark))
                }
            }
        }
    }
}
