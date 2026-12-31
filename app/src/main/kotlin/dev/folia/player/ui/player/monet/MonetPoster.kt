package dev.folia.player.ui.player.monet

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.DashPathEffect as AndroidDashPathEffect
import android.graphics.RectF as AndroidRectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.monet.MonetLyricsMath.SubtitleMode
import dev.folia.domain.lyrics.tune.resolveTuneFontWeight
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FontStyle as FoliaFontStyle
import dev.folia.domain.model.MonetChromeVisibility
import dev.folia.domain.model.MonetPortraitStyle
import dev.folia.domain.model.MonetPortraitSource
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 莫奈海报（上游 `VisualizerMonet.tsx` 的 1:1 移植）。
 *
 * 版式：漂浮装饰 → 左列（歌手 / 1px 竖线 / 标题 / 专辑 / 歌词轨 / 描述胶囊）+ 右肖像列
 * （`hidden md:flex`：宽度 ≥ 768dp 才出现——手机竖屏隐藏、横屏显示）+ 底部音频条。
 * 全部入场动画以 `introKey` 重放：切歌或进度从 >2s 回到 <0.1s 时 +1。
 */

private val MonetEaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val MonetEntranceCurve = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)
private val MonetFramerEaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

@Composable
private fun rememberMonetEntrance(
    key: Any?,
    durationMs: Int,
    delayMs: Int,
    easing: CubicBezierEasing = MonetEntranceCurve,
): State<Float> {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(durationMillis = durationMs, delayMillis = delayMs, easing = easing))
    }
    return anim.asState()
}

/** 无限循环周期进度（0..1），只在绘制/图层阶段读取，不触发重组。 */
@Composable
private fun rememberMonetLoopProgress(durationMs: Int, delayMs: Int): State<Float> {
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(durationMs, delayMs) {
        val delayNs = delayMs * 1_000_000L
        val durationNs = durationMs.coerceAtLeast(1) * 1_000_000L
        val startNs = withFrameNanos { it } + delayNs
        while (true) {
            withFrameNanos { now ->
                val elapsed = now - startNs
                progress.floatValue = if (elapsed <= 0L) 0f else {
                    val rem = elapsed % durationNs
                    rem.toFloat() / durationNs
                }
            }
        }
    }
    return progress
}

private fun keyframe5(values: FloatArray, local: Float, easing: CubicBezierEasing): Float {
    val segments = values.size - 1
    val scaled = local.coerceIn(0f, 1f) * segments
    val index = scaled.toInt().coerceIn(0, segments - 1)
    val frac = scaled - index
    val t = easing.ease(frac)
    return values[index] + (values[index + 1] - values[index]) * t
}

private fun Color.monetAlpha(alpha: Float): Color =
    Color(MonetLyricsMath.colorWithAlpha(toArgb().toLong() and 0xFFFFFFFFL, alpha).toInt())

private fun argbLong(color: Color): Long = color.toArgb().toLong() and 0xFFFFFFFFL

@Composable
private fun pxToSp(px: Float): TextUnit {
    val density = LocalDensity.current
    // 上游字号是 CSS px（逻辑像素）；Compose sp 会再乘系统 fontScale，这里除回去保证屏幕像素一致。
    return (px / density.fontScale).sp
}

