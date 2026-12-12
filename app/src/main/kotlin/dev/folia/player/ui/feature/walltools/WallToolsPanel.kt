package dev.folia.player.ui.feature.walltools

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryWallLook
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 墙面右下角的工具面板（对应 sonnet `WallToolsButton` + `WallToolsRows`）。
 *
 * 结构与数值全部照 `components/wall/WallToolsButton.css` 抄：
 *
 * | 元素 | CSS | 这里 |
 * |---|---|---|
 * | 面板宽 | `min(296px, 100vw - 32px)` | [PanelWidth] |
 * | 面板内边距 / 行距 | `10px` / `2px` | 同 |
 * | 面板圆角 | `24px` | 同 |
 * | 面板底 | 暗 `rgb(0 0 0 / 40%)`、日光 `rgb(255 255 255 / 62%)` | 同 |
 * | 快捷格 | 6 列、`40px` 高、`12px` 圆角、`bg-white/6%`、图标 18 | 同 |
 * | 条目行 | `min-height 38px`、`gap 11px`、`padding 0 12px`、`13px` | 同 |
 * | 音量行 | `38px`、`gap 8px`、轨道 4/拇指 14/数值 38 | 同 |
 * | 小标题 | `10px/700`、`letter-spacing .06em`、上发丝线 | 同 |
 * | 开关 | `30×18`、旋钮 `12`、偏 `12px` | 同 |
 * | 底部开关 | 两段「开灯 / 关灯」、段宽 44、`10.5px/650` | 同 |
 * | 操作提示 | `32×32` 的 ? 按钮 + 可展开的列表（行 30、`12px`） | 同 |
 *
 * 唯一不画的是 sonnet 的「生成主题」格（要 AI 主题生成，本端没有这个能力）。
 * sonnet 自己也按「缺的跳过」处理（`useWallToolsCommonActions` 返回 null 就不占格）。
 */
@Composable
fun WallToolsPanel(
    look: LibraryWallLook,
    posterTint: Boolean,
    volume: Float,
    muted: Boolean,
    queueOpen: Boolean,
    canShuffle: Boolean,
    hasCurrent: Boolean,
    onShuffle: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenPlayer: () -> Unit,
    /** 打开队列拼贴（Lattice）；null = 快捷排里没有这一格（已经在队列页上）。 */
    onOpenQueue: (() -> Unit)?,
    /** 打开设置；null = 外壳没给动作，这一格不画。 */
    onOpenSettings: (() -> Unit)?,
    onCycleLook: () -> Unit,
    onTogglePosterTint: () -> Unit,
    onVolumePreview: (Float) -> Unit,
    onVolumeCommit: (Float) -> Unit,
    onToggleMute: () -> Unit,
    /** 墙面灯光（`lattice_lights_on`）：面板底部的「开灯 / 关灯」两段开关。 */
    lightsOn: Boolean,
    onToggleLights: () -> Unit,
    /** 帮助列表的行：左边一句说明，右边一个标签（sonnet 里右边是键位 kbd）。 */
    helpRows: List<WallToolsHelpRow>,
    /** 「墙面外观 → 透光」这一行是否出现（网格主题没有墙，只有按钮与音量）。 */
    showWallLook: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val dark = colors.isDark
    // 「操作提示」展开着没有：sonnet 是面板自己的 state，收起面板即复位。
    var helpOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val width = minOf(PanelWidth, maxWidth - PanelSideInset * 2)
        Column(
            modifier = Modifier
                .width(width)
                .shadow(
                    elevation = 24.dp,
                    shape = PanelShape,
                    ambientColor = Color.Black.copy(alpha = 0.30f),
                    spotColor = Color.Black.copy(alpha = 0.30f),
                )
                .clip(PanelShape)
                .background(if (dark) PanelFillDark else PanelFillLight)
                .border(1.dp, if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f), PanelShape)
                .padding(PanelPadding),
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            QuickRow(
                dark = dark,
                queueOpen = queueOpen,
                canShuffle = canShuffle,
                hasCurrent = hasCurrent,
                onShuffle = onShuffle,
                onToggleQueue = onToggleQueue,
                onOpenQueue = onOpenQueue,
                onOpenPlayer = onOpenPlayer,
                onOpenSettings = onOpenSettings,
            )

            VolumeRow(
                dark = dark,
                volume = volume,
                muted = muted,
                onPreview = onVolumePreview,
                onCommit = onVolumeCommit,
                onToggleMute = onToggleMute,
            )

            if (showWallLook) {
                GroupHeading(text = "墙面外观", dark = dark)

                // 「墙面外观」的透光档位：点一下循环 实色 → 部分透明 → 全透明。
                // sonnet 是 `keepOpen: true`（切完面板不收起，让人看到新值）。
                ActionRow(
                    dark = dark,
                    icon = FoliaIcons.Blinds,
                    label = "透光",
                    value = look.label,
                    onClick = onCycleLook,
                )
            }

            // 叠色开关两边都有（颜色与强度的细调仍在设置页与命令面板）。
            ToggleRow(
                dark = dark,
                icon = FoliaIcons.Layers3,
                label = "海报聚焦叠色",
                checked = posterTint,
                onToggle = onTogglePosterTint,
            )

            // 面板底部：开灯 / 关灯 + 操作提示（`.lattice-tools-help-section`）。
            HelpSection(
                dark = dark,
                lightsOn = lightsOn,
                onToggleLights = onToggleLights,
                helpOpen = helpOpen,
                onToggleHelp = { helpOpen = !helpOpen },
                helpRows = helpRows,
            )
        }
    }
}

