package dev.folia.player.ui.feature.playerpanel

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.domain.lyrics.beatfx.BEAT_EFFECT_STRENGTH_MAX
import dev.folia.domain.lyrics.beatfx.BeatEffectDef
import dev.folia.domain.lyrics.beatfx.BeatEffectDefs
import dev.folia.domain.lyrics.beatfx.BeatEffectSetting
import dev.folia.domain.lyrics.beatfx.SmartBeatKeys
import dev.folia.domain.lyrics.beatfx.SmartBeatMode
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetAudioStyle
import dev.folia.domain.model.MonetChromeVisibility
import dev.folia.domain.model.MonetPortraitStyle
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.TiltColorScheme
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.lyrics.hanabi.HanabiColorMode
import dev.folia.domain.model.TemperaStyleCodec
import dev.folia.domain.lyrics.cappella.CappellaAvatarSource
import dev.folia.domain.lyrics.cappella.CappellaPackImage
import dev.folia.domain.lyrics.cappella.CappellaStyleCodec
import dev.folia.domain.lyrics.cappella.CappellaTuning
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaGeometryMode
import dev.folia.domain.lyrics.tempera.TemperaColorMode
import dev.folia.domain.lyrics.tempera.TemperaLayerImage
import dev.folia.domain.lyrics.tune.TUNE_REST_POSE
import dev.folia.domain.lyrics.tune.TuneActor
import dev.folia.domain.lyrics.tune.TuneCanvas
import dev.folia.domain.lyrics.tune.TuneCharacter
import dev.folia.domain.lyrics.tune.TuneSceneChoice
import dev.folia.domain.lyrics.tune.TuneStage
import dev.folia.domain.lyrics.tempera.TemperaLayerImageAlign
import dev.folia.domain.lyrics.tempera.TemperaLayerImageDepth
import dev.folia.domain.lyrics.tempera.TemperaLayerImageVerticalAlign
import dev.folia.player.ui.player.lyric.tempera.TemperaImageStore
import dev.folia.player.ui.player.lyric.cappella.CappellaImageRef
import dev.folia.player.ui.player.lyric.cappella.CappellaImageStore
import dev.folia.player.ui.player.lyric.cappella.rememberCappellaImage
import androidx.compose.foundation.layout.fillMaxSize
import kotlin.math.round
import kotlin.math.roundToInt
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSettingsTabs
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.domain.model.SubtitleContentMode
import dev.folia.domain.model.SubtitleKeys
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.lyrics.style.SubtitleLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import java.util.Locale
import kotlin.math.roundToInt

/** 歌词与外观设置弹层的二级页签（入口：控制页两个步进选择层底部的「更多设置」）。 */
enum class LyricSettingsTab(val label: String) {
    STYLE("歌词样式"),
    BACKGROUND("背景"),
    TYPOGRAPHY("排版"),
    SUBTITLE("字幕"),
    MOTION("动感"),
}

/**
 * 歌词与外观设置弹层（对齐 major `VisPlayground` 的二级页签 + 三级分组）：
 *
 * - 二级：顶部 [FoliaSettingsTabs] 五个页签（歌词样式 / 背景 / 排版 / 字幕 / 动感）；
 * - 三级：每个页签内的 [FoliaSettingsGroup] 分组卡片（样式选择与样式参数、背景类型与背景参数、
 *   字体与字幕 / 封面肖像 / 音频可视化、共享字幕层设置、智能动感与动感效果）。
 *
 * 控制页「歌词样式」「背景」两行步进选择层的「更多设置」都落到这里，并按入口指定初始页签；
 * 不再占用面板的歌词页签。写的是通用设置表，改动即时生效、退出重进保留。
 */
@Composable
fun LyricSettingsSheet(
    initialTab: LyricSettingsTab = LyricSettingsTab.STYLE,
    visuals: MonetVisuals,
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    smartBeat: SmartBeatSettings = SmartBeatSettings.DEFAULT,
    subtitle: SubtitleSettings = SubtitleSettings.DEFAULT,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // 横竖屏适配：面板排在安全区（状态栏 / 手势 / 挖孔 / 输入法）之上；
        // 短横屏（如 852×393）横向放宽到 920dp 并吃满高度，避免 560dp 窄卡片只露出两三行。
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            val landscape = maxWidth > maxHeight
            val tight = maxHeight < 480.dp
            LyricSettingsCard(
                initialTab = initialTab,
                visuals = visuals,
                style = style,
                styleSettings = styleSettings,
                onSetting = onSetting,
                onDismiss = onDismiss,
                modifier = modifier
                    .padding(
                        horizontal = FoliaSpacing.md,
                        vertical = if (tight) 8.dp else FoliaSpacing.lg,
                    )
                    .fillMaxWidth(if (landscape) 0.94f else 0.96f)
                    .widthIn(max = if (landscape) 920.dp else 560.dp)
                    .fillMaxHeight(if (tight) 0.96f else 0.88f),
                smartBeat = smartBeat,
                subtitle = subtitle,
            )
        }
    }
}

/** 弹层卡片本体（与 Dialog 解耦，便于预览与截图测试）。 */
@Composable
internal fun LyricSettingsCard(
    initialTab: LyricSettingsTab = LyricSettingsTab.STYLE,
    visuals: MonetVisuals,
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    smartBeat: SmartBeatSettings = SmartBeatSettings.DEFAULT,
    subtitle: SubtitleSettings = SubtitleSettings.DEFAULT,
) {
    val colors = FoliaTheme.colors
    var tabName by rememberSaveable(initialTab) { mutableStateOf(initialTab.name) }
    val activeTab = LyricSettingsTab.entries.firstOrNull { it.name == tabName } ?: LyricSettingsTab.STYLE
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(FoliaRadius.window))
            .background(colors.window)
            .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.window))
            .foliaTap(onClick = {})
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.md),
    ) {
        // ---- 标题栏 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "歌词与外观",
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "改动立即生效，退出重进也保留",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
            FoliaTextButton(
                text = "恢复默认",
                onClick = { resetLyricAppearanceSettings(onSetting) },
                color = colors.textSecondary,
            )
            FoliaIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "关闭歌词与外观设置",
                onClick = onDismiss,
                size = 28.dp,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
        }
        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 二级页签 ----
        FoliaSettingsTabs(
            tabs = LyricSettingsTab.entries.map { it.name to it.label },
            activeId = activeTab.name,
            onSelect = { tabName = it },
        )

        // ---- 三级分组卡片 ----
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = FoliaSpacing.md),
        ) {
            when (activeTab) {
                LyricSettingsTab.STYLE -> StyleSettingsPage(style, styleSettings, visuals, onSetting)
                LyricSettingsTab.BACKGROUND -> BackgroundSettingsPage(visuals, onSetting)
                LyricSettingsTab.TYPOGRAPHY -> TypographySettingsPage(style, styleSettings, visuals, onSetting)
                LyricSettingsTab.SUBTITLE -> SubtitleSettingsPage(subtitle, onSetting)
                LyricSettingsTab.MOTION -> MotionSettingsPage(style, smartBeat, onSetting)
            }
        }
    }
}

