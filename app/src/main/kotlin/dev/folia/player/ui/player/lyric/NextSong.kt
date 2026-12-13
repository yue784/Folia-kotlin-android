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
)
