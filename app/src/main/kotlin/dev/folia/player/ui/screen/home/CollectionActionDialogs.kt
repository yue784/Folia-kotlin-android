package dev.folia.player.ui.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.search.PlaylistPickerDialog

/**
 * 集合页 / 墙面主题共用的「收藏到歌单」弹窗宿主。
 *
 * 四个入口（网格集合页、Bravais 集合页、Bravais 歌单详情、Bravais 探索页）共用这一份
 * [PlaylistPickerDialog]（含新建歌单），写入走同一个 [PlaylistViewModel]。
 * 「收藏到速记簿」不再走弹窗：由各屏直接写入全局速记簿宿主 `LocalScratchpadHost`。
 */
@Composable
fun CollectionActionDialogs(
    /** 正在收藏到歌单的条目；null = 弹窗关着。 */
    saveTarget: PlaylistAddTarget?,
    onDismissSave: () -> Unit,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
) {
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()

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
