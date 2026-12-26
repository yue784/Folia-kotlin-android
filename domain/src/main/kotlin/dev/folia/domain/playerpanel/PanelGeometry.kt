package dev.folia.domain.playerpanel

/**
 * 播放页面板外壳几何（契约 20 号 §二）——**纯数值，单位 dp**，单一真源。
 *
 * 之所以放在 domain：全部是确定性算术，可在 JVM 上单测覆盖，
 * 不依赖 Compose 的 Dp/Density，避免 app 层再算一遍导致两套真源分叉。
 */
data class PanelLayout(
    /** 面板实际宽度。 */
    val surfaceWidth: Float,
    /** 面板底边到手柄上方的净空（矮屏压缩）。 */
    val handleRoom: Float,
    /** 无手柄时的底距。 */
    val bareGap: Float,
    /** 面板顶到窗口顶的留白（矮屏压缩）。 */
    val topMargin: Float,
    /** 矮而宽：页签走竖轨。 */
    val useRail: Boolean,
    val railWidth: Float,
    val railMinHeight: Float,
    /** 是否矮屏。 */
    val short: Boolean,
    /** 是否紧凑档（窗口 < 960dp，面板挂到胶囊上）。 */
    val docked: Boolean,
    /** 当前是否有底部手柄。 */
    val hasHandle: Boolean,
)

object PanelGeometry {
    // —— 契约 20 号 §二 常量表 ——
    const val HAND_ROOM = 60f
    const val SHORT_HAND_ROOM = 52f
    const val BARE_GAP = 8f
    const val TOP_MARGIN = 56f
    const val SHORT_TOP_MARGIN = 16f
    const val SURFACE = 360f
    const val WIDE_SURFACE = 560f
    const val NARROW_WIDE_SURFACE = 392f
    const val RAIL_WIDTH = 52f
    const val RAIL_MIN_HEIGHT = 168f
    const val PADDING = 12f
    /** 面板两侧到窗口边的最大留白（`2rem`）。 */
    const val EDGE_MARGIN = 16f
    const val DOCK_HEIGHT = 36f
    const val DOCK_GAP = 12f

    // —— 页签内容上方：间隙 + 发丝线 + 线下方 ——
    const val BODY_GAP = 12f
    const val BODY_LINE = 1f
    const val BODY_UNDER = 8f

    /** 播放条基线上再抬（手柄与面板同源，禁止各自抬）。 */
    const val BOTTOM_LIFT = 16f

    /** 矮屏阈值：契约验收以 390dp 高为准。 */
    const val SHORT_MAX_HEIGHT = 480f
    /** 紧凑档阈值（契约 20 号 §3.4：窗口 < 960px）。 */
    const val DOCK_MAX_WIDTH = 960f
    /** 矮而宽判定（竖轨）宽度下限。 */
    const val WIDE_MIN_WIDTH = 720f

    /** 面板圆角（`rounded-[20px]`）。 */
    const val CORNER = 20f

    // ---- 播放页整体骨架（major `playerBottomBarLayout.ts` / `PanelShell` / `SongHeader`）----

    /** 宽屏底部基线（`PLAYER_BOTTOM_BAR_BASE_OFFSET_PX = 32`）。 */
    const val BOTTOM_BAR_BASE_OFFSET = 32f
    /** 宽屏字幕净空（胶囊之上留 80）。 */
    const val SUBTITLE_CLEARANCE = 80f
    /** 紧凑档进入线：窗口窄于 944 进紧凑档（迟滞，与退出线差 32）。 */
    const val COMPACT_ENTER_BELOW = 944f
    /** 紧凑档退出线：窗口宽到 976 回桌面档。 */
    const val COMPACT_EXIT_AT = 976f
    /** 紧凑档第一次判定的分界线（960）。 */
    const val COMPACT_BREAKPOINT = 960f
    /** 紧凑档胶囊底距（比桌面 32 低）。 */
    const val COMPACT_CAPSULE_BASE_BOTTOM = 16f
    /** 紧凑档字幕净空：胶囊高 56 + 16。 */
    const val COMPACT_SUBTITLE_CLEARANCE = 72f
    /** 桌面档胶囊最大宽（`32rem` = 512）。 */
    const val DESKTOP_CAPSULE_MAX = 512f
    /** 挂在紧凑胶囊上的挂件（面板按钮）直径。 */
    const val COMPACT_COMPANION_SIZE = 40f
    /** 紧凑档面板底边在胶囊顶边之上再留 10（`dock-companion--panel-surface.is-docked`）。 */
    const val DOCK_SURFACE_ABOVE_CAPSULE = 10f
    /** 紧凑档面板按钮贴胶囊右内边 8。 */
    const val DOCK_HANDLE_INSET = 8f
    /** 紧凑档面板按钮中心在胶囊收起高度（56）里的底距：胶囊中心 = 底距 + 28。 */
    const val DOCK_HANDLE_BOTTOM = 20f

