package dev.folia.domain.lyrics.tune

import java.text.Normalizer
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min

/** 31 种小动作（上游 `pet.ts` 的 `TrickId`）。枚举顺序与上游表一致。 */
enum class TuneTrickId(val id: String) {
    STRETCH("stretch"),
    YAWN("yawn"),
    SWING_LEGS("swingLegs"),
    LOOK_AROUND("lookAround"),
    SCRATCH("scratch"),
    RUB_EYES("rubEyes"),
    DOZE("doze"),
    READ("read"),
    DRINK("drink"),
    HUM("hum"),
    BUBBLES("bubbles"),
    YOYO("yoyo"),
    JUGGLE("juggle"),
    PAPER_PLANE("paperPlane"),
    BUTTERFLY("butterfly"),
    KICK_STONE("kickStone"),
    TINKER("tinker"),
    SPIN("spin"),
    UMBRELLA("umbrella"),
    STARGAZE("stargaze"),
    SMELL_FLOWER("smellFlower"),
    PET_CAT("petCat"),
    CATCH_SNOW("catchSnow"),
    MOON_GAZE("moonGaze"),
    KITE("kite"),
    HEART_HANDS("heartHands"),
    SUNGLASSES("sunglasses"),
    BIRD_ON_HEAD("birdOnHead"),
    FIREFLIES("fireflies"),
    FISH("fish"),
    WAVE_BYE("waveBye"),
}

/** 小动作对停点的要求（上游 `Need`）。 */
enum class TuneNeed { FEET, FREE, HEAD }

data class TuneTrickDef(
    val need: TuneNeed,
    val seconds: Pair<Double, Double>,
    val cooldown: Double,
    val weight: Double,
    val calm: Boolean = false,
)

