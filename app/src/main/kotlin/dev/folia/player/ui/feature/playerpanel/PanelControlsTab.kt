package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.FoliaTheme as DomainTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.ThemeSource
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.roundToInt

/**
 * 控制页签（对齐 major `panelTab/ControlsTab.tsx`）：只做装配，三组自上而下：
 *
 * 1. 声音：音量行 → 三块快捷格（循环 / 智能过渡 / 音频效果器）；
 * 2. 外观：歌词样式步进行 → 背景步进行 → 播放页透明背景开关；
 * 3. 主题：主题来源分段 + 快速编辑入口 → 主题名 + 亮暗 + 生成歌曲主题。
 *
 * 只装配不持状态：每个控件都是「值 + 回调」。
 */
@Composable
fun PanelControlsTab(
    volume: Float,
    onVolume: (Float) -> Unit,
    muted: Boolean,
    onToggleMute: () -> Unit,
    repeatMode: RepeatMode,
    onToggleLoop: () -> Unit,
    automixEnabled: Boolean,
    onToggleAutomix: (Boolean) -> Unit,
    audioEffectsOn: Boolean,
    onOpenConsole: () -> Unit,
    transparentBackground: Boolean,
    onToggleTransparentBackground: (Boolean) -> Unit,
    lyricStyle: LyricVisualStyle,
    onSelectLyricStyle: (LyricVisualStyle) -> Unit,
    lyricStyleSettings: LyricStyleSettings,
    monetVisuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
    animationIntensity: AnimationIntensity,
    onCycleAnimationIntensity: () -> Unit,
    backgroundPreferences: BackgroundPreferences,
    soraBackgroundTuning: SoraBackgroundTuning,
    onSelectBackgroundMode: (BackgroundMode) -> Unit,
    onOpenLyricStyleSettings: (() -> Unit)? = null,
    onOpenBackgroundSettings: (() -> Unit)? = null,
    themeSource: ThemeSource,
    hasCustomTheme: Boolean,
    onSelectThemeSource: (ThemeSource) -> Unit,
    onOpenThemeEditor: () -> Unit,
    themeName: String,
    isDaylight: Boolean,
    onSelectDaylight: (Boolean) -> Unit,
    onGenerateTheme: () -> Unit,
    isGeneratingTheme: Boolean,
    canGenerateTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    // 只有面板本身足够宽（≥ 600dp，如超宽矮窗）才切左右两列；手机横屏只占右半屏（~410dp），走单列滚动。
    val wide = (LocalPanelLayout.current?.surfaceWidth ?: 0f) >= 600f
    if (wide) {
        // 超宽面板：两列并排 —— 左列声音 + 主题，右列外观。
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ControlsVolumeRow(
                    volume = volume,
                    onVolume = onVolume,
                    muted = muted,
                    onToggleMute = onToggleMute,
                )
                Spacer(Modifier.height(8.dp))
                ControlsSoundTiles(
                    repeatMode = repeatMode,
                    onToggleLoop = onToggleLoop,
                    automixEnabled = automixEnabled,
                    onToggleAutomix = onToggleAutomix,
                    audioEffectsOn = audioEffectsOn,
                    onOpenConsole = onOpenConsole,
                )
                PanelGroupLine()
                ThemeSourceRow(
                    themeSource = themeSource,
                    hasCustomTheme = hasCustomTheme,
                    onSelectThemeSource = onSelectThemeSource,
                    onOpenThemeEditor = onOpenThemeEditor,
                    isDaylight = isDaylight,
                )
                Spacer(Modifier.height(2.dp))
                ThemeNameRow(
                    themeName = themeName,
                    isDaylight = isDaylight,
                    onSelectDaylight = onSelectDaylight,
                    onGenerateTheme = onGenerateTheme,
                    isGeneratingTheme = isGeneratingTheme,
                    canGenerateTheme = canGenerateTheme,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                ControlsAppearance(
                    lyricStyle = lyricStyle,
                    onSelectLyricStyle = onSelectLyricStyle,
                    lyricStyleSettings = lyricStyleSettings,
                    monetVisuals = monetVisuals,
                    onSetting = onSetting,
                    animationIntensity = animationIntensity,
                    onCycleAnimationIntensity = onCycleAnimationIntensity,
                    backgroundPreferences = backgroundPreferences,
                    soraBackgroundTuning = soraBackgroundTuning,
                    onSelectBackgroundMode = onSelectBackgroundMode,
                    onOpenLyricStyleSettings = onOpenLyricStyleSettings,
                    onOpenBackgroundSettings = onOpenBackgroundSettings,
                    transparentBackground = transparentBackground,
                    onToggleTransparentBackground = onToggleTransparentBackground,
                )
            }
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            ControlsVolumeRow(
                volume = volume,
                onVolume = onVolume,
                muted = muted,
                onToggleMute = onToggleMute,
            )
            Spacer(Modifier.height(8.dp))
            ControlsSoundTiles(
                repeatMode = repeatMode,
                onToggleLoop = onToggleLoop,
                automixEnabled = automixEnabled,
                onToggleAutomix = onToggleAutomix,
                audioEffectsOn = audioEffectsOn,
                onOpenConsole = onOpenConsole,
            )
            PanelGroupLine()
            ControlsAppearance(
                lyricStyle = lyricStyle,
                onSelectLyricStyle = onSelectLyricStyle,
                lyricStyleSettings = lyricStyleSettings,
                monetVisuals = monetVisuals,
                onSetting = onSetting,
                animationIntensity = animationIntensity,
                onCycleAnimationIntensity = onCycleAnimationIntensity,
                backgroundPreferences = backgroundPreferences,
                soraBackgroundTuning = soraBackgroundTuning,
                onSelectBackgroundMode = onSelectBackgroundMode,
                onOpenLyricStyleSettings = onOpenLyricStyleSettings,
                onOpenBackgroundSettings = onOpenBackgroundSettings,
                transparentBackground = transparentBackground,
                onToggleTransparentBackground = onToggleTransparentBackground,
            )
            PanelGroupLine()
            ThemeSourceRow(
                themeSource = themeSource,
                hasCustomTheme = hasCustomTheme,
                onSelectThemeSource = onSelectThemeSource,
                onOpenThemeEditor = onOpenThemeEditor,
                isDaylight = isDaylight,
            )
            Spacer(Modifier.height(2.dp))
            ThemeNameRow(
                themeName = themeName,
                isDaylight = isDaylight,
                onSelectDaylight = onSelectDaylight,
                onGenerateTheme = onGenerateTheme,
                isGeneratingTheme = isGeneratingTheme,
                canGenerateTheme = canGenerateTheme,
            )
        }
    }
}

