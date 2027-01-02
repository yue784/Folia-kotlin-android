package dev.folia.player.ui.feature.walltools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryWallLook
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSegmentedVariant
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaSliderVariant
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.FoliaToggleSize
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 墙面右下角的工具面板（对应 major `WallToolsButton` + `WallToolsRows`）。
 *
 * 结构与数值照 `components/wall/WallToolsButton.css`：
 *
 * | 元素 | CSS | 这里 |
 * |---|---|---|
 * | 面板宽 | `min(296px, 100vw - 32px)` | [PanelWidth] |
 * | 面板内边距 / 行距 | `10px` / `2px` | 同 |
 * | 面板圆角 | `24px` | 同 |
 * | 面板底 | 暗 `rgb(0 0 0 / 40%)`、日光 `rgb(255 255 255 / 62%)` | 同 |
 * | 快捷格 | 6 列、`40px` 高、`12px` 圆角、`bg-white/6%`、图标 18 | [FoliaIconButton]（`corner = 12`、`iconSize = 18`） |
 * | 条目行 | `min-height 38px`、`gap 11px`、`padding 0 12px`、`13px` | 同 |
 * | 音量行 | `38px`、`gap 8px`、轨道 4/拇指 14/数值 38 | [FoliaSlider]（`Compact`、无右侧值）+ 自带 38 宽数值 |
 * | 小标题 | `10px/700`、`letter-spacing .06em`、上发丝线 | 同 |
 * | 开关 | `30×18`、旋钮 `12`、偏 `12px` | [FoliaToggle]（`Compact`） |
 * | 底部开关 | 两段「开灯 / 关灯」、段宽 44、`10.5px/650` | [FoliaSegmented]（`Pill`） |
 * | 操作提示 | `32×32` 的 ? 按钮 + 可展开的列表（行 30、`12px`） | 同 |
 *
 * 点击行为对齐 major：快捷格与动作行默认在点击后收起面板（[onDismiss]），
 * `keepOpen` 的条目（洗牌、主题、透光、队列）不收起；开关、滑条与「开灯 / 关灯」也不收起。
 * 快捷排按 major 固定顺序 洗牌 / 主题 / 队列 / 去处 / 播放器 / 设置（缺的格子留空，不把剩下的拉宽）；
 * 主题格走 `ThemeViewModel.generateCurrentSongTheme`，正在生成时图标呼吸且不可再点（major `themeBusy`）。
 * 高度受限（横屏 / 小窗口）时面板内部纵向滚动，不顶出视口。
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
    /** 去处格改成「主页」（Lattice 已在队列页上时去首页，major `LatticeFocusButton` destination）。 */
    onGoHome: (() -> Unit)? = null,
    /** 面板里的附加动作行（Lattice 的「墙面形态」；插在叠色之前）。 */
    extraActions: List<WallToolsActionEntry> = emptyList(),
    /** 面板里的附加开关行（Lattice 的「切歌时自动聚焦」；插在叠色之前）。 */
    extraToggles: List<WallToolsToggleEntry> = emptyList(),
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
    /** 快捷格 / 动作行点击后收起面板（major `onDone`）；`keepOpen` 的条目不会调它。 */
    onDismiss: () -> Unit = {},
    /** 「墙面外观 → 透光」这一行是否出现（网格主题没有墙，只有按钮与音量）。 */
    showWallLook: Boolean = true,
    /** 快捷排「主题」格：正在生成当前曲的封面取色主题（major `themeBusy`）。 */
    themeBusy: Boolean = false,
    /** 有正在播放的歌，可生成主题；false 时主题格禁用。 */
    canGenerateTheme: Boolean = false,
    onGenerateTheme: () -> Unit = {},
    /** 面板最大高度（横屏 / 小窗口）：超出时面板内部滚动；null = 不限制。 */
    maxHeight: Dp? = null,
    /** 所在窗口是否已启用系统 blur-behind（独立窗口 Popup）：启用时直接用上游 40%/62% 底色，不再叠兜底。 */
    windowBlur: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val dark = colors.isDark
    // 「操作提示」展开着没有：sonnet 是面板自己的 state，收起面板即复位。
    var helpOpen by remember { mutableStateOf(false) }
    // 面板高度受限时自己滚动（帮助展开、横屏矮窗口都不把面板顶出视口）。
    val scrollState = rememberScrollState()
    val fill = if (dark) {
        FoliaPanelColors.wallFillDark.copy(alpha = FoliaPanelColors.WALL_FILL_ALPHA_DARK)
    } else {
        FoliaPanelColors.wallFillLight.copy(alpha = FoliaPanelColors.WALL_FILL_ALPHA_LIGHT)
    }
    val fallbackFill = when {
        windowBlur -> fill
        dark -> FoliaPanelColors.solidDark
        else -> FoliaPanelColors.solidLight
    }

    FoliaGlassBox(
        backdrop = null,
        blurRadius = FoliaPanelColors.WALL_BLUR_DP.dp,
        fill = fill,
        fallbackFill = fallbackFill,
        shape = PanelShape,
        borderColor = if (dark) FoliaPanelColors.wallEdgeDark else FoliaPanelColors.wallEdgeLight,
        borderWidth = 1.dp,
        shadowElevation = 24.dp,
        shadowColor = if (dark) Color.Black.copy(alpha = 0.42f) else Color(0xFF2A231B).copy(alpha = 0.18f),
        modifier = modifier
            .fillMaxWidth()
            .then(if (maxHeight != null) Modifier.heightIn(max = maxHeight) else Modifier),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(PanelPadding),
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
        QuickRow(
            dark = dark,
            queueOpen = queueOpen,
            canShuffle = canShuffle,
            hasCurrent = hasCurrent,
            themeBusy = themeBusy,
            canGenerateTheme = canGenerateTheme,
            onShuffle = onShuffle,
            onGenerateTheme = onGenerateTheme,
            onToggleQueue = onToggleQueue,
            onOpenQueue = onOpenQueue,
            onGoHome = onGoHome,
            onOpenPlayer = onOpenPlayer,
            onOpenSettings = onOpenSettings,
            onDismiss = onDismiss,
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
                    icon = FoliaIcons.Blinds,
                    label = "透光",
                    value = look.label,
                    keepOpen = true,
                    onClick = onCycleLook,
                    onDismiss = onDismiss,
                )
            }

            // 宿主附加的条目（Lattice 独有的「墙面形态」「切歌时自动聚焦」）。
            extraActions.forEach { entry ->
                ActionRow(
                    icon = entry.icon,
                    label = entry.label,
                    value = entry.value,
                    enabled = entry.enabled,
                    keepOpen = entry.keepOpen,
                    onClick = entry.onClick,
                    onDismiss = onDismiss,
                )
            }
            extraToggles.forEach { entry ->
                ToggleRow(
                    icon = entry.icon,
                    label = entry.label,
                    checked = entry.checked,
                    enabled = entry.enabled,
                    onToggle = entry.onToggle,
                )
            }

            // 叠色开关两边都有（颜色与强度的细调仍在设置页与命令面板）。
            ToggleRow(
                icon = FoliaIcons.Layers3,
                label = "海报聚焦叠色",
                checked = posterTint,
                onToggle = { next -> if (next != posterTint) onTogglePosterTint() },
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
 * 顶部一排纯图标快捷格（major `WallToolsQuickRow`）：**固定 6 列**，缺的格子留空而不是把剩下的拉宽。
 *
 * 固定顺序：shuffle / generate-theme / queue / destination / open-player / open-settings
 * （major `WallToolsButton.tsx` 的 `common.shuffle, common.theme, common.queue, destination, open-player, settings`）。
 * `keepOpen` 的（洗牌、主题、队列）点了不收起面板；去 Lattice / 打开播放页 / 打开设置点了收起（major 的 `onDone`）。
 * 主题格：有当前曲才可点，正在生成时图标呼吸（major `is-busy`）、不可再点，提示里写「正在生成主题…」。
 */
@Composable
private fun QuickRow(
    dark: Boolean,
    queueOpen: Boolean,
    canShuffle: Boolean,
    hasCurrent: Boolean,
    themeBusy: Boolean,
    canGenerateTheme: Boolean,
    onShuffle: () -> Unit,
    onGenerateTheme: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenQueue: (() -> Unit)?,
    onGoHome: (() -> Unit)?,
    onOpenPlayer: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val actions = buildList {
        add(
            QuickAction(
                FoliaIcons.Shuffle,
                "打乱播放队列",
                enabled = canShuffle,
                keepOpen = true,
                onClick = onShuffle,
            ),
        )
        // 主题格（major 第二格 generate-theme）：为当前歌曲生成封面取色主题；
        // 生成中不收起面板，让人看到「生成中」，生成完图标恢复。
        add(
            QuickAction(
                FoliaIcons.AutoAwesome,
                if (themeBusy) "正在为当前歌曲生成主题…" else "为当前歌曲生成主题",
                enabled = canGenerateTheme && !themeBusy,
                keepOpen = true,
                busy = themeBusy,
                onClick = onGenerateTheme,
            ),
        )
        // 队列格：开合上方的队列浮岛（aria-expanded 在 sonnet 里就是一个状态）。
        add(
            QuickAction(
                FoliaIcons.QueueMusic,
                if (queueOpen) "收起播放队列" else "展开播放队列",
                active = queueOpen,
                keepOpen = true,
                onClick = onToggleQueue,
            ),
        )
        // 去处格：去队列拼贴（sonnet `destination`，bravais 是 open-lattice，文案 `libraryBravais.toolsLattice`）；
        // Lattice 里已经在队列页上，去处格换成「主页」（major `LatticeFocusButton` 的 destination）。
        if (onOpenQueue != null) {
            add(QuickAction(FoliaIcons.PanelsTopLeft, "前往 Lattice", onClick = onOpenQueue))
        } else if (onGoHome != null) {
            add(QuickAction(FoliaIcons.Home, "主页", onClick = onGoHome))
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
            QuickCell(action = action, dark = dark, onDismiss = onDismiss)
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
    val keepOpen: Boolean = false,
    /** 进行中（生成主题）：图标呼吸（major `is-busy`）。 */
    val busy: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 快捷格：外层按 6 列等分占位（高 40），内部是 kit 的圆角 12 / 图标 18 图标钮。
 * kit 的图标钮是正方形，所以格子的可视底是 40×40、在列里居中（列中心与 major 的 1fr 格一致，
 * 底板比整列窄约 1.3dp/侧）；高、圆角、图标尺寸与 major 一致。
 */
@Composable
private fun RowScope.QuickCell(
    action: QuickAction,
    dark: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val fill = when {
        action.active -> colors.accent.copy(alpha = 0.18f)
        dark -> Color.White.copy(alpha = 0.06f)
        else -> Color.Black.copy(alpha = 0.05f)
    }
    // 进行中（生成主题）：图标轻轻呼吸（major `lattice-tools-busy` 1.4s ease-in-out，这里 700ms 往返）。
    val busyTransition = rememberInfiniteTransition(label = "wallToolsBusy")
    val busyPulse by busyTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "wallToolsBusyPulse",
    )
    Box(
        modifier = Modifier.weight(1f).height(QuickCellHeight),
        contentAlignment = Alignment.Center,
    ) {
        FoliaIconButton(
            icon = action.icon,
            contentDescription = action.label,
            onClick = {
                action.onClick()
                if (!action.keepOpen) onDismiss()
            },
            modifier = Modifier.graphicsLayer { alpha = if (action.busy) busyPulse else 1f },
            enabled = action.enabled,
            size = QuickCellHeight,
            iconSize = QuickIconSize,
            tint = when {
                action.busy -> colors.accent
                action.active -> colors.accent
                else -> colors.primary
            },
            container = fill,
            corner = QuickCellCorner,
            minTouchTarget = false,
        )
    }
}

/** 音量一行：左侧图标（点一下静音）、kit 紧凑滑条、右侧百分比。 */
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
    // 滑条拖动中的值留在本地，松手才提交（`onValueChangeFinished` 没有值，这里拿最新值）。
    var pending by remember { mutableFloatStateOf(shown) }
    LaunchedEffect(shown) { pending = shown }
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
        FoliaIconButton(
            icon = if (muted || shown <= 0f) FoliaIcons.VolumeOff else FoliaIcons.VolumeUp,
            contentDescription = if (muted) "取消静音" else "静音",
            onClick = onToggleMute,
            size = 30.dp,
            iconSize = 17.dp,
            tint = if (muted) colors.accent else colors.primary,
            corner = 9.dp,
            minTouchTarget = false,
        )
        FoliaSlider(
            value = shown,
            onValueChange = { next ->
                pending = next
                onPreview(next)
            },
            modifier = Modifier.weight(1f),
            valueRange = 0f..1f,
            onValueChangeFinished = { onCommit(pending) },
            showValue = false,
            variant = FoliaSliderVariant.Compact,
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

/**
 * 动作行：图标 + 文案 + 右侧当前值（`.lattice-tools-action` + `.lattice-tools-value`）。
 * 默认点了收起面板（major `onDone`）；`keepOpen`（透光这类循环切换）点了留在面板里。
 */
@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    value: String?,
    enabled: Boolean = true,
    keepOpen: Boolean = false,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .clip(RowShape)
            .then(
                if (enabled) {
                    Modifier.foliaTap(
                        onClick = {
                            onClick()
                            if (!keepOpen) onDismiss()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary.copy(alpha = if (enabled) 1f else 0.35f), modifier = Modifier.size(17.dp))
        Text(
            text = label,
            color = colors.primary.copy(alpha = if (enabled) 1f else 0.35f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (value != null) {
            Spacer(Modifier.weight(1f))
            Text(
                text = value,
                color = colors.primary.copy(alpha = if (enabled) 0.6f else 0.21f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** 开关行：图标 + 文案 + 右侧 kit 的 Compact 开关（30×18）。开关行点了不收起面板。 */
@Composable
private fun ToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .clip(RowShape)
            .foliaTap(enabled = enabled, onClick = { onToggle(!checked) })
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(17.dp))
        Text(text = label, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        FoliaToggle(
            checked = checked,
            onCheckedChange = onToggle,
            enabled = enabled,
            size = FoliaToggleSize.Compact,
            contentDescription = label,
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

/** 宿主附加的动作行（如 Lattice 的「墙面形态」：图标 + 文案 + 右侧当前值）。 */
data class WallToolsActionEntry(
    val icon: ImageVector,
    val label: String,
    val value: String? = null,
    val enabled: Boolean = true,
    val keepOpen: Boolean = false,
    val onClick: () -> Unit,
)

/** 宿主附加的开关行（如 Lattice 的「切歌时自动聚焦」）。 */
data class WallToolsToggleEntry(
    val icon: ImageVector,
    val label: String,
    val checked: Boolean,
    val enabled: Boolean = true,
    val onToggle: (Boolean) -> Unit,
)

/**
 * 面板底部那一块（`.lattice-tools-help-section`）：左边「开灯 / 关灯」两段胶囊（kit 的 Pill 分段），
 * 右边一颗「?」，点开在下面长出一列操作提示（`.lattice-tools-help`）。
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
            // 两段胶囊：选中项自己吃掉点击（kit 的 selectable 已处理），只有切档时才回写偏好。
            FoliaSegmented(
                options = LightsOptions,
                selected = lightsOn,
                onSelect = { onToggleLights() },
                label = { if (it) "开灯" else "关灯" },
                variant = FoliaSegmentedVariant.Pill,
            )
            // `.lattice-tools-help-trigger`：32×32，靠右。
            FoliaIconButton(
                icon = FoliaIcons.Help,
                contentDescription = if (helpOpen) "收起操作提示" else "操作提示",
                onClick = onToggleHelp,
                size = 32.dp,
                iconSize = 17.dp,
                tint = colors.primary.copy(alpha = if (helpOpen) 1f else 0.72f),
                circular = true,
                minTouchTarget = false,
            )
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

// ---- 数值（全部来自 WallToolsButton.css / WallToolsQueueIsland.css） ----
/** `--wall-tools-panel-width: min(296px, calc(100vw - 32px))`。 */
internal val PanelWidth = 296.dp

private val PanelPadding = 10.dp
private val RowGap = 2.dp
private val PanelShape = RoundedCornerShape(24.dp)
private val RowShape = RoundedCornerShape(12.dp)

/** `.lattice-tools-action { min-height: 38px }`。 */
private val RowHeight = 38.dp

private val HelpRowHeight = 30.dp

private val QuickGap = 4.dp
private val QuickCellHeight = 40.dp
private val QuickCellCorner = 12.dp
private val QuickIconSize = 18.dp

/** 快捷排固定 6 列（`grid-template-columns: repeat(6, minmax(0, 1fr))`）。 */
private const val QuickColumns = 6

/** 「开灯 / 关灯」两段：值为是否开灯。 */
private val LightsOptions = listOf(true, false)
