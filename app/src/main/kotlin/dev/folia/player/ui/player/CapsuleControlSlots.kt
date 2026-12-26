package dev.folia.player.ui.player

import androidx.compose.ui.geometry.Rect
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track

/**
 * 胶囊在窗口里的最新矩形。
 *
 * 用非 Compose 状态承接布局回调：胶囊展开 / 收起 / 拖动时边界每帧都在变，直接写 State 会让整页跟着
 * 每帧重组；只有打开槽位浮层时才读取这个最新值来做锚定。
 */
class CapsuleBoundsHolder {
    var bounds: Rect = Rect.Zero
}

/**
 * 两个槽位与快捷栏共用的宿主回调。
 *
 * 胶囊、快捷栏只负责画；每个动作此刻能不能点、点了做什么，全由调用方（播放页 / 非播放页）在这里给出。
 * 这样播放页与首页 / 墙面 / 集合页用的是**同一套**动作解析（对齐上游 `playerControlSlotActions.ts`
 * 的 `PlayerControlSlotContext`）。
 */
data class CapsuleSlotActions(
    val onToggleLoop: () -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
    val onShuffle: () -> Unit,
    val canShuffle: Boolean = true,
    val onLike: (Track) -> Unit,
    val canLike: (Track?) -> Boolean,
    val onOpenVolume: () -> Unit,
    val onOpenQueue: () -> Unit,
    val onOpenSongWall: () -> Unit,
    val songWallEnabled: Boolean = true,
    val onOpenSleepTimer: () -> Unit,
    val onLocate: () -> Unit = {},
    val locateEnabled: Boolean = false,
    val onToggleTimeline: () -> Unit = {},
    val hasLyrics: Boolean = false,
    val onMarkMoment: () -> Unit = {},
    val canMarkMoment: Boolean = false,
    val onAddToPlaylist: () -> Unit,
    val onOpenSubtitles: () -> Unit,
    val onOpenLyricStyle: () -> Unit,
)

/** 当前解析出的主槽、副槽与快捷栏（浮岛）按钮。 */
data class CapsuleSlots(
    val primary: ControlSlotUi,
    val secondary: ControlSlotUi,
    val quickActions: List<ControlSlotUi>,
)

/** 把一个槽位动作解析成按钮描述（对齐上游 `resolvePlayerControlSlot`）。 */
fun resolveCapsuleSlot(
    action: PlayerControlSlotAction,
    snapshot: PlaybackSnapshot,
    liked: Boolean,
    actions: CapsuleSlotActions,
): ControlSlotUi {
    val track = snapshot.currentTrack
    return when (action) {
        PlayerControlSlotAction.LOOP -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            active = snapshot.repeatMode != RepeatMode.OFF,
            enabled = true,
            onClick = actions.onToggleLoop,
        )
        PlayerControlSlotAction.PREV -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = snapshot.hasPrevious,
            onClick = actions.onPrevious,
        )
        PlayerControlSlotAction.NEXT -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = snapshot.hasNext,
            onClick = actions.onNext,
        )
        PlayerControlSlotAction.SHUFFLE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = actions.canShuffle,
            onClick = actions.onShuffle,
        )
        PlayerControlSlotAction.LIKE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = liked),
            active = liked,
            enabled = actions.canLike(track),
            filled = liked,
            onClick = { if (track != null) actions.onLike(track) },
        )
        PlayerControlSlotAction.LYRICS_TIMELINE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = actions.hasLyrics,
            onClick = actions.onToggleTimeline,
        )
        PlayerControlSlotAction.VOLUME -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onOpenVolume,
        )
        PlayerControlSlotAction.QUEUE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onOpenQueue,
        )
        PlayerControlSlotAction.SONG_WALL -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = actions.songWallEnabled,
            onClick = actions.onOpenSongWall,
        )
        PlayerControlSlotAction.SLEEP_TIMER -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onOpenSleepTimer,
        )
        PlayerControlSlotAction.LOCATE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = actions.locateEnabled,
            onClick = actions.onLocate,
        )
        PlayerControlSlotAction.MARK_MOMENT -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = actions.canMarkMoment,
            onClick = actions.onMarkMoment,
        )
        PlayerControlSlotAction.ADD_TO_PLAYLIST -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onAddToPlaylist,
        )
        PlayerControlSlotAction.SUBTITLES -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onOpenSubtitles,
        )
        PlayerControlSlotAction.LYRIC_STYLE -> ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = false),
            enabled = true,
            onClick = actions.onOpenLyricStyle,
        )
    }
}

/**
 * 一次算齐主槽 / 副槽 / 快捷栏（浮岛）：
 * - 主副槽持久化在 `player_control_slot_primary/secondary`；
 * - 浮岛名单在 `player_capsule_island`，默认取上游 `DEFAULT_ISLAND`，触屏去掉音量、去槽位占用、不可用不占位、限 8 条。
 */
fun buildCapsuleSlots(
    snapshot: PlaybackSnapshot,
    favoriteIds: Set<String>,
    settings: Map<String, String>,
    actions: CapsuleSlotActions,
    touch: Boolean = true,
): CapsuleSlots {
    val primaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_PRIMARY],
        PlayerControlSlotAction.DEFAULT_PRIMARY,
    )
    val secondaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_SECONDARY],
        PlayerControlSlotAction.DEFAULT_SECONDARY,
    )
    val liked = snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true
    fun ui(action: PlayerControlSlotAction): ControlSlotUi =
        resolveCapsuleSlot(action, snapshot, liked, actions)
    val island = PlayerControlSlotAction.normalizeIsland(
        settings[PlayerControlSlotAction.KEY_ISLAND],
        primaryAction,
        secondaryAction,
    )
    val quick = PlayerControlSlotAction.resolveIsland(
        island = island,
        slots = listOf(primaryAction, secondaryAction),
        touch = touch,
        limit = PlayerControlSlotAction.CAPSULE_ISLAND_MAX,
        isAvailable = { ui(it).enabled },
    ).map(::ui)
    return CapsuleSlots(
        primary = ui(primaryAction),
        secondary = ui(secondaryAction),
        quickActions = quick,
    )
}

/** 槽位换位：选到另一侧正在用的动作 = 互换（对齐上游 `usePlayerControlSlotCustomization`）。 */
fun swapOrAssignSlot(
    side: PlayerControlSlotSide,
    action: PlayerControlSlotAction,
    primary: PlayerControlSlotAction,
    secondary: PlayerControlSlotAction,
    onSet: (key: String, value: String) -> Unit,
) {
    val current = if (side == PlayerControlSlotSide.PRIMARY) primary else secondary
    if (action == current) return
    if (side == PlayerControlSlotSide.PRIMARY) {
        if (action == secondary) onSet(PlayerControlSlotAction.KEY_SECONDARY, primary.key)
        onSet(PlayerControlSlotAction.KEY_PRIMARY, action.key)
    } else {
        if (action == primary) onSet(PlayerControlSlotAction.KEY_PRIMARY, secondary.key)
        onSet(PlayerControlSlotAction.KEY_SECONDARY, action.key)
    }
}
