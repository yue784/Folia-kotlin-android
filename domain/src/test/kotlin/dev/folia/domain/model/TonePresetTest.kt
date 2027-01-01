package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TonePresetTest {

    @Test
    fun `六个预设与上游 major 一一对应且全部已启用`() {
        assertEquals(
            listOf("原声", "Lo-Fi", "收音机", "大厅", "人声", "低音增强"),
            TonePreset.entries.map { it.label },
        )
        assertTrue(TonePreset.entries.all { it.prescription.enabled })
        assertTrue(TonePreset.entries.all { it.prescription.gains.size == ToneLimits.EQ_BANDS })
        assertTrue(TonePreset.entries.all { it.prescription == it.prescription.sanitized() })
        assertEquals(listOf(-4f, -2f, 0f, 2f, 3f, 2f, 0f, -3f, -7f, -10f),
            TonePreset.LOFI.prescription.gains)
    }

    @Test
    fun `每个预设都有可听差异且不落在非法区间`() {
        assertTrue(TonePreset.entries.map { it.prescription }.distinct().size == TonePreset.entries.size)
        TonePreset.entries.forEach { preset ->
            val p = preset.prescription
            assertTrue(p.gains.all { it in ToneLimits.BAND_GAIN_DB })
            assertTrue(p.effects.highpassHz in ToneLimits.HIGHPASS_HZ)
            assertTrue(p.effects.lowpassHz in ToneLimits.LOWPASS_HZ)
            assertTrue(p.effects.width in ToneLimits.WIDTH)
        }
        assertTrue(TonePreset.FLAT.prescription.isNeutral)
        assertTrue(TonePreset.LOFI.prescription.effects.lowpassHz == 6000f)
        assertTrue(TonePreset.RADIO.prescription.effects.highpassHz == 420f)
        assertTrue(TonePreset.RADIO.prescription.effects.lowpassHz == 3800f)
        assertTrue(TonePreset.HALL.prescription.effects.space > 0f)
        assertTrue(TonePreset.VOCAL.prescription.effects.highpassHz == 110f)
        assertTrue(TonePreset.BASS.prescription.gains[0] > TonePreset.FLAT.prescription.gains[0])
    }
}
