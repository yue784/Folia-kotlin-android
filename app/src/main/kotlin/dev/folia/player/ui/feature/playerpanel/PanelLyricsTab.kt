package dev.folia.player.ui.feature.playerpanel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.TiltColorScheme
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.TemperaStyleCodec
import dev.folia.domain.lyrics.tempera.TemperaColorMode
import dev.folia.domain.lyrics.tempera.TemperaLayerImage
import dev.folia.domain.lyrics.tempera.TemperaLayerImageAlign
import dev.folia.domain.lyrics.tempera.TemperaLayerImageDepth
import dev.folia.domain.lyrics.tempera.TemperaLayerImageVerticalAlign
import dev.folia.player.ui.player.lyric.tempera.TemperaImageStore
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌词页签：**莫奈歌词动效 + 排版参数 + 智能动感 + 背景**。
 *
 * 面板写通用设置表（[dev.folia.domain.repository.SettingsRepository]），播放页用
 * `MonetVisuals.fromSettings` 读同一份键，改完即时生效、退出重进也保留。
 */
@Composable
fun PanelLyricsTab(
    visuals: MonetVisuals,
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    // 共享底部字幕档位（上游 `subtitleOverlayLayout`）。只给用共享字幕的样式；
    // off 是本端补的关闭档（LyricStage 拦截后不渲染字幕层）。
    val subtitlePresets = listOf(
        "off" to "关闭",
        "translation" to "翻译",
        "romanization" to "罗马音",
        "current+translation" to "原词+译",
        "current+romanization+translation" to "原词+音+译",
    )
    Column(modifier = modifier.fillMaxWidth()) {
        // ---- 歌词样式 ----
        PanelSectionLabel("歌词样式")
        // 样式一多一行就放不下（13 个挤爆溢出），改成 4 列九宫格。
        LyricStyleGrid(
            selected = style,
            onSelect = { visual -> onSetting(LyricStyleKeys.STYLE, visual.key) },
        )
        Text(
            text = style.hint,
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp),
        )

        when (style) {
            LyricVisualStyle.CLASSIC -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "逐词旋转",
                    checked = styleSettings.classicWordRotation,
                    onCheckedChange = { onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, it.toString()) },
                )
                SliderRow(
                    label = "词间距",
                    valueText = String.format("%.2f", styleSettings.classicWordSpacing),
                    value = styleSettings.classicWordSpacing,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.CLASSIC_WORD_SPACING, it.toString()) },
                )
                SliderRow(
                    label = "呼吸浮动",
                    valueText = "${(styleSettings.classicBreathingFloat * 100).toInt()}%",
                    value = styleSettings.classicBreathingFloat,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.CLASSIC_BREATHING_FLOAT, it.toString()) },
                )
                ToggleRow(
                    label = "避免词重叠",
                    checked = styleSettings.classicAvoidOverlap,
                    onCheckedChange = { onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, it.toString()) },
                )
            }

            LyricVisualStyle.TILT -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "断行概率",
                    valueText = "${(styleSettings.tiltSplitProbability * 100).toInt()}%",
                    value = styleSettings.tiltSplitProbability,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TILT_SPLIT_PROBABILITY, it.toString()) },
                )
                SliderRow(
                    label = "斜体行概率",
                    valueText = "${(styleSettings.tiltStyleProbability * 100).toInt()}%",
                    value = styleSettings.tiltStyleProbability,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TILT_STYLE_PROBABILITY, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                FoliaSegmented(
                    options = TiltColorScheme.entries,
                    selected = styleSettings.tiltColorScheme,
                    onSelect = { scheme -> onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, scheme.key) },
                    label = { scheme -> scheme.label },
                )
            }

            LyricVisualStyle.PARTITA -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "引导线",
                    checked = styleSettings.partitaGuideLines,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, it.toString()) },
                )
                ToggleRow(
                    label = "语义合词",
                    checked = styleSettings.partitaSemanticLayout,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, it.toString()) },
                )
                SliderRow(
                    label = "交错幅度 · 下限",
                    valueText = "${styleSettings.partitaStaggerMin.toInt()}",
                    value = styleSettings.partitaStaggerMin,
                    range = 0f..180f,
                    onCommit = { onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, it.toString()) },
                )
                SliderRow(
                    label = "交错幅度 · 上限",
                    valueText = "${styleSettings.partitaStaggerMax.toInt()}",
                    value = styleSettings.partitaStaggerMax,
                    range = 0f..180f,
                    onCommit = { onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, it.toString()) },
                )
                ToggleRow(
                    label = "避免块重叠",
                    checked = styleSettings.partitaAvoidOverlap,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, it.toString()) },
                )
            }

            LyricVisualStyle.LUMIERE -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "光强",
                    valueText = "${(styleSettings.lumiereLightIntensity * 100).toInt()}%",
                    value = styleSettings.lumiereLightIntensity,
                    range = 0.4f..1.8f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_LIGHT_INTENSITY, it.toString()) },
                )
                SliderRow(
                    label = "随低频变亮",
                    valueText = "${(styleSettings.lumiereAudioResponse * 100).toInt()}%",
                    value = styleSettings.lumiereAudioResponse,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_AUDIO_RESPONSE, it.toString()) },
                )
                SliderRow(
                    label = "烟雾浓度",
                    valueText = "${(styleSettings.lumiereFogDensity * 100).toInt()}%",
                    value = styleSettings.lumiereFogDensity,
                    range = 0f..1.8f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_FOG_DENSITY, it.toString()) },
                )
                SliderRow(
                    label = "暗场强度",
                    valueText = "${(styleSettings.lumiereDarkField * 100).toInt()}%",
                    value = styleSettings.lumiereDarkField,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_DARK_FIELD, it.toString()) },
                )
                SliderRow(
                    label = "主题色占比",
                    valueText = "${(styleSettings.lumiereThemeColorMix * 100).toInt()}%",
                    value = styleSettings.lumiereThemeColorMix,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_THEME_COLOR_MIX, it.toString()) },
                )
                SliderRow(
                    label = "未唱字透明",
                    valueText = "${(styleSettings.lumiereUnlitOpacity * 100).toInt()}%",
                    value = styleSettings.lumiereUnlitOpacity,
                    range = 0f..0.8f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_UNLIT_OPACITY, it.toString()) },
                )
                SliderRow(
                    label = "崩解强度",
                    valueText = "${(styleSettings.lumiereDecay * 100).toInt()}%",
                    value = styleSettings.lumiereDecay,
                    range = 0f..1.6f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_DECAY, it.toString()) },
                )
                SliderRow(
                    label = "背景字碎片",
                    valueText = "${(styleSettings.lumiereEcho * 100).toInt()}%",
                    value = styleSettings.lumiereEcho,
                    range = 0f..1.6f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_ECHO, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "线稿",
                    checked = styleSettings.lumiereLineArt,
                    onCheckedChange = { onSetting(LyricStyleKeys.LUMIERE_LINE_ART, it.toString()) },
                )
                ToggleRow(
                    label = "前景散景",
                    checked = styleSettings.lumiereFrontBokeh,
                    onCheckedChange = { onSetting(LyricStyleKeys.LUMIERE_FRONT_BOKEH, it.toString()) },
                )
                ToggleRow(
                    label = "取景框",
                    checked = styleSettings.lumiereOverlayFrame,
                    onCheckedChange = { onSetting(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, it.toString()) },
                )
                ToggleRow(
                    label = "仅显示歌词",
                    checked = styleSettings.lumiereTextOnly,
                    onCheckedChange = { onSetting(LyricStyleKeys.LUMIERE_TEXT_ONLY, it.toString()) },
                )
            }

            LyricVisualStyle.TEMPERA -> {
                val ctx = LocalContext.current
                val scope = rememberCoroutineScope()
                val images = styleSettings.temperaLayerImages
                fun setImages(next: List<TemperaLayerImage>) {
                    onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGES, TemperaStyleCodec.encodeLayerImages(next))
                }
                val tPickImage = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        val id = "img_${System.currentTimeMillis()}"
                        val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "图片"
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                TemperaImageStore.importFromUri(ctx, uri, id)
                            }
                            if (ok) {
                                val next = images + TemperaLayerImage(id = id, name = name)
                                setImages(next)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(
                    text = "图片池（${images.size}/16）",
                    color = colors.primary,
                    fontSize = FoliaType.row,
                )
                images.forEach { image ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = image.name,
                                color = colors.primary,
                                fontSize = FoliaType.row,
                                modifier = Modifier.weight(1f),
                            )
                            FoliaTextButton(
                                text = "移除",
                                onClick = {
                                    scope.launch(Dispatchers.IO) { TemperaImageStore.delete(ctx, image.id) }
                                    setImages(images.filter { it.id != image.id })
                                },
                                color = colors.textSecondary,
                            )
                        }
                        FoliaSegmented(
                            options = TemperaLayerImageAlign.entries,
                            selected = image.align,
                            onSelect = { align ->
                                setImages(images.map { if (it.id == image.id) it.copy(align = align) else it })
                            },
                            label = { align ->
                                when (align) {
                                    TemperaLayerImageAlign.LEFT -> "左"
                                    TemperaLayerImageAlign.CENTER -> "中"
                                    TemperaLayerImageAlign.RIGHT -> "右"
                                    TemperaLayerImageAlign.FREE -> "自由"
                                }
                            },
                        )
                        FoliaSegmented(
                            options = TemperaLayerImageVerticalAlign.entries,
                            selected = image.verticalAlign,
                            onSelect = { v ->
                                setImages(images.map { if (it.id == image.id) it.copy(verticalAlign = v) else it })
                            },
                            label = { v ->
                                when (v) {
                                    TemperaLayerImageVerticalAlign.TOP -> "上"
                                    TemperaLayerImageVerticalAlign.CENTER -> "中"
                                    TemperaLayerImageVerticalAlign.BOTTOM -> "下"
                                    TemperaLayerImageVerticalAlign.FREE -> "自由"
                                }
                            },
                        )
                        SliderRow(
                            label = "图片大小",
                            valueText = String.format("%.2f", image.scale),
                            value = image.scale,
                            range = 0.05f..2f,
                            onCommit = { value ->
                                setImages(images.map { if (it.id == image.id) it.copy(scale = value) else it })
                            },
                        )
                        SliderRow(
                            label = "图片不透明度",
                            valueText = "${(image.opacity * 100).toInt()}%",
                            value = image.opacity,
                            range = 0f..1f,
                            onCommit = { value ->
                                setImages(images.map { if (it.id == image.id) it.copy(opacity = value) else it })
                            },
                        )
                    }
                }
                if (images.size < 16) {
                    Row {
                        FoliaTextButton(
                            text = "添加图片",
                            onClick = { tPickImage.launch(arrayOf("image/*")) },
                            color = colors.accent,
                        )
                    }
                }
                FoliaSegmented(
                    options = TemperaLayerImageDepth.entries,
                    selected = styleSettings.temperaLayerImageDepth,
                    onSelect = { depth ->
                        onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGE_DEPTH, depth.key)
                    },
                    label = { depth -> if (depth == TemperaLayerImageDepth.BACK) "后景" else "前景" },
                )
                SliderRow(
                    label = "图片出现频率",
                    valueText = "${(styleSettings.temperaLayerImageFrequency * 100).toInt()}%",
                    value = styleSettings.temperaLayerImageFrequency,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGE_FREQUENCY, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "纹理分辨率",
                    valueText = String.format("%.2f×", styleSettings.temperaTextureResolution),
                    value = styleSettings.temperaTextureResolution,
                    range = 0.5f..4f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_TEXTURE_RESOLUTION, it.toString()) },
                )
                Text(
                    text = "分辨率与抗锯齿覆盖",
                    color = colors.primary,
                    fontSize = FoliaType.row,
                )
                FoliaSegmented(
                    options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
                    selected = styleSettings.temperaRenderScale,
                    onSelect = { onSetting(LyricStyleKeys.TEMPERA_RENDER_SCALE, it) },
                    label = { if (it == "global") "跟随全局" else "${it}×" },
                )
                FoliaSegmented(
                    options = listOf("global", "on", "off"),
                    selected = styleSettings.temperaRenderAntialias,
                    onSelect = { onSetting(LyricStyleKeys.TEMPERA_RENDER_ANTIALIAS, it) },
                    label = { when (it) {
                        "on" -> "抗锯齿开"
                        "off" -> "抗锯齿关"
                        else -> "跟随全局"
                    } },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "运镜强度",
                    valueText = String.format("%.2f", styleSettings.temperaCameraIntensity),
                    value = styleSettings.temperaCameraIntensity,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_CAMERA_INTENSITY, it.toString()) },
                )
                SliderRow(
                    label = "字形动势",
                    valueText = String.format("%.2f", styleSettings.temperaGlyphMotion),
                    value = styleSettings.temperaGlyphMotion,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_GLYPH_MOTION, it.toString()) },
                )
                SliderRow(
                    label = "字形停顿拉伸",
                    valueText = String.format("%.2f", styleSettings.temperaGlyphSettleStretch),
                    value = styleSettings.temperaGlyphSettleStretch,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_GLYPH_SETTLE_STRETCH, it.toString()) },
                )
                Text(
                    text = "墨染奥行",
                    color = colors.primary,
                    fontSize = FoliaType.row,
                )
                SliderRow(
                    label = "景深",
                    valueText = String.format("%.2f", styleSettings.temperaDepthOfField),
                    value = styleSettings.temperaDepthOfField,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_DEPTH_OF_FIELD, it.toString()) },
                )
                SliderRow(
                    label = "镜头位移",
                    valueText = String.format("%.2f", styleSettings.temperaDepthPan),
                    value = styleSettings.temperaDepthPan,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_DEPTH_PAN, it.toString()) },
                )
                SliderRow(
                    label = "字形远近",
                    valueText = String.format("%.2f", styleSettings.temperaGlyphDepth),
                    value = styleSettings.temperaGlyphDepth,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.TEMPERA_GLYPH_DEPTH, it.toString()) },
                )
                FoliaSegmented(
                    options = TemperaColorMode.entries,
                    selected = styleSettings.temperaColorMode,
                    onSelect = { mode -> onSetting(LyricStyleKeys.TEMPERA_COLOR_MODE, mode.key) },
                    label = { it.label },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "后处理",
                    checked = styleSettings.temperaPostProcessEnabled,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED, it.toString()) },
                )
                if (styleSettings.temperaPostProcessEnabled) {
                    ToggleRow(
                        label = "后处理纹理压缩",
                        checked = styleSettings.temperaPostProcessTextureCompression,
                        onCheckedChange = {
                            onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_TEXTURE_COMPRESSION, it.toString())
                        },
                    )
                    SliderRow(
                        label = "颗粒",
                        valueText = String.format("%.2f", styleSettings.temperaPostProcessGrain),
                        value = styleSettings.temperaPostProcessGrain,
                        range = 0f..1f,
                        onCommit = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_GRAIN, it.toString()) },
                    )
                    SliderRow(
                        label = "对比度",
                        valueText = String.format("%.2f", styleSettings.temperaPostProcessContrast),
                        value = styleSettings.temperaPostProcessContrast,
                        range = 0f..1f,
                        onCommit = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_CONTRAST, it.toString()) },
                    )
                    SliderRow(
                        label = "色散",
                        valueText = String.format("%.2f", styleSettings.temperaPostProcessRgbShift),
                        value = styleSettings.temperaPostProcessRgbShift,
                        range = 0f..1f,
                        onCommit = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_RGB_SHIFT, it.toString()) },
                    )
                    SliderRow(
                        label = "暗角",
                        valueText = String.format("%.2f", styleSettings.temperaPostProcessVignette),
                        value = styleSettings.temperaPostProcessVignette,
                        range = 0f..2f,
                        onCommit = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_VIGNETTE, it.toString()) },
                    )
                    SliderRow(
                        label = "镜头畸变",
                        valueText = String.format("%.2f", styleSettings.temperaPostProcessLensDistortion),
                        value = styleSettings.temperaPostProcessLensDistortion,
                        range = 0f..2f,
                        onCommit = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_LENS_DISTORTION, it.toString()) },
                    )
                }
                ToggleRow(
                    label = "整行歌词",
                    checked = styleSettings.temperaWholeLineLyrics,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_WHOLE_LINE_LYRICS, it.toString()) },
                )
                ToggleRow(
                    label = "色块构图",
                    checked = styleSettings.temperaShowBlocks,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_BLOCKS, it.toString()) },
                )
                ToggleRow(
                    label = "装饰碎片",
                    checked = styleSettings.temperaShowDecor,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_DECOR, it.toString()) },
                )
                ToggleRow(
                    label = "四角角标",
                    checked = styleSettings.temperaShowCornerMarks,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_CORNER_MARKS, it.toString()) },
                )
                ToggleRow(
                    label = "文字反色",
                    checked = styleSettings.temperaTextInversion,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_TEXT_INVERSION, it.toString()) },
                )
                ToggleRow(
                    label = "段落转场",
                    checked = styleSettings.temperaEnableTransitions,
                    onCheckedChange = { onSetting(LyricStyleKeys.TEMPERA_ENABLE_TRANSITIONS, it.toString()) },
                )
            }

            else -> Unit
        }

        // ---- 歌词动效 ----
        PanelSectionLabel("歌词动效")
        ToggleRow(
            label = "逐字弹跳",
            checked = visuals.wordBounceEnabled,
            onCheckedChange = { onSetting(MonetKeys.WORD_BOUNCE, it.toString()) },
        )

        // ---- 共用排版 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("歌词字体")
        FoliaSegmented(
            options = MonetLyricFontStyle.entries,
            selected = visuals.lyricFontStyle,
            onSelect = { style -> onSetting(MonetKeys.LYRIC_FONT_STYLE, style.key) },
            label = { style ->
                when (style) {
                    MonetLyricFontStyle.SERIF -> "四季春"
                    MonetLyricFontStyle.SANS -> "黑体"
                    MonetLyricFontStyle.MONO -> "等宽"
                }
            },
        )

        Spacer(Modifier.height(FoliaSpacing.md))
        SliderRow(
            label = "字号",
            valueText = "${(visuals.fontScale * 100).toInt()}%",
            value = visuals.fontScale,
            range = 0.7f..1.9f,
            onCommit = { onSetting(MonetKeys.LYRIC_FONT_SCALE, it.toString()) },
        )

        Spacer(Modifier.height(FoliaSpacing.sm))
        ToggleRow(
            label = "显示罗马音",
            checked = visuals.showRomanization,
            onCheckedChange = { onSetting(MonetKeys.SHOW_ROMANIZATION, it.toString()) },
        )
        ToggleRow(
            label = "显示翻译",
            checked = visuals.showTranslation,
            onCheckedChange = { onSetting(MonetKeys.SHOW_TRANSLATION, it.toString()) },
        )

        // 共享底部字幕的行档位：原词 / 翻译 / 罗马音组合。莫奈、静止与时计不走这里
        //（时计把翻译排在弧线自己那一行）。
        if (style == LyricVisualStyle.CLASSIC ||
            style == LyricVisualStyle.TILT ||
            style == LyricVisualStyle.PARTITA ||
            style == LyricVisualStyle.CADENZA ||
            style == LyricVisualStyle.CLADDAGH ||
            style == LyricVisualStyle.CAPPELLA ||
            style == LyricVisualStyle.FUME ||
            style == LyricVisualStyle.LUMIERE ||
            style == LyricVisualStyle.SONNET ||
            style == LyricVisualStyle.TEMPERA
        ) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(
                text = "字幕内容",
                color = colors.primary,
                fontSize = FoliaType.row,
            )
            Spacer(Modifier.height(4.dp))
            FoliaSegmented(
                options = subtitlePresets.map { it.first },
                selected = styleSettings.subtitleOverlayLayout,
                onSelect = { key -> onSetting(LyricStyleKeys.SUBTITLE_OVERLAY_LAYOUT, key) },
                label = { key -> subtitlePresets.firstOrNull { it.first == key }?.second ?: key },
            )
        }

        // ---- 智能动感 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("智能动感")
        ToggleRow(
            label = "随拍律动",
            checked = visuals.beatReactive,
            onCheckedChange = { on ->
                onSetting(MonetKeys.BEAT_REACTIVE, on.toString())
                // 第一次打开时给一个能看出来的默认强度，否则开关打开却毫无变化。
                if (on && visuals.beatIntensity <= 0f) {
                    onSetting(MonetKeys.BEAT_INTENSITY, "0.6")
                }
            },
        )
        if (visuals.beatReactive) {
            SliderRow(
                label = "律动强度",
                valueText = "${(visuals.beatIntensity * 100).toInt()}%",
                value = visuals.beatIntensity,
                range = 0f..1f,
                onCommit = { onSetting(MonetKeys.BEAT_INTENSITY, it.toString()) },
            )
        }
        Text(
            text = "背景、封面卡与歌词跟着低频上浮、放大。",
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp),
        )

        // ---- 背景 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("背景类型")
        FoliaSegmented(
            options = listOf(MonetBackgroundLayout.HALF_PANE_GRADIENT, MonetBackgroundLayout.FULL_OVERLAY),
            selected = visuals.backgroundLayout,
            onSelect = { layout ->
                onSetting(
                    MonetKeys.BACKGROUND_LAYOUT,
                    if (layout == MonetBackgroundLayout.FULL_OVERLAY) "full" else "half",
                )
            },
            label = { layout ->
                when (layout) {
                    MonetBackgroundLayout.HALF_PANE_GRADIENT -> "莫奈"
                    MonetBackgroundLayout.FULL_OVERLAY -> "整幅"
                }
            },
        )

        Spacer(Modifier.height(FoliaSpacing.sm))
        ToggleRow(
            label = "缓慢漂移",
            checked = visuals.backgroundDriftEnabled,
            onCheckedChange = { onSetting(MonetKeys.BACKGROUND_DRIFT, it.toString()) },
        )
        if (visuals.backgroundDriftEnabled) {
            SliderRow(
                label = "漂移强度",
                valueText = "${(visuals.backgroundDriftStrength * 100).toInt()}%",
                value = visuals.backgroundDriftStrength,
                range = 0f..1f,
                onCommit = { onSetting(MonetKeys.BACKGROUND_DRIFT_STRENGTH, it.toString()) },
            )
        }
        ToggleRow(
            label = "斜纹质感",
            checked = visuals.backgroundStreaksEnabled,
            onCheckedChange = { onSetting(MonetKeys.BACKGROUND_STREAKS, it.toString()) },
        )

        // 自定义背景图：不选就用当前曲目封面。选过的图会被持久授权，重启后仍能读。
        Spacer(Modifier.height(FoliaSpacing.sm))
        val context = LocalContext.current
        val pickImage = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                onSetting(MonetKeys.BACKGROUND_IMAGE, uri.toString())
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "背景图片",
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            FoliaTextButton(
                text = if (visuals.customBackgroundUri == null) "选择图片" else "更换图片",
                onClick = { pickImage.launch(arrayOf("image/*")) },
                color = colors.accent,
            )
            if (visuals.customBackgroundUri != null) {
                Spacer(Modifier.width(FoliaSpacing.xs))
                FoliaTextButton(
                    text = "用封面",
                    onClick = { onSetting(MonetKeys.BACKGROUND_IMAGE, "") },
                    color = colors.textSecondary,
                )
            }
        }

        // ---- 音频可视化 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("音频可视化")
        ToggleRow(
            label = "底部频谱条",
            checked = visuals.showAudioVisualization,
            onCheckedChange = { onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, it.toString()) },
        )

        Spacer(Modifier.height(FoliaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
            FoliaTextButton(
                text = "恢复默认",
                onClick = {
                    onSetting(LyricStyleKeys.STYLE, LyricVisualStyle.MONET.key)
                    onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, "true")
                    onSetting(LyricStyleKeys.CLASSIC_WORD_SPACING, "0.7")
                    onSetting(LyricStyleKeys.CLASSIC_BREATHING_FLOAT, "1")
                    onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, "false")
                    onSetting(LyricStyleKeys.TILT_SPLIT_PROBABILITY, "0.75")
                    onSetting(LyricStyleKeys.TILT_STYLE_PROBABILITY, "0.35")
                    onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, TiltColorScheme.DEFAULT.key)
                    onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, "true")
                    onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, "true")
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, "20")
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, "100")
                    onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, "false")
                    onSetting(LyricStyleKeys.SUBTITLE_OVERLAY_LAYOUT, "translation")
                    onSetting(MonetKeys.LYRIC_FONT_STYLE, MonetLyricFontStyle.SERIF.key)
                    onSetting(MonetKeys.LYRIC_FONT_SCALE, MonetVisuals.DEFAULT.fontScale.toString())
                    onSetting(MonetKeys.SHOW_ROMANIZATION, "true")
                    onSetting(MonetKeys.SHOW_TRANSLATION, "true")
                    onSetting(MonetKeys.WORD_BOUNCE, "true")
                    onSetting(MonetKeys.BEAT_REACTIVE, "false")
                    onSetting(MonetKeys.BEAT_INTENSITY, "0")
                    onSetting(MonetKeys.BACKGROUND_LAYOUT, "half")
                    onSetting(MonetKeys.BACKGROUND_IMAGE, "")
                    onSetting(MonetKeys.BACKGROUND_DRIFT, "true")
                    onSetting(MonetKeys.BACKGROUND_DRIFT_STRENGTH, MonetVisuals.DEFAULT.backgroundDriftStrength.toString())
                    onSetting(MonetKeys.BACKGROUND_STREAKS, "true")
                    onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, "true")
                    onSetting(LyricStyleKeys.TEMPERA_RENDER_SCALE, "global")
                    onSetting(LyricStyleKeys.TEMPERA_RENDER_ANTIALIAS, "global")
                    onSetting(LyricStyleKeys.TEMPERA_CAMERA_INTENSITY, "1")
                    onSetting(LyricStyleKeys.TEMPERA_GLYPH_MOTION, "1")
                    onSetting(LyricStyleKeys.TEMPERA_WHOLE_LINE_LYRICS, "false")
                    onSetting(LyricStyleKeys.TEMPERA_GLYPH_SETTLE_STRETCH, "0.5")
                    onSetting(LyricStyleKeys.TEMPERA_DEPTH_OF_FIELD, "1")
                    onSetting(LyricStyleKeys.TEMPERA_DEPTH_PAN, "1")
                    onSetting(LyricStyleKeys.TEMPERA_GLYPH_DEPTH, "1")
                    onSetting(LyricStyleKeys.TEMPERA_COLOR_MODE, "duo")
                    onSetting(LyricStyleKeys.TEMPERA_SHOW_BLOCKS, "true")
                    onSetting(LyricStyleKeys.TEMPERA_SHOW_DECOR, "true")
                    onSetting(LyricStyleKeys.TEMPERA_SHOW_CORNER_MARKS, "true")
                    onSetting(LyricStyleKeys.TEMPERA_TEXT_INVERSION, "true")
                    onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGES, "")
                    onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGE_DEPTH, "back")
                    onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGE_FREQUENCY, "0.6")
                    onSetting(LyricStyleKeys.TEMPERA_ENABLE_TRANSITIONS, "true")
                    onSetting(LyricStyleKeys.TEMPERA_TEXTURE_RESOLUTION, "1.5")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED, "true")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_TEXTURE_COMPRESSION, "false")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_GRAIN, "0.2")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_CONTRAST, "0")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_RGB_SHIFT, "0")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_VIGNETTE, "0.85")
                    onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_LENS_DISTORTION, "0.3")
                },
                color = colors.textSecondary,
            )
        }
    }
}

