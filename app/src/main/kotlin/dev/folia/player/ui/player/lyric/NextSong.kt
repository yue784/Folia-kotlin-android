package dev.folia.player.ui.player.lyric

import dev.folia.domain.lyrics.ParsedLyrics

/**
 * 下一首的预烘焙素材：歌词已经提前解析过，只缺排版。
 *
 * 雾笺与花火都要在切歌前把下一首排好（一个几十到几百毫秒的 CPU 任务），
 * 切过去时就不用先空一屏等排版。
 */
class NextSong(
    val songKey: String,
    val lyrics: ParsedLyrics,
    val title: String,
    val artist: String,
    val album: String,
    /** 歌曲时长（毫秒）：绘光的程序按它铺尾奏镜头，预编译时必须有同一份值才能命中缓存。 */
    val durationMs: Long = 0L,
)
