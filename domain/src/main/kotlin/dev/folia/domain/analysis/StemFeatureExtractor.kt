package dev.folia.domain.analysis

import kotlin.math.sqrt

/**
 * 从 SCNet 输出的**频谱**里直接提特征，不经过 iSTFT。
 *
 * 这是整条链路的核心取舍：模型吐的是 `[1, 16, 2049, 476]` 的复数谱，
 * 常规做法要 iSTFT 回 4 条波形、再对波形算能量。但我们要的只是「鼓点在哪、
 * 人声多响、低频有没有」——这些在频域直接算就行，省掉 4 条 11 秒 WAV 的
 * 反变换与内存（约 3.4 MB/段 × 4 轨，后台任务里这个量级很容易被系统杀掉）。
 *
 * 通道布局（模型契约）：
 * ```
 * index = ((stem * 2 + channel) * 2 + (0=re, 1=im)) * (bins * frames) + bin * frames + frame
 * stem 顺序：0=drums, 1=bass, 2=other, 3=vocals
 * ```
 * 所以每个 stem 占 4 个平面（L_re, L_im, R_re, R_im），只取 L 声道就够——
 * 分离模型对左右声道的估计几乎一致，取单声道能把计算量减半。
 */
class StemFeatureExtractor(
    private val sampleRate: Int = 44100,
    private val nFft: Int = 4096,
    private val hop: Int = 1024,
    private val frames: Int = FRAMES_PER_SEGMENT,
) {

    /** 段内检出的一个鼓点。`tMs` 是**段内相对时间**，由调用方加上段偏移。 */
    data class Onset(val tMs: Long, val strength: Float, val kind: Int = DrumHit.KIND_UNKNOWN)

    /**
     * 一段（11 秒）的分析结果。
     *
     * [vocalEnergy] 与 [bassLowEnergy] 都是**逐帧**的（476 点），
     * 不是逐秒——跨段合并后再降采样到逐秒，可以在重叠区做正确加权，
     * 而不会因为先降采样再把边界拼出台阶。
     */
    data class Segment(
        val onsets: List<Onset>,
        val vocalEnergy: FloatArray,
        val bassLowEnergy: FloatArray,
    ) {
        // data class 带数组必须手写 equals/hashCode，否则比对的是引用。
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Segment) return false
            return onsets == other.onsets &&
                vocalEnergy.contentEquals(other.vocalEnergy) &&
                bassLowEnergy.contentEquals(other.bassLowEnergy)
        }

        override fun hashCode(): Int {
            var result = onsets.hashCode()
            result = 31 * result + vocalEnergy.contentHashCode()
            result = 31 * result + bassLowEnergy.contentHashCode()
            return result
        }
    }

    init {
        require(nFft > 0 && (nFft and (nFft - 1)) == 0)
        require(frames > 0)
    }

    private val bins = nFft / 2 + 1
    private val planeSize = bins * frames

    /** 每帧的时长（毫秒）。帧率约 43 Hz，一帧 23.2 ms。 */
    private val frameMs = hop * 1000.0 / sampleRate
    private val minGapFrames = (MIN_GAP_MS / frameMs).toInt().coerceAtLeast(1)

    /**
     * 贝斯判定的上限频率。250 Hz 以下基本只有贝斯与底鼓，
     * 再高就会把人声低频、吉他低音弦算进来。
     */
    private val bassBinLimit = (BASS_MAX_HZ * nFft / sampleRate).toInt().coerceIn(1, bins - 1)

    /**
     * 鼓点三带的 bin 边界：底鼓 / 军鼓 / 踩镲。
     *
     * 与 Web 侧 `drumHitPicking.ts` 的 KICK_MAX_HZ / SNARE_MAX_HZ / HAT_MIN_HZ 逐字一致，
     * **包括 4000–6000 Hz 那段不属于任何一带的空档**：军鼓的高频泛音以前被算进踩镲，
     * 鼓面会偏弱、偏碎。改这里就要同步改那边（Web 有对账测试）。
     */
    private val kickMaxBin = (KICK_MAX_HZ * nFft / sampleRate).toInt().coerceIn(1, bins - 1)
    // 先把每条边界夹到合法 bin，再保证三带单调不减。不能写成 coerceIn(prev + 1, bins - 1)：
    // 低采样率下（如单测的 8kHz，Nyquist 仅 4kHz）HAT_MIN_HZ 超出 Nyquist，会出现下限 > 上限而抛异常。
    private val snareMaxBin = (SNARE_MAX_HZ * nFft / sampleRate).toInt().coerceIn(1, bins - 1).coerceAtLeast(kickMaxBin)
    private val hatMinBin = (HAT_MIN_HZ * nFft / sampleRate).toInt().coerceIn(1, bins - 1).coerceAtLeast(snareMaxBin)

    fun extract(stemsSpec: FloatArray): Segment {
        require(stemsSpec.size >= STEM_COUNT * 4 * planeSize) {
            "频谱长度不足：${stemsSpec.size} < ${STEM_COUNT * 4 * planeSize}"
        }

        val drumEnergy = energyEnvelope(stemsSpec, STEM_DRUMS)
        val vocalEnergy = energyEnvelope(stemsSpec, STEM_VOCALS)
        val bassLow = bandEnergy(stemsSpec, STEM_BASS, 0, bassBinLimit)
        // 鼓 stem 的三条频带：只用来给已检出的鼓点分类，不参与「有没有鼓点」的判定。
        val kick = bandEnergy(stemsSpec, STEM_DRUMS, 0, kickMaxBin)
        val snare = bandEnergy(stemsSpec, STEM_DRUMS, kickMaxBin, snareMaxBin)
        val hat = bandEnergy(stemsSpec, STEM_DRUMS, hatMinBin, bins)

        return Segment(
            onsets = detectOnsets(drumEnergy, kick, snare, hat),
            vocalEnergy = vocalEnergy,
            bassLowEnergy = bassLow,
        )
    }

    /**
     * 某个 stem 的逐帧总能量：对幅度谱（不是功率谱）求和。
     *
     * 用幅度而不是平方：鼓点的「起音」是幅度上的陡增，平方会把强帧的权重
     * 放得过大，弱拍（hi-hat、轻击）会被完全压掉，检出率明显变差。
     */
    private fun energyEnvelope(spec: FloatArray, stem: Int): FloatArray {
        val base = stem * 4 * planeSize // L_re 平面起点（channel 0）
        val imagBase = base + planeSize // L_im 平面
        val out = FloatArray(frames)
        var frame = 0
        while (frame < frames) {
            var sum = 0.0
            var bin = 0
            while (bin < bins) {
                val at = bin * frames + frame
                val re = spec[base + at]
                val im = spec[imagBase + at]
                sum += sqrt((re * re + im * im).toDouble())
                bin++
            }
            out[frame] = sum.toFloat()
            frame++
        }
        return out
    }

    /** 只累加 `[fromBin, toBin)` 频段的能量，用于判断低频活跃度。 */
    private fun bandEnergy(spec: FloatArray, stem: Int, fromBin: Int, toBin: Int): FloatArray {
        val base = stem * 4 * planeSize
        val imagBase = base + planeSize
        val out = FloatArray(frames)
        var frame = 0
        while (frame < frames) {
            var sum = 0.0
            var bin = fromBin
            while (bin < toBin) {
                val at = bin * frames + frame
                val re = spec[base + at]
                val im = spec[imagBase + at]
                sum += sqrt((re * re + im * im).toDouble())
                bin++
            }
            out[frame] = sum.toFloat()
            frame++
        }
        return out
    }

    /**
     * spectral flux 峰值检测。
     *
     * 三步：
     *  1. **正向差分**（`max(0, E[t] - E[t-1])`）：只看能量上升，鼓点消失的那一帧不该算。
     *  2. **按段内最大值归一化**：不同歌曲、不同段落的绝对能量差一个数量级，
     *     用固定阈值必然在这首灵、在那首失灵。
     *  3. **峰值 + 最小间隔**：`flux[t]` 必须不小于左右邻居，且距离上一个点至少
     *     [MIN_GAP_MS]。没有这个约束，一次鼓击的衰减尾巴会被切成 3-4 个假点。
     */
    private fun detectOnsets(
        energy: FloatArray,
        kick: FloatArray,
        snare: FloatArray,
        hat: FloatArray,
    ): List<Onset> {
        if (energy.size < 2) return emptyList()

        val flux = FloatArray(energy.size)
        var maxFlux = 0f
        for (t in 1 until energy.size) {
            val delta = energy[t] - energy[t - 1]
            if (delta > 0f) {
                flux[t] = delta
                if (delta > maxFlux) maxFlux = delta
            }
        }
        if (maxFlux <= 0f) return emptyList()

        // 三带各算一条归一化上升曲线：分类时比较「这一帧哪条带涨得最凶」，
        // 用各自的最大值归一，避免低频天然能量大就永远判成底鼓。
        val kickFlux = normalizedFlux(kick)
        val snareFlux = normalizedFlux(snare)
        val hatFlux = normalizedFlux(hat)

        val out = ArrayList<Onset>(32)
        var lastFrame = Int.MIN_VALUE / 2
        for (t in 1 until energy.size - 1) {
            val value = flux[t] / maxFlux
            if (value < MIN_STRENGTH) continue
            if (flux[t] < flux[t - 1] || flux[t] < flux[t + 1]) continue
            if (t - lastFrame < minGapFrames) continue
            out.add(
                Onset(
                    tMs = (t * frameMs).toLong(),
                    strength = value.coerceIn(0f, 1f),
                    kind = classify(kickFlux[t], snareFlux[t], hatFlux[t]),
                ),
            )
            lastFrame = t
        }
        return out
    }

    /** 三带上升里最强的那条带；三条都没涨（不该发生，峰必然来自某处）记未知。 */
    private fun classify(kick: Float, snare: Float, hat: Float): Int = when {
        kick >= snare && kick >= hat && kick > 0f -> DrumHit.KIND_KICK
        snare >= hat && snare > 0f -> DrumHit.KIND_SNARE
        hat > 0f -> DrumHit.KIND_HAT
        else -> DrumHit.KIND_UNKNOWN
    }

    /** 正向差分，再按全段最大值归一化（0..1）。 */
    private fun normalizedFlux(energy: FloatArray): FloatArray {
        val out = FloatArray(energy.size)
        var max = 0f
        for (t in 1 until energy.size) {
            val delta = energy[t] - energy[t - 1]
            if (delta > 0f) {
                out[t] = delta
                if (delta > max) max = delta
            }
        }
        if (max > 0f) for (t in out.indices) out[t] /= max
        return out
    }

    companion object {
        /** 模型固定要求的帧数（11 秒 @ hop 1024，padded 到 476）。 */
        const val FRAMES_PER_SEGMENT = 476

        /** 鼓 / 贝斯 / 其他 / 人声 —— 模型输出的 stem 顺序。 */
        const val STEM_DRUMS = 0
        const val STEM_BASS = 1
        const val STEM_OTHER = 2
        const val STEM_VOCALS = 3
        const val STEM_COUNT = 4

        /** 归一化后的最小强度：低于这个值的「上升」基本都是噪声。 */
        const val MIN_STRENGTH = 0.15f

        /**
         * 两个鼓点之间至少间隔 50 ms。
         *
         * 人类打击乐的最快连续击打大约 20 Hz（50 ms），比这更密的「点」
         * 在同一次击打的衰减里，属于误检。
         */
        const val MIN_GAP_MS = 50.0

        /** 贝斯判定上限。 */
        const val BASS_MAX_HZ = 250f

        /**
         * 鼓点三带边界。与 Web `drumHitPicking.ts` / Android `DrumBandEdges.kt` 同一组数，
         * 中间 4000–6000 Hz 是刻意留的空档（军鼓泛音与踩镲的分界）。
         */
        const val KICK_MAX_HZ = 150f
        const val SNARE_MAX_HZ = 4000f
        const val HAT_MIN_HZ = 6000f
    }
}
