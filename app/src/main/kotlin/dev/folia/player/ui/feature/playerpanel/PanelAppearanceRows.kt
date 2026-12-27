package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetChromeVisibility
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.TiltColorScheme
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaQuickChip
import dev.folia.player.ui.kit.FoliaQuickToggle
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.roundToInt

/**
 * 控制页外观区的两行（对应 sonnet `AppearanceSection.tsx` 的两个 `ModeStepperRow`）：
 *
 * 1. **歌词样式**：‹ 字形 样式名⌄ 动画强度 › + 样式专属快捷参数（镜像 / 分词类开关等）；
 * 2. **背景**：‹ 字形 整幅 / 半屏⌄ › + 背景快捷参数（漂移 / 模糊 / 斜纹）。
 *
 * 点行中展开三列图片选择器（[QuickEffectPickerCard]），底部「更多设置」打开 [LyricSettingsSheet] 的对应页签。
 * 这里的字形 / 小图全部由图标与主题色块拼出，不手绘自定控件、不写死颜色。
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

@Composable
fun BackgroundLayoutStepper(
    layout: MonetBackgroundLayout,
    visuals: MonetVisuals,
    onSelect: (MonetBackgroundLayout) -> Unit,
    onSetting: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMore: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val options = listOf(MonetBackgroundLayout.FULL_OVERLAY, MonetBackgroundLayout.HALF_PANE_GRADIENT)
    ModeStepperRow(
        value = layout,
        options = options,
        onSelect = onSelect,
        onStep = { direction ->
            val index = options.indexOf(layout).coerceAtLeast(0)
            onSelect(options[(index + direction + options.size) % options.size])
        },
        label = { value ->
            when (value) {
                MonetBackgroundLayout.FULL_OVERLAY -> "全屏叠色"
                MonetBackgroundLayout.HALF_PANE_GRADIENT -> "半屏渐变"
            }
        },
        caption = "背景类型",
        modifier = modifier,
        glyph = { value ->
            Icon(
                imageVector = if (value == MonetBackgroundLayout.FULL_OVERLAY) {
                    FoliaIcons.BackgroundFull
                } else {
                    FoliaIcons.BackgroundHalf
                },
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(17.dp),
            )
        },
        picture = { value -> BackgroundLayoutPicture(value) },
        params = {
            FoliaQuickToggle(
                icon = FoliaIcons.Route,
                active = visuals.backgroundDriftEnabled,
                contentDescription = "缓慢漂移",
                onToggle = {
                    onSetting(MonetKeys.BACKGROUND_DRIFT, (!visuals.backgroundDriftEnabled).toString())
                },
            )
            val blurSteps = listOf(0, 6, 16, 30, 60)
            val currentBlur = visuals.backgroundBlurPx.roundToInt()
            val nextBlur = blurSteps.firstOrNull { it > currentBlur } ?: blurSteps.first()
            FoliaQuickChip(
                label = "模糊 ${formatBlur(currentBlur)}",
                onClick = { onSetting(MonetKeys.BACKGROUND_BLUR, nextBlur.toString()) },
            )
            FoliaQuickToggle(
                icon = FoliaIcons.Blinds,
                active = visuals.backgroundStreaksEnabled,
                contentDescription = "斜纹质感",
                onToggle = {
                    onSetting(MonetKeys.BACKGROUND_STREAKS, (!visuals.backgroundStreaksEnabled).toString())
                },
            )
        },
        onOpenMore = onOpenMore,
    )
}

private fun formatBlur(px: Int): String =
    if (px <= 0) "关" else "${px}px"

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
private fun BackgroundLayoutPicture(layout: MonetBackgroundLayout) {
    val colors = FoliaTheme.colors
    when (layout) {
        MonetBackgroundLayout.FULL_OVERLAY -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.accent.copy(alpha = 0.55f),
                            colors.secondary.copy(alpha = 0.30f),
                            colors.background.copy(alpha = 0.92f),
                        ),
                    ),
                ),
        )

        MonetBackgroundLayout.HALF_PANE_GRADIENT -> Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.5f)
                    .background(
                        Brush.horizontalGradient(
                            listOf(colors.accent.copy(alpha = 0.62f), colors.accent.copy(alpha = 0.08f)),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .background(
                        Brush.verticalGradient(
                            listOf(colors.secondary.copy(alpha = 0.30f), colors.background.copy(alpha = 0.92f)),
                        ),
                    ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 样式专属快捷参数（按当前样式出现；没有参数时整行收起，与 sonnet params 槽一致）
// ---------------------------------------------------------------------------

private fun lyricStyleParams(
    style: LyricVisualStyle,
    settings: LyricStyleSettings,
    visuals: MonetVisuals,
): (@Composable (onSetting: (String, String) -> Unit) -> Unit)? = when (style) {
    LyricVisualStyle.MONET -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Expand,
            active = visuals.mirrorLayout,
            contentDescription = "左右镜像",
            onToggle = { onSetting(MonetKeys.MIRROR_LAYOUT, (!visuals.mirrorLayout).toString()) },
        )
        val nextVisibility = MonetChromeVisibility.entries.let { entries ->
            entries[(entries.indexOf(visuals.descriptionVisibility) + 1) % entries.size]
        }
        FoliaQuickChip(
            label = "描述 ${descriptionVisibilityLabel(visuals.descriptionVisibility)}",
            onClick = { onSetting(MonetKeys.DESCRIPTION_VISIBILITY, nextVisibility.key) },
        )
    }

    LyricVisualStyle.CLASSIC -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Refresh,
            active = settings.classicWordRotation,
            contentDescription = "逐词旋转",
            onToggle = { onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, (!settings.classicWordRotation).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Layers3,
            active = settings.classicAvoidOverlap,
            contentDescription = "避免词重叠",
            onToggle = { onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, (!settings.classicAvoidOverlap).toString()) },
        )
    }

    LyricVisualStyle.TILT -> { onSetting ->
        val nextScheme = TiltColorScheme.entries.let { entries ->
            entries[(entries.indexOf(settings.tiltColorScheme) + 1) % entries.size]
        }
        FoliaQuickChip(
            label = "配色 · ${settings.tiltColorScheme.label}",
            onClick = { onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, nextScheme.key) },
        )
    }

    LyricVisualStyle.PARTITA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Menu,
            active = settings.partitaGuideLines,
            contentDescription = "引导线",
            onToggle = { onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, (!settings.partitaGuideLines).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.QueueMusic,
            active = settings.partitaSemanticLayout,
            contentDescription = "语义合词",
            onToggle = {
                onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, (!settings.partitaSemanticLayout).toString())
            },
        )
    }

    LyricVisualStyle.LUMIERE -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.StyleLumiere,
            active = settings.lumiereLineArt,
            contentDescription = "线稿",
            onToggle = { onSetting(LyricStyleKeys.LUMIERE_LINE_ART, (!settings.lumiereLineArt).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Subtitles,
            active = settings.lumiereTextOnly,
            contentDescription = "仅显示歌词",
            onToggle = { onSetting(LyricStyleKeys.LUMIERE_TEXT_ONLY, (!settings.lumiereTextOnly).toString()) },
        )
    }

    LyricVisualStyle.TEMPERA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Settings2,
            active = settings.temperaPostProcessEnabled,
            contentDescription = "后处理",
            onToggle = {
                onSetting(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED,
                    (!settings.temperaPostProcessEnabled).toString(),
                )
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.StylePartita,
            active = settings.temperaWholeLineLyrics,
            contentDescription = "整行歌词",
            onToggle = {
                onSetting(LyricStyleKeys.TEMPERA_WHOLE_LINE_LYRICS, (!settings.temperaWholeLineLyrics).toString())
            },
        )
    }

    LyricVisualStyle.DIORAMA -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.StyleDiorama,
            active = settings.dioramaGeometryEnabled,
            contentDescription = "点云几何",
            onToggle = {
                onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED, (!settings.dioramaGeometryEnabled).toString())
            },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.StyleMonet,
            active = settings.dioramaShowParticles,
            contentDescription = "背景粒子",
            onToggle = {
                onSetting(LyricStyleKeys.DIORAMA_SHOW_PARTICLES, (!settings.dioramaShowParticles).toString())
            },
        )
    }

    LyricVisualStyle.SONNET -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Subtitles,
            active = settings.sonnetShowOnlyText,
            contentDescription = "仅显示文字",
            onToggle = { onSetting(LyricStyleKeys.SONNET_SHOW_ONLY_TEXT, (!settings.sonnetShowOnlyText).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Route,
            active = settings.sonnetShowGuide,
            contentDescription = "轨迹线",
            onToggle = { onSetting(LyricStyleKeys.SONNET_SHOW_GUIDE, (!settings.sonnetShowGuide).toString()) },
        )
    }

    LyricVisualStyle.HANABI -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Bolt,
            active = settings.hanabiLaunches,
            contentDescription = "升空尾迹",
            onToggle = { onSetting(LyricStyleKeys.HANABI_LAUNCHES, (!settings.hanabiLaunches).toString()) },
        )
        FoliaQuickToggle(
            icon = FoliaIcons.Subtitles,
            active = settings.hanabiTextOnly,
            contentDescription = "仅显示歌词文字",
            onToggle = { onSetting(LyricStyleKeys.HANABI_TEXT_ONLY, (!settings.hanabiTextOnly).toString()) },
        )
    }

    LyricVisualStyle.TUNE -> { onSetting ->
        FoliaQuickToggle(
            icon = FoliaIcons.Palette,
            active = settings.tuneKeywordColors,
            contentDescription = "关键字着色",
            onToggle = { onSetting(LyricStyleKeys.TUNE_KEYWORD_COLORS, (!settings.tuneKeywordColors).toString()) },
        )
        FoliaQuickChip(
            label = "场景 · ${settings.tuneScene.label}",
            onClick = {
                val next = dev.folia.domain.lyrics.tune.TuneSceneChoice.entries.let { entries ->
                    entries[(entries.indexOf(settings.tuneScene) + 1) % entries.size]
                }
                onSetting(LyricStyleKeys.TUNE_SCENE, next.key)
            },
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
                onSetting(
                    LyricStyleKeys.MIRO_SWAP_TRANSLATION,
                    (!settings.miroSwapTranslation).toString(),
                )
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

    else -> null
}

private fun descriptionVisibilityLabel(visibility: MonetChromeVisibility): String = when (visibility) {
    MonetChromeVisibility.AUTO -> "自动"
    MonetChromeVisibility.ALWAYS -> "常显"
    MonetChromeVisibility.HIDDEN -> "隐藏"
}
