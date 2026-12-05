package dev.folia.domain.tone

import dev.folia.domain.model.CutFilter
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 修复页 → PEQ 段 的映射契约。
 *
 * 这页最容易出的两个问题都在这里锁死：
 *  1) 来回开关/切页时重复追加段，最后 10 段全被两只滤波器占满；
 *  2) 关闭时把段删掉，用户下次打开频率丢了。
 */
class RepairCutsTest {

    @Test
    fun first_enable_appends_a_dedicated_band() {
        val next = RepairCuts.configure(
            prescription = Prescription(),
            cut = CutFilter.HIGH_PASS,
            enabled = true,
            hz = 80f,
        )

        assertEquals(1, next.peq.size)
        assertEquals(FilterType.HIGH_PASS, next.peq.single().type)
        assertTrue(next.peq.single().enabled)
        assertEquals(80f, next.peq.single().freqHz, 1e-3f)
        assertEquals(0f, next.peq.single().gainDb, 1e-3f)
    }

    @Test
    fun repeated_configuration_updates_in_place() {
        val once = RepairCuts.configure(Prescription(), CutFilter.HIGH_PASS, true, 80f)
        val twice = RepairCuts.configure(once, CutFilter.HIGH_PASS, true, 120f)
        val thrice = RepairCuts.configure(twice, CutFilter.HIGH_PASS, true, 160f, q = 1.2f)

        assertEquals("反复拖动不能长出新段", 1, thrice.peq.size)
        assertEquals(160f, thrice.peq.single().freqHz, 1e-3f)
        assertEquals(1.2f, thrice.peq.single().q, 1e-3f)
    }

    @Test
    fun the_two_cuts_are_independent() {
        val both = RepairCuts.configure(
            RepairCuts.configure(Prescription(), CutFilter.HIGH_PASS, true, 80f),
            CutFilter.LOW_PASS,
            true,
            12000f,
        )

        assertEquals(2, both.peq.size)
        assertEquals(FilterType.HIGH_PASS, both.peq[0].type)
        assertEquals(FilterType.LOW_PASS, both.peq[1].type)
        assertTrue(RepairCuts.isActive(both, CutFilter.HIGH_PASS))
        assertTrue(RepairCuts.isActive(both, CutFilter.LOW_PASS))
    }

    @Test
    fun disabling_keeps_the_band_and_its_frequency() {
        val on = RepairCuts.configure(Prescription(), CutFilter.LOW_PASS, true, 9000f)
        val off = RepairCuts.configure(on, CutFilter.LOW_PASS, false, 9000f)

        assertEquals(1, off.peq.size)
        assertFalse(off.peq.single().enabled)
        assertEquals(9000f, RepairCuts.frequencyOf(off, CutFilter.LOW_PASS), 1e-3f)
        assertFalse(RepairCuts.isActive(off, CutFilter.LOW_PASS))
    }

    @Test
    fun disabling_without_a_band_is_a_no_op() {
        val current = Prescription()
        val next = RepairCuts.configure(current, CutFilter.HIGH_PASS, false, 80f)

        assertEquals(0, next.peq.size)
        assertNull(RepairCuts.find(next, CutFilter.HIGH_PASS))
    }

    @Test
    fun frequency_and_q_are_clamped_to_the_cut_range() {
        val next = RepairCuts.configure(Prescription(), CutFilter.HIGH_PASS, true, hz = 10_000f, q = 99f)

        assertEquals(2000f, next.peq.single().freqHz, 1e-3f)
        assertEquals(ToneLimits.CUT_Q.endInclusive, next.peq.single().q, 1e-4f)
    }

    @Test
    fun full_band_list_is_not_robbed_to_make_room() {
        val full = Prescription(
            peq = List(ToneLimits.MAX_PEQ_BANDS) {
                PeqBand(type = FilterType.PEAK, enabled = true, freqHz = 1000f, gainDb = 1f)
            },
        )
        val next = RepairCuts.configure(full, CutFilter.HIGH_PASS, true, 80f)

        assertEquals(ToneLimits.MAX_PEQ_BANDS, next.peq.size)
        assertTrue("原有段不能被挤掉", next.peq.all { it.type == FilterType.PEAK })
    }

    @Test
    fun neutral_frequency_is_not_counted_as_active() {
        val band = RepairCuts.configure(Prescription(), CutFilter.HIGH_PASS, true, CutFilter.HIGH_PASS.neutralHz)

        assertEquals(1, band.peq.size)
        assertTrue(band.peq.single().enabled)
        assertFalse("20 Hz 等于不切，不应显示为参与中", RepairCuts.isActive(band, CutFilter.HIGH_PASS))
    }

    @Test
    fun reducer_clears_passthrough_when_a_cut_is_engaged() {
        val next = ToneReducer.reduce(
            Prescription(passthrough = true),
            ToneEdit.ConfigureCut(CutFilter.HIGH_PASS, enabled = true, hz = 80f),
        )

        assertFalse(next.passthrough)
        assertEquals(1, next.peq.size)
    }

    @Test
    fun reducer_does_not_clear_passthrough_for_a_no_op_disable() {
        val current = Prescription(passthrough = true)
        val next = ToneReducer.reduce(
            current,
            ToneEdit.ConfigureCut(CutFilter.LOW_PASS, enabled = false, hz = 12000f),
        )

        assertTrue("空操作不应解开直通", next.passthrough)
        assertEquals(current, next)
    }
}
