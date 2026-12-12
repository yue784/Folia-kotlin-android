package dev.folia.domain.model

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 过渡期间的滤波类型。
 *
 * 只有低通/高通两种：交叉淡化期间真正需要的只是「把某一路的高频或低频收掉」，
 * 带通/搁架在这里没有额外表达力，反而多一份系数计算。
 */
enum class FilterKind { NONE, LOW_PASS, HIGH_PASS }

/** 一路的滤波设定。[cutoffHz] 在 [FilterKind.NONE] 时无意义。 */
data class FilterSpec(val kind: FilterKind, val cutoffHz: Float) {
    companion object {
        val NONE = FilterSpec(FilterKind.NONE, 0f)
        fun lowPass(hz: Float) = FilterSpec(FilterKind.LOW_PASS, hz)
        fun highPass(hz: Float) = FilterSpec(FilterKind.HIGH_PASS, hz)
    }

    val isActive: Boolean get() = kind != FilterKind.NONE
}

/**
 * 某一时刻、某一路在过渡中应该处于的状态。
 *
 * 引擎每 16 ms 算一次，直接推给 DSP；DSP 只做「乘增益 + 过一个 biquad + 混一点延迟」，
 * 不关心里程碑语义。
 */
data class TransitionFx(
    val outGain: Float,
    val inGain: Float,
    val outFilter: FilterSpec = FilterSpec.NONE,
    val inFilter: FilterSpec = FilterSpec.NONE,
    /**
     * 旧曲的播放速度倍率。只有 [TransitionMode.SPIN_DOWN] 会偏离 1。
     *
     * 由引擎转成 ExoPlayer 的 `PlaybackParameters(speed, pitch = speed)`：
     * 速度与音高一起降才是「黑胶停转」，只降速度会变成「慢放但不变调」。
     */
    val outSpeed: Float = 1f,
    /** 旧曲的回声湿声比例 0..1。只有 [TransitionMode.ECHO_OUT] 会偏离 0。 */
    val outEcho: Float = 0f,
)

/**
 * 曲线要用到的「曲目上下文」。
 *
 * 门控要按拍切成 1/8 音符、双曲叠加要在固定毫秒内切干净旧曲——这些都算不出
 * 归一化进度 p 之外的信息，所以由引擎把它们一起传进来。
 *
 * 默认值是 120 BPM / 5 秒：单测与「没有拍点信息」的兜底都落在这上面。
 */
data class TransitionTiming(
    val beatMs: Float = 500f,
    val fadeMs: Long = 5_000L,
) {
    companion object {
        val DEFAULT = TransitionTiming()

        /** 拍长夹取：太短的拍（>200 BPM）会让门控密到混叠，太长则听不出节奏。 */
        fun safeBeatMs(value: Float): Float = if (value > 60f) value.coerceIn(200f, 1_500f) else 500f
    }
}

/**
 * 十种过渡模式的曲线。
 *
 * 为什么不能只靠「增益曲线」区分模式：等功率交叉在任何曲风下都是同一个听感，
 * 切换模式只会变成换名字。真正拉开差别的是**这四件事在各模式里怎么排**：
 * 增益怎么交、频谱怎么交、节奏怎么切、尾巴怎么留。
 *
 *  - [TransitionMode.CROSSFADE]：纯等功率，最通用。
 *  - [TransitionMode.AUTOMIX]：同样等功率，但窗口更长、强制整拍（差异在计划层）。
 *  - [TransitionMode.FILTER_SWEEP]：旧曲一路闷下去、新曲从高频亮出来。
 *  - [TransitionMode.FILTER_RISE]：[FILTER_SWEEP] 的镜像：旧曲变薄（高通爬升）、
 *    新曲从闷到全开（低通放开）。适合「旧曲要抽离、新曲要揭幕」的段落。
 *  - [TransitionMode.BASS_SWAP]：低频同一时刻只允许一路存在，中高频照常交叉。
 *  - [TransitionMode.ECHO_OUT]：旧曲在延迟反馈里被「推远」，新曲干净进场。
 *  - [TransitionMode.GATE]：旧曲按 1/8 拍通断、占空比越收越窄（trance gate），
 *    新曲稍早满音量。是最「有编排感」的一种。
 *  - [TransitionMode.DROP]：两路在拍点同时满功率叠放，到切口才把旧曲抽掉。
 *    真正的「双曲 drop」，调性冲突与否则交给用户选曲。
 *  - [TransitionMode.SPIN_DOWN]：旧曲同时降速降调 + 低通下扫，黑胶停转。
 *  - [TransitionMode.CUT]：线性快速切换，引擎用 30 ms 窗口执行，听感是「硬切但不爆音」。
 *
 * 所有频率都用对数扫频：人耳对频率的感知是对数的，线性扫会在低频段「一下冲过去」。
 */
