package dev.folia.domain.lyrics.diorama

/**
 * 镜台横竖屏独立布局档位（本端新增设计；上游 folia-major 无横竖屏分支，靠单一 aspect 通用适配）。
 *
 * 上游镜台投影 / fit / 相机全由单一 `aspect` 推导：fov 是竖直视场角，竖直可见高度不随 aspect 变，
 * 而 `resolveFrameFitScale` 的 frameWidth 正比于 aspect —— 横屏 aspect≈2.2 时 fit 顶到上限 1.0，
 * 字被放到最大、相对短边（屏高）撑爆，再叠加镜头 shot 的 up 摆动就出框。桌面宽屏把这当正常视觉冲击，
 * 手机横屏短边太小就会裁切。故本端为横竖各定义一套独立 profile，在 GL 层 `onSurfaceChanged(w>h)` 切换。
 *
 * 竖屏档逐项恒等（乘数全 1.0、fov/distance/lift 取上游默认）⇒ 竖屏视觉一比一不变。
 * 横屏档只收紧三个「宽屏敏感」参数：fit 上限、镜头垂直摆幅、文字摆位幅度；其余与竖屏相同，
 * 不做主观臆测的全盘重排。所有参数集中在此，便于逐项调。
 */
enum class DioramaOrientation { PORTRAIT, LANDSCAPE }

/**
 * 一档取景布局参数。
 *
 * @param fitScaleCap        fit 缩放绝对上限（不是乘数）：竖屏 1.0 = 上游原逻辑，横屏 <1 压住字高。
 * @param shotUpScale        镜头 shot/drift 的垂直摆幅乘数：竖屏 1.0 恒等，横屏 <1 收敛出框风险。
 * @param textWeaveScale     每行文字摆位幅度 weave 乘数：竖屏 1.0 恒等，横屏 <1 收紧漂移。
 */
data class DioramaLayoutProfile(
    val orientation: DioramaOrientation,
    val fovDeg: Double,
    val heroDistance: Double,
    val cameraLift: Double,
    val safeFrameFraction: Double,
    val targetFrameWidthFraction: Double,
    val minFitScale: Double,
    val frameKeepFraction: Double,
    val fitScaleCap: Double,
    val shotUpScale: Double,
    val textWeaveScale: Double,
    /**
     * fit 上限校验用的最靠近距离比（相对 hero 距离）：PUSH_IN 最近可到 `hero*(1.5-0.8)=0.7*hero`，
     * 取 0.72 作为「镜头最近时整行仍不出框」的保守距离。
     */
    val fitApproachGuard: Double,
    /** 整行文字在最近距离处允许占可视宽度的比例（含 placement.scale / lyricsFontScale 之后）。 */
    val lineMaxFrameFraction: Double,
) {
    companion object {
        private const val DEFAULT_FOV = 55.0
        private const val DEFAULT_HERO = 5.2
        private const val DEFAULT_LIFT = 0.5
        private const val DEFAULT_SAFE = 0.92
        private const val DEFAULT_TARGET_W = 0.72
        private const val DEFAULT_MIN_FIT = 0.28
        private const val DEFAULT_KEEP = 0.7
        private const val DEFAULT_APPROACH_GUARD = 0.72
        private const val DEFAULT_LINE_MAX_FRAME = 0.9

        /** 竖屏档：逐项等于上游默认，视觉一比一。 */
        val PORTRAIT = DioramaLayoutProfile(
            orientation = DioramaOrientation.PORTRAIT,
            fovDeg = DEFAULT_FOV,
            heroDistance = DEFAULT_HERO,
            cameraLift = DEFAULT_LIFT,
            safeFrameFraction = DEFAULT_SAFE,
            targetFrameWidthFraction = DEFAULT_TARGET_W,
            minFitScale = DEFAULT_MIN_FIT,
            frameKeepFraction = DEFAULT_KEEP,
            fitScaleCap = 1.0,
            shotUpScale = 1.0,
            textWeaveScale = 1.0,
            fitApproachGuard = DEFAULT_APPROACH_GUARD,
            lineMaxFrameFraction = DEFAULT_LINE_MAX_FRAME,
        )

        /** 横屏档（轻收/保守）：仅收紧三个宽屏敏感参数。 */
        val LANDSCAPE = DioramaLayoutProfile(
            orientation = DioramaOrientation.LANDSCAPE,
            fovDeg = DEFAULT_FOV,
            heroDistance = DEFAULT_HERO,
            cameraLift = DEFAULT_LIFT,
            safeFrameFraction = DEFAULT_SAFE,
            targetFrameWidthFraction = DEFAULT_TARGET_W,
            minFitScale = DEFAULT_MIN_FIT,
            frameKeepFraction = DEFAULT_KEEP,
            fitScaleCap = 0.85,
            shotUpScale = 0.8,
            textWeaveScale = 0.8,
            fitApproachGuard = DEFAULT_APPROACH_GUARD,
            lineMaxFrameFraction = DEFAULT_LINE_MAX_FRAME,
        )

        /** 与视口宽高一致的横竖判定（对齐本端 LyricStage / MonetLyricsRail 的 maxWidth>maxHeight）。 */
        fun resolve(width: Int, height: Int): DioramaLayoutProfile =
            if (width > height) LANDSCAPE else PORTRAIT
    }
}

