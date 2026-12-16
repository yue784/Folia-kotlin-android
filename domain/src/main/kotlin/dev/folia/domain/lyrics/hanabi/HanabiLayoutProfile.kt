package dev.folia.domain.lyrics.hanabi

/**
 * 花火横竖屏独立布局档位（本端新增设计；上游 folia-major 无横竖屏分支，全由单一宽高推导）。
 *
 * 上游是桌面宽屏应用：文字区、镜头推近 / 摆动 / 震动、整组文字倾斜都按宽屏留了足够余量。
 * 手机横屏短边（高度）小，同比例的镜头推进与摆转会把旋转后的字推到画面边缘之外；
 * 手机竖屏窄、字号又取短边（宽）为基准，本身不会因此出框。
 *
 * 竖屏档逐项恒等（乘数全 1.0）⇒ 竖屏视觉一比一不变；
 * 横屏档只收三个「宽屏敏感」参数（镜头幅度、文字倾斜、文字区尺寸），其余与竖屏相同。
 * 所有参数集中在此，便于逐项调。
 */
enum class HanabiOrientation { PORTRAIT, LANDSCAPE }

/**
 * @param cameraScale   镜头 push / roll / punch 的幅度乘数：竖屏 1.0，横屏收紧防旋转/推近出框。
 * @param textTiltScale 整组文字 tilt 的乘数：竖屏 1.0，横屏收紧防止斜排长行顶到短边。
 * @param regionScale   文字区宽 / 高的乘数：竖屏 1.0，横屏给两侧圆角/刘海留安全边。
 */
data class HanabiLayoutProfile(
    val orientation: HanabiOrientation,
    val cameraScale: Double,
    val textTiltScale: Double,
    val regionScale: Double,
) {
    companion object {
        /** 竖屏档：逐项等于上游默认，视觉一比一。 */
        val PORTRAIT = HanabiLayoutProfile(
            orientation = HanabiOrientation.PORTRAIT,
            cameraScale = 1.0,
            textTiltScale = 1.0,
            regionScale = 1.0,
        )

        /**
         * 横屏档（保守收紧）：量级对齐本端 DioramaLayoutProfile.LANDSCAPE 的 0.8–0.85，
         * 文字区再留 10% 横向安全边。
         */
        val LANDSCAPE = HanabiLayoutProfile(
            orientation = HanabiOrientation.LANDSCAPE,
            cameraScale = 0.8,
            textTiltScale = 0.8,
            regionScale = 0.9,
        )

        /** 与视口宽高一致的横竖判定（对齐本端 DioramaLayoutProfile / LyricStage 的 width > height）。 */
        fun resolve(width: Int, height: Int): HanabiLayoutProfile =
            if (width > height) LANDSCAPE else PORTRAIT
    }
}
