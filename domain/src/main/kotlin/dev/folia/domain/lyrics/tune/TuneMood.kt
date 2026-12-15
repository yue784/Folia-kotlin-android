package dev.folia.domain.lyrics.tune

import dev.folia.domain.lyrics.ParsedLyricLine
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** 手的位置（上游 `mood.ts` 的 `Arms`）。 */
enum class TuneArms { DOWN, WAVE, POINT, UP, MOUTH, EYES, HEAD, HOLD, CHEST, OUT, LOW }

/** 眼睛：自动（睁开/眨眼）、闭上、看手里。 */
enum class TuneEyes { AUTO, CLOSED, DOWN }

/** 像素角色的姿态（上游 `Pose`）。 */
data class TunePose(
    /** 整身离地的艺术像素数（跳）。 */
    val air: Int = 0,
    /** 踩拍时头和身体下沉 1 像素。 */
    val dip: Int = 0,
    /** 0 站立、1 蹲（站/坐/跳之间过渡）、2 坐。 */
    val low: Int = 0,
    /** 抬起的脚（走路帧编号：1 左、3 右、0 双脚落地）。 */
    val step: Int = 0,
    val arms: TuneArms = TuneArms.DOWN,
    /** 挥手时手往哪边倾。 */
    val side: Int = 0,
    /** 抬头看歌词。 */
    val up: Boolean = false,
    /** 安静段落暂停走路时，脚踩在接触帧上而不是停在半路。 */
    val halt: Boolean = false,
    val eyes: TuneEyes = TuneEyes.AUTO,
    /** 眼睛左右看 -1..1，null 表示按动作自己的视线。 */
    val gaze: Int? = null,
    val mouth: Boolean = false,
    /** 坐着时伸出的脚：-1 左、1 右、0 无。 */
    val kick: Int = 0,
    /** 左右翻转绘制（转身）。 */
    val flip: Boolean = false,
)

val TUNE_REST_POSE = TunePose()

/** 唱段提示：每行一个窗口，`hook` 表示这句的词在歌里重复出现（多半是副歌）。 */
data class TuneCue(val start: Double, val end: Double, val hook: Boolean)

/** 节拍标记（beat_this 的拍点表）。 */
data class TuneBeatMark(val t: Double, val downbeat: Boolean)

/** 心情选择的结果：姿态、拍计数（小数部分是相位）、是否暂停走路、心情种类。 */
data class TuneMoodFrame(
    val pose: TunePose,
    val beat: Double,
    val hold: Boolean,
    val kind: TuneMoodKind,
)

enum class TuneMoodKind { IDLE, NOD, STEP, JUMP, WAVE, SIT }

/** 心情输入（上游 `Hearing`）。`power` / `bass` 为 0..255。 */
data class TuneHearing(
    val now: Double,
    val dt: Double,
    val power: Double,
    val bass: Double,
    val signal: Boolean,
    val beats: List<TuneBeatMark>?,
    val heard: Double,
    val lift: Double,
    val calm: Boolean,
)

/**
 * 角色随拍与随歌词的心情（上游 `tune/mood.ts` 的 1:1 移植）。
 *
 * 节奏拍点来自 beat_this 的列表（有节拍表时），否则按低音起音估拍；响度来自播放分析器的
 * power（0..255，无信号时呼吸 0..40）。自由停点（listen/look）由心情选姿态：
 * 踩拍点头或踏步、响段重拍起跳、重复句挥手、间奏坐下、句首抬头看或指歌词。
 * 姿态保持至少 MIN_HOLD，只在拍点切换；蹲坐夹在站、坐、跳之间，不闪烁。
 */
class TuneMoodEngine {

