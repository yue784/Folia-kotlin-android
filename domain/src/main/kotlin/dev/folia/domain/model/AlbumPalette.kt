package dev.folia.domain.model

import kotlin.math.abs

/**
 * 封面取色（自动主题）—— 契约 23 号外观组：`auto_switch_song_theme` / `auto_generate_song_theme` /
 * `theme_generation_source = cover` / `prefer_custom_theme`。
 *
 * 纯整数运算：输入是一张封面缩略图的 ARGB 像素，输出一个能当强调色用的 hex。
 * 不依赖 Android 的 Palette 库（那会引入 View 体系），也不做任何绘制。
 *
 * ## 为什么不是「出现最多的颜色」
 * 封面里占比最大的常是黑边、白底、肤色渐变。直接取众数会得到一片灰。
 * 这里按「饱和度 × 中段亮度」加权投票：越鲜艳、越不像纯黑纯白，票越重。
 * 全部像素都没有可用颜色时返回 null——调用方保持原主题，而不是退回一个难看的灰。
 */
object AlbumPalette {

    /** 低于这个饱和度的颜色不参选（灰阶封面不生成主题）。 */
    const val MIN_SATURATION = 0.16

    /** 亮度两端各去掉一截：纯黑阴影与过曝高光都不代表封面。 */
    const val MIN_LIGHTNESS = 0.10
    const val MAX_LIGHTNESS = 0.92

    /** 强调色与页面底色的最低对比度（WCAG 大字号/图形 3:1）。 */
    const val MIN_ACCENT_CONTRAST = 3.0

    /** 暗色 / 日光两套页面底色，用于对比度校正（与 FoliaTheme.MIDNIGHT / DAYLIGHT 一致）。 */
    private const val DARK_BG = "#09090B"
    private const val LIGHT_BG = "#F5F5F4"

    /**
     * 从像素里挑一个强调色。
     *
     * @param pixels ARGB（Android `Bitmap.getPixels` 的原样输出）
     * @param darkTheme 当前是否深色主题（决定把颜色往亮还是往暗推）
     * @return `#RRGGBB`；没有可用颜色时 null
     */
    fun extract(pixels: IntArray, darkTheme: Boolean): String? = extractMany(pixels, darkTheme, 1).firstOrNull()

    /**
     * 从封面像素提取最多 [count] 个互不近似的代表色（对应上游 `extractColors(coverUrl, n)`）：
     * 用于主题乐园的推荐色——封面颜色排在主题自身八色之前。
     */
    fun extractMany(pixels: IntArray, darkTheme: Boolean, count: Int = 4): List<String> {
        if (pixels.isEmpty() || count <= 0) return emptyList()
        val weight = FloatArray(4096)
        val sumR = LongArray(4096)
        val sumG = LongArray(4096)
        val sumB = LongArray(4096)
        val bucketCount = IntArray(4096)

        for (argb in pixels) {
            val a = (argb ushr 24) and 0xFF
            if (a < 128) continue
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            val (_, s, l) = ThemeColorMath.rgbToHsl(r shl 16 or (g shl 8) or b)
            if (s < MIN_SATURATION || l < MIN_LIGHTNESS || l > MAX_LIGHTNESS) continue
            val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            val midness = 1.0 - abs(l - 0.5) * 2.0
            weight[bucket] += (s * 0.72 + midness * 0.28).toFloat()
            sumR[bucket] += r.toLong()
            sumG[bucket] += g.toLong()
            sumB[bucket] += b.toLong()
            bucketCount[bucket]++
        }

        data class Candidate(val r: Int, val g: Int, val b: Int, val weight: Float)

        val candidates = weight.indices
            .filter { bucketCount[it] > 0 && weight[it] > 0f }
            .sortedByDescending { weight[it] }
            .map { index ->
                val n = bucketCount[index].toLong()
                Candidate(
                    r = (sumR[index] / n).toInt(),
                    g = (sumG[index] / n).toInt(),
                    b = (sumB[index] / n).toInt(),
                    weight = weight[index],
                )
            }

        val picked = ArrayList<Candidate>()
        // 颜色差异阈值（RGB 每通道 0..255 的欧氏距离平方根）：太近的桶视为同一色。
        val minDistance = 56.0
        for (candidate in candidates) {
            if (picked.size >= count) break
            val tooClose = picked.any { existing ->
                val dr = (existing.r - candidate.r).toDouble()
                val dg = (existing.g - candidate.g).toDouble()
                val db = (existing.b - candidate.b).toDouble()
                kotlin.math.sqrt(dr * dr + dg * dg + db * db) < minDistance
            }
            if (!tooClose) picked += candidate
        }

        return picked.map { candidate ->
            val raw = "#%02X%02X%02X".format(candidate.r, candidate.g, candidate.b)
            ThemeColorMath.adjustLightnessForContrast(
                color = raw,
                bg = if (darkTheme) DARK_BG else LIGHT_BG,
                minRatio = MIN_ACCENT_CONTRAST,
            ).uppercase()
        }
    }

    // ---------------------------------------------------------------------------------------
    // 上游 `extractThemeColorsFromPixels`（OKLab 分箱 + k-means + 面积×彩度×明度评分）
    // ---------------------------------------------------------------------------------------

    private data class LabCluster(val l: Double, val a: Double, val b: Double, val weight: Double)

