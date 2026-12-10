package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import dev.folia.domain.tone.ToneReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 十段图形均衡：推子 ↔ PEQ 段的映射。
 *
 * 这一层错了，用户看到的是「推了没反应」或「推 1k 结果 2k 也动了」——两种都很难在
 * 界面上自证，所以规则必须单独钉住。
 */
class GraphicEqTest {

    @Test
    fun `默认配方十根推子都在 0，且算平直`() {
        assertEquals(10, GraphicEq.gains(Prescription()).size)
        assertTrue(GraphicEq.gains(Prescription()).all { it == 0f })
        assertTrue(GraphicEq.isFlat(Prescription()))
    }

    @Test
    fun `推一根推子会新增一段，并解开直通`() {
        val next = ToneReducer.reduce(Prescription(), ToneEdit.SetGraphicGain(5, 6f))
        assertFalse(next.passthrough)
        assertEquals(1, next.peq.size)
        val band = next.peq.single()
        assertEquals(FilterType.PEAK, band.type)
        assertEquals(1000f, band.freqHz, 0.01f)
        assertEquals(6f, band.gainDb, 0.01f)
        assertEquals(GraphicEq.Q, band.q, 0.01f)
        assertTrue(band.enabled)
    }

    @Test
    fun `再推同一根是改那一段，不是再加一段`() {
        val twice = ToneReducer.reduce(
            ToneReducer.reduce(Prescription(), ToneEdit.SetGraphicGain(0, 3f)),
            ToneEdit.SetGraphicGain(0, -2f),
        )
        assertEquals(1, twice.peq.size)
        assertEquals(-2f, twice.peq.single().gainDb, 0.01f)
        assertEquals(31f, twice.peq.single().freqHz, 0.01f)
    }

    @Test
    fun `超出 +-12 dB 的推子会被夹回`() {
        val next = ToneReducer.reduce(Prescription(), ToneEdit.SetGraphicGain(3, 40f))
        assertEquals(GraphicEq.MAX_GAIN_DB, next.peq.single().gainDb, 0.01f)
    }

    @Test
    fun `段数已满时挪走离得最近的一段，而不是静默丢弃`() {
        // 先造 10 段「自建」段：频率都避开固定频点。
        var prescription = Prescription(passthrough = false)
        repeat(10) { index ->
            prescription = prescription.copy(
                peq = prescription.peq + PeqBand(
                    type = FilterType.PEAK,
                    enabled = true,
                    freqHz = 400f + index * 37f,
                    gainDb = 1f,
                ),
            )
        }
        assertEquals(ToneLimits.MAX_PEQ_BANDS, prescription.peq.size)

        val next = ToneReducer.reduce(prescription, ToneEdit.SetGraphicGain(0, 4f))
        assertEquals(ToneLimits.MAX_PEQ_BANDS, next.peq.size)
        // 31 Hz 最近的是 400 Hz 那一段，它被挪到了 31 Hz。
        assertTrue(next.peq.any { it.freqHz == 31f && it.gainDb == 4f })
        assertFalse(next.peq.any { it.freqHz == 400f })
    }

    @Test
    fun `平直只清固定频点，截止段留着`() {
        val mixed = Prescription(
            passthrough = false,
            peq = listOf(
                PeqBand(type = FilterType.HIGH_PASS, enabled = true, freqHz = 90f, q = 0.707f),
                PeqBand(type = FilterType.PEAK, enabled = true, freqHz = 250f, gainDb = 5f, q = GraphicEq.Q),
                PeqBand(type = FilterType.PEAK, enabled = true, freqHz = 3333f, gainDb = 2f, q = 1f),
            ),
        )
        val flat = ToneReducer.reduce(mixed, ToneEdit.FlattenGraphicEq)
        assertTrue(GraphicEq.isFlat(flat))
        assertEquals(2, flat.peq.size)
        assertTrue(flat.peq.any { it.type == FilterType.HIGH_PASS })
        assertTrue(flat.peq.any { it.freqHz == 3333f })
    }

    @Test
    fun `参数页把某段挪走后，那根推子回到 0`() {
        val withBand = ToneReducer.reduce(Prescription(), ToneEdit.SetGraphicGain(6, 8f))
        assertEquals(8f, GraphicEq.gains(withBand)[6], 0.01f)
        val moved = ToneReducer.reduce(withBand, ToneEdit.SetBandFrequency(0, 1500f))
        assertEquals(0f, GraphicEq.gains(moved)[6], 0.01f)
    }
}
