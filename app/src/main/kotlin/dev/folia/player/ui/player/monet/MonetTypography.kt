package dev.folia.player.ui.player.monet

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import dev.folia.domain.model.FontStyle as FoliaFontStyle
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.player.R

/**
 * 莫奈歌词字体。
 *
 * 上游 `resolveThemeFontStack(theme)` 按主题的 `fontStyle` 取内置字体栈：
 *  - `serif`：`"獅尾四季春加糖SC"`（SIL OFL 1.1，本端内置 `res/font/monet_serif.ttf` 子集）；
 *  - `sans`：Inter / Noto Sans CJK 等无衬线（走系统无衬线）；
 *  - `mono`：IBM Plex Mono / monospace（走系统等宽）。
 *
 * 副字幕默认继承歌词字体（上游 `subtitleFontInheritsLyrics` 默认 true），因此同一解析即可。
 */
private val SweiSpringSugar = FontFamily(
    Font(R.font.monet_serif, FontWeight.Normal),
    Font(R.font.monet_serif, FontWeight.Medium),
    Font(R.font.monet_serif, FontWeight.SemiBold),
    Font(R.font.monet_serif, FontWeight.Bold),
)

/** 其它样式沿用既有设置档位的映射。 */
fun MonetLyricFontStyle.toFontFamily(): FontFamily = when (this) {
    MonetLyricFontStyle.SERIF -> SweiSpringSugar
    MonetLyricFontStyle.SANS -> FontFamily.SansSerif
    MonetLyricFontStyle.MONO -> FontFamily.Monospace
}

/** 主题字体档位 → Compose 字体族（上游 `BUILTIN_FONT_STACKS` 的对应物）。 */
fun FoliaFontStyle.toMonetFontFamily(): FontFamily = when (this) {
    FoliaFontStyle.SERIF -> SweiSpringSugar
    FoliaFontStyle.SANS -> FontFamily.SansSerif
    FoliaFontStyle.MONO -> FontFamily.Monospace
}

/** 把 Compose 字体族解析成 Android [Typeface]，供 Canvas 原生 `Paint` 绘制（渐变 / 光晕 / 遮罩）。 */
@Composable
fun rememberMonetTypeface(fontStyle: FoliaFontStyle, fontWeight: Int): Typeface {
    val family = fontStyle.toMonetFontFamily()
    val weight = FontWeight(fontWeight.coerceIn(100, 900))
    val resolver = LocalFontFamilyResolver.current
    return remember(family, weight) {
        val resolved = resolver.resolve(
            fontFamily = family,
            fontWeight = weight,
            fontStyle = ComposeFontStyle.Normal,
            fontSynthesis = FontSynthesis.All,
        )
        resolved.value as? Typeface
            ?: Typeface.create("sans-serif", if (weight.weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
}
