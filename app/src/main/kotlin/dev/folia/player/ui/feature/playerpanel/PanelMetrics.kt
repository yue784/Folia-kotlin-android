package dev.folia.player.ui.feature.playerpanel

import androidx.compose.ui.unit.dp
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.domain.playerpanel.PanelLayout

/**
 * 面板外壳几何的 Compose 视图（契约 20 号 §二）。
 * 数值真源在 `domain/PanelGeometry`，这里只做 dp 包装，禁止再写一遍数字。
 */
object PanelMetrics {
    val HandRoom = PanelGeometry.HAND_ROOM.dp
    val ShortHandRoom = PanelGeometry.SHORT_HAND_ROOM.dp
    val BareGap = PanelGeometry.BARE_GAP.dp
    val TopMargin = PanelGeometry.TOP_MARGIN.dp
    val ShortTopMargin = PanelGeometry.SHORT_TOP_MARGIN.dp
    val Surface = PanelGeometry.SURFACE.dp
    val WideSurface = PanelGeometry.WIDE_SURFACE.dp
    val RailWidth = PanelGeometry.RAIL_WIDTH.dp
    val RailMinHeight = PanelGeometry.RAIL_MIN_HEIGHT.dp
    val Padding = PanelGeometry.PADDING.dp
    val DockHeight = PanelGeometry.DOCK_HEIGHT.dp
    val DockGap = PanelGeometry.DOCK_GAP.dp
    val BodyGap = PanelGeometry.BODY_GAP.dp
    val BodyLine = PanelGeometry.BODY_LINE.dp
    val BodyUnder = PanelGeometry.BODY_UNDER.dp
    val BottomLift = PanelGeometry.BOTTOM_LIFT.dp
    val Corner = PanelGeometry.CORNER.dp

    // ---- 播放页整体骨架 ----
    val BottomBarBase = PanelGeometry.BOTTOM_BAR_BASE_OFFSET.dp
    val CompactCapsuleBaseBottom = PanelGeometry.COMPACT_CAPSULE_BASE_BOTTOM.dp
    val CompactCompanion = PanelGeometry.COMPACT_COMPANION_SIZE.dp
    val DockSurfaceAboveCapsule = PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE.dp
    val DockHandleInset = PanelGeometry.DOCK_HANDLE_INSET.dp
    val DockHandleBottom = PanelGeometry.DOCK_HANDLE_BOTTOM.dp

    // ---- 面板顶部歌曲头 ----
    val FoldedHeight = PanelGeometry.FOLDED_HEIGHT.dp
    val CoverGap = PanelGeometry.COVER_GAP.dp
    val MinCover = PanelGeometry.MIN_COVER.dp
    val CoverRadius = PanelGeometry.COVER_RADIUS.dp
    val FoldedCoverRadius = PanelGeometry.FOLDED_COVER_RADIUS.dp
    val SongUnderHeight = PanelGeometry.SONG_UNDER_HEIGHT.dp

    // ---- 面板外手柄 ----
    val HandleSize = PanelGeometry.HANDLE_SIZE.dp
    val HandleSlideTrigger = PanelGeometry.HANDLE_SLIDE_TRIGGER.dp
    val HandleSlideClamp = PanelGeometry.HANDLE_SLIDE_CLAMP.dp

    /** 面板底边到屏幕底的距离：手柄净空 + 基线抬升（手柄与面板同源）。 */
    fun bottomInset(layout: PanelLayout): androidx.compose.ui.unit.Dp =
        ((if (layout.hasHandle) layout.handleRoom else layout.bareGap) + PanelGeometry.BOTTOM_LIFT).dp

    /** 面板最大高度（含底部基线，和 major PanelShell 的 `100dvh - under - bottom - topMargin` 同式）。 */
    fun maxHeight(windowHeight: Float, layout: PanelLayout, baseBottom: Float): androidx.compose.ui.unit.Dp =
        PanelGeometry.maxHeight(windowHeight, layout, baseBottom).dp

    /** 覆盖大封面之外的面板空间：高度上限减上下内边距与底部页签条。 */
    fun coverRoom(maxHeight: androidx.compose.ui.unit.Dp, layout: PanelLayout): androidx.compose.ui.unit.Dp =
        (maxHeight - Padding * 2 - DockGap - DockHeight).coerceAtLeast(MinCover + SongUnderHeight)

    /** 面板内容区可滚高度：高度上限减内边距、折叠歌头、分隔线与底部页签条。 */
    fun bodyRoom(maxHeight: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
        (maxHeight - Padding * 2 - FoldedHeight - DockGap - DockHeight - BodyGap - BodyLine - BodyUnder)
            .coerceAtLeast(MinCover)

    /** 歌曲头大封面边长：`clamp(MIN_COVER, room - under - gap, innerWidth)`。 */
    fun coverHeight(coverRoom: androidx.compose.ui.unit.Dp, surfaceWidth: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
        val inner = (surfaceWidth - Padding * 2).value.coerceAtLeast(PanelGeometry.MIN_COVER)
        return PanelGeometry.coverHeight(coverRoom.value, inner).dp
    }
}
