package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamStyle
import dev.folia.domain.navigation.BravaisCrumb
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.insets.LocalPhoneInsets
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalFoliaColors
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 缝的共用零件（对齐 major `bravais.css` / `bravaisCollection.css` / `bravaisSeamRow.css`）。
 *
 * 首页缝（[BravaisHomeSeam]）与集合缝（[BravaisCollectionSeam]）都用这里的排版与按钮，
 * 视觉数值按 major 0.8.4：缝纸 / 按钮 36dp 圆角 12 / 返回 32dp 圆形 / 标题 800 / 动作行 6dp gap 等。
 */

/** 缝纸（major `bravais.css --bravais-seam-paper` + `bravaisSeamLooks.css`）：始终透明 > 实色预设 > 透光档半透明 > 实色纸。 */
@Composable
internal fun bravaisSeamPaper(look: LibraryWallLookState): Color {
    val colors = FoliaTheme.colors
    if (!look.seamClear) {
        when (look.seamStyle) {
            LibraryWallSeamStyle.WHITE -> return Color(0xFFF7F6F2)
            LibraryWallSeamStyle.BLACK -> return Color(0xFF101010)
            LibraryWallSeamStyle.FROST -> return lerp(colors.background, colors.accent, 0.20f).copy(alpha = 0.82f)
            else -> Unit
        }
    }
    return when {
        look.seamClear -> colors.background.copy(alpha = 0.64f)
        look.look != LibraryWallLook.SOLID ->
            lerp(colors.background, colors.primary, 0.10f).copy(alpha = 0.80f)
        else -> lerp(colors.background, colors.primary, 0.10f)
    }
}

/** 印刷系（纯白 / 纯黑）的墨色与纸色：缝里的主题色随材质换成固定墨，对比度约 17:1（major `bravaisSeamLooks.css`）。 */
@Composable
private fun seamInkColors(look: LibraryWallLookState): FoliaColors? {
    if (look.seamClear) return null
    val ink = when (look.seamStyle) {
        LibraryWallSeamStyle.WHITE -> Color(0xFF141414)
        LibraryWallSeamStyle.BLACK -> Color(0xFFF3F1EC)
        else -> return null
    }
    val paper = if (look.seamStyle == LibraryWallSeamStyle.WHITE) Color(0xFFF7F6F2) else Color(0xFF101010)
    val base = FoliaTheme.colors
    val soft = ink.copy(alpha = 0.62f)
    return base.copy(
        primary = ink,
        onSurface = ink,
        accent = ink,
        secondary = ink,
        background = paper,
        surface = paper,
        surfaceVariant = paper,
        onAccent = if (look.seamStyle == LibraryWallSeamStyle.WHITE) Color(0xFFF7F6F2) else Color(0xFF101010),
        textSecondary = soft,
        textTertiary = ink.copy(alpha = 0.42f),
        line = ink.copy(alpha = 0.08f),
        line2 = ink.copy(alpha = 0.16f),
        fill = ink.copy(alpha = 0.07f),
        fill2 = ink.copy(alpha = 0.12f),
        track = ink.copy(alpha = 0.17f),
    )
}

