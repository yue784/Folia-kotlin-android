package dev.folia.domain.analysis

import kotlin.math.max
import kotlin.math.sqrt

/**
 * 曲目段落粗分（INTRO / 主歌 / 副歌 / 桥 / 尾奏 的低成本近似）。
 *
 * 刻意**不做**语义标签（不猜“这是副歌”）：那需要结构化的训练数据，猜错会让视效在
 * 该亮的时候暗下去，比没有更糟。这里只存「这一段有多满」——[level] 是相对响度，
 * 消费端（律动视效、将来的过渡编排）自己决定拿它做多强的明暗。
 *
 * [level] 是**曲内归一化**的：整首都很安静的民谣与整首都很炸的电子，
 * 副歌都接近 1，前奏都接近 0。这样同一套增益曲线在两种曲子上表现一致。
 */
data class TrackSection(
    val startMs: Long,
    val endMs: Long,
    val level: Float,
    val tag: SectionTag = SectionTag.MID,
)

/** 段落的粗档位：只按相对响度分三档，够做“安静段压暗”这类编排。 */
enum class SectionTag {
    LOW,
    MID,
    HIGH;

    companion object {
        fun of(level: Float): SectionTag = when {
            level < 0.40f -> LOW
            level < 0.78f -> MID
            else -> HIGH
        }
    }
}

/**
 * 整轨能量包络的流式收集器：解码回调里每 [bucketMs] 攒一个 RMS。
 *
 * 为什么在流式解码里顺手算，而不是再解一遍整轨：轻量分析本来就要把每个样本过一遍
 * （BPM / 静音 / VAD），这里只多两次乘加，内存是一首 5 分钟曲子约 600 个 float。
 * 段落分割因此**不依赖**模型开关，也不吃整轨 PCM 的内存。
 */
class EnergyEnvelopeCollector(
    private val sampleRate: Int,
    private val bucketMs: Long = SectionAnalyzer.BUCKET_MS,
) {
    private val bucketSamples: Int =
        ((sampleRate.toLong() * bucketMs) / 1000L).toInt().coerceAtLeast(1)

    private val levels = ArrayList<Float>(1024)
    private var sumSquares = 0.0
    private var filled = 0

    fun accept(samples: FloatArray, offset: Int, count: Int) {
        var i = offset
        val end = offset + count
        while (i < end) {
            val s = samples[i]
            sumSquares += s * s
            filled++
            if (filled == bucketSamples) {
                levels.add((sqrt(sumSquares / filled)).toFloat())
                sumSquares = 0.0
                filled = 0
            }
            i++
        }
    }

    /** 尾部不足一个桶的残余也算一段，短歌不会被截掉结尾。 */
    fun finish(): FloatArray {
        if (filled > 0) {
            levels.add((sqrt(sumSquares / filled)).toFloat())
            sumSquares = 0.0
            filled = 0
        }
        val out = FloatArray(levels.size)
        for (i in levels.indices) out[i] = levels[i]
        return out
    }
}

/**
 * 从能量包络里切段落：归一化 → 平滑 → 求“能量抬升”的新息峰 → 合并过短段。
 *
 * 这是结构分析的**便宜版本**（O(n)，n = 段数级别，不是自相似矩阵的 O(n²)）。
 * 它抓得住“进副歌 / 掉回主歌 / 尾奏淡出”这类台阶，抓不住“同一响度但编曲换了”。
 * 对这个 App 的用途（明暗编排）已经够；真要更细，替换本类即可，接口不变。
 */
object SectionAnalyzer {

    /** 能量桶长度。0.5 s 足够分辨段落，又不会让 5 分钟曲子产生上千个点。 */
    const val BUCKET_MS = 500L

    /** 太短的曲子（不足 8 个桶 = 4 s）不切段，整首给一个中档。 */
    private const val MIN_BUCKETS = 8

    /** 一段至少 10 s：短于此的“段落”多半是编曲里的过门，不是结构。 */
    private const val MIN_SECTION_MS = 10_000L

    /** 新息的下限：低于它说明整首能量本来就很平，切了也是噪声。 */
    private const val MIN_NOVELTY = 0.055f

    /** 最多保留多少段：再多视效也表达不出来，反而每几秒就换一次亮度。 */
    private const val MAX_SECTIONS = 16

