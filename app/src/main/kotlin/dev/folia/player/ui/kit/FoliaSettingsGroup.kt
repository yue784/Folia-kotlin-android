package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 设置分组外壳（对应 sonnet `settings/kit/Group.tsx`）。
 *
 * 形态照 `Group.tsx:11,14,36,37`：
 * - 组间距 `mt-7 first:mt-5`（28dp / 首个 20dp，由 [first] 区分）；
 * - 卡片 `rounded-xl bg-[--st-card]` + 1px `--st-line` 描边（12dp 圆角）；
 * - 分组标题 `text-[13px] font-semibold leading-5 text-[--st-t2]`，`mb-2 min-h-6 px-1`。
 *
 * [bare] = true 时不画标题（页面只有一个纯卡片组时用）。
 *
 * 对应 major `Group.tsx` 的三个可选槽位（本轮补）：
 * - [action]：标题行右端的轻动作（如「恢复默认衰减」）；
 * - [preview]：卡片顶部的一块实时预览（高 136、圆角 8、`--st-pv` 底，四边留 12）；
 * - [foot]：卡片下面的一行说明。
 */
@Composable
fun FoliaSettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    bare: Boolean = false,
    first: Boolean = false,
    action: (@Composable () -> Unit)? = null,
    preview: (@Composable () -> Unit)? = null,
    foot: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    val cardShape = RoundedCornerShape(FoliaControl.cardRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                top = if (first) FoliaControl.groupFirstTopGap else FoliaControl.groupTopGap,
            ),
    ) {
        if (!bare && (title != null || action != null)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = FoliaControl.groupTitleMinHeight)
                    .padding(horizontal = FoliaControl.groupTitlePaddingH)
                    .padding(bottom = FoliaControl.groupTitleGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        color = colors.textSecondary,
                        fontSize = FoliaType.groupTitle,
                        lineHeight = FoliaType.groupTitleLineHeight,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (action != null) {
                    Spacer(Modifier.weight(1f))
                    action()
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.card)
                .border(FoliaControl.hairline, colors.line, cardShape),
        ) {
            if (preview != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .height(136.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.preview),
                ) {
                    preview()
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(FoliaControl.groupGap),
                content = content,
            )
        }
        if (foot != null) {
            Text(
                text = foot,
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
        }
    }
}

/**
 * 设置行（对应 sonnet `settings/kit/Row.tsx`）。
 *
 * 形态照 `Row.tsx:99` + `kit.css:70-82`：
 * - 行高 `min-h-14`（56dp），`py-2.5`（10dp），左 `pl-4`（子行 `pl-10`）/ 右 `pr-4`；
 * - 标签与控件间距 `gap-x-6`（24dp）；
 * - 每行顶部 1px hairline（`left:16px`，子行 40px），**卡片首行不画**（[first]）。
 *
 * [stacked] = true 时控件换到下一行并铺满宽度——对应 sonnet 行内控件放不下时的自动换行，
 * 以及 `Slider stacked` 的形态。
 * [onClick] 非空时整行可点（例如打开二级页）；控件型设置不要传 onClick，交给尾随控件。
 */
