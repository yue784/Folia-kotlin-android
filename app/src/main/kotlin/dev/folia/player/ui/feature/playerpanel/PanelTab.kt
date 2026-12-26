package dev.folia.player.ui.feature.playerpanel

import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 播放页面板页签全集（对齐 major `UnifiedPanel.tsx` 的装配表）。
 *
 * 顺序与出现条件在 [visible] 里表达：
 * 1. `COVER`：封面页签（整页就是 SongHeader，`narrow` 只影响矮而宽时的摊宽上限）；
 * 2. 来源页签二选一，紧跟在封面之后：
 *    - `LYRICS`：当前曲目来自本机媒体库时出现（对齐 major 歌词页签 `FileText` + "歌词"）；
 *    - `NAVI`：Navidrome 已登录且当前曲不是本地曲时出现；
 * 3. `CONTROLS`（`SlidersHorizontal`，"控制"）；
 * 4. `QUEUE`（`ListMusic`，"播放列表"）；
 * 5. `ACCOUNT`（`AudioLines`，"音质"）。
 */
enum class PanelTab(
    val label: String,
    val icon: ImageVector,
    /** 内容少的页签：矮而宽时摊宽上限 392 而非 560。 */
    val narrow: Boolean = false,
) {
    COVER("封面", FoliaIcons.Disc, narrow = true),
    LYRICS("歌词", FoliaIcons.FileText, narrow = true),
    NAVI("Navidrome", FoliaIcons.Cloud, narrow = true),
    CONTROLS("控制", FoliaIcons.Tune),
    QUEUE("播放列表", FoliaIcons.QueueMusic),
    ACCOUNT("音质", FoliaIcons.AudioLines, narrow = true),
    ;

    companion object {
        fun fromId(id: String?): PanelTab =
            entries.firstOrNull { it.name == id } ?: COVER

        /**
         * 这一屏该有哪些页签、按什么顺序——major `UnifiedPanel.tsx` 的装配表。
         *
         * [navidromeSignedIn] 决定 `NAVI`；[localTrack] 决定 `LYRICS`。
         */
        fun visible(navidromeSignedIn: Boolean, localTrack: Boolean): List<PanelTab> = buildList {
            add(COVER)
            when {
                localTrack -> add(LYRICS)
                navidromeSignedIn -> add(NAVI)
            }
            add(CONTROLS)
            add(QUEUE)
            add(ACCOUNT)
        }
    }
}
