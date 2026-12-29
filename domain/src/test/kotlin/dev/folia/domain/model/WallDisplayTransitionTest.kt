package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** 整墙入场、显示层步与合并（major `useBravaisDisplay` / `bravaisDisplay`）。 */
class WallDisplayTransitionTest {

    private fun slot(index: Int, x: Float = 0f, y: Float = 0f) = BravaisSlot(
        key = "0,0,$index",
        column = 0,
        row = 0,
        slotIndex = index,
        x = x,
        y = y,
        width = 128f,
        height = 128f,
    )

    @Test
    fun `planEntrance uses the viewport top-left corner and window length`() {
        val viewport = WallTransition.Bounds(10f, 410f, 20f, 320f)
        val entrance = WallTransition.planEntrance(
            token = 7,
            viewport = viewport,
            startedAtMs = 1_000L,
            reduced = false,
        )
        assertNotNull(entrance)
        entrance!!
        assertEquals(7, entrance.token)
        assertEquals(10f, entrance.corner.left, 0f)
        assertEquals(20f, entrance.corner.top, 0f)
        assertEquals(1_000L, entrance.startedAtMs)
        assertEquals(1_760L, entrance.untilMs)
        assertEquals(false, entrance.reduced)
        assertEquals(false, entrance.mountsOnly)

        val reduced = WallTransition.planEntrance(7, viewport, 1_000L, reduced = true)!!
        assertEquals(1_180L, reduced.untilMs)
        assertEquals(true, reduced.reduced)
        assertNull(WallTransition.planEntrance(7, null, 1_000L, reduced = false))
    }

    @Test
    fun `entrance delay staggers by distance and ends with the window`() {
        val entrance = WallTransition.Entrance(
            token = 1,
            corner = WallTransition.Corner(0f, 0f),
            startedAtMs = 1_000L,
            untilMs = 1_760L,
            reduced = false,
        )
        val near = slot(0, x = 0f, y = 0f)
        val oneCell = slot(1, x = BravaisMetrics.PITCH, y = 0f)
        val far = slot(2, x = 10_000f, y = 10_000f)
        assertEquals(0L, WallTransition.entranceDelayMs(entrance, near, 1_000L))
        assertEquals(30L, WallTransition.entranceDelayMs(entrance, oneCell, 1_000L))
        assertEquals(20L, WallTransition.entranceDelayMs(entrance, oneCell, 1_010L))
        assertEquals(0L, WallTransition.entranceDelayMs(entrance, oneCell, 1_100L))
        assertEquals(340L, WallTransition.entranceDelayMs(entrance, far, 1_000L))
        assertNull(WallTransition.entranceDelayMs(entrance, near, 1_760L))

        val reduced = entrance.copy(reduced = true)
        assertEquals(0L, WallTransition.entranceDelayMs(reduced, far, 1_000L))
    }

    @Test
    fun `plans convert to display steps with token and wave timing`() {
        val changes = listOf(
            WallTransition.FlipSlotChange(slot(0, 0f, 0f), from = "a", to = "b"),
            WallTransition.FlipSlotChange(slot(1, BravaisMetrics.PITCH, 0f), from = null, to = "c"),
        )
        val visible = WallTransition.Bounds(-1000f, 1000f, -1000f, 1000f)
        val flipPlan = WallTransition.planFlip(changes, WallTransition.FlipOrigin.Point(0f, 0f), visible)
        val flipSteps = WallTransition.toFlipSteps(token = 5, plan = flipPlan)
        assertEquals(2, flipSteps.size)
        val first = flipSteps.getValue("0,0,0")
        assertEquals(5, first.token)
        assertEquals("b", first.to)
        assertEquals(WallTransition.getFlipDelay(hypot(64f, 64f)), first.delay, 1e-4f)
        assertEquals(1, first.direction)
        assertNull(first.wave)

        val wavePlan = WallTransition.planWallWave(changes, viewport = visible, visible = visible)
        val waveSteps = WallTransition.toWaveSteps(token = 6, plan = wavePlan)
        assertEquals(2, waveSteps.size)
        val wave = waveSteps.getValue("0,0,0")
        assertEquals(6, wave.token)
        assertEquals("b", wave.to)
        assertEquals(1, wave.direction)
        assertNotNull(wave.wave)
        assertEquals(
            BravaisMotion.WAVE_EXIT_TOTAL_MS + BravaisMotion.WAVE_MAX_DELAY_MS,
            wave.wave!!.inDelay,
        )
        assertEquals(0f, wave.delay, 0f)
    }

