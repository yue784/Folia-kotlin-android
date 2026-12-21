package dev.folia.domain.lyrics.diorama

import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.WordColor

// 上游 dioramaKeywordColor.ts 与 dioramaParticleMaterials.ts 的对比度适配（关键字着色的 sung 目标色）。
// 字号/对比度全部在线性 RGB 上按 WCAG 比值计算。

private const val ACTIVE_LINE_OPACITY = 0.92
private const val KEYWORD_MIN_BG_CONTRAST = 4.5
private const val KEYWORD_MIN_PRIMARY_SEPARATION = 0.4

private fun separationFromPrimary(color: Rgb, primary: Rgb): Double =
    kotlin.math.abs(color.r - primary.r) + kotlin.math.abs(color.g - primary.g) + kotlin.math.abs(color.b - primary.b)

private fun asDisplayedText(color: Rgb, background: Rgb): Rgb {
    val src = color.toSrgb()
    val dst = background.toSrgb()
    fun blend(s: Double, d: Double) = s * ACTIVE_LINE_OPACITY + d * (1.0 - ACTIVE_LINE_OPACITY)
    return Rgb(blend(src.r, dst.r), blend(src.g, dst.g), blend(src.b, dst.b)).toLinear()
}

fun getDioramaKeywordDisplayedContrastRatio(color: Rgb, background: Rgb): Double =
    dioramaContrastRatio(asDisplayedText(color, background), background)

private fun nudgeUntil(color: Rgb, target: Rgb, minimum: Double, measure: (Rgb) -> Double): Rgb {
    if (measure(color) >= minimum) return color
    var low = 0.0
    var high = 1.0
    for (iteration in 0 until 10) {
        val amount = (low + high) * 0.5
        if (measure(color.lerp(target, amount)) >= minimum) high = amount else low = amount
    }
    return color.lerp(target, high)
}

/** 关键字色进入场景的两次修正（上游 `resolveDioramaKeywordColor`）。 */
fun resolveDioramaKeywordColor(keyword: Rgb, primary: Rgb, accent: Rgb, background: Rgb): Rgb {
    val separated = nudgeUntil(keyword, accent, KEYWORD_MIN_PRIMARY_SEPARATION) { separationFromPrimary(it, primary) }
    val lightTarget = Rgb(1.0, 1.0, 1.0)
    val darkTarget = Rgb.fromHex(0x050505)
    val pole = if (
        getDioramaKeywordDisplayedContrastRatio(lightTarget, background) >=
        getDioramaKeywordDisplayedContrastRatio(darkTarget, background)
    ) {
        lightTarget
    } else {
        darkTarget
    }
    return nudgeUntil(separated, pole, KEYWORD_MIN_BG_CONTRAST) { getDioramaKeywordDisplayedContrastRatio(it, background) }
}

/** 上游 `prepareDioramaKeywordMatchers` 的 Kotlin 对应（直接复用共享 `WordColoring`）。 */
fun prepareDioramaKeywordMatchers(wordColors: List<WordColor>, enabled: Boolean): List<WordColoring.Matcher> =
    WordColoring.prepareMatchers(wordColors, enabled)

/**
 * 每个单元的 sung 目标色（上游 `resolveDioramaKeywordUnitColors`）。
 * 键是单元下标；未命中关键字的单元不在 map 中。
 */
fun resolveDioramaKeywordUnitColors(
    lineText: String,
    units: List<LyricUnit>,
    matchers: List<WordColoring.Matcher>,
    primary: Rgb,
    accent: Rgb,
    background: Rgb,
): Map<Int, Rgb> {
    val resolved = LinkedHashMap<Int, Rgb>()
    if (lineText.isEmpty() || units.isEmpty() || matchers.isEmpty()) return resolved
    val ranges = WordColoring.buildRanges(lineText, matchers)
    if (ranges.isEmpty()) return resolved
    val tokens = units.mapIndexed { index, unit ->
        WordColoring.TokenSpan(index.toString(), unit.charStart, unit.charEnd)
    }
    val colorByKey = WordColoring.resolveTokenColorMap(tokens, ranges)
    val adapted = HashMap<Long, Rgb>()
    colorByKey.forEach { (key, hex) ->
        val color = adapted.getOrPut(hex) { resolveDioramaKeywordColor(Rgb.fromHex(hex), primary, accent, background) }
        resolved[key.toInt()] = color
    }
    return resolved
}

// ─── 粒子材质的显示对比度适配（上游 dioramaParticleMaterials.ts） ────────────────

private const val CALM_EMISSION = 0.92 * 0.95
private const val CONTRAST_LAYER_ALPHA = 0.72

private fun asDisplayed(color: Rgb, background: Rgb): Rgb {
    val src = color.times(CALM_EMISSION).toSrgb()
    val dst = background.toSrgb()
    fun blend(s: Double, d: Double) = s * CONTRAST_LAYER_ALPHA + d * (1.0 - CONTRAST_LAYER_ALPHA)
    return Rgb(blend(src.r, dst.r), blend(src.g, dst.g), blend(src.b, dst.b)).toLinear()
}

fun getDioramaParticleDisplayedContrastRatio(color: Rgb, background: Rgb): Double =
    dioramaContrastRatio(asDisplayed(color, background), background)

private fun adaptColorToBackground(color: Rgb, background: Rgb, minimumContrast: Double): Rgb {
    if (getDioramaParticleDisplayedContrastRatio(color, background) >= minimumContrast) return color
    val lightTarget = Rgb(1.0, 1.0, 1.0)
    val darkTarget = Rgb.fromHex(0x050505)
    val target = if (
        getDioramaParticleDisplayedContrastRatio(lightTarget, background) >=
        getDioramaParticleDisplayedContrastRatio(darkTarget, background)
    ) {
        lightTarget
    } else {
        darkTarget
    }
    var low = 0.0
    var high = 1.0
    for (iteration in 0 until 10) {
        val amount = (low + high) * 0.5
        if (getDioramaParticleDisplayedContrastRatio(color.lerp(target, amount), background) >= minimumContrast) {
            high = amount
        } else {
            low = amount
        }
    }
    return color.lerp(target, high)
}

data class DioramaParticleColors(val primary: Rgb, val accent: Rgb, val secondary: Rgb)

fun resolveDioramaParticleContrastColors(colors: DioramaParticleColors, background: Rgb): DioramaParticleColors =
    DioramaParticleColors(
        primary = adaptColorToBackground(colors.primary, background, 4.6),
        accent = adaptColorToBackground(colors.accent, background, 4.1),
        secondary = adaptColorToBackground(colors.secondary, background, 4.6),
    )
