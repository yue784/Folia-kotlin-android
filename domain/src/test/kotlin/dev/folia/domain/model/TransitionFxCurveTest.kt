package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 十种过渡模式的曲线验收。
 *
 * 关键不变量：
 *  - 端点必须干净（p=0 只有旧曲、p=1 只有新曲），否则过渡首尾会漏音；
 *  - 等功率模式全程 `out² + in² ≈ 1`，否则交界处能量会凹下去；
 *  - 滤波频率必须落在 [20 Hz, 20 kHz]，越界会让 biquad 不稳定；
 *  - 模式特有参数（速度 / 回声）必须在终点回到中性，否则会渗到下一首。
 */
class TransitionFxCurveTest {

    /** 增益严格等功率的模式。回声（干声提前退）、门控、双曲叠加刻意不是。 */
    private val equalPowerModes = listOf(
        TransitionMode.CROSSFADE,
        TransitionMode.AUTOMIX,
        TransitionMode.FILTER_SWEEP,
        TransitionMode.FILTER_RISE,
        TransitionMode.BASS_SWAP,
        TransitionMode.SPIN_DOWN,
    )

    @Test
    fun `所有模式起点只有旧曲`() {
        TransitionMode.entries.forEach { mode ->
            val fx = TransitionFxCurve.at(mode, 0f)
            assertEquals("$mode outGain", 1f, fx.outGain, 1e-4f)
            assertEquals("$mode inGain", 0f, fx.inGain, 1e-4f)
        }
    }

    @Test
    fun `所有模式终点只有新曲`() {
        TransitionMode.entries.forEach { mode ->
            val fx = TransitionFxCurve.at(mode, 1f)
            assertEquals("$mode outGain", 0f, fx.outGain, 1e-4f)
            assertEquals("$mode inGain", 1f, fx.inGain, 1e-4f)
            // 终点必须回到中性：旧实例即将 stop，任何残留都会直接变成爆音或下一首的怪音色。
            assertEquals("$mode outSpeed", 1f, fx.outSpeed, 1e-4f)
            assertEquals("$mode outEcho", 0f, fx.outEcho, 1e-4f)
        }
    }

    @Test
    fun `等功率模式全程功率守恒`() {
        equalPowerModes.forEach { mode ->
            var i = 0
            while (i <= 100) {
                val p = i / 100f
                val fx = TransitionFxCurve.at(mode, p)
                val power = fx.outGain * fx.outGain + fx.inGain * fx.inGain
                assertEquals("$mode p=$p", 1f, power, 1e-3f)
                i++
            }
        }
    }

    @Test
    fun `硬切是线性交叉而不是等功率`() {
        val mid = TransitionFxCurve.at(TransitionMode.CUT, 0.5f)
        assertEquals(0.5f, mid.outGain, 1e-4f)
        assertEquals(0.5f, mid.inGain, 1e-4f)
        // 等功率的中点会是 0.7071；硬切刻意不用，避免切换瞬间的凸起。
        assertTrue(mid.outGain < 0.7071f)
    }

    @Test
    fun `滤波扫频从旧曲全频扫到新曲全频`() {
        // 起点：旧曲全频（不滤波），新曲只剩 150 Hz 以上。
        // 此时新曲增益为 0，滤波是为了让「它一开口就带上自己的底子」，而不是等人声进来才切。
        val start = TransitionFxCurve.at(TransitionMode.FILTER_SWEEP, 0f)
        assertFalse(start.outFilter.isActive)
        assertEquals(FilterKind.HIGH_PASS, start.inFilter.kind)
        assertEquals(150f, start.inFilter.cutoffHz, 1f)

        val mid = TransitionFxCurve.at(TransitionMode.FILTER_SWEEP, 0.5f)
        assertEquals(FilterKind.LOW_PASS, mid.outFilter.kind)
        assertEquals(FilterKind.HIGH_PASS, mid.inFilter.kind)
        assertTrue(mid.outFilter.cutoffHz < TransitionFxCurve.MAX_HZ)
        assertTrue(mid.outFilter.cutoffHz > 300f)
        assertTrue(mid.inFilter.cutoffHz > 300f)
        assertTrue(mid.inFilter.cutoffHz < TransitionFxCurve.MAX_HZ)

        // 终点：旧曲只剩低中频（增益已为 0，留个收尾），新曲全频。
        val end = TransitionFxCurve.at(TransitionMode.FILTER_SWEEP, 1f)
        assertEquals(FilterKind.LOW_PASS, end.outFilter.kind)
        assertEquals(800f, end.outFilter.cutoffHz, 1f)
        assertFalse(end.inFilter.isActive)
    }

