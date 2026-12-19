package dev.folia.data.lyrics

/**
 * 歌词文本的共用规则（上游 `utils/lyrics/pureMusic.ts` 的 Kotlin 移植）。
 *
 * 各平台（网易云、酷狗、本地文件等）判断「纯音乐提示语」走同一套：
 * 整行必须是纯音乐提示，且其余行只能是署名/元数据/标题/占位行；正文里恰好出现「纯音乐」
 * 三个字不算纯音乐，空文本也不算。
 */
object LyricTextRules {

    private val LRC_TAG_PATTERN = Regex("\\[[^\\]]*]")
    private val WORD_TIMING_TAG_PATTERN = Regex("<[\\d:.,\\s]*>|\\(\\d+,\\d+,\\d+\\)")
    // Android 的 java.util.regex 由 ICU 实现：未转义的 `}` 会被当量词语法错误（U_REGEX_RULE_SYNTAX），
    // 静态初始化直接抛 ExceptionInInitializerError，整个类的所有规则在真机上全部不可用。两端都要转义。
    private val JSON_LINE_PATTERN = Regex("^\\s*\\{.*\\}\\s*$")
    private val NOTICE_IGNORED_CHARS_PATTERN = Regex("[\\s\\p{P}\\p{S}]+")

    private const val NOTICE_PREFIX =
        "(?:[此本](?:首)?(?:歌曲|曲目|作品|乐曲|曲)?[为是]?)?(?:(?:没有|无)(?:填词|歌词)的)?"
    private const val PURE_MUSIC_NOTICE_LINE_TEXT =
        "^${NOTICE_PREFIX}[纯純]音[乐樂]敬?[请請][您你]?欣[赏賞]$"
    private val PURE_MUSIC_NOTICE_LINE = Regex(PURE_MUSIC_NOTICE_LINE_TEXT)
    private val HEADER_LINE_PATTERN = Regex("\\s[-–—]\\s")

    private val STAFF_ROLE_KEYWORDS = listOf(
        "作词", "作曲", "词", "曲", "编曲", "制作人", "演唱", "吉他", "贝斯", "混音", "母带", "录音",
        "监制", "出品", "策划", "统筹", "设计", "宣传", "运营", "总监", "鸣谢", "工作室", "版权", "发行",
        "艺人统筹", "制作总监", "总顾问", "出品人", "总监制", "战略", "视觉", "资产管理", "总策划",
        "音乐总监", "制作统筹", "音乐版权", "创意顾问", "平面设计", "宣传物料", "黑胶设计", "项目总统筹",
        "艺人协力", "项目协力", "策略行销", "视觉统筹", "媒介", "宣传营销", "联合出品", "协办单位",
        "宣发合作伙伴", "独家短视频平台", "主题歌音乐专辑工作团队", "工作室负责人", "协作", "平面摄影师",
        "海报设计团队", "企划", "和声编写", "画师", "场景画师", "PV底图", "美工", "题字", "视频",
        "人声后期", "PV", "封面", "单曲封面", "单曲封面及标准字设计", "单曲封面摄影", "歌词字幕", "歌手", "原唱",
        "和声", "弦乐", "键盘", "鼓", "制作",
        "Producer", "Composer", "Lyricist", "Arranger", "Vocal", "Guitar", "Bass",
        "Mixing", "Mastering", "Recording", "Arrangement", "Lyrics", "Music",
    )

    private val KEYWORD_GROUP = "(?:" + STAFF_ROLE_KEYWORDS.joinToString("|") { Regex.escape(it) } + ")"
    private const val LATIN_ALIAS = "(?:\\s*[A-Za-z][A-Za-z0-9 .&'/-]*)?"
    private val BUILT_IN_STAFF_PATTERN =
        "^\\s*[\\[（(【]?\\s*$KEYWORD_GROUP(?:\\s*[/、&+,，·・和]?\\s*$KEYWORD_GROUP)*$LATIN_ALIAS\\s*[\\]）)】]?\\s*[:：]\\s*\\S"
    private val BUILT_IN_STAFF_REGEX = Regex(BUILT_IN_STAFF_PATTERN)
    private val STAFF_BY_PREFIX =
        Regex("^\\s*(?:produced|written|composed|arranged|mixed|mastered|recorded|performed)\\s+by\\s+\\S", RegexOption.IGNORE_CASE)
    private val SPACED_STAFF_REGEX =
        Regex("^\\s*$KEYWORD_GROUP(?:\\s*[/、&+,，·・和]\\s*$KEYWORD_GROUP)*\\s+\\S")
    private val COLON_SHAPED_REGEX = Regex("^[^:：，。！？；…!?]{1,60}[:：]\\s*\\S")
    private val FILLER_REGEX = Regex("^[^\\p{L}\\p{N}]+$")

    fun isPureMusicLyricText(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        var hasNotice = false
        for (line in cleanLines(text)) {
            if (isNoticeLine(line)) {
                hasNotice = true
                continue
            }
            if (!isNoticeCompanionLine(line)) return false
        }
        return hasNotice
    }

    fun isPureMusicLyricLines(lines: List<String>): Boolean = isPureMusicLyricText(lines.joinToString("\n"))

    private fun cleanLines(text: String): List<String> =
        text.replace("\uFEFF", "")
            .split(Regex("\\r?\\n"))
            .map { line ->
                line.replace(LRC_TAG_PATTERN, "")
                    .replace(WORD_TIMING_TAG_PATTERN, "")
                    .trim()
            }
            .filter { it.isNotEmpty() && !JSON_LINE_PATTERN.matches(it) }

    private fun isNoticeLine(line: String): Boolean =
        PURE_MUSIC_NOTICE_LINE.matches(line.replace(NOTICE_IGNORED_CHARS_PATTERN, ""))

    private fun isNoticeCompanionLine(line: String): Boolean {
        if (BUILT_IN_STAFF_REGEX.containsMatchIn(line) || STAFF_BY_PREFIX.containsMatchIn(line)) return true
        if (COLON_SHAPED_REGEX.containsMatchIn(line)) return true
        if (SPACED_STAFF_REGEX.containsMatchIn(line)) return true
        if (line.length <= 8 && FILLER_REGEX.matches(line)) return true
        return HEADER_LINE_PATTERN.containsMatchIn(line)
    }
}
