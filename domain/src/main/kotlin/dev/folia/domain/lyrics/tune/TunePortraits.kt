package dev.folia.domain.lyrics.tune

import kotlin.math.floor
import kotlin.math.sin

private val SKIN = tuneHex("#ffe3d3")
private val INK = tuneHex("#27232b")
private val WHITE = tuneHex("#fff9f5")

private val PALETTES: Map<TuneCharacter, Map<Char, Int>> = mapOf(
    TuneCharacter.CHATGPT to mapOf(
        'h' to WHITE, 'a' to tuneHex("#c8a8e6"), 'w' to WHITE, 's' to SKIN, 'k' to INK,
    ),
    TuneCharacter.CLAUDE to mapOf(
        'h' to tuneHex("#f58440"), 'a' to tuneHex("#ffda66"), 'w' to tuneHex("#fff0d7"), 's' to SKIN, 'k' to INK,
    ),
    TuneCharacter.DEEPSEEK to mapOf(
        'h' to tuneHex("#5076bd"), 'a' to tuneHex("#65c5ef"), 'w' to WHITE, 's' to SKIN, 'k' to tuneHex("#384d84"),
    ),
    TuneCharacter.FOLIA to mapOf(
        'h' to tuneHex("#d1dcf6"), 'a' to tuneHex("#659fff"), 'w' to WHITE, 's' to SKIN, 'k' to tuneHex("#383342"),
    ),
    TuneCharacter.KIMI to mapOf(
        'h' to tuneHex("#d9d3f7"), 'a' to tuneHex("#a0baf3"), 'w' to WHITE, 's' to SKIN, 'k' to tuneHex("#292954"),
        'r' to tuneHex("#ff7064"), 'y' to tuneHex("#ffe267"), 'b' to tuneHex("#44dfbf"),
    ),
    TuneCharacter.GLM to mapOf(
        'h' to tuneHex("#49455b"), 'a' to tuneHex("#577ec5"), 'w' to WHITE, 's' to SKIN, 'k' to tuneHex("#242331"),
        'b' to tuneHex("#aabbdb"),
    ),
    TuneCharacter.GEMINI to mapOf(
        'h' to tuneHex("#8980de"), 'a' to tuneHex("#73e2f3"), 'w' to WHITE, 's' to SKIN, 'k' to tuneHex("#47317a"),
        'p' to tuneHex("#ef9ad5"),
    ),
)

private val HEAD = listOf(
    ".....hhhhhh.....",
    "...hhhhhhhhhh...",
    "..hhhhhhhhhhhh..",
    ".hhhhhhhhhhhhhh.",
    ".hhhhhhhhhhhhhh.",
    ".hhhhshhhhshhhh.",
    ".hhhssshhssshhh.",
    ".hhsssssssssshh.",
    ".hhsssssssssshh.",
    ".hhsssssssssshh.",
    ".hhhsssssssshhh.",
    ".hhhhsssssshhhh.",
)

private val OUTFITS: Map<TuneCharacter, List<String>> = mapOf(
    TuneCharacter.CHATGPT to listOf(".aaawwwaaa.", ".aawwwwwaa.", "...awwwa...", "..wwawaww..", "..wwwwwww..", ".wwwwwwwww."),
    TuneCharacter.CLAUDE to listOf(".wwkkkkkww.", ".wwwkkkwww.", "..wkkwkkw..", "..kkwhwkk..", ".kkwwwwwkk.", ".kwwwwwwwk."),
    TuneCharacter.DEEPSEEK to listOf(".kkwwkwwkk.", ".kkwkkkwkk.", "..kkwwwkk..", "..kwwwwwk..", ".kwwwwwwwk.", ".kkkkkkkkk."),
    TuneCharacter.FOLIA to listOf(".wwaawaaww.", ".wwaaaaaww.", "...wawaw...", "..waawaaw..", "..wwwwwww..", ".wwwwwwwww."),
    TuneCharacter.KIMI to listOf(".wwkkwkkww.", ".wwwkkkwww.", "...kwawk...", "..kkkwkkk..", ".kkkwwwkkk.", "kkkwwwwwkkk"),
    TuneCharacter.GLM to listOf(".wwkkwkkww.", ".wwwkkkwww.", "..kkkakkk..", "..kkkwkkk..", ".kkkwwwkkk.", ".kkwwwwwkk."),
    TuneCharacter.GEMINI to listOf(".kkkwswkkk.", ".kkkwwwkkk.", "..kkkakkk..", "..kkahakk..", ".kkhhahhkk.", ".kwwwwwwwk."),
)

