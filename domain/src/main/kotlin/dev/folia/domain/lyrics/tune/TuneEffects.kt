package dev.folia.domain.lyrics.tune

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 小动作放进场景里的东西，像场景装饰（decorations.ts）一样作为网格字符：打瞌睡头顶的 Z、音符、气泡、
 * 问号、滑走的纸飞机、蝴蝶、伞沿雨滴、星星、月亮、雪花、风筝、爱心、萤火虫，以及摆弄动作带动的布景。
 * 位置来自角色的 sheet（actor.ts），所以跟随任何角色、任何尺寸和跳跃（上游 `effects.ts` 的 1:1 移植）。
 */
object TuneEffects {

    private val HEART = listOf(".#.#.", "#####", "#####", ".###.", "..#..")
    /** 块字符画（两行一格），在场景字符上也读得清。 */
    private val PLANE = listOf("##...", ".####", "##...", ".....")
    private val KITE = listOf(".#.", "###", "###", ".#.")
    private val TWINKLE = listOf(".#.", "###", ".#.", "...")
    private val DOT = listOf("...", ".#.")
    /** 飘落的雪花与更小的一片，作为块字符画（decorations.stamp：两行一格）。 */
    private val FLAKE = listOf("#", "#")
    private val SPECK = listOf("#", ".")
    /** 看星星时头顶的星，作为 sheet 偏移：x 从中间算，y 从头顶算。 */
    private val STARS = intArrayOf(-12, -10, 10, -14, 2, -20)

    /** 低于此亮度就把格子留给布景：几乎全暗的字符会在布景上打个洞。 */
    const val FAINT = 0.05