/** 31 种小动作定义（上游 `TRICKS`）。 */
val TUNE_TRICKS: Map<TuneTrickId, TuneTrickDef> = linkedMapOf(
    TuneTrickId.STRETCH to TuneTrickDef(TuneNeed.FEET, 2.4 to 3.4, 40.0, 1.0, calm = true),
    TuneTrickId.YAWN to TuneTrickDef(TuneNeed.HEAD, 2.0 to 2.8, 45.0, 1.0, calm = true),
    TuneTrickId.SWING_LEGS to TuneTrickDef(TuneNeed.FREE, 5.0 to 8.0, 50.0, 1.0, calm = true),
    TuneTrickId.LOOK_AROUND to TuneTrickDef(TuneNeed.HEAD, 3.0 to 5.0, 25.0, 1.2, calm = true),
    TuneTrickId.SCRATCH to TuneTrickDef(TuneNeed.FREE, 2.0 to 3.0, 30.0, 1.0),
    TuneTrickId.RUB_EYES to TuneTrickDef(TuneNeed.FREE, 1.8 to 2.6, 40.0, 0.8),
    TuneTrickId.DOZE to TuneTrickDef(TuneNeed.HEAD, 5.0 to 8.0, 60.0, 0.8, calm = true),
    TuneTrickId.READ to TuneTrickDef(TuneNeed.FREE, 6.0 to 9.0, 50.0, 1.0, calm = true),
    TuneTrickId.DRINK to TuneTrickDef(TuneNeed.FREE, 4.0 to 6.0, 40.0, 1.0, calm = true),
    TuneTrickId.HUM to TuneTrickDef(TuneNeed.HEAD, 4.0 to 6.0, 30.0, 1.0),
    TuneTrickId.BUBBLES to TuneTrickDef(TuneNeed.HEAD, 4.0 to 6.0, 35.0, 0.8),
    TuneTrickId.YOYO to TuneTrickDef(TuneNeed.FEET, 4.0 to 6.0, 40.0, 0.8),
    TuneTrickId.JUGGLE to TuneTrickDef(TuneNeed.FEET, 4.0 to 6.0, 40.0, 0.8),
    TuneTrickId.PAPER_PLANE to TuneTrickDef(TuneNeed.FEET, 4.5 to 5.2, 50.0, 0.8),
    TuneTrickId.BUTTERFLY to TuneTrickDef(TuneNeed.FEET, 5.0 to 7.0, 50.0, 0.8),
    TuneTrickId.KICK_STONE to TuneTrickDef(TuneNeed.FEET, 3.0 to 3.6, 35.0, 0.8),
    TuneTrickId.TINKER to TuneTrickDef(TuneNeed.FEET, 3.0 to 4.5, 40.0, 0.9),
    TuneTrickId.SPIN to TuneTrickDef(TuneNeed.FEET, 1.6 to 2.4, 30.0, 0.7),
    TuneTrickId.UMBRELLA to TuneTrickDef(TuneNeed.FREE, 5.0 to 7.0, 60.0, 0.0, calm = true),
    TuneTrickId.STARGAZE to TuneTrickDef(TuneNeed.HEAD, 4.0 to 6.0, 60.0, 0.0, calm = true),
    TuneTrickId.SMELL_FLOWER to TuneTrickDef(TuneNeed.FREE, 3.0 to 4.0, 60.0, 0.0, calm = true),
    TuneTrickId.PET_CAT to TuneTrickDef(TuneNeed.FREE, 5.0 to 7.0, 60.0, 0.0),
    TuneTrickId.CATCH_SNOW to TuneTrickDef(TuneNeed.FREE, 4.0 to 6.0, 60.0, 0.0),
    TuneTrickId.MOON_GAZE to TuneTrickDef(TuneNeed.HEAD, 4.0 to 6.0, 60.0, 0.0, calm = true),
    TuneTrickId.KITE to TuneTrickDef(TuneNeed.FEET, 6.0 to 8.0, 60.0, 0.0),
    TuneTrickId.HEART_HANDS to TuneTrickDef(TuneNeed.FREE, 2.5 to 3.5, 60.0, 0.0),
    TuneTrickId.SUNGLASSES to TuneTrickDef(TuneNeed.HEAD, 4.0 to 6.0, 60.0, 0.0, calm = true),
    TuneTrickId.BIRD_ON_HEAD to TuneTrickDef(TuneNeed.HEAD, 5.0 to 7.0, 60.0, 0.0),
    TuneTrickId.FIREFLIES to TuneTrickDef(TuneNeed.HEAD, 5.0 to 7.0, 60.0, 0.0),
    TuneTrickId.FISH to TuneTrickDef(TuneNeed.FREE, 3.5 to 4.5, 60.0, 0.0),
    TuneTrickId.WAVE_BYE to TuneTrickDef(TuneNeed.FREE, 2.5 to 3.5, 60.0, 0.0),
)

val TUNE_TRICK_IDS: List<TuneTrickId> = TUNE_TRICKS.keys.toList()

/** 角色偏好权重倍率（上游 `PREFERENCES`）。 */
val TUNE_PREFERENCES: Map<String, Map<TuneTrickId, Double>> = mapOf(
    "claude" to mapOf(TuneTrickId.READ to 3.0, TuneTrickId.SCRATCH to 3.0),
    "chatgpt" to mapOf(TuneTrickId.PAPER_PLANE to 3.0),
    "deepseek" to mapOf(TuneTrickId.BUBBLES to 3.0),
    "gemini" to mapOf(TuneTrickId.SPIN to 3.0, TuneTrickId.STARGAZE to 2.0),
    "folia" to mapOf(TuneTrickId.HUM to 3.0),
    "original" to mapOf(TuneTrickId.KICK_STONE to 3.0, TuneTrickId.YOYO to 3.0),
)

class TuneKeywordGroup(
    val trick: TuneTrickId,
    val words: List<String>,
    val except: List<String> = emptyList(),
)