    @Test
    fun `滤波扫频的截止频率全程单调`() {
        var lastOut = Float.MAX_VALUE
        var lastIn = -1f
        var i = 0
        while (i <= 100) {
            val fx = TransitionFxCurve.at(TransitionMode.FILTER_SWEEP, i / 100f)
            if (fx.outFilter.isActive) {
                assertTrue("out 应单调下降 @$i", fx.outFilter.cutoffHz <= lastOut)
                lastOut = fx.outFilter.cutoffHz
            }
            if (fx.inFilter.isActive) {
                assertTrue("in 应单调上升 @$i", fx.inFilter.cutoffHz >= lastIn)
                lastIn = fx.inFilter.cutoffHz
            }
            i++
        }
    }

    @Test
    fun `反向扫频与滤波扫频方向完全相反`() {
        val mid = TransitionFxCurve.at(TransitionMode.FILTER_RISE, 0.5f)
        // 旧曲走高通（越来越薄），新曲走低通（从闷到开）——与 sweep 的滤波类型相反。
        assertEquals(FilterKind.HIGH_PASS, mid.outFilter.kind)
        assertEquals(FilterKind.LOW_PASS, mid.inFilter.kind)

        val start = TransitionFxCurve.at(TransitionMode.FILTER_RISE, 0f)
        assertFalse(start.outFilter.isActive)
        // 起点新曲只剩 700 Hz 以下：增益为 0 时先把「闷」定好，避免一开口就是全频。
        assertEquals(FilterKind.LOW_PASS, start.inFilter.kind)
        assertEquals(700f, start.inFilter.cutoffHz, 1f)

        val end = TransitionFxCurve.at(TransitionMode.FILTER_RISE, 1f)
        assertEquals(FilterKind.HIGH_PASS, end.outFilter.kind)
        assertTrue(end.outFilter.cutoffHz > 1_000f)
        assertFalse(end.inFilter.isActive)
    }

    @Test
    fun `反向扫频的旧曲低端被持续掏空`() {
        var last = 0f
        var i = 1
        while (i <= 100) {
            val fx = TransitionFxCurve.at(TransitionMode.FILTER_RISE, i / 100f)
            assertTrue("旧曲高通应单调上升 @$i", fx.outFilter.cutoffHz >= last)
            last = fx.outFilter.cutoffHz
            i++
        }
    }

    @Test
    fun `低频交换在起点由旧曲独占低频`() {
        val fx = TransitionFxCurve.at(TransitionMode.BASS_SWAP, 0f)
        // 旧曲全频（不切低频），新曲只剩中高频。
        assertFalse(fx.outFilter.isActive)
        assertEquals(FilterKind.HIGH_PASS, fx.inFilter.kind)
        assertEquals(250f, fx.inFilter.cutoffHz, 1f)
    }

    @Test
    fun `低频交换在终点由新曲独占低频`() {
        val fx = TransitionFxCurve.at(TransitionMode.BASS_SWAP, 1f)
        assertEquals(FilterKind.HIGH_PASS, fx.outFilter.kind)
        assertEquals(250f, fx.outFilter.cutoffHz, 1f)
        assertFalse(fx.inFilter.isActive)
    }

    @Test
    fun `低频交换中点两路都还留着低频`() {
        // 两路若在中点同时被高通到 250 Hz，低频会被一起抽走 —— 那是「过渡时突然变小」。
        // 交接必须在时间上重叠：新曲先拿到低频，旧曲晚点交出去。
        val mid = TransitionFxCurve.at(TransitionMode.BASS_SWAP, 0.5f)
        assertTrue("旧曲在中点不该切掉低频", mid.outFilter.cutoffHz < 120f)
        assertTrue("新曲在中点该已拿到低频", mid.inFilter.cutoffHz < 120f)
    }

    @Test
    fun `低频交换在中点前后平滑交接`() {
        val before = TransitionFxCurve.at(TransitionMode.BASS_SWAP, 0.45f)
        val after = TransitionFxCurve.at(TransitionMode.BASS_SWAP, 0.55f)
        // 交接区间内两路都在切低频，且旧曲切得更多、新曲切得更少（方向相反）。
        assertTrue(before.outFilter.isActive)
        assertTrue(after.outFilter.isActive)
        assertTrue(before.inFilter.isActive)
        assertTrue(after.inFilter.isActive)
        assertTrue(after.outFilter.cutoffHz > before.outFilter.cutoffHz)
        assertTrue(after.inFilter.cutoffHz < before.inFilter.cutoffHz)
    }

