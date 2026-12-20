package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/**
 * 封面取色 / 无 AI 密钥时的双主题生成（逐项移植上游
 * `src/utils/builtinTheme/generateBuiltinDualTheme.ts` + `coverPaletteAnalysis.ts` +
 * `themeColorRanges.ts`）。
 *
 * 与上游一致：从封面提取的若干颜色里读出主导色相与辅助色相，按和谐方案（近似 / 互补 /
 * 分裂 / 三色 / 双色 / 单色）求解强调色；背景、主字色、次字色都在各自明度区间内随机取样，
 * 再沿 HSL / OKLCH 明度轴推到对比度下限，因此每个颜色都保留原色相而不是落到固定黑白。
 */
object BuiltinThemeGenerator {

    enum class HarmonyScheme { ANALOGOUS, COMPLEMENTARY, SPLIT, TRIADIC, DUOTONE, MONOCHROME }
    enum class PaletteTone { INK, TINTED, RICH }

    private data class Range(val min: Double, val max: Double)

    private data class CoverColor(
        val h: Double,
        val s: Double,
        val l: Double,
        val chroma: Double,
    )

    private data class CoverPalette(
        val baseHue: Double,
        val baseSaturation: Double,
        val baseLightness: Double,
        val baseChroma: Double,
        val accentHue: Double,
        val scheme: HarmonyScheme,
        val tone: PaletteTone,
    )

    private data class BackgroundTone(
        val darkLightness: Range,
        val darkSaturation: Range,
        val lightLightness: Range,
        val lightSaturation: Range,
    )

    private val BACKGROUND_TONES = mapOf(
        PaletteTone.INK to BackgroundTone(Range(0.055, 0.085), Range(0.10, 0.22), Range(0.940, 0.965), Range(0.05, 0.12)),
        PaletteTone.TINTED to BackgroundTone(Range(0.075, 0.110), Range(0.20, 0.36), Range(0.920, 0.950), Range(0.10, 0.20)),
        PaletteTone.RICH to BackgroundTone(Range(0.095, 0.140), Range(0.32, 0.50), Range(0.900, 0.935), Range(0.18, 0.30)),
    )

    private val PRIMARY_LIGHT = Range(0.15, 0.40) to Range(0.10, 0.20)
    private val PRIMARY_DARK = Range(0.10, 0.30) to Range(0.90, 0.96)
    private val ACCENT_LIGHT = Range(0.52, 0.60) to Range(0.08, 0.15)
    private val ACCENT_DARK = Range(0.74, 0.82) to Range(0.07, 0.13)
    private val SECONDARY_LIGHT = Range(0.15, 0.45) to Range(0.32, 0.46)
    private val SECONDARY_DARK = Range(0.15, 0.45) to Range(0.62, 0.76)

    private const val PRIMARY_MIN_CONTRAST = 9.0
    private const val ACCENT_MIN_CONTRAST = 3.2
    private const val SECONDARY_MIN_CONTRAST = 4.5
    private const val MIN_BACKGROUND_SATURATION = 0.04
    private const val VIVID_COVER_CHROMA = 0.2
    private const val AMBER_HUE = 70.0
    private const val GREEN_HUE = 150.0
    private const val YELLOW_SPLIT_HUE = 118.0
    private const val DARK_HUE_PULL = 0.75
    private const val MIN_ACCENT_SECONDARY_DISTANCE = 0.07
    private const val NEUTRAL_SECONDARY_SATURATION = 0.04
    private const val MIN_SUPPORT_CHROMA = 0.035
    private const val MIN_SUPPORT_HUE_DISTANCE = 25.0
    private const val MAX_SUPPORT_HUE_DISTANCE = 160.0
    private const val MONOCHROME_SATURATION_CEILING = 0.18
    private const val DUOTONE_CHANCE = 0.8

