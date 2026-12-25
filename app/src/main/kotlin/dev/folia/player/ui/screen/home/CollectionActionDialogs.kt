package dev.folia.player.ui.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.Track
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.playerpanel.ScratchpadSheet
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.search.PlaylistPickerDialog

/**
 * 集合页 / 墙面主题共用的「收藏到速记簿 / 收藏到歌单」弹窗宿主。
 *
 * 四个入口（网格集合页、Bravais 集合页、探索页、歌单详情）都在做同一件事：
 * 用 [ScratchpadSheet] 写便签（播放页同一份存储）、用 [PlaylistPickerDialog] 选歌单
 * （写入走同一个 [PlaylistViewModel]）。这里把这两段弹窗收成一份，新的网格集合页直接复用，
 * 不另造弹窗、不另建一套写入；Bravais 几个屏的既有内联实现保持不动（行为不变），
 * 后续可平滑迁到这一份。
 *
 * 状态由调用方持有（当前要收的歌 / 要收藏的目标）；[playerViewModel] 与 [playlistViewModel]
 * 由调用方传入同一个实例，保证与页面其他部分读的是同一份数据。
 */
@Composable
fun CollectionActionDialogs(
    /** 正在收进速记簿的曲目；null = 弹窗关着。 */
    collectTrack: Track?,
    onDismissCollect: () -> Unit,
    /** 正在收藏到歌单的条目；null = 弹窗关着。 */
    saveTarget: PlaylistAddTarget?,
    onDismissSave: () -> Unit,
    /** 速记簿横向 chips 的曲目范围（与播放页一致：整库曲目）。 */
    tracks: List<Track>,
    playerViewModel: PlayerViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
) {
    val notes by playerViewModel.scratchpadNotes.collectAsStateWithLifecycle()
    val tagState by playerViewModel.scratchpadTags.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()

    // 「收藏到速记簿」：复用播放页同一个 Sheet 与存储，不另做一套输入框。
    collectTrack?.let { track ->
        ScratchpadSheet(
            track = track,
            tracks = tracks,
            notes = notes,
            noteFlow = playerViewModel::noteFlow,
            onSave = playerViewModel::saveNote,
            onDismiss = onDismissCollect,
            tagState = tagState,
            onAddTag = playerViewModel::addTag,
            onRemoveTag = playerViewModel::removeTag,
        )
    }

    // 「收藏到歌单」：应用的歌单选择器（含新建歌单），写入走同一份 PlaylistViewModel。
    saveTarget?.let { target ->
        PlaylistPickerDialog(
            title = target.title,
            playlists = playlists,
            onAdd = { playlistId ->
                playlistViewModel.add(playlistId, target)
                onDismissSave()
            },
            onCreate = { name ->
                playlistViewModel.create(name) { id -> playlistViewModel.add(id, target) }
                onDismissSave()
            },
            onDismiss = onDismissSave,
        )
    }
}
