package dev.folia.player.ui.player.lyric.miro

import androidx.compose.ui.graphics.toArgb
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.roundToInt

/**
 * 米偌的纸面与主题调色板（上游 `components/visualizer/miro/miroPaper.ts` +
 * `utils/colorMix.ts`）。颜色统一用 Android ARGB Int，通道混合与上游 `mixColors`
 * 同样四舍五入到 0..255，alpha 取 `round(alpha * 255)`。
 */
internal data class MiroPalette(
    val center: Int,
    val edge: Int,
    val wave: Int,
    val ink: Int,
    val caption: Int,
)

internal object MiroColors {

    fun mix(from: Int, to: Int, amount: Float, alpha: Float = 1f): Int {
        val a = amount.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val f = (from ushr shift) and 0xFF
            val t = (to ushr shift) and 0xFF
            return (f + (t - f) * a).roundToInt().coerceIn(0, 255)
        }
        val aa = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (aa shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    fun paperColors(light: Boolean): IntArray = if (light) {
        intArrayOf(0xFFFFFBEE.toInt(), 0xFFDBD7C6.toInt(), 0x1A494635)
    } else {
        intArrayOf(0xFF21485A.toInt(), 0xFF070F20.toInt(), 0x3299E5FF)
    }
}

/**
 * 上游 `miroPalette(theme, subtitleTheme = theme, isDaylight, themeColorMix)`：
 * `mix = 0` 用米偌原色，`mix = 1` 让纸面/波纹/歌词/字幕完全跟随主题。
 */
internal fun miroPalette(colors: FoliaColors, light: Boolean, mix: Float): MiroPalette {
    val paper = MiroColors.paperColors(light)
    val background = colors.background.toArgb()
    val accent = colors.accent.toArgb()
    val primary = colors.primary.toArgb()
    val secondary = colors.secondary.toArgb()

    fun blend(original: Int, target: Int): Int = when {
        mix <= 0f -> original
        mix >= 1f -> target
        else -> MiroColors.mix(original, target, mix)
    }

    return MiroPalette(
        center = blend(paper[0], MiroColors.mix(background, accent, 0.18f)),
        edge = blend(paper[1], background),
        wave = MiroColors.mix(
            if (light) 0xFF494635.toInt() else 0xFF99E5FF.toInt(),
            accent,
            mix,
            if (light) 26f / 255f else 50f / 255f,
        ),
        ink = blend(if (light) 0xFF111925.toInt() else 0xFFFFF9EB.toInt(), primary),
        caption = blend(if (light) 0xFF6A5941.toInt() else 0xFFFFDA98.toInt(), secondary),
    )
}