/**
 * 顶部一排纯图标快捷格（`WallToolsQuickRow`）：**固定 6 列**，缺的格子留空而不是把剩下的拉宽。
 *
 * sonnet 的固定顺序是 shuffle / theme / queue / destination / open-player / open-settings；
 * 本端没有「生成主题」（要 AI 主题生成），所以是 5 格 + 1 个空格。
 */
@Composable
private fun QuickRow(
    dark: Boolean,
    queueOpen: Boolean,
    canShuffle: Boolean,
    hasCurrent: Boolean,
    onShuffle: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenQueue: (() -> Unit)?,
    onOpenPlayer: () -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    val actions = buildList {
        add(QuickAction(FoliaIcons.Shuffle, "打乱播放队列", enabled = canShuffle, onClick = onShuffle))
        // 队列格：开合上方的队列浮岛（aria-expanded 在 sonnet 里就是一个状态）。
        add(
            QuickAction(
                FoliaIcons.QueueMusic,
                if (queueOpen) "收起播放队列" else "展开播放队列",
                active = queueOpen,
                onClick = onToggleQueue,
            ),
        )
        // 去处格：去队列拼贴（sonnet `destination`，bravais 是 open-lattice，文案 `libraryBravais.toolsLattice`）。
        if (onOpenQueue != null) {
            add(QuickAction(FoliaIcons.PanelsTopLeft, "前往 Lattice", onClick = onOpenQueue))
        }
        add(QuickAction(FoliaIcons.Album, "打开播放页", enabled = hasCurrent, onClick = onOpenPlayer))
        if (onOpenSettings != null) {
            add(QuickAction(FoliaIcons.Settings, "打开设置", onClick = onOpenSettings))
        }
    }
    Row(
        // `.lattice-tools-quick { margin-bottom: 4px }`
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(QuickGap),
    ) {
        actions.forEach { action ->
            QuickCell(
                icon = action.icon,
                label = action.label,
                dark = dark,
                enabled = action.enabled,
                active = action.active,
                onClick = action.onClick,
            )
        }
        // 补齐到 6 列：格子宽度一致，缺的留空。
        repeat((QuickColumns - actions.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}

private data class QuickAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val active: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun RowScope.QuickCell(
    icon: ImageVector,
    label: String,
    dark: Boolean,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val fill = when {
        active -> colors.accent.copy(alpha = 0.18f)
        dark -> Color.White.copy(alpha = 0.06f)
        else -> Color.Black.copy(alpha = 0.05f)
    }
    Box(
        modifier = Modifier
            .weight(1f)
            .height(QuickCellHeight)
            .clip(QuickCellShape)
            .background(fill)
            .foliaTap(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                !enabled -> colors.primary.copy(alpha = 0.35f)
                active -> colors.accent
                else -> colors.primary
            },
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 音量一行：左侧图标（点一下静音）、轨道、右侧百分比。 */
@Composable
private fun VolumeRow(
    dark: Boolean,
    volume: Float,
    muted: Boolean,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onToggleMute: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val shown = if (muted) 0f else volume
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .clip(RowShape)
            .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
            .padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .foliaTap(onClick = onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (muted || shown <= 0f) FoliaIcons.VolumeOff else FoliaIcons.VolumeUp,
                contentDescription = if (muted) "取消静音" else "静音",
                tint = if (muted) colors.accent else colors.primary,
                modifier = Modifier.size(17.dp),
            )
        }
        VolumeTrack(
            value = shown,
            accent = colors.accent,
            track = colors.primary.copy(alpha = 0.18f),
            knob = colors.primary,
            onPreview = onPreview,
            onCommit = onCommit,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (muted) "静音" else "${(shown * 100).toInt()}%",
            color = colors.primary.copy(alpha = 0.66f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.width(38.dp),
        )
    }
}

/** 轨道 4dp 圆角、拇指 14dp（`::-webkit-slider-thumb`）。 */
@Composable
private fun VolumeTrack(
    value: Float,
    accent: Color,
    track: Color,
    knob: Color,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(value) }
    LaunchedEffect(value) { if (!dragging) local = value }
    val shown = local.coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier = modifier
            .height(22.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    dragging = true
                    local = (down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onPreview(local)
                    down.consume()
                    var pointer = down
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointer.id } ?: break
                        if (!change.pressed) break
                        local = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onPreview(local)
                        change.consume()
                        pointer = change
                    }
                    dragging = false
                    onCommit(local)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidth = maxWidth
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(track),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(shown)
                    .height(4.dp)
                    .background(accent),
            )
        }
        Box(
            modifier = Modifier
                .offsetCompensated(shown, trackWidth)
                .size(14.dp)
                .shadow(2.dp, RoundedCornerShape(percent = 50), clip = false)
                .clip(RoundedCornerShape(percent = 50))
                .background(knob),
        )
    }
}