/** 歌词关键词 → 小动作（上游 `KEYWORDS`，简繁中文、日文、英文、越南语、印尼语）。 */
val TUNE_KEYWORDS: List<TuneKeywordGroup> = listOf(
    TuneKeywordGroup(TuneTrickId.UMBRELLA, listOf("雨", "rain", "raining", "rainy", "mưa", "hujan")),
    TuneKeywordGroup(
        TuneTrickId.STARGAZE,
        listOf("星", "star", "stars", "starry", "ngôi sao", "những vì sao", "bầu trời sao", "bintang"),
        listOf("星期", "明星", "歌星", "球星", "影星", "火星文"),
    ),
    TuneKeywordGroup(
        TuneTrickId.SMELL_FLOWER,
        listOf("花", "flower", "flowers", "blossom", "hoa", "bunga"),
        listOf("花了", "花钱", "花錢", "花费", "花費", "花时间", "花時間", "花心", "花样", "花樣", "天花板", "花火", "烟花", "煙花", "火花", "花光"),
    ),
    TuneKeywordGroup(TuneTrickId.PET_CAT, listOf("猫", "貓", "cat", "cats", "kitty", "mèo", "kucing")),
    TuneKeywordGroup(TuneTrickId.CATCH_SNOW, listOf("雪", "snow", "snowflake", "tuyết", "salju")),
    TuneKeywordGroup(
        TuneTrickId.MOON_GAZE,
        listOf("月", "moon", "moonlight", "trăng", "rembulan", "sinar bulan", "cahaya bulan", "terang bulan", "bulan purnama"),
        listOf(
            "岁月", "歲月", "月曜", "个月", "個月", "月份", "每月", "毎月", "今月", "先月", "来月", "年月", "正月", "ヶ月", "か月", "月日",
            "一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月",
            "0月", "1月", "2月", "3月", "4月", "5月", "6月", "7月", "8月", "9月",
        ),
    ),
    TuneKeywordGroup(
        TuneTrickId.KITE,
        listOf("风", "風", "wind", "gió", "angin"),
        listOf("风格", "風格", "作风", "作風", "风险", "風險", "风光", "風光", "风景", "風景", "风度", "風度", "风俗", "風俗", "風呂", "風邪", "风邪"),
    ),
    TuneKeywordGroup(
        TuneTrickId.HEART_HANDS,
        listOf("爱", "愛", "心", "好き", "love", "heart", "yêu", "cinta"),
        listOf("小心", "中心", "点心", "點心", "心理", "核心", "重心", "伤心", "傷心", "担心", "擔心", "心碎", "死心", "关心", "關心", "心痛", "灰心"),
    ),
    TuneKeywordGroup(TuneTrickId.SUNGLASSES, listOf("太阳", "太陽", "阳光", "陽光", "sun", "sunshine", "mặt trời", "matahari")),
    TuneKeywordGroup(TuneTrickId.BIRD_ON_HEAD, listOf("鸟", "鳥", "bird", "birds", "chim", "burung")),
    TuneKeywordGroup(TuneTrickId.DOZE, listOf("梦", "夢", "ゆめ", "dream", "dreams", "dreaming", "mơ", "mimpi")),
    TuneKeywordGroup(TuneTrickId.YAWN, listOf("夜", "night", "midnight", "đêm", "malam")),
    TuneKeywordGroup(TuneTrickId.DRINK, listOf("茶", "咖啡", "コーヒー", "coffee", "tea", "trà", "cà phê", "kopi", "teh")),
    TuneKeywordGroup(
        TuneTrickId.READ,
        listOf("书", "書", "book", "books", "sách", "buku"),
        listOf("書く", "書い", "書か", "書き", "書け", "書こ", "秘书", "秘書", "书记", "書記", "书法", "書法"),
    ),
    TuneKeywordGroup(
        TuneTrickId.SPIN,
        listOf("跳舞", "舞", "踊", "dance", "dancing", "nhảy múa", "khiêu vũ", "menari", "dansa"),
        listOf("舞台", "鼓舞"),
    ),
    TuneKeywordGroup(TuneTrickId.WAVE_BYE, listOf("再见", "再見", "さよなら", "さようなら", "goodbye", "bye", "farewell", "tạm biệt", "selamat tinggal")),
    TuneKeywordGroup(
        TuneTrickId.FIREFLIES,
        listOf("光", "ひかり", "light", "glow", "ánh sáng", "cahaya"),
        listOf("时光", "時光", "目光", "光是", "光阴", "光陰", "风光", "風光", "光临", "光臨", "光头", "光頭", "曝光", "眼光", "光棍", "观光", "觀光", "光荣", "光榮"),
    ),
    TuneKeywordGroup(
        TuneTrickId.FISH,
        listOf("海", "sea", "ocean", "biển", "laut"),
        listOf("脑海", "腦海", "人海", "上海", "海报", "海報", "海誓山盟"),
    ),
)

