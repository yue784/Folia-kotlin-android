package dev.folia.player.ui.player.lyric.diorama

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import dev.folia.domain.lyrics.diorama.DioramaTextRasterConst
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 镜台文字栅格的 Android 实现（上游 `dioramaTextRaster.ts` 的 Bitmap 版）。
 *
 * 字号/边距/画布尺寸与上游逐项一致：
 *  - 128px 栅格字号、行带 1.4em、辉光边距 0.7em（90px）、普通行边距 0.2em（26px）、最大画布 4096；
 *  - 单元栅格同时产出 base（纯白字形）与 glow（四层外扩阴影叠加，对应上游 `drawGlowGlyph`）；
 *  - 文本基线取 `textBaseline = middle` 的 Android 等价：`centerY - (ascent + descent) / 2`（项目既有的做法）。
 *
 * 输出全是「白色 + alpha 覆盖」的位图；颜色由材质逐帧着色，纹理按 sRGB 解码（见 [DioramaGl.uploadTextBitmap]）。
 */
internal class DioramaTextRasterizer(val typeface: Typeface, val fontWeight: Int = 700) {

    class UnitBitmap(
        val base: Bitmap,
        val glow: Bitmap,
        val advancePx: Double,
        val canvasWidthPx: Int,
        val canvasHeightPx: Int,
    )