/** 样式页签：图片网格选样式 + 当前样式专属参数。 */
@Composable
private fun StyleSettingsPage(
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSettingsGroup(title = "歌词样式", first = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        ) {
            FoliaPictureChoice(
                options = LyricVisualStyle.entries,
                selected = style,
                onSelect = { visual -> onSetting(LyricStyleKeys.STYLE, visual.key) },
                label = { visual -> visual.label },
                columns = 3,
                preview = { visual -> LyricStylePicture(visual) },
            )
            Text(
                text = style.hint,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(top = FoliaSpacing.sm),
            )
        }
    }
    FoliaSettingsGroup(title = "${style.label} · 参数") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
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
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "排版模式", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = listOf(false, true),
                    selected = styleSettings.classicLegacyLayout,
                    onSelect = { legacy -> onSetting(LyricStyleKeys.CLASSIC_LEGACY_LAYOUT, legacy.toString()) },
                    label = { legacy -> if (legacy) "旧版" else "自适应" },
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
                    label = "图形辉光",
                    valueText = String.format("%.2f", styleSettings.lumiereBloom),
                    value = styleSettings.lumiereBloom,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_BLOOM, it.toString()) },
                )
                SliderRow(
                    label = "文字辉光",
                    valueText = String.format("%.2f", styleSettings.lumiereTextBloom),
                    value = styleSettings.lumiereTextBloom,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.LUMIERE_TEXT_BLOOM, it.toString()) },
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

            LyricVisualStyle.DIORAMA -> {
                // 顺序严格对齐上游 settingsPanels.tsx 的 DIORAMA_GROUP（vis-diorama）。
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "镜头速度",
                    valueText = String.format("%.2fx", styleSettings.dioramaCameraSpeed),
                    value = styleSettings.dioramaCameraSpeed,
                    range = 0.55f..1.85f,
                    steps = 26,
                    onCommit = { onSetting(LyricStyleKeys.DIORAMA_CAMERA_SPEED, it.toString()) },
                )
                SliderRow(
                    label = "运动幅度",
                    valueText = String.format("%.2fx", styleSettings.dioramaMotionAmount),
                    value = styleSettings.dioramaMotionAmount,
                    range = 0.4f..1.6f,
                    steps = 24,
                    onCommit = { onSetting(LyricStyleKeys.DIORAMA_MOTION_AMOUNT, it.toString()) },
                )
                SliderRow(
                    label = "点云音频响应",
                    valueText = "${(styleSettings.dioramaAudioReactivity * 100).toInt()}%",
                    value = styleSettings.dioramaAudioReactivity,
                    range = 0f..1.5f,
                    steps = 30,
                    onCommit = { onSetting(LyricStyleKeys.DIORAMA_AUDIO_REACTIVITY, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                // 三个相互独立、可叠加的跟唱效果，各自「开关 + 强度」；灵魂出窍多一个「当前字出窍」子开关。
                DioramaEffectRow(
                    label = "普通辉光跟唱",
                    enabled = styleSettings.dioramaGlowEnabled,
                    intensity = styleSettings.dioramaGlowIntensity,
                    onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_GLOW_ENABLED, it.toString()) },
                    onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_GLOW_INTENSITY, it.toString()) },
                )
                DioramaEffectRow(
                    label = "灵魂出窍跟唱",
                    enabled = styleSettings.dioramaSoulEnabled,
                    intensity = styleSettings.dioramaSoulIntensity,
                    onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_SOUL_ENABLED, it.toString()) },
                    onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_SOUL_INTENSITY, it.toString()) },
                    subEffect = Triple(
                        "当前字出窍",
                        styleSettings.dioramaSoulActiveEnabled,
                    ) { onSetting(LyricStyleKeys.DIORAMA_SOUL_ACTIVE_ENABLED, it.toString()) },
                )
                DioramaEffectRow(
                    label = "渐变跟唱",
                    enabled = styleSettings.dioramaGradientEnabled,
                    intensity = styleSettings.dioramaGradientIntensity,
                    onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_GRADIENT_ENABLED, it.toString()) },
                    onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_GRADIENT_INTENSITY, it.toString()) },
                )
                ToggleRow(
                    label = "关键字着色",
                    checked = styleSettings.dioramaKeywordColoringEnabled,
                    onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED, it.toString()) },
                )

                DioramaFoldRow(
                    label = "点云几何",
                    checked = styleSettings.dioramaGeometryEnabled,
                    onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED, it.toString()) },
                ) {
                    // 整体互斥的形态：每行点云 / 一条长廊通道。
                    Text(
                        text = "几何形态",
                        color = colors.primary,
                        fontSize = FoliaType.row,
                    )
                    FoliaSegmented(
                        options = DioramaGeometryMode.entries.toList(),
                        selected = styleSettings.dioramaGeometryMode,
                        onSelect = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_MODE, it.key) },
                        label = { it.label },
                        enabled = styleSettings.dioramaGeometryEnabled,
                    )
                    // 四族只在「点云」形态下生效（上游 Reveal when mode === 'clouds'）。
                    if (styleSettings.dioramaGeometryMode == DioramaGeometryMode.CLOUDS) {
                        ToggleRow(
                            label = "点云立方体",
                            checked = styleSettings.dioramaGeometryStrands,
                            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_STRANDS, it.toString()) },
                            enabled = styleSettings.dioramaGeometryEnabled,
                        )
                        ToggleRow(
                            label = "点云圆柱体",
                            checked = styleSettings.dioramaGeometryBlobs,
                            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_BLOBS, it.toString()) },
                            enabled = styleSettings.dioramaGeometryEnabled,
                        )
                        ToggleRow(
                            label = "三角晶体",
                            checked = styleSettings.dioramaGeometryRibbons,
                            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RIBBONS, it.toString()) },
                            enabled = styleSettings.dioramaGeometryEnabled,
                        )
                        ToggleRow(
                            label = "点云圆环",
                            checked = styleSettings.dioramaGeometryRings,
                            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RINGS, it.toString()) },
                            enabled = styleSettings.dioramaGeometryEnabled,
                        )
                    }
                    SliderRow(
                        label = "点云密度",
                        valueText = "${styleSettings.dioramaParticleDensity}",
                        value = styleSettings.dioramaParticleDensity.toFloat(),
                        range = DioramaConst.PARTICLE_DENSITY_MIN.toFloat()..DioramaConst.PARTICLE_DENSITY_MAX.toFloat(),
                        steps = (DioramaConst.PARTICLE_DENSITY_MAX - DioramaConst.PARTICLE_DENSITY_MIN) / DioramaConst.PARTICLE_DENSITY_STEP - 1,
                        enabled = styleSettings.dioramaGeometryEnabled,
                        onCommit = { onSetting(LyricStyleKeys.DIORAMA_PARTICLE_DENSITY, it.roundToInt().toString()) },
                    )
                    SliderRow(
                        label = "点云整体体积",
                        valueText = String.format("%.2fx", styleSettings.dioramaParticleScale),
                        value = styleSettings.dioramaParticleScale,
                        range = DioramaConst.PARTICLE_SCALE_MIN.toFloat()..DioramaConst.PARTICLE_SCALE_MAX.toFloat(),
                        steps = round((DioramaConst.PARTICLE_SCALE_MAX - DioramaConst.PARTICLE_SCALE_MIN) / DioramaConst.PARTICLE_SCALE_STEP).toInt() - 1,
                        enabled = styleSettings.dioramaGeometryEnabled,
                        onCommit = { onSetting(LyricStyleKeys.DIORAMA_PARTICLE_SCALE, it.toString()) },
                    )
                    ToggleRow(
                        label = "点云整体辉光",
                        checked = styleSettings.dioramaParticleGlowEnabled,
                        onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_PARTICLE_GLOW_ENABLED, it.toString()) },
                        enabled = styleSettings.dioramaGeometryEnabled,
                    )
                    if (styleSettings.dioramaParticleGlowEnabled) {
                        SliderRow(
                            label = "辉光强度",
                            valueText = "${(styleSettings.dioramaParticleGlowIntensity * 100).toInt()}%",
                            value = styleSettings.dioramaParticleGlowIntensity,
                            range = DioramaConst.PARTICLE_GLOW_INTENSITY_MIN.toFloat()..DioramaConst.PARTICLE_GLOW_INTENSITY_MAX.toFloat(),
                            steps = round((DioramaConst.PARTICLE_GLOW_INTENSITY_MAX - DioramaConst.PARTICLE_GLOW_INTENSITY_MIN) / DioramaConst.PARTICLE_GLOW_INTENSITY_STEP).toInt() - 1,
                            enabled = styleSettings.dioramaGeometryEnabled,
                            onCommit = { onSetting(LyricStyleKeys.DIORAMA_PARTICLE_GLOW_INTENSITY, it.toString()) },
                        )
                    }
                }

                DioramaFoldRow(
                    label = "背景粒子",
                    checked = styleSettings.dioramaShowParticles,
                    onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_SHOW_PARTICLES, it.toString()) },
                ) {
                    SliderRow(
                        label = "圆周密度",
                        valueText = "${styleSettings.dioramaBackgroundParticleCircumference}",
                        value = styleSettings.dioramaBackgroundParticleCircumference.toFloat(),
                        range = DioramaConst.MOTE_CIRCUMFERENCE_MIN.toFloat()..DioramaConst.MOTE_CIRCUMFERENCE_MAX.toFloat(),
                        steps = (DioramaConst.MOTE_CIRCUMFERENCE_MAX - DioramaConst.MOTE_CIRCUMFERENCE_MIN) / DioramaConst.MOTE_CIRCUMFERENCE_STEP - 1,
                        enabled = styleSettings.dioramaShowParticles,
                        onCommit = { onSetting(LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE, it.roundToInt().toString()) },
                    )
                    SliderRow(
                        label = "径向密度",
                        valueText = "${styleSettings.dioramaBackgroundParticleRadial}",
                        value = styleSettings.dioramaBackgroundParticleRadial.toFloat(),
                        range = DioramaConst.MOTE_RADIAL_MIN.toFloat()..DioramaConst.MOTE_RADIAL_MAX.toFloat(),
                        steps = DioramaConst.MOTE_RADIAL_MAX - DioramaConst.MOTE_RADIAL_MIN - 1,
                        enabled = styleSettings.dioramaShowParticles,
                        onCommit = { onSetting(LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_RADIAL, it.roundToInt().toString()) },
                    )
                }

                // 上游 DIORAMA_RENDER_GROUP：分辨率与抗锯齿覆盖（与 TEMPERA 同构）。
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(
                    text = "分辨率与抗锯齿覆盖",
                    color = colors.primary,
                    fontSize = FoliaType.row,
                )
                FoliaSegmented(
                    options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
                    selected = styleSettings.dioramaRenderScale,
                    onSelect = { onSetting(LyricStyleKeys.DIORAMA_RENDER_SCALE, it) },
                    label = { if (it == "global") "跟随全局" else "${it}×" },
                )
                FoliaSegmented(
                    options = listOf("global", "on", "off"),
                    selected = styleSettings.dioramaRenderAntialias,
                    onSelect = { onSetting(LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS, it) },
                    label = { when (it) {
                        "on" -> "抗锯齿开"
                        "off" -> "抗锯齿关"
                        else -> "跟随全局"
                    } },
                )
            }


            LyricVisualStyle.TUNE -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "场景", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = TuneSceneChoice.entries,
                    selected = styleSettings.tuneScene,
                    onSelect = { onSetting(LyricStyleKeys.TUNE_SCENE, it.key) },
                    label = { it.label },
                )
                Text(
                    text = "「自动」按歌曲挑场景；选定一个以后每首歌都用它。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "关键字着色",
                    checked = styleSettings.tuneKeywordColors,
                    onCheckedChange = { onSetting(LyricStyleKeys.TUNE_KEYWORD_COLORS, it.toString()) },
                )
                Text(
                    text = "主题里的关键字在歌词横幅上各用自己的颜色；关掉后和别的字一样是墨色。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(FoliaSpacing.md))
                Text(text = "角色与场景装饰", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                TuneCharacterGrid(
                    selected = styleSettings.tuneCharacter,
                    onSelect = { onSetting(LyricStyleKeys.TUNE_CHARACTER, it.id) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                val uriHandler = LocalUriHandler.current
                Text(
                    text = "像素歌词用的是基于 Fusion Pixel Font 的子集（合并了 Ark Pixel、Galmuri、BoutiqueBitmap9x9），按 SIL Open Font License 1.1 授权。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                )
                FoliaTextButton(
                    text = "字体主页",
                    onClick = { uriHandler.openUri("https://github.com/TakWolf/fusion-pixel-font") },
                    color = colors.accent,
                )
            }

            LyricVisualStyle.HANABI -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "配色", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = HanabiColorMode.entries,
                    selected = styleSettings.hanabiColorMode,
                    onSelect = { mode -> onSetting(LyricStyleKeys.HANABI_COLOR_MODE, mode.key) },
                    label = { mode ->
                        when (mode) {
                            HanabiColorMode.MIXED -> "混合"
                            HanabiColorMode.VIVID -> "鲜艳"
                            HanabiColorMode.THEME -> "主题"
                        }
                    },
                )
                SliderRow(
                    label = "火花数量",
                    valueText = String.format("%.2f", styleSettings.hanabiSparkAmount),
                    value = styleSettings.hanabiSparkAmount,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_SPARK_AMOUNT, it.toString()) },
                )
                SliderRow(
                    label = "烟花辉光",
                    valueText = String.format("%.2f", styleSettings.hanabiGlow),
                    value = styleSettings.hanabiGlow,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_GLOW, it.toString()) },
                )
                SliderRow(
                    label = "副歌辉光",
                    valueText = String.format("%.2f", styleSettings.hanabiChorusBloom),
                    value = styleSettings.hanabiChorusBloom,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_CHORUS_BLOOM, it.toString()) },
                )
                SliderRow(
                    label = "整体辉光",
                    valueText = String.format("%.2f", styleSettings.hanabiBloom),
                    value = styleSettings.hanabiBloom,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_BLOOM, it.toString()) },
                )
                ToggleRow(
                    label = "升空尾迹",
                    checked = styleSettings.hanabiLaunches,
                    onCheckedChange = { onSetting(LyricStyleKeys.HANABI_LAUNCHES, it.toString()) },
                )
                SliderRow(
                    label = "夜空",
                    valueText = String.format("%.2f", styleSettings.hanabiSky),
                    value = styleSettings.hanabiSky,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_SKY, it.toString()) },
                )
                SliderRow(
                    label = "上升",
                    valueText = String.format("%.2f", styleSettings.hanabiRiseSpeed),
                    value = styleSettings.hanabiRiseSpeed,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_RISE_SPEED, it.toString()) },
                )
                SliderRow(
                    label = "旋转",
                    valueText = String.format("%.2f", styleSettings.hanabiSpin),
                    value = styleSettings.hanabiSpin,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_SPIN, it.toString()) },
                )
                SliderRow(
                    label = "环境火星",
                    valueText = String.format("%.2f", styleSettings.hanabiAmbient),
                    value = styleSettings.hanabiAmbient,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_AMBIENT, it.toString()) },
                )
                ToggleRow(
                    label = "画框",
                    checked = styleSettings.hanabiOverlayFrame,
                    onCheckedChange = { onSetting(LyricStyleKeys.HANABI_OVERLAY_FRAME, it.toString()) },
                )
                ToggleRow(
                    label = "仅显示歌词文字",
                    checked = styleSettings.hanabiTextOnly,
                    onCheckedChange = { onSetting(LyricStyleKeys.HANABI_TEXT_ONLY, it.toString()) },
                )
                SliderRow(
                    label = "文字动作",
                    valueText = String.format("%.2f", styleSettings.hanabiTextMotion),
                    value = styleSettings.hanabiTextMotion,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_TEXT_MOTION, it.toString()) },
                )
                SliderRow(
                    label = "字底色块",
                    valueText = String.format("%.2f", styleSettings.hanabiBlockOpacity),
                    value = styleSettings.hanabiBlockOpacity,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_BLOCK_OPACITY, it.toString()) },
                )
                SliderRow(
                    label = "PV 拼贴",
                    valueText = String.format("%.2f", styleSettings.hanabiCollage),
                    value = styleSettings.hanabiCollage,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_COLLAGE, it.toString()) },
                )
                SliderRow(
                    label = "MG 装饰件",
                    valueText = String.format("%.2f", styleSettings.hanabiOrnamentAmount),
                    value = styleSettings.hanabiOrnamentAmount,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.HANABI_ORNAMENT_AMOUNT, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "画质", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = listOf("", "full", "balanced", "low"),
                    selected = styleSettings.hanabiRenderQuality,
                    onSelect = { key -> onSetting(LyricStyleKeys.HANABI_RENDER_QUALITY, key) },
                    label = { key ->
                        when (key) {
                            "full" -> "全分辨率"
                            "balanced" -> "均衡"
                            "low" -> "省电"
                            else -> "跟随性能"
                        }
                    },
                )
            }

            LyricVisualStyle.SONNET -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "镜头运动强度",
                    valueText = String.format("%.2f", styleSettings.sonnetCameraIntensity),
                    value = styleSettings.sonnetCameraIntensity,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.SONNET_CAMERA_INTENSITY, it.toString()) },
                )
                SliderRow(
                    label = "文字动势",
                    valueText = String.format("%.2f", styleSettings.sonnetTypographyMotion),
                    value = styleSettings.sonnetTypographyMotion,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.SONNET_TYPOGRAPHY_MOTION, it.toString()) },
                )
                SliderRow(
                    label = "背景短线密度",
                    valueText = String.format("%.2f", styleSettings.sonnetMgDensity),
                    value = styleSettings.sonnetMgDensity,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.SONNET_MG_DENSITY, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "外层边框", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = listOf("none", "frame", "full"),
                    selected = styleSettings.sonnetOuterFrameMode,
                    onSelect = { mode -> onSetting(LyricStyleKeys.SONNET_OUTER_FRAME_MODE, mode) },
                    label = { mode ->
                        when (mode) {
                            "none" -> "完全隐藏"
                            "frame" -> "仅显示框架"
                            else -> "完全显示"
                        }
                    },
                )
                ToggleRow(
                    label = "仅显示文字",
                    checked = styleSettings.sonnetShowOnlyText,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_ONLY_TEXT, it.toString()) },
                )
                ToggleRow(
                    label = "轨迹线",
                    checked = styleSettings.sonnetShowGuide,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_GUIDE, it.toString()) },
                )
                ToggleRow(
                    label = "主场景",
                    checked = styleSettings.sonnetShowBackgroundMg,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_MG, it.toString()) },
                )
                ToggleRow(
                    label = "文字浮标",
                    checked = styleSettings.sonnetShowFixedGeo,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_FIXED_GEO, it.toString()) },
                )
                ToggleRow(
                    label = "巨型装饰镂空文字",
                    checked = styleSettings.sonnetShowGiantDecorativeText,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_GIANT_DECORATIVE_TEXT, it.toString()) },
                )
                ToggleRow(
                    label = "背景装饰",
                    checked = styleSettings.sonnetShowBackgroundDecor,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_DECOR, it.toString()) },
                )
                ToggleRow(
                    label = "场景转场",
                    checked = styleSettings.sonnetEnableTransitions,
                    onCheckedChange = { onSetting(LyricStyleKeys.SONNET_ENABLE_TRANSITIONS, it.toString()) },
                )
            }

            LyricVisualStyle.CAPPELLA -> {
                CappellaTuningSection(
                    styleSettings = styleSettings,
                    onSetting = onSetting,
                )
            }

            LyricVisualStyle.MIRO -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "雾笺 · 雪夜街道",
                    checked = styleSettings.miroSnowNight,
                    onCheckedChange = { checked ->
                        if (checked) {
                            // 上游合并补丁：打开雪夜同时关闭背景透明。
                            onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                            onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "true")
                        } else {
                            onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                        }
                    },
                )
                Text(
                    text = "用轻量版雾笺街景和飘雪替换纸面。与背景透明互斥，播放页透明时透出桌面。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "主歌词与译文互换",
                    checked = styleSettings.miroSwapTranslation,
                    onCheckedChange = {
                        onSetting(LyricStyleKeys.MIRO_SWAP_TRANSLATION, it.toString())
                    },
                )
                Text(
                    text = "逐笔书写译文，原文放在下方。没有译文的行照常书写原文。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "背景透明",
                    checked = styleSettings.miroTransparent,
                    onCheckedChange = { checked ->
                        if (checked) {
                            // 上游 normalize：透明与雪夜互斥，打开透明同时关掉雪夜。
                            onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                            onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "true")
                        } else {
                            onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                        }
                    },
                )
                Text(
                    text = "隐藏米偌的纸面和波纹，显示所选背景。播放页透明时透出桌面。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "关键字着色",
                    checked = styleSettings.miroKeywordColors,
                    onCheckedChange = {
                        onSetting(LyricStyleKeys.MIRO_KEYWORD_COLORS, it.toString())
                    },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "主题色占比",
                    valueText = "${(styleSettings.miroThemeColorMix * 100).roundToInt()}%",
                    value = styleSettings.miroThemeColorMix,
                    range = 0f..1f,
                    enabled = !styleSettings.miroSnowNight,
                    steps = 99,
                    onCommit = { onSetting(LyricStyleKeys.MIRO_THEME_COLOR_MIX, it.toString()) },
                )
                Text(
                    text = "0% 使用米偌原色，100% 让纸面、波纹、歌词和字幕跟随主题。",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            LyricVisualStyle.PENDOLO -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "轮盘水平位置 (0 = 左边缘)",
                    valueText = String.format("%.2f", styleSettings.pendoloWheelCenterX),
                    value = styleSettings.pendoloWheelCenterX,
                    range = -0.2f..0.4f,
                    onCommit = { onSetting(LyricStyleKeys.PENDOLO_WHEEL_CENTER_X, it.toString()) },
                )
                SliderRow(
                    label = "轮盘半径",
                    valueText = String.format("%.2f", styleSettings.pendoloArcRadius),
                    value = styleSettings.pendoloArcRadius,
                    range = 0.25f..0.8f,
                    onCommit = { onSetting(LyricStyleKeys.PENDOLO_ARC_RADIUS, it.toString()) },
                )
                SliderRow(
                    label = "弧度角度",
                    valueText = "${styleSettings.pendoloArcAngleDeg.roundToInt()}°",
                    value = styleSettings.pendoloArcAngleDeg,
                    range = 40f..160f,
                    onCommit = { onSetting(LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG, it.toString()) },
                )
                SliderRow(
                    label = "擒纵咬合力度",
                    valueText = String.format("%.1fx", styleSettings.pendoloTickSnappiness),
                    value = styleSettings.pendoloTickSnappiness,
                    range = 0.5f..2f,
                    onCommit = { onSetting(LyricStyleKeys.PENDOLO_TICK_SNAPPINESS, it.toString()) },
                )
            }

            else -> Unit
        }
        }
    }
}

