package dev.folia.player.ui.feature.playerpanel

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 播放页面板页签全集（契约 06 §2.1，与 sonnet `UnifiedPanel.tsx:42-43` 同集合）。
 *
 * **装配顺序与出现条件**也在这一层表达（[visible]）：sonnet 的 `local` / `navi` /
 * `onlineLyrics` / `aiDirector` 都是条件页签，不是常驻页签。kt 里：
 * - `LOCAL`：当前曲目来自本机媒体库时出现；
 * - `NAVI`：Navidrome 已登录时出现（对应 sonnet 的 `navi`）。
*
 * 歌词与外观的完整设置（样式 / 背景 / 排版 / 动感）不在页签里，改由控制页两个步进
 * 选择层的「更多设置」打开 [LyricSettingsSheet]（二级页签 + 三级分组）。
 *
 * **调音不是页签**：sonnet 的调音台是 controls 页里弹出的 Sheet（`AudioEqualizerDialog`），
 * 所以这里没有 CONSOLE / EQUALIZER 两页；入口在控制页的「音频效果器」格与面板标题栏。
 */
enum class PanelTab(
    val label: String,
    val icon: ImageVector,
    /** 内容少的页签：矮而宽时摊宽上限 392 而非 560。 */
    val narrow: Boolean = false,
) {
    COVER("封面", FoliaIcons.Album, narrow = true),
    LOCAL("文件夹", FoliaIcons.Folder, narrow = true),
    NAVI("在线", FoliaIcons.Cloud, narrow = true),
    CONTROLS("控制", FoliaIcons.Tune),
    QUEUE("播放列表", FoliaIcons.QueueMusic),
    ACCOUNT("账户", FoliaIcons.VolumeUp, narrow = true),
    ;

    companion object {
        fun fromId(id: String?): PanelTab =
            entries.firstOrNull { it.name == id } ?: COVER

        /**
         * 这一屏该有哪些页签、按什么顺序——sonnet `UnifiedPanel.tsx:280-308` 的装配表。
         *
         * [navidromeSignedIn] 决定 `navi`；[localTrack] 决定 `local`。
         */
        fun visible(navidromeSignedIn: Boolean, localTrack: Boolean): List<PanelTab> = buildList {
            add(COVER)
            // sonnet `UnifiedPanel.tsx:264-270`：来源页签三选一插入在封面之后（本地 → 在线 → 歌词）。
            when {
                localTrack -> add(LOCAL)
                navidromeSignedIn -> add(NAVI)
            }
            add(CONTROLS)
            add(QUEUE)
            add(ACCOUNT)
        }
    }
}
