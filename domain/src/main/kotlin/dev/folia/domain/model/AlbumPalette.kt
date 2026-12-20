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
}
