package dev.folia.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.player.ui.feature.playerpanel.PanelSkins
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 槽位原地更换浮层（契约 20 号 §4.1，对应 `PlayerControlSlotPicker.tsx`）。
 *
 * - 从底部升起，停在胶囊上方；点浮层外或返回键收起；
 * - 11 个动作 4 列排开，当前动作高亮；选中另一个槽位正放着的动作 = 两个槽位互换；
 * - 底部一行通往「设置 › 播放控制」，给不想长按的人留一条路。
 */
@Composable
fun PlayerControlSlotPicker(
    side: PlayerControlSlotSide,
    current: PlayerControlSlotAction,
    other: PlayerControlSlotAction,
    repeatMode: RepeatMode,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelect: (PlayerControlSlotAction) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f))
                .foliaTap(onClick = onDismiss),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = bottomPadding)
                    .width(296.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(skin.glassFill)
                    .border(1.dp, skin.edge, RoundedCornerShape(24.dp))
                    .foliaTap(onClick = {})
                    // sonnet `rounded-3xl p-2`（契约 12 §3.1）：外框 24dp 圆角 + 8dp 内边距。
                    .padding(8.dp),
            ) {
                Text(
                    text = if (side == PlayerControlSlotSide.PRIMARY) "主槽位" else "副槽位",
                    color = colors.textSecondary.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp),
                )
                PlayerControlSlotAction.entries.chunked(4).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        // `grid-cols-4 gap-1` = 4dp。
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        row.forEach { action ->
                            SlotOption(
                                action = action,
                                isCurrent = action == current,
                                isOther = action == other,
                                repeatMode = repeatMode,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelect(action) },
                            )
                        }
                        // 最后一行不足 4 格：补空位，保持列宽一致。
                        repeat(4 - row.size) {
                            Box(Modifier.weight(1f))
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(1.dp)
                        .background(colors.line2.copy(alpha = 0.5f)),
                )
                Text(
                    text = "前往设置 › 播放控制",
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .foliaClickable(onClick = onOpenSettings)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun SlotOption(
    action: PlayerControlSlotAction,
    isCurrent: Boolean,
    isOther: Boolean,
    repeatMode: RepeatMode,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            // 项 `rounded-2xl` = 16dp。
            .clip(RoundedCornerShape(16.dp))
            .background(
                when {
                    isCurrent -> colors.accent.copy(alpha = 0.16f)
                    isOther -> colors.textSecondary.copy(alpha = 0.08f)
                    else -> Color.Transparent
                },
            )
            .foliaClickable(onClick = onClick)
            // `px-1 py-2` = 4dp / 8dp。
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = controlSlotIcon(action, repeatMode, liked = false),
            contentDescription = null,
            tint = if (isCurrent) colors.accent else colors.primary.copy(alpha = 0.82f),
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = action.label,
            color = if (isCurrent) colors.accent else colors.textSecondary,
            // `text-[10.5px]`
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
