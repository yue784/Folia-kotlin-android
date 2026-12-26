package dev.folia.player.ui.player

import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.player.ui.icons.FoliaIcons

/** 胶囊两个槽位中的哪一个（契约 20 号 §4.1）。 */
enum class PlayerControlSlotSide { PRIMARY, SECONDARY }

/**
 * 一个槽位当前解析成的按钮：图标、是否高亮、是否可用、点下去做什么。
 * 由 [PlayerScreen] / [dev.folia.player.ui.screen.home.HomePlayerBar] 组装（只有那里拿得到播放状态与面板回调），
 * 胶囊与快捷操作栏只负责画。
 */
data class ControlSlotUi(
    val action: PlayerControlSlotAction,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val filled: Boolean = false,
    val onClick: () -> Unit = {},
)

/** 动作 → 图标（循环随模式换三态图标，喜爱按状态换实心）。对齐上游 `playerControlSlotActions.ts`。 */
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
        PlayerControlSlotAction.SONG_WALL -> FoliaIcons.PanelsTopLeft
        PlayerControlSlotAction.SLEEP_TIMER -> FoliaIcons.Timer
        PlayerControlSlotAction.LOCATE -> FoliaIcons.Crosshair
        PlayerControlSlotAction.MARK_MOMENT -> FoliaIcons.BookmarkAdd
        PlayerControlSlotAction.ADD_TO_PLAYLIST -> FoliaIcons.Star
        PlayerControlSlotAction.SUBTITLES -> FoliaIcons.Subtitles
        PlayerControlSlotAction.LYRIC_STYLE -> FoliaIcons.GridView
    }

/** 槽位 / 快捷栏按钮的提示文案（循环按钮随当前模式，对齐上游 labelKey 随 loopMode 变）。 */
fun controlSlotLabel(action: PlayerControlSlotAction, repeatMode: RepeatMode): String =
    if (action == PlayerControlSlotAction.LOOP) {
        when (repeatMode) {
            RepeatMode.OFF -> "循环：关"
            RepeatMode.ALL -> "循环：列表"
            RepeatMode.ONE -> "循环：单曲"
        }
    } else {
        action.label
    }