/** 背景页签：背景类型 + 背景参数（含自定义背景图）。 */
@Composable
private fun BackgroundSettingsPage(
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSettingsGroup(title = "背景类型", first = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        ) {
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
        }
    }
    FoliaSettingsGroup(title = "背景参数") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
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
        SliderRow(
            label = "背景模糊",
            valueText = "${visuals.backgroundBlurPx.roundToInt()} px",
            value = visuals.backgroundBlurPx,
            range = 0f..60f,
            onCommit = { onSetting(MonetKeys.BACKGROUND_BLUR, it.toString()) },
        )
        SliderRow(
            label = "图片叠加",
            valueText = "${(visuals.backgroundOverlayOpacity * 100).roundToInt()}%",
            value = visuals.backgroundOverlayOpacity,
            range = 0f..1f,
            onCommit = { onSetting(MonetKeys.BACKGROUND_OVERLAY_OPACITY, it.toString()) },
        )
        SliderRow(
            label = "灰度",
            valueText = "${(visuals.backgroundGrayscale * 100).roundToInt()}%",
            value = visuals.backgroundGrayscale,
            range = 0f..1f,
            onCommit = { onSetting(MonetKeys.BACKGROUND_GRAYSCALE, it.toString()) },
        )
        SliderRow(
            label = "饱和度",
            valueText = String.format("%.2f", visuals.backgroundSaturation),
            value = visuals.backgroundSaturation,
            range = 0f..2f,
            onCommit = { onSetting(MonetKeys.BACKGROUND_SATURATION, it.toString()) },
        )
        SliderRow(
            label = "主题洗色",
            valueText = "${(visuals.backgroundWash * 100).roundToInt()}%",
            value = visuals.backgroundWash,
            range = 0f..1f,
            onCommit = { onSetting(MonetKeys.BACKGROUND_WASH, it.toString()) },
        )
        if (visuals.backgroundLayout == MonetBackgroundLayout.HALF_PANE_GRADIENT) {
            SliderRow(
                label = "半屏偏移",
                valueText = "${visuals.backgroundHalfPaneOffsetX.roundToInt()}%",
                value = visuals.backgroundHalfPaneOffsetX,
                range = -40f..40f,
                onCommit = { onSetting(MonetKeys.BACKGROUND_HALF_PANE_OFFSET_X, it.toString()) },
            )
        }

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
        }
    }
}

