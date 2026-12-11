package dev.folia.domain.analysis

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * 帧时间换算：分析按固定 hop 切帧，第 i 帧的「代表时间」是它中心。
 *
 * 用中心而不是起点，是因为一帧的能量集中在窗口中间；用起点会让所有 onset 系统性
 * 提前半帧（约 12 ms），叠加到歌词卡点上就是「字先亮、声后到」。
 */
internal class FrameClock(
    private val hopMs: Float,
    private val centerOffsetMs: Float,
) {
    fun timeMs(frame: Int): Long = (frame * hopMs + centerOffsetMs).toLong().coerceAtLeast(0L)
}

/**
 * 节拍与起音的纯函数集合。
 *
 * 全部输入是「每帧一个标量的包络」，不依赖音频格式、不依赖 Android，所以能在
 * 普通 JVM 单测里用合成信号验证（见 `LightweightAnalyzerTest`）。
 */
internal object BeatTracker {

    /** 检测到的节拍网格（毫秒）。 */
    data class Grid(
        val bpm: Float,
        val beatPeriodMs: Float,
        /** 第一个拍点的位置；可能大于一个周期（第一个拍不一定是音频开头）。 */
        val firstBeatMs: Float,
    )

    data class Peak(val frame: Int, val strength: Float)

    /** BPM 搜索范围。超出这个区间的「拍」对人耳已经不是拍，是噪声或二分音符。 */
    private const val MIN_BPM = 60f
    private const val MAX_BPM = 200f

    /** 拍点铺格的上限：防 [beatTimes] 在异常 BPM 下退化成百万级列表。 */
    private const val MAX_BEATS = 10_000

    /** 间隔直方图的范围：250 ms（240 BPM）到 1200 ms（50 BPM）。 */
    private const val MIN_INTERVAL_MS = 250f
    private const val MAX_INTERVAL_MS = 1200f

    /** 直方图分箱宽度。10 ms 对应 44.1k 下约 1.7 帧，足够覆盖帧量化的抖动。 */
    private const val BIN_MS = 10f

    /**
     * 估 BPM：先用**鼓点间隔直方图**，不行再退回自相关。
     *
     * 为什么主路径不是自相关：实测在严格周期的合成鼓点上，`lag=2T` 的归一化自相关
     * 反而比 `lag=T` 高 38%（分母 `n-lag` 变小 + 稀疏包络的偏置），于是稳定地报出
     * 半速。鼓点间隔直方图没有这个问题——主峰就是拍间隔，天然不会落到 2T 上。
     *
     * 直方图的代价是依赖 [pickPeaks] 的质量：鼓点稀疏或全是连击时会退化，那时再由
     * [estimateBpmByAutocorrelation] 兜底。
     */
    fun estimateBpm(envelope: FloatArray, frameRate: Float): Float {
        if (frameRate <= 0f || envelope.size < 16) return 0f
        val fromIntervals = estimateBpmFromIntervals(envelope, frameRate)
        if (fromIntervals > 0f) return fromIntervals
        return estimateBpmByAutocorrelation(envelope, frameRate)
    }

