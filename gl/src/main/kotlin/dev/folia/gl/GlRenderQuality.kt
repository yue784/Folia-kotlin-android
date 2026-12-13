package dev.folia.gl

/** 上游 `LyricAntialias`：auto 表示用样式自己的默认，on/off 是强制开关。 */
enum class GlAntialias(val key: String) {
    AUTO("auto"),
    ON("on"),
    OFF("off"),
    ;

    companion object {
        fun fromKey(key: String?): GlAntialias = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/**
 * 歌词画布的渲染质量档位，逐项移植自上游 `src/utils/lyricRenderQuality.ts`。
 *
 * 上游把「动画与性能」里的全局挡位（`lyric_render_quality`）与各样式 tuning 里的
 * 覆盖合在一起，得到样式实际使用的 `scale` + `antialias`。本端目前只有全局挡位，
 * 样式覆盖等各样式落地时再按同一套常量接入。
 *
 * 数值纪律：合法倍率只有 0.5 / 0.75 / 1 / 1.5 / 2 五档，默认 1；抗锯齿只有
 * auto / on / off，默认 auto（跟随样式自己的默认）。
 */
data class GlRenderQuality(
    val scale: Float = 1f,
    val antialias: GlAntialias = GlAntialias.AUTO,
) {
    companion object {
        /** 上游 `LYRIC_RENDER_QUALITY_STORAGE_KEY`。 */
        const val STORAGE_KEY = "lyric_render_quality"

        const val DEFAULT_SCALE = 1f

        /** 上游 `LYRIC_RENDER_SCALES`，顺序保持一致。 */
        val SCALES = floatArrayOf(0.5f, 0.75f, 1f, 1.5f, 2f)

        /** 上游 `MAX_LYRIC_PIXEL_RATIO`：超采样后最多 3 倍，再高显存/填充率吃不消。 */
        const val MAX_PIXEL_RATIO = 3f

        val DEFAULT = GlRenderQuality()

        /** 上游 `isLyricRenderScale`：只认五个合法档位，不做区间夹取。 */
        fun isScale(value: Float): Boolean = SCALES.any { it == value }

        /**
         * 上游 `normalizeLyricRenderQuality`：缺的、不认识的取默认。
         *
         * 入参用字符串是因为本端设置以字符串形式落库（与既有 `LyricStyleSettings` 一致）。
         */
        fun normalize(rawScale: String?, rawAntialias: String?): GlRenderQuality {
            val scale = rawScale?.toFloatOrNull()?.takeIf { isScale(it) } ?: DEFAULT_SCALE
            return GlRenderQuality(scale, GlAntialias.fromKey(rawAntialias))
        }

        /**
         * 上游 `resolveLyricPixelRatio`：样式自己的默认密度乘上倍率。
         * 放大时不超过 [max]（且不低于原始密度），缩小时如实生效。
         */
        fun resolvePixelRatio(base: Float, scale: Float, max: Float = MAX_PIXEL_RATIO): Float {
            val safeBase = if (base.isFinite() && base > 0f) base else 1f
            val ratio = safeBase * scale
            return if (scale > 1f) maxOf(safeBase, minOf(ratio, max)) else ratio
        }

        /** 上游 `resolveLyricAntialias`：auto 用样式自己的默认。 */
        fun resolveAntialias(mode: GlAntialias, styleDefault: Boolean): Boolean = when (mode) {
            GlAntialias.AUTO -> styleDefault
            GlAntialias.ON -> true
            GlAntialias.OFF -> false
        }
    }
}
