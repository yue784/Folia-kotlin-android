package dev.folia.player.ui.feature.playerpanel

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.account.RowStatus
import dev.folia.domain.account.rowStatus
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.Track
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.player.ui.player.controlSlotIcon
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign

/** 封面页签：大封面 + 歌曲信息 + 主题来源（契约 17 号 §2 cover）。 */
@Composable
fun PanelCoverTab(
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FoliaCover(
            key = track?.albumId,
            load = { if (track != null) loadCover(track.albumId, 480) else null },
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(FoliaRadius.xl)),
            contentDescription = track?.title,
            placeholder = sampleCoverFor(track?.albumId),
        )
        Spacer(Modifier.height(FoliaSpacing.md))
        Text(
            text = track?.title ?: "未在播放",
            color = colors.primary,
            fontSize = FoliaType.title,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = track?.displaySubtitle ?: "从曲库选择一首开始播放",
            color = colors.textSecondary,
            fontSize = FoliaType.hint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelMetaRow("主题来源", "跟随当前主题")
        PanelMetaRow("专辑", track?.album ?: "—")
    }
}

@Composable
private fun PanelMetaRow(label: String, value: String) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = colors.textTertiary, fontSize = FoliaType.tag)
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 控制页签（契约 06 §9.6，装配对齐 sonnet `ControlsTab.tsx`）：
 *
 * 三组自上而下：
 * 1. 声音：音量行（喇叭随音量变）→ 三块快捷格（循环 / 智能过渡 / 音频效果器）→ 睡眠定时；
 * 2. 外观：歌词样式步进行（‹ 字形 样式⌄ 动画强度 › + 样式快捷参数）、背景步进行
 *   （‹ 整体 / 半屏 › + 漂移 / 模糊 / 斜纹快捷参数）、播放页透明背景开关、HUD 投影；
 * 3. 主题：主题来源分段 + 快速编辑入口、主题名 + 亮暗切换。
 *
 * 两个步进行点开是三级图片选择层（三列小图 + 更多设置）；「更多设置」打开 [LyricSettingsSheet]
 * 的对应页签（歌词样式 / 背景），那里是二级页签 + 三级分组卡片的完整设置界面。
 * 只装配不持状态：每个控件都是「值 + 回调」，写设置与真实生效由调用方负责。
 */