/** 缝的静态材质图案（major 8 个预设；`always clear` 时不画）。 */
@Composable
private fun SeamMaterialPattern(look: LibraryWallLookState, modifier: Modifier) {
    if (look.seamClear) return
    val base = FoliaTheme.colors
    val print = look.seamStyle == LibraryWallSeamStyle.WHITE || look.seamStyle == LibraryWallSeamStyle.BLACK
    val ink = if (print) {
        if (look.seamStyle == LibraryWallSeamStyle.WHITE) Color(0xFF141414) else Color(0xFFF3F1EC)
    } else {
        base.primary
    }
    val density = LocalDensity.current
    Canvas(modifier) {
        fun dp(v: Float) = v * density.density
        when (look.seamStyle) {
            LibraryWallSeamStyle.PAPER -> Unit
            LibraryWallSeamStyle.WHITE, LibraryWallSeamStyle.BLACK -> {
                // 印刷的双细线框：两侧各一道外框线 + 4dp 内的一道淡线。
                val w = size.width
                val outer = ink.copy(alpha = 0.22f)
                val inner = ink.copy(alpha = 0.12f)
                drawLine(outer, Offset(dp(1f), 0f), Offset(dp(1f), size.height), strokeWidth = dp(1f))
                drawLine(outer, Offset(w - dp(1f), 0f), Offset(w - dp(1f), size.height), strokeWidth = dp(1f))
                drawLine(inner, Offset(dp(5f), 0f), Offset(dp(5f), size.height), strokeWidth = dp(1f))
                drawLine(inner, Offset(w - dp(5f), 0f), Offset(w - dp(5f), size.height), strokeWidth = dp(1f))
            }
            LibraryWallSeamStyle.FROST -> {
                drawRect(
                    Brush.linearGradient(
                        listOf(base.accent.copy(alpha = 0.14f), base.secondary.copy(alpha = 0.12f)),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height * 0.7f),
                    ),
                )
            }
            LibraryWallSeamStyle.DOTS -> {
                val step = dp(9f)
                val color = base.primary.copy(alpha = 0.16f)
                var y = 0f
                while (y < size.height) {
                    var x = 0f
                    while (x < size.width) {
                        drawCircle(color, radius = dp(0.75f), center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            LibraryWallSeamStyle.HATCH -> {
                val step = dp(7f)
                val color = base.accent.copy(alpha = 0.14f)
                var x = -size.height
                while (x < size.width) {
                    drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = dp(1f))
                    x += step
                }
            }
            LibraryWallSeamStyle.CHECK -> {
                val cell = dp(14f)
                val stripe = base.accent.copy(alpha = 0.07f)
                var y = 0f
                while (y < size.height) {
                    if (((y / cell).toInt() % 2) == 0) drawRect(stripe, Offset(0f, y), Size(size.width, cell / 2f))
                    y += cell
                }
                var x = 0f
                while (x < size.width) {
                    if (((x / cell).toInt() % 2) == 0) drawRect(stripe, Offset(x, 0f), Size(cell / 2f, size.height))
                    x += cell
                }
                val grid = base.secondary.copy(alpha = 0.10f)
                val gridStep = dp(56f)
                var gx = 0f
                while (gx < size.width) {
                    drawLine(grid, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = dp(1f))
                    gx += gridStep
                }
            }
            LibraryWallSeamStyle.CONTOUR -> {
                // 两组同心椭圆环：中心相对缝的中线偏移，缝开合时环不变形。
                val colorA = base.primary.copy(alpha = 0.10f)
                val colorB = base.secondary.copy(alpha = 0.14f)
                val c1 = Offset(size.width / 2f - dp(150f), size.height * 0.24f)
                var k1 = 0
                while (true) {
                    val rx = dp(300f - 16f * k1)
                    val ry = dp(190f - 16f * k1)
                    if (rx <= 0f || ry <= 0f) break
                    drawOval(
                        colorA,
                        topLeft = Offset(c1.x - rx, c1.y - ry),
                        size = Size(rx * 2f, ry * 2f),
                        style = Stroke(width = dp(1f)),
                    )
                    k1++
                }
                val c2 = Offset(size.width / 2f + dp(170f), size.height * 0.82f)
                var k2 = 0
                while (true) {
                    val rx = dp(240f - 22f * k2)
                    val ry = dp(330f - 22f * k2)
                    if (rx <= 0f || ry <= 0f) break
                    drawOval(
                        colorB,
                        topLeft = Offset(c2.x - rx, c2.y - ry),
                        size = Size(rx * 2f, ry * 2f),
                        style = Stroke(width = dp(1f)),
                    )
                    k2++
                }
            }
        }
    }
}

/** 缝内容翻转缓动（major `bravaisSeamMotion`）：转出 CSS ease-in，转进 `cubic-bezier(.2,.7,.25,1)`。 */
/** 海报安全区（major `posterSafeArea` 写进 `--bravais-poster-safe-scale/y`）：倾斜时海报 UI 整体缩进，只作用于内容层。 */
internal val LocalBravaisPosterSafeArea = androidx.compose.runtime.staticCompositionLocalOf {
    dev.folia.domain.model.BravaisTiltGeometry.PosterSafeArea(1f, 0f)
}

private val SeamFlipOutEase = CubicBezierEasing(0.42f, 0f, 1f, 1f)
private val SeamFlipInEase = CubicBezierEasing(0.2f, 0.7f, 0.25f, 1f)
private val SeamFadeInEase = CubicBezierEasing(0f, 0f, 0.58f, 1f)

internal fun seamEasing(values: FloatArray): CubicBezierEasing =
    CubicBezierEasing(values[0], values[1], values[2], values[3])

/**
 * 缝此刻的弹出锚点方向（major `data-bravais-seam-axis` / `data-bravais-seam-half`）：
 * [BravaisStage] 按帧几何写（`BravaisMotion.seamPopAnchorFor`），缝里的菜单读它决定往哪边弹。
 */
internal val LocalBravaisSeamPopAnchor = staticCompositionLocalOf { BravaisMotion.SeamPopAnchor.ABOVE }

/** 按当前缝的半区选菜单锚点：上/竖缝用 [above]，横缝在视口上半用 [below]（major `seamPopAnchorFor`）。 */
@Composable
internal fun seamMenuAnchor(below: FoliaMenuAnchor, above: FoliaMenuAnchor): FoliaMenuAnchor =
    if (LocalBravaisSeamPopAnchor.current == BravaisMotion.SeamPopAnchor.BELOW) below else above

/**
 * 出现 / 消失的小块（major `bravaisRevealMotion` + `AnimatePresence initial={false}`）：
 * [value] 非空时淡入 + 自下方 6dp 升起（降级只淡入），变 null 时 90ms 淡出后才移除（退场不位移）；
 * 初次挂载就非空时不播；退场期间沿用最后一个非空 [value] 的内容。
 */
@Composable
internal fun <T : Any> BravaisSeamReveal(
    value: T?,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val visible = value != null
    val lastValue = remember { object { var value: T? = null } }
    if (value != null) lastValue.value = value
    var shown by remember { mutableStateOf(visible) }
    var leaving by remember { mutableStateOf(false) }
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val params = BravaisMotion.seamRevealParams(reduced)
    val latestParams by rememberUpdatedState(params)
    LaunchedEffect(visible) {
        if (visible) {
            if (!shown) {
                shown = true
                leaving = false
                progress.snapTo(0f)
            } else {
                leaving = false
            }
            val p = latestParams
            progress.animateTo(1f, tween(p.enterMs, easing = seamEasing(p.enterEase)))
        } else if (shown) {
            leaving = true
            val p = latestParams
            progress.animateTo(0f, tween(p.leaveMs, easing = seamEasing(p.leaveEase)))
            shown = false
            leaving = false
        }
    }
    if (!shown) return
    val contentValue = value ?: lastValue.value ?: return
    val p = progress.value.coerceIn(0f, 1f)
    val shift = if (leaving) 0f else latestParams.enterFromShiftY * (1f - p)
    val alpha = latestParams.enterFromOpacity + (1f - latestParams.enterFromOpacity) * p
    val density = LocalDensity.current.density
    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            translationY = shift * density
        },
    ) {
        content(contentValue)
    }
}

