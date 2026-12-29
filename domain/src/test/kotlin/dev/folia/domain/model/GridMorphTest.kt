package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 18 号 §4.5 / 21 号 §3.3：移形换影与级联入场的数值。 */
class GridMorphTest {

    @Test
    fun travelIsCappedAtTwoSixty() {
        assertEquals(128f, GridMorph.entranceTravel(1000f, 400f), 0.001f)
        assertEquals(260f, GridMorph.entranceTravel(2000f, 2000f), 0.001f)
    }

    @Test
    fun cascadeDelayUsesBasePlusEasedPlusSeed() {
        assertEquals(0.04f, GridMorph.cascadeDelayS(0f, 0f), 0.0001f)
        // 0.04 + 0.5×0.34 + 0.5×0.04 = 0.23
        assertEquals(0.23f, GridMorph.cascadeDelayS(0.5f, 0.5f), 0.0001f)
    }

    @Test
    fun cascadeDelayIsClampedToThirtyTwoHundredths() {
        // 0.04 + 0.34 + 0.04 = 0.42 → 封顶 0.32
        assertEquals(0.32f, GridMorph.cascadeDelayS(1f, 1f), 0.0001f)
    }

    @Test
    fun seedIsStableAndNormalized() {
        val a = GridMorph.seedFor("album-42")
        val b = GridMorph.seedFor("album-42")
        assertEquals(a, b, 0f)
        assertTrue(a >= 0f && a < 1f)
    }

    @Test
    fun seedDiffersAcrossKeys() {
        assertTrue(GridMorph.seedFor("a") != GridMorph.seedFor("b"))
    }

    @Test
    fun stableHashIsNonNegative() {
        listOf("", "x", "很长的中文键名", "album-9999").forEach {
            assertTrue(GridMorph.stableHash(it) >= 0)
        }
    }

    @Test
    fun morphEligibilityUsesMinRectWidth() {
        assertTrue(GridMorph.isMorphEligible(48f))
        assertFalse(GridMorph.isMorphEligible(47.9f))
    }

    @Test
    fun flightProgressMatchesDampedSpringCurve() {
        assertEquals(0f, GridMorph.flightProgress(0f), 0.0001f)
        assertEquals(0.651258f, GridMorph.flightProgress(0.25f), 0.0001f)
        assertEquals(0.967155f, GridMorph.flightProgress(0.5f), 0.0001f)
        assertEquals(1.004969f, GridMorph.flightProgress(0.75f), 0.0001f)
        assertEquals(1f, GridMorph.flightProgress(1f), 0.0001f)
    }

    @Test
    fun seedMatchesJsUnsignedOverflow() {
        // JS `hash = (hash * 31 + charCode) >>> 0` 的无符号取模：含溢出键。
        assertEquals(0, GridMorph.seedHash(""))
        assertEquals(0.572f, GridMorph.seedFor("album-42"), 0.0001f)
        assertEquals(0.223f, GridMorph.seedFor("track-1"), 0.0001f)
        assertEquals(0.485f, GridMorph.seedFor("very-long-key-to-overflow-32bit"), 0.0001f)
    }

    @Test
    fun constantsMatchContract() {
        assertEquals(50, GridMorph.Z_INDEX)
        assertEquals(450, GridMorph.OBSERVATION_WINDOW_MS)
        assertEquals(2400, GridMorph.PLAN_TTL_MS)
        assertEquals(0f, GridMorph.ROTATE_DEG, 0f)
        assertEquals(460, GridMorph.FLIGHT_MS)
        assertEquals(500, GridMorph.FLY_IN_MS)
        assertEquals(420, GridMorph.CARD_ENTRANCE_MS)
        assertEquals(360, GridMorph.CARD_EXIT_MS)
        assertEquals(460, GridMorph.TRACK_REMOVAL_MS)
        assertEquals(0.2f, GridMorph.FLIGHT_TURN_FROM, 0f)
        assertEquals(0.7f, GridMorph.FLIGHT_TURN_TO, 0f)
        assertEquals(GridMorph.HANDOVER_MS / 2, GridMorph.GIVES_WAY_AFTER_MS)
        assertEquals(140, GridMorph.TURN_AWAY_MS)
        assertEquals(260, GridMorph.TURN_IN_MS)
        assertEquals(140, GridMorph.FADE_OVER_HERO_MS)
        assertEquals(260, GridMorph.FADE_ALONE_MS)
        assertEquals(300, GridMorph.PAGE_ENTER_MS)
        assertEquals(300, GridMorph.PAGE_EXIT_MS)
        assertEquals(400, GridMorph.PAGE_EXIT_WITH_FLIGHT_MS)
        assertEquals(0.98f, GridMorph.CARD_EXIT_SCALE, 0f)
        assertEquals(90f, GridMorph.CARD_EXIT_ROTATE_Y, 0f)
    }

    @Test
    fun flightTurnCrossfadeIsClampedToTurnWindow() {
        // morphFlight.ts TURN = { from: 0.2, to: 0.7 }：起落封面在飞行进度 0.2→0.7 线性交叉淡化。
        assertEquals(1f, GridMorph.flightTurnLeaving(0f), 0.0001f)
        assertEquals(1f, GridMorph.flightTurnLeaving(0.2f), 0.0001f)
        assertEquals(0.5f, GridMorph.flightTurnLeaving(0.45f), 0.0001f)
        assertEquals(0f, GridMorph.flightTurnLeaving(0.7f), 0.0001f)
        assertEquals(0f, GridMorph.flightTurnLeaving(1f), 0.0001f)
        assertEquals(0f, GridMorph.flightTurnArriving(0.2f), 0.0001f)
        assertEquals(0.5f, GridMorph.flightTurnArriving(0.45f), 0.0001f)
        assertEquals(1f, GridMorph.flightTurnArriving(0.7f), 0.0001f)
        assertEquals(1f, GridMorph.flightTurnArriving(1f), 0.0001f)
    }

    @Test
    fun flightFadeHandlesDegenerateWindow() {
        assertEquals(1f, GridMorph.flightFade(1f, 0f, 0.5f, 0.5f, 0.49f), 0f)
        assertEquals(0f, GridMorph.flightFade(1f, 0f, 0.5f, 0.5f, 0.5f), 0f)
        assertEquals(0.25f, GridMorph.flightFade(0f, 1f, 0f, 1f, 0.25f), 0.0001f)
    }
}