    private var fast = 0.0
    private var mean = 0.0
    private var heardFor = 0.0
    private var bassLast = 0.0
    private var bassRise = 0.0
    private var bassSlow = 0.0
    private var quietFor = 0.0
    private var quiet = false
    private var loudFor = 0.0
    private var softFor = 0.0
    private var hype = false
    // 拍时钟：连续计数，小数部分是相位。
    private var beatIndex = -1
    private var beatAt = Double.NEGATIVE_INFINITY
    private var period = 0.5
    private var down = false
    private var onsets = ArrayList<Double>()
    private var lastNow = Double.NEGATIVE_INFINITY
    // 姿态状态。
    private var mood = TuneMoodKind.IDLE
    private var since = 0.0
    private var low = 0
    private var lowSince = 0.0
    private var jumpAt = Double.NEGATIVE_INFINITY
    private var jumpFor = 0.4
    private var holdFor = 0.0

    private fun restart() {
        down = false
        beatIndex = -1
        beatAt = Double.NEGATIVE_INFINITY
        period = 0.5
        onsets = ArrayList()
        mood = TuneMoodKind.IDLE
        since = 0.0
        holdFor = 0.0
        jumpAt = Double.NEGATIVE_INFINITY
    }

    fun reset() {
        low = 0
        lowSince = 0.0
        fast = 0.0
        mean = 0.0
        heardFor = 0.0
        bassLast = 0.0
        bassRise = 0.0
        bassSlow = 0.0
        quietFor = 0.0
        loudFor = 0.0
        softFor = 0.0
        quiet = false
        hype = false
        restart()
        lastNow = Double.NEGATIVE_INFINITY
    }

    private fun hearBeat(h: TuneHearing): Boolean {
        val beats = h.beats
        if (beats != null && beats.size > 1) {
            val i = lastBeatAtOrBefore(beats, h.heard)
            if (i < 0) return false
            val next = beats[min(i + 1, beats.size - 1)]
            period = min(1.2, max(0.25, if (next.t > beats[i].t) next.t - beats[i].t else period))
            val fresh = i != beatIndex
            beatIndex = i
            beatAt = beats[i].t
            down = beats[i].downbeat
            return fresh
        }
        // 没有节拍表时，低频能量在一帧内跳起视为起音（分析器会把铺底的渐强抹成缓坡），至少间隔 0.28 秒。
        if (bassRise > max(24.0, bassSlow * 0.25) && h.now - beatAt > 0.28 && h.power > 8) {
            if (beatAt > Double.NEGATIVE_INFINITY && h.now - beatAt < 1.5) {
                onsets = ArrayList(onsets.takeLast(7)).also { it += h.now - beatAt }
            }
            val sorted = onsets.sorted()
            if (sorted.size >= 3) period = min(1.2, max(0.3, sorted[sorted.size ushr 1]))
            beatIndex += 1
            beatAt = h.now
            down = beatIndex % 2 == 0
            return true
        }
        return false
    }

    private fun choose(h: TuneHearing, cues: List<TuneCue>, line: TuneCue?): TuneMoodKind {
        val before = lastCueAtOrBefore(cues, h.now)
        val next = if (before + 1 < cues.size) cues[before + 1] else null
        val at = if (line != null) before - 1 else before
        val previous = if (at >= 0) cues[at] else null
        val gap = cues.isNotEmpty() && line == null &&
            (next == null || next.start - h.now > BREAK) &&
            (previous == null || h.now - previous.end > 1)
        if (quiet || (gap && !hype)) return TuneMoodKind.SIT
        if (hype) return if (h.calm || h.lift <= 0.0) TuneMoodKind.STEP else TuneMoodKind.JUMP
        if (line?.hook == true) return if (h.calm) TuneMoodKind.NOD else TuneMoodKind.WAVE
        if (fast > 20.0) return if (fast > mean * 0.9) TuneMoodKind.STEP else TuneMoodKind.NOD
        return TuneMoodKind.IDLE
    }