    /**
     * 鼓点间隔（IOI）直方图。
     *
     * 只统计相邻鼓点的间隔：更远的间隔（隔两拍、隔三拍）会把直方图摊平，反而认不出拍。
     * 取「达到主峰 60% 的最短间隔」，因为漏检比多检常见——漏一拍时表观间隔是 2T，
     * 而 T 仍然是主峰之一。
     */
    private fun estimateBpmFromIntervals(envelope: FloatArray, frameRate: Float): Float {
        val peaks = pickPeaks(envelope, frameRate)
        if (peaks.size < 5) return 0f

        val intervals = ArrayList<Float>(peaks.size)
        for (i in 1 until peaks.size) {
            val deltaMs = (peaks[i].frame - peaks[i - 1].frame) * 1000f / frameRate
            if (deltaMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS) intervals.add(deltaMs)
        }
        if (intervals.size < 4) return 0f

        val bins = IntArray((MAX_INTERVAL_MS / BIN_MS).toInt() + 2)
        for (delta in intervals) {
            bins[(delta / BIN_MS).toInt().coerceIn(0, bins.lastIndex)]++
        }
        // ±1 bin 平滑：真实间隔会在相邻两三个 bin 之间抖动。
        val smoothed = IntArray(bins.size)
        for (i in bins.indices) {
            var sum = bins[i]
            if (i > 0) sum += bins[i - 1]
            if (i < bins.lastIndex) sum += bins[i + 1]
            smoothed[i] = sum
        }

        var peakBin = -1
        var peakValue = 0
        for (i in smoothed.indices) {
            if (smoothed[i] > peakValue) {
                peakValue = smoothed[i]
                peakBin = i
            }
        }
        if (peakBin < 0 || peakValue < 2) return 0f

        val acceptance = peakValue * 0.6f
        var chosen = peakBin
        for (i in 1 until peakBin) {
            if (smoothed[i] < acceptance) continue
            if (smoothed[i] < smoothed[i - 1] || smoothed[i] < smoothed[i + 1]) continue
            chosen = i
            break
        }

        val center = chosen * BIN_MS
        val nearby = intervals.filter { kotlin.math.abs(it - center) <= BIN_MS * 1.5f }
        val periodMs = if (nearby.isEmpty()) center else nearby.average().toFloat()
        if (periodMs <= 0f) return 0f

        var bpm = 60000f / periodMs
        // 16 分音符鼓点会让主峰落在 4 分音符间隔上：折半/加倍回人耳能感知的拍区间。
        while (bpm > MAX_BPM) bpm /= 2f
        while (bpm < MIN_BPM) bpm *= 2f
        return bpm
    }

    /**
     * 自相关兜底。
     *
     * 半速 / 倍速的处理：自相关在 `lag` 与 `2*lag` 上都有峰，直接取全局最大会系统性地
     * 落到较慢的那个（因为 `2*lag` 叠了两次能量）。这里先做谐波累加（lag + 0.5·2lag +
     * 0.25·3lag），再从**最小 lag 往上**找一个达到全局最大 85% 的局部峰——即偏好更快
     * 的那个解释。
     */
    private fun estimateBpmByAutocorrelation(envelope: FloatArray, frameRate: Float): Float {
        val n = envelope.size
        if (n < 16) return 0f

        val mean = envelope.sum() / n
        val centered = FloatArray(n) { envelope[it] - mean }

        val minLag = (frameRate * 60f / MAX_BPM).toInt().coerceAtLeast(2)
        val maxLag = (frameRate * 60f / MIN_BPM).toInt().coerceAtMost(n / 2)
        if (minLag >= maxLag) return 0f

        // 需要 lag 的 3 倍参与谐波累加，一次性算到 3*maxLag（受信号长度限制）。
        val acfLimit = min(maxLag * 3, n - 1)
        val acf = FloatArray(acfLimit + 1)
        for (lag in 1..acfLimit) {
            var acc = 0f
            var count = 0
            var i = 0
            val end = n - lag
            while (i < end) {
                acc += centered[i] * centered[i + lag]
                count++
                i++
            }
            acf[lag] = if (count > 0) acc / count else 0f
        }

        val score = FloatArray(maxLag + 2)
        for (lag in minLag..maxLag) {
            var s = acf[lag]
            if (2 * lag <= acfLimit) s += 0.5f * acf[2 * lag]
            if (3 * lag <= acfLimit) s += 0.25f * acf[3 * lag]
            score[lag] = s
        }
        // 3 点平滑：抑制单个 lag 上的毛刺，避免把噪声尖峰当成周期。
        val smoothed = FloatArray(maxLag + 2)
        for (lag in minLag..maxLag) {
            val a = score[max(lag - 1, minLag)]
            val b = score[lag]
            val c = score[min(lag + 1, maxLag)]
            smoothed[lag] = (a + b + c) / 3f
        }

        var bestScore = 0f
        var bestLag = -1
        for (lag in minLag..maxLag) {
            if (smoothed[lag] > bestScore) {
                bestScore = smoothed[lag]
                bestLag = lag
            }
        }
        if (bestLag < 0 || bestScore <= 0f) return 0f

        val acceptance = bestScore * 0.85f
        for (lag in minLag + 1 until maxLag) {
            val value = smoothed[lag]
            if (value < acceptance) continue
            if (value < smoothed[lag - 1] || value < smoothed[lag + 1]) continue
            return 60f * frameRate / lag
        }
        return 60f * frameRate / bestLag
    }

