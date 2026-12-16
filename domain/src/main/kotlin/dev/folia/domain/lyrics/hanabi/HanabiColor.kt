package dev.folia.domain.lyrics.hanabi

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 上游 `color.ts` 的移植：预设配色 × 主题色 × colorMode → 一个镜头的调色板，
 * 并把字色、色块调到互相看得见（对比度）。
 *
 * 与上游一致：0xRRGGBB；HSL 用 0..1；对比度按 WCAG 相对亮度。
 */
object HanabiColor {

    /** 主题里花火需要的几个颜色（0xRRGGBB）。 */
    data class ThemeColors(
        val primary: Int,
        val accent: Int,
        val secondary: Int,
        val background: Int,
        /** 主题 animationIntensity：calm .6 / normal 1 / chaotic 1.4（只作用于 timeline）。 */
        val motion: Double = 1.0,
        /** 主题词色（0xRRGGBB），把词/字染成指定颜色。 */
        val wordColors: List<Pair<String, Int>> = emptyList(),
    )

    /** 一个字在它身后色块上的几种颜色。 */
    data class GlyphColors(val ink: Int, val sung: Int, val flash: Int, val back: Int)

    /** 权重给关键字色用：整词命中或包含关键字。 */
    class Keywords(entries: List<Pair<String, Int>>) {
        private val list = entries
            .map { it.first.trim().lowercase() to it.second }
            .filter { it.first.isNotEmpty() }

        fun of(text: String): Int? {
            val key = text.trim().lowercase()
            if (key.isEmpty()) return null
            return list.firstOrNull { key == it.first || key.contains(it.first) }?.second
        }
    }

    const val MIN_BLOCK_CONTRAST = 3.2
    const val MIN_SUNG_CONTRAST = 3.0
    const val MIN_FLASH_CONTRAST = 2.0
    private const val DARK_INK = 0x2b1f3d
    private const val LIGHT_INK = 0xffffff
    private const val MIX_MIN_SATURATION = 0.2

    fun rgb(hex: Int): DoubleArray = doubleArrayOf(
        ((hex shr 16) and 255) / 255.0,
        ((hex shr 8) and 255) / 255.0,
        (hex and 255) / 255.0,
    )

    fun hex(rgb: DoubleArray): Int {
        fun c(v: Double): Int = Math.round(min(1.0, max(0.0, v)) * 255.0).toInt()
        return (c(rgb[0]) shl 16) or (c(rgb[1]) shl 8) or c(rgb[2])
    }

