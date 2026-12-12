package dev.folia.domain.model

import dev.folia.domain.analysis.SilenceTrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 智能过渡选择器。
 *
 * 验收四件事，缺一都会在真机上变成「智能模式在乱来」：
 *  1. 情境决定候选池——拍对不上时绝不能出现门控/叠加；
 *  2. **池里只允许「响度不塌」的手法**——扫频 / 低频交换 / 回声 / 门控都会让过渡
 *     中段明显变轻，收尾再一次性回满音量，用户听到的是「先变小、后暴涨」；
 *  3. 同一对歌结果稳定——否则用户重播同一段会听到不同的接法，问题不可复现；
 *  4. 连续两次不重复——这正是「每首都一样」的解药。
 */
class AutoTransitionChooserTest {

    private fun timing(
        bpm: Float,
        beat: Boolean = true,
        headMs: Long = 0L,
        tailMs: Long = 0L,
        bass: Boolean = false,
        durationMs: Long = 200_000L,
    ) = TrackTiming(
        durationMs = durationMs,
        trim = SilenceTrim(headMs, tailMs, headMs > 0 || tailMs > 0),
        bpm = bpm,
        beatGridMs = if (beat && bpm > 0f) List(64) { (it * 60_000L / bpm.toLong()) } else emptyList(),
        downbeatsMs = if (beat && bpm > 0f) List(16) { (it * 4 * 60_000L / bpm.toLong()) } else emptyList(),
        bassActive = bass,
    )

    @Test
    fun `对得上拍的快歌只选响度平稳的手法`() {
        val pool = AutoTransitionChooser.pool(
            timing(bpm = 128f, bass = true),
            timing(bpm = 127f, bass = true),
        )
        assertTrue(pool.isNotEmpty())
        pool.forEach {
            assertTrue("$it 不该出现在对拍快歌的候选里", it in ALIGNED_ALLOWED)
        }
    }

    @Test
    fun `对得上拍的慢歌优先长窗口等功率`() {
        val pool = AutoTransitionChooser.pool(timing(bpm = 88f), timing(bpm = 87f))
        assertEquals(TransitionMode.AUTOMIX, pool.first())
        pool.forEach {
            assertTrue("$it 会让中段响度塌下去", it.loudnessSafe)
        }
    }

    @Test
    fun `拍差很远时不出现节奏类`() {
        val pool = AutoTransitionChooser.pool(timing(bpm = 90f), timing(bpm = 140f))
        pool.forEach {
            assertTrue("$it 在拍差 40% 时没有意义", it !in RHYTHMIC)
        }
    }

    @Test
    fun `两首慢歌且拍差很远时只做换场不做刹车`() {
        val pool = AutoTransitionChooser.pool(timing(bpm = 70f), timing(bpm = 92f))
        // 刹车会把旧曲拖慢降调，收尾再回到满音量，听感就是「突然变大」——智能模式不碰。
        assertFalse(TransitionMode.SPIN_DOWN in pool)
        // 反向扫频同样会塌：旧曲被削到只剩齿音。它只该出现在手动选项里。
        assertFalse(TransitionMode.FILTER_RISE in pool)
        assertEquals(listOf(TransitionMode.CROSSFADE), pool)
    }

    /**
     * 核心契约：智能模式**永远**不选「过渡中段会明显变轻」的手法。
     *
     * 这条断言覆盖全部情境，而不是维护一份容易漏项的黑名单——
     * 之前漏掉扫频 / 低频交换 / 回声，正是「过渡时声音越来越小、切完突然暴涨」的根因。
     */
    @Test
    fun `任何情境下智能模式都不选音量起伏大的手法`() {
        val cases = listOf(
            timing(bpm = 128f, bass = true) to timing(bpm = 127f, bass = true),
            timing(bpm = 128f) to timing(bpm = 127f),
            timing(bpm = 88f) to timing(bpm = 87f),
            timing(bpm = 128f) to timing(bpm = 120f),
            timing(bpm = 70f) to timing(bpm = 92f),
            timing(bpm = 90f) to timing(bpm = 140f),
            timing(bpm = 0f, beat = false, tailMs = 6_000L) to timing(bpm = 0f, beat = false),
            timing(bpm = 0f, beat = false, bass = true) to timing(bpm = 0f, beat = false),
            timing(bpm = 0f, beat = false) to timing(bpm = 0f, beat = false),
        )
        cases.forEach { (from, to) ->
            AutoTransitionChooser.pool(from, to).forEach {
                assertTrue("$it 会让过渡中的音量塌下去，不该由智能模式选择", it.loudnessSafe)
            }
        }
    }

    @Test
    fun `没有 BPM 也没有静音信息时只用淡入淡出`() {
        val pool = AutoTransitionChooser.pool(timing(bpm = 0f, beat = false), timing(bpm = 0f, beat = false))
        assertEquals(listOf(TransitionMode.CROSSFADE), pool)
    }

    @Test
    fun `长静音不再引导到回声`() {
        // 回声把干声压低换成重复，中段明显变轻；长静音交给等功率交叉 + 跳静音处理。
        val pool = AutoTransitionChooser.pool(
            timing(bpm = 0f, beat = false, tailMs = 6_000L),
            timing(bpm = 0f, beat = false),
        )
        assertEquals(listOf(TransitionMode.CROSSFADE), pool)
    }