    @Test
    fun `回声在中段最强且结尾收回零`() {
        assertEquals(0f, TransitionFxCurve.at(TransitionMode.ECHO_OUT, 0f).outEcho, 1e-4f)
        val mid = TransitionFxCurve.at(TransitionMode.ECHO_OUT, 0.5f)
        assertTrue("中段应有明显湿声", mid.outEcho > 0.3f)
        // 结尾必须归零：旧实例随即 stop，残留的湿声会被硬切断成「咔」。
        assertTrue(TransitionFxCurve.at(TransitionMode.ECHO_OUT, 0.97f).outEcho < 0.05f)
        assertEquals(0f, TransitionFxCurve.at(TransitionMode.ECHO_OUT, 1f).outEcho, 1e-4f)
    }

    @Test
    fun `回声的干声比等功率退得更早`() {
        // 同一进度下，回声模式的旧曲干声应低于纯等功率，把空间让给湿声。
        val echo = TransitionFxCurve.at(TransitionMode.ECHO_OUT, 0.8f)
        val plain = TransitionFxCurve.at(TransitionMode.CROSSFADE, 0.8f)
        assertTrue(echo.outGain < plain.outGain)
    }

    @Test
    fun `门控按拍多次通断且占空比越收越窄`() {
        val timing = TransitionTiming(beatMs = 500f, fadeMs = 5_000L)
        // 5 秒 / 半拍 250 ms = 20 个周期；统计「从闭到开」的次数。
        var opens = 0
        var wasOpen = false
        var earlySum = 0f
        var lateSum = 0f
        var i = 0
        while (i <= 400) {
            val p = i / 400f
            val fx = TransitionFxCurve.at(TransitionMode.GATE, p, timing)
            val open = fx.outGain > 0.02f
            if (open && !wasOpen) opens++
            wasOpen = open
            if (p in 0.1f..0.3f) earlySum += fx.outGain
            if (p in 0.7f..0.9f) lateSum += fx.outGain
            i++
        }
        assertTrue("应切出多个门，实际 $opens", opens >= 12)
        // 占空比收窄后，同等长度区间的平均增益必然更低（旧曲被切得越来越碎）。
        assertTrue("后段平均应低于前段", lateSum < earlySum)
    }

    @Test
    fun `门控的新曲比等功率更早满`() {
        val gate = TransitionFxCurve.at(TransitionMode.GATE, 0.7f)
        val plain = TransitionFxCurve.at(TransitionMode.CROSSFADE, 0.7f)
        assertTrue(gate.inGain > plain.inGain)
    }

    @Test
    fun `双曲叠加在两路同时保持平台电平`() {
        val timing = TransitionTiming(beatMs = 500f, fadeMs = 5_000L)
        val mid = TransitionFxCurve.at(TransitionMode.DROP, 0.5f, timing)
        assertEquals(0.72f, mid.outGain, 0.02f)
        assertEquals(0.72f, mid.inGain, 0.02f)
        // 两路同响时总功率略高于 1（0.72² × 2 ≈ 1.04），但远不到爆表的程度。
        val power = mid.outGain * mid.outGain + mid.inGain * mid.inGain
        assertTrue(power in 1.0f..1.1f)
    }

    @Test
    fun `双曲叠加在最后 30 毫秒抽掉旧曲`() {
        val timing = TransitionTiming(beatMs = 500f, fadeMs = 5_000L)
        // 5000 ms 窗口的 30 ms ≈ 0.006：切口在 0.994，p=0.999 应已基本切干净。
        val nearEnd = TransitionFxCurve.at(TransitionMode.DROP, 0.999f, timing)
        assertTrue("旧曲应已基本抽走", nearEnd.outGain < 0.15f)
        assertTrue("新曲应已接近满", nearEnd.inGain > 0.85f)
        // 切口之前两路都应该是满平台，否则「双曲叠加」就退化成普通淡入了。
        val beforeCut = TransitionFxCurve.at(TransitionMode.DROP, 0.98f, timing)
        assertEquals(0.72f, beforeCut.outGain, 0.02f)
        assertEquals(0.72f, beforeCut.inGain, 0.02f)
    }

