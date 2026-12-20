package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.diorama.DioramaGeometryVisibility
import dev.folia.domain.lyrics.diorama.DioramaTuning
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.WordColor

/**
 * 镜台场景的「已提交快照」：与视口尺寸、GL 上下文无关，由 Compose 层（主线程）在歌词/主题/设置变化时
 * 构造，交给 GL 线程消费。尺寸相关的一切（投影、缩放 FBO、栅格纹理）都在 GL 线程按当前 surface 重建。
 *
 * 对应上游 VisualizerDiorama 的 `committedSong` + theme + tuning + 主题字色的组合。
 * 歌词时间线/渲染提示在这里预先算好，避免 GL 线程重复解析。
 */
internal data class DioramaPrepared(
    /** 提交门的歌曲种子（字符串）；决定路径/粒子/镜头的确定性。 */
    val seed: String,
    /** 有效歌词行（纯音乐时为幻影行）。秒制 DioramaLine 由 [lines] 转换。 */
    val lines: List<Line>,
    /** 主题色：primary/accent/secondary/background，均为 sRGB hex 长整型（0xRRGGBB）。 */
    val primaryColor: Long,
    val accentColor: Long,
    val secondaryColor: Long,
    val backgroundColor: Long,
    /** AI/主题关键字着色。 */
    val wordColors: List<WordColor>,
    /** 用户调参（已经 sanitized 一次）。 */
    val tuning: DioramaTuning,
    /** 动画强度档位（calm/normal/chaotic），决定 subMode 预设。 */
    val intensityKey: String,
    /** 全局歌词字号缩放（上游 lyricsFontScale）。 */
    val lyricsFontScale: Double,
    /** 主题字体：serif（内置四季春）/sans/mono，解析 Typeface 用。 */
    val fontStyleKey: String,
    /** 字体粗细（上游 resolveThemeFontWeight(theme,700)）。 */
    val fontWeight: Int,
    /** 节拍表（毫秒），由 PlayViewModel 的 BeatGrid 传入。 */
    val beatsMs: List<Long>,
    val downbeatsMs: List<Long>,
    /** 智能动感 `diorama.ripple` 的效果强度 0..2（0 = 关闭）。 */
    val beatStrength: Float,
    /** 歌词总时长（毫秒），纯音乐尾奏镜头用。 */
    val durationMs: Long,
) {
    /** 单行：保留解析后的原始行（字素时间线要按它构建），以及镜台秒制视图。 */
    data class Line(
        val parsed: ParsedLyricLine,
        val view: dev.folia.domain.lyrics.diorama.DioramaLine,
        /** 渲染结束毫秒（buildLineRenderHints.renderEndMs）。 */
        val renderEndMs: Long,
        /** 本行字素时间线（GL 线程逐帧不复算）。 */
        val timeline: List<LyricGraphemeTiming.GraphemeTiming>,
    )

    val geometryVisibility: DioramaGeometryVisibility get() = tuning.geometryVisibility
}
