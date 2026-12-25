package dev.folia.player.ui.feature.scratchpad

import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** 展开整页纸张的倾斜角（上游 6° 后改 4°，降低动态效果时宿主传 0）。 */
const val SCRATCHPAD_TILT_DEGREES = 4f

private const val SHORT_VIEWPORT_HEIGHT = 520f

enum class ScratchpadWindowClass { COMPACT, MEDIUM, EXPANDED }

/**
 * 速记簿的响应式布局参数：按视口宽高 + 安全区 + 倾斜角，集中算出面板、展开整页、总览与画布
 * 会随安卓横竖屏变化的位置和尺寸。
 *
 * 展开整页沿用上游的几何模型：纸比视口大一圈（[sheetBleedX] / [sheetBleedY]），所有元素先按视口坐标
 * 摆好，再整体加上出血偏移放进纸的坐标系，最后整张纸绕中心转 [tilt] 度。所以在代码里：
 *   纸坐标 = 视口坐标 + 出血；屏幕坐标 ≈ 纸坐标 - 出血（会再被倾斜角带偏一点）。
 * 内容左右要额外让出倾斜造成的横向位移，见 [sheetBodyLeft] / [sheetBodyRight]。
 */
data class ScratchpadLayout(
    val viewportWidth: Float,
    val viewportHeight: Float,
    val safeTop: Float = 0f,
    val safeBottom: Float = 0f,
    val safeLeft: Float = 0f,
    val safeRight: Float = 0f,
    val tilt: Float = SCRATCHPAD_TILT_DEGREES,
) {
    val windowClass: ScratchpadWindowClass = when {
        viewportWidth < 600f -> ScratchpadWindowClass.COMPACT
        viewportWidth < 840f -> ScratchpadWindowClass.MEDIUM
        else -> ScratchpadWindowClass.EXPANDED
    }

    /** 手机竖屏 / 窄分屏。 */
    val compact: Boolean get() = windowClass == ScratchpadWindowClass.COMPACT

    /** 平板横屏等宽屏。 */
    val expanded: Boolean get() = windowClass == ScratchpadWindowClass.EXPANDED

    /** 手机横屏 / 分屏：高度矮，展开页压掉大留白，总览内容超出一屏时可滚动。 */
    val short: Boolean get() = viewportHeight < SHORT_VIEWPORT_HEIGHT

    private val tanTilt: Float = tan(Math.toRadians(tilt.toDouble())).toFloat()

    // ---------------------------------------------------------------------
    // 纸张（展开整页）
    // ---------------------------------------------------------------------

    /** 纸比视口每边多出来的出血（沿用上游 160 / 130）：倾斜后四角不露底。 */
    val sheetBleedX: Float = 160f
    val sheetBleedY: Float = 130f
    val sheetWidth: Float get() = viewportWidth + sheetBleedX * 2f
    val sheetHeight: Float get() = viewportHeight + sheetBleedY * 2f

    // ---------------------------------------------------------------------
    // 收起态面板（左缘抽屉）
    // ---------------------------------------------------------------------

    val panelWidth: Float = min(SCRATCHPAD_PANEL_MAX, viewportWidth - 24f).coerceAtLeast(220f)

    /** 面板顶部信息条比面板宽出来的一截；手机上贴到屏幕右边为止。 */
    val panelBandWidth: Float =
        min(panelWidth + PANEL_PROTRUDE, (viewportWidth - safeLeft).coerceAtLeast(panelWidth))

    val panelBandTop: Float = if (short) safeTop + 2f else max(40f, safeTop + 8f)
    val panelBandHeight: Float = when {
        short -> 48f
        panelWidth < 300f -> 56f
        else -> 64f
    }
    val panelSlimHeight: Float = if (short) 26f else 32f
    val panelSlimGap: Float = if (short) 4f else 6f
    val panelSlimBottomInset: Float = if (short) 4f else 8f

    /** 面板里给三条细纸带让出来的底部高度（含系统手势区）。 */
    val panelBottomRoom: Float =
        panelSlimBottomInset + 3f * panelSlimHeight + 2f * panelSlimGap + safeBottom

    /** 面板里第 [order] 条细纸带（0 最靠上）的上沿（面板坐标）。 */
    fun panelSlimTop(order: Int): Float {
        val fromBottom = panelSlimBottomInset + safeBottom +
            (2 - order.coerceIn(0, 2)) * (panelSlimHeight + panelSlimGap) + panelSlimHeight
        return viewportHeight - fromBottom
    }

    // ---------------------------------------------------------------------
    // 展开整页：黑三角、信息条、细纸带、返回钮
    // ---------------------------------------------------------------------

    /** 右上角黑色直角三角（不随纸转）：问候与总览面包屑。 */
    val triangleWidth: Float = when {
        short -> 200f
        compact -> min(280f, viewportWidth - 24f)
        windowClass == ScratchpadWindowClass.MEDIUM -> 340f
        else -> 440f
    }
    val triangleHeight: Float = when {
        short -> 60f
        compact -> 104f
        windowClass == ScratchpadWindowClass.MEDIUM -> 130f
        else -> 220f
    }

    /** 展开页顶上的信息条。 */
    val sheetBandHeight: Float = when {
        short -> 64f
        compact -> 80f
        windowClass == ScratchpadWindowClass.MEDIUM -> 100f
        else -> 120f
    }
    val sheetBandTop: Float = when {
        short -> safeTop + 4f
        compact -> safeTop + 54f
        windowClass == ScratchpadWindowClass.MEDIUM -> safeTop + 68f
        else -> safeTop + 100f + safeTop * 0.5f
    }
    val sheetBandBottom: Float get() = sheetBandTop + sheetBandHeight

    /** 总览四行信息条的高度。 */
    val rowBandHeight: Float = when {
        short -> 52f
        compact -> 56f
        windowClass == ScratchpadWindowClass.MEDIUM -> 64f
        else -> 72f
    }

    /** 展开页底部三条细纸带。 */
    val sheetSlimHeight: Float = when {
        short -> 28f
        compact -> 30f
        else -> 36f
    }
    val sheetSlimGap: Float = if (short) 4f else 6f
    val sheetSlimBottomInset: Float = if (short) 4f else 8f

    /** 展开页第 [order] 条细纸带（0 最靠上）的上沿（视口坐标）。 */
    fun sheetSlimTop(order: Int): Float {
        val fromBottom = sheetSlimBottomInset + safeBottom +
            (2 - order.coerceIn(0, 2)) * (sheetSlimHeight + sheetSlimGap) + sheetSlimHeight
        return viewportHeight - fromBottom
    }

    /** 三条细纸带最上面一条的上沿（视口坐标）。 */
    val sheetSlimStackTop: Float get() = sheetSlimTop(0)

    /** 返回钮（压在信息条左端）。 */
    val backSize: Float = when {
        short -> 40f
        compact -> 44f
        else -> 48f
    }
    val backLeftPaper: Float = sheetBleedX + safeLeft + if (compact || short) 10f else 14f

    /**
     * 信息条里标题行的起点，相对信息条自己的左沿（面板 / 展开页 / 总览行各自从自己的左沿量，
     * 所以总览在窄屏分成两列时每列的行条都能对得上）。
     */
    fun bandHeadLeft(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> if (panelWidth < 300f) 50f else 56f
        ScratchpadBandVariant.FULL ->
            if (!compact && !short) 248f else backLeftPaper + backSize + 12f
        ScratchpadBandVariant.ROW ->
            if (!compact && !short) 248f else 38f
    }

    /** 宽信息条左边那道墨色斜杠的位置，同样相对信息条左沿。 */
    fun bandSkewLeft(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> 0f
        ScratchpadBandVariant.FULL -> if (!compact && !short) 150f else bandHeadLeft(variant) - 26f
        ScratchpadBandVariant.ROW -> if (!compact && !short) 150f else 12f
    }

    /** 展开页信息条上的操作按钮放不放得进条里（放不下就挪到信息条下面一条横向操作条）。 */
    val bandActionsInline: Boolean =
        windowClass == ScratchpadWindowClass.EXPANDED && viewportWidth >= 1100f && !short

    /** 信息条与正文之间那条横向操作条的高度（[bandActionsInline] 时为 0）。 */
    val actionStripHeight: Float = if (bandActionsInline) 0f else 34f

    fun bandCountWidth(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> if (panelWidth < 300f) 48f else 56f
        ScratchpadBandVariant.FULL -> when {
            short -> 56f
            compact -> 64f
            windowClass == ScratchpadWindowClass.MEDIUM -> 80f
            else -> 96f
        }
        ScratchpadBandVariant.ROW -> when {
            short -> 44f
            compact -> 48f
            windowClass == ScratchpadWindowClass.MEDIUM -> 56f
            else -> 64f
        }
    }

    fun bandCountHeight(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> if (short) 32f else 40f
        ScratchpadBandVariant.FULL -> when {
            short -> 44f
            compact -> 52f
            windowClass == ScratchpadWindowClass.MEDIUM -> 64f
            else -> 80f
        }
        ScratchpadBandVariant.ROW -> when {
            short -> 36f
            compact -> 40f
            windowClass == ScratchpadWindowClass.MEDIUM -> 46f
            else -> 52f
        }
    }

    fun bandCountFont(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> if (short) 18f else 22f
        ScratchpadBandVariant.FULL -> when {
            short -> 24f
            compact -> 28f
            windowClass == ScratchpadWindowClass.MEDIUM -> 36f
            else -> 46f
        }
        ScratchpadBandVariant.ROW -> when {
            short -> 20f
            compact -> 22f
            windowClass == ScratchpadWindowClass.MEDIUM -> 26f
            else -> 30f
        }
    }

    fun bandTitleFont(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> if (short) 17f else 20f
        ScratchpadBandVariant.FULL -> when {
            short -> 22f
            compact -> 24f
            windowClass == ScratchpadWindowClass.MEDIUM -> 28f
            else -> 34f
        }
        ScratchpadBandVariant.ROW -> when {
            short -> 18f
            compact -> 20f
            windowClass == ScratchpadWindowClass.MEDIUM -> 22f
            else -> 24f
        }
    }

    fun bandIndexFont(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> 10.5f
        ScratchpadBandVariant.FULL -> if (compact || short) 10f else 11f
        ScratchpadBandVariant.ROW -> if (short) 10f else 11f
    }

    fun bandGap(variant: ScratchpadBandVariant): Float = when (variant) {
        ScratchpadBandVariant.PANEL -> 12f
        ScratchpadBandVariant.FULL -> if (compact || short) 12f else 18f
        ScratchpadBandVariant.ROW -> if (compact || short) 10f else 14f
    }

    /** 展开页正文区（画布）上沿（视口坐标）。 */
    fun sheetBodyTop(withActionStrip: Boolean): Float =
        sheetBandBottom + if (withActionStrip) 6f + actionStripHeight + 4f else 10f

    /** 展开页正文区下沿（视口坐标）。 */
    val sheetBodyBottom: Float get() = sheetSlimStackTop - 8f

    private val sheetEdgePad: Float get() = if (compact || short) 8f else 12f

    /**
     * 正文区左沿（视口坐标）：让开安全区与左右留白，再补上倾斜后底部内容往左甩的位移。
     */
    fun sheetBodyLeft(bodyTop: Float, bodyBottom: Float): Float {
        val bottomShift = max(0f, bodyBottom - viewportHeight / 2f) * tanTilt
        return safeLeft + sheetEdgePad + bottomShift
    }

    /** 正文区右沿（视口坐标）：让开安全区与左右留白，再补上倾斜后顶部内容往右甩的位移。 */
    fun sheetBodyRight(bodyTop: Float, bodyBottom: Float): Float {
        val topShift = max(0f, viewportHeight / 2f - bodyTop) * tanTilt
        return viewportWidth - safeRight - sheetEdgePad - topShift
    }

    // ---------------------------------------------------------------------
    // 总览四行
    // ---------------------------------------------------------------------

    /** 总览一行卡片的高度（上游设计稿 G 组的 102，窄屏略收）。 */
    val overviewCardHeight: Float = when {
        short -> 76f
        compact -> 80f
        else -> 102f
    }

    /** 信息条底边到卡片顶边（上游 72 + 12 = 84）。 */
    val overviewCardsBelowBand: Float get() = rowBandHeight + if (short || compact) 10f else 12f

    /** 一行总览占的高度：信息条 + 间隔 + 卡。 */
    val overviewRowBlock: Float get() = overviewCardsBelowBand + overviewCardHeight
    val overviewMinStep: Float get() = overviewRowBlock + 14f
    val overviewTuckedStep: Float get() = overviewRowBlock - 24f

    /** 总览卡片区左沿（纸坐标）。 */
    val overviewCardLeftPaper: Float =
        if (compact || short) sheetBleedX + safeLeft + 10f else 196f

    /** 「还有 N 首」块的宽度。 */
    val overviewMoreWidth: Float = if (compact || short) 92f else 132f

    /** 返回钮在展开页里纵向居中的上沿（视口坐标）。 */
    val backTop: Float get() = sheetBandTop + (sheetBandHeight - backSize) / 2f

    /**
     * 总览四行（按 [SCRATCHPAD_TABS] 顺序）在纸里的位置，全部是纸坐标。
     *
     * 常规窗口沿用上游四行纵向排布；手机横屏这类矮窗口改成两列 2×2，一行信息条配一排小卡，
     * 这样四行能在矮高度里一屏摆完，不必滚动（滚动会和纸上的框选手势抢触摸）。
     */
    fun overviewRows(): List<ScratchpadOverviewRow> {
        if (short) {
            val padX = safeLeft + 8f
            val colGap = 10f
            val colWidth = ((viewportWidth - padX - safeRight - 8f - colGap) / 2f).coerceAtLeast(120f)
            val rowGap = 6f
            val block = rowBandHeight + 6f + overviewCardHeight
            val top0 = safeTop + 6f
            return List(4) { index ->
                val col = index % 2
                val row = index / 2
                val leftPaper = sheetBleedX + padX + col * (colWidth + colGap)
                val topPaper = sheetBleedY + top0 + row * (block + rowGap)
                ScratchpadOverviewRow(
                    left = leftPaper,
                    top = topPaper,
                    width = colWidth,
                    cardLeft = leftPaper + 10f,
                    cardTop = topPaper + rowBandHeight + 6f,
                    cardRight = leftPaper + colWidth - 4f,
                )
            }
        }
        val tops = overviewRowTops(
            viewHeight = viewportHeight,
            bottomInset = overviewBottomInset(sheetWidth, tilt),
            rowBlock = overviewRowBlock,
            minStep = overviewMinStep,
            tuckedStep = overviewTuckedStep,
        )
        val cardRight = sheetWidth - sheetBleedX - safeRight - 20f
        return tops.map { top ->
            val bandTop = sheetBleedY + top
            ScratchpadOverviewRow(
                left = 0f,
                top = bandTop,
                width = sheetWidth,
                cardLeft = overviewCardLeftPaper,
                cardTop = bandTop + overviewCardsBelowBand,
                cardRight = cardRight,
            )
        }
    }
}