    @Test
    fun `减速刹车降速降调并在终点停在下限`() {
        val start = TransitionFxCurve.at(TransitionMode.SPIN_DOWN, 0f)
        assertEquals(1f, start.outSpeed, 1e-4f)
        assertFalse(start.outFilter.isActive)

        val mid = TransitionFxCurve.at(TransitionMode.SPIN_DOWN, 0.5f)
        assertTrue("中段应已掉速", mid.outSpeed < 0.95f)
        // 二次曲线：前半程只掉 11%，后半程才「刹住」。
        assertTrue("前半程不该掉太快", mid.outSpeed > 0.85f)
        assertEquals(FilterKind.LOW_PASS, mid.outFilter.kind)

        val late = TransitionFxCurve.at(TransitionMode.SPIN_DOWN, 0.95f)
        assertTrue("终点附近应接近下限", late.outSpeed < 0.6f)
        // p=1 时曲线归位到 1：旧曲增益已为 0，听不出来，这一下是给引擎的兜底。
        assertEquals(1f, TransitionFxCurve.at(TransitionMode.SPIN_DOWN, 1f).outSpeed, 1e-4f)
    }

    @Test
    fun `减速刹车的低通全程单调下降`() {
        var last = Float.MAX_VALUE
        var i = 1
        while (i <= 100) {
            val fx = TransitionFxCurve.at(TransitionMode.SPIN_DOWN, i / 100f)
            assertTrue("低通应单调下降 @$i", fx.outFilter.cutoffHz <= last)
            last = fx.outFilter.cutoffHz
            i++
        }
    }

    @Test
    fun `所有滤波频率都在安全范围内`() {
        val timings = listOf(
            TransitionTiming.DEFAULT,
            TransitionTiming(beatMs = 200f, fadeMs = 1_000L),
            TransitionTiming(beatMs = 1_500f, fadeMs = 25_000L),
        )
        TransitionMode.entries.forEach { mode ->
            timings.forEach { timing ->
                var i = 0
                while (i <= 100) {
                    val fx = TransitionFxCurve.at(mode, i / 100f, timing)
                    listOf(fx.outFilter, fx.inFilter).forEach { spec ->
                        if (spec.isActive) {
                            assertTrue("$mode $spec 低于下限", spec.cutoffHz >= TransitionFxCurve.MIN_HZ - 0.01f)
                            assertTrue("$mode $spec 高于上限", spec.cutoffHz <= TransitionFxCurve.MAX_HZ + 0.01f)
                        }
                    }
                    i++
                }
            }
        }
    }

    @Test
    fun `进度越界会被夹取`() {
        val below = TransitionFxCurve.at(TransitionMode.CROSSFADE, -3f)
        assertEquals(1f, below.outGain, 1e-4f)
        val above = TransitionFxCurve.at(TransitionMode.CROSSFADE, 9f)
        assertEquals(1f, above.inGain, 1e-4f)
    }

    @Test
    fun `硬切不对齐拍点其余模式对齐`() {
        TransitionMode.entries.forEach { mode ->
            assertEquals("$mode", mode != TransitionMode.CUT, mode.alignsToBeat)
        }
    }

    @Test
    fun `只有门控与回声需要拍长`() {
        assertEquals(
            setOf(TransitionMode.GATE, TransitionMode.ECHO_OUT),
            TransitionMode.entries.filter { it.needsBeat }.toSet(),
        )
    }

    @Test
    fun `拍长兜底会夹到可听范围`() {
        // 0 / 负数（没分析出 BPM）→ 120 BPM。
        assertEquals(500f, TransitionTiming.safeBeatMs(0f), 1f)
        assertEquals(500f, TransitionTiming.safeBeatMs(-1f), 1f)
        // 超过 300 BPM 的拍太长/太短都夹住：门控密到混叠、或者一拍跨过整段窗口。
        assertEquals(200f, TransitionTiming.safeBeatMs(120f), 1f)
        assertEquals(1_500f, TransitionTiming.safeBeatMs(4_000f), 1f)
        assertEquals(500f, TransitionTiming.safeBeatMs(500f), 1f)
    }

    @Test
    fun `模式键名可以往返解析`() {
        TransitionMode.entries.forEach { mode ->
            assertEquals(mode, TransitionMode.fromKey(mode.key))
        }
        assertEquals(TransitionMode.CROSSFADE, TransitionMode.fromKey("nope"))
        assertEquals(TransitionMode.CROSSFADE, TransitionMode.fromKey(null))
    }
}
