package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioChainTest {

    @Test
    fun `信号流读数按前级到输出的顺序覆盖十二节`() {
        val states = AudioChain.stateOf(Prescription())
        assertEquals(
            listOf(
                AudioChain.ChainStage.PREAMP,
                AudioChain.ChainStage.EQ,
                AudioChain.ChainStage.CUTOFF,
                AudioChain.ChainStage.DRIVE,
                AudioChain.ChainStage.CRUSH,
                AudioChain.ChainStage.WOW,
                AudioChain.ChainStage.WIDTH,
                AudioChain.ChainStage.PUNCH,
                AudioChain.ChainStage.SPACE,
                AudioChain.ChainStage.NOISE,
                AudioChain.ChainStage.MASTER,
                AudioChain.ChainStage.LIMITER,
            ),
            states.map { it.stage },
        )
        assertTrue(states.none { it.active })
    }

    @Test
    fun `总开关关闭时任何参数都不算激活`() {
        val p = TonePreset.LOFI.prescription.copy(enabled = false)
        assertTrue(AudioChain.stateOf(p).none { it.active })
    }

    @Test
    fun `预设激活节数与参数一致`() {
        val states = AudioChain.stateOf(TonePreset.LOFI.prescription).associateBy { it.stage }
        assertTrue(states.getValue(AudioChain.ChainStage.EQ).active)
        assertEquals("8 / ${ToneLimits.EQ_BANDS} 段偏离平直", states.getValue(AudioChain.ChainStage.EQ).detail)
        assertTrue(states.getValue(AudioChain.ChainStage.CUTOFF).active)
        assertEquals("90 Hz ~ 6.0 kHz", states.getValue(AudioChain.ChainStage.CUTOFF).detail)
        assertTrue(states.getValue(AudioChain.ChainStage.DRIVE).active)
        assertTrue(states.getValue(AudioChain.ChainStage.CRUSH).active)
        assertTrue(states.getValue(AudioChain.ChainStage.WOW).active)
        assertTrue(states.getValue(AudioChain.ChainStage.NOISE).active)
        assertTrue(states.getValue(AudioChain.ChainStage.WIDTH).active)
        assertEquals("70%", states.getValue(AudioChain.ChainStage.WIDTH).detail)
        assertTrue(states.getValue(AudioChain.ChainStage.SPACE).active)
        assertTrue(states.getValue(AudioChain.ChainStage.PUNCH).active)
        assertFalse(states.getValue(AudioChain.ChainStage.LIMITER).active)
        assertEquals("不额外限制", states.getValue(AudioChain.ChainStage.LIMITER).detail)
    }

    @Test
    fun `截止滤波中性时显示旁路`() {
        val detail = AudioChain.stateOf(TonePreset.FLAT.prescription)
            .first { it.stage == AudioChain.ChainStage.CUTOFF }.detail
        assertEquals("旁路 ~ 旁路", detail)
    }
}
