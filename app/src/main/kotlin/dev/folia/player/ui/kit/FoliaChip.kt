package dev.folia.player.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.foliaMotionSpec

/** 通用胶囊标签（对应 sonnet `Chips` 的单项）。选中态用主文字色底，未选中只有淡底。 */
@Composable
fun FoliaChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = FoliaTheme.colors
    val background by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.fill2,
        animationSpec = foliaMotionSpec(FoliaMotion.fastMs),
        label = "chipBackground",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) colors.background else colors.textSecondary,
        animationSpec = foliaMotionSpec(FoliaMotion.fastMs),
        label = "chipForeground",
    )
    Box(
        modifier = modifier
            .height(FoliaControl.chipHeight)
            .clip(FoliaRadius.pill)
            .background(background)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = FoliaSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) foreground else foreground.copy(alpha = 0.38f),
            fontSize = FoliaType.row,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

/**
 * 可横滑的胶囊标签组（对应 sonnet `Chips` 整组）。
 * 宽度不够时横向滚动，不压缩、不换行——页签语义比「全部看见」更重要。
 */
@Composable
fun <T> FoliaChipRow(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            FoliaChip(
                label = label(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = enabled,
            )
        }
    }
}
