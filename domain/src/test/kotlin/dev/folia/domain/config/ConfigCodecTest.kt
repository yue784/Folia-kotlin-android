package dev.folia.domain.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigCodecTest {

    private val sample = linkedMapOf(
        "theme_preset" to "dark",
        "grid_columns" to "5",
        "transparent_player_background" to "true",
        "lattice_poster_tint_color" to "#ea580c",
    )

    @Test
    fun round_trip_keeps_every_entry() {
        val decoded = ConfigCodec.decode(ConfigCodec.encode(sample))
        assertEquals(sample, decoded)
    }

    @Test
    fun encode_is_stable_for_the_same_map() {
        // 同一份设置、不同插入顺序，编出来的码必须一样——否则用户会以为「配置变了」。
        val reordered = linkedMapOf(
            "lattice_poster_tint_color" to "#ea580c",
            "transparent_player_background" to "true",
            "grid_columns" to "5",
            "theme_preset" to "dark",
        )
        assertEquals(ConfigCodec.encode(sample), ConfigCodec.encode(reordered))
    }

    @Test
    fun decode_accepts_missing_prefix() {
        val code = ConfigCodec.encode(sample).removePrefix(ConfigCodec.PREFIX)
        assertEquals(sample, ConfigCodec.decode(code))
    }

    @Test
    fun decode_accepts_whitespace_and_line_breaks() {
        // 聊天软件常把长码折行；裁掉换行与首尾空白后仍应能读。
        val code = ConfigCodec.encode(sample)
        val folded = "  " + code.chunked(24).joinToString("\n") + "  "
        assertEquals(sample, ConfigCodec.decode(folded))
    }

    @Test
    fun special_characters_survive() {
        val tricky = mapOf(
            "custom_name" to "夜 晚 / #1 = 50%",
            "emoji" to "🌙",
            "empty" to "",
        )
        assertEquals(tricky, ConfigCodec.decode(ConfigCodec.encode(tricky)))
    }

    @Test
    fun garbage_returns_null() {
        assertNull(ConfigCodec.decode(""))
        assertNull(ConfigCodec.decode("   "))
        assertNull(ConfigCodec.decode("这不是配置码"))
    }

    @Test
    fun diff_lists_only_changed_keys_in_order() {
        val current = mapOf("a" to "1", "b" to "2", "c" to "3")
        val incoming = mapOf("a" to "1", "b" to "9", "d" to "4")
        val diff = ConfigCodec.diff(current, incoming)

        assertEquals(listOf("b", "c", "d"), diff.map { it.key })
        assertEquals(ConfigCodec.Diff("b", "2", "9"), diff[0])
        assertEquals(ConfigCodec.Diff("c", "3", null), diff[1])
        assertEquals(ConfigCodec.Diff("d", null, "4"), diff[2])
        assertTrue(diff.all { it.isChange })
    }

    @Test
    fun diff_is_empty_when_nothing_changes() {
        assertTrue(ConfigCodec.diff(sample, sample.toMap()).isEmpty())
    }

    @Test
    fun ai_credentials_never_enter_config_codes() {
        val values = mapOf(
            "theme_preset" to "dark",
            "ai_api_key" to "sk-very-secret",
            "ai_api_key_endpoint" to "https://api.deepseek.com",
            "ai_api_key_gemini" to "gem-very-secret",
        )
        val decoded = ConfigCodec.decode(ConfigCodec.encode(values))
        assertEquals(mapOf("theme_preset" to "dark"), decoded)
        assertFalse(ConfigCodec.encode(values).contains("secret"))
        val diff = ConfigCodec.diff(values, values + ("theme_preset" to "light"))
        assertEquals(listOf("theme_preset"), diff.map { it.key })
        assertTrue(diff.none { it.current?.contains("secret") == true || it.incoming?.contains("secret") == true })
    }
}
