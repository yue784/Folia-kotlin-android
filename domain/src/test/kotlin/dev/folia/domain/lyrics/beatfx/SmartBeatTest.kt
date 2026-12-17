package dev.folia.domain.lyrics.beatfx

import dev.folia.domain.model.LyricVisualStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 智能动感模式 domain 层（上游 `beatEffects.ts` / `smartBeatSettings.ts`）的关键断言。 */
class SmartBeatTest {

    @Test
    fun `默认设置：模式关闭，任何效果强度为 0，单个效果默认强度 1`() {
        val settings = SmartBeatSettings.DEFAULT
        assertEquals(SmartBeatMode.OFF, settings.mode)
        assertFalse(settings.isActive)
        assertEquals(0f, settings.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)
        assertEquals(1f, BeatEffectSetting().strength, 1e-6f)
        assertTrue(BeatEffectSetting().on)
    }

    @Test
    fun `模式开启时未动过的效果按默认强度 1，关掉的效果为 0`() {
        val settings = SmartBeatSettings(
            mode = SmartBeatMode.ON,
            effects = mapOf(BeatEffectIds.HANABI_BEAT_PULSE to BeatEffectSetting(on = false)),
        )
        assertEquals(1f, settings.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)
        assertEquals(0f, settings.strengthOf(BeatEffectIds.HANABI_BEAT_PULSE), 1e-6f)
        // 停用项永不播放。
        assertEquals(0f, settings.strengthOf(BeatEffectIds.PENDOLO_GEAR_BEATS), 1e-6f)
        // 设置值超界会被夹到 0..2。
        val clamped = SmartBeatSettings(
            mode = SmartBeatMode.CACHED,
            effects = mapOf(BeatEffectIds.DIORAMA_RIPPLE to BeatEffectSetting(strength = 9f)),
        )
        assertEquals(2f, clamped.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)
        assertEquals(1f, clamped.partStrength(BeatEffectIds.NEBBIA_DRIZZLE_RIDE, "rain"), 1e-6f)
    }

    @Test
    fun `旧键折叠：全局开关与强度只落到上游 LEGACY_BEAT_LIST_EFFECT_IDS 两项，0_6 映射成 1_2`() {
        val legacy = mapOf(
            SmartBeatKeys.LEGACY_BEAT_REACTIVE to "true",
            SmartBeatKeys.LEGACY_BEAT_INTENSITY to "0.6",
        )
        val settings = SmartBeatSettings.fromSettings(legacy)
        assertEquals(SmartBeatMode.ON, settings.mode)
        assertTrue(settings.isActive)
        assertEquals(1.2f, settings.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-5f)
        assertEquals(1.2f, settings.strengthOf(BeatEffectIds.SONNET_LENS_TEAR), 1e-5f)
        // 其余效果不被旧全局开关折进来（未动过按默认 1）。
        assertEquals(1f, settings.strengthOf(BeatEffectIds.HANABI_BEAT_BURSTS), 1e-6f)
        assertEquals(1f, settings.strengthOf(BeatEffectIds.TEMPERA_INK_FLASH), 1e-6f)
        assertEquals(1f, settings.strengthOf(BeatEffectIds.TUNE_ACTOR_BEAT), 1e-6f)
        assertEquals(1f, settings.strengthOf(BeatEffectIds.PENDOLO_DRUMHEAD), 1e-6f)
    }

    @Test
    fun `旧键关闭时不生效；新键存在时以新键为准`() {
        val off = mapOf(SmartBeatKeys.LEGACY_BEAT_REACTIVE to "false")
        assertEquals(SmartBeatMode.OFF, SmartBeatSettings.fromSettings(off).mode)
        assertEquals(0f, SmartBeatSettings.fromSettings(off).strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)

        // 新键 MODE 缺席、EFFECTS 在场：模式回落到旧开关，旧效果不覆盖新效果。
        val mixed = mapOf(
            SmartBeatKeys.MODE to "off",
            SmartBeatKeys.EFFECTS to "diorama.ripple|0|0.5|",
            SmartBeatKeys.LEGACY_BEAT_REACTIVE to "true",
            SmartBeatKeys.LEGACY_BEAT_INTENSITY to "1",
        )
        val settings = SmartBeatSettings.fromSettings(mixed)
        assertEquals(SmartBeatMode.OFF, settings.mode)
        assertEquals(0f, settings.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)
        assertEquals(0.5f, settings.setting(BeatEffectIds.DIORAMA_RIPPLE).strength, 1e-6f)

        // MODE 在场、EFFECTS 缺席：新模式的设置生效，不折叠旧强度。
        val modeOnly = SmartBeatSettings.fromSettings(
            mapOf(
                SmartBeatKeys.MODE to "cached",
                SmartBeatKeys.LEGACY_BEAT_REACTIVE to "true",
                SmartBeatKeys.LEGACY_BEAT_INTENSITY to "0.5",
            ),
        )
        assertEquals(SmartBeatMode.CACHED, modeOnly.mode)
        assertEquals(emptyMap<String, BeatEffectSetting>(), modeOnly.effects)
        assertEquals(1f, modeOnly.strengthOf(BeatEffectIds.DIORAMA_RIPPLE), 1e-6f)
    }

