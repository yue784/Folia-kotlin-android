package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 下划线页签（对应 sonnet `settings/kit/Tabs.tsx`）。
 *
 * 形态照 `Tabs.tsx:73,81,96,107`：
 * - 容器底部 1px `--st-line` 收边；
 * - 页签 `h-9`（36dp）、`px-1`（4dp）、`text-[13px]`、间距 `gap-[18px]`；
 * - 选中 `--st-t1` + **accent 色 2px 下划线**（`inset-x-1 bottom-0 h-0.5`），未选 `--st-t2`。
 *
 * 这是设置页的页内分组导航，与首页的一级胶囊页签（[FoliaChip]）是两回事，不可混用。
 */
@Composable
fun FoliaSettingsTabs(
    tabs: List<Pair<String, String>>,
    activeId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(FoliaControl.tabGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { (id, label) ->
                val current = id == activeId
                Box(
                    modifier = Modifier
                        .height(FoliaControl.tabHeight)
                        .foliaClickable { onSelect(id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (current) colors.primary else colors.textSecondary,
                        fontSize = FoliaType.tab,
                        fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = FoliaControl.tabInsetX),
                    )
                    if (current) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = FoliaControl.tabInsetX)
                                .height(FoliaControl.tabIndicator)
                                .background(
                                    color = colors.accent,
                                    shape = RoundedCornerShape(
                                        topStart = FoliaControl.tabIndicator,
                                        topEnd = FoliaControl.tabIndicator,
                                    ),
                                ),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(FoliaControl.hairline)
                .background(colors.line),
        )
    }
}
