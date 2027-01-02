package dev.folia.player.ui.screen.lattice

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineEntry
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineStatus
import dev.folia.domain.lyrics.style.LatticeLyricsMath
import dev.folia.domain.lyrics.style.LatticeLyricsMath.LineLayout
import dev.folia.domain.lyrics.style.LatticeLyricsMath.Piece
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.FoliaTheme
import dev.folia.domain.model.FontStyle
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.monet.CubicBezierEasing
import dev.folia.player.ui.theme.FoliaTheme as AppFoliaTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 歌词时间到当前值的状态由 `rememberLyricClock` 提供；这里只用它取时间。 */
private val LyricFadeEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

private fun lyricTypeface(style: FontStyle, weight: Int): Typeface {
    val family = when (style) {
        FontStyle.SANS -> Typeface.SANS_SERIF
        FontStyle.SERIF -> Typeface.SERIF
        FontStyle.MONO -> Typeface.MONOSPACE
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(family, weight.coerceIn(100, 900), false)
    } else {
        Typeface.create(family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
}

/** 用 Android Paint 在 dp 坐标系里量字（与 Compose 画布里的 dp 缩放一致）。 */
class AndroidLyricsMeasure : LatticeLyricsMath.TextMeasure {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun measure(text: String, px: Float, weight: Int, style: FontStyle): LatticeLyricsMath.TextSize {
        paint.textSize = px
        paint.typeface = lyricTypeface(style, weight)
        val metrics = paint.fontMetrics
        return LatticeLyricsMath.TextSize(
            width = paint.measureText(text),
            height = max(metrics.descent - metrics.ascent, 1f),
        )
    }
}

private class LyricTrack(
    val key: String,
    val line: ParsedLyricLine,
    val offset: Int,
    val status: MonetLineStatus,
    val layout: LineLayout,
    val ranges: List<WordColoring.ColorRange>,
    val pieces: List<Piece>,
    val accent: Long,
    initialY: Float,
    val lineHeight: Float,
) {
    var y = initialY
    var vy = 0f
    var scale = 0.7f
    var vs = 0f
    var alpha = 0f
    var blur = 5f
    var fromAlpha = 0f
    var fromBlur = 5f
    var elapsed = 0f
    var leaving = false
    var statusNow = status
    var offsetNow = offset
}

/**
 * Lattice lyrics 的运行时：字排版、行时间线、三条轨道的 Monet 弹簧与扫色进度。
 * 绘制见 [drawLatticeLyrics]；逻辑值全部来自 domain 的 [LatticeLyricsMath]。
 */
private class LatticeLyricEngine(
    val width: Float,
    val height: Float,
    val theme: FoliaTheme,
    val subtitleTheme: FoliaTheme?,
    val lines: List<ParsedLyricLine>,
    val showTranslation: Boolean,
    val romanization: Boolean,
    val wordColors: List<WordColor>,
    val keywordColoringEnabled: Boolean,
    val measure: LatticeLyricsMath.TextMeasure,
) {
    val typography = LatticeLyricsMath.resolveTypography(
        theme = theme,
        subtitleTheme = subtitleTheme,
        width = width,
        height = height,
        showTranslation = showTranslation,
        measure = measure,
    )
    val timeline = LatticeLyricsMath.Timeline(lines)
    private val contentWidth = max(1f, width - typography.padding * 2f)
    private val matchers = WordColoring.prepareMatchers(wordColors, keywordColoringEnabled)
    private val tracks = LinkedHashMap<String, LyricTrack>()
    private var lastEntries: List<MonetLineEntry>? = null
    var lastTime: Long = -1L
        private set
    var moving: Boolean = false

    fun clear() {
        tracks.clear()
        lastEntries = null
    }

    private fun buildPieces(line: ParsedLyricLine, layout: LineLayout, ranges: List<WordColoring.ColorRange>): List<Piece> {
        val result = ArrayList<Piece>(layout.pieces.size)
        for (piece in layout.pieces) {
            if (piece.translation || !piece.token.timed || ranges.isEmpty()) {
                result += piece
            } else {
                result += LatticeLyricsMath.colorPieces(piece) { offset ->
                    WordColoring.colorOfSpan(ranges, offset, offset + 1)
                }
            }
        }
        return result
    }

    private fun colorLong(color: androidx.compose.ui.graphics.Color): Long =
        (color.alpha * 255f).roundToInt().toLong().shl(24) or
            (color.red * 255f).roundToInt().toLong().shl(16) or
            (color.green * 255f).roundToInt().toLong().shl(8) or
            (color.blue * 255f).roundToInt().toLong()

    private fun createTrack(entry: MonetLineEntry): LyricTrack {
        val line = entry.line
        val layout = LatticeLyricsMath.layoutLine(line, typography, contentWidth, measure, romanization)
        val ranges = if (keywordColoringEnabled) WordColoring.buildRanges(line.text, matchers) else emptyList()
        val pieces = buildPieces(line, layout, ranges)
        val primary = theme.primary.toComposeColor()
        val accentColor = if (line.isChorus) {
            mixColor(primary, theme.accent.toComposeColor(), 0.48f)
        } else {
            primary.copy(alpha = 0.98f)
        }
        return LyricTrack(
            key = entry.key,
            line = line,
            offset = entry.offset,
            status = entry.status,
            layout = layout,
            ranges = ranges,
            pieces = pieces,
            accent = colorLong(accentColor),
            initialY = height * 0.46f + if (entry.offset >= 0) 34f else -34f,
            lineHeight = typography.lineHeight,
        )
    }

    private fun refreshEntries(entries: List<MonetLineEntry>) {
        for (track in tracks.values) {
            if (!track.leaving) {
                track.leaving = true
                track.fromAlpha = track.alpha
                track.fromBlur = track.blur
                track.elapsed = 0f
            }
        }
        for (entry in entries) {
            val existing = tracks[entry.key]
            if (existing == null) {
                tracks[entry.key] = createTrack(entry)
            } else {
                existing.statusNow = entry.status
                existing.offsetNow = entry.offset
                existing.leaving = false
            }
        }
        if (tracks.size > 5) {
            val iterator = tracks.entries.iterator()
            while (iterator.hasNext() && tracks.size > 5) {
                val item = iterator.next()
                if (item.value.leaving) iterator.remove()
            }
        }
    }

    private fun skipReset(timeMs: Long): Boolean {
        if (lastTime >= 0 && (timeMs < lastTime || abs(timeMs - lastTime) > 750L)) return true
        return false
    }

    /** 推进一帧；quiet = reducedMotion || staticMode。返回画面是否仍在动。 */
    fun update(timeMs: Long, deltaSeconds: Float, quiet: Boolean): Boolean {
        if (skipReset(timeMs)) clear()
        lastTime = timeMs
        val entries = timeline.entriesAt(timeMs)
        if (entries != lastEntries) {
            refreshEntries(entries)
            lastEntries = entries
        }
        val anchor = entries.firstOrNull { it.offset == 0 }
        val anchorTrack = anchor?.let { tracks[it.key] }
        val room = max(typography.lineHeight, height - typography.padding * 2f)
        val activeHeight = if (anchorTrack != null) {
            if (anchorTrack.statusNow == MonetLineStatus.ACTIVE) {
                min(room, anchorTrack.layout.height)
            } else {
                min(
                    room,
                    min(anchorTrack.layout.textHeight, typography.lineHeight * 2f) *
                        MonetLyricsMath.resolveTone(anchorTrack.statusNow, 0).scale,
                )
            }
        } else {
            0f
        }
        val anchorY = max(typography.padding, height * 0.46f - activeHeight / 2f)
        var isMoving = false
        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            val track = iterator.next().value
            val tone = MonetLyricsMath.resolveTone(track.statusNow, track.offsetNow)
            val contextHeight = min(track.layout.textHeight, typography.lineHeight * 2f)
            val gap = max(18f, typography.fontPx * 0.49f)
            var targetY = when {
                track.offsetNow < 0 -> anchorY - contextHeight * tone.scale - gap
                track.offsetNow > 0 -> anchorY + activeHeight + gap
                else -> anchorY
            }
            if (track.offsetNow == 0 && track.statusNow == MonetLineStatus.ACTIVE) {
                targetY -= LatticeLyricsMath.resolveLongLineOffset(
                    track.layout,
                    timeMs,
                    room,
                    typography.lineHeight,
                )
            }
            if (track.leaving) {
                targetY += if (track.offsetNow < 0 || track.statusNow == MonetLineStatus.PASSED) -38f else 38f
            }
            val scroll = LatticeLyricsMath.stepSpring(
                track.y,
                track.vy,
                targetY,
                deltaSeconds,
                LatticeLyricsMath.SCROLL_SPRING,
            )
            val scaleStep = LatticeLyricsMath.stepSpring(
                track.scale,
                track.vs,
                tone.scale,
                deltaSeconds,
                LatticeLyricsMath.SCALE_SPRING,
            )
            track.y = if (quiet) targetY else scroll.value
            track.vy = if (quiet) 0f else scroll.velocity
            track.scale = if (quiet) tone.scale else scaleStep.value
            track.vs = if (quiet) 0f else scaleStep.velocity
            track.elapsed += deltaSeconds
            val targetAlpha = if (track.leaving) 0f else tone.alpha
            val fade = if (quiet) 1f else LyricFadeEase.ease(min(1f, track.elapsed / 0.28f))
            val blurFade = if (quiet) 1f else LyricFadeEase.ease(min(1f, track.elapsed / 0.32f))
            track.alpha = track.fromAlpha + (targetAlpha - track.fromAlpha) * fade
            track.blur = track.fromBlur + (tone.blur - track.fromBlur) * blurFade
            if (track.leaving && fade >= 1f) {
                iterator.remove()
                continue
            }
            if (!quiet && (!scroll.settled || !scaleStep.settled || track.elapsed < 0.32f)) {
                isMoving = true
            }
        }
        moving = isMoving
        return isMoving
    }

    fun draw(canvas: android.graphics.Canvas, density: Float, tick: Int, quiet: Boolean) {
        if (lines.isEmpty()) return
        val timeMs = lastTime
        val activeTracks = tracks.values.sortedBy { track ->
            if (track.statusNow == MonetLineStatus.ACTIVE) 4
            else if (track.statusNow == MonetLineStatus.WAITING) 2 + min(0, track.offsetNow)
            else 1
        }
        canvas.save()
        canvas.scale(density, density)
        canvas.clipRect(0f, 0f, width, height)
        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
        val primary = theme.primary.toComposeColor()
        val subtitlePrimary = (subtitleTheme ?: theme).primary.toComposeColor()
        val primaryArgb = argb(primary)
        val subtitleArgb = argb(subtitlePrimary)

        for (track in activeTracks) {
            if (track.alpha <= 0.004f) continue
            val layout = track.layout
            val status = track.statusNow
            val maxText = if (status == MonetLineStatus.ACTIVE) Float.POSITIVE_INFINITY else typography.lineHeight * 2f
            val pivotX = if (layout.rtl) width - typography.padding else typography.padding
            canvas.save()
            canvas.translate(pivotX, track.y)
            canvas.scale(track.scale, track.scale)
            canvas.translate(-pivotX, 0f)
            for (piece in track.pieces) {
                val translation = piece.translation
                if (translation && status != MonetLineStatus.ACTIVE) continue
                if (!translation && piece.y >= maxText) continue
                val drawX = typography.padding + piece.x
                val drawY = piece.y + if (translation) typography.translationPx * 0.88f else typography.fontPx * 0.88f
                val text = piece.text
                if (text.isEmpty()) continue

                if (translation) {
                    val paint = subPaint
                    paint.typeface = lyricTypeface(typography.translationStyle, typography.translationWeight)
                    paint.textSize = typography.translationPx
                    paint.color = subtitleArgb
                    paint.alpha = (255f * 0.68f * track.alpha).roundToInt().coerceIn(0, 255)
                    paint.maskFilter = if (!quiet && track.blur > 0.05f) {
                        BlurMaskFilter((track.blur * 0.7f).coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
                    } else null
                    canvas.drawText(text, drawX, drawY, paint)
                    continue
                }

                val token = piece.token
                val start = token.startMs
                val end = token.endMs
                val timed = token.timed && start != null && end != null
                val passed = timed && end != null && (
                    status == MonetLineStatus.PASSED ||
                        (status == MonetLineStatus.ACTIVE && timeMs > end)
                    )
                val fillColorLong = piece.color ?: track.accent
                val fill = androidx.compose.ui.graphics.Color(fillColorLong.toInt())
                val baseAlpha = MonetLyricsMath.resolveTone(status, track.offsetNow).baseAlpha
                val paint = mainPaint
                paint.typeface = lyricTypeface(typography.fontStyle, typography.fontWeight)
                paint.textSize = typography.fontPx
                paint.maskFilter = if (!quiet && track.blur > 0.05f) {
                    BlurMaskFilter((track.blur * 1.1f).coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
                } else null

                // 1) 底层暗字（未唱到的部分的底）
                paint.color = primaryArgb
                paint.alpha = (255f * baseAlpha * track.alpha).roundToInt().coerceIn(0, 255)
                if (paint.alpha > 0) canvas.drawText(text, drawX, drawY, paint)

                // 2) 发光（正在唱的词）
                if (!quiet && timed && status != MonetLineStatus.WAITING && end != null) {
                    val glow = MonetLyricsMath.resolveMonetGlow(
                        timeMs,
                        start ?: 0L,
                        end,
                        MonetLyricsMath.lineRenderEndMs(track.line),
                    )
                    if (glow > 0.001f) {
                        val r = (fill.red * 255f).roundToInt().coerceIn(0, 255)
                        val g = (fill.green * 255f).roundToInt().coerceIn(0, 255)
                        val b = (fill.blue * 255f).roundToInt().coerceIn(0, 255)
                        val strength = WordColoring.resolveGlowColorStrength(r, g, b)
                        val glowAlpha = glow * (if (track.line.isChorus) 1f else 0.88f) * strength * track.alpha
                        if (glowAlpha > 0.003f) {
                            val gp = glowPaint
                            gp.typeface = paint.typeface
                            gp.textSize = typography.fontPx
                            gp.color = argb(fill)
                            val radii = floatArrayOf(
                                max(1f, typography.fontPx * (if (track.line.isChorus) 0.28f else 0.18f)),
                                max(1f, typography.fontPx * (if (track.line.isChorus) 0.65f else 0.42f)),
                            )
                            val weights = floatArrayOf(0.55f, 0.45f)
                            for (i in radii.indices) {
                                gp.alpha = (255f * glowAlpha * weights[i]).roundToInt().coerceIn(0, 255)
                                gp.maskFilter = BlurMaskFilter(cssBlurToAndroidRadius(radii[i]), BlurMaskFilter.Blur.NORMAL)
                                canvas.drawText(text, drawX, drawY, gp)
                            }
                            gp.maskFilter = null
                        }
                    }
                }

                // 3) 已唱 / 正在扫过的亮色
                if (passed) {
                    paint.maskFilter = null
                    paint.color = argb(fill)
                    paint.alpha = (255f * track.alpha).roundToInt().coerceIn(0, 255)
                    canvas.drawText(text, drawX, drawY, paint)
                } else if (status == MonetLineStatus.ACTIVE && timed && start != null && end != null) {
                    if (timeMs > start) {
                        val fullWidth = piece.offsets.lastOrNull() ?: 0f
                        val fillWidth = MonetLyricsMath.resolveMonetFillWidth(
                            timeMs,
                            start,
                            end,
                            piece.offsets,
                            token.graphemeTimings,
                        )
                        val softness = MonetLyricsMath.resolveMonetSweepEdgeSoftness(typography.fontPx)
                        val front = MonetLyricsMath.resolveMonetSweepEnd(fillWidth, fullWidth, softness)
                        val localWidth = (front - piece.tokenOffset).coerceIn(0f, piece.width)
                        if (localWidth > 0.01f) {
                            val progress = ((timeMs - start).toFloat() / max(1L, end - start)).coerceIn(0f, 1f)
                            val inkColor = androidx.compose.ui.graphics.Color(
                                MonetLyricsMath.mixColors(primaryArgb.toLong(), argb(fill).toLong(), progress).toInt(),
                            )
                            val left = if (piece.rtl) drawX + piece.width - localWidth else drawX
                            paint.maskFilter = null
                            paint.color = argb(inkColor)
                            paint.alpha = (255f * track.alpha).roundToInt().coerceIn(0, 255)
                            canvas.save()
                            canvas.clipRect(left, piece.y - 4f, left + localWidth, piece.y + typography.lineHeight + 8f)
                            canvas.drawText(text, drawX, drawY, paint)
                            canvas.restore()
                        }
                    }
                }
            }
            canvas.restore()
        }
        canvas.restore()
    }
}

private fun argb(color: androidx.compose.ui.graphics.Color): Int {
    val a = (color.alpha * 255f).roundToInt().coerceIn(0, 255)
    val r = (color.red * 255f).roundToInt().coerceIn(0, 255)
    val g = (color.green * 255f).roundToInt().coerceIn(0, 255)
    val b = (color.blue * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

private fun cssBlurToAndroidRadius(cssBlurPx: Float): Float = max((cssBlurPx * 0.5f - 0.5f) / 0.57735f, 0.5f)

/**
 * 展开卡上的歌词层（对齐 major `LatticeLyrics`）：
 * 元数据（标题 + 歌手）与底部歌词画布；只在当前卡展开、停稳、且这一首有歌词时挂载。
 */
@Composable
fun LatticeLyricsLayer(
    lyrics: ParsedLyrics,
    theme: FoliaTheme,
    subtitleTheme: FoliaTheme?,
    showTranslation: Boolean,
    romanization: Boolean,
    wordColors: List<WordColor>,
    keywordColoringEnabled: Boolean,
    reducedMotion: Boolean,
    clock: State<Long>,
    radio: Boolean,
    cardWidthDp: Float,
    viewportWidthDp: Float = 0f,
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
) {
    val lines = lyrics.lines
    if (lines.isEmpty()) {
        return
    }
    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        LatticeLyricsMetadata(
            title = title,
            artist = artist,
            radio = radio,
            cardWidthDp = cardWidthDp,
            viewportWidthDp = viewportWidthDp,
            modifier = Modifier.align(Alignment.TopStart),
        )

        // Lattice.css `.lattice-lyrics { inset: 128px 24px 110px }`；
        // @media(max-width:640px) 海报 160/164、电台 104/96/16（RadioWall.css 覆盖）。
        val mobileScreen = viewportWidthDp > 0f && viewportWidthDp <= 640f
        val insetTop = if (radio && mobileScreen) 104f else if (!radio && mobileScreen) 160f else 128f
        val insetBottom = if (radio && mobileScreen) 96f else if (!radio && mobileScreen) 164f else 110f
        val insetSide = if (radio && mobileScreen) 16f else 24f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = insetSide.dp, end = insetSide.dp, top = insetTop.dp, bottom = insetBottom.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val widthDp = maxWidth.value
                val heightDp = maxHeight.value
                if (widthDp < 2f || heightDp < 2f) return@BoxWithConstraints
                val measure = remember { AndroidLyricsMeasure() }
                val engine = remember(
                    widthDp,
                    heightDp,
                    themesKey(theme, subtitleTheme),
                    showTranslation,
                    romanization,
                    lines,
                    wordColors,
                    keywordColoringEnabled,
                ) {
                    LatticeLyricEngine(
                        width = widthDp,
                        height = heightDp,
                        theme = theme,
                        subtitleTheme = subtitleTheme,
                        lines = lines,
                        showTranslation = showTranslation,
                        romanization = romanization,
                        wordColors = wordColors,
                        keywordColoringEnabled = keywordColoringEnabled,
                        measure = measure,
                    )
                }
                var tick by remember(engine) { mutableIntStateOf(0) }
                val pxDensity = LocalDensity.current.density
                LaunchedEffect(engine, clock, reducedMotion) {
                    var last = withFrameNanosCompat()
                    while (true) {
                        val now = withFrameNanosCompat()
                        val dt = min(0.05f, max(0f, (now - last) / 1_000_000_000f))
                        last = now
                        val time = clock.value
                        engine.update(time, dt, reducedMotion)
                        tick += 1
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    tick
                    drawIntoCanvas { canvas ->
                        engine.draw(canvas.nativeCanvas, pxDensity, tick, reducedMotion)
                    }
                }
            }
        }
    }
}

private suspend fun withFrameNanosCompat(): Long = androidx.compose.runtime.withFrameNanos { it }

private fun themesKey(theme: FoliaTheme, subtitleTheme: FoliaTheme?): String =
    "${theme.id}:${theme.primary}:${theme.accent}:${theme.fontStyle}:${theme.fontWeight}:${theme.fontStyle}:${subtitleTheme?.id}:${subtitleTheme?.primary}"

/**
 * 歌词层顶部的标题 / 歌手（`lattice-lyric-metadata`，展开时替代海报文案）。
 */
@Composable
fun LatticeLyricsMetadata(
    title: String,
    artist: String,
    radio: Boolean,
    cardWidthDp: Float,
    modifier: Modifier = Modifier,
    viewportWidthDp: Float = 0f,
    titleFontWeight: Int = 800,
) {
    val mobileScreen = viewportWidthDp > 0f && viewportWidthDp <= 640f
    // 海报 mobile：top 112 / right 32（左保持 32）；电台 mobile：top 56 / left 20 / right 72；桌面 74/32/100。
    val top = if (mobileScreen) (if (radio) 56f else 112f) else 74f
    val left = if (mobileScreen && radio) 20f else 32f
    val right = if (mobileScreen) (if (radio) 72f else 32f) else 100f
    val color = AppFoliaTheme.colors.primary
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(start = left.dp, end = right.dp, top = top.dp),
    ) {
        androidx.compose.foundation.layout.Column {
            Text(
                text = title,
                color = color,
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight(titleFontWeight.coerceIn(100, 900)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = artist,
                color = color.copy(alpha = 0.78f),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