    @Test
    fun `低频厚但没有 BPM 时也不交出低频`() {
        val pool = AutoTransitionChooser.pool(
            timing(bpm = 0f, beat = false, bass = true),
            timing(bpm = 0f, beat = false, bass = true),
        )
        assertEquals(listOf(TransitionMode.CROSSFADE), pool)
    }

    @Test
    fun `同一对歌结果稳定`() {
        val from = timing(bpm = 124f, bass = true)
        val to = timing(bpm = 125f, bass = true)
        val seed = AutoTransitionChooser.seedOf("track-a", "track-b")
        repeat(20) {
            assertEquals(
                AutoTransitionChooser.choose(from, to, seed),
                AutoTransitionChooser.choose(from, to, seed),
            )
        }
    }

    @Test
    fun `不同曲目对会分散到池里的不同选择`() {
        val from = timing(bpm = 124f, bass = true)
        val to = timing(bpm = 125f, bass = true)
        val picked = ('a'..'z').map { a ->
            AutoTransitionChooser.choose(from, to, AutoTransitionChooser.seedOf("t-$a", "u-$a"))
        }.toSet()
        // 对得上拍时池里有两项（自动混音 / 淡入淡出），26 个不同种子不该只落到同一个上。
        assertTrue("实际只选出了 $picked", picked.size >= 2)
    }

    @Test
    fun `会避开上一次用过的手法`() {
        val from = timing(bpm = 124f, bass = true)
        val to = timing(bpm = 125f, bass = true)
        val pool = AutoTransitionChooser.pool(from, to)
        val seed = AutoTransitionChooser.seedOf("x", "y")
        val first = AutoTransitionChooser.choose(from, to, seed)
        val second = AutoTransitionChooser.choose(from, to, seed, avoid = first)
        assertNotEquals(first, second)
        assertTrue(second in pool)
    }

    @Test
    fun `池里只有一个选择时避让不会改变结果`() {
        val from = timing(bpm = 0f, beat = false)
        val to = timing(bpm = 0f, beat = false)
        val seed = AutoTransitionChooser.seedOf("m", "n")
        assertEquals(TransitionMode.CROSSFADE, AutoTransitionChooser.choose(from, to, seed))
        assertEquals(
            TransitionMode.CROSSFADE,
            AutoTransitionChooser.choose(from, to, seed, avoid = TransitionMode.CROSSFADE),
        )
    }

    @Test
    fun `种子只取决于两首歌的 id`() {
        assertEquals(
            AutoTransitionChooser.seedOf("a", "b"),
            AutoTransitionChooser.seedOf("a", "b"),
        )
        assertNotEquals(
            AutoTransitionChooser.seedOf("a", "b"),
            AutoTransitionChooser.seedOf("b", "a"),
        )
    }

    @Test
    fun `候选池不含智能模式自身`() {
        val cases = listOf(
            timing(bpm = 128f, bass = true) to timing(bpm = 127f, bass = true),
            timing(bpm = 128f) to timing(bpm = 120f),
            timing(bpm = 70f) to timing(bpm = 140f),
            timing(bpm = 0f, beat = false, tailMs = 5_000L) to timing(bpm = 0f, beat = false),
            timing(bpm = 0f, beat = false) to timing(bpm = 0f, beat = false),
        )
        cases.forEach { (from, to) ->
            AutoTransitionChooser.pool(from, to).forEach {
                assertNotEquals(TransitionMode.AUTO, it)
                // 硬切也不会被智能模式选中：它是用户明确要「不重叠」时的选择。
                assertNotEquals(TransitionMode.CUT, it)
            }
        }
    }

    @Test
    fun `响度安全标记与实现约定一致`() {
        // 等功率类与瞬切不会塌；其余手法都是「让出频谱/干声」换辨识度，必须为 false。
        assertTrue(TransitionMode.CROSSFADE.loudnessSafe)
        assertTrue(TransitionMode.AUTOMIX.loudnessSafe)
        assertTrue(TransitionMode.CUT.loudnessSafe)
        listOf(
            TransitionMode.FILTER_SWEEP,
            TransitionMode.FILTER_RISE,
            TransitionMode.BASS_SWAP,
            TransitionMode.ECHO_OUT,
            TransitionMode.GATE,
            TransitionMode.DROP,
            TransitionMode.SPIN_DOWN,
        ).forEach {
            assertFalse("$it 应被标记为会塌响度", it.loudnessSafe)
        }
    }

    private companion object {
        /** 拍差太远时绝对不能出现的「叠拍型」手法。 */
        val RHYTHMIC = setOf(
            TransitionMode.GATE,
            TransitionMode.DROP,
            TransitionMode.AUTOMIX,
        )

        /** 对拍成功时允许的手法：只剩等功率类（交叉 / 自动混音）。 */
        val ALIGNED_ALLOWED = setOf(
            TransitionMode.AUTOMIX,
            TransitionMode.CROSSFADE,
        )
    }
}
