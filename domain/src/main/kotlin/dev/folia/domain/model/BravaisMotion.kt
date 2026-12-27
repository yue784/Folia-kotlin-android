package dev.folia.domain.model

import kotlin.math.abs

/**
 * bravais 墙面动效数值真源，逐项对齐 major：
 * - `src/library/suites/bravais/bravaisConstants.ts`
 * - `src/library/suites/bravais/bravaisTilt.ts`
 * - `src/library/suites/bravais/bravaisWallWave.ts`
 * - `src/library/suites/bravais/bravaisSeamMotion.ts`
 * - `src/components/wall/flipPlan.ts`
 *
 * UI 层禁止再写这些数字：翻牌 / 波次 / 缝 / 相机 / 倾斜 / 降级的时长、缓动与判定都从这里取。
 * 让位弹簧与滚轮 / 惯性见 [WallReflowMotion]、[WallPanMotion]。
 */
object BravaisMotion {
    // —— bravaisConstants.ts：翻牌 / 波次 / 缝 / 倾斜 ——
    /** 缝开合与相机让位的补间时长（秒 / 毫秒）：0.36s 缝宽，0.42s 相机让位。 */
    const val SEAM_TWEEN_S = 0.36f
    const val SEAM_TWEEN_MS = 360
    const val CAMERA_TWEEN_S = 0.42f
    const val CAMERA_TWEEN_MS = 420

    /** 缝内容翻转：转到 90° 换内容，再转回来（毫秒）。 */
    const val SEAM_FLIP_OUT_MS = 160
    const val SEAM_FLIP_IN_MS = 240

    /** 磁贴翻牌：前半段转到 90°，后半段转回来；两段合计 = wall 引擎 `FLIP_DURATION_MS`（360）。 */
    const val FLIP_OUT_MS = 150
    const val FLIP_IN_MS = 210
    const val FLIP_TOTAL_MS = FLIP_OUT_MS + FLIP_IN_MS

    /** 整墙翻牌错开：每格（格距 = cellSize + gap = 136 世界单位）18ms，上限 420ms。 */
    const val FLIP_STAGGER_MS_PER_CELL = 18
    const val FLIP_MAX_DELAY_MS = 420

    /** 一次翻牌最多动多少张磁贴（wall 的一屏上限 `MAX_RENDERED_INSTANCES`）。 */
    const val FLIP_MAX_TILES = 400

    /** 整墙出场 → 入场（bravaisWallWave）：抬 90 世界单位、每格错开 30ms、上限 340ms、出 280ms、入 420ms。 */
    const val WAVE_LIFT = 90f
    const val WAVE_STAGGER_MS_PER_CELL = 30
    const val WAVE_MAX_DELAY_MS = 340
    const val WAVE_OUT_MS = 280
    const val WAVE_IN_MS = 420
    const val WAVE_EXIT_TOTAL_MS = WAVE_MAX_DELAY_MS + WAVE_OUT_MS
    /** 整墙波次出场抬起的缩放与透明度（`LIFTED`：translate3d(0,-90px,0) scale(0.88), opacity 0）。 */
    const val WAVE_LIFT_SCALE = 0.88f

    /** 降低动态效果时翻牌 / 整墙波次换成 0.18s 淡出 → 淡入（各占一半 90ms），所有磁贴同时、不错开。 */
    const val REDUCED_FADE_MS = 180
    const val REDUCED_FADE_HALF_MS = REDUCED_FADE_MS / 2

    /** 整体倾斜角表（BRAVAIS_TILT_DEG）：首页 0，集合 −4°，海报 −10°。 */
    const val TILT_HOME_DEG = 0f
    const val TILT_COLLECTION_DEG = -4f
    const val TILT_POSTER_DEG = -10f

    /** 倾斜补间：张开等 0.12s 再转、转 0.95s；回正 0.5s（翻牌交接 quickOut 换成开口补间 0.36s）。 */
    const val TILT_IN_DELAY_MS = 120
    const val TILT_IN_MS = 950
    const val TILT_OUT_MS = 500