    // ---- 面板顶部歌曲头（major `SongHeader.tsx`）----

    /** 折叠态歌曲行高度，同时也是小封面边长。 */
    const val FOLDED_HEIGHT = 48f
    /** 大封面与下方文字之间。 */
    const val COVER_GAP = 14f
    /** 大封面最小边长（窗口再矮也不低于它）。 */
    const val MIN_COVER = 96f
    /** 大封面圆角。 */
    const val COVER_RADIUS = 10f
    /** 折叠态小封面圆角。 */
    const val FOLDED_COVER_RADIUS = 8f
    /**
     * 大封面下方歌曲信息 + 操作行的预留高度估算（标题 26 + 歌手 20 + 专辑 18 + 间隔 14 + 操作 32）。
     * 原版用 `useMeasuredSize` 实测；Compose 端用同构常量保证 `coverHeight = clamp(96, room - under, inner)`。
     */
    const val SONG_UNDER_HEIGHT = 110f

    // ---- 面板外手柄（major `PanelHandle.tsx` / `panelSlideGesture.ts`）----

    /** 手柄圆钮直径（`w-12 h-12`）。 */
    const val HANDLE_SIZE = 48f
    /** 左滑开命令面板触发距离。 */
    const val HANDLE_SLIDE_TRIGGER = 36f
    /** 左滑位移上限。 */
    const val HANDLE_SLIDE_CLAMP = 44f
    /** osu! 滑轨基础长 / 完全展开长。 */
    const val HANDLE_TRACK_BASE = 48f
    const val HANDLE_TRACK_FULL = 96f

    /** 底部布局档位：桌面（宽屏）与紧凑档（手机 / 窄窗）。 */
    enum class BottomLayout { COMPACT, DESKTOP }

    /**
     * 按窗口宽定底部布局（`resolveBottomLayout`）：
     * - `prev == null` 以 960 一刀切；
     * - `< 944` 进紧凑档，`>= 976` 回桌面档，中间沿用上一档（迟滞，避免 960 附近抖动）。
     */
    fun resolveBottomLayout(windowWidth: Float, previous: BottomLayout?): BottomLayout {
        if (!windowWidth.isFinite() || windowWidth <= 0f) return previous ?: BottomLayout.DESKTOP
        if (previous == null) {
            return if (windowWidth < COMPACT_BREAKPOINT) BottomLayout.COMPACT else BottomLayout.DESKTOP
        }
        if (windowWidth < COMPACT_ENTER_BELOW) return BottomLayout.COMPACT
        if (windowWidth >= COMPACT_EXIT_AT) return BottomLayout.DESKTOP
        return previous
    }

    /** 某档胶囊离窗口底边的距离。 */
    fun capsuleBaseBottom(layout: BottomLayout): Float = when (layout) {
        BottomLayout.COMPACT -> COMPACT_CAPSULE_BASE_BOTTOM
        BottomLayout.DESKTOP -> BOTTOM_BAR_BASE_OFFSET
    }

    /** 某档字幕层在胶囊之上的净空。 */
    fun subtitleClearance(layout: BottomLayout): Float = when (layout) {
        BottomLayout.COMPACT -> COMPACT_SUBTITLE_CLEARANCE
        BottomLayout.DESKTOP -> SUBTITLE_CLEARANCE
    }

    /** 面板顶部大封面可用高度：`room - 下方信息预留 - 间距`，夹在 [MIN_COVER] 与内宽之间。 */
    fun coverHeight(room: Float, innerWidth: Float): Float =
        (room - SONG_UNDER_HEIGHT - COVER_GAP).coerceIn(MIN_COVER, innerWidth.coerceAtLeast(MIN_COVER))

    fun isShort(windowHeight: Float): Boolean = windowHeight < SHORT_MAX_HEIGHT

    fun isDock(windowWidth: Float): Boolean = windowWidth < DOCK_MAX_WIDTH