private val WINGS = listOf(".....aa", "...aaaa", ".aaaaaa", "aaaaaa.", "aa..a..", "a......")
private val FOLIA_LOCKS = listOf("hhhhh", "hhhhh", "hhhhh", "hhhhh", ".hhhh", ".hhhh", "..hh.")
private val SILVER_LOCKS = listOf("..hhh", ".hhhh", ".hahh", "hhahh", "haah.", ".aa..", "..a..")
private val DARK_LOCKS = listOf("hhhh", "hhhk", "hhhk", "hahk", "hahk", "ahh.", ".h..")
private val TAIL = listOf(".....hh..", "...hhhhh.", "..hhhhhhh", "hhhhhhhww", ".hhhhwww.", "....www..", "....w....")
private val LOCKS = listOf("..hhh", ".hhhh", "hhhhh", "hhhhh", "h.hh.", "..h..")

// 挥起来的手画在右肩头发之上：挥手随拍前后摇，指向伸向歌词横幅。`c` 为袖子。
private val RAISED_WAVE0 = listOf("...ss.", "...ss.", "...ss.", "..cc..", "..cc..", ".cc...", "cc....", "c.....")
private val RAISED_WAVE1 = listOf(".....ss", ".....ss", "....ss.", "...cc..", "..cc...", ".cc....", "cc.....", "c......")
private val RAISED_POINT = listOf(".......ss", "......ss.", ".....ss..", "....cc...", "...cc....", "..cc.....", ".cc......", "cc.......")

// 小动作的手臂（tricks.ts），像抬起的手一样画在头上。行从上到下；`c` 为袖子。
private val TO_MOUTH = listOf("ss..", "ss..", ".cc.", "..cc")
private val TO_EYE = listOf("ss..", "ss..", ".c..", ".cc.", "..c.", "..cc", "...c")
private val TO_HEAD = listOf("ss.", "ss.") + List(11) { ".c." } + "cc."
private val HELD = listOf("ss....ss", "ss....ss")
private val TOGETHER = listOf(".ssss.", "ssssss")
private val OUTWARD = listOf("cccss", "...ss")
private val DOWNWARD = listOf("cc...", ".cc..", "..ss.", "..ss.")

private class TuneArm(val x: Int, val y: Int, val art: List<String>, val mirror: Boolean = false)

private class TuneArmSet(
    val list: List<TuneArm>,
    val left: Boolean,
    val right: Boolean,
    val hand: Pair<Int, Int>,
)

/** 人物（7 个 persona）像素画（上游 `portraits.ts` 的 1:1 移植）。 */
object TunePortraits {