    /**
     * 拍相位：在 [beatPeriodMs] 的周期里找「拍点落在哪」。
     *
     * 做法是把一个周期的所有起点都试一遍，累加该位置上的包络能量，取最高的一档。
     * 这比「取第一个强起音当拍点」稳：开头可能是弱起或前奏噪声。
     */
    fun estimateGrid(envelope: FloatArray, frameRate: Float, bpm: Float): Grid? {
        if (bpm <= 0f || envelope.isEmpty()) return null
        val periodFrames = frameRate * 60f / bpm
        if (periodFrames < 1f) return null

        val candidates = ceil(periodFrames).toInt().coerceAtLeast(1)
        var bestOffset = 0
        var bestSum = -1f
        for (offset in 0 until candidates) {
            var sum = 0f
            var pos = offset.toFloat()
            while (pos < envelope.size) {
                val idx = pos.toInt()
                if (idx < envelope.size) sum += envelope[idx]
                pos += periodFrames
            }
            if (sum > bestSum) {
                bestSum = sum
                bestOffset = offset
            }
        }
        val firstFrame = bestOffset.toFloat()
        return Grid(
            bpm = bpm,
            beatPeriodMs = 1000f * 60f / bpm,
            firstBeatMs = firstFrame * (1000f / frameRate),
        )
    }

    /** 从网格铺出全部拍点，直到 [durationMs]。 */
    fun beatTimes(grid: Grid, durationMs: Long): List<Long> {
        if (grid.beatPeriodMs <= 0f) return emptyList()
        val out = ArrayList<Long>(256)
        var t = grid.firstBeatMs
        // 相位搜索可能落在第一个周期之后；往前退回到 [0, period) 内的第一条。
        while (t - grid.beatPeriodMs >= 0f) t -= grid.beatPeriodMs
        var guard = 0
        while (t <= durationMs && guard < MAX_BEATS) {
            if (t >= 0f) out.add(t.toLong())
            t += grid.beatPeriodMs
            guard++
        }
        return out
    }

    /**
     * 重拍（小节第一拍）。当前只支持 4/4——流行/电子/摇滚的绝大多数。
     *
     * 做法：在 4 个「拍序号偏移」里选能量最高的一个。没有做真正的小节检测（那需要
     * 结构分析），所以 3/4 拍会整体偏移，但仍是**稳定**的偏移，对律动类视效影响不大。
     */
    fun downbeats(beatsMs: List<Long>, envelope: FloatArray, frameRate: Float): List<Long> {
        if (beatsMs.size < 4) return beatsMs.take(1)
        val hopMs = 1000f / frameRate
        var bestShift = 0
        var bestSum = -1f
        for (shift in 0 until 4) {
            var sum = 0f
            var i = shift
            while (i < beatsMs.size) {
                val frame = (beatsMs[i] / hopMs).toInt()
                if (frame in envelope.indices) sum += envelope[frame]
                i += 4
            }
            if (sum > bestSum) {
                bestSum = sum
                bestShift = shift
            }
        }
        return beatsMs.filterIndexed { index, _ -> index % 4 == bestShift }
    }

    /**
     * 起音点拾取：局部极大 + 自适应阈值 + 最小间隔。
     *
     * [frameRate] 用来把「秒」换算成帧数；[minIntervalMs] 是两次起音的最小间隔，
     * 60 ms 对应 250 BPM 的十六分音符——比这更密的「鼓点」在听感上已是连击噪声。
     */
    fun pickPeaks(
        envelope: FloatArray,
        frameRate: Float,
        minIntervalMs: Float = 60f,
    ): List<Peak> {
        if (envelope.isEmpty() || frameRate <= 0f) return emptyList()

        val prefix = DoubleArray(envelope.size + 1)
        for (i in envelope.indices) prefix[i + 1] = prefix[i] + envelope[i]
        val globalMean = (prefix[envelope.size] / envelope.size).toFloat()

        val half = (frameRate * 0.25f).toInt().coerceAtLeast(1)
        val minGapFrames = (frameRate * minIntervalMs / 1000f).toInt().coerceAtLeast(1)

        val peaks = ArrayList<Peak>(256)
        for (i in envelope.indices) {
            val lo = max(0, i - half)
            val hi = min(envelope.size, i + half + 1)
            val localMean = ((prefix[hi] - prefix[lo]) / (hi - lo)).toFloat()
            val threshold = localMean * 1.3f + globalMean * 0.1f
            if (envelope[i] < threshold) continue
            if (i > 0 && envelope[i] < envelope[i - 1]) continue
            if (i < envelope.lastIndex && envelope[i] < envelope[i + 1]) continue

            if (peaks.isNotEmpty() && i - peaks.last().frame < minGapFrames) {
                // 同一个起音的两次抖动：保留更强的那一帧。
                if (envelope[i] > envelope[peaks.last().frame]) {
                    peaks[peaks.lastIndex] = Peak(i, envelope[i])
                }
                continue
            }
            peaks.add(Peak(i, envelope[i]))
        }

        if (peaks.isEmpty()) return peaks
        // 强度归一：用 95 分位而不是最大值，避免单个爆音把所有鼓点压成 0.1。
        val sorted = peaks.map { it.strength }.sorted()
        val reference = sorted[((sorted.size - 1) * 0.95f).toInt()].coerceAtLeast(1e-6f)
        return peaks.map { Peak(it.frame, (it.strength / reference).coerceIn(0f, 1f)) }
    }
}

