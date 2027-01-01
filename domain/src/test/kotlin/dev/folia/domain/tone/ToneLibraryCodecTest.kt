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
    fun `v4 编解码往返保留全部滑杆与方案库结构`() {
        val rich = Prescription(
            enabled = true,
            gains = listOf(1f, -2f, 3f, -4f, 5f, -6f, 7f, -8f, 9f, -10f),
            effects = Prescription.Effects(
                90f, 6000f, 0.28f, 0.45f, 0.32f, 0.22f, 0.7f, 0.16f, 0.4f,
                reverbRoom = 1.25f,
                reverbDamp = 0.62f,
                reverbPreDelayMs = 35f,
                compThresholdDb = -18f,
                compRatio = 4.5f,
                compAttackMs = 12f,
                compReleaseMs = 220f,
            ),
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
        assertTrue(json.startsWith("{\"v\":4,"))
        assertEquals(library, ToneLibraryCodec.decode(json))
    }

    @Test
    fun `v3 旧导出文本仍可导入 细化滑杆落到中性默认值`() {
        val v3Json = "{\"v\":3,\"active\":\"s2\",\"schemes\":[" +
            "{\"id\":\"s2\",\"name\":\"旧方案\",\"prescription\":{" +
            "\"enabled\":true,\"gains\":[1,-2,3,-4,5,-6,7,-8,9,-10]," +
            "\"effects\":{\"highpassHz\":90,\"lowpassHz\":6000,\"drive\":0.28,\"crush\":0.45," +
            "\"wow\":0.32,\"noise\":0.22,\"width\":0.7,\"space\":0.16,\"punch\":0.4}," +
            "\"master\":{\"preampDb\":2.5,\"clarity\":0.3,\"loudness\":0.4,\"crossfeed\":0.2," +
            "\"balance\":-0.15,\"limiterThresholdDb\":-3,\"outputCeilingDb\":-1,\"dither\":0.5}," +
            "\"replayGainDb\":-4.5}}]}"
        val decoded = ToneLibraryCodec.decode(v3Json)
        assertNotNull(decoded)
        val effects = decoded!!.active.prescription.effects
        assertEquals(ToneLimits.REVERB_ROOM_DEFAULT, effects.reverbRoom, 0f)
        assertEquals(ToneLimits.REVERB_DAMP_DEFAULT, effects.reverbDamp, 0f)
        assertEquals(0f, effects.reverbPreDelayMs, 0f)
        assertEquals(ToneLimits.COMP_AUTO, effects.compThresholdDb, 0f)
        assertEquals(ToneLimits.COMP_AUTO, effects.compRatio, 0f)
        assertEquals(ToneLimits.COMP_AUTO, effects.compAttackMs, 0f)
        assertEquals(ToneLimits.COMP_AUTO, effects.compReleaseMs, 0f)
        assertEquals(0.4f, effects.punch, 0f)
    }

    @Test
    fun `非法与旧版本数据一律返回 null 不读取旧数据`() {
        assertNull(ToneLibraryCodec.decode(""))
        assertNull(ToneLibraryCodec.decode("{not json"))
        assertNull(ToneLibraryCodec.decode("{\"v\":2,\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":1,\"enabled\":true,\"gains\":[1,2,3]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":5,\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":4,\"active\":\"a\",\"schemes\":[]}"))
        assertNull(ToneLibraryCodec.decode("{\"v\":4,\"active\":\"a\",\"schemes\":[{\"name\":\"A\"}]}"))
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
