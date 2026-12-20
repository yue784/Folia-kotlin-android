package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 主题颜色算法（契约 17 号 §4.2，对齐 sonnet `themeColorMath.ts`）。
 *
 * 全部是纯函数，输入/输出为 `#RRGGBB` 字符串或 ARGB Int，可被 JVM 单测 100% 覆盖。
 * 只做“颜色怎么算”，不涉及任何 UI。
 */
object ThemeColorMath {

    // ---- 基础解析 ----

    /** `#RRGGBB` / `RRGGBB` / `#RGB` → 0xRRGGBB；非法返回 0。 */
    fun parse(hex: String): Int {
        val s = hex.trim().removePrefix("#")
        return when (s.length) {
            6 -> s.toIntOrNull(16) ?: 0
            3 -> {
                val r = s[0].digitToIntOrNull(16) ?: return 0
                val g = s[1].digitToIntOrNull(16) ?: return 0
                val b = s[2].digitToIntOrNull(16) ?: return 0
                (r * 17 shl 16) or (g * 17 shl 8) or (b * 17)
            }
            else -> 0
        }
    }

    /** 0xRRGGBB → `#RRGGBB`。 */
    fun toHex(rgb: Int): String = "#%06X".format(rgb and 0xFFFFFF)

    private fun red(rgb: Int) = (rgb shr 16) and 0xFF
    private fun green(rgb: Int) = (rgb shr 8) and 0xFF
    private fun blue(rgb: Int) = rgb and 0xFF

    private fun clamp01(v: Double) = v.coerceIn(0.0, 1.0)

    private fun pack(r: Double, g: Double, b: Double): Int {
        val ri = (clamp01(r) * 255.0).toInt()
        val gi = (clamp01(g) * 255.0).toInt()
        val bi = (clamp01(b) * 255.0).toInt()
        return (ri shl 16) or (gi shl 8) or bi
    }

    // ---- 线性 RGB 混合（对应 color-mix）----

    /** 线性 RGB 混合：amount=0 取 from，1 取 to。 */
    fun mixHex(from: String, to: String, amount: Float): String {
        val a = parse(from)
        val b = parse(to)
        val t = clamp01(amount.toDouble())
        val r = red(a) * (1 - t) + red(b) * t
        val g = green(a) * (1 - t) + green(b) * t
        val bl = blue(a) * (1 - t) + blue(b) * t
        return toHex((r.toInt() shl 16) or (g.toInt() shl 8) or bl.toInt())
    }

    // ---- 相对亮度 / 对比度（WCAG）----

