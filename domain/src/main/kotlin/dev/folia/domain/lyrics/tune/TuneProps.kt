package dev.folia.domain.lyrics.tune

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 小动作手持或带到画面上的东西（上游 `props.ts` 的 1:1 移植）：书、杯子、溜溜球、伞、脚边的猫。
// 都按角色关节（Body）摆放，所以任何角色都合适。颜色是道具固定色；浅纸面上的 1px 描边（actor.ts）保证可读。
private val COLORS: Map<Char, Int> = mapOf(
    'k' to tuneHex("#2b2b33"),
    'w' to tuneHex("#fff9f5"),
    'b' to tuneHex("#8a5a3a"),
    'c' to tuneHex("#f2ebe0"),
    'r' to tuneHex("#e0605a"),
    'y' to tuneHex("#f6c945"),
    'g' to tuneHex("#5fae5a"),
    'p' to tuneHex("#f29bc0"),
    'u' to tuneHex("#5b8fd6"),
    'o' to tuneHex("#e8964a"),
    's' to tuneHex("#9a9a9a"),
    'l' to tuneHex("#d8ecff"),
)

private val BOOK = listOf("bbbbb.bbbbb", "bcccckccccb", "bckkcbckkcb", "bcccckccccb", "bbbbbbbbbbb")
private val PAGE = listOf("....c", "...cc", "..ccc")
private val CUP = listOf("ccc.", "cccc", "ccc.")
private val PLANE = listOf("w....", "www..", "wwwww")
private val STONE = listOf("ss", "ss")
private val SPROUT = listOf(
    listOf("g...g", ".g.g.", "..g..", "..g.."),
    listOf(".g..g", "..gg.", "..g..", "..g.."),
)
private val UMBRELLA = listOf(
    ".......rrrrrrr.......",
    "....rrrrrrrrrrrrr....",
    ".rrrrrrrrrrrrrrrrrrr.",
    "rrrrrrrrrrrrrrrrrrrrr",
    "k....k....k....k....k",
)
private val FLOWER = listOf(".p.", "pyp", ".p.", ".g.", ".g.")
private val CAT = listOf(
    listOf(".o...o....", ".ooooo...o", ".okook..o.", ".ooooooo..", "..oooooo..", "..o.o.o.o."),
    listOf(".o...o....", ".ooooo....", ".okook...o", ".oooooooo.", "..oooooo..", "..o.o.o.o."),
)
private val SHADES = listOf("kkkkkkkkkkk", ".kkk...kkk.")
private val BIRD = listOf(
    listOf("..uu..", ".uuku.", "uuuuuy", "..y.y."),
    listOf("......", "..uu..", ".uukuy", "uuuuu."),
)
private val FISH = listOf(
    listOf("..u....u", ".uuuu.uu", "ukuuuuu.", ".uuuu.uu"),
    listOf("..u.....", ".uuuu..u", "ukuuuuuu", ".uuuu..u"),
)

/** 摆弄动作（tinker）的对象，按角色站的位置决定：场景里的东西，或者它带来的小苗。 */
enum class TuneTinkerTarget { DECK, LAMP, CABIN, SPROUT }

object TunePropPainter {

    fun tinkerTarget(s: TuneStage): TuneTinkerTarget {
        fun near(spot: Double) = abs(s.spot - spot) < 0.01
        if (s.scene == 2 && near(0.53)) return TuneTinkerTarget.DECK
        if (s.scene == 1 && near(0.52)) return TuneTinkerTarget.LAMP
        if (s.scene == 3 && near(0.7)) return TuneTinkerTarget.CABIN
        return TuneTinkerTarget.SPROUT
    }