    private fun armsFor(arms: TuneArms, side: Int, chin: Int, top: Int): TuneArmSet {
        fun one(x: Int, y: Int, art: List<String>, hand: Pair<Int, Int>) =
            TuneArmSet(listOf(TuneArm(x, y, art)), left = true, right = false, hand = hand)
        return when (arms) {
            TuneArms.WAVE -> one(30, chin - 8, if (side != 0) RAISED_WAVE1 else RAISED_WAVE0, (33 + side * 2) to (chin - 8))
            TuneArms.POINT -> one(30, chin - 8, RAISED_POINT, 37 to (chin - 8))
            TuneArms.UP -> TuneArmSet(
                listOf(
                    TuneArm(30, chin - 8, RAISED_WAVE0),
                    TuneArm(13, chin - 8, RAISED_WAVE0, mirror = true),
                ),
                left = false, right = false, hand = 33 to (chin - 8),
            )
            TuneArms.MOUTH -> one(25, chin - 2, TO_MOUTH, 25 to (chin - 2))
            TuneArms.EYES -> TuneArmSet(
                listOf(
                    TuneArm(26, chin - 5 + side, TO_EYE),
                    TuneArm(18, chin - 4 - side, TO_EYE, mirror = true),
                ),
                left = false, right = false, hand = 26 to (chin - 5),
            )
            TuneArms.HEAD -> one(29 + side, top - 1, TO_HEAD, (29 + side) to (top - 1))
            TuneArms.HOLD -> TuneArmSet(listOf(TuneArm(20, chin + 2, HELD)), left = false, right = false, hand = 26 to (chin + 2))
            TuneArms.CHEST -> TuneArmSet(listOf(TuneArm(21, chin + 1, TOGETHER)), left = false, right = false, hand = 24 to (chin + 1))
            TuneArms.OUT -> one(28, chin + 1, OUTWARD, 31 to (chin + 1))
            TuneArms.LOW -> one(28, chin + 1, DOWNWARD, 30 to (chin + 3))
            TuneArms.DOWN -> TuneArmSet(emptyList(), left = true, right = true, hand = 28 to (chin + 1))
        }
    }

    fun paintPersona(
        canvas: TuneCanvas,
        id: TuneCharacter,
        s: TuneStage,
        y: Int,
        closed: Boolean,
        gait: Int,
    ): TuneBody {
        val sitting = s.pose.low == 2 && (s.act == "listen" || s.act == "look")
        if (!sitting) return paintFigure(canvas, id, s, y, closed, gait, false)
        // 坐在地上：比蹲低一像素，会沉到地下的部分裁掉。
        canvas.save()
        canvas.clipRect(0, -64, 48, 64 + 22)
        return try {
            paintFigure(canvas, id, s, y + 1, closed, gait, true)
        } finally {
            canvas.restore()
        }
    }

