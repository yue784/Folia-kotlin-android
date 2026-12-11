package dev.folia.domain.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * 把 Beat This! 模型的逐帧 logit 变成一份 [BeatGrid] 的纯函数集合。
 *
 * 全部是「进 FloatArray、出 List<Long>」，不依赖 Android / ORT，可在 JVM 单测里
 * 用合成 logits 验证。模型只给「每一帧是不是拍点」的强度，不给拍号、不给小节，
 * 这些都要在这里从峰值序列里推断。
 *
 * 帧时间轴与模型严格对齐：第 i 帧代表 `i × FRAME_MS`（20 ms，hop 441 @ 22050 Hz）。
 */
object BeatPeakPicker {

    /** 模型固定 50 fps：hop=441 @ 22050 Hz。改这个常量等于换模型契约。 */
    const val FRAME_MS: Float = 20f

    /** logit 低于此值不算拍（模型输出未过 sigmoid，0 是分界）。 */
    private const val LOGIT_THRESHOLD = 0f

    /** 局部极大的搜索半径（帧）：±3 帧 = ±60 ms，覆盖峰值定位误差。 */
    private const val PEAK_RADIUS = 3

    /** 相距不超过 1 帧的两个峰合并（同一次击打的抖动）。 */
    private const val MERGE_FRAMES = 1

    /**
     * 从逐帧 logit 里挑峰值帧下标。
     *
     * 判据与 P0 实验的 `run_beat_test.py` 完全一致：
     *  1) logit > 0；
     *  2) 是 ±3 帧窗口内的最大值；
     *  3) 与上一个已选峰相距 > 1 帧。
     *
     * @param logits 长度等于帧数；值越大越可能是拍点。
     * @return 峰值所在的帧下标，升序。
     */
    fun pickPeaks(logits: FloatArray): List<Int> {
        if (logits.isEmpty()) return emptyList()
        val out = ArrayList<Int>(logits.size / 4)
        for (i in logits.indices) {
            if (logits[i] <= LOGIT_THRESHOLD) continue
            val lo = max(0, i - PEAK_RADIUS)
            val hi = min(logits.size, i + PEAK_RADIUS + 1)
            var isMax = true
            var k = lo
            while (k < hi) {
                if (logits[k] > logits[i]) { isMax = false; break }
                k++
            }
            if (!isMax) continue
            // 平顶（相邻相等）取靠后的那个，保证与参考脚本一致。
            if (out.isNotEmpty() && i - out[out.lastIndex] <= MERGE_FRAMES) {
                if (logits[i] > logits[out[out.lastIndex]]) out[out.lastIndex] = i
                continue
            }
            out.add(i)
        }
        return out
    }

    /** 帧下标 → 毫秒（取帧中心）。 */
    fun frameToMs(frame: Int): Long = (frame * FRAME_MS).roundToLong().coerceAtLeast(0L)

    /** 峰值帧下标 → 毫秒列表。 */
    fun peaksToMs(peaks: List<Int>): List<Long> = peaks.map { frameToMs(it) }

    /**
     * 把重拍吸附到最近的逐拍点上。
     *
     * 模型的 downbeat 与 beat 是两路独立 logit，峰值可能相差一帧；直接当子集会出现
     * 「重拍不在拍网格里」，过渡对齐时 `lowerBound` 就找不到。这里把每个 downbeat
     * 归到最近的 beat（半拍内才吸，超过就丢弃——那多半是误检）。
     */
    fun snapDownbeats(downbeatMs: List<Long>, beatsMs: List<Long>): List<Long> {
        if (beatsMs.isEmpty()) return emptyList()
        val beatPeriod = medianInterval(beatsMs)
        val maxSnap = (beatPeriod * 0.5f).coerceAtLeast(FRAME_MS * 2)
        val out = ArrayList<Long>(downbeatMs.size)
        for (d in downbeatMs) {
            val nearest = nearestAtOrNull(beatsMs, d) ?: continue
            if (abs(nearest - d) <= maxSnap) out.add(nearest)
        }
        return out.distinct().sorted()
    }