/** 正在做的小动作（上游 `Doing`）。`clock` 是动作已运行的秒数（安静主题下半速）。 */
data class TuneDoing(
    val id: TuneTrickId,
    var age: Double,
    var clock: Double,
    var length: Double,
    val keyword: Boolean,
    val variant: Double,
) {
    fun snapshot(): TuneDoing = TuneDoing(id, age, clock, length, keyword, variant)
}

data class TunePetLine(val index: Int, val text: String)

data class TunePetInput(
    val dt: Double,
    val act: String,
    val left: Double,
    val standing: Boolean,
    val busy: Boolean,
    val calm: Boolean,
    val still: Boolean,
    val character: String,
    val line: TunePetLine?,
)

/** 动作与动作之间的进出秒数；坐下经过蹲姿（tricks.ts）。 */
const val TUNE_EDGE = 0.3

private const val FIRST_GAP = 3.0
private val GAP = 4.0 to 10.0
private val CALM_GAP = 8.0 to 16.0
private const val KEYWORD_GAP = 25.0
private const val KEYWORD_AGAIN = 90.0
private const val RECENT = 3
private val FREE_ACTS = setOf("listen", "look")

/** 空闲权重：表里的权重 × 角色偏好；仅关键词触发的动作被角色偏好时以半个常规权重出现。 */
fun tuneWeightOf(id: TuneTrickId, character: String): Double {
    val prefer = TUNE_PREFERENCES[character]?.get(id)
    val weight = if (TUNE_TRICKS.getValue(id).weight > 0) TUNE_TRICKS.getValue(id).weight else if (prefer != null) 0.5 else 0.0
    return weight * (prefer ?: 1.0)
}

fun tuneCooldownOf(id: TuneTrickId, character: String): Double =
    TUNE_TRICKS.getValue(id).cooldown / max(1.0, TUNE_PREFERENCES[character]?.get(id) ?: 1.0)

fun tuneAllows(need: TuneNeed, act: String, standing: Boolean): Boolean {
    if (act == "walk") return false
    if (need == TuneNeed.HEAD) return true
    if (act !in FREE_ACTS) return false
    return need == TuneNeed.FREE || standing
}

/** 歌词里的全部关键词，每种动作取最早出现的一个，按出现顺序返回（上游 `keywordsIn`）。 */
object TuneKeywordsMatcher {

    private val CJK = Pattern.compile("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]")
    private val BOUNDARY = "[\\p{IsLatin}\\p{N}\\p{M}]"

    private class Matcher(
        val trick: TuneTrickId,
        val word: String,
        val test: (String) -> Int,
    )

    private val MATCHERS: List<Matcher> = TUNE_KEYWORDS.flatMap { group ->
        group.words.map { word ->
            if (CJK.matcher(word).find()) {
                // 先按原长度把常用词涂成空白，再找关键词（位置不变）。
                val blanks = group.except.filter { it.contains(word) }
                Matcher(group.trick, word) { text ->
                    var left = text
                    for (common in blanks) {
                        left = left.replace(common, "\u0000".repeat(common.length))
                    }
                    left.indexOf(word)
                }
            } else {
                val pattern = Pattern.compile(
                    "(?<!$BOUNDARY)${Pattern.quote(word)}(?!$BOUNDARY)",
                    Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE,
                )
                Matcher(group.trick, word) { text ->
                    val m = pattern.matcher(text)
                    if (m.find()) m.start() else -1
                }
            }
        }
    }

