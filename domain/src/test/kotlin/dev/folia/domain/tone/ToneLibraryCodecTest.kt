package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneLibraryCodecTest {

    @Test
    fun `v3 编解码往返保留全部滑杆与方案库结构`() {
        val rich = Prescription(
            enabled = true,
            gains = listOf(1f, -2f, 3f, -4f, 5f, -6f, 7f, -8f, 9f, -10f),
            effects = Prescription.Effects(90f, 6000f, 0.28f, 0.45f, 0.32f, 0.22f, 0.7f, 0.16f, 0.4f),
            master = Prescription.Master(2.5f, 0.3f, 0.4f, 0.2f, -0.15f, -3f, -1f, 0.5f),
            replayGainDb = -4.5f,
        )
        val library = SchemeLibrary(
            schemes = listOf(
                ToneScheme("default", "默认方案", Prescription()),
                ToneScheme("s2", "带\"引号\"\\反斜杠 和 🎧", rich),
            ),
            activeId = "s2",
        )
        val json = ToneLibraryCodec.encode(library)
        assertTrue(json.startsWith("{\"v\":3,"))
        assertEquals(library, ToneLibraryCodec.decode(json))
    }

    @Test
    fun `非法与旧版本数据一律返回 null 不读取旧数据`() {
        assertNull(ToneLibraryCodec.decode(""))
        assertNull(ToneLibraryCodec.decode("{not json"))
        assertNull(ToneLibraryCodec.decode("{\"v\":2,\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":1,\"enabled\":true,\"gains\":[1,2,3]}"))
        assertNull(ToneLibraryCodec.decode("{\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":3,\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":3,\"active\":\"a\",\"schemes\":[{\"name\":\"A\"}]}"))
    }

    @Test
    fun `编码时会把非有限数归零并保证解码结果合法`() {
        val dirty = SchemeLibrary(
            schemes = listOf(
                ToneScheme(
                    id = "default",
                    name = "默认方案",
                    prescription = Prescription(
                        enabled = true,
                        gains = listOf(Float.NaN, 999f) + List(8) { 0f },
                        effects = Prescription.Effects(drive = Float.POSITIVE_INFINITY),
                    ),
                ),
            ),
        )
        val decoded = ToneLibraryCodec.decode(ToneLibraryCodec.encode(dirty))
        assertNotNull(decoded)
        assertEquals(0f, decoded!!.active.prescription.gains[0], 0f)
        assertEquals(ToneLimits.BAND_GAIN_DB.endInclusive, decoded.active.prescription.gains[1], 0f)
        assertEquals(0f, decoded.active.prescription.effects.drive, 0f)
    }
}
