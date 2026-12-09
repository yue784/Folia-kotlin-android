package dev.folia.player.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sqrt

/**
 * 网格主题（hex 六边形墙）专属 Token（契约 10 号 §3/§4/§5/§7/§8/§9）。
 *
 * 与 [FoliaCardRail]（首页横滑卡流，A 套）是两套完全不同的网格：
 * 互不引用、互不混用（§13.4 门禁）。本文件是 B 套唯一允许出现字面量的地方。
 *
 * 帧计算逻辑在 `ui/feature/hexgrid/geometry/`（纯 Kotlin），这里只放
 * 「可调的默认值 / 边界 / Chrome 尺寸」（§1：与计算逻辑分开）。
 */
object FoliaHexGrid {
    // ---- 衰减出厂值（§4.1；纯常量，几何层经 HexFrameOptions 引用）----

    /** 1.1 视口中心卡片缩放 */
    const val centerScale = 1.1f

    /**
     * 0.62 最远端可见卡缩放下限（用户可调 0.2–1.1）。
     * 原 0.45 会让视口边缘卡缩到不足半张，加上低透明度就"看不见"，观感像只有中心几张。
     */
    const val minScaleDefault = 0.62f
    const val minScaleMin = 0.2f
    const val minScaleMax = 1.1f

    /** 0.7 最远端可见卡透明度下限（用户可调 0–1）。原 0.4 在深色背景上几乎与背景同色。 */
    const val minOpacityDefault = 0.7f
    const val minOpacityMin = 0f
    const val minOpacityMax = 1f

    /** z 序：中心 50 → 远端 1（round(50 − 49·progress)） */
    const val zCenter = 50f
    const val zFalloff = 49f

    // ---- 半径派生常量（§3.2）----

    /** clipRadius 追加的 200px：防快速拖拽 pop-in */
    const val clipRadiusExtraPx = 200f

    /** renderRadius 缓冲系数 0.75（GRID_VIEW_RENDER_BUFFER_FACTOR） */
    const val renderBufferFactor = 0.75f

    /** 96px 卡片可见性缓冲（GRID_VIEW_CARD_VISIBILITY_BUFFER） */
    const val cardVisibilityBufferPx = 96f

    // ---- LOD / 播放钮（§4.2）----

    /** 40px 播放钮渐显半径 */
    const val playRevealRadiusPx = 40f

    /** 0.8 播放钮最远缩放（playScale = 1 − 0.2·progress） */
    const val playMinScale = 0.8f

    // ---- 动效（§5.3 / §8.1 / §5.5）----

    /** 居中 spring(stiffness 220, damping 28) → dampingRatio = 28 / (2√220) ≈ 0.944 */
    val centerSpringDampingRatio = 28f / (2f * sqrt(220f))
    const val centerSpringStiffness = 220f

    /** 拖拽惯性时间常数 220ms（dragTransition timeConstant；帧级实现见 HexGridView） */
    const val dragTimeConstantMs = 220

    /** 惯性速度低于该值（px/s）时停止（10px/s） */
    const val flingStopVelocityPx = 10f

    /** 100ms 拖拽速度采样窗 */
    const val velocitySampleWindowMs = 100

    /** 焦点提交节流（§5.5）：180ms 去抖；拖拽结束 50ms 后 schedule(140) */
    const val focusCommitDelayMs = 180
    const val dragEndDelayMs = 50
    const val dragCommitDelayMs = 140

    // ---- Chrome（§9.1 / §9.2）----

    /** 40px 返回键圆钮（w-10 h-10） */
    val chromeButton: Dp = 40.dp

    /** left/right-6（24px） */
    val chromeInsetX: Dp = 24.dp

    /** top-5（20px） */
    val chromeInsetY: Dp = 20.dp

    /** text-lg 标题 */
    val chromeTitleSize: TextUnit = 18.sp

    /** text-xs 副标题 */
    val chromeSubtitleSize: TextUnit = 12.sp

    /** 副标题 opacity-50 */
    const val chromeSubtitleAlpha = 0.5f

    /** Chrome 胶囊底：color-mix(bg 65%, transparent) */
    const val chromeSurfaceAlpha = 0.65f

    // ---- 卡片（§7）----

    /** rounded-xl 12px 卡圆角 */
    val cardRadius: Dp = 12.dp

    /** 封面 rounded-lg 8px（polaroid 布局） */
    val cardCoverRadius: Dp = 8.dp

    /** shadow-lg → 卡片阴影 */
    val cardShadow: Dp = 8.dp

    /** hover shadow-2xl → 焦点卡阴影 */
    val cardFocusShadow: Dp = 24.dp

    /** 1px 卡边框 */
    val cardBorder: Dp = 1.dp

    /** text-sm bold 标题 */
    val cardTitleSize: TextUnit = 14.sp

    /** text-[10px] 描述 / 艺术家（opacity-55） */
    val cardMetaSize: TextUnit = 10.sp
    const val cardMetaAlpha = 0.55f

    /** text-[9px] 专辑名 / 时长（font-mono，专辑 opacity-35） */
    val cardMonoSize: TextUnit = 9.sp
    const val cardDetailAlpha = 0.35f

    /** 标题 line-clamp-3 */
    const val cardTitleMaxLines = 3

    /** w-9 h-9（36px）播放 / 入队圆钮 */
    val cardActionButton: Dp = 36.dp

    /** 卡内文字区留白 */
    val cardPadding: Dp = 10.dp

    /** 封面占位唱片图标尺寸（§7.4 Disc 图标） */
    val coverPlaceholderIcon: Dp = 40.dp

    /** 封面占位唱片图标 opacity-20（§7.4） */
    const val coverPlaceholderIconAlpha = 0.2f

    /** 文字自适应缩放阈值（§7.3） */
    const val textScaleLong = 100
    const val textScaleMid = 65
    const val textScaleShort = 35

    // ---- 封面预加载（§13.2 D5）----

    /** 预加载请求的位图边长（px） */
    const val coverRequestPx = 512

    // ---- 满幅 scrim（§10，按亮暗硬编码）----

    /** 亮色卡：白色 scrim；暗色卡：黑色 scrim */
    val scrimStops = floatArrayOf(0.26f, 0.50f, 0.74f, 1.00f)

    /** 渐变各停靠点的 alpha：26% → 0%、50% → 30%、74% → 74%、100% → 93% */
    val scrimAlphas = floatArrayOf(0f, 0.30f, 0.74f, 0.93f)
}