    fun keywordsIn(text: String): List<Pair<TuneTrickId, String>> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        val found = LinkedHashMap<TuneTrickId, Pair<String, Int>>()
        for (matcher in MATCHERS) {
            val at = matcher.test(normalized)
            if (at < 0) continue
            val had = found[matcher.trick]
            if (had == null || at < had.second) found[matcher.trick] = matcher.word to at
        }
        return found.entries.sortedBy { it.value.second }.map { it.key to it.value.first }
    }

    fun keywordIn(text: String): Pair<TuneTrickId, String>? = keywordsIn(text).firstOrNull()
}

/** 可播种的小随机流（mulberry32，与上游 `pet.ts` 的 `random` 一致）。 */
private class TuneRandom(seed: Int) {
    private var a = seed

    fun next(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
    }
}

/**
 * 小动作调度器（上游 `tune/pet.ts` 的 1:1 移植）。
 *
 * 优先级（运行时用心情的 `busy` 与 `standing` 传入）：音乐自己的动作（跳、挥手、指）
 * > 关键词道具 > 空闲小动作 > 踩拍点头踏步。小动作只在停点剩余时间里做得完才开场，
 * 音乐接管或停点不再允许时，经短出口（EDGE）收起。
 */
class TunePet(seed: Int = 1) {

    private val baseSeed = seed
    private var rand = TuneRandom(seed)
    private var clock = 0.0
    private var doing: TuneDoing? = null
    private var wait = FIRST_GAP
    private val endedAt = HashMap<TuneTrickId, Double>()
    private val keywordAt = HashMap<TuneTrickId, Double>()
    private var lastKeyword = Double.NEGATIVE_INFINITY
    private var recent = ArrayList<TuneTrickId>()
    private var lineSeen = -1
    private var pending: Pending? = null
    private var forced: TuneTrickId? = null

    private class Pending(val tricks: List<TuneTrickId>, val line: Int)

    fun reset(nextSeed: Int = baseSeed) {
        rand = TuneRandom(nextSeed)
        clock = 0.0
        doing = null
        wait = FIRST_GAP
        endedAt.clear()
        keywordAt.clear()
        lastKeyword = Double.NEGATIVE_INFINITY
        recent = ArrayList()
        lineSeen = -1
        pending = null
        forced = null
    }

    private fun between(range: Pair<Double, Double>, calm: Boolean): Double =
        (range.first + (range.second - range.first) * rand.next()) * (if (calm) 1.5 else 1.0)

    private fun fits(id: TuneTrickId, input: TunePetInput, keyword: Boolean): Boolean {
        val def = TUNE_TRICKS.getValue(id)
        if (input.calm && !def.calm) return false
        if (!tuneAllows(def.need, input.act, input.standing)) return false
        if (!keyword && clock - (endedAt[id] ?: Double.NEGATIVE_INFINITY) < tuneCooldownOf(id, input.character)) return false
        return input.left > def.seconds.first * (if (input.calm) 1.5 else 1.0) + TUNE_EDGE
    }

    private fun start(id: TuneTrickId, input: TunePetInput, keyword: Boolean): TuneDoing {
        val length = min(between(TUNE_TRICKS.getValue(id).seconds, input.calm), input.left - TUNE_EDGE)
        recent = ArrayList(recent.filter { it != id }).also { it += id }
        while (recent.size > RECENT) recent.removeAt(0)
        return TuneDoing(id = id, age = 0.0, clock = 0.0, length = length, keyword = keyword, variant = rand.next())
    }

    private fun finish(calm: Boolean) {
        val current = doing ?: return
        endedAt[current.id] = clock
        doing = null
        wait = between(if (calm) CALM_GAP else GAP, false)
    }