    fun drawEffects(g: TuneGrid, s: TuneStage, character: TuneCharacter, beat: Double) {
        val d = s.trick ?: return
        // 每个艺术像素占多少格：横向，以及纵向（一格是两倍宽高比）。
        val ux = min(g.cols, 2 * g.rows) / 115.0
        val uy = ux / 2
        val base = TuneActor.sheetBase(s.act)
        fun at(ax: Double, ay: Double): Pair<Double, Double> =
            (s.x + (ax - 24) * ux) to (s.y - (base - ay) * uy)
        fun put(x: Double, y: Double, char: Char, light: Double) {
            if (light >= FAINT) g.put(TuneMath.jsRound(x), TuneMath.jsRound(y), char, light, 1.0)
        }
        fun art(x: Double, y: Double, rows: List<String>, light: Double) {
            if (light >= FAINT) TuneDecorations.stamp(g, TuneMath.jsRound(x), TuneMath.jsRound(y), rows, light)
        }
        val head = TuneActor.headOnSheet(s, character, beat)
        val persona = character != TuneCharacter.ORIGINAL
        val top = at(24.0, head.first.toDouble()).second
        // 越过头发的右侧：sprite 不透明，画在头后面的会被挡住。
        val edge = if (persona) 37 else 31
        val right = at(edge.toDouble(), head.first.toDouble()).first
        val outAt = at(33.0, head.first.toDouble() + (if (persona) 13 else 3))
        val outX = outAt.first
        val outY = outAt.second
        val upAt = at(34.0, head.first.toDouble() + (if (persona) 4 else -2))
        val upX = upAt.first
        val upY = upAt.second
        val c = d.clock
        val fade = min(1.0, min(d.age / TUNE_EDGE, (d.length - d.age) / TUNE_EDGE))
        when (d.id) {
            TuneTrickId.DOZE -> {
                for (k in 0 until 3) {
                    val ph = (c * 0.45 + k / 3.0) % 1
                    put(right + ph * 5, top - 1 - ph * 4, if (ph < 0.4) 'z' else 'Z', 0.85 * sin(ph * PI) * fade)
                }
            }
            TuneTrickId.HUM -> {
                for (k in 0 until 2) {
                    val ph = (c * 0.5 + k / 2.0) % 1
                    art(right + 1 + ph * 6 + k * 3, top - 3 - ph * 4, TuneDecorations.note, 0.8 * sin(ph * PI) * fade)
                }
            }
            TuneTrickId.BUBBLES -> {
                for (k in 0 until 4) {
                    val ph = (c * 0.6 + k / 4.0) % 1
                    val char = if (ph < 0.3) 'o' else if (ph < 0.88) 'O' else '*'
                    // 从嘴里吹出，越过头发，边升边走。
                    val pos = at(edge + ph * 12 + sin(ph * 6 + k), head.second - ph * 16)
                    put(pos.first, pos.second, char, 0.75 * fade)
                }
            }
            TuneTrickId.SCRATCH, TuneTrickId.LOOK_AROUND -> {
                if (d.id == TuneTrickId.SCRATCH || (c > 1.2 && c < 2.8)) {
                    val light = if (floor(c * 3).toInt() % 3 != 0) 0.9 else 0.6
                    put(right + 1, top - 2, '?', light * fade)
                }
            }
            TuneTrickId.PAPER_PLANE -> {
                if (c < 1.1) return
                val u = min(1.0, (c - 1.1) / max(0.5, d.length - 1.1))
                val x = outX + u * g.cols * 0.3
                val y = outY - 6 * sin(u * PI) + u * 3
                val light = 0.9 * min(1.0, (1 - u) * 4)
                art(x - 2, y - 1, PLANE, light)
            }
            TuneTrickId.BUTTERFLY -> {
                // 绕着头转一圈，比头略宽，这样角色挡不住它。
                val angle = c * 1.6 + d.variant * 6
                val pos = at(24 + cos(angle) * 15, head.first - 3 + sin(angle * 1.3) * 4)
                val open = floor(c * 8).toInt() % 2
                put(pos.first, pos.second, if (open != 0) '}' else ')', 0.9 * fade)
                put(pos.first + 1, pos.second, if (open != 0) '{' else '(', 0.9 * fade)
            }
            TuneTrickId.TINKER -> {
                tinker(g, s, c, s.pose.arms == TuneArms.OUT, fade)
            }
            TuneTrickId.UMBRELLA -> {
                // 从伞盖两侧（props.ts：x 14..34，头顶上方四行）落到地面。
                val left = at(13.0, head.first - 4.0).first
                val rim = at(13.0, head.first - 4.0).second
                val edgeRight = at(35.0, head.first - 4.0).first
                val ground = at(24.0, base.toDouble()).second
                for (k in 0 until 4) {
                    val ph = (c * 1.5 + k / 4.0) % 1
                    put(
                        if (k % 2 != 0) edgeRight else left,
                        rim + ph * (ground - rim),
                        if (ph < 0.5) '\'' else ',',
                        0.85 * fade,
                    )
                }
                for (k in 0 until 8) {
                    put(s.x + (k - 3.5) * 4, rim - 7 + ((c * 8 + k * 1.7) % 6), '/', 0.6 * fade)
                }
            }
            TuneTrickId.STARGAZE -> {
                var k = 0
                while (k < STARS.size) {
                    val pos = at(24.0 + STARS[k], head.first + STARS[k + 1].toDouble())
                    val art = if (floor(c * 2 + k).toInt() % 3 != 0) TWINKLE else DOT
                    art(pos.first - 1, pos.second, art, (0.65 + 0.3 * sin(c * 4 + k)) * fade)
                    k += 2
                }
            }
            TuneTrickId.MOON_GAZE -> {
                art(s.x + 4, top - 9, TuneDecorations.crescent, 0.85 * fade)
            }
            TuneTrickId.CATCH_SNOW -> {
                for (k in 0 until 5) {
                    val ph = (c * 0.5 + k * 0.37) % 1
                    // 小方块而不是 '*'：雪地场景自己的雪花和雪堆已经是字符了。
                    val rows = if (k % 2 != 0) FLAKE else SPECK
                    art(outX + (k - 2) * 2 + sin(c + k), outY - 8 + ph * 8, rows, 0.9 * sin(ph * PI) * fade)
                }
            }
            TuneTrickId.KITE -> {
                val kx = upX + 12 + sin(c * 1.2) * 2
                val ky = upY - 8 + sin(c * 1.7)
                val light = 0.9 * fade
                art(kx - 1, ky - 1, KITE, light)
                for (i in 0 until 3) {
                    val tail = if ((floor(c * 4).toInt() + i) % 2 != 0) '~' else '-'
                    put(kx - 2 - i, ky + 2 + i * 0.6, tail, light * 0.8)
                }
                val steps = max(2, TuneMath.jsRound(hypot(kx - upX, ky - upY) / 2))
                for (i in 1 until steps) {
                    put(
                        upX + (kx - upX) * i / steps,
                        upY + (ky + 1 - upY) * i / steps,
                        '.',
                        0.5 * fade,
                    )
                }
            }
            TuneTrickId.HEART_HANDS -> {
                val ph = min(1.0, max(0.0, (c - 0.3) / 2))
                art(s.x - 2, top - 2 - ph * 5, HEART, 0.9 * (1 - ph * 0.5) * fade)
            }
            TuneTrickId.FIREFLIES -> {
                for (k in 0 until 6) {
                    val angle = c * (0.8 + k * 0.15) + k
                    val pulse = max(0.0, sin(c * 4 + k * 1.3))
                    // 围着角色，比角色更宽：在角色里面会被 sprite 挡住。
                    val pos = at(24 + cos(angle) * 19, head.first + 10 + sin(angle) * 8)
                    put(pos.first, pos.second, if (pulse > 0.6) '*' else '.', (0.35 + 0.6 * pulse) * fade)
                }
            }
            // 只有姿态（tricks.ts）或 sheet 上的道具（props.ts）：网格里没有东西。
            else -> return
        }
    }

