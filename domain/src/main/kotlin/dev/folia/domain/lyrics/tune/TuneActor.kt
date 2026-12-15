package dev.folia.domain.lyrics.tune

import kotlin.math.floor
import kotlin.math.sin

/**
 * 角色关节（上游 `actor.ts` 的 `Body`）：头顶点、眼睛行、嘴行、地面行（不含），右手与双手持物中点。
 * 每个角色的关节位置一致，所以小动作手持的道具（props.ts）和放进场景的东西（effects.ts）与角色无关。
 */
data class TuneBody(
    val top: Int,
    val eyes: Int,
    val mouth: Int,
    val ground: Int,
    val hand: Pair<Int, Int>,
    val held: Pair<Int, Int>,
)

private val ORANGE = tuneHex("#d77757")
private val SHADE = tuneHex("#b25d40")
private val DARK = tuneHex("#383838")
private val CREAM = tuneHex("#f2ebe0")
private val GRAY = tuneHex("#999999")
private val BROWN = tuneHex("#8a5a3a")
private val EYE_INK = tuneHex("#1c1c1c")
private val PERSONA_HAND = tuneHex("#ffe3d3")
private val BOARD_DARK = tuneHex("#cbc1b2")

private val GUITAR = listOf(
    "..................hh",
    "...............nnnh.",
    "..bbb.......nnn.....",
    ".bbbbbb..nnn........",
    "bbpkpbbnn...........",
    "bbbppbbb............",
    ".bbbbbb.............",
)

private class TuneHands(
    val right: Pair<Int, Int>,
    val left: Pair<Int, Int>,
    val links: List<Pair<Int, Int>> = emptyList(),
    val front: Boolean = false,
)

/** 角色像素画与姿态绘制（上游 `actor.ts` 的 1:1 移植）。 */
object TuneActor {

    /** 角色脚底在艺术像素中的基行（未计跳跃）——也是 sprite 锚点位置（sheet 多出 16 行）。 */
    fun figureY(s: TuneStage, beat: Double = 0.0): Int {
        val pose = s.pose
        val gait = if (s.act == "walk") s.gait else pose.step
        val rise = gait % 2
        val bob = if (beat % 1.0 < 0.3) 1 else 0
        val free = s.act == "listen" || s.act == "look"
        return when (s.act) {
            "fly" -> 9 + TuneMath.jsRound(sin(s.t * 1.7) * 1.4) + pose.dip
            "type" -> 5 + bob
            "warm" -> 14 + bob
            else -> 12 - rise - (if (s.act == "guitar") bob else 0) +
                (if (free || s.act == "tea") pose.dip else 0) + (if (free) pose.low else 0)
        }
    }

    /** sprite 锚点所在的 sheet 行（角色脚下的地面，或者桌、木头、飞机）。 */
    fun sheetBase(act: String): Int = 16 + when (act) {
        "fly" -> 16
        "type" -> 18
        "warm" -> 26
        else -> 22
    }

    /** 48 × 48 sheet 上头顶点与嘴行（含跳跃的抬升）：effects.ts 在此放 Z、音符、气泡等。 */
    fun headOnSheet(s: TuneStage, character: TuneCharacter, beat: Double): Pair<Int, Int> {
        val y = figureY(s, beat)
        val lift = 16 - s.pose.air
        if (character == TuneCharacter.ORIGINAL) {
            return (lift + y - (if (s.scene == 3) 6 else 0)) to (lift + y + 5)
        }
        val sits = if (s.pose.low == 2 && (s.act == "listen" || s.act == "look")) 1 else 0
        val chin = y + sits + (if (s.act == "fly") 5 else 3)
        return (lift + chin - 12) to (lift + chin - 2)
    }

    /**
     * 画角色并返回 sprite 锚点（sheet 行）。`outline` 为 ARGB 描边色（浅色纸面时绕角色一圈 1px 边，
     * 让白发白袍在浅纸上也看得清）；若传 null 则不描边。
     */
    fun paintActor(
        canvas: TuneCanvas,
        s: TuneStage,
        beat: Double,
        character: TuneCharacter,
        outline: Int? = null,
    ): Int {
        canvas.clear()
        canvas.save()
        // 原版道具上方多留几行，容纳角和耳朵，也容纳跳跃。
        canvas.translate(0, 16 - s.pose.air)
        // 转身动作沿中线镜像角色。
        if (s.pose.flip) {
            canvas.translate(48, 0)
            canvas.scale(-1, 1)
        }
        val painted = paintPose(canvas, s, beat, character)
        if (painted.second != null && s.trick != null) {
            TunePropPainter.paintProps(canvas, s, painted.second!!)
        }
        canvas.restore()
        if (outline != null) paintOutline(canvas, outline)
        return 16 + painted.first
    }

