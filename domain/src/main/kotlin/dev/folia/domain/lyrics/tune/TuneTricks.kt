package dev.folia.domain.lyrics.tune

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** 一个正在做的小动作在当前时刻的覆盖补丁（上游 `tricks.ts` 的 `Partial<Pose>`）。 */
private class TunePosePatch(
    val air: Int? = null,
    val dip: Int? = null,
    val low: Int? = null,
    val step: Int? = null,
    val arms: TuneArms? = null,
    val side: Int? = null,
    val up: Boolean? = null,
    val halt: Boolean? = null,
    val eyes: TuneEyes? = null,
    val gaze: Int? = null,
    val mouth: Boolean? = null,
    val kick: Int? = null,
    val flip: Boolean? = null,
) {
    fun apply(base: TunePose): TunePose = base.copy(
        air = air ?: base.air,
        dip = dip ?: base.dip,
        low = low ?: base.low,
        step = step ?: base.step,
        arms = arms ?: base.arms,
        side = side ?: base.side,
        up = up ?: base.up,
        halt = halt ?: base.halt,
        eyes = eyes ?: base.eyes,
        gaze = if (gaze != null) gaze else base.gaze,
        mouth = mouth ?: base.mouth,
        kick = kick ?: base.kick,
        flip = flip ?: base.flip,
    )
}

/** 动作进入或离开的那段（EDGE 秒内）：手放下、蹲一下、不起跳。 */
fun tuneEdgeOf(d: TuneDoing): Boolean = d.age < TUNE_EDGE || d.length - d.age < TUNE_EDGE

/**
 * 小动作如何改姿态（上游 `tune/tricks.ts` 的 1:1 移植）：在心情姿态上叠动作的手、眼、嘴、脚与跳。
 * 所有角色关节相同，一条时间线服务全部角色。进出（EDGE）时手放下、坐下经过蹲姿，动作不会突兀切换。
 * 安静主题下动作以半速运行。
 */
fun tunePerform(pose: TunePose, doing: TuneDoing?, hands: Boolean): TunePose {
    if (doing == null) return pose
    val base = pose.copy(dip = 0, step = 0)
    if (tuneEdgeOf(doing)) {
        // 进入/离开坐姿经过蹲姿；本来就在坐的场景保持坐着。
        val low = if (doing.id == TuneTrickId.SWING_LEGS && pose.low < 2) 1 else pose.low
        return base.copy(low = low, air = if (low > 0) 0 else pose.air)
    }
    val c = doing.clock
    val patch = patchOf(doing.id, c, doing, hands)
    var merged = patch.apply(base)
    merged = merged.copy(air = maxOf(pose.air, patch.air ?: 0))
    // 手忙的动作（端茶、烤火、飞机、书桌、吉他）保留动作自己的手；站立动作保留心情的蹲/坐。
    if (!hands) merged = merged.copy(arms = pose.arms)
    if (doing.id != TuneTrickId.SWING_LEGS) merged = merged.copy(low = pose.low)
    // 蹲着或坐着时脚不离地，也不点头（同心情）。
    if (merged.low > 0) merged = merged.copy(air = 0, dip = 0)
    return merged
}

private fun cycle(c: Double, per: Double, count: Int): Int = floor(c / per).toInt() % count