@Composable
fun PanelControlsTab(
    volume: Float,
    onVolume: (Float) -> Unit,
    /** 静音（音量行左侧的喇叭键）：true 时音量为 0，原值由调用方记住。 */
    muted: Boolean = false,
    onToggleMute: () -> Unit = {},
    repeatMode: RepeatMode,
    onRepeatMode: (RepeatMode) -> Unit,
    onOpenConsole: () -> Unit,
    /** 睡眠定时：null = 未开启；值 = 到点时间戳。 */
    sleepDeadline: Long? = null,
    onStartSleep: (Int) -> Unit = {},
    onCancelSleep: () -> Unit = {},
    /** 主题来源：默认 / 歌曲 / 自定义，缺少对应主题时置灰占位。 */
    themeSource: ThemeSource = ThemeSource.DEFAULT,
    hasCustomTheme: Boolean = false,
    onSelectThemeSource: (ThemeSource) -> Unit = {},
    /** 快速编辑当前主题（主题快速编辑 Sheet，对齐 sonnet `ThemeQuickEditor`）。 */
    onOpenThemeEditor: () -> Unit = {},
    /** 主题名与亮暗。 */
    themeName: String = "",
    isDaylight: Boolean = false,
    onSelectDaylight: (Boolean) -> Unit = {},
    /** HUD 投影：active 含倒计时中，remaining > 0 显示还剩几秒。 */
    hudActive: Boolean = false,
    hudRemaining: Int = 0,
    onToggleHud: (Boolean) -> Unit = {},
    /** 播放页透明背景（sonnet `AppearanceSection` 末行）。 */
    transparentBackground: Boolean = false,
    onToggleTransparentBackground: (Boolean) -> Unit = {},
    /** 外观组：歌词样式步进行（样式 / 参数快照 / 动画强度 / 写设置回调）。 */
    lyricStyle: LyricVisualStyle = LyricVisualStyle.MONET,
    onSelectLyricStyle: (LyricVisualStyle) -> Unit = {},
    lyricStyleSettings: LyricStyleSettings = LyricStyleSettings(),
    monetVisuals: MonetVisuals = MonetVisuals(),
    onSetting: (String, String) -> Unit = { _, _ -> },
    animationIntensity: AnimationIntensity = AnimationIntensity.NORMAL,
    onCycleAnimationIntensity: () -> Unit = {},
    onSelectBackgroundLayout: (MonetBackgroundLayout) -> Unit = {},
    /** 歌词样式步进行选择层的「更多设置」：进歌词与外观设置弹层的「歌词样式」页签；null = 不显示入口。 */
    onOpenLyricStyleSettings: (() -> Unit)? = null,
    /** 背景步进行选择层的「更多设置」：进歌词与外观设置弹层的「背景」页签；null = 不显示入口。 */
    onOpenBackgroundSettings: (() -> Unit)? = null,
    /** 智能过渡（sonnet `SoundTiles` 第二格，`automix_enabled`）：开 / 关。 */
    automixEnabled: Boolean = false,
    onToggleAutomix: (Boolean) -> Unit = {},
    /** 音频效果链是否开启（快捷格亮起，对应 sonnet `isEqualizerOn`）。 */
    audioEffectsOn: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        // ---- 声音组：音量行 → 三块快捷格（循环 / 智能过渡 / 音频效果器）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(FoliaSize.panelRow),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            FoliaIconButton(
                icon = when {
                    muted || volume <= 0f -> FoliaIcons.VolumeOff
                    volume < 0.5f -> FoliaIcons.VolumeLow
                    else -> FoliaIcons.VolumeUp
                },
                contentDescription = if (muted) "取消静音" else "静音",
                onClick = onToggleMute,
                size = FoliaSize.iconButton,
                iconSize = FoliaSize.panelNavIcon,
                tint = colors.textSecondary,
            )
            FoliaSlider(
                value = volume,
                onValueChange = onVolume,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${(volume * 100).roundToInt()}%",
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(FoliaSize.volumePercent),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            QuickTile(
                icon = controlSlotIcon(PlayerControlSlotAction.LOOP, repeatMode, liked = false),
                label = when (repeatMode) {
                    RepeatMode.OFF -> "循环关闭"
                    RepeatMode.ALL -> "列表循环"
                    RepeatMode.ONE -> "单曲循环"
                },
                lit = repeatMode != RepeatMode.OFF,
                onClick = {
                    onRepeatMode(
                        when (repeatMode) {
                            RepeatMode.OFF -> RepeatMode.ALL
                            RepeatMode.ALL -> RepeatMode.ONE
                            RepeatMode.ONE -> RepeatMode.OFF
                        },
                    )
                },
                modifier = Modifier.weight(1f),
            )
            QuickTile(
                icon = FoliaIcons.Blend,
                label = "智能过渡",
                lit = automixEnabled,
                onClick = { onToggleAutomix(!automixEnabled) },
                modifier = Modifier.weight(1f),
            )
            QuickTile(
                icon = FoliaIcons.Tune,
                label = "音频效果器",
                lit = audioEffectsOn,
                showChevron = true,
                onClick = onOpenConsole,
                modifier = Modifier.weight(1f),
            )
        }

        // ---- 睡眠定时（本端真实能力，保留在声音组末行）----
        Spacer(Modifier.height(FoliaSpacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(FoliaSize.panelRow),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = FoliaIcons.Timer,
                contentDescription = null,
                tint = if (sleepDeadline != null) colors.accent else colors.textTertiary,
                modifier = Modifier.size(FoliaSize.panelNavIcon),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Text(
                text = if (sleepDeadline == null) "睡眠定时" else "到点自动暂停",
                color = if (sleepDeadline == null) colors.primary else colors.accent,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            listOf(15, 30, 60).forEach { minutes ->
                FoliaTextButton(
                    text = "$minutes 分",
                    onClick = { onStartSleep(minutes) },
                    color = colors.textSecondary,
                )
            }
            if (sleepDeadline != null) {
                FoliaTextButton(text = "关闭", onClick = onCancelSleep, color = colors.textSecondary)
            }
        }

        PanelGroupLine()

        // ---- 外观组：歌词样式步进行 / 背景步进行 / 透明背景 / HUD 投影（对齐 sonnet AppearanceSection）----
        LyricStyleStepper(
            style = lyricStyle,
            styleSettings = lyricStyleSettings,
            visuals = monetVisuals,
            animationIntensity = animationIntensity,
            onSelect = onSelectLyricStyle,
            onSetting = onSetting,
            onCycleAnimationIntensity = onCycleAnimationIntensity,
            onOpenMore = onOpenLyricStyleSettings,
        )
        BackgroundLayoutStepper(
            layout = monetVisuals.backgroundLayout,
            visuals = monetVisuals,
            onSelect = onSelectBackgroundLayout,
            onSetting = onSetting,
            onOpenMore = onOpenBackgroundSettings,
        )
        PanelSwitchRow(
            label = "播放页背景透明",
            checked = transparentBackground,
            onCheckedChange = onToggleTransparentBackground,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = FoliaIcons.BrightnessHigh,
                contentDescription = null,
                tint = if (hudActive) colors.accent else colors.textTertiary,
                modifier = Modifier.size(FoliaSize.panelNavIcon),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text("HUD 投影", color = colors.primary, fontSize = FoliaType.row)
                Text(
                    text = if (hudRemaining > 0) "${hudRemaining} 秒后生效" else "横屏 · 最亮 · 镜像",
                    color = if (hudRemaining > 0) colors.accent else colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
            if (hudRemaining > 0) {
                FoliaTextButton(
                    text = "取消",
                    onClick = { onToggleHud(false) },
                    color = colors.textSecondary,
                )
            }
            FoliaToggle(checked = hudActive, onCheckedChange = onToggleHud)
        }

        PanelGroupLine()

        // ---- 主题组：主题来源 + 主题名与亮暗（对齐 sonnet ThemeSourceRow / ThemeNameRow）----
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoliaSegmented(
                options = THEME_SOURCES,
                selected = themeSource,
                onSelect = onSelectThemeSource,
                label = { source -> source.label },
                // 自定义主题不存在时保留格子但置灰（sonnet：整格消失会让这一行宽度跳变）。
                optionEnabled = { source ->
                    when (source) {
                        ThemeSource.DEFAULT -> true
                        ThemeSource.CUSTOM -> hasCustomTheme
                        ThemeSource.SONG -> false
                    }
                },
                leading = { source ->
                    SourceDot(
                        color = when (source) {
                            ThemeSource.DEFAULT -> colors.background
                            ThemeSource.CUSTOM -> if (hasCustomTheme) colors.accent else null
                            ThemeSource.SONG -> null
                        },
                    )
                },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            FoliaIconButton(
                icon = FoliaIcons.Palette,
                contentDescription = "快速编辑当前主题",
                onClick = onOpenThemeEditor,
                container = colors.fill,
            )
        }
        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth().height(FoliaSize.panelRow),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = themeName,
                color = colors.textSecondary,
                fontSize = FoliaType.row,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            FoliaSegmented(
                options = listOf(true, false),
                selected = isDaylight,
                onSelect = onSelectDaylight,
                label = { daylight -> if (daylight) "日光" else "夜光" },
                leading = { daylight ->
                    Icon(
                        imageVector = if (daylight) FoliaIcons.WbSunny else FoliaIcons.Nightlight,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(FoliaSize.panelTabIcon),
                    )
                },
                iconOnly = true,
                fill = false,
            )
        }
    }
}