    fun hsl(hex: Int): DoubleArray {
        val (r, g, b) = rgb(hex).let { Triple(it[0], it[1], it[2]) }
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2
        if (hi == lo) return doubleArrayOf(0.0, 0.0, l)
        val d = hi - lo
        val s = if (l > 0.5) d / (2 - hi - lo) else d / (hi + lo)
        val h = when (hi) {
            r -> (g - b) / d + (if (g < b) 6 else 0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return doubleArrayOf(h / 6, s, l)
    }

    fun rgbOf(hsl: DoubleArray): DoubleArray {
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        if (s == 0.0) return doubleArrayOf(l, l, l)
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun channel(t0: Double): Double {
            val t = when {
                t0 < 0 -> t0 + 1
                t0 > 1 -> t0 - 1
                else -> t0
            }
            return when {
                t < 1.0 / 6 -> p + (q - p) * 6 * t
                t < 1.0 / 2 -> q
                t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                else -> p
            }
        }
        return doubleArrayOf(channel(h + 1.0 / 3), channel(h), channel(h - 1.0 / 3))
    }

    private fun clamp01(v: Double) = min(1.0, max(0.0, v))

    /** 色相沿最短方向往 target 转 amount。 */
    fun mixHue(from: Double, to: Double, amount: Double): Double {
        var delta = to - from
        if (delta > 0.5) delta -= 1
        if (delta < -0.5) delta += 1
        return (from + delta * amount + 1) % 1
    }

    /** 调成烟花色：饱和度至少 sat、亮度落在 [minL, maxL]。 */
    fun vivid(hex: Int, sat: Double, minL: Double, maxL: Double): Int {
        val (h, s, l) = hsl(hex).let { Triple(it[0], it[1], it[2]) }
        val saturation = if (s < 0.05) s else max(s, sat)
        return hex(rgbOf(doubleArrayOf(h, saturation, min(maxL, max(minL, l)))))
    }

    private fun linear(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun luminance(hex: Int): Double {
        val rgb = rgb(hex)
        return 0.2126 * linear(rgb[0]) + 0.7152 * linear(rgb[1]) + 0.0722 * linear(rgb[2])
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** 把色块亮度朝远离字色的方向推，直到对比度够。 */
    private fun separate(block: Int, ink: Int): Int {
        if (contrast(block, ink) >= MIN_BLOCK_CONTRAST) return block
        val (h, s, l) = hsl(block).let { Triple(it[0], it[1], it[2]) }
        val darker = luminance(ink) > 0.5
        for (step in 1..20) {
            val next = hex(rgbOf(doubleArrayOf(h, s, clamp01(if (darker) l - step * 0.04 else l + step * 0.04))))
            if (contrast(next, ink) >= MIN_BLOCK_CONTRAST) return next
        }
        return if (darker) 0x000000 else 0xffffff
    }

    /** 把 color 的亮度往远离 against 的方向推，直到对比度达到 min。 */
    fun ensureContrast(color: Int, against: Int, min: Double): Int {
        if (contrast(color, against) >= min) return color
        val (h, s, l) = hsl(color).let { Triple(it[0], it[1], it[2]) }
        val directions = if (luminance(against) > 0.18) intArrayOf(-1, 1) else intArrayOf(1, -1)
        for (step in 1..25) {
            for (direction in directions) {
                val next = hex(rgbOf(doubleArrayOf(h, s, clamp01(l + direction * step * 0.04))))
                if (contrast(next, against) >= min) return next
            }
        }
        return if (contrast(0x000000, against) >= contrast(0xffffff, against)) 0x000000 else 0xffffff
    }

    /** 字后面没有色块时的底：paper 与背景反差，底取另一头。 */
    fun backdropOf(palette: HanabiPalette): Int =
        if (luminance(palette.paper) > 0.5) 0x0b0d24 else 0xf3efe9

    /** 一个字的几种颜色，都按它身后的色块挑。 */
    fun glyphColors(palette: HanabiPalette, base: Int, under: Int): GlyphColors {
        val ink = ensureContrast(base, under, MIN_SUNG_CONTRAST)
        val candidates = buildList {
            add(palette.accent)
            addAll(palette.sparks)
            add(palette.glow)
        }
        val sung = candidates.firstOrNull {
            contrast(it, under) >= MIN_SUNG_CONTRAST && contrast(it, ink) >= 1.3
        } ?: ensureContrast(palette.accent, under, MIN_SUNG_CONTRAST)
        return GlyphColors(
            ink = ink,
            sung = sung,
            flash = ensureContrast(palette.glow, under, MIN_FLASH_CONTRAST),
            back = ensureContrast(palette.sparks.firstOrNull() ?: palette.accent, under, MIN_FLASH_CONTRAST),
        )
    }

    fun mix(a: Int, b: Int, t: Double): Int {
        if (t <= 0) return a
        if (t >= 1) return b
        val r = ((a shr 16) and 0xff) + (((b shr 16) and 0xff) - ((a shr 16) and 0xff)) * t
        val g = ((a shr 8) and 0xff) + (((b shr 8) and 0xff) - ((a shr 8) and 0xff)) * t
        val bl = (a and 0xff) + ((b and 0xff) - (a and 0xff)) * t
        return (Math.round(r).toInt() shl 16) or (Math.round(g).toInt() shl 8) or Math.round(bl).toInt()
    }

    // ─── 九种角色的鲜艳配色 ─────────────────────────────────────────────

    private class RoleColors(
        val blocks: IntArray,
        val sparks: IntArray,
        val accent: Int,
        val glow: Int,
    )

    private val ROLES: Map<PaletteRole, RoleColors> = mapOf(
        PaletteRole.NIGHT to RoleColors(
            intArrayOf(0x1d2b7a, 0xd62f74, 0x5b3cc4),
            intArrayOf(0xffd166, 0xff6fa5, 0x7bdff2, 0xffffff, 0xb79cff), 0xffd166, 0xffe3a3,
        ),
        PaletteRole.FESTIVAL to RoleColors(
            intArrayOf(0xe60033, 0x1e50a2, 0xd9480f),
            intArrayOf(0xffcc1a, 0xff3355, 0x3cc8ff, 0x6dff9a, 0xffffff), 0xffc400, 0xffa24a,
        ),
        PaletteRole.PASTEL to RoleColors(
            intArrayOf(0xff9ec0, 0x8fd8ff, 0xfff08a),
            intArrayOf(0xffc4e1, 0xa8e8ff, 0xfff5b0, 0xd4bfff), 0xff7fb2, 0xfff0f6,
        ),
        PaletteRole.MONO to RoleColors(
            intArrayOf(0xf4f1ea, 0xc9c3b3),
            intArrayOf(0xffffff, 0xe8e2d0, 0xfff3d6), 0xffffff, 0xfff7e6,
        ),
        PaletteRole.GOLD to RoleColors(
            intArrayOf(0xf2b01e, 0xffd970, 0xfff1c9),
            intArrayOf(0xffd36e, 0xffae3b, 0xfff1c1, 0xff8a3d), 0xffc94a, 0xffcf70,
        ),
        PaletteRole.NEON to RoleColors(
            intArrayOf(0xff2bd6, 0x00e5ff, 0x7a2cff),
            intArrayOf(0xff2bd6, 0x00f0ff, 0xb8ff1f, 0xffffff, 0x8f6bff), 0x00f0ff, 0xff6bf0,
        ),
        PaletteRole.SAKURA to RoleColors(
            intArrayOf(0xff5f9e, 0xfff4f8, 0xffb8d2),
            intArrayOf(0xffb7d5, 0xffffff, 0xff6fae, 0xffe0ec), 0xff4f93, 0xffd6e8,
        ),
        PaletteRole.OCEAN to RoleColors(
            intArrayOf(0x0a5cff, 0x00c2b8, 0xeaf6ff),
            intArrayOf(0x5ce1ff, 0x2bffd5, 0xffffff, 0x4d86ff), 0x5ce1ff, 0xa8f0ff,
        ),
        PaletteRole.KAWAII to RoleColors(
            intArrayOf(0xff7eb6, 0x7fd8ff, 0xffe066),
            intArrayOf(0xffb3d9, 0xa0f0ff, 0xfff3a0, 0xd9b8ff, 0xffffff), 0xff5fa2, 0xffd1e8,
        ),
    )

    /** 主题色 → 同一套结构。 */
    private fun themeColors(theme: ThemeColors): RoleColors {
        val primary = theme.primary
        val accent = theme.accent
        val secondary = theme.secondary
        fun spark(hex: Int) = vivid(hex, 0.6, 0.58, 0.8)
        return RoleColors(
            intArrayOf(vivid(accent, 0.55, 0.3, 0.7), vivid(primary, 0.45, 0.25, 0.75), vivid(secondary, 0.5, 0.3, 0.7)),
            intArrayOf(spark(accent), spark(primary), spark(secondary), 0xffffff),
            spark(accent),
            vivid(accent, 0.5, 0.75, 0.88),
        )
    }

    /** mixed：鲜艳配色的色相往主题强调色转 40%，第一块色块直接用主题强调色。 */
    private fun mixColors(role: RoleColors, theme: ThemeColors): RoleColors {
        val target = hsl(theme.accent)
        if (target[1] < MIX_MIN_SATURATION) return role
        val themed = themeColors(theme)
        fun lean(hex: Int): Int {
            val (h, s, l) = hsl(hex).let { Triple(it[0], it[1], it[2]) }
            if (s < 0.05) return hex
            return hex(rgbOf(doubleArrayOf(mixHue(h, target[0], 0.4), s, l)))
        }
        return RoleColors(
            intArrayOf(themed.blocks[0], *role.blocks.drop(1).map(::lean).toIntArray()),
            intArrayOf(themed.sparks[0], *role.sparks.drop(1).map(::lean).toIntArray()),
            themed.accent,
            lean(role.glow),
        )
    }

    /**
     * 一个镜头的调色板：paper 与背景反差；ink 在深浅两色里挑与所有色块最低对比度最大的一个，
     * 再把对比度不够的色块推亮 / 推暗。
     */
    fun resolvePalette(role: PaletteRole, theme: ThemeColors, mode: HanabiColorMode): HanabiPalette {
        val base = ROLES[role] ?: ROLES.getValue(PaletteRole.NIGHT)
        val colors = when (mode) {
            HanabiColorMode.THEME -> themeColors(theme)
            HanabiColorMode.MIXED -> mixColors(base, theme)
            HanabiColorMode.VIVID -> base
        }
        val paper = if (luminance(theme.background) > 0.4) DARK_INK else LIGHT_INK
        fun worst(ink: Int) = colors.blocks.minOf { contrast(it, ink) }
        val ink = if (worst(DARK_INK) >= worst(LIGHT_INK)) DARK_INK else LIGHT_INK
        return HanabiPalette(
            ink = ink,
            paper = paper,
            blocks = colors.blocks.map { separate(it, ink) },
            sparks = colors.sparks.toList(),
            accent = colors.accent,
            glow = colors.glow,
        )
    }
}
