package dev.folia.player.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.FoliaSlotPicker
import dev.folia.player.ui.kit.capsuleGlassSurface
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.player.PlayerControlSlotSide
import dev.folia.player.ui.player.controlSlotIcon
import dev.folia.player.ui.player.swapOrAssignSlot
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 控制栏布局编辑器（移植上游 `PlayerControlLayoutEditor.tsx`）：
 * 上面是缩小的胶囊（快捷栏一排在上、进度条与两个槽位在下），下面是还没摆出去的控件；
 * 点池里的控件加进快捷栏末尾（满 8 个不能再加），点快捷栏角上的「−」拿下，点槽位打开原地更换浮层。
 * 一个控件只出现在一处（槽位 > 快捷栏 > 池），规则由 `PlayerControlSlotAction` 的持久化串保证。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerControlLayoutSection(
    settings: Map<String, String>,
    onSet: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val surface = capsuleGlassSurface(colors.isDark)
    val ink = colors.primary
    val primaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_PRIMARY],
        PlayerControlSlotAction.DEFAULT_PRIMARY,
    )
    val secondaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_SECONDARY],
        PlayerControlSlotAction.DEFAULT_SECONDARY,
    )
    val island = PlayerControlSlotAction.normalizeIsland(
        settings[PlayerControlSlotAction.KEY_ISLAND],
        primaryAction,
        secondaryAction,
    )
    var pickerSide by remember { mutableStateOf<PlayerControlSlotSide?>(null) }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }

    fun commitIsland(next: List<PlayerControlSlotAction>) {
        onSet(PlayerControlSlotAction.KEY_ISLAND, PlayerControlSlotAction.encodeIsland(next))
    }

    val placed = buildSet {
        add(primaryAction)
        add(secondaryAction)
        addAll(island)
    }
    val pool = PlayerControlSlotAction.entries.filter { it !in placed }
    val islandFull = island.size >= PlayerControlSlotAction.CAPSULE_ISLAND_MAX

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.55f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- 缩小的胶囊预览 ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (colors.isDark) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.45f))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "快捷栏",
                    color = ink.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (islandFull) {
                        "已放满 ${PlayerControlSlotAction.CAPSULE_ISLAND_MAX} 个"
                    } else {
                        "${island.size} / ${PlayerControlSlotAction.CAPSULE_ISLAND_MAX}"
                    },
                    color = if (islandFull) colors.accent else ink.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            // 快捷栏（浮岛）：圆角胶囊 + 右侧固定命令面板钮。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(surface.fill)
                    .border(1.dp, surface.edge, CircleShape),
            ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (island.isEmpty()) {
                    Text(
                        text = "从下面点选控件放上来",
                        color = ink.copy(alpha = 0.40f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                }
                island.forEachIndexed { index, action ->
                    Box(contentAlignment = Alignment.TopStart) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .foliaClickable(onClick = {
                                    commitIsland(island.toMutableList().also { it.removeAt(index) })
                                }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = slotActionIcon(action),
                                contentDescription = "${action.label}（点按拿下）",
                                tint = ink.copy(alpha = 0.85f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        // 角上的「−」：点一下从快捷栏拿下（触屏没有键盘 Delete，保留点击热区）。
                        Box(
                            modifier = Modifier
                                .offset(x = (-4).dp, y = (-4).dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(ink.copy(alpha = 0.55f))
                                .foliaClickable(onClick = {
                                    commitIsland(island.toMutableList().also { it.removeAt(index) })
                                }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = FoliaIcons.Close,
                                contentDescription = "从快捷栏移除${action.label}",
                                tint = surface.fill,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                    }
                }
                if (island.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(ink.copy(alpha = 0.15f)),
                    )
                }
                Icon(
                    imageVector = FoliaIcons.Command,
                    contentDescription = "命令面板（固定在最右，不可移动）",
                    tint = ink.copy(alpha = 0.35f),
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(16.dp),
                )
            }
            }
            // 最下一行：播放键 + 进度条 + 两个槽位。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(surface.fill)
                    .border(1.dp, surface.edge, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = FoliaIcons.PlayArrow,
                    contentDescription = null,
                    tint = ink.copy(alpha = 0.70f),
                    modifier = Modifier.size(16.dp),
                )
                FoliaProgressBar(
                    progress = 0.4f,
                    onSeekFraction = {},
                    enabled = false,
                    showTimes = false,
                    showThumb = false,
                    modifier = Modifier.weight(1f),
                )
                SlotTile(
                    action = primaryAction,
                    onBounds = { anchorBounds = it },
                    onClick = { pickerSide = PlayerControlSlotSide.PRIMARY },
                )
                SlotTile(
                    action = secondaryAction,
                    onBounds = { anchorBounds = it },
                    onClick = { pickerSide = PlayerControlSlotSide.SECONDARY },
                )
            }
        }

        // ---- 未摆放的控件池 ----
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (pool.isEmpty()) {
                Text(
                    text = "全部控件都已摆上",
                    color = ink.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            pool.forEach { action ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceVariant.copy(alpha = 0.85f))
                        .foliaClickable(enabled = !islandFull, onClick = {
                            if (!islandFull) commitIsland(island + action)
                        })
                        .alpha(if (islandFull) 0.45f else 1f)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = slotActionIcon(action),
                        contentDescription = null,
                        tint = ink.copy(alpha = 0.70f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = action.label,
                        color = ink,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                text = "恢复默认布局",
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .foliaClickable(onClick = {
                        onSet(PlayerControlSlotAction.KEY_PRIMARY, PlayerControlSlotAction.DEFAULT_PRIMARY.key)
                        onSet(PlayerControlSlotAction.KEY_SECONDARY, PlayerControlSlotAction.DEFAULT_SECONDARY.key)
                        onSet(
                            PlayerControlSlotAction.KEY_ISLAND,
                            PlayerControlSlotAction.encodeIsland(PlayerControlSlotAction.DEFAULT_ISLAND),
                        )
                    })
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }

    pickerSide?.let { side ->
        FoliaSlotPicker(
            title = if (side == PlayerControlSlotSide.PRIMARY) "左侧按钮" else "右侧按钮",
            current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction,
            other = if (side == PlayerControlSlotSide.PRIMARY) secondaryAction else primaryAction,
            iconFor = { slotActionIcon(it) },
            labelFor = { it.label },
            onSelect = { action ->
                swapOrAssignSlot(side, action, primaryAction, secondaryAction, onSet)
                pickerSide = null
            },
            onOpenSettings = { pickerSide = null },
            onDismiss = { pickerSide = null },
            anchorBounds = anchorBounds,
        )
    }
}

@Composable
private fun SlotTile(
    action: PlayerControlSlotAction,
    onBounds: (Rect) -> Unit,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .size(36.dp)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) }
            .clip(CircleShape)
            .background(if (colors.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f))
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = slotActionIcon(action),
            contentDescription = "${action.label}（点按更换）",
            tint = colors.primary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 设置页里循环按钮用固定代表态图标（不需要运行时 repeat 状态）。 */
private fun slotActionIcon(action: PlayerControlSlotAction): androidx.compose.ui.graphics.vector.ImageVector =
    controlSlotIcon(action, RepeatMode.OFF, liked = false)