    private val LIGHT_NAMES = listOf("晨光拾色", "浅风映画", "柔光绯页", "云隙微光", "初晴调色")
    private val DARK_NAMES = listOf("夜色拾色", "深蓝回响", "暮色映画", "星野余韵", "暗潮调色")
    private val LIGHT_DESC = listOf("像是把封面的光铺在清晨的空气里。", "轻轻翻过封面，夏天就落在了纸上。")
    private val DARK_DESC = listOf("把封面的颜色收进深夜，只剩一点微光。", "夜色很深，封面里的情绪还亮着。")

    /** 与上游 `generateBuiltinDualTheme` 同义：可选封面色，返回可编辑的亮 / 暗双主题。 */
    fun generate(coverColors: List<String> = emptyList(), random: Random = Random.Default): DualTheme {
        val palette = analyzeCoverPalette(coverColors, random)
        val lightName = LIGHT_NAMES[random.nextInt(LIGHT_NAMES.size)]
        val darkName = DARK_NAMES[random.nextInt(DARK_NAMES.size)]
        val lightDesc = LIGHT_DESC[random.nextInt(LIGHT_DESC.size)]
        val darkDesc = DARK_DESC[random.nextInt(DARK_DESC.size)]
        return DualTheme(
            light = buildModeTheme(false, palette, random, lightName, lightDesc),
            dark = buildModeTheme(true, palette, random, darkName, darkDesc),
        )
    }

    // ---- coverPaletteAnalysis.ts ----

    private fun analyzeCoverPalette(coverColors: List<String>, random: Random): CoverPalette {
        val parsed = coverColors.mapNotNull { raw ->
            val hex = ThemeSanitizer.normalizeHexCandidate(raw) ?: return@mapNotNull null
            val rgb = ThemeColorMath.parse(hex)
            val (h, s, l) = ThemeColorMath.rgbToHsl(rgb)
            val ok = ThemeColorMath.rgbToOklch(rgb)
            CoverColor(h, s, l, ok.c)
        }
        val base = pickBaseColor(parsed, random)
        val supportHue = pickSupportHue(parsed, base)
        val scheme = pickScheme(base.s, supportHue, random)
        val accentJitter = if (scheme == HarmonyScheme.MONOCHROME) 0.0 else (random.nextDouble() - 0.5) * 16.0
        return CoverPalette(
            baseHue = ThemeColorMath.normalizeHue(base.h),
            baseSaturation = base.s,
            baseLightness = base.l,
            baseChroma = base.chroma,
            accentHue = ThemeColorMath.normalizeHue(resolveAccentHue(scheme, base.h, supportHue, random) + accentJitter),
            scheme = scheme,
            tone = pickWeighted(
                random,
                listOf(
                    PaletteTone.INK to 3.0,
                    PaletteTone.TINTED to 4.0,
                    PaletteTone.RICH to 2.5,
                ),
            ),
        )
    }

    private fun score(color: CoverColor): Double = color.chroma * max(0.0, 1 - abs(color.l - 0.5) * 1.2)

    private fun pickBaseColor(parsed: List<CoverColor>, random: Random): CoverColor {
        if (parsed.isEmpty()) {
            val h = random.nextDouble() * 360.0
            val s = 0.35 + random.nextDouble() * 0.3
            val l = 0.5
            val rgb = ThemeColorMath.hslToRgb(h, s, l)
            return CoverColor(h, s, l, ThemeColorMath.rgbToOklch(rgb).c)
        }
        return parsed.firstOrNull { score(it) > 0.012 } ?: parsed.first()
    }

    private fun pickSupportHue(parsed: List<CoverColor>, base: CoverColor): Double? {
        val support = parsed.firstOrNull { candidate ->
            if (candidate === base || candidate.chroma < MIN_SUPPORT_CHROMA) return@firstOrNull false
            val distance = ThemeColorMath.hueDistance(candidate.h, base.h)
            distance >= MIN_SUPPORT_HUE_DISTANCE && distance <= MAX_SUPPORT_HUE_DISTANCE
        }
        return support?.h
    }

