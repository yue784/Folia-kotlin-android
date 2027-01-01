package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 方案库是纯数据变换，所有不变量在这里钉死；
 * 会话层（ToneSession）只负责把结果下发给引擎、落盘，不再重复校验规则。
 */
class SchemeLibraryTest {

    @Test
    fun with_active_prescription_only_touches_active_scheme() {
        val library = SchemeLibrary(
            schemes = listOf(
                ToneScheme("a", "A", Prescription(effects = Prescription.Effects(width = 1.0f))),
                ToneScheme("b", "B", Prescription(effects = Prescription.Effects(width = 1.0f))),
            ),
            activeId = "b",
        )

        val updated = library.withActivePrescription(
            Prescription(effects = Prescription.Effects(width = 0.5f)),
        )

        assertEquals(1.0f, updated.schemes.first { it.id == "a" }.prescription.effects.width, 1e-6f)
        assertEquals(0.5f, updated.schemes.first { it.id == "b" }.prescription.effects.width, 1e-6f)
    }

    @Test
    fun selecting_unknown_id_is_a_no_op() {
        val library = SchemeLibrary()
        assertSame(library, library.selecting("missing"))
    }

    @Test
    fun adding_rejects_duplicate_id() {
        val library = SchemeLibrary()
        val duplicate = ToneScheme(SchemeLibrary.DEFAULT_ID, "冒名")
        assertSame(library, library.adding(duplicate))
    }

    @Test
    fun removing_last_scheme_is_rejected() {
        val library = SchemeLibrary()
        assertSame(library, library.removing(SchemeLibrary.DEFAULT_ID))
    }

    @Test
    fun removing_active_scheme_activates_neighbor() {
        val library = SchemeLibrary(
            schemes = listOf(
                ToneScheme("a", "A"),
                ToneScheme("b", "B"),
                ToneScheme("c", "C"),
            ),
            activeId = "b",
        )

        // 删中间的 b：相邻取原位置那一项，即 c
        val updated = library.removing("b")
        assertEquals(listOf("a", "c"), updated.schemes.map { it.id })
        assertEquals("c", updated.activeId)

        // 删末尾的 c：索引越界回退到最后一个（a）
        val tail = updated.removing("c")
        assertEquals(listOf("a"), tail.schemes.map { it.id })
        assertEquals("a", tail.activeId)
    }

    @Test
    fun renaming_ignores_blank_and_strips_control_characters() {
        val library = SchemeLibrary()
        assertSame(library, library.renaming(SchemeLibrary.DEFAULT_ID, "   "))

        val renamed = library.renaming(SchemeLibrary.DEFAULT_ID, "  耳机\n模式\t")
        assertEquals("耳机模式", renamed.active.name)
    }

    @Test
    fun sanitize_name_caps_length() {
        val long = "很".repeat(SchemeLibrary.MAX_NAME_LENGTH + 10)
        assertEquals(SchemeLibrary.MAX_NAME_LENGTH, SchemeLibrary.sanitizeName(long).length)
    }

    @Test
    fun normalized_repairs_empty_list_duplicate_ids_and_dangling_active() {
        val empty = SchemeLibrary(schemes = emptyList(), activeId = "nope").normalized()
        assertEquals(1, empty.schemes.size)
        assertEquals(SchemeLibrary.DEFAULT_NAME, empty.active.name)
        assertTrue(empty.schemes.any { it.id == empty.activeId })

        val messy = SchemeLibrary(
            schemes = listOf(
                ToneScheme("a", ""),
                ToneScheme("a", "重复"),
                ToneScheme("  ", "空 id"),
            ),
            activeId = "missing",
        ).normalized()

        assertEquals(listOf("a"), messy.schemes.map { it.id })
        assertEquals("a", messy.activeId)
        assertEquals(SchemeLibrary.DEFAULT_NAME, messy.active.name)
    }

    @Test
    fun fallback_wraps_single_prescription_as_default_scheme() {
        val p = Prescription(effects = Prescription.Effects(width = 1.3f))
        val library = SchemeLibrary.fallback(p)

        assertEquals(1, library.schemes.size)
        assertEquals(p, library.active.prescription)
    }
}