/** 主题来源三档（默认 / 歌曲 / 自定义）。 */
private val THEME_SOURCES = listOf(ThemeSource.DEFAULT, ThemeSource.SONG, ThemeSource.CUSTOM)

private val ThemeSource.label: String
    get() = when (this) {
        ThemeSource.DEFAULT -> "默认"
        ThemeSource.SONG -> "歌曲"
        ThemeSource.CUSTOM -> "自定义"
    }

/**
 * 来源色点（sonnet `SourceDot`）：有色 = 实心点 + 一圈内描边；无 = 空心圈。
 * 直径 8dp，与 sonnet `h-2 w-2` 同尺寸；用 Box 布局表达，不用 Canvas 手绘。
 */
@Composable
private fun SourceDot(color: Color?) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .size(FoliaSpacing.sm)
            .clip(CircleShape)
            .background(color ?: Color.Transparent)
            .border(
                width = if (color != null) FoliaSize.panelLine else FoliaSize.panelLine,
                color = if (color != null) colors.outline else colors.textTertiary,
                shape = CircleShape,
            ),
    )
}

/** 面板内分组分隔线（sonnet `GroupLine`：左右缩进 4、上下 8、1px 发丝线）。 */
@Composable
private fun PanelGroupLine() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = FoliaSize.panelGroupLineInset,
                vertical = FoliaSize.panelGroupLineGap,
            )
            .height(FoliaSize.panelLine)
            .background(FoliaTheme.colors.line),
    )
}

