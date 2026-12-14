package dev.folia.domain.lyrics.tempera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 颜色字符串工具（上游 `utils/colorMix.ts` 的忠实移植）。
 *
 * 凝彩调色板全程沿用上游的 CSS 颜色字符串（`#rrggbb` / `rgb(...)` / `rgba(...)`），
 * 这样所有混色公式可以逐位对照上游；渲染层再统一解析成 ARGB。
 */
object TemperaColorUtil {

    data class Channels(val r: Double, val g: Double, val b: Double)

    private sealed interface Parsed {
        data class Rgb(val channels: Channels) : Parsed
        data object Fallback : Parsed
        data object Passthrough : Parsed
    }

    private val cache = object : LinkedHashMap<String, Parsed>(1024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Parsed>?): Boolean = size > 512
    }

    private val HEX3 = Regex("^[0-9a-fA-F]{3}$")
    private val HEX6 = Regex("^[0-9a-fA-F]{6}$")
    private val RGB_FUNCTION = Regex("^rgba?\\(([^)]+)\\)$")
    private val FALLBACK = Channels(255.0, 255.0, 255.0)

    private fun clamp(value: Double, min: Double, max: Double): Double = max(min, min(max, value))

    private fun readColor(normalized: String): Parsed {
        if (normalized.isEmpty()) return Parsed.Fallback
        if (normalized.startsWith("#")) {
            val hex = normalized.substring(1)
            if (HEX3.matches(hex)) {
                fun parse(part: String): Double = part.toInt(16).toDouble()
                return Parsed.Rgb(
                    Channels(
                        parse(hex.substring(0, 1) + hex.substring(0, 1)),
                        parse(hex.substring(1, 2) + hex.substring(1, 2)),
                        parse(hex.substring(2, 3) + hex.substring(2, 3)),
                    ),
                )
            }
            if (HEX6.matches(hex)) {
                return Parsed.Rgb(
                    Channels(
                        hex.substring(0, 2).toInt(16).toDouble(),
                        hex.substring(2, 4).toInt(16).toDouble(),
                        hex.substring(4, 6).toInt(16).toDouble(),
                    ),
                )
            }
            return Parsed.Fallback
        }
        val match = RGB_FUNCTION.matchEntire(normalized)
        if (match != null) {
            val parts = match.groupValues[1].split(',').take(3).map { it.trim().toDoubleOrNull() }
            if (parts.size >= 3 && parts.all { it != null && it.isFinite() }) {
                return Parsed.Rgb(Channels(parts[0]!!, parts[1]!!, parts[2]!!))
            }
            return Parsed.Fallback
        }
        return Parsed.Passthrough
    }

    private fun parse(color: String): Pair<String, Parsed> {
        val normalized = color.trim()
        val parsed = cache.getOrPut(normalized) { readColor(normalized) }
        return normalized to parsed
    }

    private fun formatRgba(channels: Channels, alpha: Double): String {
        val r = clamp(channels.r, 0.0, 255.0).roundToInt()
        val g = clamp(channels.g, 0.0, 255.0).roundToInt()
        val b = clamp(channels.b, 0.0, 255.0).roundToInt()
        return "rgba($r, $g, $b, ${formatNumber(alpha)})"
    }

    /** JS 数字模板字符串风格（整数不带小数点）。 */
    private fun formatNumber(value: Double): String =
        if (value == value.toLong().toDouble() && abs(value) < 1e15) value.toLong().toString() else value.toString()

    fun colorWithAlpha(color: String, alpha: Double): String {
        val normalizedAlpha = clamp(alpha, 0.0, 1.0)
        val (normalized, parsed) = parse(color)
        return when (parsed) {
            Parsed.Passthrough -> normalized
            Parsed.Fallback -> formatRgba(FALLBACK, normalizedAlpha)
            is Parsed.Rgb -> formatRgba(parsed.channels, normalizedAlpha)
        }
    }

    fun parseColorChannels(color: String): Channels? {
        val (_, parsed) = parse(color)
        return (parsed as? Parsed.Rgb)?.channels
    }

    fun mixColors(from: String, to: String, amount: Double, alpha: Double = 1.0): String {
        val normalizedAmount = clamp(amount, 0.0, 1.0)
        val fromParsed = parse(from).second
        val toParsed = parse(to).second
        if (fromParsed is Parsed.Passthrough || fromParsed is Parsed.Fallback ||
            toParsed is Parsed.Passthrough || toParsed is Parsed.Fallback
        ) {
            return colorWithAlpha(if (normalizedAmount >= 0.5) to else from, alpha)
        }
        val a = (fromParsed as Parsed.Rgb).channels
        val b = (toParsed as Parsed.Rgb).channels
        val r = Math.round(a.r + (b.r - a.r) * normalizedAmount)
        val g = Math.round(a.g + (b.g - a.g) * normalizedAmount)
        val bl = Math.round(a.b + (b.b - a.b) * normalizedAmount)
        return "rgba($r, $g, $bl, ${formatNumber(clamp(alpha, 0.0, 1.0))})"
    }
}