/** 排版页签：字体 / 字号 / 字幕 / 显示开关 / 肖像 / 底部频谱条。 */
@Composable
private fun TypographySettingsPage(
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSettingsGroup(title = "字体与字幕", first = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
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
            range = if (style == LyricVisualStyle.MONET) 0.7f..1.5f else 0.7f..1.9f,
            onCommit = { onSetting(MonetKeys.LYRIC_FONT_SCALE, it.toString()) },
        )

        if (style == LyricVisualStyle.MONET) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            ToggleRow(
                label = "左右镜像",
                checked = visuals.mirrorLayout,
                onCheckedChange = { onSetting(MonetKeys.MIRROR_LAYOUT, it.toString()) },
            )
            ToggleRow(
                label = "关键词着色",
                checked = visuals.keywordColoringEnabled,
                onCheckedChange = { onSetting(MonetKeys.KEYWORD_COLORING, it.toString()) },
            )
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(text = "描述胶囊", color = colors.primary, fontSize = FoliaType.row)
            Spacer(Modifier.height(4.dp))
            FoliaSegmented(
                options = MonetChromeVisibility.entries,
                selected = visuals.descriptionVisibility,
                onSelect = { onSetting(MonetKeys.DESCRIPTION_VISIBILITY, it.key) },
                label = { visibility ->
                    when (visibility) {
                        MonetChromeVisibility.AUTO -> "自动"
                        MonetChromeVisibility.ALWAYS -> "常显"
                        MonetChromeVisibility.HIDDEN -> "隐藏"
                    }
                },
            )
            if (visuals.descriptionVisibility != MonetChromeVisibility.HIDDEN) {
                Spacer(Modifier.height(FoliaSpacing.sm))
                FoliaTextField(
                    value = visuals.customDescription,
                    onValueChange = { value ->
                        onSetting(MonetKeys.CUSTOM_DESCRIPTION, value.take(MonetVisuals.CUSTOM_DESCRIPTION_MAX_LENGTH))
                    },
                    placeholder = "留空则显示主题名",
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        ToggleRow(
            label = "显示罗马音",
            checked = visuals.showRomanization,
            onCheckedChange = { checked ->
                onSetting(MonetKeys.SHOW_ROMANIZATION, checked.toString())
                onSetting(
                    SubtitleKeys.CONTENT_MODE,
                    SubtitleContentMode.of(
                        showsTranslation = visuals.showTranslation,
                        showsRomanization = checked,
                    ).key,
                )
            },
        )
        ToggleRow(
            label = "显示翻译",
            checked = visuals.showTranslation,
            onCheckedChange = { checked ->
                onSetting(MonetKeys.SHOW_TRANSLATION, checked.toString())
                onSetting(
                    SubtitleKeys.CONTENT_MODE,
                    SubtitleContentMode.of(
                        showsTranslation = checked,
                        showsRomanization = visuals.showRomanization,
                    ).key,
                )
            },
        )

        }
    }
    if (style == LyricVisualStyle.MONET) {
        FoliaSettingsGroup(title = "封面肖像") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
            ToggleRow(
                label = "显示肖像",
                checked = visuals.portraitSource != dev.folia.domain.model.MonetPortraitSource.NONE,
                onCheckedChange = { shown ->
                    onSetting(MonetKeys.PORTRAIT_SOURCE, if (shown) "cover" else "none")
                },
            )
            if (visuals.portraitSource != dev.folia.domain.model.MonetPortraitSource.NONE) {
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "肖像框形", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = MonetPortraitStyle.entries,
                    selected = visuals.portraitStyle,
                    onSelect = { portraitStyle -> onSetting(MonetKeys.PORTRAIT_STYLE, portraitStyle.key) },
                    label = { portraitStyle ->
                        when (portraitStyle) {
                            MonetPortraitStyle.SQUARE -> "方形"
                            MonetPortraitStyle.RECTANGULAR -> "竖版"
                        }
                    },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                Text(text = "拖动挂条", color = colors.primary, fontSize = FoliaType.row)
                Spacer(Modifier.height(4.dp))
                FoliaSegmented(
                    options = MonetChromeVisibility.entries,
                    selected = visuals.portraitHangerVisibility,
                    onSelect = { onSetting(MonetKeys.PORTRAIT_HANGER_VISIBILITY, it.key) },
                    label = { visibility ->
                        when (visibility) {
                            MonetChromeVisibility.AUTO -> "自动"
                            MonetChromeVisibility.ALWAYS -> "常显"
                            MonetChromeVisibility.HIDDEN -> "隐藏"
                        }
                    },
                )
            }
            }
        }
    }
    FoliaSettingsGroup(title = "音频可视化") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
        ToggleRow(
            label = "底部频谱条",
            checked = visuals.showAudioVisualization,
            onCheckedChange = { onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, it.toString()) },
        )
        if (visuals.showAudioVisualization) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            FoliaSegmented(
                options = MonetAudioStyle.entries,
                selected = visuals.audioStyle,
                onSelect = { audioStyle -> onSetting(MonetKeys.AUDIO_STYLE, audioStyle.key) },
                label = { audioStyle ->
                    when (audioStyle) {
                        MonetAudioStyle.BAR -> "柱状"
                        MonetAudioStyle.LINE -> "线形"
                    }
                },
            )
        }
        }
    }
}

