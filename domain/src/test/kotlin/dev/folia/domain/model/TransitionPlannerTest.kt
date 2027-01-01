package dev.folia.domain.model

import dev.folia.domain.analysis.SilenceTrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionPlannerTest {

    /** 按拍长从 0 铺一张等间隔网格，行为和 `BeatTracker.beatTimes` 一致。 */
    private fun grid(bpm: Float, durationMs: Long): List<Long> {
        val period = 60_000.0 / bpm
        val out = ArrayList<Long>()
        var t = 0.0
        while (t <= durationMs) {
            out.add(t.toLong())
            t += period
        }
        return out
    }

    /** 每 4 拍取一个小节头。 */
    private fun downbeats(beatGrid: List<Long>): List<Long> =
        beatGrid.filterIndexed { index, _ -> index % 4 == 0 }

    private fun timing(
        durationMs: Long,
        bpm: Float = 0f,
        headMs: Long = 0L,
        tailMs: Long = 0L,
        downbeatOverride: List<Long>? = null,
    ): TrackTiming {
        val g = if (bpm > 0f) grid(bpm, durationMs) else emptyList()
        return TrackTiming(
            durationMs = durationMs,
            trim = if (headMs > 0 || tailMs > 0) {
                SilenceTrim(headMs, tailMs, true)
            } else {
                SilenceTrim.NONE
            },
            bpm = bpm,
            beatGridMs = g,
            downbeatsMs = downbeatOverride ?: downbeats(g),
        )
    }

    @Test
    fun `没有拍网格时退化为固定窗口`() {
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000),
                to = timing(durationMs = 200_000),
                requestedFadeMs = 5_000,
            )
        )
        assertEquals(5_000, plan.fadeMs)
        assertEquals(195_000, plan.outStartMs)
        assertEquals(0, plan.inStartMs)
        assertFalse(plan.entryAligned)
        assertEquals("no-beat", plan.reason)
        assertTrue(plan.fits)
    }

    @Test
    fun `同速时窗口取整拍并吸附到拍点`() {
        // 120 BPM：一拍 500 ms，5 秒正好 10 拍。
        // 旧曲 200000 ms，末尾无静音 → 原始起点 195000，本身就是拍点。
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 120f),
                to = timing(durationMs = 200_000, bpm = 120f),
                requestedFadeMs = 5_000,
            )
        )
        assertEquals(5_000, plan.fadeMs)
        assertEquals(195_000, plan.outStartMs)
        assertEquals(10f, plan.beats, 0.01f)
        assertTrue(plan.entryAligned)
        assertEquals("beat", plan.reason)
    }

    @Test
    fun `非整拍的配置时长会被折到最近整拍`() {
        // 122 BPM：一拍 491.8 ms，5000 / 491.8 = 10.17 → 10 拍 = 4918 ms。
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 122f),
                to = timing(durationMs = 200_000, bpm = 122f),
                requestedFadeMs = 5_000,
            )
        )
        assertEquals(4_918, plan.fadeMs)
        assertTrue(plan.fadeMs < 5_000)
        assertEquals(10f, plan.beats, 0.01f)
    }

    @Test
    fun `倍速关系视为兼容`() {
        // 90 与 180 BPM 是 2:1，属于 DJ 混音里可混的组合。
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 90f),
                to = timing(durationMs = 200_000, bpm = 180f),
                requestedFadeMs = 5_000,
            )
        )
        assertNotEquals("tempo-mismatch", plan.reason)
        // 锚点用新曲拍长 333.3 ms：15 拍 ≈ 5000 ms。
        assertEquals(5_000, plan.fadeMs)
        assertEquals(15f, plan.beats, 0.01f)
    }

    @Test
    fun `BPM 差太远时不做任何对齐`() {
        // 90 与 120 是 4:3，数学上整齐但叠起来持续错位，应该放弃对齐。
        val to = timing(
            durationMs = 200_000,
            bpm = 120f,
            headMs = 3_000,
            downbeatOverride = listOf(3_200L, 5_200L, 7_200L),
        )
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 90f),
                to = to,
                requestedFadeMs = 5_000,
            )
        )
        assertEquals("tempo-mismatch", plan.reason)
        // 没有吸附：从有效内容起点直接进。
        assertEquals(3_000, plan.inStartMs)
        assertFalse(plan.entryAligned)
        assertEquals(5_000, plan.fadeMs)
    }

    @Test
    fun `长前奏会把入口吸到小节头`() {
        // 前奏静音 3 秒，120 BPM 的小节头在 4000 ms（0/2000/4000…）。
        val from = timing(durationMs = 200_000, bpm = 120f)
        val to = timing(durationMs = 200_000, bpm = 120f, headMs = 3_000)
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(from = from, to = to, requestedFadeMs = 5_000)
        )
        assertEquals(4_000, plan.inStartMs)
        assertTrue(plan.entryAligned)
    }

    @Test
    fun `小节头太远就退回有效内容起点`() {
        // 下一个重拍在 6 秒，比 head 晚 3 秒（6 拍），超过容忍的 4 拍。
        val from = timing(durationMs = 200_000, bpm = 120f)
        val to = timing(
            durationMs = 200_000,
            bpm = 120f,
            headMs = 3_000,
            downbeatOverride = listOf(0L, 6_000L, 12_000L),
        )
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(from = from, to = to, requestedFadeMs = 5_000)
        )
        assertEquals(3_000, plan.inStartMs)
        assertFalse(plan.entryAligned)
        // 窗口仍然是整拍，只是入口不对齐。
        assertEquals("beats-only", plan.reason)
        assertEquals(5_000, plan.fadeMs)
    }

    @Test
    fun `尾部静音会把出口提前`() {
        // 200 秒的歌，尾部 2 秒空白 → 有效末尾 198 秒。
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 120f, tailMs = 2_000),
                to = timing(durationMs = 200_000, bpm = 120f),
                requestedFadeMs = 5_000,
            )
        )
        assertEquals(193_000, plan.outStartMs)
        assertEquals(5_000, plan.fadeMs)
    }

    @Test
    fun `曲子太短时标记为不该自动过渡`() {
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 3_000),
                to = timing(durationMs = 200_000),
                requestedFadeMs = 5_000,
            )
        )
        // 窗口被压到曲子长度，但「整首都在淡化」不该发生。
        assertEquals(3_000, plan.fadeMs)
        assertFalse(plan.fits)
    }

    @Test
    fun `自动混音把窗口拉长到八拍`() {
        // 2 秒配置在 120 BPM 下只有 4 拍，自动混音要求至少 8 拍。
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 120f),
                to = timing(durationMs = 200_000, bpm = 120f),
                requestedFadeMs = 2_000,
                minBeats = 8,
            )
        )
        assertEquals(4_000, plan.fadeMs)
        assertEquals(8f, plan.beats, 0.01f)
    }

    @Test
    fun `关掉节拍对齐后完全按配置走`() {
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000, bpm = 120f),
                to = timing(durationMs = 200_000, bpm = 120f, headMs = 3_000),
                requestedFadeMs = 5_000,
                alignBeats = false,
            )
        )
        assertEquals("plain", plan.reason)
        assertEquals(3_000, plan.inStartMs)
        assertFalse(plan.entryAligned)
        assertEquals(5_000, plan.fadeMs)
        assertEquals(0f, plan.beats, 0.01f)
    }

    @Test
    fun `P3_模型式非等间隔重拍可用于入口对齐`() {
        // 模型的 downbeat 是真实检测值，可能与等间隔偏离几十毫秒。
        // 120 BPM 名义拍长 500 ms，重拍在 4000/8000/12000（允许 ±几十 ms 抖动）。
        val from = timing(durationMs = 200_000, bpm = 120f)
        val to = timing(
            durationMs = 200_000,
            bpm = 120f,
            headMs = 3_000,
            downbeatOverride = listOf(0L, 3_980L, 8_010L, 12_020L),
        )
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(from = from, to = to, requestedFadeMs = 5_000)
        )
        // 入口应吸到 3980（第一个不早于 head=3000 的重拍），而不是名义的 4000。
        assertEquals(3_980L, plan.inStartMs)
        assertTrue(plan.entryAligned)
    }

    @Test
    fun `P3_逐段拍长比对识别变速曲同速段`() {
        // 变速曲：前半 120 BPM（500ms）、后半 128 BPM（469ms）。
        // 两段各自内部规整，逐段比对应判兼容；全程单一 BPM 的均值会失准。
        val a = listOf(0L, 500L, 1000L, 1500L, 2000L, 2469L, 2938L, 3407L)
        val b = listOf(0L, 500L, 1000L, 1500L, 2000L, 2469L, 2938L, 3407L)
        assertTrue(TransitionPlanner.periodsCompatibleByGrid(a, b))
        // 明显不同速的两段应判不兼容。
        val c = listOf(0L, 333L, 666L, 999L, 1332L, 1665L, 1998L, 2331L)
        assertFalse(TransitionPlanner.periodsCompatibleByGrid(a, c))
    }

    @Test
    fun `窗口放不下时整体判为不可用`() {
        val plan = TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = timing(durationMs = 200_000),
                to = timing(durationMs = 500),
                requestedFadeMs = 5_000,
            )
        )
        assertFalse(plan.usable)
        assertEquals("no-room", plan.reason)
    }
}
