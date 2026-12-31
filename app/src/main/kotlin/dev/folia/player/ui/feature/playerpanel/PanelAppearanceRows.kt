package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.cappella.CappellaAvatarSource
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.BackgroundKeys
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.FumeCameraTrackingMode
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetBackgroundSource
import dev.folia.domain.model.MonetChromeVisibility
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PendoloGearDecor
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.TiltColorScheme
import dev.folia.domain.lyrics.tempera.TemperaColorMode
import dev.folia.domain.lyrics.tune.TuneCharacter
import dev.folia.domain.lyrics.tune.TuneSceneChoice
import dev.folia.domain.lyrics.tune.TuneShownScene
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaQuickChip
import dev.folia.player.ui.kit.FoliaQuickToggle
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 控制页外观区的两行（对应上游 `AppearanceSection.tsx` 的两个 `ModeStepperRow`）：
 *
 * 1. **歌词样式**：‹ 字形 样式名⌄ 动画强度 › + 当前样式注册的快捷参数（`renderQuickControls`）；
 * 2. **背景**：‹ 字形 背景名⌄ › + 当前背景注册的快捷参数。
 *
 * 点行中展开三列图片选择器（[QuickEffectPickerCard]），底部「更多设置」打开 [LyricSettingsSheet] 的对应页签。
 * 快捷参数逐项对齐上游各样式 / 背景 `entry.tsx` 的 `renderQuickControls`。
 */
@Composable
fun LyricStyleStepper(
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    visuals: MonetVisuals,
    animationIntensity: AnimationIntensity,
    onSelect: (LyricVisualStyle) -> Unit,
    onSetting: (String, String) -> Unit,
    onCycleAnimationIntensity: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMore: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val params = lyricStyleParams(style, styleSettings, visuals)
    ModeStepperRow(
        value = style,
        options = LyricVisualStyle.entries,
        onSelect = onSelect,
        onStep = { direction ->
            val all = LyricVisualStyle.entries
            val index = all.indexOf(style).coerceAtLeast(0)
            onSelect(all[(index + direction + all.size) % all.size])
        },
        label = { it.label },
        caption = "歌词样式",
        modifier = modifier,
        glyph = { value ->
            Icon(
                imageVector = lyricStyleIcon(value),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(17.dp),
            )
        },
        picture = { value -> LyricStylePicture(value) },
        aside = {
            FoliaQuickChip(
                label = animationIntensityLabel(animationIntensity),
                onClick = onCycleAnimationIntensity,
            )
        },
        params = params?.let { block -> { block(onSetting) } },
        onOpenMore = onOpenMore,
    )
}

/**
 * 背景步进（上游 `AppearanceSection` 的背景行）：四种背景按注册表 order 排列
 * （通用 / 莫奈 / 嵌入 / 空），下方是当前背景的快捷参数。
 */
@Composable
fun BackgroundModeStepper(
    preferences: BackgroundPreferences,
    visuals: MonetVisuals,
    soraTuning: SoraBackgroundTuning,
    onSelect: (BackgroundMode) -> Unit,
    onSetting: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMore: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val mode = preferences.mode
    val params = backgroundQuickControls(mode, preferences, visuals, soraTuning)
    ModeStepperRow(
        value = mode,
        options = BackgroundMode.ORDERED,
        onSelect = onSelect,
        onStep = { direction ->
            val all = BackgroundMode.ORDERED
            val index = all.indexOf(mode).coerceAtLeast(0)
            onSelect(all[(index + direction + all.size) % all.size])
        },
        label = { it.label },
        caption = "背景",
        modifier = modifier,
        glyph = { value ->
            BackgroundModeGlyph(value, Modifier.size(18.dp))
        },
        picture = { value -> BackgroundModePicture(value) },
        params = params?.let { block -> { block(onSetting) } },
        onOpenMore = onOpenMore,
    )
}

