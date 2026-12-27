package dev.folia.domain.lyrics.miro

/**
 * 米偌调参（上游 `components/visualizer/miro/tuning.ts` 的 `MiroTuning`）。
 *
 * 归一化规则与上游 `normalize` 一致：`snowNight` 只在未开启背景透明时成立；
 * `themeColorMix` 夹在 0..1。上游「合并补丁时打开雪夜会强制关闭透明」的语义
 * 由设置写入层（面板 / 快捷控件）按同一规则同时写两个键。
 */
data class MiroTuning(
    val snowNight: Boolean = false,
    val swapTranslation: Boolean = false,
    val transparent: Boolean = false,
    val keywordColors: Boolean = true,
    val themeColorMix: Float = 1f,
) {
    companion object {
        val DEFAULT = MiroTuning()

        fun normalize(
            snowNight: Boolean,
            swapTranslation: Boolean,
            transparent: Boolean,
            keywordColors: Boolean,
            themeColorMix: Float,
        ): MiroTuning = MiroTuning(
            snowNight = snowNight && !transparent,
            swapTranslation = swapTranslation,
            transparent = transparent,
            keywordColors = keywordColors,
            themeColorMix = themeColorMix.coerceIn(0f, 1f),
        )
    }
}
