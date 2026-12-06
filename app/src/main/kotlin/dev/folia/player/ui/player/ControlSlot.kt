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
            if (repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
        PlayerControlSlotAction.PREV -> Icons.Filled.SkipPrevious
        PlayerControlSlotAction.NEXT -> Icons.Filled.SkipNext
        PlayerControlSlotAction.SHUFFLE -> Icons.Filled.Shuffle
        PlayerControlSlotAction.LIKE ->
            if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder
        PlayerControlSlotAction.LYRICS_TIMELINE -> Icons.Filled.Subtitles
        PlayerControlSlotAction.VOLUME -> Icons.AutoMirrored.Filled.VolumeUp
        PlayerControlSlotAction.QUEUE -> Icons.AutoMirrored.Filled.QueueMusic
        PlayerControlSlotAction.SONG_WALL -> Icons.Filled.GridView
        PlayerControlSlotAction.SLEEP_TIMER -> Icons.Filled.Timer
        PlayerControlSlotAction.LOCATE -> Icons.Filled.MyLocation
    }
