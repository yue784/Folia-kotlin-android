package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 退场时序：**唱完必须留出可读时间**。
 *
 * 行与行挨得紧时，上游的退场会直接贴在「最后一个字唱完」上，字刚出来就被甩走。
 * 这里用两条 1.2 秒的连续行固定住新增的停留：唱完之后至少还有 [HanabiTimeline.READABLE_HOLD]，
 * 而且退场仍然在下一行完全入场之前结束。
 */
class HanabiTimelineTest {

    @Test
    fun `每行唱完都留出停留再退场`() {
        val shots = listOf(
            HanabiTimeline.TimelineShot(
                startTime = 10.0, endTime = 11.2, firstSung = 10.0, lastSungEnd = 11.2,
            ),
            HanabiTimeline.TimelineShot(
                startTime = 11.2, endTime = 12.4, firstSung = 11.2, lastSungEnd = 12.4,
            ),
            HanabiTimeline.TimelineShot(
                startTime = 12.4, endTime = 13.6, firstSung = 12.4, lastSungEnd = 13.6,
            ),
        )
        val timeline = HanabiTimeline.build(
            shots,
            HanabiTimeline.Options(
                unitStart = 10.0, unitEnd = 13.6, height = 2400.0, riseSpeed = 0.7, motion = 1.0,
                // 段末的转场，用来覆盖最后一行与段落转场叠加的情况。
                exitStart = 13.0,
            ),
        )

        timeline.shots.forEachIndexed { index, timing ->
            val sungEnd = shots[index].lastSungEnd!!
            assertTrue(
                "第 $index 行唱完只停留了 %.2fs".format(timing.exitAt - sungEnd),
                timing.exitAt + 1e-6 >= sungEnd + HanabiTimeline.READABLE_HOLD,
            )
            // 退场不能拖到下一行都唱了一半还没走。
            assertTrue("第 $index 行退场拖得太久", timing.exitAt + timing.exitDuration <= timing.end + 0.9)
        }
    }
}