/** 缝内翻字 / 翻块的转轴（major `BravaisSeamFlipAxis`）：`X` = 绕水平轴 `rotateX`（默认），`Y` = 绕竖轴 `rotateY`。 */
internal enum class BravaisSeamFlipAxis { X, Y }

/**
 * 一行字变了（major `BravaisSeamFlipText`）：新字只转进半圈（-90° → 0°，240ms `[.2,.7,.25,1]`，透视 1400px），
 * 不等旧字转出；降低动态效果时改为 90ms 淡入（`ease-out`）。第一次挂载不翻，`flipKey` 变了才播。
 * [flipKey] 一般就是显示的文字；内容就地更新，只有 key 变化才触发动画。
 */
@Composable
internal fun BravaisSeamFlipText(
    flipKey: Any?,
    modifier: Modifier = Modifier,
    axis: BravaisSeamFlipAxis = BravaisSeamFlipAxis.X,
    content: @Composable () -> Unit,
) {
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val latestReduced = rememberUpdatedState(reduced)
    val density = LocalDensity.current.density
    val progress = remember { Animatable(1f) }
    val firstRun = remember { booleanArrayOf(true) }
    LaunchedEffect(flipKey) {
        if (firstRun[0]) {
            firstRun[0] = false
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        if (latestReduced.value) {
            progress.animateTo(1f, tween(BravaisMotion.REDUCED_FADE_HALF_MS, easing = SeamFadeInEase))
        } else {
            progress.animateTo(1f, tween(BravaisMotion.SEAM_FLIP_IN_MS, easing = SeamFlipInEase))
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value.coerceIn(0f, 1f)
            if (latestReduced.value) {
                alpha = p
            } else {
                val turn = -90f * (1f - p)
                if (axis == BravaisSeamFlipAxis.X) rotationX = turn else rotationY = turn
                cameraDistance = BravaisMotion.SEAM_PERSPECTIVE_PX * density
                transformOrigin = TransformOrigin.Center
            }
        },
    ) {
        content()
    }
}

/**
 * 二级页签激活标签的进场（major `HomeSeamSections` 的 `motion.span`）：
 * 页面第一次挂载不播，之后从非激活切成激活时绕 Y 轴 `-90° → 0°`（240ms `[.2,.7,.25,1]`，透视 1400px）；
 * 降低动态效果时改为 120ms 淡入（`opacity 0→1`）。
 */
@Composable
internal fun BravaisSeamActiveLabel(
    animateIn: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val latestReduced = rememberUpdatedState(reduced)
    val density = LocalDensity.current.density
    val progress = remember { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animateIn) {
            val ms = if (latestReduced.value) BravaisMotion.SEAM_FLIP_IN_MS / 2 else BravaisMotion.SEAM_FLIP_IN_MS
            progress.animateTo(1f, tween(ms, easing = SeamFlipInEase))
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value.coerceIn(0f, 1f)
            if (latestReduced.value) {
                alpha = p
            } else {
                rotationY = -90f * (1f - p)
                cameraDistance = BravaisMotion.SEAM_PERSPECTIVE_PX * density
                transformOrigin = TransformOrigin.Center
            }
        },
    ) {
        content()
    }
}