    private fun paintFigure(
        canvas: TuneCanvas,
        id: TuneCharacter,
        s: TuneStage,
        y: Int,
        closed: Boolean,
        gait: Int,
        sitting: Boolean,
    ): TuneBody {
        val palette = PALETTES[id] ?: emptyMap()
        fun stamp(x: Int, top: Int, rows: List<String>, mirror: Boolean = false) {
            for (i in rows.indices) {
                val row = rows[i]
                for (j in row.indices) {
                    val color = palette[row[j]] ?: continue
                    canvas.fillRect(x + (if (mirror) row.length - j - 1 else j), top + i, 1, 1, color)
                }
            }
        }
        val act = s.act
        val t = s.t
        val time = s.time
        val pose = s.pose
        val fly = act == "fly"
        // Folia 在自由停点扶着耳机，除非手在挥手或指向，或小动作占着脸（小动作自己画眼和嘴）。
        val listening = id == TuneCharacter.FOLIA && (fly || act == "listen" || act == "look") &&
            pose.arms == TuneArms.DOWN && s.trick == null
        val chin = y + (if (fly) 5 else 3)
        val top = chin - HEAD.size
        val sway = TuneMath.jsRound(sin(t * 2))
        val sleeve = if (id == TuneCharacter.DEEPSEEK || id == TuneCharacter.GEMINI) "kk" else "ww"
        val arms = armsFor(if (fly) TuneArms.DOWN else pose.arms, pose.side, chin, top)
        fun body(): TuneBody = TuneBody(top, top + 7, top + 10, 22, arms.hand, 24 to (chin + 2))
        if (!fly) {
            for (right in booleanArrayOf(false, true)) {
                when (id) {
                    TuneCharacter.KIMI -> stamp((if (right) 29 else 14) + sway, chin - 2, SILVER_LOCKS, right)
                    TuneCharacter.GLM -> stamp(if (right) 29 else 15, chin - 2, DARK_LOCKS, right)
                    TuneCharacter.FOLIA -> stamp(if (right) 28 else 15, chin - 2, FOLIA_LOCKS, right)
                    else -> stamp((if (right) 29 else 14) + sway, chin - 2, LOCKS, right)
                }
                if (id == TuneCharacter.CHATGPT) stamp(if (right) 28 else 13, chin + 1, WINGS, right)
                if (sitting) {
                    // 坐着：脚向两侧伸出而不是立在袍子下面；一只会向上向外荡。
                    if (pose.kick == (if (right) 1 else -1)) {
                        canvas.fillRect(if (right) 29 else 16, 20, 3, 1, WHITE)
                    } else {
                        canvas.fillRect(if (right) 28 else 17, 21, 3, 1, WHITE)
                    }
                } else if (act != "type" && act != "warm") {
                    // 接触帧双脚分开；过步帧一只脚在旁边抬起。
                    val lift = if (gait == (if (right) 3 else 1)) 1 else 0
                    val spread = if (gait % 2 == 0 && act == "walk") (if (right) 1 else -1) else 0
                    canvas.fillRect((if (right) 25 else 21) + spread, chin + 5, 2, 22 - chin - 5 - lift, WHITE)
                }
            }
            if (id == TuneCharacter.GLM) stamp(29, chin - 1 + sway, TAIL)
            if (id == TuneCharacter.DEEPSEEK) {
                stamp(28, chin + 1 + sway, listOf("..hh..hh", "...hhhh.", "....hh..", "...hh...", "hhhh...."))
            }
            if (id == TuneCharacter.GEMINI) {
                stamp(28, chin + 2 + sway, listOf("......h", ".....hh", "h..hhhh", "hhhhhh.", ".hhhh.."))
            }
            stamp(19, chin, OUTFITS[id] ?: emptyList())
            val typing = floor(t * 9).toInt() % 2
            // 每只手臂随对侧的脚向前摆。
            val left = if (act == "type") typing else if (gait == 3) 1 else 0
            val right = if (act == "type") 1 - typing else if (gait == 1) 1 else 0
            if (!listening) {
                if (arms.left) stamp(19, chin + 1 - left, listOf(sleeve, "ss"))
                if (arms.right) stamp(28, chin + 1 - right, listOf(sleeve, "ss"))
            }
        }
        stamp(16, top, HEAD)
        when (id) {
            TuneCharacter.CHATGPT -> {
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 27 else 17, top - 3, listOf(".hh.", "hh..", "hh..", "hhh.", ".hhh"), right)
                    stamp(if (right) 30 else 14, top + 7, listOf("sss", ".ss"), right)
                }
                stamp(22, top - 2, listOf(".hh", "hh."))
                stamp(27, top + 2, listOf(".aaa.", "aawwa", "awawa", "awwaa", ".aaa.", "..a..", "..a.."))
            }
            TuneCharacter.CLAUDE -> {
                stamp(29, top + 3, listOf("kkk.", "kkk.", "kkww", ".k.w", "...w"))
                stamp(27, top, listOf("a.a.a", ".aaa.", "aahaa", ".aaa.", "a.a.a"))
            }
            TuneCharacter.DEEPSEEK -> {
                stamp(18, top - 3, listOf("..hhh.", ".h...h", ".h....", "..h..."))
                stamp(17, top - 1, listOf("....ww.ww.....", "..wwwwwwwwww..", ".wwwhhhhhhhww.", "wwhhhhhhhhhhww", "whhhhhhhhhhhhw"))
                stamp(29, top + 2, listOf("a..a", "aaaa", "a..a"))
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 31 else 13, top + 7, listOf("..h", ".hh", "www"), right)
                }
            }
            TuneCharacter.KIMI -> {
                stamp(17, top - 2, listOf("....ww.ww.....", "..wwwwwwwww...", ".wwaaaaaaaaww.", "wwahhhhhhhhaww", "wahhhhhhhhhhha"))
                stamp(28, top + 3, listOf("kk..kk", "kkwwkk", ".kkkk.", ".k..k.", "k...kk"))
                stamp(26, top - 1, listOf("...w......", "..wkw..rrr", ".wkkkw.yyy", "wkkkkkwbbb", "wwwwwww..."))
                stamp(31, top + 5, listOf("a", "a", "a", "ww", "ww"))
            }
            TuneCharacter.GLM -> {
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 29 else 12, top, listOf("....hhh", "..hhhhh", "hhhhhhh", ".hwwwhh", "...wwhh"), right)
                }
                stamp(18, top - 2, listOf("...ww..ww...", ".wwwwwwwwww.", "wwkkkkkkkkww", "wkkkkkkkkkkw", "wkbkkbbkkbkw", ".kkbbkkbbkk.", "..www..www.."))
                stamp(30, top + 3, listOf("aw.", "a.w", "a..", "a..", "bb.", "bw.", "b.."))
            }
            TuneCharacter.FOLIA -> {
                stamp(23, top - 3, listOf("hh.", ".hh", ".h."))
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 27 else 17, top - 2, listOf("w...", "www.", "wwww", ".www"), right)
                    stamp(
                        if (right) 29 else 14, top + 4,
                        listOf("..hkh", ".hhkh", ".hkhh", ".hkkk", "hhkkk", "hhkkk", ".hkkh", ".hhhh"), right,
                    )
                    if (listening) {
                        stamp(if (right) 27 else 16, top + 9, listOf(".s...", ".ss..", "..ss.", "...sw", "...ww"), right)
                    }
                }
                stamp(17, top, listOf("....hhhhhh....", "..kkkkkkkkkk..", ".kkhhhhhhhhkk.", "kkhhhhhhhhhhkk", "khhhhhhhhhhhhk"))
                stamp(28, top + 3, listOf("aaa", "a..", "aaa", "a..", "a.."))
                if (listening) {
                    stamp(20, top + 8, listOf("kkk..kkk"))
                    return body()
                }
            }
            else -> {
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 27 else 17, top - 2, listOf("ph..", "pph.", "ppph", "pphh", "phhh"), right)
                }
                stamp(22, top - 3, listOf(".hhh", "hh..", "h..."))
                stamp(27, top + 2, listOf("..a..", "..a..", "aaaaa", "..a..", "..a.."))
                for (right in booleanArrayOf(false, true)) {
                    stamp(if (right) 30 else 15, top + 5, listOf(".hh", "hhh", "hhh", ".hh"), right)
                }
            }
        }
        val sleeveChar = sleeve[0]
        for (arm in arms.list) {
            stamp(arm.x, arm.y, arm.art.map { it.replace('c', sleeveChar) }, arm.mirror)
        }
        val glance = pose.gaze ?: (if (act == "look" && !pose.up) {
            intArrayOf(0, -1, 0, 1)[floor(time / 1.2).toInt() % 4]
        } else {
            s.dir
        })
        val up = if (pose.up) 1 else if (pose.eyes == TuneEyes.DOWN) -1 else 0
        for (right in booleanArrayOf(false, true)) {
            val color = if (id == TuneCharacter.GEMINI) {
                if (right) tuneHex("#f6bb10") else tuneHex("#ca3889")
            } else {
                INK
            }
            canvas.fillRect(
                (if (right) 26 else 21) + glance,
                top + (if (closed) 9 else 7) - up,
                if (closed) 2 else 1,
                if (closed) 1 else 3,
                color,
            )
        }
        if (pose.mouth) canvas.fillRect(23, top + 10, 2, 2, INK)
        return body()
    }
}
