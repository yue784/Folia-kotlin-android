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
 * - `NAVI`：Navidrome 已登录时出现（对应 sonnet 的 `navi`）；
 * - `ONLINE_LYRICS` / `AI_DIRECTOR`：能力未接入（歌词层按范围后置、无 AI 服务），
 *   恒不出现——枚举保留只为与真源的 8 页签集合一一对应，将来接上时改 [visible] 一行即可。
 *
 * **调音不是页签**：sonnet 的调音台是 controls 页里弹出的 Sheet（`AudioEqualizerDialog`），
 * 所以这里没有 CONSOLE / EQUALIZER 两页；入口在控制页的「音频效果」格与面板标题栏。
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
    ONLINE_LYRICS("歌词", FoliaIcons.Subtitles, narrow = true),
    AI_DIRECTOR("AI 导演", FoliaIcons.AutoAwesome, narrow = true),
    ;

    companion object {
        fun fromId(id: String?): PanelTab =
            entries.firstOrNull { it.name == id } ?: COVER

        /**
         * 这一屏该有哪些页签、按什么顺序——sonnet `UnifiedPanel.tsx:280-308` 的装配表。
         *
         * [navidromeSignedIn] 决定 `navi`；[localTrack] 决定 `local`；
         * 歌词与 AI 导演两项能力不在本端，恒不出现。
         */
        fun visible(navidromeSignedIn: Boolean, localTrack: Boolean): List<PanelTab> = buildList {
            add(COVER)
            if (localTrack) add(LOCAL)
            if (navidromeSignedIn) add(NAVI)
            // 歌词页签承载莫奈的视觉参数（字体 / 字号 / 副字幕 / 背景 / 频谱条）。
            add(ONLINE_LYRICS)
            add(CONTROLS)
            add(QUEUE)
            add(ACCOUNT)
        }
    }
}