/**
 * 缝底操作结果提示的状态（major `useBravaisMutationNotice`）：
 * [show] 后停留 4200ms 自动清掉；同一时刻只保留最新一条（序号防旧计时器清掉新提示）。
 */
@Stable
class BravaisSeamNoticeState internal constructor(private val scope: CoroutineScope) {
    var notice by mutableStateOf<BravaisSeamNotice?>(null)
        private set
    private var seq = 0
    private var clearJob: Job? = null

    fun show(text: String, tone: BravaisSeamNoticeTone = BravaisSeamNoticeTone.INFO) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        seq += 1
        val mine = seq
        notice = BravaisSeamNotice(clean, tone)
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(BravaisMotion.NOTICE_MS)
            if (seq == mine) notice = null
        }
    }

    fun clear() {
        seq += 1
        clearJob?.cancel()
        clearJob = null
        notice = null
    }
}

@Composable
internal fun rememberBravaisSeamNoticeState(): BravaisSeamNoticeState {
    val scope = rememberCoroutineScope()
    return remember(scope) { BravaisSeamNoticeState(scope) }
}

/**
 * 缝底的操作结果提示小块（major `.bravais-seam-notice`）：出现 / 消失走 [BravaisSeamReveal]，
 * 12sp、行高 1.5、padding 8×10、圆角 10、背景为文字色 10%；错误色调 `#f87171 80% + 主题文字色`。
 */
