package dev.folia.player.ui.feature.playlist

import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track

/**
 * 待加入歌单的一条内容。
 *
 * 搜索结果、集合页、歌单详情页都能「加入歌单」，来源既有本地曲目也有在线歌曲。
 * 把两者收成一个类型，选歌单的对话框与 ViewModel 就只需要一套签名，
 * 不必为本地 / 在线各写一遍「选歌单 → 写入 → 提示」。
 */
sealed interface PlaylistAddTarget {
    /** 对话框标题用的显示名。 */
    val title: String

    val subtitle: String

    data class Local(val track: Track) : PlaylistAddTarget {
        override val title: String get() = track.title
        override val subtitle: String get() = track.artist
    }

    data class Online(val song: OnlineSong) : PlaylistAddTarget {
        override val title: String get() = song.name
        override val subtitle: String get() = song.artistText.ifBlank { "未知歌手" }
    }
}