    @Test
    fun `merge keeps still-running target-matching steps and fresh ones win`() {
        val slotA = slot(0)
        val slotB = slot(1)
        val previous = mapOf(
            "0,0,0" to WallTransition.DisplayFlipStep(token = 1, to = "x", delay = 10f, direction = 1),
            "0,0,1" to WallTransition.DisplayFlipStep(token = 1, to = "b", delay = 20f, direction = -1),
        )
        val fresh = mapOf(
            "0,0,1" to WallTransition.DisplayFlipStep(token = 2, to = "c", delay = 0f, direction = 1),
        )
        val merged = WallTransition.mergeFlipSteps(
            previous = previous,
            fresh = fresh,
            slots = listOf(slotA, slotB),
            nextFaceKeyOf = { slot ->
                when (slot.key) {
                    "0,0,0" -> "x"
                    else -> "z"
                }
            },
        )
        // slot A 没被新计划安排，但它在翻往目标 x、下一份显示也还是 x → 保留原步。
        assertEquals(previous.getValue("0,0,0"), merged.getValue("0,0,0"))
        // slot B 被新计划安排 → 用新步。
        assertEquals(fresh.getValue("0,0,1"), merged.getValue("0,0,1"))
    }

    @Test
    fun `merge drops a running step whose target no longer matches`() {
        val previous = mapOf(
            "0,0,0" to WallTransition.DisplayFlipStep(token = 1, to = "x", delay = 10f, direction = 1),
        )
        val merged = WallTransition.mergeFlipSteps(
            previous = previous,
            fresh = emptyMap(),
            slots = listOf(slot(0)),
            nextFaceKeyOf = { "y" },
        )
        assertTrue(merged.isEmpty())
    }

    @Test
    fun `merge reuses running wave step with the new target while wave runs`() {
        val previous = mapOf(
            "0,0,0" to WallTransition.DisplayFlipStep(
                token = 3,
                to = "x",
                delay = 40f,
                direction = 1,
                wave = WallTransition.WaveTiming(inDelay = 400),
            ),
        )
        val fresh = mapOf(
            "0,0,0" to WallTransition.DisplayFlipStep(token = 4, to = "y", delay = 0f, direction = 1),
        )
        val merged = WallTransition.mergeFlipSteps(
            previous = previous,
            fresh = fresh,
            slots = listOf(slot(0)),
            nextFaceKeyOf = { "y" },
            waveRunning = true,
        )
        val step = merged.getValue("0,0,0")
        assertEquals(3, step.token)
        assertEquals("y", step.to)
        assertEquals(40f, step.delay, 0f)
        assertEquals(400, step.wave!!.inDelay)

        val notRunning = WallTransition.mergeFlipSteps(previous, fresh, listOf(slot(0)), { "y" }, waveRunning = false)
        assertEquals(4, notRunning.getValue("0,0,0").token)
        assertEquals("y", notRunning.getValue("0,0,0").to)
    }

    @Test
    fun `empty previous returns fresh map as-is`() {
        val fresh = mapOf(
            "0,0,0" to WallTransition.DisplayFlipStep(token = 2, to = "b", delay = 0f, direction = 1),
        )
        assertEquals(fresh, WallTransition.mergeFlipSteps(emptyMap(), fresh, listOf(slot(0)), { "b" }))
    }

    @Test
    fun `display tile transition matches face key and reduced fade`() {
        val step = WallTransition.DisplayFlipStep(token = 1, to = "b", delay = 0f, direction = 1)
        assertEquals(
            WallTransition.TileTransition.NONE,
            WallTransition.resolveDisplayTileTransition("a", "a", step, reducedMotion = false),
        )
        assertEquals(
            WallTransition.TileTransition.FLIP,
            WallTransition.resolveDisplayTileTransition("a", "b", step, reducedMotion = false),
        )
        assertEquals(
            WallTransition.TileTransition.FADE,
            WallTransition.resolveDisplayTileTransition("a", "b", step, reducedMotion = true),
        )
        assertEquals(
            WallTransition.TileTransition.SWAP,
            WallTransition.resolveDisplayTileTransition("a", "c", step, reducedMotion = false),
        )
    }
}
