package dev.folia.domain.repository

import dev.folia.domain.model.Track

/** 一首歌给主题生成用的文本来源。 */
data class ThemeSongText(
    val text: String,
    val title: String,
    val isPureMusic: Boolean,
)

/**
 * 主题乐园预览读取当前歌曲歌词文本的契约（主题按歌曲生成只用封面取色，不再生成 AI 提示词）。
 * 实现负责复用本地 sidecar 歌词与在线歌词，不把歌词加载逻辑耦合进主题控制器。
 */
interface ThemeSongTextSource {
    suspend fun load(track: Track): ThemeSongText?
}

/**
 * 纯音乐提示语判定（对齐上游 `utils/lyrics/pureMusic.ts`）：整行就是「纯音乐，请欣赏」这类提示、
 * 其余行只是署名/元数据时才算；空文本与正文里碰巧出现「纯音乐」都不算。
 */
object PureMusicRule {
    private val IGNORED = Regex("[\\s\\p{P}\\p{S}]+")
    private val NOTICE = Regex(
        "^(?:[此本](?:首)?(?:歌曲|曲目|作品|乐曲|曲)?[为是]?)?(?:(?:没有|无)(?:填词|歌词)的)?[纯純]音[乐樂]敬?[请請][您你]?欣[赏賞]$",
    )

    fun isPureMusicText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        var hasNotice = false
        text.split('\n').forEach { raw ->
            val line = raw.replace(Regex("\\[[^\\]]*]"), "").replace(Regex("<[\\d:.,\\s]*>|\\(\\d+,\\d+,\\d+\\)"), "").trim()
            if (line.isEmpty()) return@forEach
            val cleaned = line.replace(IGNORED, "")
            if (NOTICE.matches(cleaned)) {
                hasNotice = true
                return@forEach
            }
            // 署名 / 元数据 / 标题行不算歌词正文。
            val companion = line.contains('：') || line.contains(':') ||
                Regex("\\s[-–—]\\s").containsMatchIn(line)
            if (!companion) return false
        }
        return hasNotice
    }
}
