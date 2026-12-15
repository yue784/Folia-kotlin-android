package dev.folia.player.ui.player.lyric.hanabi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLUtils
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 拼贴件的纹理（上游 `collage/collagePainters.ts`）。
 *
 * 上游在 Canvas 2D 上把每个件画好再当 Pixi 纹理用，这里原样搬到 Android 的 [Canvas]/[Bitmap]：
 * 贴纸是「模切贴纸」的样子（形状 + 一圈粗白边 + 偏移的浅阴影），胶带半透明、两端锯齿，
 * 装饰带是可以沿长度平铺的一节，图标贴纸带粗白边和彩色描线。
 *
 * 颜色直接画进纹理（白边、深色字不跟着 tint 变），所以 key 里带颜色。
 * 纹理只在 GL 线程建，建好按 key 缓存；一个场景单元销毁时一起释放。
 */
class HanabiCollageTextures(
    typeface: Typeface?,
    private val scale: Double = 2.0,
) {

    /** 贴纸纹理的基准边长（逻辑像素）；精灵按需要的尺寸缩放。 */
    val stickerPx = 112.0

    /**
     * 圆体粗字：上游 POP_FONT_FAMILIES 优先圆体、字重 800，系统取不到时回落到主题字体。
     * Android 上 `sans-serif-rounded` 就是同族圆体；低版本没有按字重建字体的接口，退回 BOLD。
     */
    private val pop = if (android.os.Build.VERSION.SDK_INT >= 28) {
        runCatching { Typeface.Builder("sans-serif-rounded").setWeight(800).build() }
            .getOrDefault(typeface ?: Typeface.DEFAULT_BOLD)
    } else {
        runCatching { Typeface.create("sans-serif-rounded", Typeface.BOLD) }
            .getOrDefault(typeface ?: Typeface.DEFAULT_BOLD)
    }

    /** 一张上传好的纹理：GL id 与逻辑尺寸（像素 / 倍率之前）。 */
    class Tex(val id: Int, val width: Double, val height: Double)

    private val cache = HashMap<String, Tex>()
    private var released = false

    val isReleased: Boolean get() = released

    // ─── 画布 ────────────────────────────────────────────────────────────

    private class Sheet(val bitmap: Bitmap, val canvas: Canvas)

    private fun sheet(width: Double, height: Double): Sheet {
        val w = max(1, Math.ceil(width * scale).toInt())
        val h = max(1, Math.ceil(height * scale).toInt())
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale.toFloat(), scale.toFloat())
        return Sheet(bitmap, canvas)
    }

    private fun paint(color: Int, alpha: Float = 1f, stroke: Float = 0f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = alpha(color, alpha)
        style = if (stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
        if (stroke > 0f) strokeWidth = stroke
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private fun textPaint(color: Int, px: Double): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = px.toFloat()
        textAlign = Paint.Align.CENTER
        typeface = pop
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private fun alpha(color: Int, a: Float): Int {
        val al = (a.coerceIn(0f, 1f) * 255).toInt()
        return Color.argb(al, (color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF)
    }

    private fun upload(key: String, sheet: Sheet, repeat: Boolean = false): Tex {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val id = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val wrap = if (repeat) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, sheet.bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        val tex = Tex(id, sheet.bitmap.width / scale, sheet.bitmap.height / scale)
        sheet.bitmap.recycle()
        cache[key] = tex
        return tex
    }

    private fun cached(key: String, width: Double, height: Double, paint: (Canvas) -> Unit): Tex {
        cache[key]?.let { return it }
        val sheet = sheet(width, height)
        paint(sheet.canvas)
        return upload(key, sheet)
    }

    // ─── 形状 ────────────────────────────────────────────────────────────

    private fun pathHeart(p: Path, c: Double, r: Double) {
        p.moveTo(c.toFloat(), (c + r * 0.85).toFloat())
        p.cubicTo(
            (c - r * 1.25).toFloat(), (c + r * 0.05).toFloat(),
            (c - r * 0.95).toFloat(), (c - r * 0.95).toFloat(),
            c.toFloat(), (c - r * 0.42).toFloat(),
        )
        p.cubicTo(
            (c + r * 0.95).toFloat(), (c - r * 0.95).toFloat(),
            (c + r * 1.25).toFloat(), (c + r * 0.05).toFloat(),
            c.toFloat(), (c + r * 0.85).toFloat(),
        )
        p.close()
    }

    private fun pathStar(p: Path, c: Double, r: Double, points: Int, inner: Double) {
        val rot = -Math.PI / 2
        for (i in 0 until points * 2) {
            val radius = if (i % 2 == 0) r else r * inner
            val angle = rot + i * Math.PI / points
            val x = (c + cos(angle) * radius).toFloat()
            val y = (c + sin(angle) * radius).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun pathSparkle(p: Path, c: Double, r: Double) {
        val pinch = r * 0.16
        p.moveTo(c.toFloat(), (c - r).toFloat())
        p.quadTo((c + pinch).toFloat(), (c - pinch).toFloat(), (c + r).toFloat(), c.toFloat())
        p.quadTo((c + pinch).toFloat(), (c + pinch).toFloat(), c.toFloat(), (c + r).toFloat())
        p.quadTo((c - pinch).toFloat(), (c + pinch).toFloat(), (c - r).toFloat(), c.toFloat())
        p.quadTo((c - pinch).toFloat(), (c - pinch).toFloat(), c.toFloat(), (c - r).toFloat())
        p.close()
    }

    private fun pathFlower(p: Path, c: Double, r: Double) {
        for (i in 0 until 5) {
            val angle = -Math.PI / 2 + i * Math.PI * 2 / 5
            val ox = c + cos(angle) * r * 0.55
            val oy = c + sin(angle) * r * 0.55
            p.addOval(RectF((ox - r * 0.42).toFloat(), (oy - r * 0.42).toFloat(), (ox + r * 0.42).toFloat(), (oy + r * 0.42).toFloat()), Path.Direction.CW)
        }
    }

    private fun pathCloud(p: Path, c: Double, r: Double) {
        val bumps = arrayOf(
            doubleArrayOf(-0.5, 0.15, 0.38),
            doubleArrayOf(-0.12, -0.18, 0.48),
            doubleArrayOf(0.38, -0.02, 0.42),
            doubleArrayOf(0.62, 0.25, 0.28),
            doubleArrayOf(0.05, 0.3, 0.4),
        )
        for (b in bumps) {
            val ox = c + b[0] * r
            val oy = c + b[1] * r
            val k = b[2] * r
            p.addOval(RectF((ox - k).toFloat(), (oy - k).toFloat(), (ox + k).toFloat(), (oy + k).toFloat()), Path.Direction.CW)
        }
    }

    private fun pathRibbon(p: Path, c: Double, r: Double) {
        p.moveTo(c.toFloat(), c.toFloat())
        p.cubicTo(
            (c - r * 0.5).toFloat(), (c - r * 0.75).toFloat(),
            (c - r * 1.05).toFloat(), (c - r * 0.55).toFloat(),
            (c - r * 0.95).toFloat(), c.toFloat(),
        )
        p.cubicTo(
            (c - r * 1.05).toFloat(), (c + r * 0.55).toFloat(),
            (c - r * 0.5).toFloat(), (c + r * 0.75).toFloat(),
            c.toFloat(), c.toFloat(),
        )
        p.cubicTo(
            (c + r * 0.5).toFloat(), (c - r * 0.75).toFloat(),
            (c + r * 1.05).toFloat(), (c - r * 0.55).toFloat(),
            (c + r * 0.95).toFloat(), c.toFloat(),
        )
        p.cubicTo(
            (c + r * 1.05).toFloat(), (c + r * 0.55).toFloat(),
            (c + r * 0.5).toFloat(), (c + r * 0.75).toFloat(),
            c.toFloat(), c.toFloat(),
        )
        p.addOval(RectF((c - r * 0.24).toFloat(), (c - r * 0.24).toFloat(), (c + r * 0.24).toFloat(), (c + r * 0.24).toFloat()), Path.Direction.CW)
    }

    private fun pathCat(p: Path, c: Double, r: Double) {
        p.addOval(
            RectF((c - r * 0.78).toFloat(), (c + r * 0.12 - r * 0.78).toFloat(), (c + r * 0.78).toFloat(), (c + r * 0.12 + r * 0.78).toFloat()),
            Path.Direction.CW,
        )
        p.moveTo((c - r * 0.72).toFloat(), (c - r * 0.2).toFloat())
        p.lineTo((c - r * 0.62).toFloat(), (c - r * 0.95).toFloat())
        p.lineTo((c - r * 0.12).toFloat(), (c - r * 0.6).toFloat())
        p.close()
        p.moveTo((c + r * 0.72).toFloat(), (c - r * 0.2).toFloat())
        p.lineTo((c + r * 0.62).toFloat(), (c - r * 0.95).toFloat())
        p.lineTo((c + r * 0.12).toFloat(), (c - r * 0.6).toFloat())
        p.close()
    }

    private fun pathBubble(p: Path, c: Double, r: Double) {
        val w = r
        val h = r * 0.72
        val top = c - h * 0.95
        val radius = h * 0.55
        p.addRoundRect(
            RectF((c - w).toFloat(), top.toFloat(), (c + w).toFloat(), (top + h * 1.6).toFloat()),
            radius.toFloat(), radius.toFloat(), Path.Direction.CW,
        )
        p.moveTo((c - w * 0.35).toFloat(), (top + h * 1.55).toFloat())
        p.lineTo((c - w * 0.62).toFloat(), (top + h * 2.15).toFloat())
        p.lineTo((c - w * 0.02).toFloat(), (top + h * 1.55).toFloat())
        p.close()
    }

    private fun shapePath(shape: HanabiStickerShape, c: Double, r: Double): Path {
        val p = Path()
        when (shape) {
            HanabiStickerShape.HEART -> pathHeart(p, c, r)
            HanabiStickerShape.STAR -> pathStar(p, c, r, 5, 0.48)
            HanabiStickerShape.SPARKLE -> pathSparkle(p, c, r)
            HanabiStickerShape.FLOWER -> pathFlower(p, c, r)
            HanabiStickerShape.CLOUD -> pathCloud(p, c, r)
            HanabiStickerShape.RIBBON -> pathRibbon(p, c, r)
            HanabiStickerShape.CAT -> pathCat(p, c, r)
            HanabiStickerShape.BUBBLE -> pathBubble(p, c, r)
        }
        return p
    }

    // ─── 贴纸 ────────────────────────────────────────────────────────────

    fun sticker(shape: HanabiStickerShape, color: Int, label: String?): Tex {
        val side = stickerPx
        return cached("sticker:${shape.key}:$color:${label ?: ""}", side, side) { canvas ->
            val c = side / 2
            val r = side * 0.34
            val path = shapePath(shape, c, r)
            val shadow = alpha(0x1e1030, 0.28f)

            // 阴影：整个贴纸（含白边）往右下偏一点的半透明深色。
            canvas.save()
            canvas.translate((side * 0.035).toFloat(), (side * 0.05).toFloat())
            val line = (side * 0.13).toFloat()
            canvas.drawPath(path, paint(shadow, 1f, line).apply { style = Paint.Style.STROKE })
            canvas.drawPath(path, paint(shadow))
            canvas.restore()

            // 白边：描粗边再填充。
            val white = paint(Color.WHITE, 1f, line)
            canvas.drawPath(path, white)
            canvas.drawPath(path, paint(Color.WHITE))

            // 本体。
            canvas.drawPath(path, paint(color))

            // 高光：左上一小块白。
            canvas.save()
            canvas.clipPath(path)
            val hi = RectF(
                (c - r * 0.35 - r * 0.28).toFloat(), (c - r * 0.4 - r * 0.16).toFloat(),
                (c - r * 0.35 + r * 0.28).toFloat(), (c - r * 0.4 + r * 0.16).toFloat(),
            )
            canvas.rotate(-34f, (c - r * 0.35).toFloat(), (c - r * 0.4).toFloat())
            canvas.drawOval(hi, paint(Color.WHITE, 0.4f))
            canvas.restore()

            if (shape == HanabiStickerShape.CAT) drawCatFace(canvas, c, r)
            if (!label.isNullOrEmpty()) drawStickerLabel(canvas, c, r, label)
        }
    }

    private fun drawCatFace(canvas: Canvas, c: Double, r: Double) {
        val ink = 0x2b1f3d
        canvas.drawCircle((c - r * 0.3).toFloat(), (c + r * 0.08).toFloat(), (r * 0.08).toFloat(), paint(ink))
        canvas.drawCircle((c + r * 0.3).toFloat(), (c + r * 0.08).toFloat(), (r * 0.08).toFloat(), paint(ink))
        val mouth = paint(ink, 1f, (r * 0.07).toFloat())
        val rect = RectF((c - r * 0.18).toFloat(), (c + r * 0.19).toFloat(), (c + r * 0.0).toFloat(), (c + r * 0.37).toFloat())
        canvas.drawArc(rect, 10f, 160f, false, mouth)
        val rect2 = RectF((c + r * 0.0).toFloat(), (c + r * 0.19).toFloat(), (c + r * 0.18).toFloat(), (c + r * 0.37).toFloat())
        canvas.drawArc(rect2, 10f, 160f, false, mouth)
        val blush = paint(0xff78a0, 0.55f)
        canvas.drawOval(
            RectF((c - r * 0.62).toFloat(), (c + r * 0.23).toFloat(), (c - r * 0.38).toFloat(), (c + r * 0.37).toFloat()),
            blush,
        )
        canvas.drawOval(
            RectF((c + r * 0.38).toFloat(), (c + r * 0.23).toFloat(), (c + r * 0.62).toFloat(), (c + r * 0.37).toFloat()),
            blush,
        )
    }

    private fun drawStickerLabel(canvas: Canvas, c: Double, r: Double, label: String) {
        var px = r * 0.62
        while (px > 8 && measure(label, px) > r * 1.7) px -= 1
        val tp = textPaint(0x2b1f3d, px)
        tp.textAlign = Paint.Align.CENTER
        canvas.drawText(label, c.toFloat(), (c - r * 0.08 + px * 0.36).toFloat(), tp)
    }

    private fun measure(text: String, px: Double): Double {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px.toFloat()
            typeface = pop
        }
        return p.measureText(text).toDouble()
    }

    // ─── 胶带 ────────────────────────────────────────────────────────────

    fun tape(color: Int, pattern: HanabiTapePattern): Tex {
        val length = 160.0
        val width = 48.0
        return cached("tape:$color:${pattern.key}", length, width) { canvas ->
            val tooth = 6.0
            val shape = Path()
            shape.moveTo(0f, 0f)
            var y = 0.0
            while (y <= width) {
                shape.lineTo((if ((y / tooth).toInt() % 2 == 0) 0.0 else tooth * 0.7).toFloat(), y.toFloat())
                y += tooth
            }
            shape.lineTo(length.toFloat(), width.toFloat())
            y = width
            while (y >= 0) {
                shape.lineTo((if ((y / tooth).toInt() % 2 == 0) length else length - tooth * 0.7).toFloat(), y.toFloat())
                y -= tooth
            }
            shape.close()
            canvas.drawPath(shape, paint(color, 0.78f))

            canvas.save()
            canvas.clipPath(shape)
            when (pattern) {
                HanabiTapePattern.STRIPE -> {
                    val lp = paint(Color.WHITE, 0.55f, 7f)
                    var x = -width
                    while (x < length + width) {
                        canvas.drawLine(x.toFloat(), width.toFloat(), (x + width).toFloat(), 0f, lp)
                        x += 18
                    }
                }
                HanabiTapePattern.DOT -> {
                    val dp = paint(Color.WHITE, 0.65f)
                    y = 8.0
                    while (y < width) {
                        var x = if ((y / 16).toInt() % 2 == 0) 8.0 else 16.0
                        while (x < length) {
                            canvas.drawCircle(x.toFloat(), y.toFloat(), 3.2f, dp)
                            x += 16
                        }
                        y += 16
                    }
                }
                HanabiTapePattern.CHECK -> {
                    val cp = paint(Color.WHITE, 0.38f)
                    y = 0.0
                    while (y < width) {
                        var x = if ((y / 12).toInt() % 2 == 0) 0.0 else 12.0
                        while (x < length) {
                            canvas.drawRect(x.toFloat(), y.toFloat(), (x + 12).toFloat(), (y + 12).toFloat(), cp)
                            x += 24
                        }
                        y += 12
                    }
                }
            }
            canvas.restore()
        }
    }

    // ─── 纸片花纹 ────────────────────────────────────────────────────────

    fun pattern(kind: HanabiPatchPattern): Tex {
        val tile = 24.0
        return cached("pattern:${kind.key}", tile, tile) { canvas ->
            val white = paint(Color.WHITE)
            when (kind) {
                HanabiPatchPattern.GRID -> {
                    val lp = paint(Color.WHITE, 1f, 1.2f)
                    canvas.drawLine(0f, 0.6f, tile.toFloat(), 0.6f, lp)
                    canvas.drawLine(0.6f, 0f, 0.6f, tile.toFloat(), lp)
                }
                HanabiPatchPattern.DOTS -> {
                    canvas.drawCircle((tile / 4).toFloat(), (tile / 4).toFloat(), 2.4f, white)
                    canvas.drawCircle((tile * 3 / 4).toFloat(), (tile * 3 / 4).toFloat(), 2.4f, white)
                }
                HanabiPatchPattern.GINGHAM -> {
                    val gp = paint(Color.WHITE, 0.55f)
                    canvas.drawRect(0f, 0f, (tile / 2).toFloat(), tile.toFloat(), gp)
                    canvas.drawRect(0f, 0f, tile.toFloat(), (tile / 2).toFloat(), gp)
                }
                HanabiPatchPattern.PLAIN -> Unit
            }
        }
    }

    // ─── 装饰带 ──────────────────────────────────────────────────────────

    /** 整单元网点底纹的一格（白点，靠 tint 上色；REPEAT 平铺）。 */
    fun dotTile(): Tex {
        val tile = 26.0
        val key = "dot-tile"
        cache[key]?.let { return it }
        val sheet = sheet(tile, tile)
        val white = paint(Color.WHITE)
        sheet.canvas.drawCircle((tile / 4).toFloat(), (tile / 4).toFloat(), 1.6f, white)
        sheet.canvas.drawCircle((tile * 3 / 4).toFloat(), (tile * 3 / 4).toFloat(), 1.6f, white)
        return upload(key, sheet, repeat = true)
    }

    fun strip(style: HanabiStripStyle, color: Int, thickness: Double): Tex {
        val height = max(10.0, Math.round(thickness).toDouble())
        val key = "strip:${style.key}:$color:${height.toInt()}"
        cache[key]?.let { return it }
        val painted = when (style) {
            HanabiStripStyle.FILM -> film(color, height)
            HanabiStripStyle.CUT -> cut(color, height)
            HanabiStripStyle.LACE -> lace(color, height)
        }
        return upload(key, painted)
    }

    /** 胶片：深色片基，上下两排齿孔挖空，中间三格画面（三种粉彩，各有一个白色小图案）。 */
    private fun film(color: Int, height: Double): Sheet {
        val frame = height * 1.18
        val width = Math.round(frame * 3).toDouble()
        val sheet = sheet(width, height)
        val canvas = sheet.canvas
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint(HANABI_CANDY_INK, 0.92f))
        // 齿孔：圆角小方孔，挖空（CLEAR 即 destination-out）。
        val pitch = frame / 4
        val holeW = pitch * 0.48
        val holeH = height * 0.11
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(Color.BLACK)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        var k = 0
        while (k < 12) {
            val x = k * pitch + (pitch - holeW) / 2
            for (y in doubleArrayOf(height * 0.07, height * 0.93 - holeH)) {
                val rect = RectF(x.toFloat(), y.toFloat(), (x + holeW).toFloat(), (y + holeH).toFloat())
                canvas.drawRoundRect(rect, (holeH * 0.3).toFloat(), (holeH * 0.3).toFloat(), clear)
            }
            k += 1
        }
        // 画面格。
        val base = HANABI_CANDY.indexOf(color).coerceAtLeast(0)
        val colors = intArrayOf(color, HANABI_CANDY[(base + 2) % HANABI_CANDY.size], HANABI_CANDY[(base + 4) % HANABI_CANDY.size])
        val icons = arrayOf(HanabiStickerShape.HEART, HanabiStickerShape.STAR, HanabiStickerShape.SPARKLE)
        for (i in 0 until 3) {
            val x = i * frame + frame * 0.07
            val y = height * 0.25
            val w = frame * 0.86
            val h = height * 0.5
            canvas.drawRoundRect(
                RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat()),
                (h * 0.12).toFloat(), (h * 0.12).toFloat(), paint(colors[i], 0.92f),
            )
            canvas.drawRoundRect(
                RectF((x + w * 0.06).toFloat(), (y + h * 0.1).toFloat(), (x + w * 0.46).toFloat(), (y + h * 0.26).toFloat()),
                (h * 0.08).toFloat(), (h * 0.08).toFloat(), paint(Color.WHITE, 0.28f),
            )
            canvas.save()
            canvas.translate((x + w / 2).toFloat(), (y + h / 2).toFloat())
            canvas.drawPath(shapePath(icons[i], 0.0, h * 0.24), paint(Color.WHITE, 0.9f))
            canvas.restore()
        }
        return sheet
    }

    /** 剪切线：一段虚线（圆头）+ 底下一道浅阴影，线上下留白给剪刀。 */
    private fun cut(color: Int, height: Double): Sheet {
        val period = max(10.0, height * 0.9)
        val sheet = sheet(period, height)
        val canvas = sheet.canvas
        val line = max(2.0, height * 0.11)
        val dash = period * 0.55
        canvas.drawLine(
            line.toFloat(), (height / 2 + line * 0.6).toFloat(),
            (line + dash - line).toFloat(), (height / 2 + line * 0.6).toFloat(),
            paint(0x1e1030, 0.35f, line.toFloat()),
        )
        canvas.drawLine(
            line.toFloat(), (height / 2).toFloat(),
            (line + dash - line).toFloat(), (height / 2).toFloat(),
            paint(color, 1f, line.toFloat()),
        )
        return sheet
    }

    /**
     * 蕾丝花边：白色蕾丝带身，上下两排细密的小波浪边（每个波浪里镂一个小孔），带身靠边各一排孔眼，
     * 中间穿一条糖果色缎带（带一道高光）。
     */
    private fun lace(color: Int, height: Double): Sheet {
        val scallop = max(3.0, height * 0.21)
        val width = scallop * 4
        val sheet = sheet(width, height)
        val canvas = sheet.canvas
        val top = height * 0.25
        val bottom = height * 0.75
        val centers = doubleArrayOf(scallop, scallop * 3)

        fun shape(dy: Double): Path {
            val p = Path()
            p.addRect(0f, (top + dy).toFloat(), width.toFloat(), (bottom + dy).toFloat(), Path.Direction.CW)
            for (cx in centers) {
                val up = RectF((cx - scallop).toFloat(), (top + dy - scallop).toFloat(), (cx + scallop).toFloat(), (top + dy + scallop).toFloat())
                p.addArc(up, 0f, -180f)
                val down = RectF((cx - scallop).toFloat(), (bottom + dy - scallop).toFloat(), (cx + scallop).toFloat(), (bottom + dy + scallop).toFloat())
                p.addArc(down, 180f, -180f)
            }
            return p
        }

        canvas.drawPath(shape(height * 0.05), paint(0x1e1030, 0.22f))
        canvas.drawPath(shape(0.0), paint(Color.WHITE, 0.96f))

        // 镂空：波浪里的小孔、带身边上的孔眼。
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(Color.BLACK)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        for (cx in centers) {
            val holes = arrayOf(
                doubleArrayOf(top - scallop * 0.45, scallop * 0.3),
                doubleArrayOf(bottom + scallop * 0.45, scallop * 0.3),
                doubleArrayOf(top + height * 0.075, height * 0.035),
                doubleArrayOf(bottom - height * 0.075, height * 0.035),
            )
            for (hole in holes) {
                canvas.drawCircle(cx.toFloat(), hole[0].toFloat(), max(0.8, hole[1]).toFloat(), clear)
            }
        }

        // 缎带。
        val ribbonTop = height * 0.4
        val ribbonHeight = height * 0.2
        canvas.drawRect(0f, ribbonTop.toFloat(), width.toFloat(), (ribbonTop + ribbonHeight).toFloat(), paint(color))
        canvas.drawRect(
            0f, (ribbonTop + ribbonHeight * 0.18).toFloat(), width.toFloat(),
            (ribbonTop + ribbonHeight * 0.18 + max(1.0, ribbonHeight * 0.16)).toFloat(),
            paint(Color.WHITE, 0.45f),
        )
        canvas.drawRect(
            0f, (ribbonTop + ribbonHeight * 0.86).toFloat(), width.toFloat(),
            (ribbonTop + ribbonHeight * 0.86 + max(1.0, ribbonHeight * 0.14)).toFloat(),
            paint(0x2b1f3d, 0.16f),
        )
        return sheet
    }

    /** 剪刀：两个指环 + 两片在轴心交叉的刀刃，白身深色描边，尖朝 +x。 */
    fun scissors(thickness: Double): Tex {
        val side = max(20.0, Math.round(thickness * 2.3).toDouble())
        return cached("scissors:$side", side, side) { canvas ->
            val c = side / 2
            val ring = side * 0.15
            for (dir in intArrayOf(-1, 1)) {
                val blade = Path()
                blade.moveTo((c - side * 0.12).toFloat(), (c + dir * side * 0.1).toFloat())
                blade.quadTo(
                    (c + side * 0.15).toFloat(), (c - dir * side * 0.02).toFloat(),
                    (c + side * 0.46).toFloat(), (c - dir * side * 0.06).toFloat(),
                )
                blade.quadTo(
                    (c + side * 0.12).toFloat(), (c + dir * side * 0.08).toFloat(),
                    (c - side * 0.12).toFloat(), (c + dir * side * 0.16).toFloat(),
                )
                blade.close()
                canvas.drawPath(blade, paint(HANABI_CANDY_INK, 1f, (side * 0.09).toFloat()))
                canvas.drawPath(blade, paint(Color.WHITE))
            }
            for (dir in intArrayOf(-1, 1)) {
                val ox = (c - side * 0.28).toFloat()
                val oy = (c + dir * side * 0.2).toFloat()
                canvas.drawCircle(ox, oy, ring.toFloat(), paint(HANABI_CANDY_INK, 1f, (side * 0.1).toFloat()))
                canvas.drawCircle(ox, oy, ring.toFloat(), paint(HANABI_CANDY[0], 1f, (side * 0.06).toFloat()))
            }
            canvas.drawCircle((c - side * 0.06).toFloat(), c.toFloat(), (side * 0.04).toFloat(), paint(HANABI_CANDY_INK))
        }
    }

    // ─── 字 ──────────────────────────────────────────────────────────────

    /** 重复字的一个单元：空心描边字 + 间隔。 */
    fun echo(text: String, color: Int, size: Double, axis: HanabiEchoAxis): Tex {
        val px = max(10.0, Math.round(size).toDouble())
        val key = "echo:$text:$color:${px.toInt()}:${axis.key}"
        cache[key]?.let { return it }
        val textWidth = measure(text, px)
        val gapX = if (axis == HanabiEchoAxis.X) px * 0.6 else px * 0.2
        val width = Math.ceil(textWidth + gapX * 2)
        val height = Math.ceil(px * (if (axis == HanabiEchoAxis.X) 1.25 else 1.3))
        return cached(key, width, height) { canvas ->
            val tp = textPaint(color, px)
            tp.style = Paint.Style.STROKE
            tp.strokeWidth = max(1.5, px * 0.045).toFloat()
            canvas.drawText(text, (width / 2).toFloat(), (height * 0.52 + px * 0.36).toFloat(), tp)
        }
    }

    /** 粗字贴纸（开场标题卡的曲名）：彩色粗字 + 粗白边 + 深色硬阴影。 */
    fun sound(text: String, color: Int, size: Double): Tex {
        val px = max(12.0, Math.round(size).toDouble())
        val key = "sound:$text:$color:${px.toInt()}"
        cache[key]?.let { return it }
        val stroke = px * 0.2
        val shadow = px * 0.09
        val width = Math.ceil(measure(text, px) + stroke * 2 + shadow + px * 0.2)
        val height = Math.ceil(px * 1.35 + stroke * 2 + shadow)
        return cached(key, width, height) { canvas ->
            val x = (width / 2 - shadow / 2).toFloat()
            val y = (height / 2 - shadow / 2 + px * 0.36).toFloat()
            val tp = textPaint(color, px)
            tp.style = Paint.Style.STROKE
            tp.strokeWidth = (stroke * 2).toFloat()
            tp.color = alpha(0x2b1f3d, 0.9f)
            canvas.drawText(text, x + shadow.toFloat(), y + shadow.toFloat(), tp)
            tp.color = Color.WHITE
            canvas.drawText(text, x, y, tp)
            canvas.drawText(text, x, y, textPaint(color, px))
            tp.strokeWidth = max(1.0, px * 0.04).toFloat()
            tp.color = alpha(0x2b1f3d, 0.85f)
            canvas.drawText(text, x, y, tp)
        }
    }

    /** 标签：圆角胶囊里一行小字。 */
    fun label(text: String, color: Int, size: Double): Tex {
        val px = max(10.0, Math.round(size).toDouble())
        val key = "label:$text:$color:${px.toInt()}"
        cache[key]?.let { return it }
        val padX = px * 0.7
        val height = Math.ceil(px * 1.7)
        val width = Math.ceil(measure(text, px) + padX * 2)
        return cached(key, width + 4, height + 4) { canvas ->
            val h = height
            val w = width
            canvas.drawRoundRect(
                RectF(3f, 3f, (3 + w).toFloat(), (3 + h).toFloat()),
                (h / 2).toFloat(), (h / 2).toFloat(), paint(0x2b1f3d, 0.85f),
            )
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), (h / 2).toFloat(), (h / 2).toFloat(), paint(Color.WHITE))
            canvas.drawRoundRect(
                RectF(2f, 2f, (w - 2).toFloat(), (h - 2).toFloat()),
                ((h - 4) / 2).toFloat(), ((h - 4) / 2).toFloat(), paint(color),
            )
            canvas.drawText(text, (w / 2).toFloat(), (h * 0.54 + px * 0.36).toFloat(), textPaint(0x2b1f3d, px))
        }
    }

    /**
     * 图标贴纸：粗白边 + 彩色描线的图形（上游是 lucide 的 SVG 路径，这里内置同族的几个图形，
     * 取不到时退回五瓣花——与上游 `HANABI_FALLBACK_ICON` 的行为一致）。
     */
    fun icon(name: String, color: Int, size: Double): Tex {
        val side = max(16.0, Math.round(size).toDouble())
        val kind = HanabiIconKind.of(name)
        return cached("icon:${kind.key}:$color:${side.toInt()}", side, side) { canvas ->
            val pad = side * 0.16
            val k = (side - pad * 2) / 24.0
            canvas.save()
            canvas.translate(pad.toFloat(), pad.toFloat())
            canvas.scale(k.toFloat(), k.toFloat())
            fun draw(color2: Int, width: Double, dx: Double, dy: Double) {
                canvas.save()
                canvas.translate(dx.toFloat(), dy.toFloat())
                canvas.drawPath(iconPath(kind), paint(color2, 1f, width.toFloat()))
                canvas.restore()
            }
            draw(0x1e1030, 7.2, 0.7, 1.0)
            draw(Color.WHITE, 7.2, 0.0, 0.0)
            draw(color, 2.8, 0.0, 0.0)
            canvas.restore()
        }
    }

    /** 24×24 单位里的图标轮廓（与 lucide 的线框风格一致）。 */
    private fun iconPath(kind: HanabiIconKind): Path {
        val p = Path()
        when (kind) {
            HanabiIconKind.FLOWER -> {
                for (i in 0 until 5) {
                    val angle = -Math.PI / 2 + i * Math.PI * 2 / 5
                    val ox = 12 + cos(angle) * 4.6
                    val oy = 12 + sin(angle) * 4.6
                    p.addOval(RectF((ox - 4.2).toFloat(), (oy - 4.2).toFloat(), (ox + 4.2).toFloat(), (oy + 4.2).toFloat()), Path.Direction.CW)
                }
            }
            HanabiIconKind.STAR -> pathStar(p, 12.0, 10.0, 5, 0.46)
            HanabiIconKind.HEART -> pathHeart(p, 12.0, 9.0)
            HanabiIconKind.SPARKLE -> pathSparkle(p, 12.0, 10.0)
            HanabiIconKind.NOTE -> {
                p.addCircle(9f, 17f, 3f, Path.Direction.CW)
                p.moveTo(12f, 17f)
                p.lineTo(12f, 4f)
                p.lineTo(20f, 6.5f)
                p.lineTo(20f, 14f)
            }
            HanabiIconKind.CLOUD -> pathCloud(p, 12.0, 9.0)
        }
        return p
    }

    fun release() {
        if (released) return
        released = true
        for (tex in cache.values) GLES20.glDeleteTextures(1, intArrayOf(tex.id), 0)
        cache.clear()
    }

    companion object {
        /** 日系可爱 PV 的糖果色。 */
        val HANABI_CANDY = intArrayOf(0xffb3d1, 0xb8f2e6, 0xfff1a8, 0xd7c4ff, 0xffc9a8, 0xa8dcff)
        const val HANABI_CANDY_INK = 0x2b1f3d
        const val HANABI_DEEP_CARD = 0x1d1838
    }
}