@Composable
fun MonetPoster(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    title: String,
    artist: String,
    album: String,
    themeName: String,
    themeDescription: String?,
    colors: FoliaColors,
    visuals: MonetVisuals,
    fontStyle: FoliaFontStyle,
    fontWeight: Int?,
    animationIntensity: AnimationIntensity,
    lyricsIcons: List<String>,
    cover: ImageBitmap?,
    coverKey: String,
    wordColors: List<WordColor>,
    frames: State<RealtimeFrame>?,
    /** 莫奈音频条的渲染倍数（上游 #929，只在音频条这条 canvas 上生效）。 */
    audioRenderQuality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
    onSeek: (Long) -> Unit,
    onPortraitOffsetChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    // ---- introKey：切歌，或进度从 >2.0s 回到 <0.1s 时重播整段入场 ----
    var introKey by remember { mutableIntStateOf(0) }
    val songIdentifier = title
    var introSong by remember { mutableStateOf(songIdentifier) }
    if (introSong != songIdentifier) {
        introSong = songIdentifier
        introKey += 1
    }
    LaunchedEffect(songIdentifier) {
        var lastTimeSec = 0f
        // 只关心「是否回到曲首」这一布尔阈值，snapshotFlow 会自动去重：
        // 旧写法每个 50ms/逐帧位置都发射一次，白白唤醒主线程协程。
        snapshotFlow { clock.value < 100L }.collect { nearStart ->
            if (nearStart && lastTimeSec > 2f) {
                introKey += 1
                lastTimeSec = 0f
            } else if (!nearStart) {
                lastTimeSec = 3f
            }
        }
    }

    val mirrored = visuals.mirrorLayout
    val side = if (mirrored) -1f else 1f
    val showPortrait = visuals.portraitSource != MonetPortraitSource.NONE
    val descriptionVisibility = visuals.descriptionVisibility
    val hangerVisibility = visuals.portraitHangerVisibility

    val lyricFontWeight = resolveTuneFontWeight(fontWeight, 600)
    val translationFontWeight = resolveTuneFontWeight(fontWeight, 500)
    val secondaryTranslationFontWeight = resolveTuneFontWeight(fontWeight, 400)
    val subtitleMode = MonetLyricsMath.resolveSubtitleMode(visuals.showRomanization, visuals.showTranslation)

    val primaryMetaLabel = artist.trim().ifEmpty { "Monet" }
    val secondaryMetaLabel = album.trim().ifEmpty { "Monet" }
    val capsuleLabel = visuals.customDescription.trim()
        .ifEmpty { themeDescription?.trim().orEmpty() }
        .ifEmpty { themeName.trim() }
        .ifEmpty { "Monet" }
    val displayTitle = title.ifEmpty { "Monet" }
    val fontFamily = fontStyle.toMonetFontFamily()

    val decorEntrance = rememberMonetEntrance("decor-$introKey", 2200, 0, MonetEaseOut)
    val artistEntrance = rememberMonetEntrance("artist-$introKey", 1200, 150)
    val lineEntrance = rememberMonetEntrance("line-$introKey", 1500, 500)
    val titleEntrance = rememberMonetEntrance("title-$introKey", 1300, 300)
    val railEntrance = rememberMonetEntrance("rail-$introKey", 1200, 650)
    val descEntrance = rememberMonetEntrance("desc-$introKey", 1000, 950)
    val portraitEntrance = rememberMonetEntrance("portrait", 1600, 250)
    val audioEntrance = rememberMonetEntrance("audio-$introKey", 1200, 800)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        val densityValue = LocalDensity.current.density

        val largeScreenScale = MonetLyricsMath.resolveMonetLargeScreenScale(widthDp)
        val lyricFontPx = MonetLyricsMath.resolveClampFontPx(1.34f, 2.75f, 2.28f, widthDp) *
            visuals.fontScale * largeScreenScale
        val inactiveFontPx = MonetLyricsMath.resolveClampFontPx(1.08f, 2f, 1.48f, widthDp) *
            visuals.fontScale * largeScreenScale
        val translationFontPx = MonetLyricsMath.resolveClampFontPx(0.94f, 1.28f, 1.14f, widthDp) *
            visuals.fontScale * largeScreenScale
        val rowMaxWidthPx = (1520f * largeScreenScale).roundToInt().toFloat()
        val portraitMaxPx = (430f * largeScreenScale).roundToInt().toFloat()
        val portraitInnerMaxPx = (380f * largeScreenScale).roundToInt().toFloat()
        val titleMaxRem = 2.8f * largeScreenScale
        val artistMaxRem = 1.8f * largeScreenScale

        val titleFontPx = MonetLyricsMath.resolveClampFontPx(1.45f, 3.3f, titleMaxRem, widthDp)
        val artistFontPx = MonetLyricsMath.resolveClampFontPx(1f, 1.8f, artistMaxRem, widthDp)

        // Tailwind: px-5 py-5 sm:px-8 sm:py-6 lg:px-14 lg:py-8 2xl:px-20
        val colPadH = when {
            widthDp >= 1536f -> 80f
            widthDp >= 1024f -> 56f
            widthDp >= 640f -> 32f
            else -> 20f
        }
        val colPadV = when {
            widthDp >= 1024f -> 32f
            widthDp >= 640f -> 24f
            else -> 20f
        }

        val portraitColVisible = showPortrait && widthDp >= 768f
        val portraitColWidth = if (portraitColVisible) {
            max(220f, min(widthDp * 0.28f, portraitMaxPx))
        } else 0f
        val rowWidth = min(widthDp, rowMaxWidthPx)
        val leftColWidth = (rowWidth - portraitColWidth).coerceAtLeast(0f)
        val leftContentWidth = (leftColWidth - colPadH * 2f).coerceAtLeast(1f)

        val innerMaxWidth = max(210f, min(widthDp * 0.26f, portraitInnerMaxPx))
        val portraitBleed = if (showPortrait && visuals.portraitStyle == MonetPortraitStyle.SQUARE) {
            0.35135f * innerMaxWidth - 48f
        } else 0f
        val portraitShiftPx = if (showPortrait) abs(min(0f, visuals.portraitOffsetX)) else 0f
        val headerMaxWidth = max(192f, leftContentWidth - max(0f, portraitBleed) - portraitShiftPx)

        val glowBufferDp = (lyricFontPx * 1.2f).roundToInt().toFloat()
        val railMaxWidthPx = (780f * largeScreenScale).roundToInt().toFloat()
        val railMaxHeightPx = (max(520f * largeScreenScale, lyricFontPx * 1.18f * 7f)).roundToInt().toFloat()
        val desiredRailHeightDp = min(max(280f, heightDp * 0.52f), railMaxHeightPx)
        // 上游左列是内容高度、由行 items-center 垂直居中；列内 header + title + rail + desc 总高
        // 在手机横屏（约 360–430dp 高）超过视口时，上下都会被 shell overflow-hidden 裁掉。
        // 这里把轨道高度收窄到视口剩余高度，保证头部、标题和描述胶囊都在屏内可见。
        val titleCharUnits = displayTitle.sumOf { ch ->
            if (ch.code > 0x2E80) 1.0 else 0.56
        }.toFloat().coerceAtLeast(1f)
        val titleLineCount = (titleCharUnits * titleFontPx / headerMaxWidth.coerceAtLeast(1f))
            .let { ceil(it).toInt().coerceIn(1, 2) }
        // 短视口（手机横屏）额外收紧纵向留白，并给底部音频条让出空间
        val compactVertical = heightDp < 560f
        val headerBottomDp = if (compactVertical) 8f else 12f
        val titleBottomDp = if (compactVertical) 12f else 24f
        val descTopDp = if (compactVertical) 8f else 16f
        val audioReserveDp = if (compactVertical && visuals.showAudioVisualization) 36f else 0f
        val headerBlockDp = artistFontPx * 1.35f + 6f + 56f + headerBottomDp
        val titleBlockDp = titleFontPx * 1.06f * titleLineCount + 0.13f * titleFontPx + 4f + 14f * 1.4f + titleBottomDp
        val descBlockDp = if (descriptionVisibility != MonetChromeVisibility.HIDDEN) {
            descTopDp + 16f + 12f * 1.45f + 2f
        } else 0f
        val availableRailDp = heightDp - colPadV * 2f - headerBlockDp - titleBlockDp - descBlockDp - audioReserveDp
        val minRailHeightDp = lyricFontPx * 1.18f * 2.4f
        val railHeightDp = if (availableRailDp < desiredRailHeightDp) {
            max(availableRailDp, minRailHeightDp)
        } else {
            desiredRailHeightDp
        }
        val railBoxWidth = min(leftContentWidth + glowBufferDp * 2f, railMaxWidthPx)
        val railOffsetX = if (mirrored) leftContentWidth - railBoxWidth + glowBufferDp else -glowBufferDp

        val audioPadH = when {
            widthDp >= 1024f -> 56f
            widthDp >= 640f -> 32f
            else -> 20f
        }
        val audioWidth = min(450f, widthDp * 0.55f)

        // ---- 装饰层（z-[5]，2.2s 淡入）----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = decorEntrance.value },
        ) {
            MonetFloatingDecor(
                icons = lyricsIcons,
                secondaryColor = argbLong(colors.secondary),
                staticMode = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // ---- 主行（居中，可镜像）----
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth()
                    .widthIn(max = rowMaxWidthPx.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!mirrored) {
                    PosterLeftColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        mirrored = false,
                        colPadH = colPadH,
                        colPadV = colPadV,
                        headerMaxWidthDp = headerMaxWidth,
                        primaryMetaLabel = primaryMetaLabel,
                        secondaryMetaLabel = secondaryMetaLabel,
                        displayTitle = displayTitle,
                        artistFontPx = artistFontPx,
                        titleFontPx = titleFontPx,
                        fontFamily = fontFamily,
                        fontStyle = fontStyle,
                        lyricFontWeight = lyricFontWeight,
                        colors = colors,
                        artistEntrance = artistEntrance,
                        lineEntrance = lineEntrance,
                        titleEntrance = titleEntrance,
                        railEntrance = railEntrance,
                        descEntrance = descEntrance,
                        lyrics = lyrics,
                        clock = clock,
                        visuals = visuals,
                        lyricFontPx = lyricFontPx,
                        inactiveFontPx = inactiveFontPx,
                        translationFontPx = translationFontPx,
                        translationFontWeight = translationFontWeight,
                        secondaryTranslationFontWeight = secondaryTranslationFontWeight,
                        wordColors = wordColors,
                        subtitleMode = subtitleMode,
                        onSeek = onSeek,
                        railHeightDp = railHeightDp,
                        railBoxWidthDp = railBoxWidth,
                        railOffsetX = railOffsetX,
                        descriptionVisibility = descriptionVisibility,
                        capsuleLabel = capsuleLabel,
                        compact = compactVertical,
                        headerBottomDp = headerBottomDp,
                        titleBottomDp = titleBottomDp,
                        descTopDp = descTopDp,
                    )
                    if (portraitColVisible) {
                        PosterPortraitColumn(
                            widthDp = widthDp,
                            columnWidthPx = portraitColWidth,
                            mirrored = false,
                            colors = colors,
                            visuals = visuals,
                            cover = cover,
                            coverKey = coverKey,
                            innerMaxWidthPx = innerMaxWidth,
                            portraitEntrance = portraitEntrance,
                            animationIntensity = animationIntensity,
                            hangerVisibility = hangerVisibility,
                            onPortraitOffsetChange = onPortraitOffsetChange,
                            side = 1f,
                        )
                    }
                } else {
                    if (portraitColVisible) {
                        PosterPortraitColumn(
                            widthDp = widthDp,
                            columnWidthPx = portraitColWidth,
                            mirrored = true,
                            colors = colors,
                            visuals = visuals,
                            cover = cover,
                            coverKey = coverKey,
                            innerMaxWidthPx = innerMaxWidth,
                            portraitEntrance = portraitEntrance,
                            animationIntensity = animationIntensity,
                            hangerVisibility = hangerVisibility,
                            onPortraitOffsetChange = onPortraitOffsetChange,
                            side = -1f,
                        )
                    }
                    PosterLeftColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        mirrored = true,
                        colPadH = colPadH,
                        colPadV = colPadV,
                        headerMaxWidthDp = headerMaxWidth,
                        primaryMetaLabel = primaryMetaLabel,
                        secondaryMetaLabel = secondaryMetaLabel,
                        displayTitle = displayTitle,
                        artistFontPx = artistFontPx,
                        titleFontPx = titleFontPx,
                        fontFamily = fontFamily,
                        fontStyle = fontStyle,
                        lyricFontWeight = lyricFontWeight,
                        colors = colors,
                        artistEntrance = artistEntrance,
                        lineEntrance = lineEntrance,
                        titleEntrance = titleEntrance,
                        railEntrance = railEntrance,
                        descEntrance = descEntrance,
                        lyrics = lyrics,
                        clock = clock,
                        visuals = visuals,
                        lyricFontPx = lyricFontPx,
                        inactiveFontPx = inactiveFontPx,
                        translationFontPx = translationFontPx,
                        translationFontWeight = translationFontWeight,
                        secondaryTranslationFontWeight = secondaryTranslationFontWeight,
                        wordColors = wordColors,
                        subtitleMode = subtitleMode,
                        onSeek = onSeek,
                        railHeightDp = railHeightDp,
                        railBoxWidthDp = railBoxWidth,
                        railOffsetX = railOffsetX,
                        descriptionVisibility = descriptionVisibility,
                        capsuleLabel = capsuleLabel,
                        compact = compactVertical,
                        headerBottomDp = headerBottomDp,
                        titleBottomDp = titleBottomDp,
                        descTopDp = descTopDp,
                    )
                }
            }
        }

        // ---- 底部音频条（z-20）----
        if (visuals.showAudioVisualization) {
            Box(
                modifier = Modifier
                    .align(if (mirrored) Alignment.BottomEnd else Alignment.BottomStart)
                    .width(audioWidth.dp)
                    .height(40.dp)
                    .padding(horizontal = audioPadH.dp)
                    .graphicsLayer {
                        val t = audioEntrance.value
                        alpha = t
                        translationY = 15f * (1f - t) * densityValue
                    },
            ) {
                MonetAudioOverlay(
                    frames = frames,
                    colors = colors,
                    visuals = visuals,
                    staticMode = frames == null,
                    quality = audioRenderQuality,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun PosterLeftColumn(
    modifier: Modifier,
    mirrored: Boolean,
    colPadH: Float,
    colPadV: Float,
    headerMaxWidthDp: Float,
    primaryMetaLabel: String,
    secondaryMetaLabel: String,
    displayTitle: String,
    artistFontPx: Float,
    titleFontPx: Float,
    fontFamily: FontFamily,
    fontStyle: FoliaFontStyle,
    lyricFontWeight: Int,
    colors: FoliaColors,
    artistEntrance: State<Float>,
    lineEntrance: State<Float>,
    titleEntrance: State<Float>,
    railEntrance: State<Float>,
    descEntrance: State<Float>,
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    visuals: MonetVisuals,
    lyricFontPx: Float,
    inactiveFontPx: Float,
    translationFontPx: Float,
    translationFontWeight: Int,
    secondaryTranslationFontWeight: Int,
    wordColors: List<WordColor>,
    subtitleMode: SubtitleMode,
    onSeek: (Long) -> Unit,
    railHeightDp: Float,
    railBoxWidthDp: Float,
    railOffsetX: Float,
    descriptionVisibility: MonetChromeVisibility,
    capsuleLabel: String,
    compact: Boolean,
    headerBottomDp: Float,
    titleBottomDp: Float,
    descTopDp: Float,
) {
    val density = LocalDensity.current
    val densityValue = density.density
    val baseStyle = TextStyle(
        fontFamily = fontFamily,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

    Column(
        modifier = modifier.padding(horizontal = colPadH.dp, vertical = colPadV.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = if (mirrored) Alignment.End else Alignment.Start,
    ) {
        // ---- 头部：歌手 + 1px 竖线 ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = headerBottomDp.dp),
            horizontalAlignment = if (mirrored) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = headerMaxWidthDp.dp)
                    .fillMaxWidth(),
                contentAlignment = if (mirrored) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Text(
                    text = primaryMetaLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = baseStyle.copy(
                        color = colors.primary.monetAlpha(0.96f),
                        fontSize = pxToSp(artistFontPx),
                        fontWeight = FontWeight(lyricFontWeight),
                        fontStyle = ComposeFontStyle.Italic,
                        letterSpacing = 0.sp,
                    ),
                    modifier = Modifier
                        .then(
                            if (mirrored) {
                                val slant = with(density) { (0.3f * artistFontPx * densityValue).toDp() }
                                Modifier.padding(end = slant).offset(x = slant)
                            } else Modifier,
                        )
                        .graphicsLayer {
                            val t = artistEntrance.value
                            alpha = t
                            translationX = (-30f * (if (mirrored) -1f else 1f)) * (1f - t) * densityValue
                            translationY = -10f * (1f - t) * densityValue
                        },
                )
            }
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleY = lineEntrance.value
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    }
                    .width(1.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                listOf(
                                    colors.primary.monetAlpha(0.72f),
                                    Color.Transparent,
                                ),
                            ),
                        )
                    },
            )
        }

        // ---- 标题 + 专辑 ----
        Column(
            modifier = Modifier
                .widthIn(max = headerMaxWidthDp.dp)
                .fillMaxWidth()
                .padding(bottom = titleBottomDp.dp)
                .graphicsLayer {
                    val t = titleEntrance.value
                    alpha = t
                    translationX = (-40f * (if (mirrored) -1f else 1f)) * (1f - t) * densityValue
                },
            horizontalAlignment = if (mirrored) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = displayTitle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (mirrored) TextAlign.End else TextAlign.Start,
                style = baseStyle.copy(
                    color = colors.primary,
                    fontSize = pxToSp(titleFontPx),
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = pxToSp(titleFontPx * 1.06f),
                    letterSpacing = 0.sp,
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.None,
                    ),
                    shadow = Shadow(
                        color = colors.background.monetAlpha(0.28f),
                        offset = Offset(0f, 14f * densityValue),
                        blurRadius = 18f * densityValue,
                    ),
                ),
                modifier = Modifier.padding(bottom = with(density) { (0.13f * titleFontPx).toDp() }),
            )
            Text(
                text = secondaryMetaLabel.uppercase(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = baseStyle.copy(
                    color = colors.secondary.monetAlpha(0.84f),
                    fontSize = pxToSp(14f),
                    letterSpacing = 0.sp,
                ),
            )
        }

        // ---- 歌词轨（负外边距让发光缓冲溢出列内边距）----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(railHeightDp.dp)
                .clipToBounds()
                .graphicsLayer {
                    val t = railEntrance.value
                    alpha = t
                    translationY = 20f * (1f - t) * densityValue
                },
        ) {
            MonetRail(
                lyrics = lyrics,
                clock = clock,
                visuals = visuals,
                colors = colors,
                fontStyle = fontStyle,
                lyricFontPx = lyricFontPx,
                inactiveFontPx = inactiveFontPx,
                translationFontPx = translationFontPx,
                lyricFontWeight = lyricFontWeight,
                translationFontWeight = translationFontWeight,
                secondaryTranslationFontWeight = secondaryTranslationFontWeight,
                wordColors = wordColors,
                alignEnd = mirrored,
                subtitleMode = subtitleMode,
                onSeek = onSeek,
                modifier = Modifier
                    .monetRailSlot(
                        widthPx = with(density) { railBoxWidthDp.dp.roundToPx() },
                        heightPx = with(density) { railHeightDp.dp.roundToPx() },
                        offsetXPx = with(density) { railOffsetX.dp.roundToPx() },
                    )
                    .railVerticalMask(),
            )
        }

        // ---- 描述胶囊（AUTO 在触屏恒显；HIDDEN 不建）----
        if (descriptionVisibility != MonetChromeVisibility.HIDDEN) {
            Box(modifier = Modifier.padding(top = descTopDp.dp)) {
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            val t = descEntrance.value
                            alpha = t
                            val s = 0.9f + 0.1f * t
                            scaleX = s
                            scaleY = s
                            translationY = 10f * (1f - t) * densityValue
                        }
                        .clip(RoundedCornerShape(percent = 50))
                        .drawBehind { drawRect(color = colors.background.monetAlpha(0.18f)) }
                        .then(
                            Modifier.drawBehind {
                                // border 1px primary@0.16
                                drawRoundRect(
                                    color = colors.primary.monetAlpha(0.16f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                )
                            },
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .drawBehind { drawRect(color = colors.accent) },
                    )
                    Text(
                        text = capsuleLabel.uppercase(),
                        style = baseStyle.copy(
                            color = colors.primary.monetAlpha(0.9f),
                            fontSize = pxToSp(12f),
                            letterSpacing = 0.sp,
                        ),
                    )
                }
            }
        }
    }
}

