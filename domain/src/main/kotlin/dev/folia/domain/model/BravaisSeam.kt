package dev.folia.domain.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 13 号契约 · bravais 书脊（seam）几何 / 档位 / 倾斜 / surface 路由 —— 纯规则，零 Android / Compose 依赖。
 *
 * 对应 sonnet：`bravaisSeamLevel.ts` / `bravaisConstants.ts` / `suite.contract.ts`（LibrarySurfaceId）。
 *
 * ## 一句话
 * 左侧那条「书脊」不是侧边栏，是墙面裂开的一道缝：它和墙同层、同材质、同倾斜，
 * 开口宽度就是缝宽；点歌单只是在同一套主题里从 home 层翻到 collection 层。
 *
 * 渲染层（`ui/feature/bravais/BravaisSeam.kt`）只消费这里算出来的数，不自造尺寸。
 */

/** 缝的轴向：竖缝（书脊，贴墙左缘）或横条（信息条横向）。 */
enum class BravaisSeamAxis { X, Y }

/** 缝的开口等级（跨层沿用：用户收起后进别的歌单，缝仍是收起的）。 */
enum class BravaisSeamLevel {
    /** 完整信息条（集合页）/ 首页窄缝。 */
    FULL,

    /** 书脊。 */
    SPINE,

    /** 折叠到屏幕侧边，只剩悬浮标签。 */
    HIDDEN,
}

/** 缝里渲染哪一套内容。 */
enum class BravaisSeamVariant {
    /** 首页窄缝。 */
    HOME,

    /** 首页书脊（紧凑）。 */
    HOME_SPINE,

    /** 完整信息条。 */
    FULL,

    /** 书脊。 */
    SPINE,

    /** 没有（折叠）。 */
    NONE,
}

/** suite 内的层（surface）。home / collection 是同一套主题的不同层，不是两套主题。 */
enum class BravaisSurface { HOME, COLLECTION, ARTIST, ACCOUNT }

/** 缝的开口宽度（屏幕 dp）。竖缝量宽、横条量高。 */
object BravaisSeamSpec {
    const val SEAM_FULL_WIDTH = 300f
    const val SEAM_HOME_WIDTH = 120f
    const val SEAM_SPINE_WIDTH = 64f

    const val SEAM_ROW_FULL_HEIGHT = 212f
    const val SEAM_ROW_HOME_HEIGHT = 72f
    const val SEAM_ROW_SPINE_HEIGHT = 52f

    /** 视口窄于它时默认收成书脊（宽度本身不缩放，见 sonnet bravaisSeamLevel）。 */
    const val NARROW_VIEWPORT_PX = 900f

    /** 整层（墙与缝）倾斜角（度，负 = 逆时针），绕缝右缘 + 视口半高。 */
    const val TILT_HOME_DEG = 0f
    const val TILT_COLLECTION_DEG = -4f
    const val TILT_POSTER_DEG = -10f

    fun isNarrow(viewportWidthDp: Float): Boolean = viewportWidthDp < NARROW_VIEWPORT_PX

    /**
     * 某一层在某个等级下的开口宽度（固定值，不随视口缩放）。
     * hidden → 0；spine → 64（横条 52）；full → 首页 120 / 集合 300（横条 72 / 212）。
     * 窄屏只改默认等级为书脊，宽度仍是 64——sonnet 源码就是这么写的。
     */
    fun openWidth(
        surface: BravaisSurface,
        level: BravaisSeamLevel,
        viewportWidthDp: Float = 1280f,
        axis: BravaisSeamAxis = BravaisSeamAxis.X,
    ): Float {
        if (level == BravaisSeamLevel.HIDDEN) return 0f
        return when {
            level == BravaisSeamLevel.SPINE ->
                if (axis == BravaisSeamAxis.Y) SEAM_ROW_SPINE_HEIGHT else SEAM_SPINE_WIDTH

            axis == BravaisSeamAxis.Y ->
                if (surface == BravaisSurface.HOME) SEAM_ROW_HOME_HEIGHT else SEAM_ROW_FULL_HEIGHT

            else -> if (surface == BravaisSurface.HOME) SEAM_HOME_WIDTH else SEAM_FULL_WIDTH
        }
    }

    /** 默认档位：窄屏（<900dp）书脊，宽屏完整信息条。 */
    fun defaultLevel(viewportWidthDp: Float): BravaisSeamLevel =
        if (isNarrow(viewportWidthDp)) BravaisSeamLevel.SPINE else BravaisSeamLevel.FULL

    /** 某一层在某等级下渲染哪一套内容。 */
    fun variant(surface: BravaisSurface, level: BravaisSeamLevel): BravaisSeamVariant = when {
        level == BravaisSeamLevel.HIDDEN -> BravaisSeamVariant.NONE
        surface == BravaisSurface.HOME ->
            if (level == BravaisSeamLevel.SPINE) BravaisSeamVariant.HOME_SPINE else BravaisSeamVariant.HOME

        level == BravaisSeamLevel.SPINE -> BravaisSeamVariant.SPINE
        else -> BravaisSeamVariant.FULL
    }

    /** 竖排标题字号：按字数收，长标题不撑出缝。base 52（完整）/ 30（书脊），min 26 / 18。 */
    fun verticalTitleSize(title: String, base: Int, minSize: Int): Int =
        max(minSize, min(base, (320f / max(1, title.length)).roundToInt()))

    /** 完整信息条的竖排标题字号。 */
    fun fullTitleSize(title: String): Int = verticalTitleSize(title, 52, 26)

    /** 书脊的竖排标题字号。 */
    fun spineTitleSize(title: String): Int = verticalTitleSize(title, 30, 18)

    /** 整层倾斜角：首页不倾斜，集合 −4°，歌手 / 专辑海报 −10°。 */
    fun tiltDeg(surface: BravaisSurface): Float = when (surface) {
        BravaisSurface.HOME -> TILT_HOME_DEG
        BravaisSurface.COLLECTION -> TILT_COLLECTION_DEG
        // 歌手页的海报（ARTIST）、专辑海报都走 poster 档。
        BravaisSurface.ARTIST -> TILT_POSTER_DEG
        // account 未声明（回退 grid），这里给 0 只是让穷尽分支闭合。
        BravaisSurface.ACCOUNT -> TILT_HOME_DEG
    }
}

/**
 * surface 路由：点歌单 = 当前 suite 内 home → collection，不切 suite。
 *
 * 与 11 号的 `LibrarySuiteId { GRID, BRAVAIS }` 对应；这里用轻量布尔表达「bravais 是否声明了某个 surface」。
 * bravais 声明 home / collection / artist；account 未声明 → 回退 grid。
 */
object BravaisSurfaceRoute {
    fun bravaisDeclares(surface: BravaisSurface): Boolean = when (surface) {
        BravaisSurface.HOME, BravaisSurface.COLLECTION, BravaisSurface.ARTIST -> true
        BravaisSurface.ACCOUNT -> false
    }

    /**
     * 点开 collection：当前 suite 是 bravais 时仍由 bravais 渲染（返回 true 表示走 bravais 墙面），
     * 否则回退 grid。这是导航层的唯一决策点，绝不写 suite 状态（契约 B11）。
     */
    fun renderCollectionWithBravais(activeSuiteIsBravais: Boolean): Boolean =
        activeSuiteIsBravais && bravaisDeclares(BravaisSurface.COLLECTION)
}
