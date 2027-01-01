package dev.folia.player.ui.tone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import java.util.Locale

/** 调音页通用控件；两个面板只用这些，不各自复制一套样式。 */

@Composable
internal fun ToneSection(
    title: String,
    supporting: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            fontSize = FoliaType.groupTitle,
            lineHeight = FoliaType.groupTitleLineHeight,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
        )
        if (supporting != null) {
            Text(
                text = supporting,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                color = colors.textTertiary,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        content()
    }
}

@Composable
internal fun ToneSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = colors.primary,
                fontSize = FoliaType.row,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                maxLines = 1,
            )
        }
        FoliaSlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun ToneToggleRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = FoliaType.row,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = supporting,
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FoliaToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal fun formatDb(db: Float): String = String.format(Locale.US, "%+.1f dB", db)

internal fun formatPercent(percent: Int): String = "$percent%"

internal fun formatHz(hz: Float): String =
    if (hz < 1000f) String.format(Locale.US, "%.0f Hz", hz)
    else String.format(Locale.US, "%.2f kHz", hz / 1000f)

internal fun formatQ(q: Float): String = String.format(Locale.US, "Q %.2f", q)