@Composable
internal fun BravaisSeamNoticeView(
    notice: BravaisSeamNotice?,
    modifier: Modifier = Modifier,
    color: Color = FoliaTheme.colors.primary,
) {
    val basePrimary = FoliaTheme.colors.primary
    BravaisSeamReveal(value = notice, modifier = modifier) { shown ->
        val tint = when (shown.tone) {
            BravaisSeamNoticeTone.ERROR -> lerp(Color(0xFFF87171), basePrimary, 0.2f)
            BravaisSeamNoticeTone.INFO -> color
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.10f))
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = shown.text,
                color = tint,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

/**
 * 缝的外壳：缝纸 + 裂口发丝线 + 换内容时整条翻牌（major `BravaisSeamFlip` / `useBravaisSeam`）：
 * - 竖缝绕 Y 轴、横缝绕 X 轴（与 `BravaisSeamFlip` 的 `axis` 一致）——转到 90° 才换内容再从 -90° 转回；
 *   时长 160ms / 240ms，缓动转出 ease-in、转进 `cubic-bezier(.2,.7,.25,1)`，透视 1400px；
 * - 降低动态效果（lattice / collectionMorph / 转场覆盖）时不错开、不转：90ms 淡出 → 换 → 90ms 淡入（合计 180ms）；
 * - 转出的半圈里旧内容不可点（对应 major 的 `inert` + `aria-hidden`），换内容前在里面的焦点不在这里处理；
 * - 同一个 key 下的数据更新就地刷新；转出途中 key 又变了不重来，转到 90° 时换成最新的。
 *
 * 位置与尺寸由 [BravaisStage] 按帧几何给出；外壳只铺满自己的容器。
 * 竖缝的裂口在右缘，横条在底缘（对应 major 的纸边）。
 */
@Composable
internal fun BravaisSeamShell(
    target: BravaisSeamTarget,
    look: LibraryWallLookState,
    contentKey: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = FoliaTheme.colors
    val reducedMotion = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val density = LocalDensity.current.density
    val latestContent by rememberUpdatedState(content)
    val latestKey by rememberUpdatedState(contentKey)
    val latestReduced by rememberUpdatedState(reducedMotion)
    var shown by remember { mutableStateOf(content) }
    var shownKey by remember { mutableStateOf(contentKey) }
    var blocking by remember { mutableStateOf(false) }
    val spin = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    // 竖缝（axis = X）绕 Y 轴翻，横条（axis = Y）绕 X 轴翻，与 major `useBravaisSeam` 的
    // `rendered.axis === 'y' ? 'x' : 'y'` 同义。
    val rotateAroundY = target.axis != BravaisSeamAxis.Y
    LaunchedEffect(Unit) {
        snapshotFlow { latestKey }.collect { key ->
            if (key == null || key == shownKey) return@collect
            blocking = true
            if (latestReduced) {
                alpha.snapTo(1f)
                alpha.animateTo(0f, tween(BravaisMotion.REDUCED_FADE_HALF_MS, easing = SeamFlipOutEase))
                shown = latestContent
                shownKey = latestKey ?: key
                blocking = false
                alpha.animateTo(1f, tween(BravaisMotion.REDUCED_FADE_HALF_MS, easing = SeamFadeInEase))
            } else {
                spin.snapTo(0f)
                spin.animateTo(90f, tween(BravaisMotion.SEAM_FLIP_OUT_MS, easing = SeamFlipOutEase))
                shown = latestContent
                shownKey = latestKey ?: key
                blocking = false
                spin.snapTo(-90f)
                spin.animateTo(0f, tween(BravaisMotion.SEAM_FLIP_IN_MS, easing = SeamFlipInEase))
            }
        }
    }
    // 同一个 key 下的数据更新就地刷新（不上翻牌）。
    SideEffect { if (shownKey == contentKey && !blocking) shown = content }
    val sealedColors = seamInkColors(look)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bravaisSeamPaper(look)),
    ) {
        // 材质图案（8 个预设；始终透明时不画）。
        SeamMaterialPattern(look, Modifier.fillMaxSize())
        // 裂口发丝线：竖缝在右缘，横条在底缘。
        if (target.axis == BravaisSeamAxis.X) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .width(0.5.dp)
                    .fillMaxHeight()
                    .background(colors.primary.copy(alpha = 0.10f)),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .height(0.5.dp)
                    .fillMaxWidth()
                    .background(colors.primary.copy(alpha = 0.10f)),
            )
        }
        // 安全区：竖缝贴屏时上/下让出状态栏、刘海与手势区；横条让出左右刘海/挖孔。
        val insets = LocalPhoneInsets.current
        val safeModifier = with(LocalDensity.current) {
            if (target.axis == BravaisSeamAxis.Y) {
                Modifier.padding(start = insets.left.toDp(), end = insets.right.toDp())
            } else {
                Modifier.padding(
                    start = insets.left.toDp(),
                    end = insets.right.toDp(),
                    top = insets.top.toDp(),
                    bottom = insets.bottom.toDp(),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(safeModifier)
                .graphicsLayer {
                    if (reducedMotion) {
                        this.alpha = alpha.value
                    } else {
                        if (rotateAroundY) rotationY = spin.value else rotationX = spin.value
                        cameraDistance = BravaisMotion.SEAM_PERSPECTIVE_PX * density
                        transformOrigin = TransformOrigin.Center
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (blocking) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                if (sealedColors != null) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalFoliaColors provides sealedColors) {
                        shown()
                    }
                } else {
                    shown()
                }
            }
            // 转出的半圈里旧内容不可点（major 在内容元素上 `inert`）：盖一层吞掉指针事件。
            if (blocking) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
        }
    }
}