/** 控制页签的三块快捷格（sonnet `QuickTile`）：图标在上、名字在下；开着的格亮起。 */
@Composable
private fun QuickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    lit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChevron: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.lg)
    Column(
        modifier = modifier
            .heightIn(min = FoliaSize.quickTileMinHeight)
            .clip(shape)
            .background(if (lit) colors.raise else colors.fill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaSize.panelTabPaddingH, vertical = FoliaSpacing.sm),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (lit) colors.accent else colors.textTertiary,
                modifier = Modifier.size(FoliaSize.quickTileIcon),
            )
            if (showChevron) {
                Icon(
                    imageVector = FoliaIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary.copy(alpha = 0.7f),
                    modifier = Modifier.size(FoliaSize.quickTileChevron),
                )
            }
        }
        Spacer(Modifier.height(FoliaSpacing.xs))
        Text(
            text = label,
            color = if (lit) colors.primary else colors.textSecondary,
            fontSize = FoliaType.hint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 面板内开关行。 */
@Composable
private fun PanelSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(FoliaSize.panelRow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            modifier = Modifier.weight(1f),
        )
        FoliaToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 播放列表页签：行高 40dp，操作常显（契约 17 号 §2 / D8，不做假 hover）。 */
@Composable
fun PanelQueueTab(
    queue: List<Track>,
    currentIndex: Int,
    loadCover: suspend (Long, Int) -> Bitmap?,
    /** 写过便签的曲目 id：行尾点一枚小标记，提醒"这首有草稿"。 */
    noteIds: Set<String> = emptySet(),
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onMoveToEnd: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onShuffle: () -> Unit,
    onClear: () -> Unit,
    onOpenWall: () -> Unit = {},
    onOpenScratchpad: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelSectionLabel("${queue.size} 首")
            Spacer(Modifier.weight(1f))
            FoliaIconButton(
                icon = FoliaIcons.Shuffle,
                contentDescription = "打乱队列",
                onClick = onShuffle,
                enabled = queue.size > 2,
                size = FoliaSizeSmall,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
            FoliaIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "清空队列",
                onClick = onClear,
                enabled = queue.isNotEmpty(),
                size = FoliaSizeSmall,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
        }

        if (queue.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "队列为空", color = colors.textTertiary, fontSize = FoliaType.hint)
            }
            return@Column
        }

        // 队列的两个出口（sonnet queue 页签的 Lattice / 速记簿入口）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
            FoliaTextButton(
                text = "队列拼贴",
                onClick = onOpenWall,
                color = colors.textSecondary,
                container = colors.fill,
                horizontalPadding = 10.dp,
                verticalPadding = 5.dp,
            )
            FoliaTextButton(
                text = "速记簿",
                onClick = onOpenScratchpad,
                color = colors.textSecondary,
                container = colors.fill,
                horizontalPadding = 10.dp,
                verticalPadding = 5.dp,
            )
        }

        queue.forEachIndexed { index, track ->
            PanelQueueRow(
                track = track,
                isCurrent = index == currentIndex,
                hasNote = track.id in noteIds,
                loadCover = loadCover,
                onPlay = { onPlayAt(index) },
                onMoveToNext = { onMoveToNext(index) },
                onMoveToEnd = { onMoveToEnd(index) },
                onRemove = { onRemoveAt(index) },
            )
        }
    }
}

