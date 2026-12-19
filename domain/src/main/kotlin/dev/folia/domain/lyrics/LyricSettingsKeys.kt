package dev.folia.domain.lyrics

/** 歌词页设置键（与 SettingsSchema 的 id 一一对应，避免 UI / 数据层各写一份字符串）。 */
object LyricSettingsKeys {
    const val AUTO_USE_BEST_LYRIC = "auto_use_best_lyric"
    const val LYRIC_MATCH_PRIORITY = "lyric_match_priority"
    const val KEEP_PROVIDER_WORD_TIMING = "keep_provider_word_timing"
    const val LOCAL_LYRICS_PRIORITY = "local_lyrics_priority"
    const val GLOBAL_TIMELINE_OFFSET_MS = "global_lyric_timeline_offset_ms"
    const val LOCAL_FORMAT_ORDER = "local_lyric_format_order"

    /** 跨平台歌词匹配的默认平台顺序。 */
    val DEFAULT_PROVIDER_ORDER = listOf("netease", "kugou", "qq", "navidrome", "feiniu", "lxmusic")
}