    fun analyze(
        envelope: FloatArray,
        bucketMs: Long = BUCKET_MS,
        totalMs: Long = 0L,
    ): List<TrackSection> {
        if (envelope.isEmpty()) return emptyList()
        val duration = if (totalMs > 0) totalMs else envelope.size * bucketMs
        if (envelope.size < MIN_BUCKETS) {
            return listOf(TrackSection(0L, duration, 0.5f, SectionTag.of(0.5f)))
        }

        val norm = normalize(envelope)
        val smooth = movingAverage(norm)

        // 新息：相对 1 s 前的抬升。只取正向，掉下去的位置由下一段自己的起点表达。
        val novelty = FloatArray(smooth.size)
        for (i in 2 until smooth.size) {
            novelty[i] = max(0f, smooth[i] - smooth[i - 2])
        }

        var mean = 0.0
        for (v in novelty) mean += v
        mean /= novelty.size
        var variance = 0.0
        for (v in novelty) {
            val d = v - mean
            variance += d * d
        }
        val threshold = max((mean + sqrt(variance / novelty.size)).toFloat(), MIN_NOVELTY)

        val minBuckets = (MIN_SECTION_MS / bucketMs).toInt().coerceAtLeast(2)
        val cuts = ArrayList<Int>()
        var i = 2
        while (i < novelty.size - 1) {
            val v = novelty[i]
            if (v >= threshold && v >= novelty[i - 1] && v >= novelty[i + 1]) {
                val at = (i * bucketMs).coerceIn(0L, duration)
                val farEnough = cuts.isEmpty() || at - cuts.last() * bucketMs >= MIN_SECTION_MS
                if (farEnough) cuts.add(i)
                i += minBuckets
            } else {
                i++
            }
        }

        // 太多段：按新息强度留最强的若干个，再按时间顺序排回去。
        val kept = if (cuts.size <= MAX_SECTIONS) {
            cuts
        } else {
            cuts.sortedByDescending { novelty[it] }.take(MAX_SECTIONS).sorted()
        }

        val bounds = ArrayList<Long>(kept.size + 2)
        bounds.add(0L)
        kept.forEach { bounds.add((it * bucketMs).coerceIn(0L, duration)) }
        bounds.add(duration)

        val out = ArrayList<TrackSection>(bounds.size - 1)
        for (k in 0 until bounds.size - 1) {
            val start = bounds[k]
            val end = bounds[k + 1]
            if (end <= start) continue
            val level = averageLevel(smooth, bucketMs, start, end)
            out.add(TrackSection(start, end, level, SectionTag.of(level)))
        }
        return out.ifEmpty { listOf(TrackSection(0L, duration, 0.5f, SectionTag.of(0.5f))) }
    }

    /** 10/90 分位归一化：单个爆音不会把整首压成一条平线，整首安静也不会全黑。 */
    private fun normalize(envelope: FloatArray): FloatArray {
        val sorted = envelope.copyOf()
        sorted.sort()
        val p10 = sorted[(sorted.size * 0.10f).toInt().coerceIn(0, sorted.lastIndex)]
        val p90 = sorted[(sorted.size * 0.90f).toInt().coerceIn(0, sorted.lastIndex)]
        val span = (p90 - p10).coerceAtLeast(1e-4f)
        return FloatArray(envelope.size) { ((envelope[it] - p10) / span).coerceIn(0f, 1f) }
    }

    private fun movingAverage(values: FloatArray): FloatArray {
        val out = FloatArray(values.size)
        for (i in values.indices) {
            var sum = 0f
            var n = 0
            for (k in -1..1) {
                val j = i + k
                if (j in values.indices) {
                    sum += values[j]
                    n++
                }
            }
            out[i] = sum / n
        }
        return out
    }

    private fun averageLevel(smooth: FloatArray, bucketMs: Long, startMs: Long, endMs: Long): Float {
        val from = (startMs / bucketMs).toInt().coerceIn(0, smooth.lastIndex)
        val to = (endMs / bucketMs).toInt().coerceIn(from, smooth.lastIndex)
        var sum = 0f
        for (i in from..to) sum += smooth[i]
        return (sum / (to - from + 1)).coerceIn(0f, 1f)
    }
}