object TransitionFxCurve {

    /** 扫频下限：再低就接近直流，滤波器会拖长尾音。 */
    const val MIN_HZ = 20f

    /** 扫频上限：20 kHz 覆盖绝大多数输出设备。 */
    const val MAX_HZ = 20_000f

    /** 滤波扫频的终点：低于它的内容基本只剩低频轰鸣。 */
    private const val SWEEP_FLOOR_HZ = 300f

    /**
     * 扫频时**旧曲**低通的终点。
     *
     * 比 [SWEEP_FLOOR_HZ] 高：300 Hz 会把中频也一起削掉，交叉中段两路各只剩半个频段，
     * 听感就是「过渡时音乐突然变薄、变小」。抬到 800 Hz 后旧曲仍留住人声基频与鼓身，
     * 与新曲的高频段有足够重叠。
     */
    private const val SWEEP_OUT_FLOOR_HZ = 800f

    /**
     * 扫频时**新曲**高通的起点。
     *
     * 比 [SWEEP_FLOOR_HZ] 低：新曲一进来就带上大部分低频，中段才不会出现
     * 「旧曲没高频、新曲没低频」的空洞。
     */
    private const val SWEEP_IN_START_HZ = 150f

    /** 反向扫频时旧曲的终点：只剩齿音与镲片，听起来「被抽薄」。 */
    private const val RISE_CEIL_HZ = 1_600f

    /** 反向扫频时新曲的起点：先只放出中低频，人声与鼓会「从糊到清」。 */
    private const val RISE_FLOOR_HZ = 700f

    /** 低频交换的分界：250 Hz 以上算中高频。 */
    private const val BASS_SPLIT_HZ = 250f

    /** 残响推远的湿声上限：再高会把新曲也糊掉。 */
    private const val ECHO_MAX_WET = 0.42f

    /** 门控占空比的终点：0.45 仍能听出通断，但不会把旧曲切成「漏气」的细条。 */
    private const val GATE_MIN_DUTY = 0.45f

    /** 门沿的平滑时长。太短会「咔」，太长会变成颤音。 */
    private const val GATE_EDGE_MS = 7f

    /** 双曲叠加的平台电平：两路各 0.72，功率和 1.04，既不塌也不炸。 */
    private const val DROP_LEVEL = 0.72f

    /** 双曲叠加的入场冲刺占整窗的比例：新曲在拍点「砸」进来。 */
    private const val DROP_ENTER = 0.06f

    /** 双曲叠加抽掉旧曲的时长：与硬切同源，30 ms 刚好吃不出渐变。 */
    private const val DROP_CUT_MS = 30f

    /** 减速刹车的终点倍率：0.55 已明显「拖住」，再低 Sonic 的音质会露馅。 */
    private const val SPIN_MIN_SPEED = 0.55f

