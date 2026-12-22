package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.folia.domain.playerpanel.PopoverPlacement
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.roundToInt

/**
 * 控制页「‹ 字形 当前模式⌄ 主参数 ›」步进行（对应 sonnet `ModeStepperRow.tsx`）。
 *
 * 布局逐项对齐：
 * - 两端是 28dp 步进箭头（视觉 28、触控热区 44），点一下换到相邻模式；
 * - 中间是 48dp 取景框：左侧 48×30 字形盒（`fill` 底 + 内描边），右侧上方小标题 + 当前模式名
 *   与跟随模式名的下拉箭头（展开时翻转 180°）；
 * - 行尾主参数槽 [aside]（如歌词样式的动画强度胶囊）放在右箭头之前；
 * - 下方 [params] 靠右、可换行（放不下换行而不是截断），没有参数时整行收起；
 * - 点中间展开三级选择层 [QuickEffectPickerCard]：三列图片网格 + 底部「更多设置」；
 *   选择即生效且保持开着（可连续试几个），点外面 / 返回键关闭；
 * - 选择层落点对齐上游 `Popover + placePopover`：铺满面板宽（两侧各留 8dp）、贴在触发器按钮
 *   下方 6dp；下方不够高且上方更宽裕时翻到上方，并在可用高度内滚动。
 *
 * 这个组件只负责「选择器 + 步进」骨架，具体画什么字形 / 图片 / 参数由调用方传入；
 * 全部用同一套面板 token，不手绘任何自定义控件。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ModeStepperRow(
    value: T,
    options: List<T>,
    onSelect: (T) -> Unit,
    onStep: (Int) -> Unit,
    label: (T) -> String,
    caption: String,
    glyph: @Composable (T) -> Unit,
    picture: @Composable (T) -> Unit,
    modifier: Modifier = Modifier,
    aside: (@Composable () -> Unit)? = null,
    params: (@Composable () -> Unit)? = null,
    moreLabel: String = "更多设置",
    onOpenMore: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val canStep = options.size > 1
    val selectedLabel = options.firstOrNull { it == value }?.let(label) ?: value.toString()
    var expanded by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    var triggerBounds by remember { mutableStateOf(Rect.Zero) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { rowBounds = it.boundsInWindow() },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = FoliaSpacing.xs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                FoliaIconButton(
                    icon = FoliaIcons.ChevronLeft,
                    contentDescription = "$caption 上一个",
                    onClick = { onStep(-1) },
                    enabled = canStep,
                    size = 28.dp,
                    iconSize = 14.dp,
                    tint = colors.textTertiary,
                )

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .onGloballyPositioned { triggerBounds = it.boundsInWindow() }
                        .clip(RoundedCornerShape(FoliaRadius.lg))
                        .background(if (expanded) colors.fill else Color.Transparent)
                        .foliaClickable { expanded = !expanded }
                        .semantics { contentDescription = "$caption：$selectedLabel" }
                        .padding(start = 6.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val glyphShape = RoundedCornerShape(FoliaRadius.sm)
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 30.dp)
                            .clip(glyphShape)
                            .background(colors.fill)
                            .border(1.dp, colors.line, glyphShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        glyph(value)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = caption,
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                        ) {
                            Text(
                                text = selectedLabel,
                                color = colors.primary,
                                fontSize = FoliaType.rowEmphasis,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = FoliaIcons.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.textTertiary,
                                modifier = Modifier
                                    .size(13.dp)
                                    .rotate(if (expanded) 180f else 0f),
                            )
                        }
                    }
                }

                aside?.invoke()

                FoliaIconButton(
                    icon = FoliaIcons.ChevronRight,
                    contentDescription = "$caption 下一个",
                    onClick = { onStep(1) },
                    enabled = canStep,
                    size = 28.dp,
                    iconSize = 14.dp,
                    tint = colors.textTertiary,
                )
            }

            if (params != null) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = FoliaSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    params()
                }
            }
        }

        if (expanded && triggerBounds.width > 0f && rowBounds.width > 0f) {
            val density = LocalDensity.current
            val gapPx = with(density) { PopoverPlacement.GAP.dp.toPx() }
            val gutterPx = with(density) { PopoverPlacement.GUTTER.dp.toPx() }
            // 容器 = 面板玻璃外壳（`.st-window`）；不在面板里时退回升级成面板内宽的本地矩形。
            val hostRect = LocalPanelSurfaceBounds.current ?: run {
                val pad = with(density) { PanelMetrics.Padding.toPx() }
                val ext = with(density) { 400.dp.toPx() }
                Rect(rowBounds.left - pad, rowBounds.top - ext, rowBounds.right + pad, rowBounds.bottom + ext)
            }
            val hostBox = PopoverPlacement.Box(hostRect.left, hostRect.top, hostRect.width, hostRect.height)
            val anchorBox = PopoverPlacement.Box(
                triggerBounds.left, triggerBounds.top, triggerBounds.width, triggerBounds.height,
            )
            val rooms = PopoverPlacement.rooms(anchorBox, hostBox, gapPx, gutterPx)
            val cardWidthDp = with(density) {
                PopoverPlacement.fillWidth(hostBox, gutterPx).toDp()
            }
            val maxHeightDp = with(density) { rooms.max.toDp() }
            // 卡片内：底部「更多设置」行占 48dp（分隔线 1 + 行高 36 + 上边距/余量）；网格吃掉剩余高度并可在层内滚动。
            val gridReserve = if (onOpenMore != null) 48.dp else 8.dp
            val gridMaxHeight = (maxHeightDp - gridReserve).coerceIn(72.dp, 300.dp)
            val positionProvider = remember(triggerBounds, hostBox, gapPx, gutterPx) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        val placement = PopoverPlacement.place(
                            anchor = anchorBox,
                            layerHeight = popupContentSize.height.toFloat(),
                            container = hostBox,
                            fill = true,
                            gap = gapPx,
                            gutter = gutterPx,
                        )
                        return IntOffset(placement.left.roundToInt(), placement.top.roundToInt())
                    }
                }
            }
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                QuickEffectPickerCard(
                    value = value,
                    options = options,
                    label = label,
                    onSelect = onSelect,
                    picture = picture,
                    moreLabel = moreLabel,
                    onOpenMore = onOpenMore?.let { open ->
                        {
                            expanded = false
                            open()
                        }
                    },
                    gridMaxHeight = gridMaxHeight,
                    modifier = Modifier
                        .width(cardWidthDp)
                        .heightIn(max = maxHeightDp),
                )
            }
        }
    }
}

/**
 * 三级图片选择层（对应 sonnet `QuickEffectPicker.tsx`）：
 * 三列图片网格（直接套 [FoliaPictureChoice]）+ 底部「更多设置」入口。
 *
 * 网格最高 [gridMaxHeight]（默认 340dp，随行底部到屏幕底的余量收紧），超出时在层内纵向滚动；
 * 选中的格子是强调色描边 + 主文字色加粗。
 */
@Composable
fun <T> QuickEffectPickerCard(
    value: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    picture: @Composable (T) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    moreLabel: String = "更多设置",
    onOpenMore: (() -> Unit)? = null,
    gridMaxHeight: Dp = 340.dp,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(colors.menu)
            .border(1.dp, colors.line2, shape)
            .padding(bottom = FoliaSpacing.xs),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = gridMaxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FoliaSpacing.md, vertical = 10.dp),
        ) {
            FoliaPictureChoice(
                options = options,
                selected = value,
                onSelect = onSelect,
                label = label,
                columns = columns,
                preview = { picture(it) },
            )
        }
        if (onOpenMore != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FoliaSpacing.md)
                    .height(1.dp)
                    .background(colors.line),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .foliaClickable(onClick = onOpenMore)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = moreLabel,
                    color = colors.textSecondary,
                    fontSize = FoliaType.row,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = FoliaIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