private fun Modifier.monetRailSlot(widthPx: Int, heightPx: Int, offsetXPx: Int): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(widthPx, heightPx))
        layout(constraints.maxWidth.coerceAtLeast(0), heightPx) {
            placeable.place(offsetXPx, 0)
        }
    }

private fun Modifier.railVerticalMask(): Modifier = drawWithContent {
    val nativeCanvas = drawContext.canvas.nativeCanvas
    // 上游轨道容器 overflow-hidden：超出轨道高度的行（短视口下上一行会越过顶部）必须裁掉
    val save = nativeCanvas.save()
    nativeCanvas.clipRect(0f, 0f, size.width, size.height)
    val bounds = android.graphics.RectF(0f, 0f, size.width, size.height)
    val layer = nativeCanvas.saveLayer(bounds, null)
    drawContent()
    val maskPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, size.height,
            intArrayOf(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.BLACK,
                android.graphics.Color.BLACK,
                android.graphics.Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.11f, 0.88f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    nativeCanvas.drawRect(0f, 0f, size.width, size.height, maskPaint)
    nativeCanvas.restoreToCount(layer)
    nativeCanvas.restoreToCount(save)
}

// ---------------------------------------------------------------------------
// 肖像列
// ---------------------------------------------------------------------------

@Composable
private fun PosterPortraitColumn(
    widthDp: Float,
    columnWidthPx: Float,
    mirrored: Boolean,
    colors: FoliaColors,
    visuals: MonetVisuals,
    cover: ImageBitmap?,
    coverKey: String,
    innerMaxWidthPx: Float,
    portraitEntrance: State<Float>,
    animationIntensity: AnimationIntensity,
    hangerVisibility: MonetChromeVisibility,
    onPortraitOffsetChange: (Float) -> Unit,
    side: Float,
) {
    val density = LocalDensity.current
    val densityValue = density.density
    // `px-3` + `pr-5 sm:pr-8 lg:pr-10 xl:pr-12`（镜像翻到左）
    val edgePad = when {
        widthDp >= 1280f -> 48f
        widthDp >= 1024f -> 40f
        widthDp >= 640f -> 32f
        else -> 20f
    }
    val padStart = if (mirrored) edgePad else 12f
    val padEnd = if (mirrored) 12f else edgePad
    val contentWidth = (columnWidthPx - padStart - padEnd).coerceAtLeast(1f)
    val innerWidth = min(contentWidth, innerMaxWidthPx)

    val square = visuals.portraitStyle == MonetPortraitStyle.SQUARE
    val coverWidth = if (square) innerWidth * 1.35135f else innerWidth
    val coverHeight = if (square) coverWidth else innerWidth / 0.74f
    val coverMarginLeft = if (square && !mirrored) -innerWidth * 0.35135f else 0f

    val justifyEnd = !mirrored && widthDp >= 1024f
    val justifyStart = mirrored && widthDp >= 1024f
    val boxAlign = when {
        justifyEnd -> Alignment.CenterEnd
        justifyStart -> Alignment.CenterStart
        else -> Alignment.Center
    }

    var isEditing by remember { mutableStateOf(false) }
    var screenOffsetDp by remember { mutableFloatStateOf(visuals.portraitOffsetX * side) }
    LaunchedEffect(visuals.portraitOffsetX, side) {
        if (!isEditing) screenOffsetDp = visuals.portraitOffsetX * side
    }

    val chaotic = animationIntensity == AnimationIntensity.CHAOTIC
    val chaoticProgress = if (chaotic) rememberMonetLoopProgress(9000, 200) else null

    Box(
        modifier = Modifier
            .width(columnWidthPx.dp)
            .fillMaxHeight()
            .padding(start = padStart.dp, end = padEnd.dp),
        contentAlignment = boxAlign,
    ) {
        Box(
            modifier = Modifier
                .width(innerWidth.dp)
                .height(coverHeight.dp)
                .graphicsLayer {
                    val t = portraitEntrance.value
                    alpha = t
                    translationX = 50f * side * (1f - t) * densityValue
                    val s = 0.95f + 0.05f * t
                    scaleX = s
                    scaleY = s
                    rotationZ = side * (1f - t)
                },
        ) {
            // 可拖动包装（拖拽偏移）
            Box(
                modifier = Modifier
                    .size(innerWidth.dp, coverHeight.dp)
                    .graphicsLayer { translationX = screenOffsetDp * densityValue },
            ) {
                // 封面框（chaotic 漂浮）
                Box(
                    modifier = Modifier
                        .offset(x = coverMarginLeft.dp)
                        .size(coverWidth.dp, coverHeight.dp)
                        .graphicsLayer {
                            if (chaotic && chaoticProgress != null) {
                                val local = chaoticProgress.value
                                translationY = keyframe5(
                                    floatArrayOf(0f, -18f, 0f, 18f, 0f), local, MonetFramerEaseInOut,
                                ) * densityValue
                                translationX = keyframe5(
                                    floatArrayOf(0f, -9f, 0f, 9f, 0f), local, MonetFramerEaseInOut,
                                ) * densityValue
                                rotationZ = keyframe5(
                                    floatArrayOf(0f, 1.2f, 0f, -1.2f, 0f), local, MonetFramerEaseInOut,
                                )
                            }
                        },
                ) {
                    // 挂条
                    if (hangerVisibility != MonetChromeVisibility.HIDDEN) {
                        MonetPortraitHanger(
                            mirrored = mirrored,
                            editing = isEditing,
                            colors = colors,
                            densityValue = densityValue,
                            modifier = Modifier
                                .zIndex(1f)
                                .align(if (mirrored) Alignment.TopStart else Alignment.TopEnd)
                                .offset(
                                    x = (if (mirrored) 20f else -20f).dp,
                                    y = (-24f).dp,
                                )
                                .width(36.dp)
                                .height(80.dp),
                            onTap = {
                                if (!isEditing) {
                                    isEditing = true
                                } else {
                                    isEditing = false
                                    onPortraitOffsetChange(screenOffsetDp * side)
                                }
                            },
                            onDrag = { deltaDp ->
                                val next = screenOffsetDp + deltaDp
                                screenOffsetDp = if (mirrored) {
                                    next.coerceIn(0f, 150f)
                                } else {
                                    next.coerceIn(-150f, 0f)
                                }
                            },
                            dragEnabled = isEditing,
                        )
                    }
                    if (square) {
                        PortraitSquareCard(
                            colors = colors,
                            cover = cover,
                            coverKey = coverKey,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        PortraitRectangularCard(
                            colors = colors,
                            cover = cover,
                            coverKey = coverKey,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 编辑态虚线框 + 重置按钮
            if (isEditing) {
                val extra = if (square) innerWidth * 0.35135f else 0f
                val dashLeft: Float
                val dashWidth: Float
                if (mirrored) {
                    dashLeft = 0f
                    dashWidth = innerWidth + extra + 150f
                } else {
                    dashLeft = -(extra + 150f)
                    dashWidth = innerWidth + extra + 150f
                }
                Box(
                    modifier = Modifier
                        .offset(x = dashLeft.dp, y = (-12f).dp)
                        .size(dashWidth.dp, (coverHeight + 24f).dp)
                        .drawBehind {
                            val stroke = 2.dp.toPx()
                            val path = AndroidPath().apply {
                                addRoundRect(
                                    AndroidRectF(stroke / 2f, stroke / 2f, size.width - stroke / 2f, size.height - stroke / 2f),
                                    40.dp.toPx(),
                                    40.dp.toPx(),
                                    AndroidPath.Direction.CW,
                                )
                            }
                            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                style = AndroidPaint.Style.STROKE
                                color = colors.primary.monetAlpha(0.24f).toArgb()
                                strokeWidth = stroke
                                pathEffect = AndroidDashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx()), 0f)
                            }
                            drawIntoCanvas { it.nativeCanvas.drawPath(path, paint) }
                        },
                )
                // 重置按钮：-top-10 right-0（镜像 left-0）
                Box(
                    modifier = Modifier
                        .align(if (mirrored) Alignment.TopStart else Alignment.TopEnd)
                        .offset(y = (-40f).dp)
                        .size(30.dp),
                ) {
                    MonetPortraitResetButton(
                        colors = colors,
                        modifier = Modifier.fillMaxSize().padding(0.dp),
                        onClick = { screenOffsetDp = 0f },
                    )
                }
            }
        }
    }
}

@Composable
private fun MonetPortraitHanger(
    mirrored: Boolean,
    editing: Boolean,
    colors: FoliaColors,
    densityValue: Float,
    modifier: Modifier,
    onTap: () -> Unit,
    onDrag: (Float) -> Unit,
    dragEnabled: Boolean,
) {
    val pulseTransition = rememberInfiniteTransition(label = "monet-hanger-pulse")
    val pulse = pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "monet-hanger-pulse-value",
    )
    Canvas(
        modifier = modifier
            .pointerInput(editing) {
                detectTapGestures { onTap() }
            }
            .pointerInput(dragEnabled) {
                if (dragEnabled) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount / densityValue)
                    }
                }
            },
    ) {
        val density = this.density
        val btnW = 12f * density
        val btnH = 56f * density
        val cx = size.width / 2f
        val top = 12f * density
        val left = cx - btnW / 2f
        val rect = AndroidRectF(left, top, left + btnW, top + btnH)
        val radius = btnW / 2f
        val bgColor = (colors.background.monetAlpha(0.86f)).toArgb()
        val borderColor = if (editing) {
            val p = pulse.value
            colors.accent.monetAlpha(0.3f + 0.7f * p).toArgb()
        } else {
            colors.primary.monetAlpha(0f).toArgb()
        }
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            // box-shadow: 0 8px 18px #000@0.24
            val shadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                setShadowLayer(9f * density, 0f, 8f * density, Color.Black.copy(alpha = 0.24f).toArgb())
            }
            nc.drawRoundRect(rect, radius, radius, shadowPaint)
            if (editing) {
                val p = pulse.value
                val glow = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = 2f * density
                    color = colors.accent.monetAlpha(0.2f + 0.45f * p).toArgb()
                    maskFilter = BlurMaskFilter((2f + 4f * p) * density, BlurMaskFilter.Blur.NORMAL)
                }
                nc.drawRoundRect(rect, radius, radius, glow)
            }
            val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
                color = bgColor
            }
            nc.drawRoundRect(rect, radius, radius, fillPaint)
            val borderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeWidth = 1.5f * density
                color = borderColor
            }
            nc.drawRoundRect(rect, radius, radius, borderPaint)
        }
    }
}

