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

    // ---- 内置主题命名 / 描述表（上游 themeNameTable.ts / themeDescriptionTable.ts）----

    private const val NEUTRAL_SATURATION_CEILING = 0.12
    private const val BUILTIN_NAME_SUFFIX = " Built-in"

    private val NEUTRAL_PREFIXES = listOf("月白", "银灰", "素墨", "雾白", "灰烬")

    private data class HuePrefixBucket(val maxHue: Double, val prefixes: List<String>)

    private val HUE_PREFIX_BUCKETS = listOf(
        HuePrefixBucket(20.0, listOf("绯色", "朱砂", "珊瑚", "赤霞", "石榴")),
        HuePrefixBucket(45.0, listOf("琥珀", "暮光", "橘光", "麦浪", "落日")),
        HuePrefixBucket(70.0, listOf("鎏金", "稻香", "芒草", "秋黄", "沙丘")),
        HuePrefixBucket(105.0, listOf("新柳", "青苔", "竹露", "草木", "春芜")),
        HuePrefixBucket(165.0, listOf("苔痕", "松风", "薄荷", "翡翠", "深林")),
        HuePrefixBucket(205.0, listOf("潮汐", "雾蓝", "海雾", "天青", "汀洲")),
        HuePrefixBucket(255.0, listOf("深蓝", "靛青", "群青", "远洋", "蓝调")),
        HuePrefixBucket(300.0, listOf("紫烟", "丁香", "暮霭", "紫棠", "薰衣")),
        HuePrefixBucket(360.0, listOf("玫影", "桃夭", "藕荷", "蔷薇", "胭脂")),
    )

    private val LIGHT_SUFFIXES = listOf("破晓", "晨光", "微光", "初雪", "白昼", "浮云", "日砂")
    private val DARK_SUFFIXES = listOf("子夜", "夜色", "深潭", "暗涌", "沉夜", "夜航", "星屑")

    private enum class DescriptionFamily { WARM, GOLD, GREEN, BLUE, PURPLE, NEUTRAL }

    private val LIGHT_DESCRIPTIONS = mapOf(
        DescriptionFamily.WARM to listOf(
            "阳光落在窗台上，我忽然想起了那年的夏天。",
            "橘子汽水的味道，一整个下午都没有散去。",
            "我把心事晒在阳台，风一吹就全都跑掉了。",
            "热气腾腾的黄昏里，我们谁也没有先开口。",
            "像是握着一颗刚出炉的糖，烫手却舍不得放。",
        ),
        DescriptionFamily.GOLD to listOf(
            "麦田的风从耳边掠过，我又想起那条回家的路。",
            "午后的光把一切都镀成蜜色，时间慢得像糖。",
            "我把耳机塞进耳朵，整个世界忽然温柔起来。",
            "阳光穿过树叶的缝隙，落成一地细碎的金子。",
            "骑车经过那条巷子时，风里全是稻草的味道。",
        ),
        DescriptionFamily.GREEN to listOf(
            "雨后的青草味钻进鼻腔，我忽然想去很远的地方。",
            "推开窗，整个春天都涌了进来，我却说不出话。",
            "阳光落在叶脉上，我数着它们发呆了一下午。",
            "山间的风很轻，把我心里的褶皱也抚平了。",
            "我躺在草地上，听见这个世界安静地生长。",
        ),
        DescriptionFamily.BLUE to listOf(
            "海风吹过晾晒的白衬衫，那年夏天还没有结束。",
            "推开窗是一整片蓝，我忽然不想去任何地方了。",
            "天空蓝得不像话，我把心事都寄给了云。",
            "清晨的水汽还没散，整座城市都是浅蓝色的。",
            "我沿着河堤走了很久，风一直安静地陪着我。",
        ),
        DescriptionFamily.PURPLE to listOf(
            "薰衣草的味道很淡，像一段快要忘掉的心事。",
            "黄昏把云染成淡紫，我站在原地看了很久。",
            "梦醒之后天光微紫，我还留在昨夜的情节里。",
            "紫丁香开了满树，我却只想起一个人的名字。",
            "我把那封信折成四折，藏进了春天的口袋里。",
        ),
        DescriptionFamily.NEUTRAL to listOf(
            "灰白的天空下，我把耳机音量调到了最大。",
            "雾还没散，整座城市都像一张过曝的旧照片。",
            "我在空荡的房间里坐着，阳光淡得几乎没有。",
            "所有颜色都退去了，只剩下我和这段旋律。",
            "冬天的早晨很安静，我听见自己呼吸的声音。",
        ),
    )

    private val DARK_DESCRIPTIONS = mapOf(
        DescriptionFamily.WARM to listOf(
            "余温还留在指尖，夜色已经漫过了整条街。",
            "炉火熄了，我仍坐在原地想那句没说完的话。",
            "深夜的红灯一闪一闪，像谁没能说出口的爱。",
            "我在暗处点了一支烟，把心事烧成了灰烬。",
            "热烈过后的沉默里，我听见自己的心跳。",
        ),
        DescriptionFamily.GOLD to listOf(
            "路灯把影子拉得很长，我一个人慢慢走回去。",
            "夜里的灯火像散落的碎金，我数着它们入睡。",
            "我在黑暗里回忆那个金色的下午，久久不愿醒。",
            "秋夜的风有点凉，可我还是不想早点回家。",
            "屋里只剩一盏暖灯，照着我还没写完的信。",
        ),
        DescriptionFamily.GREEN to listOf(
            "深林的夜没有星星，只有风穿过树梢的声音。",
            "我在暗绿色的夜里走着，像走进了一场旧梦。",
            "夜露沾湿了裤脚，我还舍不得离开这片安静。",
            "整座山都睡着了，只有我的心事还醒着。",
            "苔藓在黑暗里悄悄蔓延，像我没说出口的思念。",
        ),
        DescriptionFamily.BLUE to listOf(
            "深夜的海把所有声音都吞掉了，只剩下呼吸。",
            "我在蓝色的黑暗里漂着，谁也找不到我。",
            "窗外下着雨，我把整个夜晚都听成了潮声。",
            "星星沉在海底，我在岸上等一句晚安。",
            "午夜的车窗外一片深蓝，我不想到站。",
        ),
        DescriptionFamily.PURPLE to listOf(
            "暮色一寸寸沉下去，我的心事也跟着沉了。",
            "紫色的夜里我做了一个梦，梦里全是旧时光。",
            "霓虹把夜色染成暧昧的紫，我不敢多看一眼。",
            "我在深夜反复播放这首歌，像反复回到了过去。",
            "月光穿过窗帘的缝，把我的孤独照得很轻。",
        ),
        DescriptionFamily.NEUTRAL to listOf(
            "黑白的夜里，我把所有心事都调成了静音。",
            "墨色漫过窗台，我在这片安静里慢慢沉下去。",
            "我关掉了所有的灯，只留这首歌陪着我。",
            "深夜的房间没有颜色，只有旋律在轻轻发亮。",
            "世界安静得像一场默片，而我是唯一的观众。",
        ),
    )

    private fun pickFrom(items: List<String>, random: Random): String = items[random.nextInt(items.size)]

    private fun pickNames(palette: CoverPalette, random: Random): Pair<String, String> {
        val prefixes = if (palette.baseSaturation < NEUTRAL_SATURATION_CEILING) {
            NEUTRAL_PREFIXES
        } else {
            HUE_PREFIX_BUCKETS.firstOrNull { palette.baseHue < it.maxHue }?.prefixes
                ?: HUE_PREFIX_BUCKETS.last().prefixes
        }
        val prefix = pickFrom(prefixes, random)
        return (prefix + pickFrom(LIGHT_SUFFIXES, random) + BUILTIN_NAME_SUFFIX) to
            (prefix + pickFrom(DARK_SUFFIXES, random) + BUILTIN_NAME_SUFFIX)
    }

    private fun descriptionFamily(palette: CoverPalette): DescriptionFamily {
        if (palette.baseSaturation < NEUTRAL_SATURATION_CEILING) return DescriptionFamily.NEUTRAL
        val hue = palette.baseHue
        return when {
            hue < 45.0 || hue >= 330.0 -> DescriptionFamily.WARM
            hue < 105.0 -> DescriptionFamily.GOLD
            hue < 165.0 -> DescriptionFamily.GREEN
            hue < 255.0 -> DescriptionFamily.BLUE
            else -> DescriptionFamily.PURPLE
        }
    }

    private fun pickDescriptions(palette: CoverPalette, random: Random): Pair<String, String> {
        val family = descriptionFamily(palette)
        return pickFrom(LIGHT_DESCRIPTIONS.getValue(family), random) to
            pickFrom(DARK_DESCRIPTIONS.getValue(family), random)
    }

    /** 与上游 `generateBuiltinDualTheme` 同义：可选封面色，返回可编辑的亮 / 暗双主题。 */
    fun generate(coverColors: List<String> = emptyList(), random: Random = Random.Default): DualTheme {
        val palette = analyzeCoverPalette(coverColors, random)
        val (lightName, darkName) = pickNames(palette, random)
        val (lightDesc, darkDesc) = pickDescriptions(palette, random)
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
