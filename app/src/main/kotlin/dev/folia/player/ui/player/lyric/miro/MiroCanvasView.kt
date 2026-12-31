package dev.folia.player.ui.player.lyric.miro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.model.SubtitleContentMode
import dev.folia.domain.model.WordColor
import dev.folia.domain.lyrics.miro.MiroTiming
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 米偌一帧要用的全部不可变输入（来自主题 / 样式设置 / 字幕设置 / 字体解析）。 */
internal data class MiroSpec(
    val lines: List<ParsedLyricLine>,
    val palette: MiroPalette,
    val light: Boolean,
    val snowNight: Boolean,
    val transparent: Boolean,
    val keywordColors: Boolean,
    val lyricsFontScale: Float,
    val subtitleFontScale: Float,
    val subtitleMode: SubtitleContentMode,
    val subtitleVisible: Boolean,
    val title: String,
    val artist: String,
    val lyricsTypeface: Typeface,
    val subtitleTypeface: Typeface,
    val sansMediumTypeface: Typeface,
    val sansTypeface: Typeface,
    val frozen: Boolean,
    val staticMode: Boolean,
    val showText: Boolean = true,
    val wordColors: List<WordColor>? = null,
    /** 上游 #929 的位图分辨率倍数（1 = 视图原分辨率，>1 超采样，<1 降采样省电）。 */
    val renderScale: Float = 1f,
)

private class PlacedGlyph(val timing: MiroTiming.Glyph, val x: Float, val key: String)

private class MiroPageData(
    val index: Int,
    val timing: MiroTiming.Page,
    val tracks: List<MonetLyricsMath.MonetSubtitleTrack>,
    val fontPx: Float,
    val glyphs: List<PlacedGlyph>,
)

/**
 * 米偌的歌词画布（上游 `VisualizerMiro.tsx` 的 Canvas2D 渲染，一比一移植到 Android Canvas）：
 *  - 背景纸面在独立的 [MiroPaperView] 绘制并按 30fps 节流，本视图只画题注/歌词/行内字幕；
 *  - 题注：常规纸面是 `FOLIA / MIRO`、右上曲名、横线、左下序号/歌手；雪夜只有底部居中歌名；
 *  - 每句一页：入场淡入 + 起笔上浮 + 缓慢推近，逐字素手写（有笔顺走笔画，否则按书写进度淡入），
 *    行内翻译/罗马音字幕；主题词色、译文互换、关键字着色、背景透明与雪夜切换都由 [MiroSpec] 驱动。
 *
 * 坐标系直接用视图像素（所有公式都是画布宽高的比例，与上游 CSS 像素等比），
 * 尺寸变化时重排当前页（等价上游 `layout()` 里 `page = null`）。
 */
internal class MiroCanvasView(context: Context) : View(context) {

    @Volatile
    var timeMs: Long = 0L
        private set

    @Volatile
    var powerRatio: Float = 0f
        private set

    @Volatile
    var spec: MiroSpec? = null
        private set

