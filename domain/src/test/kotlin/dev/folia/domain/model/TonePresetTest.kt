package dev.folia.domain.model

import dev.folia.domain.tone.EqResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 出厂预设契约：预设必须是"能听出差别"的配方，不能只是换了个名字。
 *
 * 最容易被写坏的是 lofi / radio / hall 这种靠截止滤波器表达空间的预设：
 * 段类型写错（写成 PEAK）或频率写在中性点，曲线就不会变，用户点了像没反应。
 */
class TonePresetTest {

    @Test
    fun every_preset_except_flat_engages_the_chain() {
        TonePreset.entries.forEach { preset ->
            if (preset == TonePreset.FLAT) {
                assertTrue("原声应是直通", preset.prescription.passthrough)
            } else {
                assertFalse("${preset.label} 应解除直通", preset.prescription.passthrough)
            }
        }
    }

    @Test
    fun every_preset_changes_something_audible() {
        val freqs = EqResponse.logFrequencies(48)
        val reference = EqResponse.sample(TonePreset.FLAT.prescription, freqs)
        TonePreset.entries.filter { it != TonePreset.FLAT }.forEach { preset ->
            val p = preset.prescription
            val curve = EqResponse.sample(p, freqs)
            val maxDelta = curve.indices.maxOf { abs(curve[it] - reference[it]) }
            // 空间/动态类预设（耳机、夜间）只动宽度、交叉馈送、响度或限幅，
            // 不体现在频响曲线上，要单独认，否则会误判成"点了没反应"。
            val nonEq = p.width != 1f || p.crossfeed > 0f || p.loudnessAmount > 0f ||
                p.limiterEnabled || p.ditherEnabled || abs(p.preampDb) > 0f
            assertTrue(
                "${preset.label} 既没改曲线也没动任何链上参数",
                maxDelta > 0.5 || nonEq,
            )
        }
    }

    @Test
    fun lofi_and_radio_use_real_cut_filters() {
        val lofi = TonePreset.LOFI.prescription.peq
        assertTrue(lofi.any { it.type == FilterType.HIGH_PASS && it.enabled })
        assertTrue(lofi.any { it.type == FilterType.LOW_PASS && it.enabled })

        val radio = TonePreset.RADIO.prescription.peq
        assertEquals(2, radio.size)
        assertTrue(radio.all { it.enabled })
        assertTrue(radio.any { it.type == FilterType.HIGH_PASS && it.freqHz == 420f })
        assertTrue(radio.any { it.type == FilterType.LOW_PASS && it.freqHz == 3800f })
    }

    @Test
    fun radio_actually_cuts_both_ends() {
        val p = TonePreset.RADIO.prescription
        assertTrue("50 Hz 应被高通挡住", EqResponse.magnitudeDb(p, 50.0) < -12.0)
        assertTrue("12 kHz 应被低通挡住", EqResponse.magnitudeDb(p, 12000.0) < -12.0)
    }
}