    /**
     * 从逐拍间隔推断拍号。
     *
     * 做法：统计「强拍（downbeat）之间的间隔折合几拍」。3/4 → 每 3 拍一个重拍，
     * 4/4 → 每 4 拍。用中位数抗漏检。落在 2/3/4/5 附近才算，否则判未知（0），
     * 让消费端退回 4/4 假设或 BeatTracker。
     */
    fun inferMeter(beatsMs: List<Long>, downbeatsMs: List<Long>): Int {
        if (beatsMs.size < 4 || downbeatsMs.size < 2) return 0
        val beatPeriod = medianInterval(beatsMs)
        if (beatPeriod <= 0f) return 0
        val barIntervals = ArrayList<Float>()
        for (i in 1 until downbeatsMs.size) {
            val delta = downbeatsMs[i] - downbeatsMs[i - 1]
            if (delta > 0) barIntervals.add(delta / beatPeriod)
        }
        if (barIntervals.isEmpty()) return 0
        val bars = barIntervals.sorted()[barIntervals.size / 2]
        val nearest = bars.roundToLong().toInt()
        return if (nearest in 2..7 && abs(bars - nearest) <= 0.35f) nearest else 0
    }

    /**
     * 置信度：0..1。综合两个信号——
     *  1) 拍间隔的规律性（相邻间隔的相对标准差，越小越可信）；
     *  2) 峰值数量（太少说明检测失败）。
     *
     * 不做峰值强度统计：模型 logit 的绝对量级随归一化变化，跨曲不可比；
     * 而「间隔是否规整」是拍点正确性的直接体现，且对变速曲也成立（逐段看）。
     */
    fun confidence(beatsMs: List<Long>): Float {
        if (beatsMs.size < 8) return 0f
        val intervals = ArrayList<Float>(beatsMs.size - 1)
        for (i in 1 until beatsMs.size) {
            val d = (beatsMs[i] - beatsMs[i - 1]).toFloat()
            if (d > 0f) intervals.add(d)
        }
        if (intervals.size < 6) return 0f
        val mean = intervals.sum() / intervals.size
        if (mean <= 0f) return 0f
        val variance = intervals.sumOf { ((it - mean) * (it - mean)).toDouble() }.toFloat() / intervals.size
        val cv = kotlin.math.sqrt(variance) / mean  // 变异系数
        // cv=0 → 1.0；cv>=0.5 → 0。再按拍数给一个软门槛（8 拍约 0.5，60 拍约 1.0）。
        val regularity = (1f - (cv / 0.5f)).coerceIn(0f, 1f)
        val coverage = ((beatsMs.size - 8).toFloat() / 52f).coerceIn(0f, 1f)
        return (regularity * (0.7f + 0.3f * coverage)).coerceIn(0f, 1f)
    }

    /**
     * 一次分窗推理结果的拼接：丢掉接缝附近的重复拍。
     *
     * 相邻窗重叠 [overlapFrames] 帧，重叠区会被推理两次。拼接时按「先到者」保留：
     * 每个窗只保留输出中 `[keepFrom, frames)` 区间的峰，左边界之前的由上一窗负责。
     * 这样不会重复，也不漏——尾窗不足长时由调用方补零到 [windowFrames]。
     *
     * @param windowPeaks 每个窗的峰值帧下标（窗内坐标）。
     * @param windowStarts 每个窗在整首时间轴上的起始帧。
     * @param overlapFrames 重叠帧数（含首尾补零）。
     */
    fun joinWindows(
        windowPeaks: List<List<Int>>,
        windowStarts: List<Int>,
        overlapFrames: Int,
    ): List<Long> {
        if (windowPeaks.size != windowStarts.size) return emptyList()
        val half = overlapFrames / 2
        val out = ArrayList<Long>()
        for (w in windowPeaks.indices) {
            val peaks = windowPeaks[w]
            val start = windowStarts[w]
            val keepFrom = if (w == 0) 0 else half
            for (p in peaks) {
                if (p < keepFrom) continue
                val globalFrame = start + p
                val ms = frameToMs(globalFrame)
                if (out.isEmpty() || ms - out[out.lastIndex] > FRAME_MS) out.add(ms)
            }
        }
        return out
    }

    /** 中位间隔（毫秒的浮点），用于拍号与吸附半径估计。 */
    private fun medianInterval(values: List<Long>): Float {
        if (values.size < 2) return 0f
        val d = ArrayList<Float>(values.size - 1)
        for (i in 1 until values.size) {
            val gap = (values[i] - values[i - 1]).toFloat()
            if (gap > 0f) d.add(gap)
        }
        if (d.isEmpty()) return 0f
        d.sort()
        return d[d.size / 2]
    }

    /** 有序列表里离 [target] 最近的元素；空列表返回 null。 */
    private fun nearestAtOrNull(sorted: List<Long>, target: Long): Long? {
        if (sorted.isEmpty()) return null
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < target) lo = mid + 1 else hi = mid
        }
        val upper = sorted.getOrNull(lo)
        val lower = sorted.getOrNull(lo - 1)
        return when {
            lower == null -> upper
            upper == null -> lower
            target - lower <= upper - target -> lower
            else -> upper
        }
    }
}
