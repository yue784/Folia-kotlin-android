package dev.folia.domain.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 块内让位弹簧与采样曲线（major `wallReflowMotion.ts` / `bravaisReflowMotion.ts` 的口径）。 */
class WallReflowMotionTest {

    @Test
    fun `settle duration grows with distance and is a real duration`() {
        val short = WallReflowMotion.wallReflowSettleMs(136f)
        val long = WallReflowMotion.wallReflowSettleMs(1624f)
        assertTrue(short > 0)
        assertTrue(long > short)
    }

    @Test
    fun `bravais reflow duration equals the spring settling a whole block move`() {
        assertEquals(WallReflowMotion.wallReflowSettleMs(1624f), BravaisReflowMotion.REFLOW_MS)
        assertEquals(1624f, BravaisReflowMotion.REFLOW_DISTANCE, 0f)
        assertTrue(BravaisReflowMotion.REFLOW_MS in 600 until 700)
    }

    @Test
    fun `curve starts at zero ends at one and rises monotonically without overshoot`() {
        val curve = BravaisReflowMotion.REFLOW_CURVE
        assertEquals(curve.durationMs, BravaisReflowMotion.REFLOW_MS)
        assertEquals(0f, curve.ease(0f), 0f)
        assertEquals(1f, curve.ease(1f), 0f)
        assertTrue(curve.css.startsWith("linear(0, "))
        assertTrue(curve.css.endsWith(", 1)"))
        var previous = 0f
        for (step in 0..200) {
            val value = BravaisReflowMotion.ease(step / 200f)
            assertTrue(value >= previous - 1e-6f)
            assertTrue(value <= 1f)
            previous = value
        }
    }

    @Test
    fun `sampled curve tracks the spring within half a world unit on an 816 move`() {
        val generator = WallReflowMotion.reflowGenerator(816.0)
        val curve = BravaisReflowMotion.REFLOW_CURVE
        var time = 0
        while (time <= curve.durationMs) {
            val expected = generator.next(time.toDouble()).value
            val actual = curve.ease(time.toFloat() / curve.durationMs) * 816.0
            assertTrue(abs(actual - expected) < 0.5)
            time += 3
        }
    }

    @Test
    fun `spring generator settles by rest thresholds`() {
        val generator = WallReflowMotion.reflowGenerator(1624.0)
        assertTrue(!generator.next(0.0).done)
        val settled = generator.next(800.0)
        assertTrue(settled.done)
        assertEquals(1624.0, settled.value, 1e-9)
    }
}