/** 背景的快捷参数（逐项对齐上游 `backgrounds/<mode>/entry.tsx` 的 `renderQuickControls`）。 */
private fun backgroundQuickControls(
    mode: BackgroundMode,
    preferences: BackgroundPreferences,
    visuals: MonetVisuals,
    soraTuning: SoraBackgroundTuning,
): (@Composable (onSetting: (String, String) -> Unit) -> Unit)? = when (mode) {
    BackgroundMode.COMMON -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Cone,
            active = preferences.useCoverColorBg,
            contentDescription = if (preferences.useCoverColorBg) "添加封面色彩" else "使用默认色彩",
            onToggle = {
                onSetting(BackgroundKeys.USE_COVER_COLOR_BG, (!preferences.useCoverColorBg).toString())
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Aperture,
            active = !preferences.disableVignette,
            contentDescription = "暗角",
            onToggle = {
                // 上游 `onDisableVignetteChange(vignette)`：开关表示「显示暗角」，存的是禁用位。
                onSetting(BackgroundKeys.DISABLE_VIGNETTE, (!(!preferences.disableVignette)).toString())
            },
        )
    }

    BackgroundMode.MONET -> { onSetting ->
        fun writeBackground(next: MonetVisuals) {
            onSetting(MonetKeys.BACKGROUND_TUNING, MonetVisuals.backgroundTuningJson(next))
        }
        val nextLayout = if (visuals.backgroundLayout == MonetBackgroundLayout.HALF_PANE_GRADIENT) {
            MonetBackgroundLayout.FULL_OVERLAY
        } else {
            MonetBackgroundLayout.HALF_PANE_GRADIENT
        }
        FoliaQuickChip(
            label = when (visuals.backgroundLayout) {
                MonetBackgroundLayout.FULL_OVERLAY -> "全屏叠色"
                MonetBackgroundLayout.HALF_PANE_GRADIENT -> "半屏渐变"
            },
            onClick = { writeBackground(visuals.copy(backgroundLayout = nextLayout)) },
        )
        val hasImage = !visuals.customBackgroundUri.isNullOrBlank()
        val nextSource = if (hasImage && visuals.backgroundSource == MonetBackgroundSource.COVER_DERIVED) {
            MonetBackgroundSource.UPLOADED_GLOBAL
        } else {
            MonetBackgroundSource.COVER_DERIVED
        }
        FoliaQuickChip(
            label = if (visuals.backgroundSource == MonetBackgroundSource.UPLOADED_GLOBAL) {
                "自定义图片"
            } else {
                "封面"
            },
            enabled = hasImage,
            onClick = { writeBackground(visuals.copy(backgroundSource = nextSource)) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Columns3,
            active = visuals.backgroundStreaksEnabled,
            contentDescription = "竖向纹理",
            onToggle = {
                writeBackground(visuals.copy(backgroundStreaksEnabled = !visuals.backgroundStreaksEnabled))
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Wind,
            active = visuals.backgroundDriftEnabled,
            contentDescription = "缓慢漂移",
            onToggle = {
                writeBackground(visuals.copy(backgroundDriftEnabled = !visuals.backgroundDriftEnabled))
            },
        )
    }

    BackgroundMode.SORA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Square,
            active = soraTuning.blank,
            contentDescription = "完全空白",
            onToggle = {
                onSetting(
                    BackgroundKeys.SORA_TUNING,
                    SoraBackgroundTuning(blank = !soraTuning.blank).toJson(),
                )
            },
        )
    }

    // 上游 url 背景没有 `renderQuickControls`。
    BackgroundMode.URL -> null
}

private fun animationIntensityLabel(intensity: AnimationIntensity): String = when (intensity) {
    AnimationIntensity.CALM -> "平静"
    AnimationIntensity.NORMAL -> "自然"
    AnimationIntensity.CHAOTIC -> "动感"
}