private fun patchOf(id: TuneTrickId, c: Double, d: TuneDoing, hands: Boolean): TunePosePatch {
    return when (id) {
        // 动作的中间三分之一（按真实时长算，安静主题也就同样被拉长），张嘴；不跳。
        TuneTrickId.STRETCH -> TunePosePatch(
            arms = TuneArms.UP,
            eyes = TuneEyes.CLOSED,
            mouth = d.age > d.length * 0.35 && d.age < d.length * 0.7,
        )
        TuneTrickId.YAWN -> TunePosePatch(
            arms = if (hands) TuneArms.MOUTH else TuneArms.DOWN,
            eyes = TuneEyes.CLOSED,
            mouth = c % 2.2 < 1.6,
        )
        TuneTrickId.SWING_LEGS -> TunePosePatch(
            low = 2,
            kick = if (cycle(c, 0.4, 2) != 0) 1 else -1,
            gaze = intArrayOf(0, 1, 0, -1)[cycle(c, 1.6, 4)],
        )
        TuneTrickId.LOOK_AROUND -> TunePosePatch(
            gaze = intArrayOf(-1, -1, 0, 1, 1, 0)[cycle(c, 0.6, 6)],
            up = cycle(c, 1.8, 3) == 2,
        )
        TuneTrickId.SCRATCH -> TunePosePatch(
            arms = TuneArms.HEAD,
            side = cycle(c, 0.15, 2),
            eyes = if (cycle(c, 1.0, 3) == 1) TuneEyes.CLOSED else TuneEyes.AUTO,
        )
        TuneTrickId.RUB_EYES -> TunePosePatch(
            arms = TuneArms.EYES,
            side = cycle(c, 0.2, 2),
            eyes = TuneEyes.CLOSED,
        )
        TuneTrickId.DOZE -> TunePosePatch(
            eyes = TuneEyes.CLOSED,
            dip = if (sin(c * 1.4) > 0.2) 1 else 0,
            arms = if (hands) TuneArms.HOLD else TuneArms.DOWN,
        )
        TuneTrickId.READ -> TunePosePatch(
            arms = if (hands) TuneArms.HOLD else TuneArms.DOWN,
            eyes = TuneEyes.DOWN,
        )
        TuneTrickId.DRINK -> {
            val sip = hands && c % 2.6 > 1.5
            TunePosePatch(
                arms = if (hands) (if (sip) TuneArms.MOUTH else TuneArms.HOLD) else TuneArms.DOWN,
                eyes = if (sip) TuneEyes.CLOSED else TuneEyes.AUTO,
            )
        }
        TuneTrickId.HUM -> TunePosePatch(
            eyes = if (cycle(c, 1.2, 3) != 0) TuneEyes.CLOSED else TuneEyes.AUTO,
            mouth = cycle(c, 0.5, 2) == 1,
            gaze = if (cycle(c, 0.8, 2) != 0) 1 else -1,
        )
        TuneTrickId.BUBBLES -> TunePosePatch(mouth = c % 1.4 < 0.4, up = true)
        TuneTrickId.YOYO -> TunePosePatch(
            arms = TuneArms.OUT,
            eyes = TuneEyes.DOWN,
            side = cycle(c, 0.45, 2),
        )
        TuneTrickId.JUGGLE -> TunePosePatch(arms = TuneArms.HOLD, up = true)
        TuneTrickId.PAPER_PLANE -> when {
            c < 0.9 -> TunePosePatch(arms = TuneArms.HOLD, eyes = TuneEyes.DOWN)
            c < 1.4 -> TunePosePatch(arms = TuneArms.OUT, gaze = 1)
            else -> TunePosePatch(gaze = 1, up = true)
        }
        TuneTrickId.BUTTERFLY -> {
            val hop = c % 1.8 > 1.3
            TunePosePatch(
                gaze = if (sin(c * 2 + d.variant * 6) > 0) 1 else -1,
                up = true,
                air = if (hop) 1 else 0,
                arms = if (hop) TuneArms.UP else TuneArms.DOWN,
            )
        }
        TuneTrickId.KICK_STONE -> if (c > 0.8 && c < 1.15) {
            TunePosePatch(kick = 1, step = 3, gaze = 1)
        } else {
            TunePosePatch(eyes = if (c < 0.8) TuneEyes.DOWN else TuneEyes.AUTO, gaze = 1)
        }
        TuneTrickId.TINKER -> TunePosePatch(
            arms = if (c % 1.2 < 0.7) TuneArms.OUT else TuneArms.DOWN,
            gaze = 1,
        )
        TuneTrickId.SPIN -> TunePosePatch(
            flip = cycle(c, 0.2, 2) == 1,
            air = cycle(c, 0.4, 2),
        )
        TuneTrickId.UMBRELLA -> TunePosePatch(
            arms = if (hands) TuneArms.HEAD else TuneArms.DOWN,
            side = 0,
            up = true,
        )
        TuneTrickId.STARGAZE -> TunePosePatch(up = true)
        TuneTrickId.SMELL_FLOWER -> TunePosePatch(
            arms = TuneArms.MOUTH,
            eyes = if (c > 0.6) TuneEyes.CLOSED else TuneEyes.AUTO,
        )
        TuneTrickId.PET_CAT -> TunePosePatch(
            arms = if (c % 1 < 0.6) TuneArms.LOW else TuneArms.OUT,
            eyes = TuneEyes.DOWN,
            gaze = 1,
        )
        TuneTrickId.CATCH_SNOW -> TunePosePatch(
            arms = TuneArms.OUT,
            up = c % 2 < 1.2,
            eyes = if (c % 2 < 1.2) TuneEyes.AUTO else TuneEyes.DOWN,
        )
        TuneTrickId.MOON_GAZE -> TunePosePatch(up = true)
        TuneTrickId.KITE -> TunePosePatch(
            arms = TuneArms.UP,
            up = true,
            gaze = 1,
            side = cycle(c, 0.7, 2),
        )
        TuneTrickId.HEART_HANDS -> TunePosePatch(arms = TuneArms.CHEST, eyes = TuneEyes.CLOSED)
        // 眼睛放平：往上看会在墨镜上方露出一排眼睛。
        TuneTrickId.SUNGLASSES -> TunePosePatch(gaze = 0, up = false)
        TuneTrickId.BIRD_ON_HEAD -> TunePosePatch(
            up = true,
            gaze = if (cycle(c, 1.5, 2) != 0) 1 else 0,
        )
        TuneTrickId.FIREFLIES -> TunePosePatch(
            gaze = TuneMath.jsRound(sin(c * 1.3 + d.variant * 6)),
            up = cos(c * 1.3) > 0,
        )
        TuneTrickId.FISH -> TunePosePatch(
            arms = TuneArms.HOLD,
            eyes = if (c % 1.6 < 0.8) TuneEyes.DOWN else TuneEyes.AUTO,
        )
        TuneTrickId.WAVE_BYE -> TunePosePatch(
            arms = TuneArms.WAVE,
            side = cycle(c, 0.3, 2),
        )
    }
}
