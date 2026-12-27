package dev.folia.player.ui.player.lyric.miro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 雪夜飘雪层：上游 `MiroSnowNight.tsx` 里的第二张 2D 画布（`flakes`）。
 *
 * 向上游一样按 1/30 秒节流：|Δt| < 1/30 的帧不推进雪花、沿用上一帧的时间；
 * 视图本身也按 33ms 节流重绘，避免 60fps 下反复绘制同一帧雪花占满主线程。
 * 雪画布逻辑尺寸取 CSS 尺寸 × `min(1, 1440/w, 900/h)`，本视图按比例缩放绘制。
 */
internal class MiroSnowFlakesView(context: Context) : View(context) {

    @Volatile
    var timeMs: Long = 0L
        private set

    @Volatile
    var frozen: Boolean = false
        set(value) {
            field = value
            lastDrawMs = -1L
            invalidate()
        }

    private var lastDrawMs = -1L

    fun setTime(ms: Long) {
        timeMs = ms
        if (shouldRedrawThrottled(ms, lastDrawMs)) {
            lastDrawMs = ms
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lastDrawMs = -1L
    }

    private val fall = MiroSnowFall(1)
    private var previous = Double.NEGATIVE_INFINITY
    private var snowW = 0
    private var snowH = 0
    private var packed = FloatArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density
        val cssW = w / density
        val cssH = h / density
        val ratio = min(1f, min(1440f / cssW, 900f / cssH))
        val nw = max(1, (cssW * ratio).roundToInt())
        val nh = max(1, (cssH * ratio).roundToInt())
        if (nw != snowW || nh != snowH) {
            snowW = nw
            snowH = nh
            fall.resize(nw.toFloat(), nh.toFloat())
            previous = Double.NEGATIVE_INFINITY
        }
        val t = if (frozen) 74.0 else timeMs / 1000.0
        val dt = t - previous
        if (abs(dt) >= 1.0 / 30.0) {
            previous = t
            fall.step(if (dt > 0.0 && dt < 0.25) dt else 0.0, 1f, 0.55f)
        }
        val packT = if (previous.isInfinite()) 0.0 else previous
        val end = fall.count * MiroSnowFall.FLAKE_FLOATS
        if (packed.size < end) packed = FloatArray(end)
        fall.pack(packed, packT)

        canvas.save()
        canvas.scale(w / snowW.toFloat(), h / snowH.toFloat())
        var i = 0
        while (i < end) {
            paint.alpha = (packed[i + 6] * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(packed[i], packed[i + 1], packed[i + 2], paint)
            i += MiroSnowFall.FLAKE_FLOATS
        }
        canvas.restore()
    }
}