/** 总览一行的位置（纸坐标）：行信息条 + 下方小卡区。 */
data class ScratchpadOverviewRow(
    val left: Float,
    val top: Float,
    val width: Float,
    val cardLeft: Float,
    val cardTop: Float,
    val cardRight: Float,
)

/** 视口太小 / 还没测量时的兜底布局。 */
val LocalScratchpadLayout = staticCompositionLocalOf { ScratchpadLayout(360f, 780f) }

/**
 * 画布间距按窗口缩放：手机竖屏收到 0.82、横屏矮窗口收到 0.72，平板保持上游原尺寸。
 */
fun ScratchpadSpacing.forLayout(layout: ScratchpadLayout): ScratchpadSpacing {
    if (!layout.compact && !layout.short) return this
    val k = if (layout.short) 0.72f else 0.82f
    return ScratchpadSpacing(
        x = x * k,
        y = y * k,
        edge = max(8f, edge * k),
        cardW = cardW * k,
        cardH = cardH * k,
    )
}

/** 卡片内部元素相对基准卡宽的缩放比（与 [forLayout] 的卡片尺寸同步）。 */
fun cardScaleFor(variant: ScratchpadCardVariant, cardWidth: Float): Float {
    val base = when (variant) {
        ScratchpadCardVariant.NOTE -> 184f
        ScratchpadCardVariant.PHOTO -> 152f
        ScratchpadCardVariant.FILM -> 196f
        ScratchpadCardVariant.CATALOG -> 172f
    }
    return (cardWidth / base).coerceIn(0.55f, 1.2f)
}
