package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.font.FontWeight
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
 */
@Composable
fun FoliaSettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    bare: Boolean = false,
    first: Boolean = false,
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
        if (!bare && title != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = FoliaControl.groupTitleMinHeight)
                    .padding(horizontal = FoliaControl.groupTitlePaddingH)
                    .padding(bottom = FoliaControl.groupTitleGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = colors.textSecondary,
                    fontSize = FoliaType.groupTitle,
                    lineHeight = FoliaType.groupTitleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.card)
                .border(FoliaControl.hairline, colors.line, cardShape),
            verticalArrangement = Arrangement.spacedBy(FoliaControl.groupGap),
            content = content,
        )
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
                drawLine(
                    color = colors.line,
                    start = Offset(startPadding.toPx(), 0f),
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
        Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                RowLabel(title = title, subtitle = subtitle, enabled = enabled, titleContent = titleContent)
            }
            Spacer(Modifier.width(FoliaControl.rowGap))
            trailing()
        }
    }
}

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
        )
    }
    if (subtitle != null) {
        Text(
            text = subtitle,
            color = colors.textSecondary.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = FoliaType.hint,
            lineHeight = FoliaType.hintLineHeight,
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
