package dev.folia.domain.lyrics.tune

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 调谐关键字着色用到的颜色数学（上游 `utils/colorMix.ts` + `utils/themeColorMath.ts` +
 * `utils/oklab.ts` 的子集，逐项对齐）。
 *
 * 单独成文件是为了不动既有的 [dev.folia.domain.model.ThemeColorMath]（它的方向阈值 0.5 与
 * 亮度分段 0.04045 与上游调谐实际用到的 `themeColorMath.ts` 版本不同：上游方向阈值 0.35、
 * 相对亮度分段 0.03928）。
 */
object TuneColorMath {

    /** sRGB 0..255 浮点通道（对齐上游 `parseColorChannels` 的结果，未取整）。 */
    data class Channels(val r: Double, val g: Double, val b: Double)

    /** 上游 `parseColorChannels`：支持 `#RGB`、`#RRGGBB`、`rgb()`/`rgba()`；其它返回 null。 */
    fun parseColorChannels(color: String): Channels? {
        val normalized = color.trim()
        if (normalized.isEmpty()) return null
        if (normalized.startsWith("#")) {
            val hex = normalized.substring(1)
            if (!hex.matches(Regex("[0-9a-fA-F]{3}|[0-9a-fA-F]{6}"))) return null
            return if (hex.length == 3) {
                Channels(
                    r = hex.substring(0, 1).repeat(2).toInt(16).toDouble(),
                    g = hex.substring(1, 2).repeat(2).toInt(16).toDouble(),
                    b = hex.substring(2, 3).repeat(2).toInt(16).toDouble(),
                )
            } else {
                Channels(
                    r = hex.substring(0, 2).toInt(16).toDouble(),
                    g = hex.substring(2, 4).toInt(16).toDouble(),
                    b = hex.substring(4, 6).toInt(16).toDouble(),
                )
            }
        }
        val rgbMatch = Regex("^rgba?\\(([^)]+)\\)$").matchEntire(normalized) ?: return null
        val parts = rgbMatch.groupValues[1].split(',').take(3).map { it.trim().toDoubleOrNull() ?: return null }
        if (parts.size < 3) return null
        return Channels(parts[0], parts[1], parts[2])
    }

    /** `rgb` 0..1 数组对应的 0xRRGGBB（上游 `keywords.ts` 的 `hex`）。 */
    fun hex(rgb: DoubleArray): Int {
        val r = TuneMath.jsRound(rgb[0] * 255.0)
        val g = TuneMath.jsRound(rgb[1] * 255.0)
        val b = TuneMath.jsRound(rgb[2] * 255.0)
        return ((r shl 16) or (g shl 8) or b) and 0xFFFFFF
    }

    fun hexOf(rgb: Channels): Int = hex(doubleArrayOf(rgb.r / 255.0, rgb.g / 255.0, rgb.b / 255.0))

    fun css(color: Int): String = "#%06x".format(color and 0xFFFFFF)

    private fun linear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun luminance(rgb: DoubleArray): Double =
        0.2126 * linear(rgb[0]) + 0.7152 * linear(rgb[1]) + 0.0722 * linear(rgb[2])

    fun contrast(a: DoubleArray, b: DoubleArray): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private const val MIN_CONTRAST = 3.0

    /** 颜色本身在纸色上够清晰就用它；否则沿 OKLCH 明度走到最近的可读色，保持色相与强度。 */
    fun readable(color: DoubleArray, paper: DoubleArray): DoubleArray {
        if (contrast(color, paper) >= MIN_CONTRAST) return color
        val oklch = hexToOklch(css(hex(color)))
        val adjusted = oklch ?: return color
        val adjustedStr = adjustOklchLightnessForContrast(oklch, css(hex(paper)), MIN_CONTRAST)
        val parsed = parseColorChannels(adjustedStr) ?: return color
        return doubleArrayOf(parsed.r / 255.0, parsed.g / 255.0, parsed.b / 255.0)
    }

    // ---- OKLab / OKLCH（上游 `oklab.ts`）----

    data class Oklab(val L: Double, val a: Double, val b: Double)
    data class Oklch(val L: Double, val C: Double, val h: Double)

    private const val GAMUT_EPSILON = 1e-4

    private fun toLinear(channel: Double): Double {
        val value = channel / 255.0
        return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }

    private fun fromLinear(value: Double): Double =
        255.0 * (if (value <= 0.0031308) value * 12.92 else 1.055 * value.pow(1.0 / 2.4) - 0.055)