internal fun lyricStyleIcon(style: LyricVisualStyle): ImageVector = when (style) {
    LyricVisualStyle.MONET -> FoliaIcons.StyleMonet
    LyricVisualStyle.CLASSIC -> FoliaIcons.StyleClassic
    LyricVisualStyle.STILL -> FoliaIcons.StyleStill
    LyricVisualStyle.TILT -> FoliaIcons.StyleTilt
    LyricVisualStyle.PARTITA -> FoliaIcons.StylePartita
    LyricVisualStyle.CADENZA -> FoliaIcons.StyleCadenza
    LyricVisualStyle.CLADDAGH -> FoliaIcons.StyleCladdagh
    LyricVisualStyle.CAPPELLA -> FoliaIcons.StyleCappella
    LyricVisualStyle.FUME -> FoliaIcons.StyleFume
    LyricVisualStyle.PENDOLO -> FoliaIcons.StylePendolo
    LyricVisualStyle.NEBBIA -> FoliaIcons.StyleNebbia
    LyricVisualStyle.HANABI -> FoliaIcons.StyleHanabi
    LyricVisualStyle.LUMIERE -> FoliaIcons.StyleLumiere
    LyricVisualStyle.SONNET -> FoliaIcons.StyleSonnet
    LyricVisualStyle.TEMPERA -> FoliaIcons.StyleTempera
    LyricVisualStyle.DIORAMA -> FoliaIcons.StyleDiorama
    LyricVisualStyle.TUNE -> FoliaIcons.StyleTune
    LyricVisualStyle.MIRO -> FoliaIcons.StyleMiro
}

@Composable
internal fun LyricStylePicture(style: LyricVisualStyle) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.fill2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = lyricStyleIcon(style),
            contentDescription = null,
            tint = colors.accent.copy(alpha = 0.88f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun BackgroundModePicture(mode: BackgroundMode) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                when (mode) {
                    BackgroundMode.SORA -> Brush.verticalGradient(
                        listOf(colors.fill2, colors.background),
                    )
                    BackgroundMode.MONET -> Brush.linearGradient(
                        listOf(
                            colors.accent.copy(alpha = 0.55f),
                            colors.secondary.copy(alpha = 0.30f),
                            colors.background.copy(alpha = 0.92f),
                        ),
                    )
                    else -> Brush.linearGradient(listOf(colors.fill2, colors.fill2))
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        BackgroundModeGlyph(mode, Modifier.size(20.dp))
    }
}

// ---------------------------------------------------------------------------
// 样式专属快捷参数：逐项对齐上游各样式 entry.tsx 的 `renderQuickControls`
// ---------------------------------------------------------------------------

