package dev.folia.domain.tone

import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.Track
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.PresetRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToneSessionTest {

    @Test
    fun loads_stored_library_and_pushes_active_prescription_on_start() = runTest {
        val stored = Prescription(passthrough = false, width = 1.4f)
        val player = FakePlayer()
        val presets = FakePresets(SchemeLibrary.fallback(stored))

        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        assertEquals(stored, session.state.value)
        assertEquals(listOf(stored), player.applied)
    }

    @Test
    fun edit_applies_immediately_but_persists_only_after_quiet_period() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        player.applied.clear()

        session.dispatch(ToneEdit.SetWidthPercent(140))
        runCurrent()

        // 引擎立刻拿到新配方，UI 无需等落盘
        assertEquals(1, player.applied.size)
        assertEquals(1.4f, player.applied.last().width, 1e-6f)
        assertEquals(0, presets.saves)

        advanceTimeBy(60)
        runCurrent()
        assertEquals("静默期内不应落盘", 0, presets.saves)

        advanceTimeBy(60)
        runCurrent()
        assertEquals("静默期结束后落一次", 1, presets.saves)
        assertEquals(1.4f, presets.stored.value.active.prescription.width, 1e-6f)
    }

    @Test
    fun rapid_edits_coalesce_into_one_persist_with_last_value() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        repeat(8) { step ->
            session.dispatch(ToneEdit.SetWidthPercent(100 + step * 10))
            advanceTimeBy(10)
            runCurrent()
        }
        // 此时最后一次编辑后又过了 10ms，仍未到 100ms 静默期
        assertEquals(0, presets.saves)

        advanceTimeBy(150)
        runCurrent()

        assertEquals("拖动过程只落盘一次", 1, presets.saves)
        assertEquals(1.7f, presets.stored.value.active.prescription.width, 1e-6f)
    }

    @Test
    fun no_op_edit_does_not_hit_engine_or_storage() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        player.applied.clear()

        // 默认就是 100%
        session.dispatch(ToneEdit.SetWidthPercent(100))
        advanceTimeBy(200)
        runCurrent()

        assertEquals(0, player.applied.size)
        assertEquals(0, presets.saves)
    }

    @Test
    fun user_edit_before_load_wins_over_stored_value() = runTest {
        val stored = Prescription(passthrough = false, width = 0.5f)
        val player = FakePlayer()
        val presets = FakePresets(SchemeLibrary.fallback(stored))
        val session = ToneSession(player, presets, this, persistDelayMs = 100)

        // 加载协程还没跑，用户先动了参数
        session.dispatch(ToneEdit.SetWidthPercent(150))
        advanceUntilIdle()

        assertEquals(1.5f, session.state.value.width, 1e-6f)
        assertEquals(1.5f, player.applied.last().width, 1e-6f)
    }

    @Test
    fun schemes_are_isolated_and_selecting_pushes_that_scheme() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        player.applied.clear()

        // 默认方案调宽
        session.dispatch(ToneEdit.SetWidthPercent(140))
        runCurrent()
        assertEquals(1.4f, session.state.value.width, 1e-6f)

        // 另建一套：以当前配方为起点并激活
        session.createScheme("耳机")
        runCurrent()
        val headphone = session.schemes.value.active
        assertNotEquals(SchemeLibrary.DEFAULT_ID, headphone.id)
        assertEquals("耳机", headphone.name)
        assertEquals(1.4f, headphone.prescription.width, 1e-6f)

        // 在新方案里改窄，默认方案不受影响
        session.dispatch(ToneEdit.SetWidthPercent(50))
        runCurrent()
        assertEquals(0.5f, session.state.value.width, 1e-6f)
        assertEquals(
            1.4f,
            session.schemes.value.schemes.first { it.id == SchemeLibrary.DEFAULT_ID }.prescription.width,
            1e-6f,
        )

        // 切回默认方案：恢复它自己的值，并下发给引擎
        session.selectScheme(SchemeLibrary.DEFAULT_ID)
        runCurrent()
        assertEquals(1.4f, session.state.value.width, 1e-6f)
        assertEquals(1.4f, player.applied.last().width, 1e-6f)
    }

    @Test
    fun create_scheme_defaults_name_when_input_is_blank() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        session.createScheme("   ")
        runCurrent()

        assertEquals("方案 2", session.schemes.value.active.name)
    }

    @Test
    fun delete_scheme_keeps_at_least_one_and_activates_neighbor() = runTest {
        var nextId = 0
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(
            player = player,
            presets = presets,
            scope = this,
            persistDelayMs = 100,
            idFactory = { "scheme-${nextId++}" },
        )
        advanceUntilIdle()

        // 只剩一套时删除应被忽略，也不写盘
        val before = presets.saves
        session.deleteScheme(SchemeLibrary.DEFAULT_ID)
        runCurrent()
        assertEquals(1, session.schemes.value.schemes.size)
        assertEquals(before, presets.saves)

        // 建两套后删掉激活的那套，应激活相邻项
        session.createScheme("B")
        runCurrent()
        val idB = session.schemes.value.active.id
        session.createScheme("C")
        runCurrent()
        val idC = session.schemes.value.active.id

        session.deleteScheme(idC)
        runCurrent()
        assertEquals(2, session.schemes.value.schemes.size)
        assertEquals(idB, session.schemes.value.activeId)
    }

    @Test
    fun rename_scheme_sanitizes_name_and_ignores_blank() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        session.renameScheme(SchemeLibrary.DEFAULT_ID, "  耳机\n模式  ")
        runCurrent()
        assertEquals("耳机模式", session.schemes.value.active.name)

        session.renameScheme(SchemeLibrary.DEFAULT_ID, "   ")
        runCurrent()
        assertEquals("空名应被忽略", "耳机模式", session.schemes.value.active.name)
    }

    @Test
    fun schemes_and_active_survive_reload() = runTest {
        var nextId = 0
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(
            player = player,
            presets = presets,
            scope = this,
            persistDelayMs = 100,
            idFactory = { "scheme-${nextId++}" },
        )
        advanceUntilIdle()

        session.dispatch(ToneEdit.SetWidthPercent(150))
        runCurrent()
        session.createScheme("车载")
        runCurrent()
        session.dispatch(ToneEdit.SetWidthPercent(60))
        advanceUntilIdle()

        val reloaded = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        assertEquals(2, reloaded.schemes.value.schemes.size)
        assertEquals("车载", reloaded.schemes.value.active.name)
        assertEquals(0.6f, reloaded.state.value.width, 1e-6f)
        assertEquals(
            1.5f,
            reloaded.schemes.value.schemes.first { it.id == SchemeLibrary.DEFAULT_ID }.prescription.width,
            1e-6f,
        )
    }

    private class FakePlayer : PlayerController {
        val applied = mutableListOf<Prescription>()
        override val snapshot: StateFlow<PlaybackSnapshot> = MutableStateFlow(PlaybackSnapshot())

        override fun setQueue(tracks: List<Track>, startIndex: Int, autoPlay: Boolean, startPositionMs: Long) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun toggle() = Unit
        override fun next() = Unit
        override fun previous() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setRepeatMode(mode: RepeatMode) = Unit
        override fun setShuffleEnabled(enabled: Boolean) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun apply(prescription: Prescription) {
            applied += prescription
        }

        override fun release() = Unit
    }

    private class FakePresets(initial: SchemeLibrary = SchemeLibrary()) : PresetRepository {
        val stored = MutableStateFlow(initial)
        var saves = 0

        override val schemes: StateFlow<SchemeLibrary> = stored

        override suspend fun saveSchemes(library: SchemeLibrary) {
            saves++
            stored.value = library
        }
    }
}