    private fun paintOutline(canvas: TuneCanvas, color: Int) {
        val solid = BooleanArray(48 * 48)
        for (y in 0 until 48) {
            for (x in 0 until 48) solid[y * 48 + x] = canvas.alphaAt(x, y) > 0
        }
        fun isSolid(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && x < 48 && y < 48 && solid[y * 48 + x]
        for (y in 0 until 48) {
            for (x in 0 until 48) {
                if (!solid[y * 48 + x] && (isSolid(x - 1, y) || isSolid(x + 1, y) || isSolid(x, y - 1) || isSolid(x, y + 1))) {
                    canvas.fillRect(x, y, 1, 1, color)
                }
            }
        }
    }

    /** 原版小人的手：两只手方块，以及把抬起的手连回身体的那一格。 */
    private fun originalHands(y: Int, arms: TuneArms, side: Int, raised: Int, gait: Int, typing: Int): TuneHands {
        val left = 16 to (y + 4 - (if (gait == 3) 1 else 0) - typing)
        return when (arms) {
            TuneArms.WAVE -> TuneHands((30 + side) to (y - 2), left, listOf(30 to y))
            TuneArms.POINT -> TuneHands(31 to (y - 2), left, listOf(30 to y))
            TuneArms.UP -> TuneHands(31 to (y - 2), 15 to (y - 2), listOf(30 to y, 17 to y))
            // 摆在身前、靠嘴的位置（行 y + 5，x 23–24）：杯子或花放这里像在喝或闻。
            TuneArms.MOUTH -> TuneHands(26 to (y + 4), left, front = true)
            TuneArms.EYES -> TuneHands(30 to (y + 1 - side), 16 to (y + side))
            TuneArms.HEAD -> TuneHands((29 + side) to (y - 2), left, listOf((29 + side) to y))
            TuneArms.HOLD -> TuneHands(27 to (y + 5), 19 to (y + 5), front = true)
            TuneArms.CHEST -> TuneHands(25 to (y + 4), 21 to (y + 4), front = true)
            TuneArms.OUT -> TuneHands(32 to (y + 3), left, listOf(30 to (y + 4), 31 to (y + 4)))
            TuneArms.LOW -> TuneHands(31 to (y + 7), left, listOf(30 to (y + 6)))
            TuneArms.DOWN -> TuneHands(30 to (y + 4 - raised), left)
        }
    }

    private fun paintPose(
        canvas: TuneCanvas,
        s: TuneStage,
        beat: Double,
        character: TuneCharacter,
    ): Pair<Int, TuneBody?> {
        val pose = s.pose
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Int = ORANGE) = canvas.fillRect(x, y, w, h, color)
        val act = s.act
        val time = s.time
        val t = s.t
        // 走路四帧：0、2 双脚落地，1 抬左脚、3 抬右脚；脚过步时身体抬起。踩拍原地踏步也抬同样的脚。
        val gait = if (act == "walk") s.gait else pose.step
        val bob = if (beat % 1.0 < 0.3) 1 else 0
        val fly = act == "fly"
        val typing = act == "type"
        val warm = act == "warm"
        val sip = act == "tea" && time % 3 > 2
        val y = figureY(s, beat)
        val glance = pose.gaze ?: (if (act == "look" && !pose.up) intArrayOf(0, -1, 0, 1)[floor(time / 1.2).toInt() % 4] else s.dir)
        val lookUp = if (pose.up) 1 else if (pose.eyes == TuneEyes.DOWN) -1 else 0
        val shut = t % 4.3 > 4.15 || sip || pose.eyes == TuneEyes.CLOSED
        val eyes = if (shut) 1 else 2
        val key = floor(t * 9).toInt() % 3
        val raised = when {
            sip -> 3
            warm -> 2
            (typing && key == 1) || gait == 1 -> 1
            else -> 0
        }
        var body: TuneBody
        if (character == TuneCharacter.ORIGINAL) {
            rect(18, y, 12, 8)
            val hands = originalHands(y, pose.arms, pose.side, raised, gait, if (typing && key == 0) 1 else 0)
            // 抬起的手从身体拐角挪出一像素；摆在身前的手颜色深一档。
            for ((x, row) in hands.links) rect(x, row, 1, 1)
            rect(hands.left.first, hands.left.second, 2, 2, if (hands.front) SHADE else ORANGE)
            rect(hands.right.first, hands.right.second, 2, 2, if (hands.front) SHADE else ORANGE)
            for (x in intArrayOf(20, 27)) rect(x + glance, y + 4 - eyes - lookUp, 1, eyes, EYE_INK)
            if (pose.mouth) rect(23, y + 5, 2, 2, EYE_INK)
            body = TuneBody(y, y + 2, y + 5, 22, hands.right, 24 to (y + 5))
        } else {
            body = TunePortraits.paintPersona(canvas, character, s, y, shut, gait)
        }
        if (fly && character == TuneCharacter.ORIGINAL) {
            rect(18, y, 12, 1, DARK)
            for (x in intArrayOf(19, 26)) {
                rect(x, y - 2, 3, 2, GRAY)
                rect(x, y - 2, 1, 1, CREAM)
            }
        }
        if (fly) {
            for (i in 0 until 6) rect(4, y - 1 + i, 2 + floor(i / 2.0).toInt(), 1, CREAM)
            rect(4, y, 1, 5)
            rect(6, y + 5, 36, 6, CREAM)
            rect(8, y + 8, 32, 1)
            rect(42, y + 6, 2, 4, BROWN)
            rect(16, y + 11, 18, 2, BOARD_DARK)
            rect(16, y + 12, 18, 1, DARK)
            val spin = floor(t * 12).toInt() % 2
            rect(44, y + 2 + spin * 4, 1, 12 - spin * 8, GRAY)
            return 16 to body
        }
        if (character == TuneCharacter.ORIGINAL && s.scene == 2) {
            rect(17, y - 1, 14, 1, DARK)
            for (x in intArrayOf(16, 30)) rect(x, y + 1, 2, 3, GRAY)
        } else if (character == TuneCharacter.ORIGINAL && s.scene == 3) {
            rect(19, y - 3, 10, 2, CREAM)
            rect(20, y - 4, 8, 1, CREAM)
            rect(18, y - 1, 12, 1, GRAY)
            rect(23, y - 6, 2, 2, CREAM)
            // 帽子成了头顶：鸟落在上面，伞让开它。
            body = body.copy(top = y - 6)
        }
        if (typing) {
            rect(18, 13, 12, 5, GRAY)
            rect(18, 13, 12, 1, CREAM)
            rect(23, 15, 3, 1)
            rect(24, 14, 1, 3)
            return 18 to body
        }
        if (character == TuneCharacter.ORIGINAL) {
            val xs = intArrayOf(19, 21, 26, 28)
            for (i in xs.indices) {
                val x = xs[i]
                // 第一条腿和第三条一起抬，然后第二和第四；不会低于地面。
                val lift = if (gait == 1 + 2 * (i % 2)) 1 else 0
                val length = (if (warm) 24 else 22) - y - 8 - lift
                if (length > 0) rect(x, y + 8, 1, length)
            }
            // 坐着时一只脚向一侧荡出。
            if (pose.kick != 0 && pose.low == 2) rect(if (pose.kick < 0) 16 else 30, 21, 2, 1)
        }
        if (act == "tea" || warm) {
            val mug = (if (sip) 29 else 32) - (if (character == TuneCharacter.ORIGINAL) 0 else 3)
            val top = y + (if (character == TuneCharacter.ORIGINAL) 2 - (if (sip) 1 else 0) else if (sip) -1 else 4)
            rect(mug, top, 2, 3, CREAM)
            rect(mug + 2, top + 1, 1, 1, CREAM)
        }
        if (warm) {
            rect(9, 24, 30, 2, BROWN)
            rect(9, 24, 30, 1, CREAM)
            return 26 to body
        }
        if (act == "guitar") {
            // 吉他独独在角色身上向左上移；它之后画的道具仍跟随角色。
            val shift = if (character == TuneCharacter.ORIGINAL) 0 else -2
            GUITAR.forEachIndexed { i, line ->
                for (j in line.indices) {
                    val c = line[j]
                    if (c != '.') {
                        val color = when (c) {
                            'b' -> CREAM
                            'n' -> BROWN
                            'p' -> ORANGE
                            else -> DARK
                        }
                        rect(16 + j + shift, y + 4 + i + shift, 1, 1, color)
                    }
                }
            }
            rect(18 + shift, y + 7 + bob + shift, 2, 1, if (character == TuneCharacter.ORIGINAL) ORANGE else PERSONA_HAND)
        }
        return 22 to body
    }
}
