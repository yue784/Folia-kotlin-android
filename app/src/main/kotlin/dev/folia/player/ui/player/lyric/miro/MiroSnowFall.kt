package dev.folia.player.ui.player.lyric.miro

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * 雪夜窗外正在下的雪（上游 `nebbia/nebbiaSnowFall.ts` 一比一移植）：
 * 远、中两层一直往下落，远的小、淡、慢，中的大一点、清楚一点；跟着车速往后斜，
 * 左右轻轻晃，转得慢，落出画面从顶上再来。排成 10 个 float 一片供绘制层画白圆。
 */
internal class MiroSnowFall(private val rows: Int) {

    private class Falling(
        var x: Float,
        var y: Float,
        var r: Float,
        var rot: Float,
        var spin: Float,
        var row: Int,
        var vy: Float,
        var sa: Float,
        var sf: Float,
        var sp: Float,
    )

    private class LayerSpec(
        val n: Int,
        val r0: Float,
        val r1: Float,
        val vy0: Float,
        val vy1: Float,
        val alpha: Float,
        val sway0: Float,
        val sway1: Float,
    )

    private val layers = arrayOf(ArrayList<Falling>(), ArrayList<Falling>())
    private var W = 0f
    private var H = 0f
    private var k = 1f
    private val random = Random(System.nanoTime())

    private fun rand(a: Float, b: Float): Float = a + random.nextFloat() * (b - a)

    private fun spec(li: Int): LayerSpec = if (li == 0) FAR else MID

    fun resize(width: Float, height: Float) {
        W = width
        H = height
        k = height / 1000f
        layers[0].clear()
        layers[1].clear()
    }

    val count: Int get() = layers[0].size + layers[1].size

    fun step(dt: Double, amount: Float, wind: Float) {
        if (W <= 0f || H <= 0f) return
        val slant = slantOf(wind)
        val area = W * H / (1280f * 720f)
        for (li in 0 until 2) {
            val s = spec(li)
            val list = layers[li]
            val want = (s.n * amount * area).toDouble().let { Math.round(it).toInt() }
            while (list.size < want) list.add(make(li, random.nextFloat() * H))
            while (list.size > want) list.removeAt(list.size - 1)
            val m = 20f * k
            val dtF = dt.toFloat()
            for (f in list) {
                f.y += f.vy * dtF
                f.x += f.vy * slant * dtF
                f.rot += f.spin * dtF
                if (f.y > H + m) {
                    val fresh = make(li, -m)
                    f.x = fresh.x; f.y = fresh.y; f.r = fresh.r; f.rot = fresh.rot
                    f.spin = fresh.spin; f.row = fresh.row; f.vy = fresh.vy
                    f.sa = fresh.sa; f.sf = fresh.sf; f.sp = fresh.sp
                }
                if (f.x < -m) f.x += W + 2f * m else if (f.x > W + m) f.x -= W + 2f * m
            }
        }
    }

    private fun make(li: Int, y: Float): Falling {
        val s = spec(li)
        val scale = k
        return Falling(
            x = random.nextFloat() * W,
            y = y,
            r = rand(s.r0, s.r1) * scale,
            rot = random.nextFloat() * (2f * PI.toFloat()),
            spin = rand(-0.6f, 0.6f),
            row = floor(random.nextFloat() * rows).toInt(),
            vy = rand(s.vy0, s.vy1) * scale,
            sa = rand(s.sway0, s.sway1) * scale,
            sf = rand(0.8f, 1.6f),
            sp = random.nextFloat() * (2f * PI.toFloat()),
        )
    }

    /** 排进 [out]（从第 0 片起，远层在前）；每片 10 个 float，下标 6 是透明度。 */
    fun pack(out: FloatArray, t: Double) {
        var o = 0
        for (li in 0 until 2) {
            val s = spec(li)
            for (f in layers[li]) {
                if (o + FLAKE_FLOATS > out.size) return
                out[o] = (f.x + sin(t * f.sf + f.sp) * f.sa).toFloat()
                out[o + 1] = f.y
                out[o + 2] = f.r
                out[o + 3] = f.rot
                out[o + 4] = 0f
                out[o + 5] = f.row.toFloat()
                out[o + 6] = s.alpha
                out[o + 7] = if (li == 0) 0.2f else 0.55f
                out[o + 8] = 1f
                out[o + 9] = 1f
                o += FLAKE_FLOATS
            }
        }
    }

    companion object {
        const val FLAKE_FLOATS = 10

        private const val SPEED = 0.55f

        /** 车速带的风：比车速涨得快。 */
        private fun gustOf(wind: Float): Float = wind * (1f + 0.5f * (wind - 1f))

        /** 风把雪往后（画面左边）带：每往下落 1 像素横着走几像素。 */
        fun slantOf(wind: Float): Float = -0.45f * max(0f, gustOf(wind))

        private val FAR = LayerSpec(
            n = 240, r0 = 0.9f, r1 = 1.7f, vy0 = 45f, vy1 = 75f,
            alpha = 0.3f, sway0 = 1f, sway1 = 3f,
        )
        private val MID = LayerSpec(
            n = 70, r0 = 2f, r1 = 3.2f, vy0 = 95f, vy1 = 140f,
            alpha = 0.5f, sway0 = 2f, sway1 = 5f,
        )
    }
}