    @Test
    fun `编解码往返：开关、强度、分项与非法条目`() {
        val source = mapOf(
            BeatEffectIds.DIORAMA_RIPPLE to BeatEffectSetting(on = true, strength = 1.25f),
            BeatEffectIds.NEBBIA_DRIZZLE_RIDE to BeatEffectSetting(
                on = false,
                strength = 1f,
                parts = mapOf("rain" to 0.4f, "bump" to 2f),
            ),
        )
        val raw = SmartBeatSettings.encodeEffects(source)
        val decoded = SmartBeatSettings.decodeEffects(raw)
        assertEquals(source.keys, decoded.keys)
        assertEquals(true, decoded[BeatEffectIds.DIORAMA_RIPPLE]!!.on)
        assertEquals(1.25f, decoded[BeatEffectIds.DIORAMA_RIPPLE]!!.strength, 1e-6f)
        val nebbia = decoded[BeatEffectIds.NEBBIA_DRIZZLE_RIDE]!!
        assertFalse(nebbia.on)
        assertEquals(0.4f, nebbia.parts["rain"]!!, 1e-6f)
        assertEquals(2f, nebbia.parts["bump"]!!, 1e-6f)

        // 非法 id、超界数值、坏字段按上游规则丢弃/夹紧。
        val dirty = "not-an-id|1|1|\nsonnet.lensTear|maybe|9|x=1;=2;y=zz|broken\n"
        val parsed = SmartBeatSettings.decodeEffects(dirty)
        assertNull(parsed["not-an-id"])
        val lens = parsed[BeatEffectIds.SONNET_LENS_TEAR]!!
        assertEquals(true, lens.on)
        assertEquals(2f, lens.strength, 1e-6f)
        assertEquals(1f, lens.parts["x"]!!, 1e-6f)
    }

    @Test
    fun `分项强度按分项读，没动过是 1`() {
        val settings = SmartBeatSettings(
            mode = SmartBeatMode.ON,
            effects = mapOf(
                BeatEffectIds.NEBBIA_AQUA_BEAT to BeatEffectSetting(
                    parts = mapOf("jelly" to 0.75f),
                ),
            ),
        )
        assertEquals(0.75f, settings.partStrength(BeatEffectIds.NEBBIA_AQUA_BEAT, "jelly"), 1e-6f)
        assertEquals(1f, settings.partStrength(BeatEffectIds.NEBBIA_AQUA_BEAT, "weed"), 1e-6f)
        // 停用项不在设置里提供。
        assertTrue(BeatEffectDefs.offered(BeatEffectDefs.ALL).none { it.retired })
        // 每个样式只声明已接线效果。
        assertEquals(
            listOf(BeatEffectIds.HANABI_BEAT_BURSTS, BeatEffectIds.HANABI_BEAT_PULSE),
            BeatEffectDefs.forStyle(LyricVisualStyle.HANABI).map { it.id },
        )
        assertEquals(emptyList<String>(), BeatEffectDefs.forStyle(LyricVisualStyle.CLASSIC).map { it.id })
        assertEquals(emptyList<String>(), BeatEffectDefs.forStyle(LyricVisualStyle.MONET).map { it.id })
        assertEquals(listOf(BeatEffectIds.SONNET_LENS_TEAR), BeatEffectDefs.forStyle(LyricVisualStyle.SONNET).map { it.id })
        assertEquals(listOf(BeatEffectIds.PENDOLO_DRUMHEAD), BeatEffectDefs.forStyle(LyricVisualStyle.PENDOLO).map { it.id })
        // 全部 id 合法且唯一。
        val ids = BeatEffectDefs.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { SmartBeatCodec.encodeEffects(mapOf(it to BeatEffectSetting())).isNotEmpty() })
    }
}
