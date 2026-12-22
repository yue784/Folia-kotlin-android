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

    /** 首页宽信息条（书背 + 目录页）：视口 ≥ 1100dp 且开启「首页宽信息条」时替换首页窄缝。 */
    HOME_WIDE,

    /** 列表面板（集合层 / 首页目录树）：缝加宽到 min(420, 视口 − 52)，始终竖开。 */
    PANEL,

    /** 全局搜索框：整条缝变成搜索形态。 */
    SEARCH,

    /** 表单态（改名 / 删除确认 / 加入歌单 / 每日风格）：集合层与歌手页的整条缝翻成表单，宽度同完整信息条。 */
    FORM,

    /** 海报（专辑 / 歌手）：完整等级下把整条缝换成凝彩海报，整层倾斜 −10°（major `poster`）。 */
    POSTER,
}

/** suite 内的层（surface）。home / collection 是同一套主题的不同层，不是两套主题。 */
enum class BravaisSurface { HOME, COLLECTION, ARTIST, ACCOUNT }

/** 缝的开口宽度（屏幕 dp）。竖缝量宽、横条量高。 */
object BravaisSeamSpec {
    const val SEAM_FULL_WIDTH = 300f
    const val SEAM_HOME_WIDTH = 120f
    const val SEAM_HOME_WIDE_WIDTH = 272f
    const val SEAM_SPINE_WIDTH = 64f

    const val SEAM_ROW_FULL_HEIGHT = 212f
    const val SEAM_ROW_HOME_HEIGHT = 72f
    const val SEAM_ROW_SPINE_HEIGHT = 52f

    /** 视口窄于它时默认收成书脊（宽度本身不缩放，见 sonnet bravaisSeamLevel）。 */
    const val NARROW_VIEWPORT_PX = 900f

    /** 视口宽于它（且开着首页宽信息条）时首页竖缝用 272dp 的书背 + 目录页。 */
    const val HOME_WIDE_MIN_VIEWPORT_PX = 1100f

    /** 列表面板的开口：min(420, 视口 − 52)，极窄视口至少 160。 */
    const val PANEL_MAX_WIDTH = 420f
    const val PANEL_VIEWPORT_MARGIN = 52f
    const val PANEL_MIN_WIDTH = 160f

    /** 专辑 / 歌手海报的开口（major `resolvePosterWidth`）：视口的 46%，夹在 520–680 之间。 */
    const val SEAM_POSTER_MIN_WIDTH = 520f
    const val SEAM_POSTER_MAX_WIDTH = 680f
    const val SEAM_POSTER_VIEWPORT_RATIO = 0.46f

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

    /** 列表 / 首页目录树面板的宽度（`resolvePanelWidth`）。 */
    fun panelWidth(viewportWidthDp: Float): Float =
        max(PANEL_MIN_WIDTH, min(PANEL_MAX_WIDTH, viewportWidthDp - PANEL_VIEWPORT_MARGIN))

    /** 专辑 / 歌手海报的开口（major `resolvePosterWidth`）：视口 46%，夹在 520–680。 */
    fun posterWidth(viewportWidthDp: Float): Float =
        max(SEAM_POSTER_MIN_WIDTH, min(SEAM_POSTER_MAX_WIDTH, viewportWidthDp * SEAM_POSTER_VIEWPORT_RATIO))

    /**
     * 海报在窄视口里的实际开口：major 固定最小 520，但手机（393dp）会被墙的容器裁掉两侧；
     * 这里再夹到「视口 − 52」，与列表面板同一条边距，只为让手机也能看完整张海报。
     */
    fun posterOpenWidth(viewportWidthDp: Float): Float =
        min(posterWidth(viewportWidthDp), max(PANEL_MIN_WIDTH, viewportWidthDp - PANEL_VIEWPORT_MARGIN))

    /** 宽视口下的首页宽信息条是否生效（`usesWideHomeSeam`）。 */
    fun usesWideHomeSeam(viewportWidthDp: Float, enabled: Boolean = true): Boolean =
        enabled && viewportWidthDp >= HOME_WIDE_MIN_VIEWPORT_PX

    /** 横排标题字号：`rowTitleSize`，按字数收（完整 40/20，书脊 20/15）。 */
    fun rowTitleSize(title: String, base: Int, minSize: Int): Int =
        max(minSize, min(base, (640f / max(1, title.length)).roundToInt()))

