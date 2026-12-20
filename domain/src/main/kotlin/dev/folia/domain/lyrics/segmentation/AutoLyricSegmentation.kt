package dev.folia.domain.lyrics.segmentation

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics

/**
 * 上游 `src/utils/lyrics/autoLyricSegmentation.ts` 的移植：
 * 「自动 AI 分词」该不该对这首歌跑、跑哪些行的纯判定。
 *
 * 中文 / 日文歌词才需要 AI 分词——拉丁文按空格已经能分清词；制作人员署名行（"作词 : xxx"）
 * 要先剔除，否则一首英文歌开头的中文署名会把它误判成中文歌。
 */
object AutoLyricSegmentation {

    /** 至少这么多行中日文才算一首中日文歌（上游 `MIN_HAN_KANA_LINES`）。 */
    private const val MIN_HAN_KANA_LINES = 2

    /** 且它们至少占歌词行的这个比例，避免一行引用的日文让整首英文歌也跑 AI（上游 `MIN_HAN_KANA_SHARE`）。 */
    private const val MIN_HAN_KANA_SHARE = 0.2

    /** 汉字 / 平假名 / 片假名（上游 `HAN_OR_KANA`：`/\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}/u`）。 */
    private val HAN_OR_KANA = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]")

    /** 上游 `isColonShaped`：形如「字段名：内容」的短行。 */
    private val COLON_SHAPED = Regex("""^[^:：，。！？；…!?]{1,60}[:：]\s*\S""")

    /** 无冒号但语义明确的英文署名写法（上游 `STAFF_BY_PREFIX`）。 */
    private val STAFF_BY_PREFIX = Regex(
        """^\s*(?:produced|written|composed|arranged|mixed|mastered|recorded|performed)\s+by\s+\S""",
        RegexOption.IGNORE_CASE,
    )

    /** 上游 `STAFF_ROLE_KEYWORDS`：实际歌词文件里出现过的署名字段。 */
    private val STAFF_ROLE_KEYWORDS = listOf(
        "作词", "作曲", "词", "曲", "编曲", "制作人", "演唱", "吉他", "贝斯", "混音", "母带", "录音",
        "监制", "出品", "策划", "统筹", "设计", "宣传", "运营", "总监", "鸣谢", "工作室", "版权", "发行",
        "艺人统筹", "制作总监", "总顾问", "出品人", "总监制", "战略", "视觉", "资产管理", "总策划",
        "音乐总监", "制作统筹", "音乐版权", "创意顾问", "平面设计", "宣传物料", "黑胶设计", "项目总统筹",
        "艺人协力", "项目协力", "策略行销", "视觉统筹", "媒介", "宣传营销", "联合出品", "协办单位",
        "宣发合作伙伴", "独家短视频平台", "主题歌音乐专辑工作团队", "工作室负责人", "协作", "平面摄影师",
        "海报设计团队", "企划", "和声编写", "画师", "场景画师", "PV底图", "美工", "题字", "视频",
        "人声后期", "PV", "封面", "单曲封面", "单曲封面及标准字设计", "单曲封面摄影", "歌词字幕", "歌手", "原唱",
        // 常见补充：和声 / 弦乐 / 键盘 / 鼓 与常见版权缩写
        "和声", "弦乐", "键盘", "鼓", "制作",
        // 英文字段
        "Producer", "Composer", "Lyricist", "Arranger", "Vocal", "Guitar", "Bass",
        "Mixing", "Mastering", "Recording", "Arrangement", "Lyrics", "Music",
    )

    private val KEYWORD_GROUP = "(?:" + STAFF_ROLE_KEYWORDS.joinToString("|") { Regex.escape(it) } + ")"

    /** 双语字段既可能用空格分开，也可能直接拼接（"歌词字幕Subtitles"）。 */
    private val LATIN_ALIAS = "(?:\\s*[A-Za-z][A-Za-z0-9 .&'/-]*)?"

    /** 上游 `BUILT_IN_STAFF_PATTERN`：词表命中 + 冒号 + 冒号后有内容。 */
    private val STAFF_COLON = Regex(
        """^\s*[\[（(【]?\s*$KEYWORD_GROUP(?:\s*[/、&+,，·・和]?\s*$KEYWORD_GROUP)*$LATIN_ALIAS\s*[\]）)】]?\s*[:：]\s*\S""",
        RegexOption.IGNORE_CASE,
    )

    fun isColonShaped(text: String): Boolean = COLON_SHAPED.containsMatchIn(text.trim())

    fun isStaffLine(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return STAFF_COLON.containsMatchIn(trimmed) || STAFF_BY_PREFIX.containsMatchIn(trimmed)
    }

    /** 歌词是否是中文 / 日文（上游 `hasHanKanaLyrics`）。 */
    fun hasHanKanaLyrics(lines: List<ParsedLyricLine>): Boolean {
        val sung = lines
            .filter { it.text.isNotBlank() }
            .filter { !isStaffLine(it.text) && !isColonShaped(it.text) }
        if (sung.isEmpty()) return false
        val hanKana = sung.count { HAN_OR_KANA.containsMatchIn(it.text) }
        return hanKana >= MIN_HAN_KANA_LINES && hanKana >= sung.size * MIN_HAN_KANA_SHARE
    }

    /**
     * 此刻要自动发给 AI 的歌词行；不该跑时返回 null（上游 `pickAutoSegmentationLines`）。
     *
     * 条件：设置打开、这首歌还没有保存过分词（保存过的绝不覆盖）、本会话还没为它试过、
     * 歌词已稳定且是中文 / 日文。逐字字幕由调用方先过滤掉空文本行再传进来。
     */
    fun pickLines(
        enabled: Boolean,
        hasRecord: Boolean,
        alreadyAttempted: Boolean,
        lyrics: ParsedLyrics?,
        usesWords: Boolean = true,
    ): List<ParsedLyricLine>? {
        if (!enabled || !usesWords || hasRecord || alreadyAttempted || lyrics == null) return null
        val lines = lyrics.lines.filter { it.text.isNotBlank() }
        return if (hasHanKanaLyrics(lines)) lines else null
    }
}
