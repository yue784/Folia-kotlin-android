package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 十段均衡 + 效果链 + 母带的信号流读数（只读）。
 *
 * 与 [dev.folia.domain.model.Prescription] 的分组和 DSP 引擎顺序一致，用来在界面上说明
 * 当前每一节实际处于什么状态；所有参数仍由滑杆编辑，不存在独立的"链路开关矩阵"。
 */
object AudioChain {

    enum class ChainStage(val title: String, val supporting: String) {
        PREAMP("前级", "ReplayGain 与前级增益，位于整条链之前"),
        EQ("十段均衡", "31 Hz ~ 16 kHz 固定十段，首尾搁架"),
        CUTOFF("截止滤波", "高通与低通，端点为真正旁路"),
        DRIVE("饱和", "响度匹配的 tanh 暖声"),

        CRUSH("位深压缩", "量化位数随滑杆从 16 bit 降到 4 bit"),
        WOW("抖晃", "0.7 Hz 抖动 + 6.8 Hz 颤动延迟调制"),
        WIDTH("立体声宽度", "0% 单声道 · 100% 原样 · 200% 反相扩展"),
        PUNCH("动态", "软拐点压缩与补偿增益"),
        SPACE("空间", "并行混响，干声随湿声轻微衰减"),
        NOISE("黑胶底噪", "带通嘶声与稀疏爆豆声"),
        MASTER("母带音色", "清晰度、响度补偿、交叉馈送与平衡"),
        LIMITER("限幅与输出", "峰值限幅、输出上限与 TPDF 抖动"),
    }

    data class StageState(
        val stage: ChainStage,
        val active: Boolean,
        val detail: String,
    )

    private const val EPS = 1e-3f

    fun stateOf(p: Prescription): List<StageState> {
        val on = p.enabled
        val e = p.effects
        val m = p.master
        fun db(v: Float): String = when {
            v > 0 -> "+%.1f dB".format(v)
            v < 0 -> "−%.1f dB".format(-v)
            else -> "0.0 dB"
        }
        fun pct(v: Float): String = "${(v * 100).roundToInt()}%"
        return listOf(
            StageState(
                ChainStage.PREAMP,
                on && (abs(m.preampDb) > EPS || abs(p.replayGainDb) > EPS),
                buildString {
                    append("前级 ").append(db(m.preampDb))
                    if (abs(p.replayGainDb) > EPS) append(" · RG ").append(db(p.replayGainDb))
                },
            ),
            StageState(
                ChainStage.EQ,
                on && p.gains.any { abs(it) > EPS },
                if (on) "${p.gains.count { abs(it) > EPS }} / ${ToneLimits.EQ_BANDS} 段偏离平直" else "十段平直",
            ),
            StageState(
                ChainStage.CUTOFF,
                on && (e.highpassHz > ToneLimits.HIGHPASS_NEUTRAL_HZ + 1f ||
                    e.lowpassHz < ToneLimits.LOWPASS_NEUTRAL_HZ - 1f),
                formatHz(e.highpassHz, ToneLimits.HIGHPASS_NEUTRAL_HZ) + " ~ " +
                    formatHz(e.lowpassHz, ToneLimits.LOWPASS_NEUTRAL_HZ),
            ),
            StageState(ChainStage.DRIVE, on && e.drive > EPS, pct(e.drive)),
            StageState(ChainStage.CRUSH, on && e.crush > EPS, pct(e.crush)),
            StageState(ChainStage.WOW, on && e.wow > EPS, pct(e.wow)),
            StageState(
                ChainStage.WIDTH,
                on && abs(e.width - ToneLimits.WIDTH_NEUTRAL) > EPS,
                "${(e.width * 100).roundToInt()}%",
            ),
            StageState(ChainStage.PUNCH, on && e.punch > EPS, pct(e.punch)),
            StageState(ChainStage.SPACE, on && e.space > EPS, pct(e.space)),
            StageState(ChainStage.NOISE, on && e.noise > EPS, pct(e.noise)),
            StageState(
                ChainStage.MASTER,
                on && (m.clarity > EPS || m.loudness > EPS || m.crossfeed > EPS || abs(m.balance) > EPS),
                "清晰度 ${pct(m.clarity)} · 响度 ${pct(m.loudness)} · 平衡 ${(m.balance * 100).roundToInt()}%",
            ),
            StageState(
                ChainStage.LIMITER,
                on && (m.limiterThresholdDb < -EPS || m.outputCeilingDb < -EPS || m.dither > EPS),
                buildString {
                    if (m.limiterThresholdDb < -EPS) append("限幅 ").append(db(m.limiterThresholdDb))
                    if (m.outputCeilingDb < -EPS) {
                        if (isNotEmpty()) append(" · ")
                        append("上限 ").append(db(m.outputCeilingDb))
                    }
                    if (m.dither > EPS) {
                        if (isNotEmpty()) append(" · ")
                        append("抖动 ${pct(m.dither)}")
                    }
                    if (isEmpty()) append("不额外限制")
                },
            ),
        )
    }

    private fun formatHz(hz: Float, neutral: Float): String = when {
        abs(hz - neutral) <= 1f -> "旁路"
        hz >= 1000f -> "%.1f kHz".format(hz / 1000f)
        else -> "${hz.roundToInt()} Hz"
    }
}