@Composable
private fun PanelQueueRow(
    track: Track,
    isCurrent: Boolean,
    hasNote: Boolean,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: () -> Unit,
    onMoveToNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(FoliaSize.queueRow)
            .clip(RoundedCornerShape(FoliaRadius.sm))
            .background(if (isCurrent) colors.fill else Color.Transparent)
            .foliaTap(onClick = onPlay)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = track.albumId,
            load = { loadCover(track.albumId, 36) },
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(FoliaRadius.sm)),
            contentDescription = track.title,
            placeholder = sampleCoverFor(track.albumId),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isCurrent) colors.accent else colors.primary,
                fontSize = FoliaType.queueTitle,
                lineHeight = FoliaType.queueTitleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.displaySubtitle,
                color = colors.textSecondary,
                fontSize = FoliaType.queueSubtitle,
                lineHeight = FoliaType.queueSubtitleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasNote) {
            Icon(
                imageVector = FoliaIcons.EditNote,
                contentDescription = "有便签",
                tint = colors.accent.copy(alpha = 0.66f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(2.dp))
        }
        FoliaIconButton(
            icon = FoliaIcons.SkipNext,
            contentDescription = "下一首播放",
            onClick = onMoveToNext,
            size = FoliaSizeSmall,
            iconSize = 14.dp,
            tint = colors.textSecondary,
        )
        FoliaIconButton(
            icon = FoliaIcons.ArrowDownward,
            contentDescription = "移到队尾",
            onClick = onMoveToEnd,
            size = FoliaSizeSmall,
            iconSize = 14.dp,
            tint = colors.textSecondary,
        )
        FoliaIconButton(
            icon = FoliaIcons.Close,
            contentDescription = "移除",
            onClick = onRemove,
            size = FoliaSizeSmall,
            iconSize = 14.dp,
            tint = colors.textSecondary,
        )
    }
}

/**
 * 账户页签（对应 sonnet `panelTab/AccountTab.tsx`）。
 *
 * 这一页以前被偷换成了"音质 + 播放链读数"（契约 07 §4.1 的 L5）。现在按原版分成三段：
 *   1. 账号：谁登录着 / 没人登录 / 登录失效——带登录或登出入口；
 *   2. 默认音质：五档一行（视频平台是画质，但这一版只有音乐平台，恒为音质）；
 *   3. 播放链：原来那四行读数**保留**（不砍已有信息），只是退到第三段。
 */
@Composable
fun PanelAccountTab(
    snapshot: PlaybackSnapshot,
    modifier: Modifier = Modifier,
    accountViewModel: dev.folia.player.ui.account.AccountViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val accountState by accountViewModel.state.collectAsStateWithLifecycle()
    val active = accountState.rows.firstOrNull { it.providerId == accountState.activeProviderId }
    val status = active?.let { rowStatus(it) }
    val signedIn = status == RowStatus.SIGNED_IN
    val ranOut = status == RowStatus.RAN_OUT

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.fill),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (active?.user?.nickname ?: active?.displayName.orEmpty()).take(1).uppercase(),
                    color = colors.primary,
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(FoliaSpacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = when {
                        signedIn -> active.user?.nickname ?: active.displayName.orEmpty()
                        ranOut -> "登录已过期"
                        else -> "未登录"
                    },
                    color = colors.primary,
                    fontSize = FoliaType.row,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        signedIn -> "${active.displayName.orEmpty()} · 已登录"
                        ranOut -> "${active.displayName.orEmpty()} · 需要重新登录"
                        else -> "登录后可以搜到在线曲库"
                    },
                    color = if (ranOut) colors.warn else colors.textTertiary,
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (signedIn) {
                FoliaIconButton(
                    icon = FoliaIcons.ExitToApp,
                    contentDescription = "登出",
                    onClick = { accountViewModel.signOut() },
                    size = FoliaSizeSmall,
                    iconSize = 15.dp,
                    tint = colors.textSecondary,
                )
            } else {
                FoliaTextButton(
                    text = if (ranOut) "重新登录" else "登录",
                    onClick = { accountViewModel.openLogin(accountState.activeProviderId) },
                    color = colors.onAccent,
                    container = colors.accent,
                    horizontalPadding = 12.dp,
                    verticalPadding = 6.dp,
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.md))
        Text(text = "默认音质", color = colors.textTertiary, fontSize = FoliaType.tag)
        Spacer(Modifier.height(6.dp))
        FoliaSegmented(
            options = dev.folia.player.ui.account.AudioQuality.VALUES,
            selected = accountState.quality,
            onSelect = { accountViewModel.setQuality(it) },
            label = { value ->
                dev.folia.player.ui.account.AudioQuality.LEVELS.firstOrNull { it.first == value }?.second ?: value
            },
        )
        if (signedIn) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            FoliaTextButton(
                text = "重新检查登录",
                onClick = { accountViewModel.recheckAccount() },
                color = colors.textSecondary,
                container = colors.fill,
                horizontalPadding = 12.dp,
                verticalPadding = 7.dp,
            )
        }

        Spacer(Modifier.height(FoliaSpacing.md))
        Text(text = "播放链", color = colors.textTertiary, fontSize = FoliaType.tag)
        PanelMetaRow("音源", "本地曲库")
        PanelMetaRow("输出路由", snapshot.outputRoute.name)
        PanelMetaRow("采样延迟", "${snapshot.latencyMs} ms")
        PanelMetaRow("欠载次数", snapshot.xruns.toString())
    }
}