    private fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
        val progress = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return progress * progress * (3 - 2 * progress)
    }

    private fun labDistance(x: LabCluster, y: LabCluster): Double {
        val dl = x.l - y.l
        val da = x.a - y.a
        val db = x.b - y.b
        return kotlin.math.sqrt(dl * dl + da * da + db * db)
    }

    private fun binPixels(pixels: IntArray): List<LabCluster> {
        data class Sum(var l: Double = 0.0, var a: Double = 0.0, var b: Double = 0.0, var weight: Double = 0.0)
        val bins = LinkedHashMap<String, Sum>()
        for (argb in pixels) {
            if (((argb ushr 24) and 0xFF) < 128) continue
            val lch = ThemeColorMath.rgbToOklch(argb)
            val rad = Math.toRadians(lch.h)
            val a = lch.c * kotlin.math.cos(rad)
            val b = lch.c * kotlin.math.sin(rad)
            val key = "${Math.round(lch.l / 0.04)}:${Math.round(a / 0.025)}:${Math.round(b / 0.025)}"
            val sum = bins.getOrPut(key) { Sum() }
            sum.l += lch.l
            sum.a += a
            sum.b += b
            sum.weight += 1.0
        }
        return bins.values.map { sum ->
            LabCluster(sum.l / sum.weight, sum.a / sum.weight, sum.b / sum.weight, sum.weight)
        }
    }

    private fun clusterBins(bins: List<LabCluster>, clusterCount: Int): List<LabCluster> {
        val centers = ArrayList<LabCluster>()
        centers += bins.maxByOrNull { it.weight } ?: return emptyList()
        while (centers.size < clusterCount) {
            var next: LabCluster? = null
            var nextScore = 0.0
            for (bin in bins) {
                val nearest = centers.minOf { labDistance(bin, it) }
                val score = bin.weight * nearest * nearest
                if (score > nextScore) {
                    nextScore = score
                    next = bin
                }
            }
            if (next == null) break
            centers += next
        }
        var clusters: List<LabCluster> = emptyList()
        repeat(8) {
            val sums = centers.map { doubleArrayOf(0.0, 0.0, 0.0, 0.0) }
            for (bin in bins) {
                var nearestIndex = 0
                var nearestDistance = Double.POSITIVE_INFINITY
                centers.forEachIndexed { index, center ->
                    val distance = labDistance(bin, center)
                    if (distance < nearestDistance) {
                        nearestDistance = distance
                        nearestIndex = index
                    }
                }
                sums[nearestIndex][0] += bin.l * bin.weight
                sums[nearestIndex][1] += bin.a * bin.weight
                sums[nearestIndex][2] += bin.b * bin.weight
                sums[nearestIndex][3] += bin.weight
            }
            clusters = sums.filter { it[3] > 0.0 }.map { sum ->
                LabCluster(sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3], sum[3])
            }
            centers.clear()
            centers += clusters
        }
        return clusters
    }

    private fun scoreCluster(cluster: LabCluster, totalWeight: Double): Double {
        val share = cluster.weight / totalWeight
        val area = kotlin.math.sqrt(share) * (0.1 + 0.9 * smoothstep(0.004, 0.03, share))
        val chroma = 0.2 + 0.8 * smoothstep(0.02, 0.13, kotlin.math.hypot(cluster.a, cluster.b))
        val l = (cluster.l - 0.62) / 0.42
        val lightness = 0.25 + 0.75 * maxOf(0.0, 1.0 - l * l)
        return area * chroma * lightness
    }

    private fun oklabToHex(cluster: LabCluster): String {
        val l_ = cluster.l + 0.3963377774 * cluster.a + 0.2158037573 * cluster.b
        val m_ = cluster.l - 0.1055613458 * cluster.a - 0.0638541728 * cluster.b
        val s_ = cluster.l - 0.0894841775 * cluster.a - 1.2914855480 * cluster.b
        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_
        val red = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val green = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val blue = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        fun channel(linear: Double): Int {
            val v = linear.coerceIn(0.0, 1.0)
            val srgb = if (v <= 0.0031308) v * 12.92 else 1.055 * Math.pow(v, 1.0 / 2.4) - 0.055
            return Math.round(srgb * 255.0).toInt().coerceIn(0, 255)
        }
        return "#%02x%02x%02x".format(channel(red), channel(green), channel(blue))
    }

    /**
     * 上游 `extractThemeColorsFromPixels`：封面身份色（最佳优先）。与 [extractMany] 不同，这里
     * **保留灰阶、不做对比度校正**，返回原始簇心颜色——对比度由 [BuiltinThemeGenerator] 在生成
     * 主题时统一求解，主题乐园的推荐色也应是封面的真实颜色。
     */
    fun extractThemeColors(pixels: IntArray, count: Int = 5): List<String> {
        if (count <= 0 || pixels.isEmpty()) return emptyList()
        val bins = binPixels(pixels)
        if (bins.isEmpty()) return emptyList()
        val clusters = clusterBins(bins, minOf(bins.size, maxOf(count + 3, 8)))
        if (clusters.isEmpty()) return emptyList()
        val totalWeight = clusters.sumOf { it.weight }
        val picked = ArrayList<LabCluster>()
        clusters
            .map { it to scoreCluster(it, totalWeight) }
            .sortedByDescending { it.second }
            .forEach { (cluster, _) ->
                if (picked.size >= count) return@forEach
                if (picked.all { labDistance(it, cluster) >= 0.06 }) picked += cluster
            }
        return picked.map(::oklabToHex)
    }
}