/**
 * 人声活动检测（粗粒度兜底）。
 *
 * 判据是「人声频带（300–3000 Hz）的能量相对自己近 1 秒的均值是否够高」，
 * 而不是绝对阈值：不同曲目的母带电平差 20 dB 很常见，绝对阈值必然一半失效。
 *
 * 这不是 Silero VAD 那种神经网络 VAD，只能回答「这一段有没有人在唱」，
 * 用来做「间奏时把歌词淡出」足够；精确到字仍要靠重型分离或逐字时间戳。
 */
internal object VadGate {

    private const val VOICE_BAND_HZ = 1000f
    private const val VOICE_BAND_Q = 0.6f
    private const val MERGE_GAP_MS = 300L
    private const val MIN_RANGE_MS = 300L

    fun ranges(
        bandRms: FloatArray,
        clock: FrameClock,
        frameRate: Float,
        durationMs: Long,
    ): List<VocalRange> {
        val n = bandRms.size
        if (n == 0 || frameRate <= 0f) return emptyList()

        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + bandRms[i]
        val window = (frameRate * 1.0f).toInt().coerceAtLeast(3)
        val globalMean = (prefix[n] / n).toFloat()

        val active = BooleanArray(n)
        for (i in 0 until n) {
            val lo = max(0, i - window / 2)
            val hi = min(n, i + window / 2 + 1)
            val localMean = ((prefix[hi] - prefix[lo]) / (hi - lo)).toFloat()
            val threshold = max(localMean * 0.75f, globalMean * 0.08f)
            active[i] = bandRms[i] >= threshold && bandRms[i] > MIN_ABSOLUTE_RMS
        }

        // 中值滤波（半径 2 帧）：去掉半个字的抖动，保留真正的进出。
        val filtered = BooleanArray(n)
        for (i in 0 until n) {
            var votes = 0
            for (k in max(0, i - 2)..min(n - 1, i + 2)) if (active[k]) votes++
            filtered[i] = votes >= 3
        }

        val raw = ArrayList<VocalRange>(32)
        var start = -1
        for (i in 0 until n) {
            if (filtered[i] && start < 0) start = i
            if (!filtered[i] && start >= 0) {
                raw.add(VocalRange(clock.timeMs(start), clock.timeMs(i)))
                start = -1
            }
        }
        if (start >= 0) raw.add(VocalRange(clock.timeMs(start), durationMs.coerceAtLeast(clock.timeMs(n - 1))))

        // 合并间隔很近的两段（换气、辅音造成的短暂「无声」）。
        val merged = ArrayList<VocalRange>(raw.size)
        for (range in raw) {
            val last = merged.lastOrNull()
            if (last != null && range.startMs - last.endMs <= MERGE_GAP_MS) {
                merged[merged.lastIndex] = last.copy(endMs = range.endMs)
            } else {
                merged.add(range)
            }
        }
        return merged.filter { it.durationMs >= MIN_RANGE_MS }
    }

    /** 低于这个 RMS 一律判为静音（-60 dBFS 量级），避免把底噪当人声。 */
    private const val MIN_ABSOLUTE_RMS = 0.001f

    /** 人声频带中心：男声基频到女声泛音的主要重叠区。 */
    val voiceBandHz: Float get() = VOICE_BAND_HZ
    val voiceBandQ: Float get() = VOICE_BAND_Q
}