/** 主题里参与凝彩调色板的四个颜色（十六进制字符串）。 */
data class TemperaThemeColors(
    val backgroundColor: String,
    val primaryColor: String,
    val accentColor: String,
    val secondaryColor: String,
)

/** 上游 `TemperaPalette`。 */
data class TemperaPalette(
    val paper: String,
    val ink: String,
    val blockA: String,
    val blockB: String,
    val blockC: String,
    val accent: String,
    val line: String,
    val shadow: String,
    /** 纸→墨亮度阶梯，驱动网点的密度与图形明暗。 */
    val tone1: String,
    val tone2: String,
    val tone3: String,
    val tone4: String,
    /** 渐变模式的四色色带（纸→墨）；平面模式为 null。 */
    val gradient: List<String>?,
    /** 渐变模式歌词本身的鲜艳四色色带；其它模式为 null。 */
    val textGradient: List<String>?,
)

/**
 * 调色板推导（上游 `temperaPalette.ts`）：从主题色推导凝彩的色块调色板。
 * 单色模式把每个派生阶压回灰度墨↔纸阶梯，色相不会漏出。
 */
object TemperaPaletteResolver {

    /** 固定的纸→墨混合位置；网点层把 tone 索引映射到排线密度。 */
    val TONE_STOPS = doubleArrayOf(0.12, 0.3, 0.52, 0.72)

    private const val MIN_INK_CONTRAST = 96.0
    private const val THEME_HUE_MIX = 0.32

    private fun luminanceOf(color: String): Double {
        val channels = TemperaColorUtil.parseColorChannels(color) ?: return 128.0
        return channels.r * 0.2126 + channels.g * 0.7152 + channels.b * 0.0722
    }

    private fun toGray(color: String, fallback: String): String {
        val channels = TemperaColorUtil.parseColorChannels(color) ?: return fallback
        val luminance = Math.round(channels.r * 0.2126 + channels.g * 0.7152 + channels.b * 0.0722)
        return "rgb($luminance, $luminance, $luminance)"
    }

    private fun grayLevel(color: String): Double =
        TemperaColorUtil.parseColorChannels(color)?.r ?: 128.0

    private fun ensureInkContrast(paper: String, ink: String): String {
        if (abs(luminanceOf(ink) - luminanceOf(paper)) >= MIN_INK_CONTRAST) return ink
        val target = if (luminanceOf(paper) < 128) "#f4f4f2" else "#141414"
        val tinted = TemperaColorUtil.mixColors(target, ink, 0.14)
        return if (abs(luminanceOf(tinted) - luminanceOf(paper)) >= MIN_INK_CONTRAST) tinted else target
    }

    private fun matchLuminance(color: String, target: String): String {
        val channels = TemperaColorUtil.parseColorChannels(color) ?: return target
        val current = luminanceOf(color)
        val wanted = luminanceOf(target)
        if (current <= 0.5) return target
        val gain = wanted / current
        val r = Math.round(min(255.0, channels.r * gain))
        val g = Math.round(min(255.0, channels.g * gain))
        val b = Math.round(min(255.0, channels.b * gain))
        val candidate = "rgb($r, $g, $b)"
        if (abs(luminanceOf(candidate) - wanted) > 1.5) return target
        return candidate
    }

    private data class ToneLadder(val tone1: String, val tone2: String, val tone3: String, val tone4: String)

    private fun buildToneLadder(paper: String, ink: String, tintA: String? = null, tintB: String? = null): ToneLadder {
        fun step(index: Int, tint: String?): String {
            val base = TemperaColorUtil.mixColors(paper, ink, TONE_STOPS[index])
            return if (tint != null) matchLuminance(TemperaColorUtil.mixColors(base, tint, 0.3), base) else base
        }
        return ToneLadder(
            tone1 = step(0, tintA),
            tone2 = step(1, tintB),
            tone3 = step(2, tintA),
            tone4 = step(3, null),
        )
    }

