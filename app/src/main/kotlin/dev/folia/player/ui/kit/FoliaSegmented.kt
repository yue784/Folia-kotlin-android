package dev.folia.player.ui.kit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.foliaMotionSpec
import kotlin.math.roundToInt

/** 分段控件外观。Kit 是设置页的 32 高分段；Pill 是墙面工具面板「开灯 / 关灯」的两段胶囊。 */
enum class FoliaSegmentedVariant { Kit, Pill }

/**
 * 通用分段控件（对应 major `settings/kit/Segmented.tsx`；Pill 对应 `.lattice-tools-lights-toggle`）。
 *
 * Kit：容器高 32、圆角 8、底 fill、内边距 2；选项高 28、圆角 6、13sp、左右 12（铺满 6）；
 * 选中标记为 `--st-raise` + 0 1px 2px 黑影，随选择滑动；选中只换字色不加粗；禁用 .40；已选项不回调。
 * Pill：外层胶囊、描边 currentColor 18%、内边距 3、gap 2；每段 min-width 44、10.5sp/650；
 * 选中 accent 底 + onAccent 字，未选 primary 58%。
 *
 * 语义：整组 selectableGroup + 每项 Role.RadioButton + selected；禁用项不触发回调。
 */
@Composable
fun <T> FoliaSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** true = 每个选项等分整宽（兼容既有调用；major `fill` 传 false 时按内容宽度）。 */
    fill: Boolean = true,
    /** 每个选项前置的内容（图标 / 色点）；传了就画在文字左边。 */
    leading: (@Composable (T) -> Unit)? = null,
    /** 单个选项是否可用。 */
    optionEnabled: (T) -> Boolean = { true },
    /** 只画 [leading] 不画文字（亮暗切换那两个太阳 / 月亮）。 */
    iconOnly: Boolean = false,
    variant: FoliaSegmentedVariant = FoliaSegmentedVariant.Kit,
) {
    if (variant == FoliaSegmentedVariant.Pill) {
        PillSegmented(
            options = options,
            selected = selected,
            onSelect = onSelect,
            label = label,
            modifier = modifier,
            enabled = enabled,
            leading = leading,
            optionEnabled = optionEnabled,
            iconOnly = iconOnly,
        )
        return
    }

    val colors = FoliaTheme.colors
    val containerShape = RoundedCornerShape(FoliaControl.segmentRadius)
    val itemShape = RoundedCornerShape(FoliaControl.segmentItemRadius)
    val selectedIndex = options.indexOf(selected)
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    val density = LocalDensity.current

    val animX by animateFloatAsState(
        targetValue = bounds[selectedIndex]?.left ?: 0f,
        animationSpec = foliaMotionSpec(FoliaMotion.moveMs, FoliaEase.out),
        label = "segmentMarkX",
    )
    val animWidth by animateFloatAsState(
        targetValue = bounds[selectedIndex]?.width ?: 0f,
        animationSpec = foliaMotionSpec(FoliaMotion.moveMs, FoliaEase.out),
        label = "segmentMarkWidth",
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.40f)
            .heightIn(min = FoliaControl.segmentHeight)
            .clip(containerShape)
            .background(colors.fill)
            .padding(FoliaControl.segmentInset),
    ) {
        // 选中标记：滑到当前选项的位置（尺寸/位置取实际测量值，铺满与不铺满都成立）。
        if (selectedIndex in options.indices && animWidth > 0f) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(animX.roundToInt(), 0) }
                    .width(with(density) { animWidth.toDp() })
                    .height(FoliaControl.segmentItemHeight)
                    .shadow(
                        elevation = 2.dp,
                        shape = itemShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.20f),
                        spotColor = Color.Black.copy(alpha = 0.20f),
                    )
                    .clip(itemShape)
                    .background(colors.raise),
            )
        }
        Row(
            modifier = Modifier
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val interactions = remember(options.size) { List(options.size) { MutableInteractionSource() } }
            options.forEachIndexed { index, option ->
                val active = option == selected
                val itemOn = enabled && optionEnabled(option)
                val itemModifier = if (fill) Modifier.weight(1f) else Modifier
                Box(
                    modifier = itemModifier
                        .height(FoliaControl.segmentItemHeight)
                        .onGloballyPositioned { bounds[index] = it.boundsInParent() }
                        .clip(itemShape)
                        .alpha(if (optionEnabled(option)) 1f else 0.40f)
                        .selectable(
                            selected = active,
                            enabled = itemOn,
                            role = Role.RadioButton,
                            interactionSource = interactions[index],
                            indication = null,
                            onClick = { if (!active) onSelect(option) },
                        )
                        .padding(
                            horizontal = when {
                                // 纯图标（亮暗两枚）：收紧到 30dp 宽，对齐 major `Segments` iconOnly。
                                iconOnly && !fill -> 7.dp
                                fill -> FoliaControl.segmentItemPaddingHFill
                                else -> FoliaControl.segmentItemPaddingH
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        leading?.invoke(option)
                        if (!iconOnly) {
                            Text(
                                text = label(option),
                                color = if (active) colors.primary else colors.textSecondary,
                                fontSize = FoliaType.row,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> PillSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier,
    enabled: Boolean,
    leading: (@Composable (T) -> Unit)?,
    optionEnabled: (T) -> Boolean,
    iconOnly: Boolean,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    val interactions = remember(options.size) { List(options.size) { MutableInteractionSource() } }
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.40f)
            .clip(shape)
            .background(if (colors.isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
            .border(1.dp, colors.primary.copy(alpha = 0.18f), shape)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val active = option == selected
            val itemOn = enabled && optionEnabled(option)
            Box(
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .alpha(if (optionEnabled(option)) 1f else 0.40f)
                    .clip(shape)
                    .background(if (active) colors.accent else Color.Transparent)
                    .selectable(
                        selected = active,
                        enabled = itemOn,
                        role = Role.RadioButton,
                        interactionSource = interactions[index],
                        indication = null,
                        onClick = { if (!active) onSelect(option) },
                    )
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    leading?.invoke(option)
                    if (!iconOnly) {
                        Text(
                            text = label(option),
                            color = if (active) colors.onAccent else colors.primary.copy(alpha = 0.58f),
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