    private val strokeSource = MiroStrokeSource(context)
    private val strokeRenderer = MiroStrokeRenderer()

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        style = Paint.Style.FILL
    }
    private val rectPaint = Paint().apply { style = Paint.Style.FILL }
    private val blitPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var offscreen: android.graphics.Bitmap? = null

    private var page: MiroPageData? = null

    fun updateSpec(value: MiroSpec) {
        if (spec != value) {
            spec = value
            page = null
            invalidate()
        }
    }

    fun setTime(ms: Long, power: Float) {
        timeMs = ms
        powerRatio = power
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 上游 layout()：尺寸变化后重建当前页。
        page = null
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // 上游 canvas.width = css 尺寸 × resolveLyricPixelRatio；本端等价实现是离屏位图，
        // 倍率 = 1 时直接画在视图画布上，零开销。
        val scale = s.renderScale
        if (scale == 1f) {
            drawContent(canvas, s, w, h)
            return
        }
        val bw = (width * scale).roundToInt().coerceAtLeast(1)
        val bh = (height * scale).roundToInt().coerceAtLeast(1)
        val bmp = obtainOffscreen(bw, bh)
        bmp.eraseColor(android.graphics.Color.TRANSPARENT)
        val off = Canvas(bmp)
        off.save()
        off.scale(scale, scale)
        drawContent(off, s, w, h)
        off.restore()
        canvas.drawBitmap(bmp, null, android.graphics.RectF(0f, 0f, w, h), blitPaint)
    }

    private fun obtainOffscreen(bw: Int, bh: Int): android.graphics.Bitmap {
        val held = offscreen
        if (held != null && held.width == bw && held.height == bh) return held
        val next = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        offscreen = next
        return next
    }

    private fun drawContent(canvas: Canvas, s: MiroSpec, w: Float, h: Float) {
        val tMs = timeMs.toDouble()
        val margin = w * 0.054f
        if (!s.showText) return

        val rawLineIndex = MiroTiming.lineIndexAt(s.lines, tMs)
        val lineIndex = if (s.lines.isEmpty()) -1 else rawLineIndex
        val color = if (s.snowNight) 0xFFFFF9EE.toInt() else s.palette.ink
        val small = min(w / 85f, h / 46f)

        // 上游 ctx.scale(canvas.width / width, canvas.height / height) 在视图像素口径下为 1。
        canvas.save()

        // ---- 题注 ----
        if (s.snowNight) {
            configureText(textPaint, s.subtitleTypeface, small * 1.55f, Paint.Align.CENTER)
            setPaintAlpha(textPaint, color, 1f)
            drawTextMaxWidth(canvas, s.title, w / 2f, h * 0.936f, w * 0.8f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        } else {
            configureText(textPaint, s.sansMediumTypeface, small, Paint.Align.LEFT, letterSpacingEm = 0.15f)
            setPaintAlpha(textPaint, color, 1f)
            drawTextMaxWidth(canvas, "FOLIA   /   MIRO", margin, h * 0.076f, w * 0.36f, textPaint)
            textPaint.textAlign = Paint.Align.RIGHT
            drawTextMaxWidth(canvas, s.title, w - margin, h * 0.076f, w * 0.48f, textPaint)
            textPaint.letterSpacing = 0f
            rectPaint.color = color
            rectPaint.alpha = (0.2f * 255f).roundToInt()
            canvas.drawRect(margin, h * 0.122f, margin + (w - margin * 2f), h * 0.122f + 1f, rectPaint)
            textPaint.textAlign = Paint.Align.LEFT
            configureText(textPaint, s.subtitleTypeface, small * 1.3f, Paint.Align.LEFT)
            setPaintAlpha(textPaint, color, 1f)
            drawText(canvas, max(0, lineIndex + 1).toString().padStart(2, '0'), margin, h * 0.92f, textPaint)
            rectPaint.alpha = 255
            canvas.drawRect(
                margin + small * 4f,
                h * 0.92f,
                margin + small * 4f + small * 4f,
                h * 0.92f + 1f,
                rectPaint,
            )
            configureText(textPaint, s.sansTypeface, small * 1.15f, Paint.Align.LEFT)
            setPaintAlpha(textPaint, color, 1f)
            drawTextMaxWidth(canvas, s.artist, margin + small * 10f, h * 0.92f, w * 0.64f, textPaint)
        }

        // ---- 歌词页 ----
        var current = page
        if (current?.index != lineIndex) {
            current = if (lineIndex < 0) null else preparePage(s, lineIndex, w, h)
            page = current
        }
        val motion = current?.let { MiroTiming.pageMotion(it.timing, tMs, s.staticMode) }
        if (current != null && motion != null && motion.opacity > 0f) {
            drawLyrics(canvas, s, current, motion, w, h, small, tMs, color)
        }
        canvas.restore()
    }

    private fun preparePage(s: MiroSpec, index: Int, w: Float, h: Float): MiroPageData {
        val line = s.lines[index]
        val next = s.lines.getOrNull(index + 1)?.startMs?.toDouble() ?: Double.POSITIVE_INFINITY
        val (pageTiming, timeline) = MiroTiming.timing(
            line = line,
            nextStartMs = next,
            wordColors = if (s.keywordColors) s.wordColors else null,
        )
        val tracks = MiroTiming.subtitleTracks(line, s.subtitleMode, s.subtitleVisible)
        textPaint.typeface = s.lyricsTypeface
        textPaint.textSize = 100f
        textPaint.letterSpacing = 0f
        val advances = FloatArray(timeline.size) { i -> textPaint.measureText(timeline[i].char) / 100f + 0.065f }
        var total = 0f
        for (a in advances) total += a
        val fontPx = min(
            h * 0.23f,
            min(
                h * (if (s.snowNight) 0.108f else 0.136f) * s.lyricsFontScale,
                w * 0.84f / max(1f, total),
            ),
        )
        var x = -total * fontPx / 2f
        val glyphs = ArrayList<PlacedGlyph>(timeline.size)
        for (i in timeline.indices) {
            glyphs += PlacedGlyph(timeline[i], x, "$index/$i")
            x += advances[i] * fontPx
        }
        return MiroPageData(
            index = index,
            timing = pageTiming,
            tracks = tracks,
            fontPx = fontPx,
            glyphs = glyphs,
        )
    }

    private fun drawLyrics(
        canvas: Canvas,
        s: MiroSpec,
        page: MiroPageData,
        motion: MiroTiming.PageMotion,
        w: Float,
        h: Float,
        small: Float,
        tMs: Double,
        baseColor: Int,
    ) {
        val fontPx = page.fontPx
        canvas.save()
        val anchorY = h * (
            (if (page.tracks.isNotEmpty()) (if (s.snowNight) 0.45f else 0.475f) else 0.5f) +
                motion.lift / 900f
            )
        canvas.translate(w / 2f, anchorY)
        canvas.scale(motion.zoom, motion.zoom)

        textPaint.typeface = s.lyricsTypeface
        textPaint.textSize = fontPx
        textPaint.letterSpacing = 0f
        textPaint.textAlign = Paint.Align.LEFT
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        val opacity = motion.opacity.coerceIn(0f, 1f)

        for (glyph in page.glyphs) {
            val g = glyph.timing
            if (tMs < g.startTimeMs) continue
            val progress = min(1.0, (tMs - g.startTimeMs) / g.durationMs).toFloat()
            val ink = g.color?.toInt() ?: baseColor
            val polys = strokeSource.polylines(g.char)
            if (polys != null) {
                val x = progress.toDouble()
                val eased = (1.0 - (1.0 - x) * (1.0 - x) * (1.0 - x)).toFloat()
                val handled = strokeRenderer.drawPartial(
                    canvas = canvas,
                    char = g.char,
                    glyphX = glyph.x,
                    middleY = 0f,
                    fontPx = fontPx,
                    inkColor = ink,
                    opacity = opacity,
                    progress = eased,
                    typeface = s.lyricsTypeface,
                    polylines = polys,
                )
                if (handled) continue
            }
            // 上游 ctx.globalAlpha = opacity * progress; ctx.fillText(char, x, 0)
            setPaintAlpha(textPaint, ink, opacity * progress)
            canvas.drawText(g.char, glyph.x, baseline, textPaint)
        }

        if (page.tracks.isNotEmpty()) {
            val size = min(h * 0.07f, small * (if (s.snowNight) 2.1f else 1.85f) * s.subtitleFontScale)
            configureText(textPaint, s.subtitleTypeface, size, Paint.Align.CENTER)
            val caption = if (s.snowNight) 0xFFFFDDA6.toInt() else s.palette.caption
            val top = max(fontPx * 0.85f, h * (if (s.snowNight) 0.165f else 0.15f))
            for (i in page.tracks.indices) {
                setPaintAlpha(textPaint, caption, opacity)
                drawTextMaxWidth(
                    canvas,
                    page.tracks[i].text,
                    0f,
                    top + i * size * 1.25f,
                    w * 0.82f,
                    textPaint,
                )
            }
        }
        canvas.restore()
    }

    private fun configureText(
        paint: Paint,
        typeface: Typeface,
        sizePx: Float,
        align: Paint.Align,
        letterSpacingEm: Float = 0f,
    ) {
        paint.typeface = typeface
        paint.textSize = sizePx
        paint.textAlign = align
        paint.letterSpacing = letterSpacingEm
        paint.isAntiAlias = true
    }

    private fun setPaintAlpha(paint: Paint, color: Int, alpha: Float) {
        paint.color = color
        val a = (android.graphics.Color.alpha(color) * alpha.coerceIn(0f, 1f)).roundToInt()
        paint.alpha = a.coerceIn(0, 255)
    }

    /** Canvas2D `textBaseline = middle` 的 Android 近似：基线 = 垂直中心 - (ascent + descent) / 2。 */
    private fun drawText(canvas: Canvas, text: String, x: Float, middleY: Float, paint: Paint) {
        if (text.isEmpty()) return
        val fm = paint.fontMetrics
        val baseline = middleY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, x, baseline, paint)
    }

    /** Canvas2D `fillText(text, x, y, maxWidth)`：超宽时横向压到 maxWidth，锚点按对齐方式保持不动。 */
    private fun drawTextMaxWidth(
        canvas: Canvas,
        text: String,
        x: Float,
        middleY: Float,
        maxWidth: Float,
        paint: Paint,
    ) {
        if (text.isEmpty()) return
        val measured = paint.measureText(text)
        val fm = paint.fontMetrics
        val baseline = middleY - (fm.ascent + fm.descent) / 2f
        if (maxWidth <= 0f || measured <= maxWidth) {
            canvas.drawText(text, x, baseline, paint)
            return
        }
        val scale = maxWidth / measured
        canvas.save()
        canvas.translate(x, baseline)
        canvas.scale(scale, 1f)
        canvas.drawText(text, 0f, 0f, paint)
        canvas.restore()
    }
}