/** 音量行（major `VolumeRow`）：静音钮 + 滑条 + 等宽百分比。 */
@Composable
private fun ControlsVolumeRow(
    volume: Float,
    onVolume: (Float) -> Unit,
    muted: Boolean,
    onToggleMute: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelIconButton(
            icon = when {
                muted || volume <= 0f -> FoliaIcons.VolumeOff
                volume < 0.5f -> FoliaIcons.VolumeLow
                else -> FoliaIcons.VolumeUp
            },
            contentDescription = if (muted) "取消静音" else "静音",
            onClick = onToggleMute,
            size = PanelSize.m,
            iconSize = 17.dp,
        )
        FoliaSlider(
            value = volume,
            onValueChange = onVolume,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${(volume * 100).roundToInt()}%",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.width(38.dp),
        )
    }
}

/** 三块快捷格（major `SoundTiles`：mt-2、三列、列间距 2）。 */
@Composable
private fun ControlsSoundTiles(
    repeatMode: RepeatMode,
    onToggleLoop: () -> Unit,
    automixEnabled: Boolean,
    onToggleAutomix: (Boolean) -> Unit,
    audioEffectsOn: Boolean,
    onOpenConsole: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelQuickTile(
            icon = when (repeatMode) {
                RepeatMode.OFF -> FoliaIcons.RepeatOff
                RepeatMode.ALL -> FoliaIcons.Repeat
                RepeatMode.ONE -> FoliaIcons.RepeatOne
            },
            label = when (repeatMode) {
                RepeatMode.OFF -> "关闭循环"
                RepeatMode.ALL -> "列表循环"
                RepeatMode.ONE -> "单曲循环"
            },
            lit = repeatMode != RepeatMode.OFF,
            onClick = onToggleLoop,
            modifier = Modifier.weight(1f),
        )
        PanelQuickTile(
            icon = FoliaIcons.Blend,
            label = "智能过渡",
            lit = automixEnabled,
            onClick = { onToggleAutomix(!automixEnabled) },
            modifier = Modifier.weight(1f),
        )
        PanelQuickTile(
            icon = FoliaIcons.Tune,
            label = "音频效果器",
            lit = audioEffectsOn,
            open = true,
            onClick = onOpenConsole,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 外观组（major `AppearanceSection`）：歌词样式 / 背景类型两行步进 + 透明背景开关。 */
@Composable
private fun ControlsAppearance(
    lyricStyle: LyricVisualStyle,
    onSelectLyricStyle: (LyricVisualStyle) -> Unit,
    lyricStyleSettings: LyricStyleSettings,
    monetVisuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
    animationIntensity: AnimationIntensity,
    onCycleAnimationIntensity: () -> Unit,
    backgroundPreferences: BackgroundPreferences,
    soraBackgroundTuning: SoraBackgroundTuning,
    onSelectBackgroundMode: (BackgroundMode) -> Unit,
    onOpenLyricStyleSettings: (() -> Unit)?,
    onOpenBackgroundSettings: (() -> Unit)?,
    transparentBackground: Boolean,
    onToggleTransparentBackground: (Boolean) -> Unit,
) {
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
    BackgroundModeStepper(
        preferences = backgroundPreferences,
        visuals = monetVisuals,
        soraTuning = soraBackgroundTuning,
        onSelect = onSelectBackgroundMode,
        onSetting = onSetting,
        onOpenMore = onOpenBackgroundSettings,
    )
    PanelToggleRow(
        label = "播放页透明背景",
        checked = transparentBackground,
        onCheckedChange = onToggleTransparentBackground,
    )
}

/** 主题来源三档（默认 / 歌曲 / 自定义），对应 major 的 default / ai / custom。 */
private val THEME_SOURCES = listOf(ThemeSource.DEFAULT, ThemeSource.SONG, ThemeSource.CUSTOM)

private val ThemeSource.label: String
    get() = when (this) {
        ThemeSource.DEFAULT -> "默认"
        ThemeSource.SONG -> "歌曲"
        ThemeSource.CUSTOM -> "自定义"
    }

@Composable
private fun ThemeSourceRow(
    themeSource: ThemeSource,
    hasCustomTheme: Boolean,
    onSelectThemeSource: (ThemeSource) -> Unit,
    onOpenThemeEditor: () -> Unit,
    isDaylight: Boolean,
) {
    val colors = FoliaTheme.colors
    val defaultBg = (if (isDaylight) DomainTheme.DAYLIGHT else DomainTheme.MIDNIGHT).background
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FoliaSegmented(
            options = THEME_SOURCES,
            selected = themeSource,
            onSelect = onSelectThemeSource,
            label = { it.label },
            optionEnabled = { source ->
                when (source) {
                    ThemeSource.DEFAULT, ThemeSource.SONG -> true
                    // 自定义主题不存在时保留格子但置灰（major：整格消失会让这一行宽度跳变）。
                    ThemeSource.CUSTOM -> hasCustomTheme
                }
            },
            leading = { source ->
                PanelSourceDot(
                    color = when (source) {
                        ThemeSource.DEFAULT -> Color(defaultBg)
                        ThemeSource.SONG -> colors.accent
                        ThemeSource.CUSTOM -> if (hasCustomTheme) colors.accent else null
                    },
                )
            },
            modifier = Modifier.weight(1f),
        )
        val editable = themeSource != ThemeSource.DEFAULT
        PanelIconButton(
            icon = FoliaIcons.Palette,
            contentDescription = when (themeSource) {
                ThemeSource.CUSTOM -> "快速编辑自定义主题"
                ThemeSource.SONG -> "快速编辑歌曲主题"
                ThemeSource.DEFAULT -> "默认主题不可编辑"
            },
            onClick = onOpenThemeEditor,
            enabled = editable,
            filled = true,
            size = PanelSize.m,
            iconSize = 15.dp,
            tint = if (editable) colors.primary else colors.textSecondary,
        )
    }
}

@Composable
private fun ThemeNameRow(
    themeName: String,
    isDaylight: Boolean,
    onSelectDaylight: (Boolean) -> Unit,
    onGenerateTheme: () -> Unit,
    isGeneratingTheme: Boolean,
    canGenerateTheme: Boolean,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = themeName,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FoliaSegmented(
                options = listOf(true, false),
                selected = isDaylight,
                onSelect = { daylight -> if (daylight != isDaylight) onSelectDaylight(daylight) },
                label = { daylight -> if (daylight) "浅色" else "深色" },
                leading = { daylight ->
                    Icon(
                        imageVector = if (daylight) FoliaIcons.WbSunny else FoliaIcons.Nightlight,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                },
                iconOnly = true,
                fill = false,
            )
            FoliaButton(
                onClick = onGenerateTheme,
                text = if (isGeneratingTheme) "正在生成主题…" else "生成歌曲主题",
                icon = FoliaIcons.Sparkle,
                variant = FoliaButtonVariant.Fill,
                enabled = canGenerateTheme && !isGeneratingTheme,
            )
        }
    }
}