/**
 * 字幕页签（对齐上游 `SubtitleSettingsSurfaceView` + `SubtitleOverlayRowsSetting`）：
 * 隐藏总开关 → 底部字幕行数（单行 / 双行 / 三行）与逐行内容 → 「没有时预览后续歌词」→
 * 透明度（0.2–1，步进 0.05）→ 字幕背景 → 下一句模糊 → 字幕缩放（0.85–1.4）→ 副字幕内容档。
 *
 * 所有行都是 `ui/kit` 的设置行（`FoliaSettingRow` / `FoliaSettingBlock`）+ `FoliaToggle` /
 * `FoliaSelect` / `FoliaSegmented` / `FoliaSlider`，与上游设置页同一套控件与字体 token，
 * 页面里不再自己拼一套开关行 / 滑条行。
 *
 * 写的是全局设置键：播放页共享底部字幕层（流光 / 倾诉 / 云阶 / 心象 / 回环 / 群唱 / 浮名）
 * 从这里取值；副字幕内容档同时同步旧的翻译 / 罗马音开关，莫奈 / 静止的行内副字幕跟着变。
 */
@Composable
private fun SubtitleSettingsPage(
    subtitle: SubtitleSettings,
    onSetting: (String, String) -> Unit,
) {
    val layoutRaw = subtitle.effectiveLayout
    val layout = SubtitleLayout.parse(layoutRaw)
    val rows = layout.rows
    val count = rows.size
    val singleOptions = listOf(
        FoliaSelectOption("current", "当前句"),
        FoliaSelectOption("translation", "翻译"),
        FoliaSelectOption("romanization", "罗马音"),
    )
    val followOptions = listOf(
        FoliaSelectOption("next", "下一句"),
        FoliaSelectOption("translation", "翻译"),
        FoliaSelectOption("romanization", "罗马音"),
    )
    FoliaSettingsGroup(title = "字幕", first = true) {
        FoliaSettingRow(
            title = "隐藏底部字幕层",
            subtitle = "不影响使用独立字幕的动画模式。",
            first = true,
            trailing = {
                FoliaToggle(
                    checked = subtitle.hidden,
                    onCheckedChange = { onSetting(SubtitleKeys.HIDDEN, it.toString()) },
                )
            },
        )
        if (!subtitle.hidden) {
            FoliaSettingBlock(
                title = "底部字幕行数",
                subtitle = "第一行可选当前句、翻译或罗马音，后面每行可选下一句、翻译或罗马音。" +
                    "第一行不选当前句，就不显示这一句的原文。",
            ) {
                FoliaSegmented(
                    options = listOf(1, 2, 3),
                    selected = count,
                    onSelect = { next -> onSetting(SubtitleKeys.LAYOUT, SubtitleLayout.withRowCount(layoutRaw, next)) },
                    label = { n ->
                        when (n) {
                            1 -> "单行"
                            2 -> "双行"
                            else -> "三行"
                        }
                    },
                )
            }
            FoliaSettingRow(
                title = "第一行",
                sub = true,
                trailing = {
                    FoliaSelect(
                        value = rows.firstOrNull()?.source ?: SubtitleLayout.Row.CURRENT.source,
                        options = singleOptions,
                        modifier = Modifier.width(FoliaControl.selectMinWidth),
                        onSelect = { key ->
                            SubtitleLayout.Row.fromSource(key)?.let { row ->
                                onSetting(SubtitleKeys.LAYOUT, SubtitleLayout.withRow(layoutRaw, 0, row))
                            }
                        },
                        contentDescription = "第一行字幕内容",
                    )
                },
            )
            if (count >= 2) {
                FoliaSettingRow(
                    title = "第二行",
                    sub = true,
                    trailing = {
                        FoliaSelect(
                            value = rows.getOrNull(1)?.source ?: SubtitleLayout.Row.NEXT.source,
                            options = followOptions,
                            modifier = Modifier.width(FoliaControl.selectMinWidth),
                            onSelect = { key ->
                                SubtitleLayout.Row.fromSource(key)?.let { row ->
                                    onSetting(SubtitleKeys.LAYOUT, SubtitleLayout.withRow(layoutRaw, 1, row))
                                }
                            },
                            contentDescription = "第二行字幕内容",
                        )
                    },
                )
            }
            if (count == 3) {
                FoliaSettingRow(
                    title = "第三行",
                    sub = true,
                    trailing = {
                        FoliaSelect(
                            value = rows.getOrNull(2)?.source ?: SubtitleLayout.Row.NEXT.source,
                            options = followOptions,
                            modifier = Modifier.width(FoliaControl.selectMinWidth),
                            onSelect = { key ->
                                SubtitleLayout.Row.fromSource(key)?.let { row ->
                                    onSetting(SubtitleKeys.LAYOUT, SubtitleLayout.withRow(layoutRaw, 2, row))
                                }
                            },
                            contentDescription = "第三行字幕内容",
                        )
                    },
                )
            }
            if (rows.firstOrNull() != SubtitleLayout.Row.CURRENT) {
                FoliaSettingRow(
                    title = "没有时预览后续歌词",
                    subtitle = "这一句没有所选的内容时，改为显示接下来的歌词。关闭后只在有所选内容时显示字幕。",
                    sub = true,
                    trailing = {
                        FoliaToggle(
                            checked = layout.previewsUpcoming,
                            onCheckedChange = {
                                onSetting(SubtitleKeys.LAYOUT, SubtitleLayout.withUpcomingPreview(layoutRaw, it))
                            },
                        )
                    },
                )
            }
            SubtitleSliderBlock(
                title = "字幕透明度",
                value = subtitle.opacity,
                range = SubtitleKeys.MIN_OPACITY..SubtitleKeys.MAX_OPACITY,
                step = SubtitleKeys.OPACITY_STEP,
                onCommit = { onSetting(SubtitleKeys.OPACITY, String.format(Locale.US, "%.2f", it)) },
            )
            FoliaSettingRow(
                title = "字幕背景",
                subtitle = "为底部字幕添加主题自适应的柔和扩散光晕，提高复杂画面中的可读性。",
                trailing = {
                    FoliaToggle(
                        checked = subtitle.background,
                        onCheckedChange = { onSetting(SubtitleKeys.BACKGROUND, it.toString()) },
                    )
                },
            )
            FoliaSettingRow(
                title = "下一句歌词添加模糊效果",
                trailing = {
                    FoliaToggle(
                        checked = subtitle.upcomingBlur,
                        onCheckedChange = { onSetting(SubtitleKeys.UPCOMING_BLUR, it.toString()) },
                    )
                },
            )
        }
        SubtitleSliderBlock(
            title = "字幕缩放",
            value = subtitle.fontScale,
            range = SubtitleKeys.MIN_FONT_SCALE..SubtitleKeys.MAX_FONT_SCALE,
            step = SubtitleKeys.FONT_SCALE_STEP,
            onCommit = { onSetting(SubtitleKeys.FONT_SCALE, String.format(Locale.US, "%.2f", it)) },
        )
        FoliaSettingBlock(
            title = "副字幕内容",
            subtitle = "莫奈、时计、Lattice 和静止排进自己版面的副字幕，以及顶部和声字幕显示什么。" +
                "底部字幕按上面的行数和每行内容显示。",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                FoliaSelect(
                    value = subtitle.contentMode.key,
                    options = SubtitleContentMode.entries.map { FoliaSelectOption(it.key, it.label) },
                    onSelect = { key ->
                        val mode = SubtitleContentMode.fromKey(key) ?: SubtitleContentMode.TRANSLATION
                        onSetting(SubtitleKeys.CONTENT_MODE, mode.key)
                        onSetting(MonetKeys.SHOW_TRANSLATION, mode.showsTranslation.toString())
                        onSetting(MonetKeys.SHOW_ROMANIZATION, mode.showsRomanization.toString())
                    },
                    contentDescription = "副字幕内容",
                )
            }
        }
    }
}

/**
 * 百分比滑条设置块：复用 kit 的 `FoliaSettingBlock` + 叠放版 `FoliaSlider`（标题在上、数值与轨道在下），
 * 拖动只写本地草稿、松手才落库，避免把 DataStore 写到每一帧。
 */
@Composable
private fun SubtitleSliderBlock(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onCommit: (Float) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    val steps = (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0)
    FoliaSettingBlock(title = title) {
        FoliaSlider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = range,
            steps = steps,
            stacked = true,
            showValue = true,
            format = { v -> "${(v * 100).roundToInt()}%" },
        )
    }
}

/** 动感页签：智能动感模式 + 当前样式的逐效果设置。 */
@Composable
private fun MotionSettingsPage(
    style: LyricVisualStyle,
    smartBeat: SmartBeatSettings,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSettingsGroup(title = "智能动感", first = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
        FoliaSegmented(
            options = SmartBeatMode.entries,
            selected = smartBeat.mode,
            onSelect = { mode -> onSetting(SmartBeatKeys.MODE, mode.key) },
            label = { mode ->
                when (mode) {
                    SmartBeatMode.OFF -> "关闭"
                    SmartBeatMode.CACHED -> "只用已分析"
                    SmartBeatMode.ON -> "开启"
                }
            },
        )
        Text(
            text = when (smartBeat.mode) {
                SmartBeatMode.OFF -> "所有画面保持原来的频谱响应，不读取节拍 / 鼓点分析。"
                SmartBeatMode.CACHED -> "动感效果照常生效，但只用本机已有的分析结果，不新触发分析。"
                SmartBeatMode.ON -> "动感效果跟着音乐驱动画面，缺少分析时由本机分析排程补上。"
            },
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp),
        )
        }
    }
    FoliaSettingsGroup(title = "动感效果") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
            SmartBeatEffectsSection(
                smartBeat = smartBeat,
                style = style,
                onSetting = onSetting,
            )
        }
    }
}

