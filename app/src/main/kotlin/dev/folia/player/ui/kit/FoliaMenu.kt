package dev.folia.player.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.folia.domain.model.BravaisMotion
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.foliaMotionSpecOf
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay

/**
 * 通用菜单的视觉风格。数值对齐 major：
 * - [Kit]：设置 kit 的 `Menu` / `Popover`（32 高、圆角 6、容器圆角 10、`--st-menu` 底）；
 * - [BravaisHome]：首页缝「⋯」菜单（`bravaisHome.css .bravais-seam-menu.is-home`）；
 * - [BravaisSeam]：集合缝「⋯ 更多」（`bravaisCollection.css .bravais-seam-menu`）；
 * - [BravaisFocus]：聚焦卡「⋯」（`bravaisCollection.css .bravais-focus-menu`，黑玻璃 + 白字）。
 */
enum class FoliaMenuStyle { Kit, BravaisHome, BravaisSeam, BravaisFocus }

/** 菜单锚点：相对父布局（按钮所在 Box）的哪一处弹出。 */
enum class FoliaMenuAnchor { BelowStart, BelowEnd, AboveStart, AboveEnd, AboveCenter, BelowCenter }

/**
 * 菜单里的一项（对齐 major `MenuItem`）：
 * [icon] 在左、[label] 伸缩、[danger] 危险色、[dividerBefore] 前插分隔线、[disabled] 不可点。
 */