/** 缝内的图标按钮（major `.bravais-seam-icon`：36dp、圆角 12、透明底、悬停浅框）。 */
@Composable
internal fun SeamIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 16.dp,
    tint: Color? = null,
    container: Color = Color.Transparent,
    circular: Boolean = false,
    enabled: Boolean = true,
) {
    FoliaIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        iconSize = iconSize,
        tint = tint,
        container = container,
        circular = circular,
        corner = 12.dp,
        minTouchTarget = false,
    )
}

/** 缝里的返回按钮（major `.bravais-seam-back`：32dp 圆形、白 8% / 日光黑 5% 底）。 */
@Composable
internal fun SeamBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "返回",
) {
    val colors = FoliaTheme.colors
    SeamIconButton(
        icon = FoliaIcons.ChevronLeft,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        size = 32.dp,
        iconSize = 16.dp,
        tint = colors.primary.copy(alpha = 0.84f),
        container = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
        circular = true,
    )
}

/**
 * 缝 / 聚焦卡里的文字动作按钮（major `.bravais-chrome-button`）：
 * 44dp 高、圆角 12、gap 8、15sp/700、透明底；[primary] 时常驻 currentColor 16% 底。
 * 缝内动作行用 [height] = 36、12sp、14dp 图标（`.bravais-seam-actions .bravais-chrome-button`）。
 */
