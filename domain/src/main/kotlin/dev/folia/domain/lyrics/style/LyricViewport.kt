package dev.folia.domain.lyrics.style

/**
 * 手机端歌词可用区（横竖屏）的统一度量。
 *
 * `LyricStage` 已经把系统栏 / 顶部 Chrome / 底部胶囊与字幕扣掉了，
 * 传进各样式的是「真正留给歌词的矩形」。手机竖屏通常是 345×632dp，
 * 横屏只有 788×253dp——竖屏是**宽度**吃紧，横屏是**高度**吃紧。
 *
 * 旧实现里流光 / 倾诉 / 云阶只在竖屏按宽度收字号，横屏时靠 `heightDp / 3.2`
 * 这样的一维 cap 兜底；心象完全没有高度约束，群唱则完全按宽度排。结果同一个
 * 样式在两种方向下要么字大得压行、要么竖着溢出裁切。这里把方向判定与收幅
 * 收拢到一处纯逻辑，五个样式共用同一套口径，也便于 JVM 单测。
 */
class LyricViewport(rawWidthDp: Float, rawHeightDp: Float) {
    /** 歌词内容框宽（dp），至少 1。 */
    val widthDp: Float = rawWidthDp.coerceAtLeast(1f)

    /** 歌词内容框高（dp），至少 1。 */
    val heightDp: Float = rawHeightDp.coerceAtLeast(1f)

    /** 横屏：宽大于高。 */
    val landscape: Boolean get() = widthDp > heightDp

    /** 竖屏（含正方形）。 */
    val portrait: Boolean get() = !landscape

    /**
     * 手机横屏短视口：高度不足 480dp。正常横屏手机扣掉胶囊与字幕只剩 250dp 左右，
     * 平板横屏（≥480dp）仍按桌面式排版。
     */
    val shortLandscape: Boolean get() = landscape && heightDp < SHORT_SIDE_DP

    /** 竖屏窄屏：宽度不足 520dp。 */
    val narrowPortrait: Boolean get() = portrait && widthDp < NARROW_WIDTH_DP

    /**
     * 竖屏按宽度的字号收幅：345dp → 0.72（下限），≥480dp → 1。
     *
     * 流光 / 倾诉的原 2.25rem / 3.125rem 下限是按桌面宽度定的，在手机竖屏
     * 345dp 的列里偏大；横屏宽度富余，不参与收幅。
     */
    val portraitCompact: Float
        get() = if (portrait) (widthDp / 480f).coerceIn(0.72f, 1f) else 1f

    /**
     * 横向定字号时的收幅（云阶 / 心象共用）：窄竖屏按宽度收，横屏不收。
     * 下限 0.62 与云阶原 D5 口径一致。
     */
    val horizontalCompact: Float
        get() = if (landscape) 1f else (widthDp / 520f).coerceIn(0.62f, 1f)

    /**
     * 横屏按高度的字号收幅：以 480dp 为「一屏三行」基准，253dp 的歌词区收到
     * 0.527，夹到下限 0.62；平板 / 桌面横屏高度 ≥480dp 时为 1。
     *
     * 用于那些「字号由宽度决定」的样式（云阶 / 心象）：横屏宽度大、字号会
     * 被 vw 项顶得很高，必须再受高度约束。
     */
    val landscapeHeightCompact: Float
        get() = if (landscape) (heightDp / 480f).coerceIn(0.62f, 1f) else 1f

    /** 横竖屏通用的紧凑程度：竖屏看宽、横屏看高，便于群唱这类固定字号的样式统一缩放。 */
    val compact: Float
        get() = when {
            shortLandscape -> (heightDp / 420f).coerceIn(0.78f, 1f)
            narrowPortrait -> (widthDp / 400f).coerceIn(0.86f, 1f)
            else -> 1f
        }

    /**
     * 按内容宽高求等比缩放比，结果夹在 [minScale, 1]。
     *
     * @param contentWidth 当前排版占用的宽（dp）；≤0 表示不参与约束。
     * @param contentHeight 当前排版占用的高（dp）；≤0 表示不参与约束。
     */
    fun fitScale(contentWidth: Float, contentHeight: Float, minScale: Float = 0.5f): Float {
        var scale = 1f
        if (contentWidth > 0f) scale = minOf(scale, widthDp / contentWidth)
        if (contentHeight > 0f) scale = minOf(scale, heightDp / contentHeight)
        return scale.coerceIn(minScale, 1f)
    }

    companion object {
        private const val SHORT_SIDE_DP = 480f
        private const val NARROW_WIDTH_DP = 520f

        /** 竖屏 393×852 扣掉 24/24 左右与 88/132 上下后的歌词框。 */
        val PHONE_PORTRAIT = LyricViewport(345f, 632f)

        /** 横屏 852×393 扣掉 32/32 左右与 24/116 上下后的歌词框。 */
        val PHONE_LANDSCAPE = LyricViewport(788f, 253f)
    }
}