@Composable
fun FoliaSettingRow(
    title: String = "",
    modifier: Modifier = Modifier,
    /** 标题位自定义内容（如带状态点的 [FoliaStatus]）；非空时不再画 [title] 文本。 */
    titleContent: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
    sub: Boolean = false,
    first: Boolean = false,
    stacked: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = FoliaTheme.colors
    val startPadding = if (sub) FoliaControl.rowPaddingStartSub else FoliaControl.rowPaddingStart
    val rowModifier = modifier
        .fillMaxWidth()
        .drawBehind {
            if (!first) {
                // 上游 `border-b` 画满整行宽（不从左缩进起），与 card 的 hairline 一致。
                drawLine(
                    color = colors.line,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = FoliaControl.hairline.toPx(),
                )
            }
        }
        .then(
            if (onClick != null) {
                Modifier.foliaClickable(enabled = enabled, onClick = onClick)
            } else {
                Modifier
            },
        )
        .padding(
            start = startPadding,
            end = FoliaControl.rowPaddingEnd,
            top = FoliaControl.rowPaddingV,
            bottom = FoliaControl.rowPaddingV,
        )
        // min-h-14 含上下 padding：内容区最小 = 56 − 10×2
        .heightIn(min = FoliaControl.rowMinHeight - FoliaControl.rowPaddingV * 2)

    if (stacked) {
        Column(modifier = rowModifier) {
            RowLabel(title = title, subtitle = subtitle, enabled = enabled, titleContent = titleContent)
            Spacer(Modifier.height(FoliaSpacing.sm))
            Column(modifier = Modifier.fillMaxWidth()) { trailing() }
        }
    } else {
        // 对齐上游 Row.tsx 的 `flex-wrap` + 标签 `flex-[1_1_140px]` + 控件 `ml-auto`：
        // 先量控件自然宽度，只要剩余空间还够标签最少 140dp 就同行右对齐；
        // 否则控件整块换到下一行右对齐，绝不把中文标签压成逐字竖排。
        SubcomposeLayout(modifier = rowModifier) { constraints ->
            val gapPx = FoliaControl.rowGap.roundToPx()
            val wrapGapPx = FoliaSpacing.sm.roundToPx()
            val minLabelPx = RowLabelMinWidth.roundToPx()
            val availableWidth = constraints.maxWidth
            val trailingPlaceables = subcompose("trailing") { trailing() }
                .map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            val trailingWidth = trailingPlaceables.maxOfOrNull { it.width } ?: 0
            val sideBySide = availableWidth >= minLabelPx + gapPx + trailingWidth
            val labelMaxWidth = if (sideBySide) {
                (availableWidth - gapPx - trailingWidth).coerceAtLeast(minLabelPx)
            } else {
                availableWidth
            }
            val labelPlaceables = subcompose("label") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    RowLabel(title = title, subtitle = subtitle, enabled = enabled, titleContent = titleContent)
                }
            }.map {
                it.measure(constraints.copy(minWidth = 0, maxWidth = labelMaxWidth, minHeight = 0))
            }
            val labelHeight = labelPlaceables.maxOfOrNull { it.height } ?: 0
            val trailingHeight = trailingPlaceables.maxOfOrNull { it.height } ?: 0
            val contentHeight = if (sideBySide) {
                maxOf(labelHeight, trailingHeight)
            } else {
                labelHeight + wrapGapPx + trailingHeight
            }
            val outHeight = maxOf(contentHeight, constraints.minHeight)
            val top = (outHeight - contentHeight) / 2
            layout(availableWidth, outHeight) {
                labelPlaceables.forEach { it.place(0, top) }
                val trailingY = top + if (sideBySide) {
                    (contentHeight - trailingHeight) / 2
                } else {
                    labelHeight + wrapGapPx
                }
                trailingPlaceables.forEach { it.place(availableWidth - trailingWidth, trailingY) }
            }
        }
    }
}

/** 上游 `Row.tsx` 的 `flex-[1_1_140px]`：标签列最少 140dp，窄屏时控件换行而不是压窄文字。 */
private val RowLabelMinWidth = 140.dp

/** 行标签 + 可选说明（Row.tsx:124-151）。 */
@Composable
private fun RowLabel(
    title: String,
    subtitle: String?,
    enabled: Boolean,
    titleContent: (@Composable () -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    if (titleContent != null) {
        titleContent()
    } else {
        Text(
            text = title,
            color = colors.primary.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = FoliaType.rowEmphasis,
            lineHeight = FoliaType.rowLineHeight,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (subtitle != null) {
        Text(
            text = subtitle,
            color = colors.textSecondary.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = FoliaType.hint,
            lineHeight = FoliaType.hintLineHeight,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * 「标签在上、控件在下」的设置行：等价于 [FoliaSettingRow] 的 [stacked] 分支。
 *
 * 仅用于滑杆、分段、图片选项这类横向放不下的控件（对应 sonnet `Slider stacked` 与
 * Row.tsx 的自动换行）。普通开关/链接行请直接用 [FoliaSettingRow]。
 */
@Composable
fun FoliaSettingBlock(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    first: Boolean = false,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    FoliaSettingRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        enabled = enabled,
        first = first,
        stacked = true,
    ) {
        content()
    }
}