    private fun linearFromOklab(lab: Oklab): DoubleArray {
        val l = (lab.L + 0.3963377774 * lab.a + 0.2158037573 * lab.b).pow(3)
        val m = (lab.L - 0.1055613458 * lab.a - 0.0638541728 * lab.b).pow(3)
        val s = (lab.L - 0.0894841775 * lab.a - 1.2914855480 * lab.b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun srgbToOklab(r: Double, g: Double, b: Double): Oklab {
        val red = toLinear(r)
        val green = toLinear(g)
        val blue = toLinear(b)
        val l = cbrt(0.4122214708 * red + 0.5363325363 * green + 0.0514459929 * blue)
        val m = cbrt(0.2119034982 * red + 0.6806995451 * green + 0.1073969566 * blue)
        val s = cbrt(0.0883024619 * red + 0.2817188376 * green + 0.6299787005 * blue)
        return Oklab(
            L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            b = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    private fun oklabToSrgb(lab: Oklab): DoubleArray {
        val lin = linearFromOklab(lab)
        return doubleArrayOf(
            fromLinear(TuneMath.clamp01(lin[0])),
            fromLinear(TuneMath.clamp01(lin[1])),
            fromLinear(TuneMath.clamp01(lin[2])),
        )
    }

    private fun oklabToOklch(lab: Oklab): Oklch {
        val hue = atan2(lab.b, lab.a) * 180 / Math.PI
        return Oklch(L = lab.L, C = sqrt(lab.a * lab.a + lab.b * lab.b), h = if (hue < 0) hue + 360 else hue)
    }

    private fun oklchToOklab(c: Oklch): Oklab {
        val rad = c.h * Math.PI / 180
        return Oklab(L = c.L, a = c.C * cos(rad), b = c.C * sin(rad))
    }

    private fun isInGamut(lab: Oklab): Boolean =
        linearFromOklab(lab).all { it >= -GAMUT_EPSILON && it <= 1.0 + GAMUT_EPSILON }

    private fun fitOklchToSrgb(color: Oklch): Oklch {
        val l = TuneMath.clamp01(color.L)
        val target = Oklch(L = l, C = max(0.0, color.C), h = color.h)
        if (isInGamut(oklchToOklab(target))) return target
        var low = 0.0
        var high = target.C
        for (step in 0 until 16) {
            val middle = (low + high) / 2
            if (isInGamut(oklchToOklab(Oklch(l, middle, color.h)))) low = middle else high = middle
        }
        return Oklch(L = l, C = low, h = color.h)
    }

    private fun rgbToHex(rgb: DoubleArray): String {
        fun ch(v: Double): Int = TuneMath.jsRound(v.coerceIn(0.0, 255.0))
        return "#%02x%02x%02x".format(ch(rgb[0]), ch(rgb[1]), ch(rgb[2]))
    }

    /** `oklchToHex`：sRGB 显示不了的色度收低（明度与色相保持）。 */
    fun oklchToHex(color: Oklch): String = rgbToHex(oklabToSrgb(oklchToOklab(fitOklchToSrgb(color))))

    /** 上游 `getRelativeLuminance`（`themeColorMath.ts`）：分段阈值 0.03928。 */
    fun relativeLuminanceHex(color: String): Double {
        val parsed = parseColorChannels(color) ?: return 0.0
        fun transform(channel: Double): Double {
            val normalized = channel / 255.0
            return if (normalized <= 0.03928) normalized / 12.92 else ((normalized + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * transform(parsed.r) + 0.7152 * transform(parsed.g) + 0.0722 * transform(parsed.b)
    }

    private fun contrastHex(foreground: String, background: String): Double {
        val a = relativeLuminanceHex(foreground)
        val b = relativeLuminanceHex(background)
        val lighter = max(a, b)
        val darker = min(a, b)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun hexToOklch(color: String): Oklch? {
        val parsed = parseColorChannels(color) ?: return null
        return oklabToOklch(
            srgbToOklab(
                TuneMath.jsRoundD(parsed.r.coerceIn(0.0, 255.0)),
                TuneMath.jsRoundD(parsed.g.coerceIn(0.0, 255.0)),
                TuneMath.jsRoundD(parsed.b.coerceIn(0.0, 255.0)),
            ),
        )
    }

    /** 上游 `adjustOklchLightnessForContrast`：方向由背景亮度 > 0.35 决定，step 0.01 最多 100 步。 */
    fun adjustOklchLightnessForContrast(
        color: Oklch,
        background: String,
        minRatio: Double,
        step: Double = 0.01,
        maxSteps: Int = 100,
    ): String {
        val direction = if (relativeLuminanceHex(background) > 0.35) -1 else 1
        var bestColor = oklchToHex(color)
        var bestRatio = contrastHex(bestColor, background)
        for (index in 0..maxSteps) {
            val lightness = TuneMath.clamp01(color.L + direction * step * index)
            val candidate = oklchToHex(color.copy(L = lightness))
            val ratio = contrastHex(candidate, background)
            if (ratio > bestRatio) {
                bestRatio = ratio
                bestColor = candidate
            }
            if (ratio >= minRatio) return candidate
            if (index > 0 && (lightness == 0.0 || lightness == 1.0)) break
        }
        return bestColor
    }
}