@Composable
private fun MonetPortraitResetButton(
    colors: FoliaColors,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val iconPath = remember { HanabiLucide.path("RotateCcw") }
    Canvas(
        modifier = modifier
            .pointerInput(Unit) { detectTapGestures { onClick() } },
    ) {
        val density = this.density
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = colors.background.monetAlpha(0.86f).toArgb()
                setShadowLayer(3f * density, 0f, 4f * density, Color.Black.copy(alpha = 0.12f).toArgb())
            }
            nc.drawCircle(center.x, center.y, r, paint)
            val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
                color = colors.background.monetAlpha(0.86f).toArgb()
            }
            nc.drawCircle(center.x, center.y, r, fill)
            val border = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeWidth = 1.dp.toPx()
                color = colors.primary.monetAlpha(0.16f).toArgb()
            }
            nc.drawCircle(center.x, center.y, r - border.strokeWidth / 2f, border)
            if (iconPath != null) {
                val iconSize = 14f * density
                val scale = iconSize / 24f
                val iconPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = 2f * density / scale
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                    color = colors.primary.toArgb()
                }
                nc.save()
                nc.translate(center.x, center.y)
                nc.scale(scale, scale)
                nc.translate(-12f, -12f)
                nc.drawPath(iconPath, iconPaint)
                nc.restore()
            }
        }
    }
}

