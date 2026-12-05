package dev.folia.domain.color

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 颜色换算（对应 sonnet `settings/kit/hexColor.ts`）。
 *
 * 设置里的颜色一律以 `#rrggbb` 字符串落盘；取色器内部用 HSV（色相 / 饱和度 / 明度）表达，
 * 因为面板上的两个手柄本来就是"一个横向饱和度、一个纵向明度、一条色相"。
 * 纯函数、无平台依赖，单测覆盖往返一致性与边界。
 */
data class Hsv(val hue: Float, val saturation: Float, val value: Float)

object HexColor {

    const val FALLBACK = "#161419"

    private val PATTERN = Regex("^#[0-9a-fA-F]{6}$")

    /** `#rrggbb` → `0xRRGGBB`；不合法返回 null（不做"猜一个"）。 */
    fun parse(text: String): Int? {
        val trimmed = text.trim()
        if (PATTERN.matches(trimmed)) return trimmed.substring(1).toIntOrNull(16)
        // 三位缩写 `#abc` → `#aabbcc`（输入法里很常见，原版也接受）。
        if (Regex("^#[0-9a-fA-F]{3}$").matches(trimmed)) {
            val r = trimmed[1]
            val g = trimmed[2]
            val b = trimmed[3]
            return "$r$r$g$g$b$b".toIntOrNull(16)
        }
        return null
    }

    fun isComplete(text: String): Boolean = parse(text) != null

    fun normalize(text: String): String {
        val rgb = parse(text) ?: return FALLBACK
        return format(rgb)
    }

    fun format(rgb: Int): String = "#%06x".format(rgb and 0xFFFFFF)

    fun red(rgb: Int): Int = (rgb shr 16) and 0xFF
    fun green(rgb: Int): Int = (rgb shr 8) and 0xFF
    fun blue(rgb: Int): Int = rgb and 0xFF

    /** RGB → HSV：`hue` 0..360，`saturation` / `value` 0..1。 */
    fun toHsv(rgb: Int): Hsv {
        val r = red(rgb) / 255f
        val g = green(rgb) / 255f
        val b = blue(rgb) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val saturation = if (max == 0f) 0f else delta / max
        return Hsv(hue = hue, saturation = saturation, value = max)
    }

    /** HSV → RGB（0xRRGGBB）。色相取模、饱和度与明度夹在 0..1，越界输入不会画出色块以外的值。 */
    fun fromHsv(hsv: Hsv): Int {
        val h = ((hsv.hue % 360f) + 360f) % 360f
        val s = hsv.saturation.coerceIn(0f, 1f)
        val v = hsv.value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun channel(value: Float): Int = ((value + m) * 255f).roundToInt().coerceIn(0, 255)
        return (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /** 面板上"当前色相的最亮色"，用作饱和度渐变的起点。 */
    fun hueColor(hue: Float): Int = fromHsv(Hsv(hue, 1f, 1f))
}
