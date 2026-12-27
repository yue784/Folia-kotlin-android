package dev.folia.player.ui.player.lyric.miro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/** 波纹预计算表与上游 `miroPaper.ts` 的 y 公式等价，且步长 20 的折线误差肉眼不可分辨。 */
class MiroPaperWaveTest {

    private val wave = MiroPaperWave()

    private fun upstreamY(x: Int, k: Int, time: Double, amplitude: Float): Double =
        615.0 +
            125.0 * sin(x / 358.0 + time * 0.74 + k * 0.032) +
            50.0 * sin(x / 197.0 - time * 0.87 + k * 0.045) +
            k * 4.0 +
            amplitude * kotlin.math.cos(x / 200.0 + time)

    @Test
    fun matchesUpstreamFormulaAtSamplePoints() {
        val out = FloatArray(MiroPaperWave.SAMPLE_COUNT)
        for (time in listOf(0.0, 12.34, 74.0, 321.5)) {
            for (amplitude in listOf(0f, 17.5f, 40f)) {
                for (k in listOf(0, 7, 17, 35)) {
                    wave.fillLine(k, time, amplitude, out)
                    var i = 0
                    var x = MiroPaperWave.X_MIN
                    while (i < MiroPaperWave.SAMPLE_COUNT) {
                        assertEquals(
                            "k=$k x=$x time=$time amplitude=$amplitude",
                            upstreamY(x, k, time, amplitude),
                            out[i].toDouble(),
                            1e-4,
                        )
                        x += MiroPaperWave.X_STEP
                        i++
                    }
                }
            }
        }
    }

    @Test
    fun step20PolylineErrorIsSubPixel() {
        val out = FloatArray(MiroPaperWave.SAMPLE_COUNT)
        var maxError = 0.0
        for (time in listOf(0.0, 12.34, 74.0, 321.5)) {
            for (k in 0 until 36) {
                wave.fillLine(k, time, 40f, out)
                for (i in 0 until MiroPaperWave.SAMPLE_COUNT - 1) {
                    val xLeft = MiroPaperWave.X_MIN + i * MiroPaperWave.X_STEP
                    val mid = ((out[i] + out[i + 1]) / 2f).toDouble()
                    val exact = upstreamY(xLeft + MiroPaperWave.X_STEP / 2, k, time, 40f)
                    maxError = maxOf(maxError, kotlin.math.abs(mid - exact))
                }
            }
        }
        assertTrue("midpoint interpolation error $maxError should be < 0.2px", maxError < 0.2)
    }
}
