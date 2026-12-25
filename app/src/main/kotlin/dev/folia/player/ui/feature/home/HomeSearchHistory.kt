package dev.folia.player.ui.feature.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 首页搜索历史面板（major `HomeSearchHistory.tsx`）：贴在搜索框下方，一条一个标签，
 * 点标签再搜一次、标签右侧的叉删这一条、右上「清空」删整份。
 *
 * 数据是共享的搜索历史（`HomeViewModel.searchHistory` ← `SettingsRepository.search_history`），
 * 与搜索页 / 命令面板同一份；面板自己不含状态。
 * 触控：每个可点区域 ≥ 40–44dp（安卓需要）；外观保持 major 的圆角玻璃面板 + 小标签。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeSearchHistoryPanel(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (history.isEmpty()) return
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .shadow(elevation = 14.dp, shape = shape, clip = false)
            .clip(shape)
            .background(colors.menu)
            .border(1.dp, colors.line2, shape)
            // 吃掉面板空白处的点击，避免落到后面的「点外部收起」遮罩上（点面板不该把面板关掉）。
            .foliaTap { }
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "搜索历史",
                color = colors.primary.copy(alpha = 0.5f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                modifier = Modifier.weight(1f),
            )
            FoliaPillButton(
                text = "清空",
                onClick = onClear,
                kind = FoliaPillKind.Bare,
                compact = true,
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            history.forEach { item ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(colors.fill2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .foliaTap { onPick(item) }
                            .padding(start = 12.dp, end = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item,
                            color = colors.primary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                    }
                    FoliaCircleIconButton(
                        icon = FoliaIcons.Close,
                        contentDescription = "删除 $item",
                        onClick = { onRemove(item) },
                        size = 24.dp,
                        iconSize = 10.dp,
                        tint = colors.primary.copy(alpha = 0.5f),
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
            }
        }
    }
}