@Composable
internal fun SeamActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    /** 危险动作（删除确认的提交键）：文字/图标用错误色，主按钮底是 26% 的红（major `.is-danger.is-primary`）。 */
    danger: Boolean = false,
    color: Color = FoliaTheme.colors.primary,
    height: Dp = 36.dp,
    fontSize: TextUnit = 12.sp,
    iconSize: Dp = 14.dp,
    shape: Shape = RoundedCornerShape(12.dp),
    horizontalPadding: Dp = if (height >= 44.dp) 16.dp else 12.dp,
) {
    val resolvedColor = if (danger) FoliaTheme.colors.error else color
    val alpha = (if (enabled) 1f else 0.30f) * if (primary) 1f else 0.80f
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(
                if (primary) {
                    resolvedColor.copy(alpha = if (danger) 0.26f else 0.16f)
                } else {
                    Color.Transparent
                },
            )
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedColor.copy(alpha = alpha),
                modifier = Modifier.size(iconSize),
            )
        }
        Text(
            text = text,
            color = resolvedColor.copy(alpha = alpha),
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 缝内纯图标动作键（聚焦卡的播放 / 进入：44dp 方格、20dp 图标）。 */
@Composable
internal fun SeamIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Color.White,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .foliaClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = color.copy(alpha = if (enabled) 1f else 0.30f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * 缝里的「播放全部 | 随机」两半按钮（major `BravaisSeamPlayScope`）：
 * 随机只跟着播放出现；两半贴在一起，中间一道淡竖线。没有随机时只画播放那半。
 */
@Composable
internal fun SeamPlayScope(
    labels: BravaisScopeLabels,
    onPlay: () -> Unit,
    onShuffle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    color: Color = FoliaTheme.colors.primary,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        SeamActionButton(
            text = labels.play,
            icon = FoliaIcons.PlayArrow,
            onClick = onPlay,
            color = color,
            shape = if (onShuffle != null) RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp) else RoundedCornerShape(12.dp),
            primary = true,
        )
        if (onShuffle != null) {
            Box(
                modifier = Modifier
                    .padding(start = 1.dp)
                    .height(36.dp)
                    .width(36.dp)
                    .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
                    .background(color.copy(alpha = 0.16f))
                    .foliaClickable(onClick = onShuffle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Shuffle,
                    contentDescription = labels.shuffle,
                    tint = color,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** 缝里的面包屑（major `BravaisSeamCrumbs` / `.bravais-seam-crumbs`）：11sp、间距 6、可点的层退层、当前层截断。 */
@Composable
internal fun SeamCrumbs(
    crumbs: List<BravaisCrumb>,
    onPopTo: (Int) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = FoliaTheme.colors.primary,
    expanded: Boolean = false,
) {
    if (crumbs.isEmpty()) return
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // major `BravaisSeamCrumbs`：展开出来的中间层依次错开 30ms 左入 200ms，降级只淡入。
        var revealed = 0
        crumbs.forEachIndexed { index, crumb ->
            val isRevealed = expanded && crumb is BravaisCrumb.Layer
            val delayMs = if (isRevealed) (revealed++ * 30) else 0
            key("$expanded|$index|${crumb::class.simpleName}") {
                SeamCrumbEntry(
                    crumb = crumb,
                    color = color,
                    enter = rememberSeamEntrance(
                        durationMs = BravaisMotion.SEAM_CRUMB_IN_MS,
                        delayMs = delayMs,
                        reduced = reduced,
                    ),
                    slide = isRevealed,
                    reduced = reduced,
                    onPopTo = onPopTo,
                    onExpand = onExpand,
                )
            }
        }
    }
}

@Composable
private fun SeamCrumbEntry(
    crumb: BravaisCrumb,
    color: Color,
    enter: State<Float>,
    slide: Boolean,
    reduced: Boolean,
    onPopTo: (Int) -> Unit,
    onExpand: () -> Unit,
) {
    val motion = if (slide) {
        Modifier.seamSlideIn(enter, fromX = (-BravaisMotion.SEAM_CRUMB_SHIFT).dp, reduced = reduced)
    } else {
        Modifier
    }
    when (crumb) {
        is BravaisCrumb.Root -> Text(
            text = crumb.label,
            color = color.copy(alpha = 0.55f),
            fontSize = 11.sp,
            letterSpacing = 0.88.sp,
            modifier = motion
                .clip(RoundedCornerShape(6.dp))
                .foliaClickable { onPopTo(0) }
                .padding(horizontal = 2.dp, vertical = 2.dp),
        )

        is BravaisCrumb.Layer -> Text(
            text = crumb.label,
            color = color.copy(alpha = 0.55f),
            fontSize = 11.sp,
            letterSpacing = 0.88.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = motion
                .widthIn(max = 96.dp)
                .clip(RoundedCornerShape(6.dp))
                .foliaClickable { onPopTo(crumb.depth) }
                .padding(horizontal = 2.dp, vertical = 2.dp),
        )

        is BravaisCrumb.More -> Text(
            text = "…",
            color = color.copy(alpha = 0.55f),
            fontSize = 11.sp,
            modifier = motion
                .clip(RoundedCornerShape(6.dp))
                .foliaClickable(onClick = onExpand)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )

        is BravaisCrumb.Current -> Text(
            text = crumb.label,
            color = color.copy(alpha = 0.85f),
            fontSize = 11.sp,
            letterSpacing = 0.88.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = motion,
        )

        is BravaisCrumb.Panel -> Text(
            text = crumb.label,
            color = color.copy(alpha = 0.45f),
            fontSize = 11.sp,
            modifier = motion,
        )
    }
}

/** 搜索 / 过滤输入位的形状（major `BravaisSeamFilterField` 的三种形态）。 */
enum class SeamFilterVariant { Strip, Panel, Home }

/**
 * 缝里的「过滤当前页」输入位（major `BravaisSeamFilterField`）：
 * 漏斗图标 + 下划线输入 + 匹配数 + 清除按钮；聚焦即编辑（由调用方把 [BravaisFilterUi.editing] 打开），
 * 书脊 / 折叠的缝由调用方临时展开成完整信息条后显示它。
 */
@Composable
internal fun SeamFilterField(
    filter: BravaisFilterUi,
    modifier: Modifier = Modifier,
    variant: SeamFilterVariant = SeamFilterVariant.Strip,
    color: Color = FoliaTheme.colors.primary,
) {
    val colors = FoliaTheme.colors
    val focusRequester = remember { FocusRequester() }
    val home = variant == SeamFilterVariant.Home
    val lineHeight = when {
        home -> 30.dp
        variant == SeamFilterVariant.Panel -> 44.dp
        else -> 34.dp
    }
    val fontSize = if (home) 12.sp else 13.sp
    val iconSize = if (home) 13.dp else 14.dp
    val soft = color.copy(alpha = 0.55f)

    LaunchedEffect(filter.editing) {
        if (filter.editing) runCatching { focusRequester.requestFocus() }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(lineHeight)
                .padding(horizontal = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = FoliaIcons.ListFilter,
                contentDescription = null,
                tint = soft,
                modifier = Modifier.size(iconSize),
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (filter.query.isEmpty()) {
                    Text(
                        text = filter.placeholder,
                        color = soft,
                        fontSize = fontSize,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = filter.query,
                    onValueChange = filter.onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = color,
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { filter.onEditingChange(false) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { state ->
                            if (state.isFocused != filter.editing) filter.onEditingChange(state.isFocused)
                        },
                )
            }
            if (filter.query.isNotEmpty() && !home) {
                BravaisSeamFlipText(flipKey = filter.matchLabel) {
                    Text(
                        text = filter.matchLabel,
                        color = soft,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            if (filter.query.isNotEmpty()) {
                SeamIconButton(
                    icon = FoliaIcons.Close,
                    contentDescription = "清除过滤",
                    onClick = filter.onClear,
                    size = if (home) 20.dp else 24.dp,
                    iconSize = if (home) 12.dp else 13.dp,
                    tint = soft,
                    circular = true,
                )
            }
        }
        BravaisSeamReveal(
            value = filter.takeIf { home && it.query.isNotEmpty() },
            modifier = Modifier
                .align(Alignment.End)
                .padding(top = 2.dp),
        ) { shownFilter ->
            BravaisSeamFlipText(flipKey = shownFilter.matchLabel) {
                Text(
                    text = shownFilter.matchLabel,
                    color = soft,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

/** 集合描述（major `BravaisSeamBlurb`）：收起 6 行，点一下展开 / 收起。 */
@Composable
internal fun SeamBlurb(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = FoliaTheme.colors.primary.copy(alpha = 0.55f),
    collapsedLines: Int = 6,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .foliaClickable { expanded = !expanded }
            .padding(vertical = 2.dp),
    )
}

/**
 * 竖排文字（`writing-mode: vertical-rl` 的原生等价物）。
 *
 * Compose 没有竖排布局，这里把每个字拆成一行、居中叠放；行高即「字距」，
 * letter-spacing 用 lineHeight 表达；多行时用 [maxWidth] 限制（页签缩略）。
 */
@Composable
internal fun VerticalText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = (fontSize.value * 1.12f).sp,
    letterSpacing: TextUnit = 0.sp,
) {
    if (text.isBlank()) return
    Text(
        text = text.trim().toCharArray().joinToString("\n"),
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = lineHeight,
        letterSpacing = 0.sp,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

/** 标题区竖排引号：上引号靠右、下引号靠左（major `.bravais-seam-quote`，28sp/0.6/0.35）。 */
@Composable
internal fun SeamQuote(closing: Boolean, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = if (closing) "“" else "”",
        color = color.copy(alpha = 0.35f),
        fontSize = 28.sp,
        lineHeight = 17.sp,
        textAlign = if (closing) TextAlign.Start else TextAlign.End,
        modifier = modifier,
    )
}

/** 缝里的文字按钮（major `.bravais-seam-level`：`展开` / `收起` 等小号标签按钮）。 */
@Composable
internal fun SeamLevelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = FoliaTheme.colors.primary.copy(alpha = 0.55f),
) {
    Text(
        text = text,
        color = color,
        fontSize = 11.sp,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/** 缝内小图标键的尺寸：书脊 / 横条 34、窄缝 36、完整信息条 36。 */
internal val SeamIconSize = 36.dp

/** 给 [BravaisSeamVariant] 一个稳定的字符串键（日志 / 测试用）。 */
internal fun BravaisSeamVariant.key(): String = name.lowercase()