    private fun pickScheme(baseSaturation: Double, supportHue: Double?, random: Random): HarmonyScheme {
        if (supportHue != null && random.nextDouble() < DUOTONE_CHANCE) return HarmonyScheme.DUOTONE
        return pickWeighted(
            random,
            listOf(
                HarmonyScheme.ANALOGOUS to 3.0,
                HarmonyScheme.COMPLEMENTARY to 2.0,
                HarmonyScheme.SPLIT to 2.0,
                HarmonyScheme.TRIADIC to 1.5,
                HarmonyScheme.MONOCHROME to if (baseSaturation < MONOCHROME_SATURATION_CEILING) 2.5 else 0.0,
            ).filter { it.second > 0.0 },
        )
    }

    private fun resolveAccentHue(scheme: HarmonyScheme, baseHue: Double, supportHue: Double?, random: Random): Double {
        val sign = if (random.nextBoolean()) 1.0 else -1.0
        return when (scheme) {
            HarmonyScheme.DUOTONE -> supportHue ?: baseHue
            HarmonyScheme.ANALOGOUS -> baseHue + sign * (20 + random.nextDouble() * 15)
            HarmonyScheme.COMPLEMENTARY -> baseHue + 150 + random.nextDouble() * 30
            HarmonyScheme.SPLIT -> baseHue + if (sign < 0) 150.0 else 210.0
            HarmonyScheme.TRIADIC -> baseHue + sign * 120
            HarmonyScheme.MONOCHROME -> baseHue
        }
    }

    private fun <T> pickWeighted(random: Random, entries: List<Pair<T, Double>>): T {
        val total = entries.sumOf { it.second }
        var cursor = random.nextDouble() * total
        for (entry in entries) {
            cursor -= entry.second
            if (cursor <= 0) return entry.first
        }
        return entries.last().first
    }

    // ---- generateBuiltinDualTheme.ts ----

    private fun between(random: Random, range: Range): Double =
        range.min + random.nextDouble() * (range.max - range.min)

    private fun lerpHue(from: Double, to: Double, amount: Double): Double {
        val delta = ((to - from + 540.0) % 360.0) - 180.0
        return ThemeColorMath.normalizeHue(from + delta * amount)
    }

    private fun clamp01(v: Double): Double = v.coerceIn(0.0, 1.0)

    private fun hslToHex(h: Double, s: Double, l: Double): String {
        val rgb = ThemeColorMath.hslToRgb(ThemeColorMath.normalizeHue(h), clamp01(s), clamp01(l))
        return "#%06x".format(rgb and 0xFFFFFF)
    }

