package dev.folia.player.ui.player.lyric.nebbia

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaRandom
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val BREATH_SCALE = 0.25f

private class Lobe(val x: Double, val y: Double, val rx: Double, val ry: Double)

private class BreathShape(val lobes: List<Lobe>, val cx: Double, val cy: Double, val ry: Double)

private class Puff(
    val b: BreathShape,
    val c0: Int,
    val g0: Int,
    val b0: Int,
    val u: Double,
)

/**
 * 让位/出场时的白气遮罩（移植上游 `nebbiaBreath.ts`）。
 *
 * 白气画在一张 1/4 分辨率的画布上：R 通道是形状，G 通道是浓度，B 通道是盖住的旧字糊开多少。
 * 每帧先只记下要画哪几口、浓淡和鼓开进度，和上一帧一样就不重画。
 */
class NebbiaBreathMask {

    var bitmap: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private set
    private var canvas = Canvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
    }
    private val clearPaint = Paint().apply { color = Color.BLACK }

    var active = false
        private set
    var version = 0
        private set

    private val puffs = ArrayList<Puff>()
    private val drawn = ArrayList<Puff>()

    fun resize(widthDp: Double, heightDp: Double) {
        val w = max(1, (widthDp * BREATH_SCALE).roundToInt())
        val h = max(1, (heightDp * BREATH_SCALE).roundToInt())
        if (bitmap.width != w || bitmap.height != h) {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            canvas = Canvas(bitmap)
        }
        drawn.clear()
        version += 1
    }

    fun begin() {
        puffs.clear()
    }

    /** 一句外框上的一口白气：`t0` 起在 `spread` 秒里从中线鼓开，到 `until` 再用 8 秒慢慢散。 */
    fun drawLine(
        line: NebbiaLaidLine,
        idx: Int,
        t: Double,
        t0: Double,
        until: Double,
        spread: Double,
        melt: Boolean,
    ) {
        if (t < t0) return
        val s = 1 - smooth(clamp((t - max(until, t0 + spread)) / 8.0))
        if (s <= 0.002) return
        val b = buildBreath(line, idx) ?: return
        val u = clamp((t - t0) / spread)
        val g0 = (255 * smooth(clamp(u * 1.4))).roundToInt()
        val b0 = if (melt) {
            (255 * smooth(clamp(u * 2.5)) * (1 - smooth(clamp((u - 0.8) / 0.2)))).roundToInt()
        } else {
            0
        }
        puffs += Puff(b, (255 * s).roundToInt(), g0, b0, u)
    }

    fun end() {
        active = puffs.isNotEmpty()
        if (samePuffs(puffs, drawn)) return
        canvas.drawColor(Color.BLACK)
        for (p in puffs) paintPuff(p)
        drawn.clear()
        drawn.addAll(puffs)
        version += 1
    }

    private fun samePuffs(a: List<Puff>, b: List<Puff>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            val x = a[i]
            val y = b[i]
            if (x.b !== y.b || x.c0 != y.c0 || x.g0 != y.g0 || x.b0 != y.b0 || x.u != y.u) return false
        }
        return true
    }

    private fun paintPuff(p: Puff) {
        val e = 1 - Math.pow(1 - p.u, 3.0)
        val kx = 0.7 + 0.3 * e
        val ky = 0.08 + 0.92 * e
        val b = p.b
        for (lb in b.lobes) {
            val x = b.cx + (lb.x - b.cx) * kx
            val y = b.cy + (lb.y - b.cy) * ky
            val rx = max(lb.rx * kx, 1e-3)
            val ry = max(lb.ry * ky, 4.0)
            val c0 = p.c0
            val colors = intArrayOf(
                Color.rgb(c0, p.g0, p.b0),
                Color.rgb((c0 * 0.7).roundToInt(), p.g0, p.b0),
                Color.rgb(0, p.g0, p.b0),
                Color.BLACK,
            )
            paint.shader = RadialGradient(
                0f, 0f, 1f,
                colors,
                floatArrayOf(0f, 0.45f, 0.999f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.save()
            canvas.translate((BREATH_SCALE * x).toFloat(), (BREATH_SCALE * y).toFloat())
            canvas.scale((BREATH_SCALE * rx).toFloat(), (BREATH_SCALE * ry).toFloat())
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
        paint.shader = null
    }

    private fun buildBreath(line: NebbiaLaidLine, idx: Int): BreathShape? {
        val rnd = NebbiaRandom.rng(idx * 6151 + 29)
        val r = NebbiaScene.lineRect(line)
        if (!r.x0.isFinite()) return null
        val cx = (r.x0 + r.x1) / 2
        val cy = (r.y0 + r.y1) / 2
        val rx = (r.x1 - r.x0) / 2 + r.s * 0.3
        val ry = (r.y1 - r.y0) / 2 + r.s * 0.3
        val lobes = ArrayList<Lobe>()
        lobes += Lobe(cx, cy, rx * 0.95, ry * 0.95)
        val n = 5 + Math.floor(rnd() * 2).toInt()
        val r0 = min(rx, ry)
        for (k in 0 until n) {
            val a = (k + rnd() * 0.6) / n * PI * 2
            val rr = r0 * (0.45 + rnd() * 0.25)
            lobes += Lobe(cx + cos(a) * rx * 0.6, cy + sin(a) * ry * 0.6, rr, rr)
        }
        return BreathShape(lobes, cx, cy, ry)
    }
}

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    max(minValue, min(maxValue, value))

private fun smooth(t: Double): Double = t * t * (3 - 2 * t)
