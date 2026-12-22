package dev.folia.domain.model

import kotlin.math.roundToInt

/**
 * Bravais 墙面偏好（Wall Look）——**只对 [LibrarySuiteId.BRAVAIS] 生效**。
 *
 * 这是 suite 专属参数：grid / tui 不得读取（契约 11 号 B1），也不得并入颜色主题
 * （B3：否则换颜色主题会误重置墙面参数，语义上变成 grid「包含」bravais）。
 */

/** 三档透光（对应 sonnet `LibraryWallLook`）。 */
enum class LibraryWallLook(val label: String, val summary: String) {
    SOLID("实色", "整面墙不透明，只留信息条的缝"),
    PARTIAL("部分透明", "每块墙开若干窗，透出墙后的封面"),
    CLEAR("全透明", "整面墙只留缝线，内容完全透出"),
}

/** 信息条（缝）方向（对应 sonnet `LibraryWallSeamDirection`）。 */
enum class LibraryWallSeamDirection(val label: String) {
    AUTO("自动"),
    AUTO_REVERSE("自动（反向）"),
    VERTICAL("竖向"),
    HORIZONTAL("横向"),
}

/** 信息条实色模式的 8 个预设（对应 sonnet `LibraryWallSeamStyle`）。 */
enum class LibraryWallSeamStyle(val label: String) {
    PAPER("主题纸色"),
    WHITE("纯白印刷"),
    BLACK("纯黑印刷"),
    FROST("磨砂主题色"),
    DOTS("细点阵"),
    HATCH("斜线"),
    CONTOUR("等高线"),
    CHECK("格纹"),
}

/**
 * 墙面偏好的完整状态（对应 sonnet `useLibraryWallLookStore` 的 state）。
 * 字段顺序与契约表一致，便于对照。
 */
data class LibraryWallLookState(
    val look: LibraryWallLook = LibraryWallLook.SOLID,
    /** 部分透明时每块（12 个 slot）开几扇窗；1..6，档位非 PARTIAL 时保留原值。 */
    val windowsPerBlock: Int = DEFAULT_WINDOWS_PER_BLOCK,
    /** 集合层是否叠页边（sonnet `collectionStackEdges`）。 */
    val collectionStackEdges: Boolean = true,
    /** 缝始终透明：开着时 [seamStyle] 不生效但保留原值。 */
    val seamClear: Boolean = true,
    val seamStyle: LibraryWallSeamStyle = LibraryWallSeamStyle.PAPER,
    val seamDirection: LibraryWallSeamDirection = LibraryWallSeamDirection.AUTO,
    /** 首页只用有限墙（不循环重复）；对应 major `homeFinite`，默认关。 */
    val homeFinite: Boolean = false,
    /** 宽视口（≥1100dp）下首页竖缝换成「书背 + 目录页」的宽信息条；对应 major `homeWideSeam`，默认开。 */
    val homeWideSeam: Boolean = true,
    /** 集合页竖信息条张开时整层倾不倾斜；对应 major `collectionTilt`，默认开。 */
    val collectionTilt: Boolean = true,
    val backdropLyrics: Boolean = false,
    val backdropBlur: Boolean = false,
) {
    companion object {
        const val DEFAULT_WINDOWS_PER_BLOCK = 3
    }
}

/** 墙面偏好的纯规则（对应 sonnet `utils/libraryWallLook*.ts`，叶子层无状态）。 */
object LibraryWallLookRules {
    /** 一个块里的 slot 数，与 wall 引擎的 SLOTS_PER_BLOCK 一致。 */
    const val SLOTS_PER_BLOCK = 12
    const val MIN_WINDOWS_PER_BLOCK = 1
    const val MAX_WINDOWS_PER_BLOCK = 6

    /**
     * 每块窗数钳到 1..6。
     * 越界取边界（存 9 的人想要「尽量多」，给 6），非法值由调用方回默认 3。
     */
    fun clampWindowsPerBlock(value: Int): Int =
        value.coerceIn(MIN_WINDOWS_PER_BLOCK, MAX_WINDOWS_PER_BLOCK)

    /** 窗数占一块的百分比（k/12 四舍五入）：1→8、3→25、6→50，仅用于标注。 */
    fun windowSharePercent(windowsPerBlock: Int): Int =
        (clampWindowsPerBlock(windowsPerBlock) * 100.0 / SLOTS_PER_BLOCK).roundToInt()

    /** 「竖着的屏幕」：高 ≥ 宽 × 1.1。接近方形的窗口拖动时不会来回换方向。 */
    const val PORTRAIT_RATIO = 1.1f

    fun isPortraitWall(width: Float, height: Float): Boolean =
        width > 0f && height > 0f && height >= width * PORTRAIT_RATIO

    /**
     * 此刻信息条该不该横开：AUTO 竖屏横开；AUTO_REVERSE 横屏横开；其余按字面。
     * 用**墙面实测尺寸**问，不用系统方向（分屏 / 内嵌播放器里视口与墙面不是一回事）。
     */
    fun resolveSeamHorizontal(direction: LibraryWallSeamDirection, portrait: Boolean): Boolean =
        when (direction) {
            LibraryWallSeamDirection.AUTO -> portrait
            LibraryWallSeamDirection.AUTO_REVERSE -> !portrait
            LibraryWallSeamDirection.HORIZONTAL -> true
            LibraryWallSeamDirection.VERTICAL -> false
        }

    /**
     * 实际开窗数：只有 PARTIAL 档开窗，其余档位返回 0（保留的 [LibraryWallLookState.windowsPerBlock]
     * 原值不变，切回 PARTIAL 时恢复）。渲染层只该用这个结果，不要自己 when。
     */
    fun visibleWindows(look: LibraryWallLook, windowsPerBlock: Int): Int =
        if (look == LibraryWallLook.PARTIAL) clampWindowsPerBlock(windowsPerBlock) else 0

    /** 缝的实色预设是否生效：缝「始终透明」开着时不生效（但保留原值）。 */
    fun seamStyleApplies(seamClear: Boolean): Boolean = !seamClear
}
