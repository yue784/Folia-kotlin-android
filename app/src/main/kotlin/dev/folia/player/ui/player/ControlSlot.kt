package dev.folia.player.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.player.ui.icons.FoliaIcons

/** 胶囊两个槽位中的哪一个（契约 20 号 §4.1）。 */
enum class PlayerControlSlotSide { PRIMARY, SECONDARY }

/**
 * 一个槽位当前解析成的按钮：图标、是否高亮、是否可用、点下去做什么。
 * 由 [PlayerScreen] 组装（它才拿得到播放状态与面板回调），胶囊只负责画。
 */
data class ControlSlotUi(
    val action: PlayerControlSlotAction,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit = {},
)

/** 动作 → 图标（循环随模式换三态图标，喜爱按状态换实心）。 */
fun controlSlotIcon(action: PlayerControlSlotAction, repeatMode: RepeatMode, liked: Boolean): ImageVector =
    when (action) {
        PlayerControlSlotAction.LOOP ->
            if (repeatMode == RepeatMode.ONE) FoliaIcons.RepeatOne else FoliaIcons.Repeat
        PlayerControlSlotAction.PREV -> FoliaIcons.SkipPrevious
        PlayerControlSlotAction.NEXT -> FoliaIcons.SkipNext
        PlayerControlSlotAction.SHUFFLE -> FoliaIcons.Shuffle
        PlayerControlSlotAction.LIKE ->
            if (liked) FoliaIcons.Favorite else FoliaIcons.FavoriteBorder
        PlayerControlSlotAction.LYRICS_TIMELINE -> FoliaIcons.Subtitles
        PlayerControlSlotAction.VOLUME -> FoliaIcons.VolumeUp
        PlayerControlSlotAction.QUEUE -> FoliaIcons.QueueMusic
        PlayerControlSlotAction.SONG_WALL -> FoliaIcons.GridView
        PlayerControlSlotAction.SLEEP_TIMER -> FoliaIcons.Timer
        PlayerControlSlotAction.LOCATE -> FoliaIcons.MyLocation
    }
