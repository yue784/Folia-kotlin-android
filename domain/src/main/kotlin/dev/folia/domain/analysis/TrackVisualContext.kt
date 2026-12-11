package dev.folia.domain.analysis

/**
 * 当前播放曲目的「视效上下文」：律动条要用到的全部落库信息，一次性给齐。
 *
 * 之前这里只有一个节拍网格来源（`BeatGridSource`），后来段落、首尾静音、人声区间
 * 都要参与亮度计算，于是每个字段都单开一个 source 就变成了四个回调、四次查表。
 * 合成一个快照：引擎每 20 ms 只读这一份内存对象，不做 IO。
 *
 * 未分析 / 空窗期返回 [EMPTY]：消费端据此退回 FFT 启发式，而不是傻等。
 */
data class TrackVisualContext(
    val beatsMs: List<Long> = emptyList(),
    val downbeatsMs: List<Long> = emptyList(),
    /** 拍号（4 = 4/4）。0 表示模型没给出，消费端按 4 处理。 */
    val meter: Int = 0,
    /** 模型置信度 0..1；低置信度的网格只用来提示，不拿来做强拍强调。 */
    val confidence: Float = 0f,
    val source: BeatSource = BeatSource.NONE,
    val headSilenceMs: Long = 0L,
    val tailSilenceMs: Long = 0L,
    /** 首尾静音是否真的测过。false 时 [headSilenceMs]/[tailSilenceMs] 一律不可信。 */
    val silenceAnalyzed: Boolean = false,
    val vocalRanges: List<VocalRange> = emptyList(),
    val sections: List<TrackSection> = emptyList(),
    /** 总时长；0 = 未知。段落与尾部静音判断需要它。 */
    val durationMs: Long = 0L,
) {
    val hasBeat: Boolean get() = beatsMs.isNotEmpty()

    /** 有效拍号：模型没给就按 4/4，与 `inferMeter` 的默认一致。 */
    val effectiveMeter: Int get() = if (meter in 2..8) meter else 4

    val effectiveSource: BeatSource
        get() = if (hasBeat) source else BeatSource.NONE

    companion object {
        val EMPTY = TrackVisualContext()

        /**
         * 从拍点反推 BPM（中位间隔），与落库时同一套折半/加倍规则，保证视效与设置页显示一致。
         *
         * 少于 4 个拍点返回 0：两三个孤立的峰推不出稳定周期，拿它算相位只会乱闪。
         */
        fun bpmOf(beatsMs: List<Long>): Float {
            if (beatsMs.size < 4) return 0f
            val gaps = ArrayList<Float>(beatsMs.size - 1)
            for (i in 1 until beatsMs.size) {
                val d = (beatsMs[i] - beatsMs[i - 1]).toFloat()
                if (d > 0f) gaps.add(d)
            }
            if (gaps.isEmpty()) return 0f
            gaps.sort()
            val median = gaps[gaps.size / 2]
            if (median <= 0f) return 0f
            var bpm = 60_000f / median
            while (bpm > 190f) bpm /= 2f
            while (bpm < 55f) bpm *= 2f
            return bpm
        }
    }
}

/** 播放器给实时总线的上下文来源：只读内存快照，任何实现都不得在这里做 IO。 */
interface VisualContextSource {
    fun current(): TrackVisualContext

    companion object {
        val EMPTY = object : VisualContextSource {
            override fun current(): TrackVisualContext = TrackVisualContext.EMPTY
        }
    }
}
