package dev.folia.player.ui.feature.hexgrid.view

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网格卡片双击起播的判定（上游 `63804c94e`）：
 * 只有歌曲卡、非编辑态、且不是「正在播放的同一首」时才起播——双击正在播放的卡片
 * 不该把它暂停，编辑模式下双击也不该抢走选择操作。
 */
class PolaroidCardDoubleClickTest {

    @Test
    fun `double click plays only a non playing track card outside edit mode`() {
        assertTrue(shouldPlayCardOnDoubleClick(isTrack = true, isEditMode = false, isCurrentPlaying = false))
    }

    @Test
    fun `non track cards ignore double click`() {
        assertFalse(shouldPlayCardOnDoubleClick(isTrack = false, isEditMode = false, isCurrentPlaying = false))
    }

    @Test
    fun `edit mode ignores double click`() {
        assertFalse(shouldPlayCardOnDoubleClick(isTrack = true, isEditMode = true, isCurrentPlaying = false))
    }

    @Test
    fun `double click on the currently playing item does not restart or pause`() {
        assertFalse(shouldPlayCardOnDoubleClick(isTrack = true, isEditMode = false, isCurrentPlaying = true))
    }
}