/** 把 0..1 映射成「在 trackWidth 上偏移」，并让拇指正好骑在填充末端。 */
private fun Modifier.offsetCompensated(fraction: Float, trackWidth: Dp): Modifier =
    this.then(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val trackPx = trackWidth.roundToPx()
            val x = ((trackPx - placeable.width) * fraction.coerceIn(0f, 1f)).toInt()
            layout(placeable.width, placeable.height) { placeable.placeRelative(x, 0) }
        },
    )

/** 分组小标题：上发丝线 + 小号字（`.lattice-tools-heading`）。 */
@Composable
private fun GroupHeading(text: String, dark: Boolean) {
    val colors = FoliaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 12.dp, end = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.09f)),
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = text,
            color = colors.primary.copy(alpha = 0.52f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        )
        Spacer(Modifier.height(1.dp))
    }
}

/** 动作行：图标 + 文案 + 右侧当前值（`.lattice-tools-action` + `.lattice-tools-value`）。 */
@Composable
private fun ActionRow(
    dark: Boolean,
    icon: ImageVector,
    label: String,
    value: String?,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .clip(RowShape)
            .foliaTap(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(17.dp))
        Text(text = label, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (value != null) {
            Spacer(Modifier.weight(1f))
            Text(
                text = value,
                color = colors.primary.copy(alpha = 0.6f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** 开关行：图标 + 文案 + 右侧 30×18 开关。 */
@Composable
private fun ToggleRow(
    dark: Boolean,
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .clip(RowShape)
            .foliaTap(onClick = onToggle)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(17.dp))
        Text(text = label, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        ToggleSwitch(checked = checked, accent = colors.accent, onAccent = colors.onAccent, dark = dark)
    }
}

/** `.lattice-tools-toggle`：30×18、边框 currentColor、开启时强调色底 + 旋钮右移 12。 */
@Composable
private fun ToggleSwitch(checked: Boolean, accent: Color, onAccent: Color, dark: Boolean) {
    val knobShift by animateFloatAsState(
        targetValue = if (checked) 12f else 0f,
        animationSpec = tween(160),
        label = "wallToolsToggle",
    )
    val fg = FoliaTheme.colors.primary
    Box(
        modifier = Modifier
            .width(30.dp)
            .height(18.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (checked) accent else Color.Transparent)
            // 描边一直是 currentColor：关着时整颗 42% 透明，开着时满色（`.is-on { opacity: 1 }`）。
            .border(
                1.dp,
                fg.copy(alpha = if (checked) 1f else 0.42f),
                RoundedCornerShape(percent = 50),
            )
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = knobShift.dp)
                .size(12.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(if (checked) onAccent else fg.copy(alpha = 0.42f)),
        )
    }
}

/**
 * 帮助列表的一行：左边一句说明，右边一个标签。
 *
 * sonnet 的 `help` 是若干 `<li>`：`<span>说明</span><kbd>键位</kbd>`（桌面端全是键位）。
 * 本端是纯触屏，标签位放的是手势 / 去向（例如「单指」「双指」），机制与排版照旧。
 */
data class WallToolsHelpRow(val label: String, val key: String? = null)

/**
 * 面板底部那一块（`.lattice-tools-help-section`）：左边「开灯 / 关灯」两段开关，右边一颗「?」，
 * 点开在下面长出一列操作提示（`.lattice-tools-help`）。
 */
@Composable
private fun HelpSection(
    dark: Boolean,
    lightsOn: Boolean,
    onToggleLights: () -> Unit,
    helpOpen: Boolean,
    onToggleHelp: () -> Unit,
    helpRows: List<WallToolsHelpRow>,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // border-top: 1px solid rgb(255 255 255 / 10%)（日光 0 0 0 / 9%）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.09f)),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LightsToggle(lightsOn = lightsOn, onToggle = onToggleLights, dark = dark)
            // `.lattice-tools-help-trigger`：32×32，靠右。
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .foliaTap(onClick = onToggleHelp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Help,
                    contentDescription = if (helpOpen) "收起操作提示" else "操作提示",
                    tint = colors.primary.copy(alpha = if (helpOpen) 1f else 0.72f),
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = helpOpen,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(140)) + fadeOut(tween(140)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                helpRows.forEachIndexed { index, row ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(
                                    if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.06f),
                                ),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = HelpRowHeight),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.label,
                            color = colors.primary.copy(alpha = 0.76f),
                            fontSize = 12.sp,
                        )
                        if (row.key != null) {
                            Text(
                                text = row.key,
                                color = colors.primary.copy(alpha = 0.86f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .padding(start = 12.dp)
                                    .border(
                                        1.dp,
                                        colors.primary.copy(alpha = 0.36f),
                                        RoundedCornerShape(6.dp),
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 「开灯 / 关灯」两段开关（`.lattice-tools-lights-toggle`）：
 * inline-grid 两列、gap 2、padding 3、描边 currentColor 18%、`bg-white/6%`（日光 `bg-black/5%`）、胶囊圆角；
 * 每一段 `min-width: 44px`、`padding: 4px 9px`、10.5px/650，选中段用强调色底 + `--text-on-accent` 字。
 */
@Composable
private fun LightsToggle(lightsOn: Boolean, onToggle: () -> Unit, dark: Boolean) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f))
            .border(1.dp, colors.primary.copy(alpha = 0.18f), RoundedCornerShape(percent = 50))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LightsSegment(
            text = "开灯",
            active = lightsOn,
            accent = colors.accent,
            onAccent = colors.onAccent,
            dim = colors.primary.copy(alpha = 0.58f),
            onClick = { if (!lightsOn) onToggle() },
        )
        LightsSegment(
            text = "关灯",
            active = !lightsOn,
            accent = colors.accent,
            onAccent = colors.onAccent,
            dim = colors.primary.copy(alpha = 0.58f),
            onClick = { if (lightsOn) onToggle() },
        )
    }
}

@Composable
private fun LightsSegment(
    text: String,
    active: Boolean,
    accent: Color,
    onAccent: Color,
    dim: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .widthIn(min = LightsSegmentMinWidth)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (active) accent else Color.Transparent)
            .foliaTap(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (active) onAccent else dim,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

// ---- 数值（全部来自 WallToolsButton.css / WallToolsQueueIsland.css） ----
/** `--wall-tools-panel-width: min(296px, calc(100vw - 32px))`。 */
internal val PanelWidth = 296.dp

/** 面板与屏幕边缘的最小留白（`100vw - 32px` 的一半）。 */
private val PanelSideInset = 16.dp

private val PanelPadding = 10.dp
private val RowGap = 2.dp
private val PanelShape = RoundedCornerShape(24.dp)
private val RowShape = RoundedCornerShape(12.dp)
private val QuickCellShape = RoundedCornerShape(12.dp)

internal val PanelFillDark = Color.Black.copy(alpha = 0.40f)
internal val PanelFillLight = Color.White.copy(alpha = 0.62f)

/** `.lattice-tools-action { min-height: 38px }`。 */
private val RowHeight = 38.dp

private val HelpRowHeight = 30.dp

/** `.lattice-tools-lights-toggle span { min-width: 44px }`。 */
private val LightsSegmentMinWidth = 44.dp

private val QuickGap = 4.dp
private val QuickCellHeight = 40.dp

/** 快捷排固定 6 列（`grid-template-columns: repeat(6, minmax(0, 1fr))`）。 */
private const val QuickColumns = 6