/** 「恢复默认」：歌词样式、排版、背景、智能动感整组写回默认键值。 */
private fun resetLyricAppearanceSettings(onSetting: (String, String) -> Unit) {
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
                    onSetting(LyricStyleKeys.SUBTITLE_OVERLAY_LAYOUT, SubtitleLayout.DEFAULT)
                    onSetting(SubtitleKeys.HIDDEN, SubtitleSettings.DEFAULT.hidden.toString())
                    onSetting(SubtitleKeys.OPACITY, SubtitleSettings.DEFAULT.opacity.toString())
                    onSetting(SubtitleKeys.BACKGROUND, SubtitleSettings.DEFAULT.background.toString())
                    onSetting(SubtitleKeys.UPCOMING_BLUR, SubtitleSettings.DEFAULT.upcomingBlur.toString())
                    onSetting(SubtitleKeys.FONT_SCALE, SubtitleSettings.DEFAULT.fontScale.toString())
                    onSetting(SubtitleKeys.CONTENT_MODE, SubtitleSettings.DEFAULT.contentMode.key)
                    onSetting(MonetKeys.LYRIC_FONT_STYLE, MonetVisuals.DEFAULT.lyricFontStyle.key)
                    onSetting(MonetKeys.LYRIC_FONT_SCALE, MonetVisuals.DEFAULT.fontScale.toString())
                    onSetting(MonetKeys.SHOW_ROMANIZATION, MonetVisuals.DEFAULT.showRomanization.toString())
                    onSetting(MonetKeys.SHOW_TRANSLATION, MonetVisuals.DEFAULT.showTranslation.toString())
                    onSetting(MonetKeys.MIRROR_LAYOUT, MonetVisuals.DEFAULT.mirrorLayout.toString())
                    onSetting(MonetKeys.KEYWORD_COLORING, MonetVisuals.DEFAULT.keywordColoringEnabled.toString())
                    onSetting(MonetKeys.DESCRIPTION_VISIBILITY, MonetVisuals.DEFAULT.descriptionVisibility.key)
                    onSetting(MonetKeys.CUSTOM_DESCRIPTION, MonetVisuals.DEFAULT.customDescription)
                    onSetting(MonetKeys.PORTRAIT_SOURCE, MonetVisuals.DEFAULT.portraitSource.key)
                    onSetting(MonetKeys.PORTRAIT_STYLE, MonetVisuals.DEFAULT.portraitStyle.key)
                    onSetting(MonetKeys.PORTRAIT_OFFSET_X, MonetVisuals.DEFAULT.portraitOffsetX.toInt().toString())
                    onSetting(MonetKeys.PORTRAIT_HANGER_VISIBILITY, MonetVisuals.DEFAULT.portraitHangerVisibility.key)
                    onSetting(SmartBeatKeys.MODE, SmartBeatMode.OFF.key)
                    onSetting(SmartBeatKeys.EFFECTS, "")
                    onSetting(SmartBeatKeys.LEGACY_BEAT_REACTIVE, "false")
                    onSetting(SmartBeatKeys.LEGACY_BEAT_INTENSITY, "0")
                    onSetting(MonetKeys.BACKGROUND_LAYOUT, "full")
                    onSetting(MonetKeys.BACKGROUND_IMAGE, "")
                    onSetting(MonetKeys.BACKGROUND_DRIFT, MonetVisuals.DEFAULT.backgroundDriftEnabled.toString())
                    onSetting(MonetKeys.BACKGROUND_DRIFT_STRENGTH, MonetVisuals.DEFAULT.backgroundDriftStrength.toString())
                    onSetting(MonetKeys.BACKGROUND_STREAKS, MonetVisuals.DEFAULT.backgroundStreaksEnabled.toString())
                    onSetting(MonetKeys.BACKGROUND_BLUR, MonetVisuals.DEFAULT.backgroundBlurPx.toString())
                    onSetting(MonetKeys.BACKGROUND_OVERLAY_OPACITY, MonetVisuals.DEFAULT.backgroundOverlayOpacity.toString())
                    onSetting(MonetKeys.BACKGROUND_HALF_PANE_OFFSET_X, MonetVisuals.DEFAULT.backgroundHalfPaneOffsetX.toString())
                    onSetting(MonetKeys.BACKGROUND_GRAYSCALE, MonetVisuals.DEFAULT.backgroundGrayscale.toString())
                    onSetting(MonetKeys.BACKGROUND_SATURATION, MonetVisuals.DEFAULT.backgroundSaturation.toString())
                    onSetting(MonetKeys.BACKGROUND_WASH, MonetVisuals.DEFAULT.backgroundWash.toString())
                    onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, MonetVisuals.DEFAULT.showAudioVisualization.toString())
                    onSetting(MonetKeys.AUDIO_STYLE, MonetVisuals.DEFAULT.audioStyle.key)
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
                    // 镜台：逐项对齐上游 DEFAULT_DIORAMA_TUNING。
                    onSetting(LyricStyleKeys.DIORAMA_RENDER_SCALE, "global")
                    onSetting(LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS, "global")
                    onSetting(LyricStyleKeys.DIORAMA_CAMERA_SPEED, "1")
                    onSetting(LyricStyleKeys.DIORAMA_MOTION_AMOUNT, "1")
                    onSetting(LyricStyleKeys.DIORAMA_AUDIO_REACTIVITY, "1")
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED, "true")
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_MODE, DioramaGeometryMode.CLOUDS.key)
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_STRANDS, "true")
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_BLOBS, "true")
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RIBBONS, "true")
                    onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RINGS, "true")
                    onSetting(LyricStyleKeys.DIORAMA_PARTICLE_DENSITY, "576")
                    onSetting(LyricStyleKeys.DIORAMA_PARTICLE_SCALE, "1")
                    onSetting(LyricStyleKeys.DIORAMA_PARTICLE_GLOW_ENABLED, "true")
                    onSetting(LyricStyleKeys.DIORAMA_PARTICLE_GLOW_INTENSITY, "0.65")
                    onSetting(LyricStyleKeys.DIORAMA_SHOW_PARTICLES, "true")
                    onSetting(LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE, "28")
                    onSetting(LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_RADIAL, "2")
                    onSetting(LyricStyleKeys.DIORAMA_GLOW_ENABLED, "true")
                    onSetting(LyricStyleKeys.DIORAMA_GLOW_INTENSITY, "1")
                    onSetting(LyricStyleKeys.DIORAMA_SOUL_ENABLED, "true")
                    onSetting(LyricStyleKeys.DIORAMA_SOUL_INTENSITY, "1")
                    onSetting(LyricStyleKeys.DIORAMA_SOUL_ACTIVE_ENABLED, "false")
                    onSetting(LyricStyleKeys.DIORAMA_GRADIENT_ENABLED, "false")
                    onSetting(LyricStyleKeys.DIORAMA_GRADIENT_INTENSITY, "1")
                    onSetting(LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED, "true")
                    // 调谐：逐项对齐上游 DEFAULT_TUNE_TUNING。
                    onSetting(LyricStyleKeys.TUNE_CHARACTER, TuneCharacter.ORIGINAL.id)
                    onSetting(LyricStyleKeys.TUNE_SCENE, TuneSceneChoice.AUTO.key)
                    onSetting(LyricStyleKeys.TUNE_KEYWORD_COLORS, "true")
                    // 绘光补全项
                    onSetting(LyricStyleKeys.LUMIERE_BLOOM, "1")
                    onSetting(LyricStyleKeys.LUMIERE_TEXT_BLOOM, "1")
                    onSetting(LyricStyleKeys.CLASSIC_LEGACY_LAYOUT, "false")
                    // 商籁：逐项对齐上游 DEFAULT_SONNET_TUNING。
                    onSetting(LyricStyleKeys.SONNET_CAMERA_INTENSITY, "1")
                    onSetting(LyricStyleKeys.SONNET_TYPOGRAPHY_MOTION, "1")
                    onSetting(LyricStyleKeys.SONNET_MG_DENSITY, "1")
                    onSetting(LyricStyleKeys.SONNET_OUTER_FRAME_MODE, "full")
                    onSetting(LyricStyleKeys.SONNET_SHOW_ONLY_TEXT, "false")
                    onSetting(LyricStyleKeys.SONNET_SHOW_GUIDE, "true")
                    onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_MG, "true")
                    onSetting(LyricStyleKeys.SONNET_SHOW_FIXED_GEO, "true")
                    onSetting(LyricStyleKeys.SONNET_SHOW_GIANT_DECORATIVE_TEXT, "true")
                    onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_DECOR, "true")
                    onSetting(LyricStyleKeys.SONNET_ENABLE_TRANSITIONS, "true")
                    // 花火：逐项对齐上游 DEFAULT_HANABI_TUNING。
                    onSetting(LyricStyleKeys.HANABI_COLOR_MODE, HanabiColorMode.MIXED.key)
                    onSetting(LyricStyleKeys.HANABI_SPARK_AMOUNT, "1")
                    onSetting(LyricStyleKeys.HANABI_ORNAMENT_AMOUNT, "1")
                    onSetting(LyricStyleKeys.HANABI_TEXT_MOTION, "1")
                    onSetting(LyricStyleKeys.HANABI_BLOCK_OPACITY, "1")
                    onSetting(LyricStyleKeys.HANABI_RISE_SPEED, "1")
                    onSetting(LyricStyleKeys.HANABI_SPIN, "1")
                    onSetting(LyricStyleKeys.HANABI_AMBIENT, "1")
                    onSetting(LyricStyleKeys.HANABI_GLOW, "1")
                    onSetting(LyricStyleKeys.HANABI_BLOOM, "0.8")
                    onSetting(LyricStyleKeys.HANABI_CHORUS_BLOOM, "1.3")
                    onSetting(LyricStyleKeys.HANABI_LAUNCHES, "true")
                    onSetting(LyricStyleKeys.HANABI_OVERLAY_FRAME, "true")
                    onSetting(LyricStyleKeys.HANABI_TEXT_ONLY, "false")
                    onSetting(LyricStyleKeys.HANABI_SKY, "0.85")
                    onSetting(LyricStyleKeys.HANABI_COLLAGE, "1")
                    onSetting(LyricStyleKeys.HANABI_RENDER_QUALITY, "")
                    // 米偌：逐项对齐上游 miro/tuning.ts 的 defaults。
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                    onSetting(LyricStyleKeys.MIRO_SWAP_TRANSLATION, "false")
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                    onSetting(LyricStyleKeys.MIRO_KEYWORD_COLORS, "true")
                    onSetting(LyricStyleKeys.MIRO_THEME_COLOR_MIX, "1")
                    // 时计：逐项对齐上游 DEFAULT_PENDOLO_TUNING。
                    onSetting(LyricStyleKeys.PENDOLO_WHEEL_CENTER_X, "0")
                    onSetting(LyricStyleKeys.PENDOLO_ARC_RADIUS, "0.42")
                    onSetting(LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG, "100")
                    onSetting(LyricStyleKeys.PENDOLO_TICK_SNAPPINESS, "2")
                    // 群唱：逐项对齐上游 DEFAULT_CAPPELLA_TUNING。
                    onSetting(LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES, "true")
                    onSetting(LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE, CappellaTuning.EMOJI_SOURCE_BUILTIN)
                    onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, CappellaAvatarSource.COVER.key)
                    onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_AVATAR_PACK, "")
                    onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_EMOJI_PACK, "")
}