    /** 倾斜的缓动（两头都平 `[.45, 0, .2, 1]`）。 */
    val TILT_EASE = floatArrayOf(0.45f, 0f, 0.2f, 1f)

    /** 缝开口补间缓动 `[.65, 0, .35, 1]`。 */
    val SEAM_EASE = floatArrayOf(0.65f, 0f, 0.35f, 1f)

    /** 相机让位补间缓动 `[.22, 1, .36, 1]`。 */
    val CAMERA_EASE = floatArrayOf(0.22f, 1f, 0.36f, 1f)

    /** 缝内容翻转缓动：转出 CSS `ease-in`（cubic-bezier(.42,0,1,1)），转进 `cubic-bezier(.2,.7,.25,1)`。 */
    val SEAM_FLIP_OUT_EASE = floatArrayOf(0.42f, 0f, 1f, 1f)
    val SEAM_FLIP_IN_EASE = floatArrayOf(0.2f, 0.7f, 0.25f, 1f)

    /** CSS `ease-out`（cubic-bezier(0,0,.58,1)）：降级淡入的两半段用 `ease-in` / `ease-out`。 */
    val EASE_OUT_CSS = floatArrayOf(0f, 0f, 0.58f, 1f)

    /** 缝与磁贴翻牌的透视距离（`bravaisSeamMotion.PERSPECTIVE_PX` / `BravaisTile.rotation` 的 1400px）。 */
    const val SEAM_PERSPECTIVE_PX = 1400f
    const val TILE_PERSPECTIVE_PX = 1400f

    /** 磁贴翻牌缓动：转出 `[.55, 0, .9, .45]`，转进 `[.2, .7, .25, 1]`。 */
    val TILE_FLIP_OUT_EASE = floatArrayOf(0.55f, 0f, 0.9f, 0.45f)
    val TILE_FLIP_IN_EASE = floatArrayOf(0.2f, 0.7f, 0.25f, 1f)

    /** 整墙波次缓动：出 `[.4, 0, 1, 1]`，入 `[.2, .9, .3, 1.04]`。 */
    val WAVE_OUT_EASE = floatArrayOf(0.4f, 0f, 1f, 1f)
    val WAVE_IN_EASE = floatArrayOf(0.2f, 0.9f, 0.3f, 1.04f)

    /** 缝内弹层 / 显现（bravaisSeamMotion.ts）的时长与缓动：弹出 0.18s、收起 0.12s；显现 0.2s。 */
    const val SEAM_POP_ENTER_S = 0.18f
    const val SEAM_POP_LEAVE_S = 0.12f
    const val SEAM_POP_SCALE_FROM = 0.94f
    const val SEAM_POP_SCALE_EXIT = 0.96f
    const val SEAM_POP_SHIFT = 8f
    const val SEAM_POP_SHIFT_EXIT = 4f
    const val SEAM_REVEAL_ENTER_S = 0.2f
    const val SEAM_REVEAL_SHIFT = 6f

    /** 聚焦卡块内让位的控件行出现（WALL_REFLOW_CONTROLS_REVEAL）：起步后 140ms 起、240ms 内自下方 12 升起。 */
    const val REFLOW_CONTROLS_DELAY_MS = 140
    const val REFLOW_CONTROLS_MS = 240
    const val REFLOW_CONTROLS_RISE = 12f

    /** 降低动态效果下，聚焦卡 / 键盘焦点让相机露出的矩形边距与缝内容底距（bravaisConstants.ts）。 */
    const val REVEAL_PAD = 24f
    const val SEAM_SAFE_AREA_EXTRA = 8f
    const val SEAM_BASE_BOTTOM = 20f

    /** 倾斜角按它分组的页面种类（BRAVAIS_TILT_DEG 的键）。 */
    enum class TiltPage { HOME, COLLECTION, POSTER }