private fun lyricStyleParams(
    style: LyricVisualStyle,
    settings: LyricStyleSettings,
    visuals: MonetVisuals,
): (@Composable (onSetting: (String, String) -> Unit) -> Unit)? = when (style) {
    LyricVisualStyle.MONET -> { onSetting ->
        fun cycleVisibility(current: MonetChromeVisibility): MonetChromeVisibility {
            val entries = MonetChromeVisibility.entries
            return entries[(entries.indexOf(current) + 1) % entries.size]
        }
        val nextDescription = cycleVisibility(visuals.descriptionVisibility)
        FoliaQuickToggle(
            icon = FoliaIcons.AlignLeft,
            active = visuals.descriptionVisibility != MonetChromeVisibility.HIDDEN,
            contentDescription = "歌曲描述: ${monetVisibilityLabel(visuals.descriptionVisibility)}",
            onToggle = {
                onSetting(MonetKeys.DESCRIPTION_VISIBILITY, nextDescription.key)
            },
        )
        val nextHanger = cycleVisibility(visuals.portraitHangerVisibility)
        FoliaQuickToggle(
            icon = FoliaIcons.Move,
            active = visuals.portraitHangerVisibility != MonetChromeVisibility.HIDDEN,
            contentDescription = "拖拽调整按钮: ${monetVisibilityLabel(visuals.portraitHangerVisibility)}",
            onToggle = {
                onSetting(MonetKeys.PORTRAIT_HANGER_VISIBILITY, nextHanger.key)
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.AudioWaveform,
            active = visuals.showAudioVisualization,
            contentDescription = "音频图案",
            onToggle = {
                onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, (!visuals.showAudioVisualization).toString())
            },
        )
    }

    LyricVisualStyle.CLASSIC -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.RotateCw,
            active = settings.classicWordRotation,
            contentDescription = "逐字旋转",
            onToggle = { onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, (!settings.classicWordRotation).toString()) },
        )
    }

    LyricVisualStyle.TILT -> { onSetting ->
        val nextScheme = TiltColorScheme.entries.let { entries ->
            entries[(entries.indexOf(settings.tiltColorScheme) + 1) % entries.size]
        }
        FoliaQuickChip(
            label = settings.tiltColorScheme.label,
            onClick = { onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, nextScheme.key) },
        )
    }

    LyricVisualStyle.PARTITA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Spline,
            active = settings.partitaGuideLines,
            contentDescription = "引导线",
            onToggle = { onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, (!settings.partitaGuideLines).toString()) },
        )
    }

    LyricVisualStyle.LUMIERE -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Frame,
            active = settings.lumiereOverlayFrame,
            contentDescription = "画框",
            onToggle = { onSetting(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, (!settings.lumiereOverlayFrame).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.EyeOff,
            active = settings.lumiereHideTrails,
            contentDescription = "隐藏轨迹线",
            onToggle = { onSetting(LyricStyleKeys.LUMIERE_HIDE_TRAILS, (!settings.lumiereHideTrails).toString()) },
        )
    }

    LyricVisualStyle.TEMPERA -> { onSetting ->
        val modes = TemperaColorMode.entries
        val nextMode = modes[(modes.indexOf(settings.temperaColorMode) + 1) % modes.size]
        FoliaQuickChip(
            label = settings.temperaColorMode.label,
            onClick = { onSetting(LyricStyleKeys.TEMPERA_COLOR_MODE, nextMode.key) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.WandSparkles,
            active = settings.temperaPostProcessEnabled,
            contentDescription = "整体后处理滤镜",
            onToggle = {
                onSetting(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED,
                    (!settings.temperaPostProcessEnabled).toString(),
                )
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Scan,
            active = settings.temperaShowCornerMarks,
            contentDescription = "边角线框",
            onToggle = {
                onSetting(LyricStyleKeys.TEMPERA_SHOW_CORNER_MARKS, (!settings.temperaShowCornerMarks).toString())
            },
        )
    }

    LyricVisualStyle.DIORAMA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Highlighter,
            active = settings.dioramaKeywordColoringEnabled,
            contentDescription = "关键字着色",
            onToggle = {
                onSetting(
                    LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED,
                    (!settings.dioramaKeywordColoringEnabled).toString(),
                )
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Ghost,
            active = settings.dioramaSoulEnabled,
            contentDescription = "灵魂出窍跟唱",
            onToggle = {
                onSetting(LyricStyleKeys.DIORAMA_SOUL_ENABLED, (!settings.dioramaSoulEnabled).toString())
            },
        )
    }

    LyricVisualStyle.SONNET -> { onSetting ->
        val modes = SONNET_OUTER_FRAME_MODES
        val nextMode = modes[(modes.indexOf(settings.sonnetOuterFrameMode).coerceAtLeast(0) + 1) % modes.size]
        FoliaQuickChip(
            label = sonnetOuterFrameLabel(settings.sonnetOuterFrameMode),
            onClick = { onSetting(LyricStyleKeys.SONNET_OUTER_FRAME_MODE, nextMode) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.WandSparkles,
            active = settings.sonnetPostProcessEnabled,
            contentDescription = "整体后处理滤镜",
            onToggle = {
                onSetting(LyricStyleKeys.SONNET_POST_PROCESS_ENABLED, (!settings.sonnetPostProcessEnabled).toString())
            },
        )
    }

    LyricVisualStyle.HANABI -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Frame,
            active = settings.hanabiOverlayFrame,
            contentDescription = "画框",
            onToggle = { onSetting(LyricStyleKeys.HANABI_OVERLAY_FRAME, (!settings.hanabiOverlayFrame).toString()) },
        )
        val collageOn = settings.hanabiCollage > 0f
        FoliaQuickToggle(
            icon = FoliaIcons.Sparkles,
            active = collageOn,
            contentDescription = "PV 拼贴",
            onToggle = { onSetting(LyricStyleKeys.HANABI_COLLAGE, if (collageOn) "0" else "1") },
        )
    }

    LyricVisualStyle.TUNE -> { onSetting ->
        val characters = TuneCharacter.entries
        val nextCharacter = characters[(characters.indexOf(settings.tuneCharacter) + 1) % characters.size]
        FoliaQuickChip(
            label = settings.tuneCharacter.label,
            onClick = { onSetting(LyricStyleKeys.TUNE_CHARACTER, nextCharacter.id) },
        )
        val nextScene = TuneSceneChoice.next(settings.tuneScene, TuneShownScene.getShownScene())
        FoliaQuickChip(
            label = settings.tuneScene.label,
            onClick = { onSetting(LyricStyleKeys.TUNE_SCENE, nextScene.key) },
        )
    }

    LyricVisualStyle.MIRO -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Snowflake,
            active = settings.miroSnowNight,
            contentDescription = "雾笺 · 雪夜街道",
            onToggle = {
                if (settings.miroSnowNight) {
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                } else {
                    // 上游合并补丁：打开雪夜会同时关闭背景透明。
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "true")
                }
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.ArrowUpDown,
            active = settings.miroSwapTranslation,
            contentDescription = "主歌词与译文互换",
            onToggle = {
                onSetting(LyricStyleKeys.MIRO_SWAP_TRANSLATION, (!settings.miroSwapTranslation).toString())
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Blend,
            active = settings.miroTransparent,
            contentDescription = "背景透明",
            onToggle = {
                if (settings.miroTransparent) {
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                } else {
                    // 上游 normalize：透明与雪夜互斥，打开透明同时关掉雪夜。
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "true")
                }
            },
        )
    }

    LyricVisualStyle.CAPPELLA -> { onSetting ->
        val hasCustom = settings.cappellaCustomAvatarImages.isNotEmpty()
        val sources = CappellaAvatarSource.entries.filter { it != CappellaAvatarSource.CUSTOM || hasCustom }
        val nextSource = sources[(sources.indexOf(settings.cappellaAvatarSource).coerceAtLeast(0) + 1) % sources.size]
        FoliaQuickChip(
            label = cappellaAvatarLabel(settings.cappellaAvatarSource),
            onClick = { onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, nextSource.key) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Smile,
            active = settings.cappellaShowEmoMessages,
            contentDescription = "显示表情包",
            onToggle = {
                onSetting(LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES, (!settings.cappellaShowEmoMessages).toString())
            },
        )
    }

    LyricVisualStyle.CLADDAGH -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.SeparatorVertical,
            active = settings.claddaghShowAxisLine,
            contentDescription = "中间轴线",
            onToggle = {
                onSetting(LyricStyleKeys.CLADDAGH_SHOW_AXIS_LINE, (!settings.claddaghShowAxisLine).toString())
            },
        )
    }

    LyricVisualStyle.FUME -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.EyeOff,
            active = settings.fumeHidePrintSymbols,
            contentDescription = "隐藏打印方块",
            onToggle = {
                onSetting(LyricStyleKeys.FUME_HIDE_PRINT_SYMBOLS, (!settings.fumeHidePrintSymbols).toString())
            },
        )
        val modes = FumeCameraTrackingMode.entries
        val nextMode = modes[(modes.indexOf(settings.fumeCameraTrackingMode) + 1) % modes.size]
        FoliaQuickChip(
            label = fumeTrackingLabel(settings.fumeCameraTrackingMode),
            onClick = { onSetting(LyricStyleKeys.FUME_CAMERA_TRACKING_MODE, nextMode.key) },
        )
    }

    LyricVisualStyle.PENDOLO -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Album,
            active = settings.pendoloShowCoverOnWatchFace,
            contentDescription = "表盘显示专辑封面",
            onToggle = {
                onSetting(
                    LyricStyleKeys.PENDOLO_SHOW_COVER_ON_WATCH_FACE,
                    (!settings.pendoloShowCoverOnWatchFace).toString(),
                )
            },
        )
        val modes = PendoloGearDecor.entries
        val nextMode = modes[(modes.indexOf(settings.pendoloShowGearDecor) + 1) % modes.size]
        FoliaQuickChip(
            label = gearDecorLabel(settings.pendoloShowGearDecor),
            onClick = { onSetting(LyricStyleKeys.PENDOLO_SHOW_GEAR_DECOR, nextMode.key) },
        )
    }

    LyricVisualStyle.NEBBIA -> { onSetting ->
        val directWrite = settings.nebbiaDirectWrite
        FoliaQuickToggle(
            icon = FoliaIcons.PenLine,
            active = directWrite,
            contentDescription = "直接手写",
            onToggle = { onSetting(LyricStyleKeys.NEBBIA_DIRECT_WRITE, (!directWrite).toString()) },
        )
        val appearIndex = NEBBIA_APPEAR_PRESETS.indexOfFirst { it.first == settings.nebbiaAppear }
        val appearLabel = when {
            directWrite -> "手指书写"
            appearIndex >= 0 -> NEBBIA_APPEAR_PRESETS[appearIndex].second
            else -> "自定义"
        }
        FoliaQuickChip(
            label = appearLabel,
            enabled = !directWrite,
            onClick = {
                val next = NEBBIA_APPEAR_PRESETS[(appearIndex + 1).mod(NEBBIA_APPEAR_PRESETS.size)]
                onSetting(LyricStyleKeys.NEBBIA_APPEAR, next.first.joinToString(","))
            },
        )
        val fadeIndex = NEBBIA_FADE_PRESETS.indexOfFirst { it.first == settings.nebbiaFade }
        val fadeLabel = when {
            directWrite -> "淡出"
            fadeIndex >= 0 -> NEBBIA_FADE_PRESETS[fadeIndex].second
            else -> "自定义"
        }
        FoliaQuickChip(
            label = fadeLabel,
            enabled = !directWrite,
            onClick = {
                val next = NEBBIA_FADE_PRESETS[(fadeIndex + 1).mod(NEBBIA_FADE_PRESETS.size)]
                onSetting(LyricStyleKeys.NEBBIA_FADE, next.first.joinToString(","))
            },
        )
    }

    // 上游 cadenza / still 没有快捷参数。
    LyricVisualStyle.CADENZA, LyricVisualStyle.STILL -> null
}