    /** 过滤 / 面板 / 表单要求完整信息条时，生效等级临时抬到 FULL。 */
    fun effectiveLevel(
        level: BravaisSeamLevel,
        formOpen: Boolean = false,
        panelOpen: Boolean = false,
        filterOpen: Boolean = false,
    ): BravaisSeamLevel =
        if (formOpen || filterOpen || (panelOpen && level != BravaisSeamLevel.HIDDEN)) BravaisSeamLevel.FULL else level

    /** 这一套内容在给定方向偏好下走横条还是竖缝（`resolveSeamAxis`）：面板 / 宽信息条总是竖的。 */
    fun axisFor(variant: BravaisSeamVariant, horizontal: Boolean): BravaisSeamAxis? = when (variant) {
        BravaisSeamVariant.NONE -> null
        BravaisSeamVariant.HOME_WIDE, BravaisSeamVariant.PANEL -> BravaisSeamAxis.X
        // 表单（改名 / 删除确认 / 加入歌单）、列表面板与海报一样总是竖开。
        BravaisSeamVariant.FORM, BravaisSeamVariant.POSTER -> BravaisSeamAxis.X
        BravaisSeamVariant.HOME, BravaisSeamVariant.HOME_SPINE,
        BravaisSeamVariant.FULL, BravaisSeamVariant.SPINE, BravaisSeamVariant.SEARCH,
        -> if (horizontal) BravaisSeamAxis.Y else BravaisSeamAxis.X
    }

    /**
     * 此刻的缝目标（对应 major `resolveSeamTarget`）：
     * 面板 / 搜索 / 过滤临时展开优先；首页在宽视口且开启时用 home-wide；其余按等级与方向取开口。
     */
    fun resolveTarget(
        surface: BravaisSurface,
        level: BravaisSeamLevel,
        viewportWidthDp: Float,
        horizontal: Boolean = false,
        homeWide: Boolean = true,
        formOpen: Boolean = false,
        panelOpen: Boolean = false,
        filterOpen: Boolean = false,
        searchOpen: Boolean = false,
        /** 这一层能画海报（专辑 / 歌手，且不是过滤后的有限拼贴）：只在用户选的完整等级上生效。 */
        poster: Boolean = false,
    ): BravaisSeamTarget {
        val axis: BravaisSeamAxis
        val variant: BravaisSeamVariant
        val width: Float
        when {
            surface != BravaisSurface.HOME && formOpen -> {
                variant = BravaisSeamVariant.FORM
                axis = BravaisSeamAxis.X
                width = SEAM_FULL_WIDTH
            }

            panelOpen && level != BravaisSeamLevel.HIDDEN -> {
                variant = BravaisSeamVariant.PANEL
                axis = BravaisSeamAxis.X
                width = panelWidth(viewportWidthDp)
            }

            surface == BravaisSurface.HOME && searchOpen && level != BravaisSeamLevel.HIDDEN -> {
                variant = BravaisSeamVariant.SEARCH
                axis = if (horizontal) BravaisSeamAxis.Y else BravaisSeamAxis.X
                width = if (horizontal) SEAM_ROW_FULL_HEIGHT else SEAM_FULL_WIDTH
            }

            // 海报只在用户选的完整等级上；过滤的临时展开、面板、表单都回到普通缝（它们排在前面或改写了等级）。
            surface != BravaisSurface.HOME && poster && level == BravaisSeamLevel.FULL && !filterOpen -> {
                variant = BravaisSeamVariant.POSTER
                axis = BravaisSeamAxis.X
                width = posterOpenWidth(viewportWidthDp)
            }

            else -> {
                val effective = effectiveLevel(level, formOpen, panelOpen, filterOpen)
                val base = variant(surface, effective)
                if (base == BravaisSeamVariant.HOME && !horizontal && usesWideHomeSeam(viewportWidthDp, homeWide)) {
                    variant = BravaisSeamVariant.HOME_WIDE
                    axis = BravaisSeamAxis.X
                    width = SEAM_HOME_WIDE_WIDTH
                } else {
                    variant = base
                    axis = axisFor(base, horizontal) ?: if (horizontal) BravaisSeamAxis.Y else BravaisSeamAxis.X
                    width = openWidth(surface, effective, viewportWidthDp, axis)
                }
            }
        }
        return BravaisSeamTarget(width = width, variant = variant, axis = axis)
    }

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

/** 一帧的缝目标：开口宽 / 高、内容形态与方向。 */
data class BravaisSeamTarget(
    val width: Float,
    val variant: BravaisSeamVariant,
    val axis: BravaisSeamAxis,
)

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
