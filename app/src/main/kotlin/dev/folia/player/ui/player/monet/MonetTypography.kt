package dev.folia.player.ui.player.monet

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.player.R

/**
 * 莫奈歌词字体。
 *
 * 衬线档内置「獅尾四季春加糖 SC」（SIL OFL 1.1）——与上游 `BUILTIN_FONT_STACKS.serif`
 * 用的是同一款字：以思源宋体为底、去掉右侧三角形衬线并加粗横笔，所以既有宋体的
 * 书卷气，又不会像细宋体那样在大屏上发虚。
 *
 * 字体做了子集化（CJK 基本区 + 标点 + 假名 + 拉丁，约 2.2 万字形 / 13 MB），
 * 极少数扩展区生僻字会由系统字体接管，风格略有出入但不会显示成方框。
 */
private val SweiSpringSugar = FontFamily(
    Font(R.font.monet_serif, FontWeight.Normal),
    // 同一份字形注册到常用的几档：四季春只有一档字重，缺档时 Compose 会回退到系统字体，
    // 屏幕上就变成黑体——那比「没有加粗」难看得多。
    Font(R.font.monet_serif, FontWeight.Medium),
    Font(R.font.monet_serif, FontWeight.SemiBold),
    Font(R.font.monet_serif, FontWeight.Bold),
)

/** 把设置里的档位映射成可用的 [FontFamily]。 */
fun MonetLyricFontStyle.toFontFamily(): FontFamily = when (this) {
    MonetLyricFontStyle.SERIF -> SweiSpringSugar
    MonetLyricFontStyle.SANS -> FontFamily.SansSerif
    MonetLyricFontStyle.MONO -> FontFamily.Monospace
}
