package dev.folia.player.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.foliaMotionSpec
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 折叠组（对应 sonnet `settings/kit/FoldedGroup.tsx`）。
 *
 * 一张独立卡片，收起时只有一行：标题 + 右侧一句摘要 + 箭头；展开后内容行接在同一张卡里，
 * 行间的 hairline 由 [FoliaSettingRow] 自己画（组内首行不要传 `first = true`）。
 *
 * 尺寸照 `FoldedGroup.tsx:78-82`：行 `min-h-14`（56dp）、`px-4 py-2.5`、`gap-3`；
 * 标题 `text-sm leading-5`（14/20）主色，摘要 `text-[13px]` 次要色，ChevronRight 16dp 展开转 90°。
 */
@Composable
fun FoliaFoldedGroup(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    initiallyOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    val cardShape = RoundedCornerShape(FoliaControl.cardRadius)
    var open by remember { mutableStateOf(initiallyOpen) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = FoliaControl.groupTopGap),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.card)
                .border(FoliaControl.hairline, colors.line, cardShape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .foliaClickable { open = !open }
                    .padding(horizontal = FoliaSpacing.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                Text(
                    text = title,
                    color = colors.primary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (summary != null) {
                    Text(
                        text = summary,
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = FoliaIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(if (open) 90f else 0f),
                )
            }
            AnimatedVisibility(
                visible = open,
                enter = expandVertically(animationSpec = foliaMotionSpec(180)) + fadeIn(foliaMotionSpec(140)),
                exit = shrinkVertically(animationSpec = foliaMotionSpec(160)) + fadeOut(foliaMotionSpec(120)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) { content() }
            }
        }
    }
}
