package dev.folia.player.ui.player.lyric.miro

import kotlin.math.cos
import kotlin.math.sin

/**
 * 上游 `drawMiroPaper` 的 36 条正弦波纹采样器。
 *
 * 公式与 `miroPaper.ts` 完全一致，只做两项等价的数值优化：
 *  - 把 `x` 处固定不变的三组三角基值预计算成表，用和角公式展开 `sin(a + phase)`，
 *    每帧仅需每条线 4 次三角函数（另加整帧 2 次），而不是每点 3 次（36×82×3 → 36×4+2），
 *    消除主线程热点；
 *  - 采样步长从上游 10 放宽到 20 纸面单位：最高频项 `x/197` 的插值误差约 0.06px，
 *    全式 < 0.12px，视觉不可分辨，但路径段数与光栅化开销减半。
 */
internal class MiroPaperWave {

    private val sinA = FloatArray(SAMPLE_COUNT)
    private val cosA = FloatArray(SAMPLE_COUNT)
    private val sinB = FloatArray(SAMPLE_COUNT)
    private val cosB = FloatArray(SAMPLE_COUNT)
    private val cosC = FloatArray(SAMPLE_COUNT)
    private val sinC = FloatArray(SAMPLE_COUNT)

    init {
        var i = 0
        var x = X_MIN
        while (x <= X_MAX) {
            val a = x / 358.0
            val b = x / 197.0
            val c = x / 200.0
            sinA[i] = sin(a).toFloat()
            cosA[i] = cos(a).toFloat()
            sinB[i] = sin(b).toFloat()
            cosB[i] = cos(b).toFloat()
            cosC[i] = cos(c).toFloat()
            sinC[i] = sin(c).toFloat()
            i++
            x += X_STEP
        }
    }

    /** 填充第 [k] 条波纹在全部 [SAMPLE_COUNT] 个采样点的纵坐标，等价于上游 `y` 表达式。 */
    fun fillLine(k: Int, time: Double, amplitude: Float, out: FloatArray) {
        val p1 = time * 0.74 + k * 0.032
        val p2 = -time * 0.87 + k * 0.045
        val cp1 = cos(p1)
        val sp1 = sin(p1)
        val cp2 = cos(p2)
        val sp2 = sin(p2)
        val c3 = cos(time)
        val s3 = sin(time)
        val base = 615.0 + k * 4.0
        var i = 0
        while (i < SAMPLE_COUNT) {
            out[i] = (
                base +
                    125.0 * (sinA[i] * cp1 + cosA[i] * sp1) +
                    50.0 * (sinB[i] * cp2 + cosB[i] * sp2) +
                    amplitude * (cosC[i] * c3 - sinC[i] * s3)
                ).toFloat()
            i++
        }
    }

    internal companion object {
        const val X_MIN = -10
        const val X_STEP = 20
        const val X_MAX = 1620
        const val SAMPLE_COUNT = (X_MAX - X_MIN) / X_STEP + 1
    }
}
