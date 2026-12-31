package dev.folia.domain.model

/**
 * 歌词画布的全局分辨率与抗锯齿（上游 `lyricRenderQuality.ts`）：
 * 全局挡位存在「动画与性能」里，各样式 tuning 里有自己的覆盖；
 * 覆盖为 `global` 时跟随全局，具体值则优先。
 */
data class LyricRenderQuality(
    val scale: String = "1",
    val antialias: String = "auto",
) {
    val scaleFactor: Double
        get() = when (scale) {
            "0.5" -> 0.5
            "0.75" -> 0.75
            "1" -> 1.0
            "1.5" -> 1.5
            "2" -> 2.0
            else -> 1.0
        }

    /** 抗锯齿是否开启；`auto` 用样式自己的默认（上游 `resolveLyricAntialias`）。 */
    fun resolveAntialias(styleDefault: Boolean): Boolean = when (antialias) {
        "on" -> true
        "off" -> false
        else -> styleDefault
    }

    /** 实际像素密度（上游 `resolveLyricPixelRatio`）；超采样上限 3×。 */
    fun resolvePixelRatio(base: Double, max: Double = 3.0): Double {
        val safeBase = if (base.isFinite() && base > 0.0) base else 1.0
        val ratio = safeBase * scaleFactor
        return if (scaleFactor > 1.0) maxOf(safeBase, minOf(ratio, max)) else ratio
    }

    companion object {
        const val KEY_SCALE = "lyric_render_scale"
        const val KEY_ANTIALIAS = "lyric_antialias"

        val DEFAULT = LyricRenderQuality()

        fun fromSettings(settings: Map<String, String>): LyricRenderQuality =
            LyricRenderQuality(
                scale = TemperaStyleCodec.normalizeRenderScale(settings[KEY_SCALE])
                    .takeIf { it != "global" } ?: "1",
                antialias = when (settings[KEY_ANTIALIAS]) {
                    "auto", "on", "off" -> settings[KEY_ANTIALIAS]!!
                    else -> "auto"
                },
            )

        /** 样式覆盖叠全局挡位（上游 `resolveLyricRenderQuality`）。 */
        fun resolve(global: LyricRenderQuality, overrideScale: String, overrideAntialias: String): LyricRenderQuality {
            val scale = TemperaStyleCodec.normalizeRenderScale(overrideScale)
                .takeIf { it != "global" } ?: global.scale
            val antialias = if (overrideAntialias == "on" || overrideAntialias == "off") {
                overrideAntialias
            } else {
                global.antialias
            }
            return LyricRenderQuality(scale, antialias)
        }

    }
}