/**
 * 文件夹页签（契约 06 §2.1 `local`）：本地曲库信息 + 当前曲目的来源。
 *
 * sonnet 没有独立的「来源」页签——来源行属于 local / navi / onlineLyrics 三个分支各自的内容骨架
 * （`sidePanel.surface.tsx:462-509` 的 `SourceRows`）。所以这里把原来单列的 SOURCE 页签并进本地页签。
 */
@Composable
fun PanelLocalTab(
    track: Track?,
    trackCount: Int,
    scanning: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        if (track != null) {
            val added = remember(track.dateAddedSeconds) {
                if (track.dateAddedSeconds <= 0) {
                    "未知"
                } else {
                    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(track.dateAddedSeconds * 1000))
                }
            }
            PanelSectionLabel("当前曲目来源")
            PanelMetaRow("音源", "本地媒体库")
            PanelMetaRow("位置", track.folderPath.ifBlank { "—" })
            PanelMetaRow("艺术家", track.artist.ifBlank { "—" })
            PanelMetaRow("时长", formatClock(track.durationMs))
            PanelMetaRow("加入", added)
            Spacer(Modifier.height(FoliaSpacing.sm))
        }
        PanelMetaRow("本地曲目", "$trackCount 首")
        PanelMetaRow("扫描状态", if (scanning) "扫描中…" else "已就绪")
        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoliaIconButton(
                icon = FoliaIcons.Refresh,
                contentDescription = "重新扫描",
                onClick = onRefresh,
                size = FoliaSizeSmall,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            Text(text = "重新扫描曲库", color = colors.textSecondary, fontSize = FoliaType.tag)
        }
    }
}

/**
 * 在线页签（契约 06 §2.1 `navi`）：Navidrome 已登录时出现。
 *
 * 内容与 sonnet 的 `SourceRows` 同构：来源名 / 服务器 / 账号 / 状态，加一颗「搜索在线曲库」。
 * 没登录时这一页根本不会出现在页签栏里（[PanelTab.visible] 决定），所以这里不做"未登录"分支。
 */
@Composable
fun PanelNaviTab(
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
    accountViewModel: AccountViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val state by accountViewModel.state.collectAsStateWithLifecycle()
    val navidrome = state.navidrome
    val config = navidrome.config
    Column(modifier = modifier.fillMaxWidth()) {
        PanelSectionLabel("在线来源")
        PanelMetaRow("平台", "Navidrome")
        PanelMetaRow("服务器", config?.serverUrl?.trimEnd('/')?.ifBlank { "—" } ?: "—")
        PanelMetaRow("账号", config?.username?.ifBlank { "—" } ?: "—")
        PanelMetaRow(
            "状态",
            when {
                navidrome.authExpired -> "登录已过期"
                navidrome.signedIn -> "已登录"
                else -> "未配置"
            },
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        FoliaTextButton(
            text = "搜索在线曲库",
            onClick = onSearchOnline,
            color = colors.onAccent,
            container = colors.accent,
            horizontalPadding = 12.dp,
            verticalPadding = 6.dp,
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        Text(
            text = "在线来源只提供搜索与播放（契约 07）：不列专辑 / 歌手 / 歌单，服务器没声明这些能力。",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
        )
    }
}

private val FoliaSizeSmall = 28.dp
