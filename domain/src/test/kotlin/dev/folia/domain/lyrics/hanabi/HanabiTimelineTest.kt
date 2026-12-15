package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 退场时序：与上游 `timeline.ts` 一致，唱完就开始退场（在下一个边界的上升里），
 * 边界、下限（0.35s）与单元末尾的处理逐项对齐，不再额外加一段阅读停留。
 */
class HanabiTimelineTest {

    @Test
    fun `逐行退场遵循上游时序`() {
        val shots = listOf(
            HanabiTimeline.TimelineShot(startTime = 0.0, endTime = 1.2, firstSung = 0.2, lastSungEnd = 1.0),
            HanabiTimeline.TimelineShot(startTime = 1.2, endTime = 2.4, firstSung = 1.4, lastSungEnd = 2.2),
        )
        val timeline = HanabiTimeline.build(
            shots,
            HanabiTimeline.Options(unitStart = 0.0, unitEnd = 2.4, height = 1000.0, riseSpeed = 1.0, motion = 1.0),
        )
        for (index in 0 until 2) {
            val timing = timeline.shots[index]
            val shot = shots[index]
            val sungEnd = shot.lastSungEnd!!
            if (index < shots.size - 1) {
                val boundary = shot.endTime
                val expectedExit = maxOf(boundary - 0.5, minOf(sungEnd, boundary - 0.15))
                assertTrue(kotlin.math.abs(timing.exitAt - maxOf(expectedExit, timing.enterAt + 0.3)) < 1e-6)
                assertTrue(timing.exitDuration >= 0.35 - 1e-6)
            } else {
                assertTrue(kotlin.math.abs(timing.exitAt - 2.4) < 1e-6)
                assertTrue(kotlin.math.abs(timing.exitDuration - 0.5) < 1e-6)
            }
        }
    }
}