    /**
     * 解析外壳几何。
     *
     * - 矮而宽 → 摊宽到 560 并改用竖轨；
     * - 紧凑档 → 内容少的页签摊宽上限 392；
     * - 其余 → 360。
     * 三者都被 `窗口宽 − 2×内边距` 夹住，永不溢出屏幕。
     */
    fun resolve(
        windowWidth: Float,
        windowHeight: Float,
        hasHandle: Boolean,
        docked: Boolean = isDock(windowWidth),
        narrowTab: Boolean = false,
    ): PanelLayout {
        val short = isShort(windowHeight)
        val useRail = short && windowWidth >= WIDE_MIN_WIDTH && !docked
        val desired = when {
            // 矮而宽：默认摊宽 560；内容少的页签（cover/account/local/navi/onlineLyrics/aiDirector）封顶 392。
            useRail && narrowTab -> NARROW_WIDE_SURFACE
            useRail -> WIDE_SURFACE
            else -> SURFACE
        }
        // 上游：桌面档 `max-w-[calc(100vw-2rem)]`；紧凑档覆写为 `max-width: calc(100vw - 2 * --dock-capsule-right)`
        //（`bottomDock.css`，面板左右与胶囊外沿对齐）。
        val available = if (docked) {
            (windowWidth - 2 * CapsuleGeometry.dockCapsuleRight(windowWidth)).coerceAtLeast(160f)
        } else {
            (windowWidth - 2 * EDGE_MARGIN).coerceAtLeast(160f)
        }
        return PanelLayout(
            surfaceWidth = minOf(desired, available),
            handleRoom = if (short) SHORT_HAND_ROOM else HAND_ROOM,
            bareGap = BARE_GAP,
            topMargin = if (short) SHORT_TOP_MARGIN else TOP_MARGIN,
            useRail = useRail,
            railWidth = RAIL_WIDTH,
            railMinHeight = RAIL_MIN_HEIGHT,
            short = short,
            docked = docked,
            hasHandle = hasHandle,
        )
    }

    // ---- 横屏半屏面板（手机横屏）：位置不变（仍贴右下向上弹），占满右半屏 + 右侧竖轨页签 ----

    /** 矮横屏（手机横屏）判定：宽大于高且高度落在矮屏档内（< [SHORT_MAX_HEIGHT]）。 */
    fun isLandscape(windowWidth: Float, windowHeight: Float): Boolean =
        windowWidth > windowHeight && isShort(windowHeight)

    /**
     * 横屏几何：面板仍是竖屏的位置（贴右下、底边在胶囊上方、向上长出），不换一级位置；
     * 宽度只占**右半屏**（屏幕中线到右边距 [endInset]），不铺满整窗；
     * 页签改走右侧竖轨（[useRail]），内容按半屏单列排布。
     */
    fun resolveLandscape(
        windowWidth: Float,
        endInset: Float = EDGE_MARGIN,
    ): PanelLayout {
        val available = (windowWidth - 2 * EDGE_MARGIN).coerceAtLeast(160f)
        // 右半屏：左边缘正好落在屏幕中线（窗口宽 − endInset − surfaceWidth = 窗口宽 / 2）。
        val halfScreen = (windowWidth / 2f - endInset).coerceAtLeast(160f)
        return PanelLayout(
            surfaceWidth = minOf(halfScreen, available),
            handleRoom = SHORT_HAND_ROOM,
            bareGap = BARE_GAP,
            topMargin = SHORT_TOP_MARGIN,
            useRail = true,
            railWidth = RAIL_WIDTH,
            railMinHeight = RAIL_MIN_HEIGHT,
            short = true,
            docked = false,
            hasHandle = true,
        )
    }

    /** 面板可用高度上限：窗口高 − 顶留白 − 底部净空（手柄或裸底距）。 */
    fun maxHeight(windowHeight: Float, layout: PanelLayout): Float =
        (windowHeight - layout.topMargin - (if (layout.hasHandle) layout.handleRoom else layout.bareGap))
            .coerceAtLeast(120f)

    /**
     * 面板可用高度上限（含底部基线）：与 major `PanelShell` 的
     * `100dvh - under - bottomBarBottom - topMargin` 同式。
     */
    fun maxHeight(windowHeight: Float, layout: PanelLayout, baseBottom: Float): Float =
        (windowHeight - layout.topMargin - (if (layout.hasHandle) layout.handleRoom else layout.bareGap) - baseBottom)
            .coerceAtLeast(120f)

    /** 页签内容区起始偏移：间隙 + 发丝线 + 线下方。 */
    fun bodyTopOffset(): Float = BODY_GAP + BODY_LINE + BODY_UNDER
}