data class FoliaMenuEntry(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val disabled: Boolean = false,
    /** 开关型菜单项是否选中（major `menuitemcheckbox` 的 `aria-checked`；首页「有限墙模式 / 管理隐藏 / 批量选择」）。 */
    val checked: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 锚定菜单（对应 major kit `Menu` / Bravais 的 `bravais-seam-menu` / `bravais-focus-menu`）。
 *
 * 用 Compose `Popup` 承载：系统级浮层，不受父布局裁剪、自动避开屏幕边缘、点外部 / 返回键关闭。
 * **必须作为触发按钮的直接子节点放在同一个 Box 里**——`Popup` 以父布局为锚点。
 *
 * @param above 兼容旧调用：等价于 [anchor] 取 Above*；[anchor] 非空时以它为准。
 * @param anchorHeight 触发按钮高度（dp）：菜单与锚点之间留 6/8dp 间隙，按 major 的偏移算。
 * @param menuWidth 固定菜单宽度（首页工具菜单 = 工具格宽 + 12）；null = 由内容与 [minWidth]/[maxWidth] 决定。
 */
@Composable
fun FoliaMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entries: List<FoliaMenuEntry>,
    modifier: Modifier = Modifier,
    style: FoliaMenuStyle = FoliaMenuStyle.Kit,
    anchor: FoliaMenuAnchor = FoliaMenuAnchor.BelowStart,
    above: Boolean = false,
    anchorHeight: Dp = 36.dp,
    minWidth: Dp = 176.dp,
    maxWidth: Dp = 280.dp,
    menuWidth: Dp? = null,
    /**
     * Kit 风格的首页紧凑档页签菜单：major `Grid3D.tsx:459-462` 160ms、y −6→0 / 0→−6 的淡入淡出。
     * 默认 false 保持 kit 菜单无弹出动画的既有行为。
     */
    popMotion: Boolean = false,
) {
    val visible = expanded && entries.isNotEmpty()
    val resolvedAnchor = when {
        !above -> anchor
        anchor == FoliaMenuAnchor.BelowStart || anchor == FoliaMenuAnchor.BelowEnd -> FoliaMenuAnchor.AboveStart
        else -> FoliaMenuAnchor.AboveEnd
    }
    // Bravais 缝里的菜单（首页 / 集合）：从锚点那一侧放大 + 位移 + 淡入，收起反向且更快（major `bravaisPopMotion`）；
    // Kit 与聚焦卡菜单默认不做弹出动画，只有显式 popMotion 的首页紧凑档菜单走 160ms 淡入淡出。
    val kitPop = popMotion && style == FoliaMenuStyle.Kit
    val animated = style == FoliaMenuStyle.BravaisHome || style == FoliaMenuStyle.BravaisSeam || kitPop
    val reducedMotion = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val popAnchor = when (resolvedAnchor) {
        FoliaMenuAnchor.BelowStart, FoliaMenuAnchor.BelowEnd, FoliaMenuAnchor.BelowCenter -> BravaisMotion.SeamPopAnchor.BELOW
        else -> BravaisMotion.SeamPopAnchor.ABOVE
    }
    val pop = BravaisMotion.seamPopParams(popAnchor, reducedMotion)
    val latestPop = rememberUpdatedState(pop)
    var alive by remember { mutableStateOf(visible) }
    var leaving by remember { mutableStateOf(false) }
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    // 退场时保留最后一次非空的菜单项，避免收起瞬间画出空框（major `AnimatePresence` 保留旧 children）。
    val lastEntries = remember { object { var value: List<FoliaMenuEntry> = emptyList() } }
    if (entries.isNotEmpty()) lastEntries.value = entries
    if (animated) {
        LaunchedEffect(visible) {
            if (visible) {
                if (!alive) {
                    alive = true
                    leaving = false
                    progress.snapTo(0f)
                } else {
                    leaving = false
                }
                val enterMs = if (kitPop) FoliaGridMotion.HEADER_MS else latestPop.value.enterMs
                val enterEase = if (kitPop) FoliaGridMotion.pageEnterEase else popEasing(latestPop.value.enterEase)
                progress.animateTo(1f, foliaMotionSpecOf(reducedMotion, enterMs, enterEase))
            } else if (alive) {
                leaving = true
                val leaveMs = if (kitPop) FoliaGridMotion.HEADER_MS else latestPop.value.leaveMs
                val leaveEase = if (kitPop) FoliaGridMotion.pageEnterEase else popEasing(latestPop.value.leaveEase)
                progress.animateTo(0f, foliaMotionSpecOf(reducedMotion, leaveMs, leaveEase))
                alive = false
                leaving = false
            }
        }
        if (!alive) return
    } else if (!visible) {
        return
    }
    val density = LocalDensity.current.density
    val colors = FoliaTheme.colors
    val shownEntries = if (entries.isNotEmpty()) entries else lastEntries.value
    // 动画进度：p=1 为完全展开，q=1-p；进场用 enterFrom*，退场用 leaveTo*（major `bravaisPopMotion`）。
    val p = if (animated) progress.value.coerceIn(0f, 1f) else 1f
    val q = 1f - p
    val fromScale = if (kitPop) 1f else if (leaving) pop.leaveToScale else pop.enterFromScale
    val fromShift = if (kitPop) -6f else if (leaving) pop.leaveToShiftY else pop.enterFromShiftY
    val fromOpacity = if (kitPop) 0f else if (leaving) pop.leaveToOpacity else pop.enterFromOpacity
    val menuAlpha = 1f + (fromOpacity - 1f) * q
    val menuScale = 1f + (fromScale - 1f) * q
    val menuShift = fromShift * q
    val isFocus = style == FoliaMenuStyle.BravaisFocus
    val isBravais = style != FoliaMenuStyle.Kit

    val shape = when (style) {
        FoliaMenuStyle.Kit -> RoundedCornerShape(10.dp)
        FoliaMenuStyle.BravaisHome -> RoundedCornerShape(12.dp)
        FoliaMenuStyle.BravaisSeam -> RoundedCornerShape(12.dp)
        FoliaMenuStyle.BravaisFocus -> RoundedCornerShape(14.dp)
    }
    val container = when (style) {
        FoliaMenuStyle.Kit -> colors.menu
        // bg 92% + text 8%：不透光的深/浅菜单底（fb8）。
        FoliaMenuStyle.BravaisHome, FoliaMenuStyle.BravaisSeam ->
            androidx.compose.ui.graphics.lerp(colors.background, colors.primary, 0.08f)
        FoliaMenuStyle.BravaisFocus -> Color.Black.copy(alpha = 0.55f)
    }
    val ring = when (style) {
        FoliaMenuStyle.Kit -> colors.line2
        FoliaMenuStyle.BravaisHome, FoliaMenuStyle.BravaisSeam -> colors.primary.copy(alpha = 0.14f)
        FoliaMenuStyle.BravaisFocus -> Color.Transparent
    }
    val textColor = if (isFocus) Color.White else colors.primary
    val padding = when (style) {
        FoliaMenuStyle.Kit -> 4.dp
        FoliaMenuStyle.BravaisHome -> 4.dp
        FoliaMenuStyle.BravaisSeam -> 6.dp
        FoliaMenuStyle.BravaisFocus -> 6.dp
    }
    val itemHeight = if (style == FoliaMenuStyle.Kit) 32.dp else null
    val itemRadius = when (style) {
        FoliaMenuStyle.Kit -> 6.dp
        FoliaMenuStyle.BravaisHome -> 9.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 10.dp
    }
    val itemPadH = when (style) {
        FoliaMenuStyle.Kit -> 10.dp
        FoliaMenuStyle.BravaisHome -> 6.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 10.dp
    }
    val itemPadV = when (style) {
        FoliaMenuStyle.Kit -> 0.dp
        FoliaMenuStyle.BravaisHome -> 7.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 8.dp
    }
    val itemFont = when (style) {
        FoliaMenuStyle.Kit -> 13.sp
        FoliaMenuStyle.BravaisHome -> 12.sp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 13.sp
    }
    val iconSize = when (style) {
        FoliaMenuStyle.Kit -> 15.dp
        FoliaMenuStyle.BravaisHome -> 14.dp
        else -> 15.dp
    }
    val gap = if (isBravais && style != FoliaMenuStyle.BravaisHome) 8.dp else 6.dp

    // 与锚点的间距：kit 6dp；Bravais 缝 6/8dp；聚焦卡 6dp。
    val spacing = when (style) {
        FoliaMenuStyle.Kit -> 6.dp
        FoliaMenuStyle.BravaisHome -> 8.dp
        FoliaMenuStyle.BravaisSeam -> 6.dp
        FoliaMenuStyle.BravaisFocus -> 6.dp
    }
    val popupAlignment = when (resolvedAnchor) {
        FoliaMenuAnchor.BelowStart -> Alignment.TopStart
        FoliaMenuAnchor.BelowEnd -> Alignment.TopEnd
        FoliaMenuAnchor.BelowCenter -> Alignment.TopCenter
        FoliaMenuAnchor.AboveStart -> Alignment.BottomStart
        FoliaMenuAnchor.AboveEnd -> Alignment.BottomEnd
        FoliaMenuAnchor.AboveCenter -> Alignment.BottomCenter
    }
    val yOffset = if (resolvedAnchor.name.startsWith("Above")) -(anchorHeight + spacing) else anchorHeight + spacing

    Popup(
        alignment = popupAlignment,
        offset = IntOffset(0, with(LocalDensity.current) { yOffset.roundToPx() }),
        onDismissRequest = { if (!leaving) onDismiss() },
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .graphicsLayer {
                    alpha = menuAlpha
                    scaleX = menuScale
                    scaleY = menuScale
                    translationY = menuShift * density
                    transformOrigin = TransformOrigin(pop.originX, pop.originY)
                }
                // 退场期间不接指针（major `pointerEvents: 'none'`）。
                .then(
                    if (leaving) {
                        Modifier.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .then(if (menuWidth != null) Modifier.widthIn(min = menuWidth, max = menuWidth) else Modifier.widthIn(min = minWidth, max = maxWidth))
                .shadow(
                    elevation = if (style == FoliaMenuStyle.Kit) 14.dp else 12.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.34f),
                    spotColor = Color.Black.copy(alpha = 0.34f),
                )
                .clip(shape)
                .background(container)
                .then(if (ring != Color.Transparent) Modifier.border(1.dp, ring, shape) else Modifier)
                .padding(padding),
        ) {
            shownEntries.forEachIndexed { index, entry ->
                if (entry.dividerBefore && index > 0) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(if (isFocus) Color.White.copy(alpha = 0.14f) else textColor.copy(alpha = if (style == FoliaMenuStyle.Kit) 0.08f else 0.14f)),
                    )
                }
                val enabled = !entry.disabled
                val alpha = if (enabled) 1f else if (style == FoliaMenuStyle.Kit) 0.40f else 0.35f
                val checkedItem = entry.checked && enabled && !entry.danger
                val itemColor = when {
                    !enabled -> textColor.copy(alpha = alpha)
                    entry.danger -> androidx.compose.ui.graphics.lerp(Color(0xFFF87171), textColor, 0.2f)
                    // 选中态（major `.bravais-seam-menu button.is-pressed`）：强调色字 + 12% 强调色底。
                    checkedItem -> colors.accent
                    else -> textColor
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (itemHeight != null) Modifier.height(itemHeight) else Modifier.defaultMinSize(minHeight = 0.dp))
                        .clip(RoundedCornerShape(itemRadius))
                        .background(if (checkedItem) itemColor.copy(alpha = 0.12f) else Color.Transparent)
                        .foliaClickable(enabled = enabled && !leaving, onClick = entry.onClick)
                        .then(
                            if (entry.checked) {
                                Modifier.semantics { stateDescription = "已选中" }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = itemPadH, vertical = itemPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.icon != null) {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = null,
                            tint = itemColor.copy(
                                alpha = when {
                                    checkedItem -> 1f
                                    style == FoliaMenuStyle.BravaisHome -> 0.75f
                                    else -> 1f
                                },
                            ),
                            modifier = Modifier.size(iconSize),
                        )
                        Spacer(Modifier.width(gap))
                    }
                    Text(
                        text = entry.label,
                        color = itemColor,
                        fontSize = itemFont,
                        fontWeight = if (style == FoliaMenuStyle.Kit) FontWeight.Normal else FontWeight.SemiBold,
                        lineHeight = (itemFont.value * 1.25f).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** major 的 `[a, b, c, d]` 缓动数组 → Compose 三次贝塞尔。 */
private fun popEasing(values: FloatArray): CubicBezierEasing =
    CubicBezierEasing(values[0], values[1], values[2], values[3])

