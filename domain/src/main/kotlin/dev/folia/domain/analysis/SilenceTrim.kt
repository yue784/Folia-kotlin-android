package dev.folia.domain.analysis

import kotlin.math.roundToInt

/**
 * 一首歌首尾的静音长度（毫秒）。
 *
 * 为什么需要它：很多曲目在正式内容前后各带一段数字静音（母带留白、转码补齐、
 * 专辑连轨的间隙）。直接做等功率交叉淡化时，旧曲的淡出全落在静音上、新曲的淡入
 * 也全落在静音上，听感变成「先空一段，再半音量冒出」——比硬切还差。先测出这段静音
 * 并在过渡时跳过，两首的**有声部分**才能真正叠在一起。
 *
 * [analyzed] 区分「测过、确实没有静音」与「还没测过」：前者可以放心用 0，
 * 后者必须退化成不裁剪。没有这个标志，旧数据（加静音检测之前分析的）会把所有歌
 * 都当成 0 静音，等于功能对存量曲库完全不生效，而且查不出原因。
 */
data class SilenceTrim(
    val headMs: Long = 0L,
    val tailMs: Long = 0L,
    val analyzed: Boolean = false,
) {
    val hasTrim: Boolean get() = analyzed && (headMs > 0L || tailMs > 0L)

    companion object {
        /** 未分析 / 不做裁剪。 */
        val NONE = SilenceTrim()
    }
}

/**
 * 流式静音边界探测器。
 *
 * 只接收「每帧全带 RMS」，不保留整轨包络：3 分钟曲目约 1.5 万帧，存下来每首几十 KB，
 * 而分析可能同时跑多首。首尾边界用两个标量（首个有声帧、最后一个有声帧）就能表达，
 * 内存是常数，正好嵌进 [LightweightAnalyzer] 已有的逐帧扫描里，零额外解码。
 *
 * 判定规则：
 *  - 一帧 RMS 低于 [silenceRms] 记为静音；
 *  - 开头必须连续 [DEFAULT_CONFIRM_MS] 的有声才确认起点，并把起点回溯到这段连续有声
 *    的第一帧——避免把单个过零点/咔哒声当成人声起点；
 *  - 结尾取「最后一个有声帧的结束时刻」到音频末尾的距离。
 *
 * 保守策略：整首没有可确认的有声段、或首尾静音加起来超过 70%（有效内容不足 30%），
 * 一律返回 [SilenceTrim.NONE]。宁可不动，也不要把一首正常的歌裁坏。
 */
class SilenceBoundaryTracker(
    private val hopMs: Float,
    private val silenceRms: Float = DEFAULT_SILENCE_RMS,
    confirmMs: Float = DEFAULT_CONFIRM_MS,
) {
    private val confirmFrames: Int = (confirmMs / hopMs).roundToInt().coerceAtLeast(1)

    private var frameIndex = 0

    /** 起点确认前，连续有声帧的计数。 */
    private var run = 0

    /** 首个「确认有声」段的起始帧；-1 表示还没找到。 */
    private var headFrame = -1

    /** 最后一个有声帧的下标；-1 表示还没出现过有声帧。 */
    private var lastActiveFrame = -1

    fun accept(rms: Float) {
        val active = rms >= silenceRms
        if (active) {
            lastActiveFrame = frameIndex
            if (headFrame < 0) {
                run += 1
                if (run >= confirmFrames) headFrame = frameIndex - run + 1
            }
        } else if (headFrame < 0) {
            // 起点还没确认：遇到静音就把连续计数清零；确认之后 run 不再参与判断。
            run = 0
        }
        frameIndex += 1
    }

    /**
     * @param durationMs 音频总时长。<= 0 时按已喂入的帧数估算（容器没写时长时兜底）。
     */
    fun finish(durationMs: Long): SilenceTrim {
        if (frameIndex <= 0 || headFrame < 0 || lastActiveFrame < 0) return SilenceTrim.NONE
        val totalMs = if (durationMs > 0L) durationMs.toFloat() else frameIndex * hopMs
        val head = (headFrame * hopMs).coerceIn(0f, totalMs)
        val tail = (totalMs - (lastActiveFrame + 1) * hopMs).coerceIn(0f, totalMs)
        // 首尾静音合计超过 70%：多半是整首近乎静音（或分析出错），不裁。
        if (head + tail > totalMs * MAX_TRIM_RATIO) return SilenceTrim.NONE
        return SilenceTrim(headMs = head.toLong(), tailMs = tail.toLong(), analyzed = true)
    }

    companion object {
        /** -48 dBFS ≈ 0.004。数字静音通常在 -90 dB 以下，模拟底噪也多在 -60 dB 以下。 */
        const val DEFAULT_SILENCE_RMS = 0.004f

        /** 连续这么久有声才确认起点。 */
        const val DEFAULT_CONFIRM_MS = 80f

        /** 首尾静音合计超过总长的这个比例，判为「不可信」，不做裁剪。 */
        private const val MAX_TRIM_RATIO = 0.7f
    }
}
