package dev.folia.domain.lyrics.sonnet

/**
 * 商籁后处理参数（1:1 移植上游 `sonnetPostProcess.ts` 的 `resolveSonnetPostProcessProfile`）。
 * 上游 9 项后处理由总开关 `postProcessEnabled` 控制；关闭时只有固定的辉光参数保留（本端字层已带辉光阴影），
 * 所有滤镜都是 0。
 */
data class SonnetPostProfile(
    val noise: Double = 0.0,
    val contrast: Double = 0.0,
    val lensDistortion: Double = 0.0,
    val lensDispersion: Double = 0.0,
    val rgbShift: Double = 0.0,
    val halftone: Double = 0.0,
    val vignette: Double = 0.0,
) {
    val active: Boolean
        get() = noise > 0 || contrast > 0 || lensDistortion > 0 || lensDispersion > 0 ||
            rgbShift > 0 || halftone > 0 || vignette > 0

    companion object {
        val NONE = SonnetPostProfile()

        fun resolve(
            tuning: SonnetTuning,
            staticMode: Boolean = false,
            themeAnimationScale: Double = 1.0,
        ): SonnetPostProfile {
            if (staticMode) return NONE
            val motion = tuning.typographyMotion * themeAnimationScale
            if (!tuning.postProcessEnabled) return NONE
            return SonnetPostProfile(
                // Opt-in film grain, capped subtle so text stays crisp.
                noise = tuning.postProcessGrain * 0.35,
                // Pixi contrast is an additive amount: 0 is neutral, 0.5 produces 1.5x matrix.
                contrast = tuning.postProcessContrast * 0.5,
                lensDistortion = tuning.postProcessLensDistortion,
                lensDispersion = tuning.postProcessLensDispersion,
                rgbShift = tuning.postProcessRgbShift,
                halftone = tuning.postProcessHalftone,
                vignette = tuning.postProcessVignette,
            )
        }
    }
}
