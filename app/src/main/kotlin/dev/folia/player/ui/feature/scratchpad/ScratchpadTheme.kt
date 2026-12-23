package dev.folia.player.ui.feature.scratchpad

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 速记簿的配色（对应 major `scratchpadLook.ts` + `scratchpad.css` 的 `--scratchpad-*` 变量）。
 *
 * 纸与墨固定；面板中性灰阶跟主题深浅；点缀色跟主题强调色走，按画在什么上面钳住亮度。
 */
@Immutable
data class ScratchpadColors(
    val isDark: Boolean,
    val paper: Color,
    val ink: Color,
    val rail: Color,
    val sheet: Color,
    val raise: Color,
    val fresh: Color,
    val press: Color,
    val hollow: Color,
    val text: Color,
    val textSoft: Color,
    val rule: Color,
    val mark: Color,
    val markWall: Color,
    val markDark: Color,
    val scrim: Color,
    val veil: Color,
    val expandedTextSoft: Color,
    val wallShadow: Color,
    val film: Color,
    val filmRaise: Color,
    val filmHole: Color,
    val filmInk: Color,
    val filmEdge: Color,
    val panelShadow: Color,
    // 卡片固定色
    val noteBg: Color,
    val noteHoverBg: Color,
    val noteInk: Color,
    val noteMeta: Color,
    val photoBg: Color,
    val photoHoverBg: Color,
    val photoInk: Color,
    val catalogHoverBg: Color,
    val danger: Color,
    val white: Color,
) {
    val isDaylight: Boolean get() = !isDark
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val hp = ((h % 1f) + 1f) % 1f * 6f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r1, g1, b1) = when (hp.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    return Color((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f), 1f)
}

private fun rgbToHsl(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val l = (maxC + minC) / 2f
    val d = maxC - minC
    if (d < 1e-5f) return Triple(0f, 0f, l)
    val s = d / (1f - abs(2f * l - 1f))
    val h = when (maxC) {
        r -> ((g - b) / d + if (g < b) 6f else 0f) / 6f
        g -> ((b - r) / d + 2f) / 6f
        else -> ((r - g) / d + 4f) / 6f
    }
    return Triple(h, s, l)
}

private fun clampLightness(accent: Color, minL: Float? = null, maxL: Float? = null): Color {
    val (h, s, l) = rgbToHsl(accent)
    val target = when {
        minL != null && l < minL -> minL
        maxL != null && l > maxL -> maxL
        else -> l
    }
    if (target == l) return accent
    return hslToColor(h, s, target)
}

object ScratchpadPalette {
    private val PAPER = Color(0xFFF4F0E6)
    private val INK = Color(0xFF141414)

    fun of(accent: Color, isDark: Boolean): ScratchpadColors {
        // 点缀色：纸上 L≤0.52；暗墙 L≥0.62；日光墙 L≤0.5；胶片（永远黑）同暗墙。
        val mark = clampLightness(accent, maxL = 0.52f)
        val markWallDark = clampLightness(accent, minL = 0.62f)
        val markWallLight = clampLightness(accent, maxL = 0.5f)
        val markWall = if (isDark) markWallDark else markWallLight
        return if (isDark) {
            ScratchpadColors(
                isDark = true,
                paper = PAPER,
                ink = INK,
                rail = Color(0xFF18181A),
                sheet = Color(0xFF232226),
                raise = Color(0xFF313134),
                fresh = Color(0xFF38383C),
                press = Color(0xFF3E3E42),
                hollow = Color(0xFF18181A),
                text = Color(0xFFF4F1EA),
                textSoft = Color(0xFFF4F1EA).copy(alpha = 0.62f),
                rule = Color(0xFFF4F1EA).copy(alpha = 0.05f),
                mark = mark,
                markWall = markWall,
                markDark = markWallDark,
                scrim = Color(0xFF0C0B10).copy(alpha = 0.80f),
                veil = Color(0xFF0C0B10).copy(alpha = 0.86f),
                expandedTextSoft = Color(0xFFF4F1EA).copy(alpha = 0.80f),
                wallShadow = Color(0f, 0f, 0f, 0.70f),
                film = Color(0xFF121212),
                filmRaise = Color(0xFF1A1A1C),
                filmHole = Color(0xFFECE6D8).copy(alpha = 0.26f),
                filmInk = Color(0xFFF4F1EA),
                filmEdge = Color(0xFFD9A35C),
                panelShadow = Color(0f, 0f, 0f, 0.42f),
                noteBg = Color(0xFFEFE9DC),
                noteHoverBg = Color(0xFFF6F1E6),
                noteInk = Color(0xFF1D1A16),
                noteMeta = Color(0xFF6B6255),
                photoBg = Color(0xFFECE6D8),
                photoHoverBg = Color(0xFFF3EEE2),
                photoInk = Color(0xFF3A332A),
                catalogHoverBg = Color(0xFFF8F5EE),
                danger = Color(0xFFC8442F),
                white = Color.White,
            )
        } else {
            ScratchpadColors(
                isDark = false,
                paper = PAPER,
                ink = INK,
                rail = Color(0xFFDCDCDE),
                sheet = Color(0xFFEDEDEF),
                raise = Color(0xFFE2E2E5),
                fresh = Color(0xFFD6D6DA),
                press = Color(0xFFD0D0D4),
                hollow = Color(0xFFDCDCDE),
                text = Color(0xFF141414),
                textSoft = Color(0xFF141414).copy(alpha = 0.62f),
                rule = Color(0xFF141414).copy(alpha = 0.07f),
                mark = mark,
                markWall = markWall,
                markDark = markWallDark,
                scrim = Color(0xFFEBE9E4).copy(alpha = 0.80f),
                veil = Color(0xFFEBE9E4).copy(alpha = 0.90f),
                expandedTextSoft = Color(0xFF141414).copy(alpha = 0.76f),
                wallShadow = Color(1f, 1f, 1f, 0.80f),
                film = Color(0xFFF6F4EF),
                filmRaise = Color(0xFFFFFFFF),
                filmHole = Color(0xFF141210).copy(alpha = 0.16f),
                filmInk = Color(0xFF1A1714),
                filmEdge = Color(0xFF94621F),
                panelShadow = Color(0xFF2A231B).copy(alpha = 0.18f),
                noteBg = Color(0xFFEFE9DC),
                noteHoverBg = Color(0xFFF6F1E6),
                noteInk = Color(0xFF1D1A16),
                noteMeta = Color(0xFF6B6255),
                photoBg = Color(0xFFECE6D8),
                photoHoverBg = Color(0xFFF3EEE2),
                photoInk = Color(0xFF3A332A),
                catalogHoverBg = Color(0xFFF8F5EE),
                danger = Color(0xFFC8442F),
                white = Color.White,
            )
        }
    }
}

val LocalScratchpadColors = staticCompositionLocalOf<ScratchpadColors?> { null }

/** 速记簿配色：优先取 CompositionLocal（宿主按主题算好的那一份），否则现算一份。 */
object ScratchpadTheme {
    val colors: ScratchpadColors
        @Composable
        @ReadOnlyComposable
        get() = LocalScratchpadColors.current ?: ScratchpadPalette.of(FoliaTheme.colors.accent, FoliaTheme.colors.isDark)
}
