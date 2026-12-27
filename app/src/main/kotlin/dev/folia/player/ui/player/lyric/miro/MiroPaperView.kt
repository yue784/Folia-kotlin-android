package dev.folia.player.ui.player.lyric.miro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * 米偌纸面层（上游 `drawMiroPaper`：1600×900 坐标的径向渐变 + 36 条正弦细线）。
 *
 * 纸面只依赖播放时间与音频功率，波形变化极慢（相位速率 0.74 / 0.87 rad/s），
 * 因此拆成独立 View 并节流到约 30fps；歌词层 [MiroCanvasView] 仍逐帧更新，
 * 这样在竖屏高分屏上把最重的全屏渐变与 36 条长路径开销减半，视觉与上游一致。
 */
internal class MiroPaperView(context: Context) : View(context) {

    @Volatile
    var palette: MiroPalette? = null
        private set

    @Volatile
    var frozen: Boolean = false
        private set

    @Volatile
    var timeMs: Long = 0L
        private set

    @Volatile
    var powerRatio: Float = 0f
        private set

    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val wavePath = Path()
    private val wave = MiroPaperWave()
    private val waveY = FloatArray(MiroPaperWave.SAMPLE_COUNT)
    // -1 表示尚未绘制；不能用 Long.MIN_VALUE，ms - Long.MIN_VALUE 会溢出成负数导致首帧永不重绘。
    private var lastDrawMs = -1L
    private var gradientCx = Float.NaN
    private var gradientPalette: MiroPalette? = null

    fun updateSpec(value: MiroPalette, frozen: Boolean) {
        if (palette != value || this.frozen != frozen) {
            palette = value
            this.frozen = frozen
            lastDrawMs = -1L
            invalidate()
        }
    }

    fun setTime(ms: Long, power: Float) {
        timeMs = ms
        powerRatio = power
        if (frozen) return
        if (shouldRedrawThrottled(ms, lastDrawMs)) {
            lastDrawMs = ms
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lastDrawMs = -1L
    }

    override fun onDraw(canvas: Canvas) {
        val p = palette ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val time = if (frozen) 74.0 else timeMs / 1000.0
        val power = if (frozen) 0f else powerRatio.coerceIn(0f, 1f)
        canvas.save()
        canvas.scale(w / 1600f, h / 900f)
        drawPaper(canvas, time, power, p)
        canvas.restore()
    }

    private fun drawPaper(canvas: Canvas, time: Double, power: Float, palette: MiroPalette) {
        // 渐变中心移动极慢（cos(0.4t) ≤ 176 纸面单位/秒），量化到 8 单位缓存 Shader，
        // 中心偏移 ≤ 0.5%，native Shader 重建次数降低约 87%。
        val cx = ((800f + 440f * cos(0.4 * time).toFloat()) / GRADIENT_QUANTUM).roundToInt() * GRADIENT_QUANTUM
        if (gradientPalette != palette || gradientCx != cx) {
            paperPaint.shader = RadialGradient(
                cx.toFloat(),
                380f,
                10f,
                800f,
                450f,
                1060f,
                longArrayOf(
                    android.graphics.Color.pack(palette.center),
                    android.graphics.Color.pack(palette.edge),
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            gradientPalette = palette
            gradientCx = cx
        }
        canvas.drawRect(0f, 0f, 1600f, 900f, paperPaint)
        wavePaint.color = palette.wave
        val amplitude = 40f * minOf(1f, maxOf(0f, power))
        for (k in 0 until 36) {
            wave.fillLine(k, time, amplitude, waveY)
            wavePath.rewind()
            var i = 0
            var x = MiroPaperWave.X_MIN
            while (i < MiroPaperWave.SAMPLE_COUNT) {
                if (i == 0) wavePath.moveTo(x.toFloat(), waveY[i])
                else wavePath.lineTo(x.toFloat(), waveY[i])
                x += MiroPaperWave.X_STEP
                i++
            }
            canvas.drawPath(wavePath, wavePaint)
        }
    }

}

/** 30fps 节流判定：首次绘制、seek 回退、或距上次重绘达到 [PAPER_FRAME_MS] 时重绘。 */
internal fun shouldRedrawThrottled(ms: Long, lastDrawMs: Long): Boolean {
    if (lastDrawMs < 0L || ms < lastDrawMs) return true
    return ms - lastDrawMs >= PAPER_FRAME_MS
}

private const val PAPER_FRAME_MS = 33L
private const val GRADIENT_QUANTUM = 8f