/**
 * 群唱设置（对齐上游 `CappellaSettingsPanel`）：头像来源与自定义头像包、
 * 表情消息开关、表情包来源与自定义表情包。
 */
@Composable
private fun CappellaTuningSection(
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val avatarImages = styleSettings.cappellaCustomAvatarImages
    val emojiImages = styleSettings.cappellaCustomEmojiImages
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun setAvatars(next: List<CappellaPackImage>) {
        onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_AVATAR_PACK, CappellaStyleCodec.encodePack(next))
    }
    fun setEmojis(next: List<CappellaPackImage>) {
        onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_EMOJI_PACK, CappellaStyleCodec.encodePack(next))
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val imported = ArrayList<CappellaPackImage>()
                val base = System.currentTimeMillis()
                var failed = 0
                uris.take((64 - avatarImages.size).coerceAtLeast(0)).forEachIndexed { index, uri ->
                    val id = "cappella_avatar_${base}_$index"
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                        ?.takeIf { it.isNotBlank() } ?: "头像${index + 1}"
                    if (CappellaImageStore.importFromUri(ctx, CappellaImageStore.KIND_AVATAR, uri, id)) {
                        imported += CappellaPackImage(id = id, name = name)
                    } else {
                        failed += 1
                    }
                }
                imported to failed
            }
            busy = false
            val (imported, failed) = result
            if (imported.isNotEmpty()) {
                setAvatars(avatarImages + imported)
            }
            feedback = when {
                imported.isEmpty() -> "导入失败：所选文件不是可用图片"
                failed > 0 -> "已导入 ${imported.size} 个头像，${failed} 个失败"
                else -> "已导入 ${imported.size} 个头像"
            }
        }
    }

    val emojiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val imported = ArrayList<CappellaPackImage>()
                val base = System.currentTimeMillis()
                var failed = 0
                uris.take((64 - emojiImages.size).coerceAtLeast(0)).forEachIndexed { index, uri ->
                    val id = "cappella_emo_${base}_$index"
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                        ?.takeIf { it.isNotBlank() } ?: "表情${index + 1}"
                    if (CappellaImageStore.importFromUri(ctx, CappellaImageStore.KIND_EMO, uri, id)) {
                        imported += CappellaPackImage(id = id, name = name)
                    } else {
                        failed += 1
                    }
                }
                imported to failed
            }
            busy = false
            val (imported, failed) = result
            if (imported.isNotEmpty()) {
                setEmojis(emojiImages + imported)
            }
            feedback = when {
                imported.isEmpty() -> "导入失败：所选文件不是可用图片"
                failed > 0 -> "已导入 ${imported.size} 个表情，${failed} 个失败"
                else -> "已导入 ${imported.size} 个表情"
            }
        }
    }

    Spacer(Modifier.height(FoliaSpacing.sm))
    Text(text = "头像来源", color = colors.primary, fontSize = FoliaType.row)
    Spacer(Modifier.height(4.dp))
    FoliaSegmented(
        options = CappellaAvatarSource.entries.toList(),
        selected = styleSettings.cappellaAvatarSource,
        onSelect = { source -> onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, source.key) },
        label = { source ->
            when (source) {
                CappellaAvatarSource.COVER -> "封面"
                CappellaAvatarSource.BUILTIN -> "内置"
                CappellaAvatarSource.COLOR -> "纯色"
                CappellaAvatarSource.CUSTOM -> "自定义"
            }
        },
        optionEnabled = { source -> source != CappellaAvatarSource.CUSTOM || avatarImages.isNotEmpty() },
    )
    if (avatarImages.isNotEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            avatarImages.take(6).forEach { image ->
                val ref = remember(image.id) { CappellaImageRef.File(CappellaImageStore.KIND_AVATAR, image.id) }
                val bitmap = rememberCappellaImage(ref, 128)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.fill),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = image.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (avatarImages.size > 6) {
                Text(
                    text = "+${avatarImages.size - 6}",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FoliaTextButton(
            text = if (avatarImages.isEmpty()) "添加头像" else "继续添加头像",
            onClick = { if (!busy) avatarPicker.launch(arrayOf("image/*")) },
            color = colors.accent,
        )
        if (avatarImages.isNotEmpty()) {
            FoliaTextButton(
                text = "清空头像",
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            avatarImages.forEach {
                                CappellaImageStore.delete(ctx, CappellaImageStore.KIND_AVATAR, it.id)
                            }
                        }
                        setAvatars(emptyList())
                        if (styleSettings.cappellaAvatarSource == CappellaAvatarSource.CUSTOM) {
                            onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, CappellaAvatarSource.COVER.key)
                        }
                        feedback = "已清空自定义头像"
                    }
                },
                color = colors.textSecondary,
            )
        }
    }
    Text(
        text = "自定义头像（${avatarImages.size}/64）",
        color = colors.textSecondary,
        fontSize = FoliaType.tag,
    )

    Spacer(Modifier.height(FoliaSpacing.sm))
    ToggleRow(
        label = "表情消息",
        checked = styleSettings.cappellaShowEmoMessages,
        onCheckedChange = { onSetting(LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES, it.toString()) },
    )
    Text(
        text = "间奏的「......」会换成表情图，并在部分歌词行尾随机追加表情回应。",
        color = colors.textSecondary,
        fontSize = FoliaType.tag,
        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
    )
    Text(text = "表情包", color = colors.primary, fontSize = FoliaType.row)
    Spacer(Modifier.height(4.dp))
    FoliaSegmented(
        options = listOf(CappellaTuning.EMOJI_SOURCE_BUILTIN, CappellaTuning.EMOJI_SOURCE_CUSTOM),
        selected = styleSettings.cappellaEmojiPackSource,
        onSelect = { source -> onSetting(LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE, source) },
        label = { source -> if (source == CappellaTuning.EMOJI_SOURCE_CUSTOM) "自定义" else "内置" },
        optionEnabled = { source ->
            source != CappellaTuning.EMOJI_SOURCE_CUSTOM || emojiImages.isNotEmpty()
        },
    )
    if (emojiImages.isNotEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            emojiImages.take(6).forEach { image ->
                val ref = remember(image.id) { CappellaImageRef.File(CappellaImageStore.KIND_EMO, image.id) }
                val bitmap = rememberCappellaImage(ref, 128)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.fill),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = image.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (emojiImages.size > 6) {
                Text(
                    text = "+${emojiImages.size - 6}",
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FoliaTextButton(
            text = if (emojiImages.isEmpty()) "添加表情" else "继续添加表情",
            onClick = { if (!busy) emojiPicker.launch(arrayOf("image/*")) },
            color = colors.accent,
        )
        if (emojiImages.isNotEmpty()) {
            FoliaTextButton(
                text = "清空表情",
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            emojiImages.forEach {
                                CappellaImageStore.delete(ctx, CappellaImageStore.KIND_EMO, it.id)
                            }
                        }
                        setEmojis(emptyList())
                        if (styleSettings.cappellaEmojiPackSource == CappellaTuning.EMOJI_SOURCE_CUSTOM) {
                            onSetting(
                                LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE,
                                CappellaTuning.EMOJI_SOURCE_BUILTIN,
                            )
                        }
                        feedback = "已清空自定义表情"
                    }
                },
                color = colors.textSecondary,
            )
        }
    }
    Text(
        text = "自定义表情（${emojiImages.size}/64）",
        color = colors.textSecondary,
        fontSize = FoliaType.tag,
    )
    if (feedback.isNotBlank()) {
        Text(
            text = feedback,
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * 智能动感的逐效果设置（对齐上游 `BeatEffectsGroup.tsx`）：每个效果一个开关，
 * 开了之后按 0..2 调强度（有分项的按分项各一条）。模式关闭时整组置灰并显示提示。
 */
@Composable
private fun SmartBeatEffectsSection(
    smartBeat: SmartBeatSettings,
    style: LyricVisualStyle,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    val defs = BeatEffectDefs.offered(BeatEffectDefs.forStyle(style))
    if (defs.isEmpty()) {
        Text(
            text = "当前歌词样式暂无智能动感效果。",
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 8.dp),
        )
        return
    }
    val enabled = smartBeat.isActive

    fun update(id: String, transform: (BeatEffectSetting) -> BeatEffectSetting) {
        val next = smartBeat.effects + (id to transform(smartBeat.setting(id)))
        onSetting(SmartBeatKeys.EFFECTS, SmartBeatSettings.encodeEffects(next))
    }

    if (!enabled) {
        Text(
            text = "智能动感已关闭；打开上面的模式后，下面的效果才会生效。",
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
    defs.forEach { def ->
        BeatEffectRows(
            def = def,
            setting = smartBeat.setting(def.id),
            partStrength = { part -> smartBeat.partStrength(def.id, part) },
            enabled = enabled,
            onToggle = { on -> update(def.id) { it.copy(on = on) } },
            onStrength = { value -> update(def.id) { it.copy(strength = value) } },
            onPartStrength = { part, value ->
                update(def.id) { it.copy(parts = it.parts + (part to value)) }
            },
        )
    }
}

@Composable
private fun BeatEffectRows(
    def: BeatEffectDef,
    setting: BeatEffectSetting,
    partStrength: (String) -> Float,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onStrength: (Float) -> Unit,
    onPartStrength: (String, Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.padding(top = 6.dp)) {
        ToggleRow(
            label = def.name,
            checked = setting.on,
            onCheckedChange = onToggle,
            enabled = enabled,
        )
        Text(
            text = def.desc,
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp).alpha(if (enabled) 1f else 0.38f),
        )
        if (enabled && setting.on) {
            val strengthMarks = listOf(0f to "弱", 1f to "中", BEAT_EFFECT_STRENGTH_MAX to "强")
            if (def.parts.isNotEmpty()) {
                def.parts.forEach { part ->
                    val value = partStrength(part.key)
                    SliderRow(
                        label = part.name,
                        valueText = String.format("%.2f", value),
                        value = value,
                        range = 0f..BEAT_EFFECT_STRENGTH_MAX,
                        steps = 39,
                        onCommit = { onPartStrength(part.key, it) },
                    )
                }
            } else {
                SliderRow(
                    label = "${def.name}强度",
                    valueText = String.format("%.2f", setting.strength),
                    value = setting.strength,
                    range = 0f..BEAT_EFFECT_STRENGTH_MAX,
                    steps = 39,
                    onCommit = onStrength,
                    marks = strengthMarks,
                )
            }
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
    enabled: Boolean = true,
    steps: Int = 0,
    /** 滑条下方的刻度标注（上游 `SliderRow.marks`，如效果强度的 弱/中/强）。 */
    marks: List<Pair<Float, String>> = emptyList(),
) {
    val colors = FoliaTheme.colors
    var draft by remember(value) { mutableStateOf(value) }
    val contentAlpha = if (enabled) 1f else 0.38f
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f).alpha(contentAlpha),
            )
            Text(
                text = valueText,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                modifier = Modifier.alpha(contentAlpha),
            )
        }
        FoliaSlider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = range,
            steps = steps,
            enabled = enabled,
            modifier = Modifier.height(32.dp).alpha(contentAlpha),
        )
        if (marks.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().alpha(contentAlpha),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                marks.forEach { (_, name) ->
                    Text(text = name, color = colors.textSecondary, fontSize = FoliaType.tag)
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.38f),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        FoliaToggle(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/**
 * 镜台折叠行头（逐行对齐上游 `DioramaFoldRow.tsx`）：左侧 chevron + 标题构成折叠按钮，
 * 右侧独立 Toggle 开关。两者互不联动——组关闭时子行仍可展开阅读，只是置灰不可操作。
 * 初始收起。
 */
@Composable
private fun DioramaFoldRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .foliaClickable { expanded = !expanded },
            ) {
                Icon(
                    imageVector = FoliaIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(if (expanded) 90f else 0f),
                )
                Spacer(Modifier.width(4.dp))
                Text(text = label, color = colors.primary, fontSize = FoliaType.row)
            }
            Spacer(Modifier.width(FoliaSpacing.sm))
            FoliaToggle(checked = checked, onCheckedChange = onCheckedChange)
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 4.dp),
                content = content,
            )
        }
    }
}