    fun relativeLuminance(hex: String): Double {
        fun channel(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val rgb = parse(hex)
        return 0.2126 * channel(red(rgb)) + 0.7152 * channel(green(rgb)) + 0.0722 * channel(blue(rgb))
    }

    fun contrastRatio(fg: String, bg: String): Double {
        val a = relativeLuminance(fg)
        val b = relativeLuminance(bg)
        val lighter = maxOf(a, b)
        val darker = minOf(a, b)
        return (lighter + 0.05) / (darker + 0.05)
    }

    // ---- HSL ----

    /** rgb(0..255) → (h 0..360, s 0..1, l 0..1)。 */
    fun rgbToHsl(rgb: Int): Triple<Double, Double, Double> {
        val r = red(rgb) / 255.0
        val g = green(rgb) / 255.0
        val b = blue(rgb) / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2.0
        if (max == min) return Triple(0.0, 0.0, l)
        val d = max - min
        val s = if (l > 0.5) d / (2.0 - max - min) else d / (max + min)
        val h = when (max) {
            r -> ((g - b) / d + if (g < b) 6 else 0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        } * 60.0
        return Triple(h, s, l)
    }

    fun hslToRgb(h: Double, s: Double, l: Double): Int {
        if (s == 0.0) return pack(l, l, l)
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun hue(t0: Double): Double {
            var t = t0
            if (t < 0) t += 1.0
            if (t > 1) t -= 1.0
            return when {
                t < 1.0 / 6 -> p + (q - p) * 6 * t
                t < 1.0 / 2 -> q
                t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                else -> p
            }
        }
        val hh = h / 360.0
        return pack(hue(hh + 1.0 / 3), hue(hh), hue(hh - 1.0 / 3))
    }

    /**
     * 沿 HSL 明度轴步进，直到过对比度下限（step 0.02，最多 50 步）。
     * 方向由背景亮度决定：背景亮→变暗，背景暗→变亮；到端点仍不达标则返回最优候选。
     */
    fun adjustLightnessForContrast(color: String, bg: String, minRatio: Double): String {
        if (contrastRatio(color, bg) >= minRatio) return color
        val rgb = parse(color)
        val (h, s, l0) = rgbToHsl(rgb)
        val darken = relativeLuminance(bg) > 0.5
        var best = color
        var bestRatio = contrastRatio(color, bg)
        var l = l0
        repeat(50) {
            l += if (darken) -0.02 else 0.02
            if (l < 0.0 || l > 1.0) return best
            val candidate = toHex(hslToRgb(h, s, l))
            val ratio = contrastRatio(candidate, bg)
            if (ratio > bestRatio) {
                best = candidate
                bestRatio = ratio
            }
            if (ratio >= minRatio) return candidate
        }
        return best
    }

    // ---- OKLCH（感知明度）----

    data class Oklch(val l: Double, val c: Double, val h: Double)

    private fun srgbToLinear(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun linearToSrgb(v: Double): Double {
        val c = clamp01(v)
        return if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1.0 / 2.4) - 0.055
    }

    fun rgbToOklch(rgb: Int): Oklch {
        val r = srgbToLinear(red(rgb))
        val g = srgbToLinear(green(rgb))
        val b = srgbToLinear(blue(rgb))
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val lk = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val ak = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bk = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        val c = sqrt(ak * ak + bk * bk)
        val h = Math.toDegrees(atan2(bk, ak))
        return Oklch(lk, c, if (h < 0) h + 360 else h)
    }

    private fun oklchToLinearRgb(v: Oklch): Triple<Double, Double, Double> {
        val rad = Math.toRadians(v.h)
        val ak = v.c * cos(rad)
        val bk = v.c * sin(rad)
        val l_ = v.l + 0.3963377774 * ak + 0.2158037573 * bk
        val m_ = v.l - 0.1055613458 * ak - 0.0638541728 * bk
        val s_ = v.l - 0.0894841775 * ak - 1.2914855480 * bk
        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_
        return Triple(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun inGamut(rgbLin: Triple<Double, Double, Double>): Boolean =
        rgbLin.first in 0.0..1.0 && rgbLin.second in 0.0..1.0 && rgbLin.third in 0.0..1.0

    fun oklchToRgb(v: Oklch): Int {
        // 每步把 chroma 收到 sRGB 内（黄色压暗不变成橄榄色的关键）。
        var c = v.c
        var lin = oklchToLinearRgb(v.copy(c = c))
        var guard = 0
        while (!inGamut(lin) && guard++ < 60) {
            c *= 0.95
            lin = oklchToLinearRgb(v.copy(c = c))
        }
        return pack(
            linearToSrgb(lin.first),
            linearToSrgb(lin.second),
            linearToSrgb(lin.third),
        )
    }

    /** OKLCH 感知明度步进（step 0.01，最多 100 步），每步重新 fit chroma。 */
    fun adjustOklchLightnessForContrast(color: String, bg: String, minRatio: Double): String {
        if (contrastRatio(color, bg) >= minRatio) return color
        val base = rgbToOklch(parse(color))
        val darken = relativeLuminance(bg) > 0.5
        var best = color
        var bestRatio = contrastRatio(color, bg)
        var l = base.l
        repeat(100) {
            l += if (darken) -0.01 else 0.01
            if (l < 0.0 || l > 1.0) return best
            val candidate = toHex(oklchToRgb(base.copy(l = l)))
            val ratio = contrastRatio(candidate, bg)
            if (ratio > bestRatio) {
                best = candidate
                bestRatio = ratio
            }
            if (ratio >= minRatio) return candidate
        }
        return best
    }

    /** 把色相规范到 0..360。 */
    fun normalizeHue(hue: Double): Double {
        val wrapped = hue % 360.0
        return if (wrapped < 0) wrapped + 360.0 else wrapped
    }

    /** 两个色相在色环上的最短夹角（0..180）。 */
    fun hueDistance(a: Double, b: Double): Double {
        val raw = abs(normalizeHue(a) - normalizeHue(b))
        return minOf(raw, 360.0 - raw)
    }

    /** sRGB → OKLab 坐标 (L, a, b)，用于感知色差。 */
    private fun srgbToOklab(rgb: Int): Triple<Double, Double, Double> {
        val r = srgbToLinear(red(rgb))
        val g = srgbToLinear(green(rgb))
        val b = srgbToLinear(blue(rgb))
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return Triple(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    /** 两个颜色在 OKLab 里的感知距离 ΔE；非法色返回 Infinity。 */
    fun oklabDistance(from: String, to: String): Double {
        val a = parse(from)
        val b = parse(to)
        if (a == 0 && !from.trim().matches(Regex("^#?0{6}$", RegexOption.IGNORE_CASE))) return Double.POSITIVE_INFINITY
        if (b == 0 && !to.trim().matches(Regex("^#?0{6}$", RegexOption.IGNORE_CASE))) return Double.POSITIVE_INFINITY
        val x = srgbToOklab(a)
        val y = srgbToOklab(b)
        val dl = x.first - y.first
        val da = x.second - y.second
        val db = x.third - y.third
        return sqrt(dl * dl + da * da + db * db)
    }

    /** 按 OKLCH 目标色沿感知明度轴步进直到过对比度下限；每步重新 fit chroma。 */
    fun adjustOklchForContrast(base: Oklch, bg: String, minRatio: Double): String {
        val darken = relativeLuminance(bg) > 0.5
        var best = toHex(oklchToRgb(base))
        var bestRatio = contrastRatio(best, bg)
        var l = base.l
        repeat(101) { index ->
            if (index > 0) l += if (darken) -0.01 else 0.01
            if (l < 0.0 || l > 1.0) return best
            val candidate = toHex(oklchToRgb(base.copy(l = l)))
            val ratio = contrastRatio(candidate, bg)
            if (ratio > bestRatio) {
                best = candidate
                bestRatio = ratio
            }
            if (ratio >= minRatio) return candidate
        }
        return best
    }

    /** 两个 hex 是否近似相等（容忍 1/255 的取整误差，供单测用）。 */
    fun approxEquals(a: String, b: String, tolerance: Int = 1): Boolean {
        val x = parse(a)
        val y = parse(b)
        return abs(red(x) - red(y)) <= tolerance &&
            abs(green(x) - green(y)) <= tolerance &&
            abs(blue(x) - blue(y)) <= tolerance
    }
}
