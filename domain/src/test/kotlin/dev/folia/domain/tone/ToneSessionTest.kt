package dev.folia.domain.tone

import dev.folia.domain.model.EffectParam
import dev.folia.domain.model.MasterParam
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.ToneScheme
import dev.folia.domain.model.Track
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.PresetRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToneSessionTest {

    @Test
    fun `启动时加载已保存方案库并把当前配方下发给引擎`() = runTest {
        val stored = Prescription(
            enabled = true,
            gains = List(ToneLimits.EQ_BANDS) { 2f },
            effects = Prescription.Effects(width = 1.4f),
        )
        val player = FakePlayer()
        val presets = FakePresets(SchemeLibrary.fallback(stored))

        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        assertEquals(stored, session.state.value)
        assertEquals(listOf(stored), player.applied)
    }

    @Test
    fun `编辑立即下发引擎但只在静默期后落盘一次`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        player.applied.clear()

        session.dispatch(ToneEdit.SetBandGain(4, 6f))
        runCurrent()

        assertEquals(1, player.applied.size)
        assertTrue(player.applied.last().enabled)
        assertEquals(6f, player.applied.last().gains[4], 0f)
        assertEquals(0, presets.saves)

        advanceTimeBy(60)
        runCurrent()
        assertEquals("静默期内不应落盘", 0, presets.saves)

        advanceTimeBy(60)
        runCurrent()
        assertEquals("静默期结束后落一次", 1, presets.saves)
        assertEquals(6f, presets.stored.value.active.prescription.gains[4], 0f)
    }

    @Test
    fun `高频拖动合并成一次落盘且保留最后一次数值`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()

        repeat(8) { step ->
            session.dispatch(ToneEdit.SetEffect(EffectParam.WIDTH, 1.0f + step * 0.1f))
            advanceTimeBy(10)
            runCurrent()
        }
        assertEquals(0, presets.saves)
        advanceTimeBy(150)
        runCurrent()

        assertEquals("拖动过程只落盘一次", 1, presets.saves)
        assertEquals(1.7f, presets.stored.value.active.prescription.effects.width, 0.001f)
    }

    @Test
    fun `无变化编辑不会触碰引擎或存储`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        player.applied.clear()

        session.dispatch(ToneEdit.SetEnabled(false))
        session.dispatch(ToneEdit.SetReplayGainDb(0f))
        advanceUntilIdle()

        assertEquals(0, player.applied.size)
        assertEquals(0, presets.saves)
    }

    @Test
    fun `多方案编辑互不影响切换立即落盘`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100, idFactory = { "custom" })
        advanceUntilIdle()

        session.dispatch(ToneEdit.SetBandGain(1, 5f))
        advanceTimeBy(100)
        runCurrent()
        assertEquals(1, presets.saves)

        session.createScheme("我的调音")
        runCurrent()
        assertEquals(2, presets.saves)
        assertEquals("我的调音", session.schemes.value.active.name)
        assertEquals(5f, session.state.value.gains[1], 0f)

        session.dispatch(ToneEdit.SetBandGain(1, -7f))
        session.selectScheme(SchemeLibrary.DEFAULT_ID)
        runCurrent()
        assertEquals(5f, session.state.value.gains[1], 0f)
        assertEquals(-7f, session.schemes.value.schemes.first { it.id == "custom" }.prescription.gains[1], 0f)

        session.renameScheme("custom", "改名")
        session.deleteScheme("custom")
        runCurrent()
        assertEquals(1, session.schemes.value.schemes.size)
    }

    @Test
    fun `损坏存储不会阻断启动且总开关独立控制`() = runTest {
        val player = FakePlayer()
        val broken = object : PresetRepository {
            override val schemes = flow<SchemeLibrary> { throw IllegalStateException("损坏") }
            override suspend fun saveSchemes(library: SchemeLibrary) = Unit
        }
        val session = ToneSession(player, broken, this, persistDelayMs = 100)
        advanceUntilIdle()
        assertFalse(session.state.value.enabled)

        session.dispatch(ToneEdit.SetEnabled(true))
        assertTrue(session.state.value.enabled)
        assertTrue(session.state.value.isNeutral)
        assertEquals(SchemeLibrary.DEFAULT_ID, session.schemes.value.activeId)
    }

    @Test
    fun `导入合法方案文本入库并激活且立即落盘`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100, idFactory = { "imported" })
        advanceUntilIdle()
        player.applied.clear()

        val source = SchemeLibrary.fallback(
            Prescription(
                enabled = true,
                gains = List(ToneLimits.EQ_BANDS) { 3f },
                effects = Prescription.Effects(width = 1.5f),
            ),
        )
        assertTrue(session.importScheme(ToneLibraryCodec.encode(source)))
        runCurrent()

        assertEquals(2, session.schemes.value.schemes.size)
        assertEquals("imported", session.schemes.value.activeId)
        assertEquals(3f, session.state.value.gains[0], 0f)
        assertEquals(1.5f, session.state.value.effects.width, 0f)
        assertTrue(session.state.value.enabled)
        assertEquals("导入的配方立即下发给引擎", 1, player.applied.size)
        assertEquals("结构性改动立即落盘", 1, presets.saves)
    }

    @Test
    fun `导入非法文本返回false且不改动任何状态`() = runTest {
        val player = FakePlayer()
        val presets = FakePresets()
        val session = ToneSession(player, presets, this, persistDelayMs = 100)
        advanceUntilIdle()
        val before = session.schemes.value
        player.applied.clear()

        assertFalse(session.importScheme("不是 JSON"))
        assertFalse(session.importScheme("{\"v\":1,\"active\":\"default\",\"schemes\":[]}"))
        assertFalse(session.importScheme("{\"v\":2,\"active\":\"default\",\"schemes\":[]}"))

        assertEquals(before, session.schemes.value)
        assertEquals(0, player.applied.size)
        assertEquals(0, presets.saves)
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