@Composable
private fun PortraitSquareCard(
    colors: FoliaColors,
    cover: ImageBitmap?,
    coverKey: String,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(32.dp)
    Box(
        modifier = modifier
            .drawBehind {
                val density = this.density
                val rect = AndroidRectF(0f, 0f, size.width, size.height)
                val radius = 32f * density
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    val shadowBg = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                        color = colors.primary.monetAlpha(0.08f).toArgb()
                        setShadowLayer(40f * density, 0f, 36f * density, colors.background.monetAlpha(0.45f).toArgb())
                    }
                    nc.drawRoundRect(rect, radius, radius, shadowBg)
                    val shadowAccent = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                        color = colors.primary.monetAlpha(0.08f).toArgb()
                        setShadowLayer(21f * density, 0f, 20f * density, colors.accent.monetAlpha(0.22f).toArgb())
                    }
                    nc.drawRoundRect(rect, radius, radius, shadowAccent)
                }
            }
            .clip(shape)
            .drawBehind { drawRect(color = colors.primary.monetAlpha(0.08f)) },
    ) {
        MonetPortraitImage(
            image = cover,
            imageKey = coverKey,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PortraitRectangularCard(
    colors: FoliaColors,
    cover: ImageBitmap?,
    coverKey: String,
    modifier: Modifier,
) {
    val outerShape = RoundedCornerShape(34.dp)
    val innerShape = RoundedCornerShape(30.dp)
    Box(
        modifier = modifier
            .drawBehind {
                val density = this.density
                val rect = AndroidRectF(0f, 0f, size.width, size.height)
                val radius = 34f * density
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    val shadow = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                        color = colors.background.monetAlpha(0.15f).toArgb()
                        setShadowLayer(30f * density, 0f, 24f * density, colors.background.monetAlpha(0.35f).toArgb())
                    }
                    nc.drawRoundRect(rect, radius, radius, shadow)
                }
            }
            .drawBehind { drawRect(color = colors.background.monetAlpha(0.15f)) }
            .then(
                Modifier.drawBehind {
                    drawRoundRect(
                        color = colors.primary.monetAlpha(0.1f),
                        cornerRadius = CornerRadius(34.dp.toPx(), 34.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                    )
                },
            )
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(innerShape)
                .drawBehind { drawRect(color = colors.primary.monetAlpha(0.08f)) },
        ) {
            MonetPortraitImage(
                image = cover,
                imageKey = coverKey,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun MonetPortraitImage(
    image: ImageBitmap?,
    imageKey: String,
    modifier: Modifier = Modifier,
) {
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(imageKey, image) {
        if (image != null) {
            if (current == null) {
                current = image
            } else if (image !== current) {
                previous = current
                current = image
                fade.snapTo(0f)
                fade.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
                previous = null
            }
        }
    }
    Canvas(modifier) {
        previous?.let { drawMonetCoverCrop(it, 1f) }
        current?.let { drawMonetCoverCrop(it, fade.value) }
    }
}

private fun DrawScope.drawMonetCoverCrop(image: ImageBitmap, alpha: Float) {
    val iw = image.width
    val ih = image.height
    if (iw <= 0 || ih <= 0 || size.width <= 0f || size.height <= 0f) return
    val scale = max(size.width / iw, size.height / ih)
    val dw = (iw * scale).roundToInt().coerceAtLeast(1)
    val dh = (ih * scale).roundToInt().coerceAtLeast(1)
    val left = ((size.width - dw) / 2f).roundToInt()
    val top = ((size.height - dh) / 2f).roundToInt()
    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(iw, ih),
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(dw, dh),
        alpha = alpha.coerceIn(0f, 1f),
        filterQuality = FilterQuality.Medium,
    )
}