    /** 一个场景帧。`act` 是舞台脚本此刻的动作。 */
    fun step(h: TuneHearing, cues: List<TuneCue>, act: String): TuneMoodFrame {
        val dt = max(0.0, min(0.25, h.dt))
        // 拖动进度：从现在重新数拍，不重放跳过的部分。
        if (h.now < lastNow - 0.5 || h.now > lastNow + 3) restart()
        lastNow = h.now
        val power = if (h.signal) h.power else 0.0
        val bass = if (h.signal) h.bass else 0.0
        fast = ease(fast, power, dt, 0.3)
        if (h.signal) heardFor += dt
        mean = if (h.signal) ease(mean, power, dt, min(20.0, max(0.5, heardFor))) else mean
        bassSlow = ease(bassSlow, bass, dt, 0.45)
        bassRise = if (dt > 0) bass - bassLast else 0.0
        bassLast = bass
        quietFor = if (h.signal && fast < max(6.0, mean * 0.3)) quietFor + dt else 0.0
        if (quietFor > 1.2) quiet = true
        else if (!h.signal || fast > max(10.0, mean * 0.45)) quiet = false
        loudFor = if (fast > max(60.0, mean * 1.18)) loudFor + dt else 0.0
        softFor = if (fast < mean * 1.02) softFor + dt else 0.0
        if (loudFor > 1.0) hype = true
        else if (softFor > 1.5) hype = false
        val fresh = hearBeat(h)
        // 拍自己的时钟：列表拍点走听到的时间，起音是在 now 上抓到的。
        val clock = if (h.beats != null && h.beats.size > 1) h.heard else h.now
        val phase = if (beatAt > Double.NEGATIVE_INFINITY) min(1.0, max(0.0, clock - beatAt) / period) else 0.0
        val beat = max(0, beatIndex) + phase
        val i = lastCueAtOrBefore(cues, h.now)
        val line = if (i >= 0 && h.now < cues[i].end) cues[i] else null
        val age = if (line != null) h.now - line.start else Double.POSITIVE_INFINITY
        val up = age < LOOK_UP

        since += dt
        val want = choose(h, cues, line)
        // 有拍时在拍点换姿态，且上一个姿态已待够时间；起跳要先落地。
        val onBeat = fresh || beatAt == Double.NEGATIVE_INFINITY || clock - beatAt > 1.2
        val airborne = clock - jumpAt >= 0 && clock - jumpAt < jumpFor
        if (want != mood && since >= MIN_HOLD && onBeat && !airborne) {
            mood = want
            since = 0.0
        }
        // 站、蹲、坐一步步变。
        val target = if (mood == TuneMoodKind.SIT) 2 else 0
        lowSince += dt
        if (low != target && lowSince >= CROUCH) {
            low += TuneMath.sign((target - low).toDouble())
            lowSince = 0.0
        }
        if (mood == TuneMoodKind.JUMP && fresh && (down || h.beats == null) && low == 0) {
            jumpAt = clock
            jumpFor = min(0.45, period * 0.85)
        }
        val flight = (clock - jumpAt) / jumpFor
        val height = max(1, min(5, TuneMath.jsRound(3 * h.lift)))
        val air = if (flight >= 0 && flight < 1) TuneMath.jsRound(height * 4 * flight * (1 - flight)) else 0
        // 已知重拍前的预蹲与任何落地后的回蹲。
        val nextDown = h.beats != null && mood == TuneMoodKind.JUMP && phase > 0.8
        val landing = flight >= 1 && flight < 1 + CROUCH / jumpFor
        val music = fast > 20.0 && !quiet
        // 蹲着或坐着时不下沉：否则脚会踩到地面以下。
        val dip = if (music && mood != TuneMoodKind.SIT && low == 0 && phase < 0.3) 1 else 0

        // 只有真正的安静才让走路停下，句间长间隔而音乐还在响时不算。
        if (act != "walk" || !quiet) holdFor = 0.0
        if (act !in FREE_ACTS) {
            // 拿着道具时保持姿态；吉他仍会随响段起跳，其它只点头。
            val jumping = act == "guitar" && mood == TuneMoodKind.JUMP
            if (act == "walk" && quiet) holdFor += dt
            val hold = act == "walk" && quiet && holdFor < MAX_HOLD
            return TuneMoodFrame(
                pose = TUNE_REST_POSE.copy(
                    up = up,
                    dip = if (act == "walk" || act == "type") 0 else dip,
                    air = if (jumping) air else 0,
                    halt = hold,
                ),
                beat = beat,
                hold = hold,
                kind = mood,
            )
        }
        val pointing = line != null && age < POINT &&
            (i == 0 || cues[i - 1].end < line.start - 3 || (line.hook && !cues[i - 1].hook))
        val pose = TunePose(
            air = if (mood == TuneMoodKind.JUMP) air else 0,
            dip = if (mood == TuneMoodKind.NOD || mood == TuneMoodKind.WAVE) dip else 0,
            low = if (low > 0) low else if (mood == TuneMoodKind.JUMP && (nextDown || landing)) 1 else 0,
            step = if (mood == TuneMoodKind.STEP && low == 0 && phase < 0.5) {
                if (kotlin.math.floor(beat).toInt() % 2 != 0) 1 else 3
            } else 0,
            arms = when {
                low == 2 -> TuneArms.DOWN
                pointing && mood != TuneMoodKind.JUMP -> TuneArms.POINT
                mood == TuneMoodKind.WAVE -> TuneArms.WAVE
                else -> TuneArms.DOWN
            },
            side = kotlin.math.floor(beat).toInt() % 2,
            up = up || pointing,
            halt = false,
            eyes = TuneEyes.AUTO,
            gaze = null,
            mouth = false,
            kick = 0,
            flip = false,
        )
        return TuneMoodFrame(pose = pose, beat = beat, hold = false, kind = mood)
    }