    class LineBitmap(
        val bitmap: Bitmap,
        val advancePx: Double,
        val canvasWidthPx: Int,
        val canvasHeightPx: Int,
        val fontPx: Int,
    )

    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = this@DioramaTextRasterizer.typeface
        textSize = DioramaTextRasterConst.RASTER_FONT_PX.toFloat()
        isSubpixelText = true
        letterSpacing = 0f
        textAlign = Paint.Align.LEFT
    }

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = this@DioramaTextRasterizer.typeface
        textSize = DioramaTextRasterConst.RASTER_FONT_PX.toFloat()
        isSubpixelText = true
        letterSpacing = 0f
        textAlign = Paint.Align.LEFT
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    /** 辉光绘制复用一支 Paint（逐字新建 Paint + Xfermode 是换行时的主要分配来源之一）。 */
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = this@DioramaTextRasterizer.typeface
        textSize = DioramaTextRasterConst.RASTER_FONT_PX.toFloat()
        isSubpixelText = true
        letterSpacing = 0f
        textAlign = Paint.Align.LEFT
        style = Paint.Style.FILL
        color = Color.WHITE
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    /** 复用 Canvas（每次绘制前 setBitmap、画完 detach，避免持有已回收位图）。 */
    private val baseCanvas = Canvas()
    private val glowCanvas = Canvas()

    /** 中央基线偏移 `(ascent + descent) / 2`：按字号缓存，避免每次 `paint.fontMetrics` 分配对象。 */
    private var metricsFontPx = -1f
    private var metricsMiddleOffset = 0f

    private fun middleOffset(fontPx: Float): Float {
        if (metricsFontPx != fontPx) {
            measurePaint.textSize = fontPx
            val fm = measurePaint.fontMetrics
            metricsMiddleOffset = (fm.ascent + fm.descent) / 2f
            metricsFontPx = fontPx
        }
        return metricsMiddleOffset
    }

    fun measure(text: String, fontPx: Float = DioramaTextRasterConst.RASTER_FONT_PX.toFloat()): Double {
        if (text.isEmpty()) return 0.0
        if (measurePaint.textSize != fontPx) measurePaint.textSize = fontPx
        return measurePaint.measureText(text).toDouble()
    }

    private fun setPaintSize(paint: Paint, fontPx: Float) {
        if (paint.textSize != fontPx) paint.textSize = fontPx
    }

    /** 栅格化一个单元（base + glow 同尺寸同画布位置，天然配准）。 */
    fun rasterUnit(text: String): UnitBitmap {
        val em = DioramaTextRasterConst.RASTER_FONT_PX.toFloat()
        val pad = ceil(em * DioramaTextRasterConst.GLOW_PAD_EM).toInt()
        val advancePx = max(1.0, ceil(measure(text)))
        val canvasWidthPx = advancePx.toInt() + pad * 2
        val canvasHeightPx = ceil(em * DioramaTextRasterConst.LINE_BAND_EM).toInt() + pad * 2
        val drawX = pad.toFloat()
        val centerY = canvasHeightPx / 2f

        setPaintSize(drawPaint, em)
        drawPaint.isAntiAlias = true
        drawPaint.color = Color.WHITE
        drawPaint.clearShadowLayer()
        drawPaint.xfermode = null
        val baseline = centerY - middleOffset(em)

        val baseBitmap = Bitmap.createBitmap(canvasWidthPx, canvasHeightPx, Bitmap.Config.ARGB_8888)
        baseCanvas.setBitmap(baseBitmap)
        baseCanvas.drawText(text, drawX, baseline, drawPaint)

        val glowBitmap = Bitmap.createBitmap(canvasWidthPx, canvasHeightPx, Bitmap.Config.ARGB_8888)
        glowCanvas.setBitmap(glowBitmap)
        drawGlowGlyph(glowCanvas, text, drawX, baseline, em * DioramaTextRasterConst.GLOW_BLUR_EM.toFloat())

        return UnitBitmap(
            base = baseBitmap,
            glow = glowBitmap,
            advancePx = advancePx,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
        )
    }

    /**
     * 纯辉光：把字形画到画布外 10000px，只让带偏移的阴影落在画布上（上游同款 `OFFSCREEN = 10000` 技巧）。
     * 四层阴影 `(blur,.95) (blur,.85) (2blur,.55) (2.9blur,.3)` 以 `lighter`（PorterDuff.ADD）累加。
     */
    private fun drawGlowGlyph(canvas: Canvas, text: String, x: Float, baseline: Float, blur: Float) {
        val offscreen = 10000f
        val paint = glowPaint
        paint.color = Color.WHITE
        fun haloPass(passBlur: Float, alpha: Float) {
            paint.setShadowLayer(
                passBlur,
                offscreen,
                0f,
                Color.argb((255f * alpha).roundToInt().coerceIn(0, 255), 255, 255, 255),
            )
            canvas.drawText(text, x - offscreen, baseline, paint)
        }
        haloPass(blur, 0.95f)
        haloPass(blur, 0.85f)
        haloPass(blur * 2f, 0.55f)
        haloPass(blur * 2.9f, 0.3f)
        paint.clearShadowLayer()
    }

    /** 栅格化整行（邻行用：纯白字形、小边距；超长行按 4096 上限缩字号，边距保持 26px）。 */
    fun rasterLine(text: String): LineBitmap {
        var fontPx = DioramaTextRasterConst.RASTER_FONT_PX
        val pad = ceil(fontPx * DioramaTextRasterConst.PLAIN_PAD_EM).toInt()
        var advancePx = max(1.0, ceil(measure(text, fontPx.toFloat())))
        if (advancePx + pad * 2 > DioramaTextRasterConst.MAX_CANVAS_PX) {
            val shrink = (DioramaTextRasterConst.MAX_CANVAS_PX - pad * 2) / advancePx
            fontPx = max(24, floor(fontPx * shrink).toInt())
            advancePx = max(1.0, ceil(measure(text, fontPx.toFloat())))
        }
        val canvasWidthPx = advancePx.toInt() + pad * 2
        val canvasHeightPx = ceil(fontPx * DioramaTextRasterConst.LINE_BAND_EM).toInt() + pad * 2

        setPaintSize(drawPaint, fontPx.toFloat())
        drawPaint.isAntiAlias = true
        drawPaint.color = Color.WHITE
        drawPaint.clearShadowLayer()
        drawPaint.xfermode = null
        val centerY = canvasHeightPx / 2f
        val baseline = centerY - middleOffset(fontPx.toFloat())

        val bitmap = Bitmap.createBitmap(canvasWidthPx, canvasHeightPx, Bitmap.Config.ARGB_8888)
        baseCanvas.setBitmap(bitmap)
        baseCanvas.drawText(text, pad.toFloat(), baseline, drawPaint)
        return LineBitmap(
            bitmap = bitmap,
            advancePx = advancePx,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            fontPx = fontPx,
        )
    }
}
