package dev.folia.domain.lyrics.tempera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 封面代表色提取（上游 `utils/colorPalette.ts` 的 `extractRepresentativeColorsFromPixels`）。
 *
 * 上游先用 50×50 画布读像素，再走「量化直方图 → 加权中位切分 → 按权重取平均」。
 * 这里只收像素数组，解码/缩放由 app 层完成（domain 不依赖 Android Bitmap）。
 * 像素格式为 ARGB（Android `Bitmap.getPixels`），透明像素（alpha < 128）跳过。
 */
object TemperaColorExtractor {

    private const val QUANTIZATION_SHIFT = 4
    private const val MIN_ALPHA = 128

    private data class WeightedColor(
        var r: Double,
        var g: Double,
        var b: Double,
        var weight: Double,
    )

    private class ColorBucket(
        val colors: List<WeightedColor>,
        val weight: Double,
    )

    private fun channelRange(colors: List<WeightedColor>, channel: Int): Double {
        var minValue = 255.0
        var maxValue = 0.0
        for (color in colors) {
            val value = when (channel) {
                0 -> color.r
                1 -> color.g
                else -> color.b
            }
            if (value < minValue) minValue = value
            if (value > maxValue) maxValue = value
        }
        return maxValue - minValue
    }

    private fun splitBucket(bucket: ColorBucket): Pair<ColorBucket, ColorBucket>? {
        if (bucket.colors.size < 2) return null
        val ranges = doubleArrayOf(
            channelRange(bucket.colors, 0),
            channelRange(bucket.colors, 1),
            channelRange(bucket.colors, 2),
        )
        var channel = 0
        for (candidate in intArrayOf(1, 2)) {
            if (ranges[candidate] > ranges[channel]) channel = candidate
        }
        val sorted = bucket.colors.sortedBy { color ->
            when (channel) {
                0 -> color.r
                1 -> color.g
                else -> color.b
            }
        }
        val midpoint = bucket.weight / 2
        var accumulated = 0.0
        var splitIndex = 1
        for (index in 0 until sorted.size - 1) {
            accumulated += sorted[index].weight
            splitIndex = index + 1
            if (accumulated >= midpoint) break
        }
        val left = sorted.subList(0, splitIndex).toList()
        val right = sorted.subList(splitIndex, sorted.size).toList()
        return ColorBucket(left, left.sumOf { it.weight }) to ColorBucket(right, right.sumOf { it.weight })
    }

    private fun averageBucket(bucket: ColorBucket): WeightedColor {
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (color in bucket.colors) {
            r += color.r * color.weight
            g += color.g * color.weight
            b += color.b * color.weight
        }
        return WeightedColor(
            r = if (bucket.weight > 0) (r / bucket.weight).roundToInt().toDouble() else 0.0,
            g = if (bucket.weight > 0) (g / bucket.weight).roundToInt().toDouble() else 0.0,
            b = if (bucket.weight > 0) (b / bucket.weight).roundToInt().toDouble() else 0.0,
            weight = bucket.weight,
        )
    }

    private fun toHex(color: WeightedColor): String {
        val r = color.r.roundToInt().coerceIn(0, 255)
        val g = color.g.roundToInt().coerceIn(0, 255)
        val b = color.b.roundToInt().coerceIn(0, 255)
        return "#${r.toString(16).padStart(2, '0')}${g.toString(16).padStart(2, '0')}${b.toString(16).padStart(2, '0')}"
    }

    fun extractFromPixels(argbPixels: IntArray, count: Int = 5): List<String> {
        if (count <= 0 || argbPixels.isEmpty()) return emptyList()
        val histogram = LinkedHashMap<Int, WeightedColor>()
        for (pixel in argbPixels) {
            val a = (pixel ushr 24) and 0xFF
            if (a < MIN_ALPHA) continue
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            val key = ((r ushr QUANTIZATION_SHIFT) shl 8) or
                ((g ushr QUANTIZATION_SHIFT) shl 4) or
                (b ushr QUANTIZATION_SHIFT)
            val existing = histogram[key]
            if (existing != null) {
                existing.r += r
                existing.g += g
                existing.b += b
                existing.weight += 1
            } else {
                histogram[key] = WeightedColor(r.toDouble(), g.toDouble(), b.toDouble(), 1.0)
            }
        }
        val colors = histogram.values.map { color ->
            WeightedColor(
                r = (color.r / color.weight).roundToInt().toDouble(),
                g = (color.g / color.weight).roundToInt().toDouble(),
                b = (color.b / color.weight).roundToInt().toDouble(),
                weight = color.weight,
            )
        }
        if (colors.isEmpty()) return emptyList()

        val buckets = ArrayList<ColorBucket>()
        buckets += ColorBucket(colors, colors.sumOf { it.weight })
        while (buckets.size < min(count, colors.size)) {
            var bucketIndex = -1
            var bestScore = -1.0
            for (index in buckets.indices) {
                val bucket = buckets[index]
                if (bucket.colors.size < 2) continue
                val widestRange = max(
                    max(channelRange(bucket.colors, 0), channelRange(bucket.colors, 1)),
                    channelRange(bucket.colors, 2),
                )
                val score = widestRange * sqrt(bucket.weight)
                if (score > bestScore) {
                    bestScore = score
                    bucketIndex = index
                }
            }
            if (bucketIndex < 0) break
            val split = splitBucket(buckets[bucketIndex]) ?: break
            buckets.removeAt(bucketIndex)
            buckets.add(bucketIndex, split.first)
            buckets.add(bucketIndex + 1, split.second)
        }
        return buckets
            .map { averageBucket(it) }
            .sortedByDescending { it.weight }
            .map { toHex(it) }
    }
}