    private fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
        val progress = clamp01((value - edge0) / (edge1 - edge0))
        return progress * progress * (3 - 2 * progress)
    }

    private fun toOklchHue(hslHue: Double): Double {
        val rgb = ThemeColorMath.hslToRgb(ThemeColorMath.normalizeHue(hslHue), 0.9, 0.5)
        return ThemeColorMath.rgbToOklch(rgb).h
    }

    private fun steerHueForDarkAccent(hue: Double): Double = if (hue < YELLOW_SPLIT_HUE) {
        hue + (AMBER_HUE - hue) * DARK_HUE_PULL * smoothstep(78.0, 92.0, hue)
    } else {
        hue + (GREEN_HUE - hue) * DARK_HUE_PULL * (1 - smoothstep(134.0, 148.0, hue))
    }

    private fun buildBackgroundColor(dark: Boolean, palette: CoverPalette, random: Random): String {
        val tone = BACKGROUND_TONES.getValue(palette.tone)
        val lightnessRange = if (dark) tone.darkLightness else tone.lightLightness
        val saturationRange = if (dark) tone.darkSaturation else tone.lightSaturation
        val coverWeight = 0.55 + 0.45 * clamp01(palette.baseSaturation / 0.7)
        return hslToHex(
            palette.baseHue,
            max(MIN_BACKGROUND_SATURATION, between(random, saturationRange) * coverWeight),
            between(random, lightnessRange),
        )
    }

    private fun buildAccentColor(
        dark: Boolean,
        palette: CoverPalette,
        backgroundColor: String,
        primaryColor: String,
        random: Random,
    ): String {
        val (lightRange, chromaRange) = if (dark) ACCENT_DARK else ACCENT_LIGHT
        val lightness = between(random, lightRange)
        val vividness = clamp01(palette.baseChroma / VIVID_COVER_CHROMA)
        val chroma = (chromaRange.min + (chromaRange.max - chromaRange.min) * vividness) *
            between(random, Range(0.9, 1.05))

        fun solve(hslHue: Double): String {
            val oklchHue = toOklchHue(hslHue)
            val hue = if (!dark) steerHueForDarkAccent(oklchHue) else oklchHue
            return ThemeColorMath.adjustOklchForContrast(
                ThemeColorMath.Oklch(l = lightness, c = chroma, h = hue),
                backgroundColor,
                ACCENT_MIN_CONTRAST,
            ).lowercase()
        }

        val accent = solve(palette.accentHue)
        val collides = ThemeColorMath.hueDistance(palette.accentHue, palette.baseHue) < 15 &&
            ThemeColorMath.contrastRatio(accent, primaryColor) < 1.3
        return if (collides) solve(ThemeColorMath.normalizeHue(palette.accentHue + 40)) else accent
    }

    private fun buildModeTheme(
        dark: Boolean,
        palette: CoverPalette,
        random: Random,
        name: String,
        description: String,
    ): ThemeSpec {
        val backgroundColor = buildBackgroundColor(dark, palette, random)

        val (primarySat, primaryLight) = if (dark) PRIMARY_DARK else PRIMARY_LIGHT
        val primaryRaw = hslToHex(
            palette.baseHue,
            between(random, primarySat),
            between(random, primaryLight),
        )
        val primaryColor = ThemeColorMath.adjustLightnessForContrast(primaryRaw, backgroundColor, PRIMARY_MIN_CONTRAST).lowercase()
        val accentColor = buildAccentColor(dark, palette, backgroundColor, primaryColor, random)

        val (secondarySat, secondaryLight) = if (dark) SECONDARY_DARK else SECONDARY_LIGHT
        val secondaryHue = lerpHue(palette.baseHue, palette.accentHue, 0.2 + random.nextDouble() * 0.4)
        fun buildSecondary(saturation: Double, lightness: Double): String = ThemeColorMath.adjustLightnessForContrast(
            hslToHex(secondaryHue, saturation, lightness),
            backgroundColor,
            SECONDARY_MIN_CONTRAST,
        ).lowercase()
        val secondaryLightness = between(random, secondaryLight)
        var secondaryColor = buildSecondary(between(random, secondarySat), secondaryLightness)
        if (ThemeColorMath.oklabDistance(secondaryColor, accentColor) < MIN_ACCENT_SECONDARY_DISTANCE) {
            secondaryColor = buildSecondary(NEUTRAL_SECONDARY_SATURATION, secondaryLightness)
            if (ThemeColorMath.oklabDistance(secondaryColor, accentColor) < MIN_ACCENT_SECONDARY_DISTANCE) {
                secondaryColor = buildSecondary(NEUTRAL_SECONDARY_SATURATION, secondaryLight.min)
            }
        }

        return ThemeSpec(
            name = name,
            description = description,
            backgroundColor = backgroundColor,
            primaryColor = primaryColor,
            accentColor = accentColor,
            secondaryColor = secondaryColor,
            fontStyle = FontStyle.SANS,
            animationIntensity = AnimationIntensity.NORMAL,
            wordColors = emptyList(),
            emphasisWords = emptyList(),
            lyricsIcons = emptyList(),
            provider = "Built-in",
        )
    }
}