private val SONNET_OUTER_FRAME_MODES = listOf("none", "frame", "full")

private val NEBBIA_APPEAR_PRESETS: List<Pair<List<String>, String>> = listOf(
    listOf("write", "fade") to "自动",
    listOf("write") to "手指书写",
    listOf("fade") to "慢慢显现",
    listOf("fade", "breath") to "哈气后书写",
)

private val NEBBIA_FADE_PRESETS: List<Pair<List<String>, String>> = listOf(
    listOf("fog") to "慢慢起雾",
    listOf("fingers") to "手指抹掉",
    listOf("fog", "fingers") to "随机",
)

private fun monetVisibilityLabel(visibility: MonetChromeVisibility): String = when (visibility) {
    MonetChromeVisibility.AUTO -> "自动隐藏"
    MonetChromeVisibility.ALWAYS -> "常显"
    MonetChromeVisibility.HIDDEN -> "隐藏"
}

private fun sonnetOuterFrameLabel(mode: String): String = when (mode) {
    "none" -> "完全隐藏"
    "frame" -> "仅显示框架"
    else -> "完全显示"
}

private fun cappellaAvatarLabel(source: CappellaAvatarSource): String = when (source) {
    CappellaAvatarSource.COVER -> "封面"
    CappellaAvatarSource.BUILTIN -> "内置头像"
    CappellaAvatarSource.COLOR -> "色块"
    CappellaAvatarSource.CUSTOM -> "自定义"
}

private fun fumeTrackingLabel(mode: FumeCameraTrackingMode): String = when (mode) {
    FumeCameraTrackingMode.STEPPED -> "定格"
    FumeCameraTrackingMode.SMOOTH -> "平滑"
}

private fun gearDecorLabel(decor: PendoloGearDecor): String = when (decor) {
    PendoloGearDecor.NONE -> "无"
    PendoloGearDecor.SUBTLE -> "半透明"
    PendoloGearDecor.FULL -> "完整"
}