    companion object {
        private val FREE_ACTS = setOf("listen", "look")
        private const val MIN_HOLD = 1.5
        private const val CROUCH = 0.16
        private const val LOOK_UP = 1.2
        private const val POINT = 1.6
        /** 静音，或有歌词的歌里句间空档超过这个秒数，角色坐下。 */
        private const val BREAK = 4.5
        /** 走路为安静段落停下，之后即便还在安静也继续走。 */
        private const val MAX_HOLD = 12.0

        private fun ease(value: Double, target: Double, dt: Double, tau: Double): Double =
            value + (target - value) * (1 - exp(-dt / tau))

        private fun lastBeatAtOrBefore(list: List<TuneBeatMark>, time: Double): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (list[mid].t <= time) lo = mid + 1 else hi = mid
            }
            return lo - 1
        }

        private fun lastCueAtOrBefore(list: List<TuneCue>, time: Double): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (list[mid].start <= time) lo = mid + 1 else hi = mid
            }
            return lo - 1
        }

        /** 上游 `lyricCues`：标记每句是否重复（词在歌里出现两次及以上即视为 hook）。 */
        fun lyricCues(lines: List<ParsedLyricLine>): List<TuneCue> {
            fun key(line: ParsedLyricLine): String = line.text.lowercase().filter { ch ->
                !TuneChar.isSpaceCp(ch.code) && !isPunctOrSymbol(ch)
            }
            val counts = HashMap<String, Int>()
            for (line in lines) {
                val k = key(line)
                if (k.length >= 2) counts[k] = (counts[k] ?: 0) + 1
            }
            return lines
                .filter { key(it).isNotEmpty() && it.endMs > it.startMs }
                .map { line ->
                    TuneCue(
                        start = line.startMs / 1000.0,
                        end = line.endMs / 1000.0,
                        hook = (counts[key(line)] ?: 0) >= 2,
                    )
                }
                .sortedBy { it.start }
        }

        /** JS `\p{P}\p{S}` 的近似：标点与符号类别。 */
        private fun isPunctOrSymbol(ch: Char): Boolean = when (Character.getType(ch)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt(),
            Character.MATH_SYMBOL.toInt(),
            Character.CURRENCY_SYMBOL.toInt(),
            Character.MODIFIER_SYMBOL.toInt(),
            Character.OTHER_SYMBOL.toInt(),
            -> true
            else -> false
        }
    }
}