    /**
     * 摆弄的手带动的布景：唱片机转得飞快（scenes.ts）、灯闪亮、木屋窗户点亮且烟囱冒烟。
     * 什么都没有时的小苗画在 sheet 上（props.ts）。
     */
    private fun tinker(g: TuneGrid, s: TuneStage, age: Double, poking: Boolean, fade: Double) {
        val target = TunePropPainter.tinkerTarget(s)
        fun put(x: Int, y: Int, char: Char, light: Double) {
            if (light >= FAINT) g.put(x, y, char, light, 1.0)
        }
        when (target) {
            TuneTinkerTarget.LAMP -> {
                val x = floor(s.world * 0.52).toInt() + 9
                put(
                    x - s.cam + 1,
                    TuneStageScript.hillGround(g, x) - 6,
                    if (poking && floor(age * 8).toInt() % 2 != 0) 'O' else '*',
                    0.7 + 0.3 * fade,
                )
            }
            TuneTinkerTarget.CABIN -> {
                val cabin = floor(s.world * 0.7).toInt() - s.cam + 6
                val light = if (poking) 1.0 else 0.7
                for (x in intArrayOf(cabin + 5, cabin + 9)) {
                    put(x, g.floor - 2, '#', light * fade)
                    put(x + 1, g.floor - 2, '#', light * fade)
                }
                for (k in 0 until 3) {
                    val ph = (age * 0.7 + k / 3.0) % 1
                    put(
                        cabin + 6 + TuneMath.jsRound(ph * 3),
                        g.floor - 9 - TuneMath.jsRound(ph * 6),
                        'O',
                        0.6 * sin(ph * PI) * fade,
                    )
                }
            }
            TuneTinkerTarget.DECK -> {
                val deck = floor(s.world * 0.53).toInt() - s.cam + 8
                for (k in 0 until 2) {
                    val ph = (age * 0.6 + k / 2.0) % 1
                    val light = 0.8 * sin(ph * PI) * fade
                    if (light >= FAINT) {
                        TuneDecorations.stamp(g, deck + 8 + k * 4, TuneMath.jsRound(g.floor - 6 - ph * 5), TuneDecorations.note, light)
                    }
                }
            }
            TuneTinkerTarget.SPROUT -> Unit
        }
    }
}