/**
 * 带标签与数值的滑条行。拖动时只改本地草稿，抬手才落库——避免把 DataStore 写入
 * 拉到每一帧（拖动一次会写上百次）。
 */
@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    var draft by remember(value) { mutableStateOf(value) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
            )
        }
        FoliaSlider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = range,
            modifier = Modifier.height(32.dp),
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        FoliaToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 歌词样式九宫格（4 列）。视觉沿用 `FoliaSegmented`：选中 `raise` 底 + 主色字，
 * 未选 `fill` 底 + 次要字；补空位让每行等宽。
 */
@Composable
private fun LyricStyleGrid(
    selected: LyricVisualStyle,
    onSelect: (LyricVisualStyle) -> Unit,
) {
    val colors = FoliaTheme.colors
    val columns = 4
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LyricVisualStyle.entries.chunked(columns).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { visual ->
                    val active = visual == selected
                    val background by animateColorAsState(
                        targetValue = if (active) colors.raise else colors.fill,
                        animationSpec = tween(FoliaMotion.fastMs),
                        label = "styleGridBackground",
                    )
                    val foreground by animateColorAsState(
                        targetValue = if (active) colors.primary else colors.textSecondary,
                        animationSpec = tween(FoliaMotion.fastMs),
                        label = "styleGridForeground",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(FoliaControl.segmentItemRadius))
                            .background(background)
                            .foliaClickable { onSelect(visual) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = visual.label,
                            color = foreground,
                            fontSize = FoliaType.row,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