    private fun pickIdle(input: TunePetInput): TuneTrickId? {
        val usable = TUNE_TRICK_IDS.filter { fits(it, input, false) && tuneWeightOf(it, input.character) > 0 }
        // 不复用最近三个，除非那会让候选为空（安静的飞行场景只有三个）：此时只排除最近一个。
        val fresh = usable.filter { it !in recent }
        val pool = if (fresh.isNotEmpty()) fresh else usable.filter { it != recent.lastOrNull() }
        val candidates = pool.map { it to tuneWeightOf(it, input.character) }
        val total = candidates.sumOf { it.second }
        if (total <= 0) return null
        var roll = rand.next() * total
        for ((id, weight) in candidates) {
            roll -= weight
            if (roll <= 0) return id
        }
        return candidates.lastOrNull()?.first
    }

    /** 一个场景帧；返回这一帧仍在进行的小动作，没有则 null。 */
    fun step(input: TunePetInput): TuneDoing? {
        if (input.still) {
            // 立刻收走，冷却从这里开始计。
            doing?.let { endedAt[it.id] = clock }
            doing = null
            return null
        }
        val dt = max(0.0, min(0.25, input.dt))
        clock += dt
        // 新的一句：只查一次关键词，取本句中冷却已过、最早的一个；它在本句里等停点或音乐放行。
        val line = input.line
        if (line != null && line.index != lineSeen) {
            lineSeen = line.index
            val tricks = if (clock - lastKeyword < KEYWORD_GAP) emptyList() else {
                TuneKeywordsMatcher.keywordsIn(line.text)
                    .map { it.first }
                    .filter { clock - (keywordAt[it] ?: Double.NEGATIVE_INFINITY) >= KEYWORD_AGAIN }
            }
            pending = if (tricks.isNotEmpty()) Pending(tricks, line.index) else null
        }
        if (pending != null && line?.index != pending!!.line) pending = null

        doing?.let { current ->
            current.age += dt
            current.clock += dt * (if (input.calm) 0.5 else 1.0)
            // 音乐接管，或停点不再允许：走短出口，不硬切。
            val ending = input.busy || !tuneAllows(TUNE_TRICKS.getValue(current.id).need, input.act, input.standing) ||
                (input.calm && !TUNE_TRICKS.getValue(current.id).calm)
            if (ending) putAway()
            if (current.age >= current.length) finish(input.calm)
        }
        if (input.busy) return doing?.snapshot()
        val forcedNow = forced
        if (forcedNow != null && doing == null && tuneAllows(TUNE_TRICKS.getValue(forcedNow).need, input.act, input.standing)) {
            doing = start(forcedNow, input.copy(left = max(input.left, 10.0)), false)
            forced = null
        }
        val ready = if (pending != null && (doing == null || doing!!.keyword.not())) {
            pending!!.tricks.firstOrNull { fits(it, input, true) }
        } else null
        if (ready != null) {
            // 关键词道具优先于空闲小动作：先把空闲的收起。
            putAway()
            if (doing == null) {
                doing = start(ready, input, true)
                keywordAt[ready] = clock
                lastKeyword = clock
                pending = null
            }
        }
        if (doing == null) {
            wait -= dt
            if (wait <= 0) {
                val id = pickIdle(input)
                if (id != null) doing = start(id, input, false) else wait = 1.0
            }
        }
        return doing?.snapshot()
    }

    /** 把正在做的事经短出口收起（若还没在出口里）。 */
    private fun putAway() {
        val current = doing ?: return
        if (current.length - current.age > TUNE_EDGE) current.length = current.age + TUNE_EDGE
    }

    /** 拖动进度：收起当前动作，并重新检查播放头下这一句的关键词。 */
    fun seek() {
        putAway()
        lineSeen = -1
        pending = null
    }

    /** 开发钩子：收起当前动作，下一处允许的停点直接做这个。 */
    fun force(id: TuneTrickId) {
        putAway()
        forced = id
    }
}

/** 按字符串种子创建小动作调度器（上游 `hashVisualizerSeed(`${seed}:pet`)`）。 */
fun createTunePet(seed: String): TunePet =
    TunePet(TuneMath.hashVisualizerSeedBits("$seed:pet"))