    fun at(
        mode: TransitionMode,
        progress: Float,
        timing: TransitionTiming = TransitionTiming.DEFAULT,
    ): TransitionFx {
        val p = progress.coerceIn(0f, 1f)
        return when (mode) {
            // AUTO 正常不会走到这里（引擎会先解析成具体模式）；兜底按等功率处理，
            // 万一某条路径漏了解析，听感也只是退化，不会静音或炸音。
            TransitionMode.AUTO,
            TransitionMode.CROSSFADE,
            TransitionMode.AUTOMIX,
            -> TransitionFx(
                outGain = equalPowerOut(p),
                inGain = equalPowerIn(p),
            )

            TransitionMode.FILTER_SWEEP -> TransitionFx(
                outGain = equalPowerOut(p),
                inGain = equalPowerIn(p),
                // 旧曲：全开 → 只剩低中频。新曲：中低频起步 → 全开。
                // 两端刻意留出重叠区（见 SWEEP_OUT_FLOOR_HZ / SWEEP_IN_START_HZ）：
                // 频谱完全互补时合成能量会掉下去，听感就是「过渡时变小」。
                outFilter = if (p <= 0f) FilterSpec.NONE
                else FilterSpec.lowPass(sweep(MAX_HZ, SWEEP_OUT_FLOOR_HZ, p)),
                inFilter = if (p >= 1f) FilterSpec.NONE
                else FilterSpec.highPass(sweep(SWEEP_IN_START_HZ, MAX_HZ, p)),
            )

            TransitionMode.FILTER_RISE -> TransitionFx(
                outGain = equalPowerOut(p),
                inGain = equalPowerIn(p),
                // 旧曲：全频 → 只剩 1.6 kHz 以上（越来越薄，像被抽走）。
                outFilter = if (p <= 0f) FilterSpec.NONE
                else FilterSpec.highPass(sweep(MIN_HZ, RISE_CEIL_HZ, p)),
                // 新曲：700 Hz 以下起步 → 全开（从闷到清晰，像幕布拉开）。
                inFilter = if (p >= 1f) FilterSpec.NONE
                else FilterSpec.lowPass(sweep(RISE_FLOOR_HZ, MAX_HZ, p)),
            )

            TransitionMode.BASS_SWAP -> {
                // 交接必须在时间上**重叠**：旧曲晚一点交出低频、新曲早一点拿到低频，
                // 中间才有那么一段两路都有低频。若按同一个 handover 对称升降，
                // 中点会变成「两路都是 135 Hz 高通」——低频被一起抽掉，
                // 听感是低音突然消失、整体变小。
                val outHandover = smoothstep(0.40f, 1f, p)
                val inHandover = smoothstep(0f, 0.60f, p)
                TransitionFx(
                    outGain = equalPowerOut(p),
                    inGain = equalPowerIn(p),
                    outFilter = if (outHandover <= 0f) FilterSpec.NONE
                    else FilterSpec.highPass(MIN_HZ + (BASS_SPLIT_HZ - MIN_HZ) * outHandover),
                    inFilter = if (inHandover >= 1f) FilterSpec.NONE
                    else FilterSpec.highPass(BASS_SPLIT_HZ - (BASS_SPLIT_HZ - MIN_HZ) * inHandover),
                )
            }

            TransitionMode.ECHO_OUT -> {
                // 干声比等功率更早退（把空间让给回声），湿声在中段达到最大、
                // 结尾再收回 0：旧实例 stop 之后不会再有多余尾巴被硬切断。
                val dryTail = 1f - 0.45f * smoothstep(0.55f, 1f, p)
                TransitionFx(
                    outGain = equalPowerOut(p) * dryTail,
                    inGain = equalPowerIn(p),
                    outEcho = ECHO_MAX_WET * smoothstep(0.08f, 0.4f, p) *
                        (1f - smoothstep(0.86f, 1f, p)),
                )
            }

            TransitionMode.GATE -> {
                val beat = TransitionTiming.safeBeatMs(timing.beatMs)
                val fade = timing.fadeMs.coerceAtLeast(1L)
                // 一个周期 = 半拍（1/8 音符）。上限 64 个周期：再密就是噪声，
                // 而且 16 ms 一次的控制率也跟不上。
                val cycles = (fade * 2f / beat).coerceIn(2f, 64f)
                val x = p * cycles
                val frac = x - floor(x)
                val duty = 1f - (1f - GATE_MIN_DUTY) * p
                // 门沿宽度换算到「周期内相位」：GATE_EDGE_MS / 周期毫秒。
                val edge = min(0.45f * duty, GATE_EDGE_MS / (beat * 0.5f))
                val gate = if (p <= 0f) 1f else min(
                    smoothstep(0f, edge, frac),
                    1f - smoothstep(duty, duty + edge, frac),
                )
                TransitionFx(
                    outGain = equalPowerOut(p) * gate,
                    // 新曲稍早满：门控把旧曲切碎的段落里，新曲必须撑住整体能量。
                    inGain = sin(min(1f, p * 1.25f) * PI_OVER_2),
                )
            }

            TransitionMode.DROP -> {
                val fade = timing.fadeMs.coerceAtLeast(1L)
                val enter = smoothstep(0f, DROP_ENTER, p)
                // 切口位置：距终点 30 ms，理论上与硬切听感一致。
                val cutP = (1f - DROP_CUT_MS / fade).coerceIn(0.80f, 0.995f)
                val level = 1f - (1f - DROP_LEVEL) * enter
                if (p >= 1f) {
                    TransitionFx(outGain = 0f, inGain = 1f)
                } else if (p <= cutP) {
                    TransitionFx(outGain = level, inGain = DROP_LEVEL * enter)
                } else {
                    val k = ((p - cutP) / (1f - cutP)).coerceIn(0f, 1f)
                    TransitionFx(
                        outGain = level * (1f - k),
                        inGain = DROP_LEVEL * enter + (1f - DROP_LEVEL * enter) * k,
                    )
                }
            }

            TransitionMode.SPIN_DOWN -> TransitionFx(
                outGain = equalPowerOut(p),
                inGain = equalPowerIn(p),
                // 音高随速度一起掉（引擎把 outSpeed 同时当 speed 与 pitch），
                // 再叠一层低通：黑胶停转时高频先消失。
                outFilter = if (p <= 0f) FilterSpec.NONE
                else FilterSpec.lowPass(sweep(MAX_HZ, SWEEP_FLOOR_HZ, p)),
                // 二次曲线：前段几乎不掉速，后段「刹得住」，听感更像真的被手按住。
                // 最后一步归位到 1：此时旧曲增益已为 0，听不出来，但能兜住
                // 「引擎漏复位」——否则下一首会继承 0.55 倍速。
                outSpeed = if (p >= 1f) 1f
                else 1f - (1f - SPIN_MIN_SPEED) * p * p,
            )

            TransitionMode.CUT -> TransitionFx(
                // 线性而非等功率：这段只有 30 ms，听感是「切」，
                // 等功率的 0.707 中点反而会让切换瞬间有个小凸起。
                outGain = 1f - p,
                inGain = p,
            )
        }
    }