    /** 一套缝的内容算哪一种页面；面板 / 表单 / 搜索框 / 折叠（没有缝）不倾斜，给 null。 */
    fun resolveTiltPage(variant: BravaisSeamVariant): TiltPage? = when (variant) {
        BravaisSeamVariant.POSTER -> TiltPage.POSTER
        BravaisSeamVariant.HOME, BravaisSeamVariant.HOME_WIDE, BravaisSeamVariant.HOME_SPINE -> TiltPage.HOME
        BravaisSeamVariant.FULL, BravaisSeamVariant.SPINE -> TiltPage.COLLECTION
        BravaisSeamVariant.PANEL, BravaisSeamVariant.SEARCH, BravaisSeamVariant.FORM, BravaisSeamVariant.NONE -> null
    }

    /** 某个页面种类在表里的角度（缺省出厂表；测试可换一张）。 */
    fun tiltDegFor(page: TiltPage): Float = when (page) {
        TiltPage.HOME -> TILT_HOME_DEG
        TiltPage.COLLECTION -> TILT_COLLECTION_DEG
        TiltPage.POSTER -> TILT_POSTER_DEG
    }

    /**
     * 整层的目标倾斜角（度），逐条对齐 `bravaisTilt.ts` 的 `resolveBravaisTiltDeg`：
     * 只有竖的缝张开着才倾斜（支点是缝的右缘）：降级 / 有限拼贴 / 合上 / 横缝 / 缝里此刻画着横条 → 0；
     * 面板、表单、搜索框与折叠（没有缝）不倾斜；集合页关掉 `collectionTilt` 时集合页取 0，首页与海报照表。
     */
    fun resolveTiltDeg(
        variant: BravaisSeamVariant,
        openWidth: Float,
        targetAxis: BravaisSeamAxis?,
        renderedAxis: BravaisSeamAxis?,
        finite: Boolean,
        reducedMotion: Boolean,
        collectionTilt: Boolean,
    ): Float {
        if (reducedMotion || finite || openWidth <= 0f || targetAxis != BravaisSeamAxis.X || renderedAxis == BravaisSeamAxis.Y) return 0f
        val page = resolveTiltPage(variant) ?: return 0f
        if (page == TiltPage.COLLECTION && !collectionTilt) return 0f
        return tiltDegFor(page)
    }

    /**
     * 换层转场是否降级成淡入淡出（`bravaisMotion.ts` 的 `resolveBravaisReducedTransitions`）：
     * 「队列拼贴」（lattice）与「歌单展开转场」（collectionMorph）任一降级就算。
     * 相机与缝的补间仍只看 lattice（由调用方传 `reducedMotion`）。
     */
    fun resolveReducedTransitions(lattice: Boolean, collectionMorph: Boolean): Boolean = lattice || collectionMorph

    /** 整张磁贴翻牌的总时长（降级走 180ms 淡入淡出，正常走两段合计 360ms）。 */
    fun flipDurationMs(reducedMotion: Boolean): Int = if (reducedMotion) REDUCED_FADE_MS else FLIP_TOTAL_MS

    /** 倾斜补间时长：转入（|to| > |from|）用 TILT_IN；转出用 TILT_OUT，quickOut 时换成开口补间时长。 */
    fun tiltDurationMs(turningIn: Boolean, quickOut: Boolean = false): Int = when {
        turningIn -> TILT_IN_MS
        quickOut -> SEAM_TWEEN_MS
        else -> TILT_OUT_MS
    }

    /** 倾斜补间延迟：只有转入等 0.12s，回正不等。 */
    fun tiltDelayMs(turningIn: Boolean): Int = if (turningIn) TILT_IN_DELAY_MS else 0

    /** 倾斜补间是否转入：终点绝对值比起点大（`Math.abs(to) > Math.abs(from)`）。 */
    fun isTurningIn(fromDeg: Float, toDeg: Float): Boolean = abs(toDeg) > abs(fromDeg)
}
