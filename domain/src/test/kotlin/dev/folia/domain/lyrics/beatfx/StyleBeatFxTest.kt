package dev.folia.domain.lyrics.beatfx

import dev.folia.domain.lyrics.pendolo.PendoloBeatFx
import dev.folia.domain.lyrics.sonnet.SonnetBeatFx
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 商籁与时计的节拍效果纯包络。 */
class StyleBeatFxTest {

    @Test
    fun `商籁：拍上放大轻摆，重拍带撕裂与辉光，强度 0 时原样`() {
        val beats = listOf(1000L, 1500L, 2000L)
        val downbeats = listOf(2000L)
        assertEquals(SonnetBeatFx.Frame(), SonnetBeatFx.frame(beats, downbeats, 1.0, 0f))
        val beat = SonnetBeatFx.frame(beats, downbeats, 1.0, 1f)
        assertTrue(beat.zoom > 1.0)
        assertTrue(beat.rotationRad != 0.0)
        assertEquals(0.0, beat.tear, 1e-9)
        val down = SonnetBeatFx.frame(beats, downbeats, 2.0, 1f)
        assertTrue(down.zoom > beat.zoom)
        assertTrue(down.tear > 0.0)
        assertTrue(down.flare > 0.0)
        // 强度加倍：包络线性放大（但各包络自身 ≤1）。
        val strong = SonnetBeatFx.frame(beats, downbeats, 2.0, 2f)
        assertTrue(strong.flare > down.flare)
        // 拍之外没有包络。
        assertEquals(SonnetBeatFx.Frame(), SonnetBeatFx.frame(beats, downbeats, 10.0, 1f))
    }

    @Test
    fun `时计：底鼓鼓起与震屏、军鼓偏倾、镲片点亮刻度`() {
        val hits = TemperaDrumHits(
            times = doubleArrayOf(1.0, 1.0, 1.0),
            strengths = doubleArrayOf(0.9, 0.8, 0.7),
            kinds = intArrayOf(0, 1, 2),
        )
        assertEquals(PendoloBeatFx.Frame(), PendoloBeatFx.frame(hits, 1.0, 0f))
        val fx = PendoloBeatFx.frame(hits, 1.0, 1f)
        assertTrue(fx.kick > 0.5)
        assertTrue(fx.swellScale != 1.0)
        assertTrue(fx.tiltPx != 0.0)
        assertTrue(fx.shakeX != 0.0 || fx.shakeY != 0.0)
        assertTrue(fx.glow > 0.5)
        assertTrue(fx.tickLight > 0.3)
        // 没有鼓点时静止。
        assertEquals(PendoloBeatFx.Frame(), PendoloBeatFx.frame(hits, 5.0, 1f))
    }
}