/**
 * 镜台单项跟唱效果（逐行对齐上游 `DioramaEffectSettings.tsx`）：一个 [DioramaFoldRow]
 * 承载开关，展开后是「强度」滑条（0.1..1.5，步长 0.05，弱=0.5/中=1/强=1.5），
 * 可选一个同属该效果的子开关（灵魂出窍的「当前字出窍」，无独立强度）。
 */
@Composable
private fun DioramaEffectRow(
    label: String,
    enabled: Boolean,
    intensity: Float,
    onEnabledChange: (Boolean) -> Unit,
    onIntensityChange: (Float) -> Unit,
    subEffect: Triple<String, Boolean, (Boolean) -> Unit>? = null,
) {
    DioramaFoldRow(
        label = label,
        checked = enabled,
        onCheckedChange = onEnabledChange,
    ) {
        SliderRow(
            label = "强度",
            valueText = "${(intensity * 100).toInt()}%",
            value = intensity,
            range = 0.1f..1.5f,
            steps = round((1.5f - 0.1f) / 0.05f).toInt() - 1,
            marks = listOf(0.5f to "弱", 1f to "中", 1.5f to "强"),
            enabled = enabled,
            onCommit = onIntensityChange,
        )
        if (subEffect != null) {
            ToggleRow(
                label = subEffect.first,
                checked = subEffect.second,
                onCheckedChange = subEffect.third,
                enabled = enabled,
            )
        }
    }
}

/**
 * 调谐角色选择（上游 `TuneSettingsPanel.tsx` 的 `PictureGrid`）：
 * 4 列卡片，每张是 48×48 角色 sheet 在静息姿态下的裁剪（原版 [12,24,24,15]，
 * persona [4,14,40,25]），最近邻放大到 160×100，保持像素颗粒。
 */
@Composable
private fun TuneCharacterGrid(
    selected: TuneCharacter,
    onSelect: (TuneCharacter) -> Unit,
) {
    val colors = FoliaTheme.colors
    val columns = 4
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TuneCharacter.entries.chunked(columns).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { character ->
                    val active = character == selected
                    val background by animateColorAsState(
                        targetValue = if (active) colors.raise else colors.fill,
                        animationSpec = tween(FoliaMotion.fastMs),
                        label = "tuneCharacterBackground",
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(FoliaControl.segmentItemRadius))
                            .background(background)
                            .foliaClickable { onSelect(character) }
                            .padding(vertical = 6.dp, horizontal = 2.dp),
                    ) {
                        Image(
                            bitmap = rememberTunePortrait(character),
                            contentDescription = character.label,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f),
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = character.label,
                            color = if (active) colors.primary else colors.textSecondary,
                            fontSize = FoliaType.tag,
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

/** 静息姿态的 48×48 角色图，按上游的裁剪框裁好再最近邻放大到 160×100。 */
@Composable
private fun rememberTunePortrait(character: TuneCharacter): ImageBitmap = remember(character) {
    val canvas = TuneCanvas(48, 48)
    val stage = TuneStage(
        scene = 1,
        t = 1.0,
        gait = 0,
        world = 0.0,
        cam = 0,
        x = 0.0,
        y = 0.0,
        act = "look",
        dir = 0,
        time = 0.0,
        left = 0.0,
        spot = 0.0,
        pose = TUNE_REST_POSE,
        trick = null,
    )
    TuneActor.paintActor(canvas, stage, 0.5, character)
    val sheet = Bitmap.createBitmap(canvas.pixels, 48, 48, Bitmap.Config.ARGB_8888)
    val crop = if (character == TuneCharacter.ORIGINAL) {
        intArrayOf(12, 24, 24, 15)
    } else {
        intArrayOf(4, 14, 40, 25)
    }
    val cut = Bitmap.createBitmap(sheet, crop[0], crop[1], crop[2], crop[3])
    val scaled = Bitmap.createScaledBitmap(cut, 160, 100, false)
    sheet.recycle()
    cut.recycle()
    scaled.asImageBitmap()
}