/** 用档位的 fit 上限/target/min 计算取景缩放（上游 `resolveFrameFitScale` 的档位化版本）。 */
fun resolveProfileFrameFitScale(
    renderedWidth: Double,
    distance: Double,
    profile: DioramaLayoutProfile,
    aspect: Double,
): Double {
    if (renderedWidth <= 0.0 || distance <= 0.0) return 1.0
    val frameWidth = 2.0 * distance * kotlin.math.tan((profile.fovDeg * DioramaConst.DEG_TO_RAD) / 2.0) * aspect
    val targetWidth = frameWidth * profile.targetFrameWidthFraction
    return minOf(profile.fitScaleCap, maxOf(profile.minFitScale, targetWidth / renderedWidth))
}

/** 档位化的 read-head 可见半宽（上游 `frameHalfWidth` × 档位 safe）。 */
fun resolveProfileVisibleHalfWidth(profile: DioramaLayoutProfile, aspect: Double): Double =
    profile.heroDistance * kotlin.math.tan((profile.fovDeg * DioramaConst.DEG_TO_RAD) / 2.0) *
        aspect * profile.safeFrameFraction

/**
 * 整行文字的最大允许 fit（兜底上限）。
 *
 * 上游 `resolveFrameFitScale` 只按 hero 距离的 72% 目标宽算，之后再乘 `placement.scale`(0.82..1.28)
 * 与 `lyricsFontScale`(本端默认 1.2)，且镜头 PUSH_IN/TRACK 会靠近到 0.7*hero。桌面宽屏 fit 通常被
 * `fitScaleCap` 顶住、横向余量大，所以不显；手机竖屏 aspect 小，三项叠乘后整行可达可视宽度的 130%
 * 以上（真机截图「为了你唱下去」两侧被裁）。这里以最近距离（`hero * fitApproachGuard`）为基准，
 * 把最终 fit 夹在「最近距离处也不超过 [DioramaLayoutProfile.lineMaxFrameFraction] 视宽」以内。
 */
fun resolveProfileMaxFitScale(
    renderedWidth: Double,
    profile: DioramaLayoutProfile,
    aspect: Double,
): Double {
    if (renderedWidth <= 0.0) return Double.MAX_VALUE
    val safeDistance = profile.heroDistance * profile.fitApproachGuard
    val frameWidth = 2.0 * safeDistance *
        kotlin.math.tan((profile.fovDeg * DioramaConst.DEG_TO_RAD) / 2.0) * aspect
    return frameWidth * profile.lineMaxFrameFraction / renderedWidth
}

/** 把档位的 weave 乘数叠加到 motion 摆幅上（竖屏乘数 1.0 ⇒ 恒等）。 */
fun resolveProfileWeave(motion: DioramaMotionParams, profile: DioramaLayoutProfile): Double =
    motion.weaveScale * profile.textWeaveScale
