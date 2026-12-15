package dev.folia.domain.lyrics.diorama

import kotlin.math.pow

/**
 * 线性工作空间的 RGB（与 three.js `THREE.Color` 在默认 ColorManagement 下的内部值一致）。
 *
 * 上游把主题 hex 交给 `new THREE.Color(hex)`：hex 按 sRGB 解释并转成线性；着色器输出前再编码回 sRGB。
 * 关键字着色的对比度二分、粒子材质对比度适配都按这套色彩空间计算，因此全部统一用本类型。
 */
data class Rgb(val r: Double, val g: Double, val b: Double) {

    operator fun plus(other: Rgb): Rgb = Rgb(r + other.r, g + other.g, b + other.b)
    operator fun minus(other: Rgb): Rgb = Rgb(r - other.r, g - other.g, b - other.b)
    operator fun times(scale: Double): Rgb = Rgb(r * scale, g * scale, b * scale)
    operator fun times(other: Rgb): Rgb = Rgb(r * other.r, g * other.g, b * other.b)

    fun lerp(target: Rgb, t: Double): Rgb {
        val k = DioramaConst.clamp01(t)
        return Rgb(r + (target.r - r) * k, g + (target.g - g) * k, b + (target.b - b) * k)
    }

    fun clamped01(): Rgb = Rgb(
        DioramaConst.clamp01(r),
        DioramaConst.clamp01(g),
        DioramaConst.clamp01(b),
    )

    /** 转回 sRGB 编码（three `convertLinearToSRGB`）。 */
    fun toSrgb(): Rgb = Rgb(linearToSrgb(r), linearToSrgb(g), linearToSrgb(b))

    /** 从 sRGB 编码转线性（three `convertSRGBToLinear`）。 */
    fun toLinear(): Rgb = Rgb(srgbToLinear(r), srgbToLinear(g), srgbToLinear(b))

    companion object {
        /** `new THREE.Color(hex)`：hex 是 sRGB。 */
        fun fromHex(hex: Long): Rgb {
            val r = ((hex shr 16) and 0xFF) / 255.0
            val g = ((hex shr 8) and 0xFF) / 255.0
            val b = (hex and 0xFF) / 255.0
            return Rgb(srgbToLinear(r), srgbToLinear(g), srgbToLinear(b))
        }

        fun linearToSrgb(c: Double): Double {
            if (c <= 0.0) return 0.0
            return if (c < 0.0031308) c * 12.92 else 1.055 * c.pow(1.0 / 2.4) - 0.055
        }

        fun srgbToLinear(c: Double): Double {
            if (c <= 0.0) return 0.0
            return if (c < 0.04045) c * 0.0773993808 else ((c + 0.055) / 1.055).pow(2.4)
        }
    }
}

/** WCAG 相对亮度（线性空间；上游 `relativeLuminance`）。 */
fun relativeLuminance(color: Rgb): Double = 0.2126 * color.r + 0.7152 * color.g + 0.0722 * color.b

/** WCAG 对比度（上游 `getDioramaParticleContrastRatio` / `getDioramaKeywordDisplayedContrastRatio` 的度量）。 */
fun dioramaContrastRatio(a: Rgb, b: Rgb): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val lighter = maxOf(la, lb)
    val darker = minOf(la, lb)
    return (lighter + 0.05) / (darker + 0.05)
}
