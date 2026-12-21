package dev.folia.domain.playerpanel

/**
 * 底部胶囊三形态（契约 20 号 §3.1 / 17 号 §1）。
 *
 * REST（收起 56dp）、EXPANDED（展开，向上长出标题行+进度行）、QUICK（展开 + 53dp 快捷行）。
 */
enum class CapsuleForm { REST, EXPANDED, QUICK }

/**
 * 胶囊几何与动效常量（契约 20 号 §3.1–3.2）——纯数值，单位 dp / ms。
 */
object CapsuleGeometry {
    /** 收起态高度（`h-14`）。 */
    const val REST_HEIGHT = 56f
    /** 快捷行额外高度。 */
    const val QUICK_EXTRA = 53f
    /** 收起胶囊与展开卡片同半径（`COMPACT_CAPSULE_RADIUS_PX`）。 */
    const val RADIUS = 28f
    /** 封面 40dp 圆。 */
    const val COVER = 40f
    /** 右端挂件位。 */
    const val WIDGET_ROOM = 40f
    /** 展开态标题行高度。 */
    const val HEADER_ROW = 30f
    /** 展开态进度行高度。 */
    const val PROGRESS_ROW = 22f

    // —— 形态切换时长（bottomDock.css）——
    const val OPEN_MS = 420
    const val GROW_MS = 340
    const val CLOSE_MS = 280

    // —— 内容错峰 ——
    const val REVEAL_DELAY_MS = 40
    const val REVEAL_MS = 360
    const val REVEAL_RISE = 8f
    const val CONCEAL_MS = 280
    const val SWAP_MS = 280

    // —— dock（紧凑档）——
    const val DOCK_EDGE_PAD_SMALL = 16f
    const val DOCK_EDGE_PAD_LARGE = 32f
    const val DOCK_WIDE_MIN_WIDTH = 768f
    /** 胶囊在紧凑档的可见宽度上限（`100vw - 520px` 的 520 基准）。 */
    const val DOCK_CAPSULE_MAX = 520f
    /** 胶囊外层（含左右内边距）宽度上限：`max-w 544px`（`520 + 2×12` / `512 + 2×16`）。 */
    const val CAPSULE_OUTER_MAX = 544f
    /** 胶囊左右内边距：紧凑档 `px-3` = 12。 */
    const val CAPSULE_SIDE_PAD_COMPACT = 12f
    /** 胶囊左右内边距：桌面档 `px-4` = 16。 */
    const val CAPSULE_SIDE_PAD_DESKTOP = 16f
    /** 面板按钮 dock 缩放。 */
    const val DOCK_BUTTON_SCALE = 0.8333f

    /** 展开态高度 = 收起高 + 标题行 + 进度行（由调用方测量得出）。 */
    fun expandedHeight(titleRow: Float, progressRow: Float): Float =
        REST_HEIGHT + titleRow + progressRow

    /** 某形态下的完整内容高度。 */
    fun contentHeight(form: CapsuleForm, expandedHeight: Float): Float = when (form) {
        CapsuleForm.REST -> REST_HEIGHT
        CapsuleForm.EXPANDED -> expandedHeight
        CapsuleForm.QUICK -> expandedHeight + QUICK_EXTRA
    }

    /** 某形态的圆角（三态同半径）。 */
    fun corner(form: CapsuleForm): Float = RADIUS

    /** 紧凑档边距：<768 用 16，≥768 用 32。 */
    fun dockEdgePad(windowWidth: Float): Float =
        if (windowWidth < DOCK_WIDE_MIN_WIDTH) DOCK_EDGE_PAD_SMALL else DOCK_EDGE_PAD_LARGE

    /** 紧凑档胶囊宽度。 */
    fun dockCapsuleWidth(windowWidth: Float): Float {
        val edge = dockEdgePad(windowWidth)
        return minOf(DOCK_CAPSULE_MAX, (windowWidth - 2 * edge).coerceAtLeast(240f))
    }

    /**
     * 紧凑档胶囊右边到窗口右边的距离：胶囊居中，两侧至少 12（`bottomDock.css`
     * `--dock-capsule-right: max(12px, calc((100vw - 520px) / 2))`）。
     */
    fun dockCapsuleRight(windowWidth: Float): Float =
        maxOf(12f, (windowWidth - DOCK_CAPSULE_MAX) / 2f)

    /** 桌面档胶囊可见宽度上限（`32rem` = 512）。 */
    const val DESKTOP_CAPSULE_MAX = 512f

    /** 胶囊可见最大宽（按档位）：紧凑 520，桌面 512。 */
    fun capsuleMaxWidth(compact: Boolean): Float =
        if (compact) DOCK_CAPSULE_MAX else DESKTOP_CAPSULE_MAX

    /** 胶囊左右内边距：紧凑 `px-3`（12），桌面 `px-4`（16）。 */
    fun capsuleSidePad(compact: Boolean): Float =
        if (compact) CAPSULE_SIDE_PAD_COMPACT else CAPSULE_SIDE_PAD_DESKTOP
}

/**
 * 三形态状态机（纯函数）：所有迁移都收敛到合法形态，快速连点不会卡死。
 */
object CapsuleMachinery {
    /** 点胶囊空白：收起 ↔ 展开。 */
    fun onTap(form: CapsuleForm): CapsuleForm = when (form) {
        CapsuleForm.REST -> CapsuleForm.EXPANDED
        else -> CapsuleForm.REST
    }

    /** 展开（已展开或已快捷行则不动）。 */
    fun onExpand(form: CapsuleForm): CapsuleForm =
        if (form == CapsuleForm.REST) CapsuleForm.EXPANDED else form

    /** 收起一步：QUICK → EXPANDED → REST。 */
    fun onCollapse(form: CapsuleForm): CapsuleForm = when (form) {
        CapsuleForm.QUICK -> CapsuleForm.EXPANDED
        else -> CapsuleForm.REST
    }

    /** 快捷行开关。 */
    fun onToggleQuick(form: CapsuleForm): CapsuleForm = when (form) {
        CapsuleForm.QUICK -> CapsuleForm.EXPANDED
        else -> CapsuleForm.QUICK
    }

    /** 形态切换时长：→REST 用 close，REST→ 用 open，其余 grow。 */
    fun durationMs(from: CapsuleForm, to: CapsuleForm): Int = when {
        to == CapsuleForm.REST -> CapsuleGeometry.CLOSE_MS
        from == CapsuleForm.REST -> CapsuleGeometry.OPEN_MS
        else -> CapsuleGeometry.GROW_MS
    }

    /** 从某形态起，内容是否已露出标题行及以上。 */
    fun showsHeader(form: CapsuleForm): Boolean = form != CapsuleForm.REST

    /** 是否显示快捷行。 */
    fun showsQuick(form: CapsuleForm): Boolean = form == CapsuleForm.QUICK
}