    fun paintProps(canvas: TuneCanvas, s: TuneStage, body: TuneBody) {
        val d = s.trick ?: return
        // 道具随动作的进出出现和消失，只在中间时段被拿着。
        val on = d.age >= TUNE_EDGE && d.length - d.age >= TUNE_EDGE
        val c = d.clock
        val hx = body.hand.first
        val hy = body.hand.second
        val mx = body.held.first
        val my = body.held.second
        fun stamp(x: Int, y: Int, rows: List<String>) {
            for (i in rows.indices) {
                val row = rows[i]
                for (j in row.indices) {
                    val color = COLORS[row[j]] ?: continue
                    canvas.fillRect(x + j, y + i, 1, 1, color)
                }
            }
        }
        fun dot(x: Int, y: Int, color: Int, w: Int = 1, h: Int = 1) = canvas.fillRect(x, y, w, h, color)
        when (d.id) {
            TuneTrickId.READ, TuneTrickId.DOZE -> {
                if (!on || s.pose.arms != TuneArms.HOLD) return
                // 坐着放在膝上时高于地面。
                stamp(mx - 5, min(my - 1, body.ground - BOOK.size - 1), BOOK)
                if (d.id == TuneTrickId.READ && c % 3 > 2.6) stamp(mx - 4, my - 4, PAGE)
            }
            TuneTrickId.DRINK -> {
                if (!on || s.pose.arms == TuneArms.DOWN) return
                stamp(
                    if (s.pose.arms == TuneArms.MOUTH) hx - 1 else mx - 2,
                    if (s.pose.arms == TuneArms.MOUTH) hy - 1 else my - 1,
                    CUP,
                )
            }
            TuneTrickId.YOYO -> {
                if (!on) return
                // 沿绳子上下，不会落到脚下。
                val length = min(3 + TuneMath.jsRound(6 * abs(sin(c * 3))), max(2, body.ground - 3 - hy))
                for (i in 1 until length) dot(hx + 1, hy + 1 + i, COLORS.getValue('c'))
                dot(hx, hy + length, COLORS.getValue('r'), 3, 2)
            }
            TuneTrickId.JUGGLE -> {
                if (!on) return
                for (offset in doubleArrayOf(0.0, 0.5)) {
                    val u = (c * 0.9 + offset) % 1
                    val x = TuneMath.jsRound(mx - 5 + 10 * (if (u < 0.5) u * 2 else 2 - u * 2))
                    // 从一只手抛到另一只手，越过脑袋。
                    val y = TuneMath.jsRound(my - 2 - (my - body.top + 5) * sin(u * PI))
                    dot(x, y, if (offset != 0.0) COLORS.getValue('y') else COLORS.getValue('r'), 2, 2)
                }
            }
            TuneTrickId.PAPER_PLANE -> {
                if (on && c < 0.9) stamp(mx - 2, my - 2, PLANE)
            }
            TuneTrickId.KICK_STONE -> {
                if (c < 1) {
                    stamp(33, body.ground - 2, STONE)
                    return
                }
                val x = TuneMath.jsRound(33 + (c - 1) * 22)
                val hop = TuneMath.jsRound(3 * max(0.0, sin((c - 1) * 6)) * exp(-(c - 1)))
                if (x < 47) stamp(x, body.ground - 2 - hop, STONE)
            }
            TuneTrickId.TINKER -> {
                if (tinkerTarget(s) == TuneTinkerTarget.SPROUT && d.age > 0.1) {
                    val poked = if (s.pose.arms == TuneArms.OUT) 1 else 0
                    stamp(
                        34 + poked,
                        body.ground - 4,
                        SPROUT[if (poked != 0 && floor(c * 8).toInt() % 2 != 0) 1 else 0],
                    )
                }
            }
            TuneTrickId.UMBRELLA -> {
                if (!on) return
                // 由头顶那只手拿着：伞柄从手往上，伞盖罩住整个角色（x 14..34）。
                stamp(14, body.top - 8, UMBRELLA)
                for (y in body.top - 4 until hy) dot(hx + 1, y, COLORS.getValue('k'))
            }
            TuneTrickId.SMELL_FLOWER -> {
                if (on) stamp(hx - 2, hy - 4, FLOWER)
            }
            TuneTrickId.PET_CAT -> {
                val purr = floor(c * 3).toInt() % 2
                val enter = min(1.0, d.age / 0.6)
                val leave = min(1.0, (d.length - d.age) / 0.6)
                // 停在低手够得到的地方（x 30–32）。
                val x = TuneMath.jsRound(33 + (1 - min(enter, leave)) * 14)
                if (x < 46) stamp(x, body.ground - 6, CAT[purr])
            }
            TuneTrickId.CATCH_SNOW -> {
                if (on && c % 2 > 1.2) dot(hx + 1, hy - 1, COLORS.getValue('l'))
            }
            TuneTrickId.KITE -> {
                if (!on) return
                // 线从抬起的手伸向风筝，向右上飞出 sheet（effects.ts 画它）。
                var i = 1
                while (i < 12) {
                    dot(hx + 1 + i, hy - TuneMath.jsRound(i * 0.9), COLORS.getValue('c'))
                    i += 2
                }
            }
            TuneTrickId.SUNGLASSES -> {
                if (!on) return
                stamp(19, body.eyes, SHADES)
                if (c % 2.5 < 0.25) dot(21, body.eyes, COLORS.getValue('w'))
            }
            TuneTrickId.BIRD_ON_HEAD -> {
                val arrive = min(1.0, d.age / 0.5)
                val leave = min(1.0, (d.length - d.age) / 0.5)
                val away = TuneMath.jsRound((1 - min(arrive, leave)) * 14)
                val hop = if (floor(c * 2.5).toInt() % 3 == 0) 1 else 0
                val frame = if ((floor(c * 5).toInt() % 2 != 0) && away != 0) 1 else 0
                stamp(22 + away, body.top - 4 - hop - away, BIRD[frame])
            }
            TuneTrickId.FISH -> {
                if (on) stamp(mx - 4, my - 2, FISH[floor(c * 6).toInt() % 2])
            }
            // 只有姿态（tricks.ts）或网格（effects.ts）：手里没有东西。
            else -> return
        }
    }
}
