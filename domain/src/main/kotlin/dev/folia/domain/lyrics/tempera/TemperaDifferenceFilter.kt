package dev.folia.domain.lyrics.tempera

/** 归一化到 0..1 的 RGB（上游 `temperaDifferenceFilter.ts` 的 uniform 值）。 */
data class TemperaRgb(val r: Double, val g: Double, val b: Double) {
    val luminance: Double get() = r * 0.2126 + g * 0.7152 + b * 0.0722
}

/**
 * 歌词层单 pass 反色/染色滤镜的参数（上游 `temperaDifferenceFilter.ts`）。
 * 渲染层用这组 uniform 实现 GLSL：采样底层已画内容，按与纸/墨的亮度距离选色，
 * 渐变模式下再用色带着色。
 */
data class TemperaDifferenceSpec(
    val ink: TemperaRgb,
    val paper: TemperaRgb,
    /** threshold - 0.5；正值偏向选墨色。 */
    val bias: Double,
    /** 四个色带停靠点；null 表示纯墨/纸反色。 */
    val tintStops: List<TemperaRgb>?,
    /** 0（无色带）或 1（有色带）。 */
    val tintAmount: Double,
    /** true = 采样底图反色；false = 仅染色形态（不读底图）。 */
    val inversion: Boolean,
) {
    val inkLuminance: Double get() = ink.luminance
    val paperLuminance: Double get() = paper.luminance

    companion object {
        private val REC709 = doubleArrayOf(0.2126, 0.7152, 0.0722)

        private fun toNormalizedRgb(color: String, fallback: DoubleArray): TemperaRgb {
            val channels = TemperaColorUtil.parseColorChannels(color) ?: return TemperaRgb(fallback[0], fallback[1], fallback[2])
            return TemperaRgb(channels.r / 255.0, channels.g / 255.0, channels.b / 255.0)
        }

        /**
         * 与上游 `createTemperaDifferenceFilter` 的参数解析一致。
         * @param threshold 0..1，0.5 为中性
         * @param tint 色带（至少 2 项才生效）；否则忽略
         * @param inversion 默认 true
         */
        fun resolve(
            ink: String,
            paper: String,
            threshold: Double? = null,
            tint: List<String>? = null,
            inversion: Boolean = true,
        ): TemperaDifferenceSpec {
            val inkRgb = toNormalizedRgb(ink, doubleArrayOf(1.0, 1.0, 1.0))
            val paperRgb = toNormalizedRgb(paper, doubleArrayOf(0.0, 0.0, 0.0))
            val effectiveTint = if (tint != null && tint.size >= 2) tint else null
            val stops = if (effectiveTint != null) {
                List(4) { index ->
                    toNormalizedRgb(
                        effectiveTint[minOf(index, effectiveTint.size - 1)],
                        doubleArrayOf(inkRgb.r, inkRgb.g, inkRgb.b),
                    )
                }
            } else {
                null
            }
            return TemperaDifferenceSpec(
                ink = inkRgb,
                paper = paperRgb,
                bias = (threshold ?: 0.5) - 0.5,
                tintStops = stops,
                tintAmount = if (effectiveTint != null) 1.0 else 0.0,
                inversion = inversion,
            )
        }

        /** 上游 `createTemperaTextFilter`：无渐变且关闭反色时返回 null（该层不加滤镜）。 */
        fun forTextLayer(palette: TemperaPalette, inversion: Boolean): TemperaDifferenceSpec? {
            if (!inversion && palette.textGradient == null) return null
            return resolve(
                ink = palette.ink,
                paper = palette.paper,
                tint = palette.textGradient,
                inversion = inversion,
            )
        }
    }
}