    /**
     * 等功率交叉，但把「新曲接棒」的**时间**提前。
     *
     * 纯 `sin(p·π/2)` / `cos(p·π/2)` 在 p=0.25 时新曲只有 0.38（-8.4 dB）：旧曲还在
     * 0.92，掩蔽效应下新曲几乎听不见，主观上就是「过渡一半了新歌才出来」——这是
     * 用户反馈的「过渡时下一首音量很小」。但直接抬高 inGain 会破坏功率守恒
     * （中段整体变响）。
     *
     * 所以弯折的是**进度**而不是幅度：θ = warp(p)·π/2，仍取 sin/cos，
     * 于是 sin²+cos² ≡ 1 严格成立（总功率全程恒定），但交叉点从 p=0.5
     * 提前到约 p=0.44，新曲在 p=0.25 就能到 0.45（+1.5 dB）。
     * 端点 warp(0)=0、warp(1)=1，首尾仍然干净。
     */
    private fun equalPowerOut(p: Float): Float = cos(warp(p) * PI_OVER_2)

    private fun equalPowerIn(p: Float): Float = sin(warp(p) * PI_OVER_2)

    /** 进度弯折：<1 的指数让曲线在 0..1 上凸起，交叉点前移。 */
    private fun warp(p: Float): Float = p.coerceIn(0f, 1f).pow(IN_CURVE_EXP)

    /** 对数扫频：低频段变化慢、高频段变化快，听感上更「均匀」。 */
    private fun sweep(fromHz: Float, toHz: Float, p: Float): Float {
        val a = ln(fromHz.coerceIn(MIN_HZ, MAX_HZ))
        val b = ln(toHz.coerceIn(MIN_HZ, MAX_HZ))
        return exp(a + (b - a) * p).coerceIn(MIN_HZ, MAX_HZ)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private const val PI_OVER_2 = (Math.PI / 2).toFloat()

    /** 新曲淡入曲线的指数（见 [equalPowerIn]）。小于 1 = 更早抬起。 */
    private const val IN_CURVE_EXP = 0.85f
}