    private fun buildGradientRamp(paper: String, ink: String, sources: List<String>): List<String> {
        val usable = sources.map { it.trim() }.filter { it.isNotEmpty() }
        val ranked = usable.sortedBy { luminanceOf(it) }.toMutableList()
        val towardInk = luminanceOf(ink) < luminanceOf(paper)
        val ordered = if (towardInk) ranked.reversed() else ranked
        return TONE_STOPS.mapIndexed { index, stop ->
            val rung = TemperaColorUtil.mixColors(paper, ink, stop)
            val hue = ordered.getOrNull(index % max(ordered.size, 1))
            if (hue != null) matchLuminance(TemperaColorUtil.mixColors(rung, hue, 0.78), rung) else rung
        }
    }

    private fun enforceReadable(paper: String, color: String): String {
        val paperLuminance = luminanceOf(paper)
        if (abs(luminanceOf(color) - paperLuminance) >= 88) return color
        val away = if (paperLuminance < 128) "#ffffff" else "#101010"
        for (step in 1..5) {
            val pushed = TemperaColorUtil.mixColors(color, away, step * 0.16)
            if (abs(luminanceOf(pushed) - paperLuminance) >= 88) return pushed
        }
        return TemperaColorUtil.mixColors(color, away, 0.8)
    }

    private fun blendCoverWithTheme(cover: List<String>, themeHues: List<String>): List<String> =
        cover.take(4).mapIndexed { index, color ->
            TemperaColorUtil.mixColors(color, themeHues[index % themeHues.size], THEME_HUE_MIX)
        }

    private fun buildTextGradient(paper: String, sources: List<String>): List<String>? {
        val usable = sources.map { it.trim() }.filter { it.isNotEmpty() }
        if (usable.isEmpty()) return null
        return List(4) { index -> enforceReadable(paper, usable[index % usable.size]) }
    }

    fun resolve(
        theme: TemperaThemeColors,
        tuning: TemperaTuning,
        coverColors: List<String> = emptyList(),
    ): TemperaPalette {
        if (tuning.colorMode == TemperaColorMode.MONO) {
            val paper = toGray(theme.backgroundColor, "#111111")
            var ink = toGray(theme.primaryColor, "#f5f5f5")
            if (abs(grayLevel(ink) - grayLevel(paper)) < 96) {
                ink = if (grayLevel(paper) < 128) "#f2f2f2" else "#141414"
            }
            val ladder = buildToneLadder(paper, ink)
            return TemperaPalette(
                paper = paper,
                ink = ink,
                blockA = TemperaColorUtil.mixColors(paper, ink, 0.08),
                blockB = TemperaColorUtil.mixColors(paper, ink, 0.18),
                blockC = TemperaColorUtil.mixColors(paper, ink, 0.34),
                accent = TemperaColorUtil.mixColors(paper, ink, 0.85),
                line = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.55), 0.55),
                shadow = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.75), 0.35),
                tone1 = ladder.tone1,
                tone2 = ladder.tone2,
                tone3 = ladder.tone3,
                tone4 = ladder.tone4,
                gradient = null,
                textGradient = null,
            )
        }
        val paper = theme.backgroundColor
        val ink = ensureInkContrast(paper, theme.primaryColor)
        if (tuning.colorMode == TemperaColorMode.GRADIENT) {
            val themeHues = listOf(theme.accentColor, theme.secondaryColor, theme.primaryColor, ink)
            val hues = if (coverColors.size >= 2) blendCoverWithTheme(coverColors, themeHues) else themeHues
            val ramp = buildGradientRamp(paper, ink, hues)
            return TemperaPalette(
                paper = paper,
                ink = ink,
                blockA = ramp[0],
                blockB = ramp[1],
                blockC = ramp[2],
                accent = theme.accentColor,
                line = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.6), 0.5),
                shadow = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.8), 0.32),
                tone1 = ramp[0],
                tone2 = ramp[1],
                tone3 = ramp[2],
                tone4 = ramp[3],
                gradient = ramp,
                textGradient = buildTextGradient(paper, hues),
            )
        }
        val ladder = buildToneLadder(paper, ink, theme.accentColor, theme.secondaryColor)
        return TemperaPalette(
            paper = paper,
            ink = ink,
            blockA = TemperaColorUtil.mixColors(paper, theme.accentColor, 0.55),
            blockB = TemperaColorUtil.mixColors(paper, theme.secondaryColor, 0.6),
            blockC = TemperaColorUtil.mixColors(paper, ink, 0.78),
            accent = theme.accentColor,
            line = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.6), 0.5),
            shadow = TemperaColorUtil.colorWithAlpha(TemperaColorUtil.mixColors(paper, ink, 0.8), 0.32),
            tone1 = ladder.tone1,
            tone2 = ladder.tone2,
            tone3 = ladder.tone3,
            tone4 = ladder.tone4,
            gradient = null,
            textGradient = null,
        )
    }
}
