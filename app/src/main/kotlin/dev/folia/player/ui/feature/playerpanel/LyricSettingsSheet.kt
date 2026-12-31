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
import dev.folia.domain.model.FumeCameraTrackingMode
import dev.folia.domain.model.PendoloGearDecor
import dev.folia.domain.model.NEBBIA_APPEAR_STYLES
import dev.folia.domain.model.NEBBIA_FADE_STYLES
import dev.folia.domain.model.NEBBIA_LAYOUTS
import dev.folia.domain.model.NEBBIA_BEHIND
import dev.folia.domain.model.NEBBIA_GLASS
import dev.folia.domain.model.NEBBIA_SCENERY
import dev.folia.domain.model.NEBBIA_RAIN
import dev.folia.domain.model.BackgroundKeys
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.UrlBackgroundItem
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetAudioStyle
import dev.folia.domain.model.MonetChromeVisibility
import dev.folia.domain.model.MonetPortraitStyle
import dev.folia.domain.model.MonetPortraitSource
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
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaStatus
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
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
    backgroundPreferences: BackgroundPreferences = BackgroundPreferences.DEFAULT,
    soraTuning: SoraBackgroundTuning = SoraBackgroundTuning.DEFAULT,
    urlItems: List<UrlBackgroundItem> = emptyList(),
    urlSelectedId: String? = null,
    playerTransparent: Boolean = false,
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
                backgroundPreferences = backgroundPreferences,
                soraTuning = soraTuning,
                urlItems = urlItems,
                urlSelectedId = urlSelectedId,
                playerTransparent = playerTransparent,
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
    backgroundPreferences: BackgroundPreferences = BackgroundPreferences.DEFAULT,
    soraTuning: SoraBackgroundTuning = SoraBackgroundTuning.DEFAULT,
    urlItems: List<UrlBackgroundItem> = emptyList(),
    urlSelectedId: String? = null,
    playerTransparent: Boolean = false,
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
            val canReset = activeTab != LyricSettingsTab.BACKGROUND || backgroundPreferences.mode != BackgroundMode.URL
            FoliaTextButton(
                text = "默认",
                enabled = canReset,
                onClick = {
                    when (activeTab) {
                        LyricSettingsTab.STYLE -> resetStyleTuning(style, onSetting)
                        LyricSettingsTab.BACKGROUND -> resetBackgroundSettings(backgroundPreferences.mode, onSetting)
                        LyricSettingsTab.TYPOGRAPHY -> resetTypographySettings(onSetting)
                        LyricSettingsTab.SUBTITLE -> resetSubtitleSettings(onSetting)
                        LyricSettingsTab.MOTION -> resetMotionSettings(onSetting)
                    }
                },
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
                LyricSettingsTab.STYLE -> StyleSettingsPage(style, styleSettings, visuals, onSetting, playerTransparent)
                LyricSettingsTab.BACKGROUND -> BackgroundSettingsPage(
                    preferences = backgroundPreferences,
                    visuals = visuals,
                    soraTuning = soraTuning,
                    urlItems = urlItems,
                    urlSelectedId = urlSelectedId,
                    onSetting = onSetting,
                )
                LyricSettingsTab.TYPOGRAPHY -> TypographySettingsPage(style, styleSettings, visuals, onSetting)
                LyricSettingsTab.SUBTITLE -> SubtitleSettingsPage(subtitle, onSetting)
                LyricSettingsTab.MOTION -> MotionSettingsPage(style, smartBeat, onSetting)
            }
        }
    }
}

/** 样式页签：图片网格选样式 + 当前样式专属参数（按上游各 SettingsPanel 的分组逐项对齐）。 */
@Composable
private fun StyleSettingsPage(
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
    playerTransparent: Boolean = false,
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
    when (style) {
        LyricVisualStyle.CLASSIC -> ClassicSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.TILT -> TiltSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.PARTITA -> PartitaSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.LUMIERE -> LumiereSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.TEMPERA -> TemperaSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.DIORAMA -> DioramaSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.TUNE -> TuneSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.HANABI -> HanabiSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.SONNET -> SonnetSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.CAPPELLA -> CappellaTuningSection(styleSettings, onSetting)
        LyricVisualStyle.MIRO -> MiroSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.PENDOLO -> PendoloSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.CLADDAGH -> CladdaghSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.FUME -> FumeSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.NEBBIA -> NebbiaSettingsPanel(styleSettings, onSetting, playerTransparent)
        LyricVisualStyle.MONET -> MonetSettingsPanel(visuals, onSetting)
        LyricVisualStyle.CADENZA -> CadenzaSettingsPanel(styleSettings, onSetting)
        LyricVisualStyle.STILL -> Unit
    }
}

// ---------------------------------------------------------------------------
// 设置面板通用行（套设置套件，对齐上游 settings/kit 的 Row / Slider / Segmented / Toggle）
// ---------------------------------------------------------------------------

private fun styleTimes(value: Float): String = String.format(Locale.US, "%.2fx", value)
private fun stylePlain(value: Float): String = String.format(Locale.US, "%.2f", value)
private fun stylePercent(value: Float): String = "${(value * 100f).roundToInt()}%"
private fun styleDegrees(value: Float): String = "${value.roundToInt()}°"
private fun styleSignedPercent(value: Float): String =
    (if (value > 0f) "+" else "") + "${value.roundToInt()}%"
private fun styleSpacingPx(value: Float): String =
    (if (value > 0f) "+" else "") + String.format(Locale.US, "%.1fpx", value)

@Composable
private fun StyleToggleRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    sub: Boolean = false,
    first: Boolean = false,
) {
    FoliaSettingRow(
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        sub = sub,
        first = first,
        trailing = {
            FoliaToggle(checked = checked, onCheckedChange = onChange, enabled = enabled)
        },
    )
}

@Composable
private fun StyleSliderRow(
    title: String,
    key: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    format: (Float) -> String,
    onSetting: (String, String) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    sub: Boolean = false,
    first: Boolean = false,
) {
    BackgroundSliderBlock(
        title = title,
        value = value,
        range = min..max,
        step = step,
        format = format,
        onCommit = { onSetting(key, it.toString()) },
        subtitle = subtitle,
        enabled = enabled,
        first = first,
        sub = sub,
    )
}

@Composable
private fun StyleSegmentedRow(
    title: String,
    options: List<Any>,
    selected: Any,
    label: (Any) -> String,
    onSelect: (Any) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    sub: Boolean = false,
    first: Boolean = false,
) {
    FoliaSettingRow(
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        sub = sub,
        first = first,
        stacked = true,
        trailing = {
            FoliaSegmented(
                options = options,
                selected = selected,
                onSelect = onSelect,
                label = label,
                enabled = enabled,
            )
        },
    )
}

// ---------------------------------------------------------------------------
// 莫奈（monet，上游 MonetSettingsPanel 的歌词 / 肖像 / 音频 / 渲染四组）
// ---------------------------------------------------------------------------
@Composable
private fun MonetSettingsPanel(
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
    val context = LocalContext.current
    var feedback by remember { mutableStateOf<String?>(null) }
    val portraitPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            feedback = null
            return@rememberLauncherForActivityResult
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        onSetting(MonetKeys.PORTRAIT_IMAGE, uri.toString())
        onSetting(MonetKeys.PORTRAIT_SOURCE, MonetPortraitSource.CUSTOM.key)
        feedback = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() } ?: "已选择肖像图"
    }
    val visibilityOptions = listOf(
        MonetChromeVisibility.AUTO,
        MonetChromeVisibility.ALWAYS,
        MonetChromeVisibility.HIDDEN,
    )
    val visibilityLabel: (Any) -> String = {
        when (it) {
            MonetChromeVisibility.ALWAYS -> "常显"
            MonetChromeVisibility.HIDDEN -> "隐藏"
            else -> "自动隐藏"
        }
    }
    val showsPortrait = visuals.portraitSource != MonetPortraitSource.NONE
    val hasPortraitImage = visuals.portraitImageUri != null

    FoliaSettingsGroup(title = "歌词样式") {
        BackgroundSliderBlock(
            title = "字体缩放",
            value = visuals.fontScale,
            range = 0.7f..1.5f,
            step = 0.05f,
            format = ::styleTimes,
            onCommit = { onSetting(MonetKeys.LYRIC_FONT_SCALE, it.toString()) },
            first = true,
        )
        StyleToggleRow(
            title = "歌词左右镜像",
            checked = visuals.mirrorLayout,
            onChange = { onSetting(MonetKeys.MIRROR_LAYOUT, it.toString()) },
        )
        StyleToggleRow(
            title = "关键字着色",
            checked = visuals.keywordColoringEnabled,
            onChange = { onSetting(MonetKeys.KEYWORD_COLORING, it.toString()) },
        )
        StyleSegmentedRow(
            title = "歌曲描述",
            options = visibilityOptions,
            selected = visuals.descriptionVisibility,
            label = visibilityLabel,
            onSelect = { onSetting(MonetKeys.DESCRIPTION_VISIBILITY, (it as MonetChromeVisibility).key) },
        )
        if (visuals.descriptionVisibility != MonetChromeVisibility.HIDDEN) {
            FoliaSettingRow(
                title = "自定义描述",
                sub = true,
                stacked = true,
            ) {
                FoliaTextField(
                    value = visuals.customDescription,
                    onValueChange = { value ->
                        onSetting(MonetKeys.CUSTOM_DESCRIPTION, value.take(MonetVisuals.CUSTOM_DESCRIPTION_MAX_LENGTH))
                    },
                    placeholder = "留空显示原来的描述",
                )
            }
        }
    }
    FoliaSettingsGroup(title = "头像来源") {
        FoliaSettingRow(
            title = if (visuals.mirrorLayout) "左侧肖像来源" else "右侧肖像来源",
            first = true,
            trailing = {
                FoliaSegmented(
                    options = listOf(
                        MonetPortraitSource.COVER,
                        MonetPortraitSource.CUSTOM,
                        MonetPortraitSource.NONE,
                    ),
                    selected = visuals.portraitSource,
                    onSelect = { source -> onSetting(MonetKeys.PORTRAIT_SOURCE, source.key) },
                    label = { source ->
                        when (source) {
                            MonetPortraitSource.CUSTOM -> "自定义图片"
                            MonetPortraitSource.NONE -> "关闭"
                            else -> "封面"
                        }
                    },
                    fill = false,
                    optionEnabled = { source -> source != MonetPortraitSource.CUSTOM || hasPortraitImage },
                )
            },
        )
        FoliaSettingRow(
            title = "上传肖像图",
            subtitle = feedback ?: visuals.portraitImageUri
                ?.substringAfterLast('/')?.substringAfterLast(':')
                ?.takeIf { it.isNotBlank() } ?: "-",
            trailing = {
                FoliaButton(
                    text = "上传肖像图",
                    icon = FoliaIcons.ImagePlus,
                    onClick = { portraitPicker.launch(arrayOf("image/*")) },
                )
                Spacer(Modifier.width(6.dp))
                FoliaButton(
                    text = "清空肖像图",
                    icon = FoliaIcons.Trash2,
                    enabled = hasPortraitImage,
                    onClick = {
                        onSetting(MonetKeys.PORTRAIT_IMAGE, "")
                        if (visuals.portraitSource == MonetPortraitSource.CUSTOM) {
                            onSetting(MonetKeys.PORTRAIT_SOURCE, MonetPortraitSource.COVER.key)
                        }
                        feedback = null
                    },
                )
            },
        )
        if (showsPortrait) {
            FoliaSettingRow(title = "封面形状", stacked = true) {
                FoliaPictureChoice(
                    options = MonetPortraitStyle.entries.toList(),
                    selected = visuals.portraitStyle,
                    onSelect = { style -> onSetting(MonetKeys.PORTRAIT_STYLE, style.key) },
                    label = { style ->
                        if (style == MonetPortraitStyle.SQUARE) "正方形" else "长方形"
                    },
                    columns = 4,
                    preview = { style -> MonetPortraitStylePicture(style) },
                )
            }
            StyleSegmentedRow(
                title = "拖拽调整按钮",
                options = visibilityOptions,
                selected = visuals.portraitHangerVisibility,
                label = visibilityLabel,
                onSelect = { onSetting(MonetKeys.PORTRAIT_HANGER_VISIBILITY, (it as MonetChromeVisibility).key) },
            )
        }
    }
    FoliaSettingsGroup(title = "频谱样式") {
        StyleToggleRow(
            title = "音频图案",
            checked = visuals.showAudioVisualization,
            onChange = { onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, it.toString()) },
            first = true,
        )
        if (visuals.showAudioVisualization) {
            FoliaSettingRow(title = "频谱样式", sub = true, stacked = true) {
                FoliaPictureChoice(
                    options = MonetAudioStyle.entries.toList(),
                    selected = visuals.audioStyle,
                    onSelect = { style -> onSetting(MonetKeys.AUDIO_STYLE, style.key) },
                    label = { style -> if (style == MonetAudioStyle.LINE) "线条" else "柱状" },
                    columns = 4,
                    preview = { style -> MonetAudioStylePicture(style) },
                )
            }
        }
    }
    FoliaSettingsGroup(title = "渲染") {
        StyleSegmentedRow(
            title = "歌词画布分辨率",
            subtitle = "这个样式按几倍分辨率画，高于 1× 是超采样。跟随全局时用「动画与性能」里的挡位。",
            options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
            selected = visuals.renderScale,
            label = { if (it == "global") "跟随全局" else "${it}×" },
            onSelect = { onSetting(MonetKeys.RENDER_SCALE, it.toString()) },
            first = true,
        )
    }
}

@Composable
private fun MonetPortraitStylePicture(style: MonetPortraitStyle) {
    val colors = FoliaTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .background(colors.textSecondary, RoundedCornerShape(2.dp))
                .let { base ->
                    if (style == MonetPortraitStyle.SQUARE) {
                        base.fillMaxHeight(0.56f).aspectRatio(1f)
                    } else {
                        base.fillMaxHeight(0.76f).aspectRatio(3f / 4f)
                    }
                },
        )
    }
}

@Composable
private fun MonetAudioStylePicture(style: MonetAudioStyle) {
    val colors = FoliaTheme.colors
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val sx = size.width / 64f
        val sy = size.height / 40f
        val color = colors.textSecondary
        if (style == MonetAudioStyle.BAR) {
            val bars = listOf(14f to 22f, 22f to 14f, 30f to 19f, 38f to 10f, 46f to 17f, 54f to 24f)
            bars.forEach { (x, top) ->
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(x * sx, 30f * sy),
                    end = androidx.compose.ui.geometry.Offset(x * sx, top * sy),
                    strokeWidth = 3f * minOf(sx, sy),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
            }
        } else {
            val points = listOf(10f to 26f, 18f to 21f, 26f to 24f, 34f to 12f, 42f to 19f, 50f to 15f, 56f to 23f)
            for (i in 0 until points.size - 1) {
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(points[i].first * sx, points[i].second * sy),
                    end = androidx.compose.ui.geometry.Offset(points[i + 1].first * sx, points[i + 1].second * sy),
                    strokeWidth = 2f * minOf(sx, sy),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 心象（cadenza，上游 CadenzaSettingsPanel）
// ---------------------------------------------------------------------------
@Composable
private fun CadenzaSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "心象参数") {
        StyleToggleRow(
            title = "手写笔画",
            subtitle = "按笔顺写出正在唱的汉字和假名，用笔顺模型生成",
            checked = settings.cadenzaHandwriting,
            onChange = { onSetting(LyricStyleKeys.CADENZA_HANDWRITING, it.toString()) },
            first = true,
        )
    }
    FoliaSettingsGroup(title = "渲染") {
        StyleSegmentedRow(
            title = "歌词画布分辨率",
            subtitle = "这个样式按几倍分辨率画，高于 1× 是超采样。跟随全局时用「动画与性能」里的挡位。",
            options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
            selected = settings.cadenzaRenderScale,
            label = { if (it == "global") "跟随全局" else "${it}×" },
            onSelect = { onSetting(LyricStyleKeys.CADENZA_RENDER_SCALE, it.toString()) },
            first = true,
        )
    }
}

// ---------------------------------------------------------------------------
// 流光（classic）
// ---------------------------------------------------------------------------
@Composable
private fun ClassicSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "流光参数") {
        StyleToggleRow(
            title = "逐字旋转",
            checked = settings.classicWordRotation,
            onChange = { onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, it.toString()) },
            first = true,
        )
        StyleSegmentedRow(
            title = "排版模式",
            options = listOf(false, true),
            selected = settings.classicLegacyLayout,
            label = { legacy -> if (legacy == true) "旧版" else "自适应" },
            onSelect = { legacy -> onSetting(LyricStyleKeys.CLASSIC_LEGACY_LAYOUT, legacy.toString()) },
        )
        StyleSliderRow(
            title = "呼吸浮动范围",
            key = LyricStyleKeys.CLASSIC_BREATHING_FLOAT,
            value = settings.classicBreathingFloat,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        if (!settings.classicLegacyLayout) {
            StyleSliderRow(
                title = "单词间距",
                key = LyricStyleKeys.CLASSIC_WORD_SPACING,
                value = settings.classicWordSpacing,
                min = 0f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
            StyleToggleRow(
                title = "防止文字重叠",
                subtitle = "按字放大、旋转后的大小留出间距",
                checked = settings.classicAvoidOverlap,
                onChange = { onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, it.toString()) },
            )
        }
        StyleToggleRow(
            title = "手写笔画",
            subtitle = "按笔顺写出正在唱的汉字和假名，用笔顺模型生成",
            checked = settings.classicHandwriting,
            onChange = { onSetting(LyricStyleKeys.CLASSIC_HANDWRITING, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 倾诉（tilt）
// ---------------------------------------------------------------------------
@Composable
private fun TiltSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    val colors = FoliaTheme.colors
    fun drawPair(scheme: TiltColorScheme): Pair<Color, Color> {
        val accent = colors.accent
        val primary = colors.primary
        val upright = if (scheme == TiltColorScheme.SWAP || scheme == TiltColorScheme.ACCENT_ALL) accent else primary
        val slanted = if (scheme == TiltColorScheme.DEFAULT || scheme == TiltColorScheme.ACCENT_ALL) accent else primary
        return upright to slanted
    }
    FoliaSettingsGroup(title = "倾诉参数") {
        FoliaSettingRow(
            title = "配色方案",
            first = true,
            stacked = true,
            trailing = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    ) {
                        TiltColorScheme.entries.forEach { scheme ->
                            val active = scheme == settings.tiltColorScheme
                            val (upright, slanted) = drawPair(scheme)
                            val background by animateColorAsState(
                                targetValue = if (active) colors.raise else colors.fill,
                                animationSpec = tween(FoliaMotion.fastMs),
                                label = "tiltSchemeBackground",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(FoliaControl.segmentItemRadius))
                                    .background(background)
                                    .foliaClickable {
                                        onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, scheme.key)
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .background(colors.background),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .width(14.dp)
                                            .height(5.dp)
                                            .background(upright, RoundedCornerShape(1.dp)),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        Modifier
                                            .width(14.dp)
                                            .height(5.dp)
                                            .rotate(-18f)
                                            .background(slanted, RoundedCornerShape(1.dp)),
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = scheme.label,
                                    color = if (active) colors.primary else colors.textSecondary,
                                    fontSize = FoliaType.tag,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            },
        )
        StyleSliderRow(
            title = "分行概率",
            key = LyricStyleKeys.TILT_SPLIT_PROBABILITY,
            value = settings.tiltSplitProbability,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "斜体强调概率",
            key = LyricStyleKeys.TILT_STYLE_PROBABILITY,
            value = settings.tiltStyleProbability,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
    }
}

// ---------------------------------------------------------------------------
// 云阶（partita）
// ---------------------------------------------------------------------------
@Composable
private fun PartitaSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    val min = settings.partitaStaggerMin.coerceIn(0f, 180f)
    val max = settings.partitaStaggerMax.coerceIn(0f, 180f)
    val staggerLow = minOf(min, max)
    val staggerHigh = maxOf(min, max)
    FoliaSettingsGroup(title = "云阶参数") {
        StyleToggleRow(
            title = "引导线",
            checked = settings.partitaGuideLines,
            onChange = { onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, it.toString()) },
            first = true,
        )
        StyleToggleRow(
            title = "语义排列",
            checked = settings.partitaSemanticLayout,
            onChange = { onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, it.toString()) },
        )
        StyleToggleRow(
            title = "防止文字重叠",
            subtitle = "按字放大、旋转后的大小留出间距",
            checked = settings.partitaAvoidOverlap,
            onChange = { onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, it.toString()) },
        )
        StyleToggleRow(
            title = "手写笔画",
            subtitle = "按笔顺写出正在唱的汉字和假名，用笔顺模型生成",
            checked = settings.partitaHandwriting,
            onChange = { onSetting(LyricStyleKeys.PARTITA_HANDWRITING, it.toString()) },
        )
        // 两个交错值互相推：越过另一端时同时把另一端带过去（上游 settingsPanels.tsx:122-140）。
        StyleSliderRow(
            title = "错位最小值",
            key = LyricStyleKeys.PARTITA_STAGGER_MIN,
            value = staggerLow,
            min = 0f,
            max = 180f,
            step = 5f,
            format = { "${it.roundToInt()}px" },
            onSetting = { _, value ->
                val next = value.toFloatOrNull()?.coerceIn(0f, 180f)
                if (next != null) {
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, next.toString())
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, maxOf(next, staggerHigh).toString())
                }
            },
        )
        StyleSliderRow(
            title = "错位最大值",
            key = LyricStyleKeys.PARTITA_STAGGER_MAX,
            value = staggerHigh,
            min = 0f,
            max = 180f,
            step = 5f,
            format = { "${it.roundToInt()}px" },
            onSetting = { _, value ->
                val next = value.toFloatOrNull()?.coerceIn(0f, 180f)
                if (next != null) {
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, minOf(staggerLow, next).toString())
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, next.toString())
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 绘光（lumiere）
// ---------------------------------------------------------------------------
@Composable
private fun LumiereSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "光") {
        StyleSliderRow(
            title = "光强",
            key = LyricStyleKeys.LUMIERE_LIGHT_INTENSITY,
            value = settings.lumiereLightIntensity,
            min = 0.3f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "随音乐变亮",
            subtitle = "0 = 光强不随音乐变化；数值越大，光束随音乐起伏越明显。",
            key = LyricStyleKeys.LUMIERE_AUDIO_RESPONSE,
            value = settings.lumiereAudioResponse,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "图形辉光",
            key = LyricStyleKeys.LUMIERE_BLOOM,
            value = settings.lumiereBloom,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "文字辉光",
            key = LyricStyleKeys.LUMIERE_TEXT_BLOOM,
            value = settings.lumiereTextBloom,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
    }
    FoliaSettingsGroup(title = "氛围") {
        StyleSliderRow(
            title = "暗场强度",
            subtitle = "暗场强度压暗光后面的共享背景，让光束像打在烟里的光；0 = 背景原样透出。浅色主题始终保留暗场。",
            key = LyricStyleKeys.LUMIERE_DARK_FIELD,
            value = settings.lumiereDarkField,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "烟雾浓度",
            key = LyricStyleKeys.LUMIERE_FOG_DENSITY,
            value = settings.lumiereFogDensity,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "烟雾细节",
            key = LyricStyleKeys.LUMIERE_FOG_OCTAVES,
            value = settings.lumiereFogOctaves,
            min = 2f,
            max = 6f,
            step = 1f,
            format = { "${it.roundToInt()}" },
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "浮尘数量",
            key = LyricStyleKeys.LUMIERE_MOTE_AMOUNT,
            value = settings.lumiereMoteAmount,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "前景散景",
            checked = settings.lumiereFrontBokeh,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_FRONT_BOKEH, it.toString()) },
        )
        StyleToggleRow(
            title = "线稿",
            checked = settings.lumiereLineArt,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_LINE_ART, it.toString()) },
        )
        StyleToggleRow(
            title = "画框",
            checked = settings.lumiereOverlayFrame,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "文字") {
        StyleToggleRow(
            title = "仅显示歌词文字",
            subtitle = "仅显示歌词文字：只画歌词和字上的点亮、光晕、闪点等效果，光源、烟雾、星空、线稿、浮尘、背景歌词、主题图标与画框都不画。字的明暗仍随（不可见的）光束变化。",
            checked = settings.lumiereTextOnly,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_TEXT_ONLY, it.toString()) },
            first = true,
        )
        StyleSliderRow(
            title = "未唱字透明度",
            key = LyricStyleKeys.LUMIERE_UNLIT_OPACITY,
            value = settings.lumiereUnlitOpacity,
            min = 0.05f,
            max = 0.6f,
            step = 0.01f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSegmentedRow(
            title = "邻行",
            options = listOf(1, 2),
            selected = settings.lumiereWindowNeighbors,
            label = { if (it == 1) "上一行 + 当前行" else "上一行 + 当前行 + 下一行" },
            onSelect = { onSetting(LyricStyleKeys.LUMIERE_WINDOW_NEIGHBORS, it.toString()) },
        )
        StyleSliderRow(
            title = "崩解强度",
            key = LyricStyleKeys.LUMIERE_DECAY,
            value = settings.lumiereDecay,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "背景歌词",
            subtitle = "背景歌词调到 0 即关闭光束里漂下的分词碎片。",
            key = LyricStyleKeys.LUMIERE_ECHO,
            value = settings.lumiereEcho,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "所有换位都走轨迹线",
            checked = settings.lumiereTrails,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_TRAILS, it.toString()) },
        )
        StyleToggleRow(
            title = "隐藏轨迹线",
            subtitle = "隐藏所有歌词换位的轨迹线，包括纵横交错和横竖切换。字仍沿原路径飞行，轨迹过渡照常生效。",
            checked = settings.lumiereHideTrails,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_HIDE_TRAILS, it.toString()) },
        )
        StyleToggleRow(
            title = "轨迹过渡",
            subtitle = "轨迹过渡：段落之间也像段内换镜头一样在同一束光里交接（光束摆到新角度、线稿擦除重描、字沿轨迹飞到新位置），不再熄灯、闪白或交叉渐变。",
            checked = settings.lumiereSeamlessTransitions,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_SEAMLESS_TRANSITIONS, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "主题") {
        StyleSliderRow(
            title = "主题色占比",
            subtitle = "主题色占比：0 是绘光原本的香槟金光；调高后光束、烟雾与线稿跟随主题强调色，点亮的字跟随主色，未唱的字跟随次色。",
            key = LyricStyleKeys.LUMIERE_THEME_COLOR_MIX,
            value = settings.lumiereThemeColorMix,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleToggleRow(
            title = "关键字着色",
            checked = settings.lumiereKeywordColors,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_KEYWORD_COLORS, it.toString()) },
        )
        StyleToggleRow(
            title = "主题图标",
            checked = settings.lumiereThemeIcons,
            onChange = { onSetting(LyricStyleKeys.LUMIERE_THEME_ICONS, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "性能") {
        StyleSegmentedRow(
            title = "画质",
            subtitle = "均衡 / 省电会降低光场与辉光的分辨率并限制烟雾细节，画面略软但更省电。",
            options = listOf("full", "balanced", "low"),
            selected = settings.lumiereRenderQuality,
            label = {
                when (it) {
                    "balanced" -> "均衡"
                    "low" -> "省电"
                    else -> "全分辨率"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.LUMIERE_RENDER_QUALITY, it.toString()) },
            first = true,
        )
    }
    FoliaSettingsGroup(title = "渲染") {
        StyleSegmentedRow(
            title = "歌词画布分辨率",
            subtitle = "这个样式按几倍分辨率画，高于 1× 是超采样。跟随全局时用「动画与性能」里的挡位。",
            options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
            selected = settings.lumiereRenderScale,
            label = { if (it == "global") "跟随全局" else "${it}×" },
            onSelect = { onSetting(LyricStyleKeys.LUMIERE_RENDER_SCALE, it.toString()) },
            first = true,
        )
        StyleSegmentedRow(
            title = "歌词画布抗锯齿",
            subtitle = "跟随全局时用「动画与性能」里的挡位。",
            options = listOf("global", "on", "off"),
            selected = settings.lumiereRenderAntialias,
            label = {
                when (it) {
                    "on" -> "开"
                    "off" -> "关"
                    else -> "跟随全局"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.LUMIERE_RENDER_ANTIALIAS, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 凝彩（tempera）
// ---------------------------------------------------------------------------
@Composable
private fun TemperaSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    val colors = FoliaTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val images = settings.temperaLayerImages
    fun setImages(next: List<TemperaLayerImage>) {
        onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGES, TemperaStyleCodec.encodeLayerImages(next))
    }
    val pickImage = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val id = "img_${System.currentTimeMillis()}"
            val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "图片"
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    TemperaImageStore.importFromUri(ctx, uri, id)
                }
                if (ok) setImages(images + TemperaLayerImage(id = id, name = name))
            }
        }
    }
    FoliaSettingsGroup(title = "画布图片") {
        if (images.isEmpty()) {
            FoliaSettingRow(
                title = "还没有图片。加入立绘、logo 或纹理后，每个分镜会随机取用。",
                first = true,
            )
        } else {
            images.forEachIndexed { index, image ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FoliaSpacing.md, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = image.name,
                            color = colors.primary,
                            fontSize = FoliaType.rowEmphasis,
                            modifier = Modifier.weight(1f),
                        )
                        FoliaTextButton(
                            text = "移除图片",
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
                                TemperaLayerImageAlign.LEFT -> "偏左"
                                TemperaLayerImageAlign.CENTER -> "居中"
                                TemperaLayerImageAlign.RIGHT -> "偏右"
                                TemperaLayerImageAlign.FREE -> "不限"
                            }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    FoliaSegmented(
                        options = TemperaLayerImageVerticalAlign.entries,
                        selected = image.verticalAlign,
                        onSelect = { v ->
                            setImages(images.map { if (it.id == image.id) it.copy(verticalAlign = v) else it })
                        },
                        label = { v ->
                            when (v) {
                                TemperaLayerImageVerticalAlign.TOP -> "顶部"
                                TemperaLayerImageVerticalAlign.CENTER -> "中部"
                                TemperaLayerImageVerticalAlign.BOTTOM -> "底部"
                                TemperaLayerImageVerticalAlign.FREE -> "不限"
                            }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    Row {
                        Text("大小", color = colors.primary, fontSize = FoliaType.tag, modifier = Modifier.weight(1f))
                        Text(stylePlain(image.scale), color = colors.textSecondary, fontSize = FoliaType.tag)
                    }
                    var scaleDraft by remember(image.scale) { mutableStateOf(image.scale) }
                    FoliaSlider(
                        value = scaleDraft,
                        onValueChange = { scaleDraft = it },
                        onValueChangeFinished = {
                            setImages(images.map { if (it.id == image.id) it.copy(scale = scaleDraft) else it })
                        },
                        valueRange = 0.05f..2f,
                        steps = ((2f - 0.05f) / 0.05f).roundToInt() - 1,
                    )
                    Row {
                        Text("不透明度", color = colors.primary, fontSize = FoliaType.tag, modifier = Modifier.weight(1f))
                        Text(stylePercent(image.opacity), color = colors.textSecondary, fontSize = FoliaType.tag)
                    }
                    var opacityDraft by remember(image.opacity) { mutableStateOf(image.opacity) }
                    FoliaSlider(
                        value = opacityDraft,
                        onValueChange = { opacityDraft = it },
                        onValueChangeFinished = {
                            setImages(images.map { if (it.id == image.id) it.copy(opacity = opacityDraft) else it })
                        },
                        valueRange = 0f..1f,
                        steps = 19,
                    )
                }
            }
        }
        FoliaSettingRow(
            title = "每个分镜会从图片池里随机取一张，位置由对齐倾向决定。",
            sub = images.isNotEmpty(),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (images.isNotEmpty()) {
                        FoliaTextButton(
                            text = "清空全部",
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    images.forEach { TemperaImageStore.delete(ctx, it.id) }
                                }
                                setImages(emptyList())
                            },
                            color = colors.textSecondary,
                        )
                    }
                    if (images.size < 16) {
                        FoliaTextButton(
                            text = "添加图片",
                            onClick = { pickImage.launch(arrayOf("image/*")) },
                            color = colors.accent,
                        )
                    }
                }
            },
        )
        StyleSegmentedRow(
            title = "图层位置",
            options = TemperaLayerImageDepth.entries.toList(),
            selected = settings.temperaLayerImageDepth,
            label = { if (it == TemperaLayerImageDepth.BACK) "歌词之后" else "歌词之前" },
            onSelect = { onSetting(LyricStyleKeys.TEMPERA_LAYER_IMAGE_DEPTH, (it as TemperaLayerImageDepth).key) },
        )
        StyleSliderRow(
            title = "出现频率",
            key = LyricStyleKeys.TEMPERA_LAYER_IMAGE_FREQUENCY,
            value = settings.temperaLayerImageFrequency,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
    }
    FoliaSettingsGroup(title = "渲染质量") {
        StyleSliderRow(
            title = "纹理分辨率",
            key = LyricStyleKeys.TEMPERA_TEXTURE_RESOLUTION,
            value = settings.temperaTextureResolution,
            min = 0.5f,
            max = 4f,
            step = 0.25f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        FoliaSettingRow(
            title = "提高纹理分辨率会增加 GPU 显存占用和渲染负载，可能影响性能。",
        )
    }
    FoliaSettingsGroup(title = "渲染") {
        StyleSegmentedRow(
            title = "歌词画布分辨率",
            options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
            selected = settings.temperaRenderScale,
            label = { if (it == "global") "跟随全局" else "${it}×" },
            onSelect = { onSetting(LyricStyleKeys.TEMPERA_RENDER_SCALE, it.toString()) },
            first = true,
        )
        StyleSegmentedRow(
            title = "歌词画布抗锯齿",
            options = listOf("global", "on", "off"),
            selected = settings.temperaRenderAntialias,
            label = {
                when (it) {
                    "on" -> "开"
                    "off" -> "关"
                    else -> "跟随全局"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.TEMPERA_RENDER_ANTIALIAS, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "动态与调色") {
        StyleSliderRow(
            title = "镜头运动强度",
            key = LyricStyleKeys.TEMPERA_CAMERA_INTENSITY,
            value = settings.temperaCameraIntensity,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "逐字动势",
            key = LyricStyleKeys.TEMPERA_GLYPH_MOTION,
            value = settings.temperaGlyphMotion,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "逐字入场时序",
            subtitle = "0 = 每字用同样的短窗口快速落位，切镜前画面已静止，适合快歌；1 = 整个分镜的字精确落在歌词结束那一刻，全程都在动，适合慢歌。",
            key = LyricStyleKeys.TEMPERA_GLYPH_SETTLE_STRETCH,
            value = settings.temperaGlyphSettleStretch,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        FoliaSettingRow(
            title = "墨染奥行强度",
            subtitle = "需在智能动感里开启「墨染奥行」；墨渍浓淡用那里的效果强度。",
        )
        StyleSliderRow(
            title = "景深",
            key = LyricStyleKeys.TEMPERA_DEPTH_OF_FIELD,
            value = settings.temperaDepthOfField,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            sub = true,
        )
        StyleSliderRow(
            title = "镜头平移",
            key = LyricStyleKeys.TEMPERA_DEPTH_PAN,
            value = settings.temperaDepthPan,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            sub = true,
        )
        StyleSliderRow(
            title = "歌词远近",
            key = LyricStyleKeys.TEMPERA_GLYPH_DEPTH,
            value = settings.temperaGlyphDepth,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            sub = true,
        )
        FoliaSettingRow(
            title = "色彩模式",
            stacked = true,
            trailing = {
                FoliaPictureChoice(
                    options = TemperaColorMode.entries.toList(),
                    selected = settings.temperaColorMode,
                    onSelect = { onSetting(LyricStyleKeys.TEMPERA_COLOR_MODE, it.key) },
                    label = { it.label },
                    columns = 3,
                    preview = { mode ->
                        val paper = colors.background
                        val ink = colors.primary
                        val blockA = if (mode == TemperaColorMode.MONO) colors.textSecondary else colors.accent
                        val blockB = if (mode == TemperaColorMode.MONO) colors.fill else colors.primary
                        val blockC = if (mode == TemperaColorMode.GRADIENT) colors.secondary else colors.fill2
                        Box(Modifier.fillMaxSize().background(paper)) {
                            Box(
                                Modifier
                                    .padding(start = 8.dp, top = 8.dp)
                                    .width(22.dp)
                                    .height(3.dp)
                                    .background(ink, RoundedCornerShape(1.dp)),
                            )
                            Row(
                                modifier = Modifier.fillMaxSize().padding(top = 20.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Box(Modifier.weight(1f).fillMaxWidth().height(22.dp).background(blockA))
                                Box(Modifier.weight(1f).fillMaxWidth().height(28.dp).background(blockB))
                                Box(Modifier.weight(1f).fillMaxWidth().height(34.dp).background(blockC))
                            }
                        }
                    },
                )
            },
        )
    }
    FoliaSettingsGroup(title = "后处理") {
        StyleToggleRow(
            title = "整体后处理滤镜",
            checked = settings.temperaPostProcessEnabled,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED, it.toString()) },
            first = true,
        )
        if (settings.temperaPostProcessEnabled) {
            StyleToggleRow(
                title = "后处理纹理压缩",
                subtitle = "开启后后处理在 1x 纹理上运算再拉伸到画布，降低GPU和显存压力",
                checked = settings.temperaPostProcessTextureCompression,
                onChange = { onSetting(LyricStyleKeys.TEMPERA_POST_PROCESS_TEXTURE_COMPRESSION, it.toString()) },
                sub = true,
            )
            StyleSliderRow(
                title = "胶片颗粒",
                key = LyricStyleKeys.TEMPERA_POST_PROCESS_GRAIN,
                value = settings.temperaPostProcessGrain,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "对比度增强",
                key = LyricStyleKeys.TEMPERA_POST_PROCESS_CONTRAST,
                value = settings.temperaPostProcessContrast,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "RGB 色差",
                key = LyricStyleKeys.TEMPERA_POST_PROCESS_RGB_SHIFT,
                value = settings.temperaPostProcessRgbShift,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "暗角",
                key = LyricStyleKeys.TEMPERA_POST_PROCESS_VIGNETTE,
                value = settings.temperaPostProcessVignette,
                min = 0f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "透镜扭曲",
                key = LyricStyleKeys.TEMPERA_POST_PROCESS_LENS_DISTORTION,
                value = settings.temperaPostProcessLensDistortion,
                min = 0f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
        }
    }
    FoliaSettingsGroup(title = "歌词分镜") {
        StyleToggleRow(
            title = "整句显示歌词",
            subtitle = "关闭时一句歌词按 2~4 词切成多个分镜，字号可以放得很大；开启后整句留在同一个分镜里，长句会自动缩小字号。",
            checked = settings.temperaWholeLineLyrics,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_WHOLE_LINE_LYRICS, it.toString()) },
            first = true,
        )
    }
    FoliaSettingsGroup(title = "显示内容") {
        StyleToggleRow(
            title = "色块场景",
            checked = settings.temperaShowBlocks,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_BLOCKS, it.toString()) },
            first = true,
        )
        StyleToggleRow(
            title = "装饰元素",
            checked = settings.temperaShowDecor,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_DECOR, it.toString()) },
        )
        StyleToggleRow(
            title = "边角线框",
            checked = settings.temperaShowCornerMarks,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_SHOW_CORNER_MARKS, it.toString()) },
        )
        StyleToggleRow(
            title = "文字动态反色",
            checked = settings.temperaTextInversion,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_TEXT_INVERSION, it.toString()) },
        )
        StyleToggleRow(
            title = "场景转场",
            checked = settings.temperaEnableTransitions,
            onChange = { onSetting(LyricStyleKeys.TEMPERA_ENABLE_TRANSITIONS, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 镜台（diorama）
// ---------------------------------------------------------------------------
@Composable
private fun DioramaSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "镜台参数") {
        StyleSliderRow(
            title = "镜头速度",
            key = LyricStyleKeys.DIORAMA_CAMERA_SPEED,
            value = settings.dioramaCameraSpeed,
            min = 0.55f,
            max = 1.85f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "运动幅度",
            key = LyricStyleKeys.DIORAMA_MOTION_AMOUNT,
            value = settings.dioramaMotionAmount,
            min = 0.4f,
            max = 1.6f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "点云音频响应",
            key = LyricStyleKeys.DIORAMA_AUDIO_REACTIVITY,
            value = settings.dioramaAudioReactivity,
            min = 0f,
            max = 1.5f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        DioramaEffectRow(
            label = "普通辉光跟唱",
            enabled = settings.dioramaGlowEnabled,
            intensity = settings.dioramaGlowIntensity,
            onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_GLOW_ENABLED, it.toString()) },
            onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_GLOW_INTENSITY, it.toString()) },
        )
        DioramaEffectRow(
            label = "灵魂出窍跟唱",
            enabled = settings.dioramaSoulEnabled,
            intensity = settings.dioramaSoulIntensity,
            onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_SOUL_ENABLED, it.toString()) },
            onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_SOUL_INTENSITY, it.toString()) },
            subEffect = Triple("当前字出窍", settings.dioramaSoulActiveEnabled) {
                onSetting(LyricStyleKeys.DIORAMA_SOUL_ACTIVE_ENABLED, it.toString())
            },
        )
        DioramaEffectRow(
            label = "渐变跟唱",
            enabled = settings.dioramaGradientEnabled,
            intensity = settings.dioramaGradientIntensity,
            onEnabledChange = { onSetting(LyricStyleKeys.DIORAMA_GRADIENT_ENABLED, it.toString()) },
            onIntensityChange = { onSetting(LyricStyleKeys.DIORAMA_GRADIENT_INTENSITY, it.toString()) },
        )
        StyleToggleRow(
            title = "关键字着色",
            checked = settings.dioramaKeywordColoringEnabled,
            onChange = { onSetting(LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED, it.toString()) },
        )
        DioramaFoldRow(
            label = "点云几何",
            checked = settings.dioramaGeometryEnabled,
            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED, it.toString()) },
        ) {
            StyleSegmentedRow(
                title = "几何形态",
                options = DioramaGeometryMode.entries.toList(),
                selected = settings.dioramaGeometryMode,
                label = { (it as DioramaGeometryMode).label },
                onSelect = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_MODE, (it as DioramaGeometryMode).key) },
                enabled = settings.dioramaGeometryEnabled,
                sub = true,
            )
            if (settings.dioramaGeometryMode == DioramaGeometryMode.CLOUDS) {
                StyleToggleRow(
                    title = "点云立方体",
                    checked = settings.dioramaGeometryStrands,
                    onChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_STRANDS, it.toString()) },
                    enabled = settings.dioramaGeometryEnabled,
                    sub = true,
                )
                StyleToggleRow(
                    title = "点云圆柱体",
                    checked = settings.dioramaGeometryBlobs,
                    onChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_BLOBS, it.toString()) },
                    enabled = settings.dioramaGeometryEnabled,
                    sub = true,
                )
                StyleToggleRow(
                    title = "三角晶体",
                    checked = settings.dioramaGeometryRibbons,
                    onChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RIBBONS, it.toString()) },
                    enabled = settings.dioramaGeometryEnabled,
                    sub = true,
                )
                StyleToggleRow(
                    title = "点云圆环",
                    checked = settings.dioramaGeometryRings,
                    onChange = { onSetting(LyricStyleKeys.DIORAMA_GEOMETRY_RINGS, it.toString()) },
                    enabled = settings.dioramaGeometryEnabled,
                    sub = true,
                )
            }
            StyleSliderRow(
                title = "点云密度",
                key = LyricStyleKeys.DIORAMA_PARTICLE_DENSITY,
                value = settings.dioramaParticleDensity.toFloat(),
                min = DioramaConst.PARTICLE_DENSITY_MIN.toFloat(),
                max = DioramaConst.PARTICLE_DENSITY_MAX.toFloat(),
                step = DioramaConst.PARTICLE_DENSITY_STEP.toFloat(),
                format = { "${it.roundToInt()}" },
                onSetting = { key, value -> onSetting(key, value.toFloatOrNull()?.roundToInt().toString()) },
                enabled = settings.dioramaGeometryEnabled,
                sub = true,
            )
            StyleSliderRow(
                title = "点云整体体积",
                key = LyricStyleKeys.DIORAMA_PARTICLE_SCALE,
                value = settings.dioramaParticleScale,
                min = DioramaConst.PARTICLE_SCALE_MIN.toFloat(),
                max = DioramaConst.PARTICLE_SCALE_MAX.toFloat(),
                step = DioramaConst.PARTICLE_SCALE_STEP.toFloat(),
                format = ::styleTimes,
                onSetting = onSetting,
                enabled = settings.dioramaGeometryEnabled,
                sub = true,
            )
            StyleToggleRow(
                title = "点云整体辉光",
                checked = settings.dioramaParticleGlowEnabled,
                onChange = { onSetting(LyricStyleKeys.DIORAMA_PARTICLE_GLOW_ENABLED, it.toString()) },
                enabled = settings.dioramaGeometryEnabled,
                sub = true,
            )
            if (settings.dioramaParticleGlowEnabled) {
                StyleSliderRow(
                    title = "辉光强度",
                    key = LyricStyleKeys.DIORAMA_PARTICLE_GLOW_INTENSITY,
                    value = settings.dioramaParticleGlowIntensity,
                    min = DioramaConst.PARTICLE_GLOW_INTENSITY_MIN.toFloat(),
                    max = DioramaConst.PARTICLE_GLOW_INTENSITY_MAX.toFloat(),
                    step = DioramaConst.PARTICLE_GLOW_INTENSITY_STEP.toFloat(),
                    format = ::stylePercent,
                    onSetting = onSetting,
                    enabled = settings.dioramaGeometryEnabled,
                    sub = true,
                )
            }
        }
        DioramaFoldRow(
            label = "背景粒子",
            checked = settings.dioramaShowParticles,
            onCheckedChange = { onSetting(LyricStyleKeys.DIORAMA_SHOW_PARTICLES, it.toString()) },
        ) {
            StyleSliderRow(
                title = "圆周密度",
                key = LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE,
                value = settings.dioramaBackgroundParticleCircumference.toFloat(),
                min = DioramaConst.MOTE_CIRCUMFERENCE_MIN.toFloat(),
                max = DioramaConst.MOTE_CIRCUMFERENCE_MAX.toFloat(),
                step = DioramaConst.MOTE_CIRCUMFERENCE_STEP.toFloat(),
                format = { "${it.roundToInt()}" },
                onSetting = { key, value -> onSetting(key, value.toFloatOrNull()?.roundToInt().toString()) },
                enabled = settings.dioramaShowParticles,
                sub = true,
            )
            StyleSliderRow(
                title = "径向密度",
                key = LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_RADIAL,
                value = settings.dioramaBackgroundParticleRadial.toFloat(),
                min = DioramaConst.MOTE_RADIAL_MIN.toFloat(),
                max = DioramaConst.MOTE_RADIAL_MAX.toFloat(),
                step = DioramaConst.MOTE_RADIAL_STEP.toFloat(),
                format = { "${it.roundToInt()}" },
                onSetting = { key, value -> onSetting(key, value.toFloatOrNull()?.roundToInt().toString()) },
                enabled = settings.dioramaShowParticles,
                sub = true,
            )
        }
    }
    FoliaSettingsGroup(title = "渲染") {
        StyleSegmentedRow(
            title = "歌词画布分辨率",
            options = listOf("global", "0.5", "0.75", "1", "1.5", "2"),
            selected = settings.dioramaRenderScale,
            label = { if (it == "global") "跟随全局" else "${it}×" },
            onSelect = { onSetting(LyricStyleKeys.DIORAMA_RENDER_SCALE, it.toString()) },
            first = true,
        )
        StyleSegmentedRow(
            title = "歌词画布抗锯齿",
            options = listOf("global", "on", "off"),
            selected = settings.dioramaRenderAntialias,
            label = {
                when (it) {
                    "on" -> "开"
                    "off" -> "关"
                    else -> "跟随全局"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 调谐（tune）
// ---------------------------------------------------------------------------
@Composable
private fun TuneSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    val uriHandler = LocalUriHandler.current
    FoliaSettingsGroup(title = "场景") {
        StyleSegmentedRow(
            title = "场景",
            subtitle = "「自动」按歌曲挑场景；选定一个以后每首歌都用它。",
            options = TuneSceneChoice.entries.toList(),
            selected = settings.tuneScene,
            label = { (it as TuneSceneChoice).label },
            onSelect = { onSetting(LyricStyleKeys.TUNE_SCENE, (it as TuneSceneChoice).key) },
            first = true,
        )
        StyleToggleRow(
            title = "关键字着色",
            subtitle = "主题里的关键字在歌词横幅上各用自己的颜色；关掉后和别的字一样是墨色。",
            checked = settings.tuneKeywordColors,
            onChange = { onSetting(LyricStyleKeys.TUNE_KEYWORD_COLORS, it.toString()) },
        )
    }
    FoliaSettingsGroup(
        title = "角色与场景装饰",
        foot = "像素歌词用的是基于 Fusion Pixel Font 的子集（合并了 Ark Pixel、Galmuri、BoutiqueBitmap9x9），按 SIL Open Font License 1.1 授权。",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        ) {
            FoliaPictureChoice(
                options = TuneCharacter.entries.toList(),
                selected = settings.tuneCharacter,
                onSelect = { onSetting(LyricStyleKeys.TUNE_CHARACTER, it.id) },
                label = { it.label },
                columns = 4,
                preview = { character ->
                    Image(
                        bitmap = rememberTunePortrait(character),
                        contentDescription = character.label,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.None,
                    )
                },
            )
        }
    }
    FoliaSettingsGroup(bare = true) {
        FoliaSettingRow(
            first = true,
            trailing = {
                FoliaTextButton(
                    text = "字体主页",
                    onClick = { uriHandler.openUri("https://github.com/TakWolf/fusion-pixel-font") },
                    color = FoliaTheme.colors.accent,
                )
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 花火（hanabi）
// ---------------------------------------------------------------------------
@Composable
private fun HanabiSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "烟花") {
        StyleSliderRow(
            title = "火花数量",
            key = LyricStyleKeys.HANABI_SPARK_AMOUNT,
            value = settings.hanabiSparkAmount,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "烟花辉光",
            key = LyricStyleKeys.HANABI_GLOW,
            value = settings.hanabiGlow,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "副歌辉光",
            subtitle = "副歌时整个画面亮起一层辉光，副歌开始时慢慢亮起、结束时收回。副歌按歌词判断：歌词自带的标记，或按重复的歌词识别。",
            key = LyricStyleKeys.HANABI_CHORUS_BLOOM,
            value = settings.hanabiChorusBloom,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "整体辉光",
            subtitle = "整首歌常驻的全屏辉光，叠在副歌辉光下面。0 时只有副歌亮。",
            key = LyricStyleKeys.HANABI_BLOOM,
            value = settings.hanabiBloom,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "升空尾迹",
            subtitle = "每发烟花先从画面底边升空再开花，把一个镜头接到下一个镜头。",
            checked = settings.hanabiLaunches,
            onChange = { onSetting(LyricStyleKeys.HANABI_LAUNCHES, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "画面") {
        StyleSliderRow(
            title = "夜空",
            subtitle = "烟花底下的一层夜空渐变。调低会透出共享背景；低于一半时配色按主题背景色取。",
            key = LyricStyleKeys.HANABI_SKY,
            value = settings.hanabiSky,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "上升",
            subtitle = "镜头之间摄影机往上走多远。0 时每个镜头原地切换。",
            key = LyricStyleKeys.HANABI_RISE_SPEED,
            value = settings.hanabiRiseSpeed,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "旋转",
            subtitle = "镜头之间整个画面随上升一起大角度转过去，段落转场也带着转。0 时不转。",
            key = LyricStyleKeys.HANABI_SPIN,
            value = settings.hanabiSpin,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "环境火星",
            key = LyricStyleKeys.HANABI_AMBIENT,
            value = settings.hanabiAmbient,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "画框",
            checked = settings.hanabiOverlayFrame,
            onChange = { onSetting(LyricStyleKeys.HANABI_OVERLAY_FRAME, it.toString()) },
        )
    }
    FoliaSettingsGroup(title = "文字") {
        StyleToggleRow(
            title = "仅显示歌词文字",
            subtitle = "只画歌词和它的字底色块、逐字动画；烟花、贴纸、夜空和画框都不画。",
            checked = settings.hanabiTextOnly,
            onChange = { onSetting(LyricStyleKeys.HANABI_TEXT_ONLY, it.toString()) },
            first = true,
        )
        StyleSliderRow(
            title = "文字动作",
            key = LyricStyleKeys.HANABI_TEXT_MOTION,
            value = settings.hanabiTextMotion,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "字底色块",
            key = LyricStyleKeys.HANABI_BLOCK_OPACITY,
            value = settings.hanabiBlockOpacity,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
    }
    FoliaSettingsGroup(title = "装饰") {
        StyleSliderRow(
            title = "PV 拼贴",
            subtitle = "歌词周围的电影胶片、剪切线、蕾丝花边、重复字、贴纸、胶带和主题图标。",
            key = LyricStyleKeys.HANABI_COLLAGE,
            value = settings.hanabiCollage,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "MG 装饰件",
            key = LyricStyleKeys.HANABI_ORNAMENT_AMOUNT,
            value = settings.hanabiOrnamentAmount,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::stylePlain,
            onSetting = onSetting,
        )
    }
    FoliaSettingsGroup(title = "配色") {
        StyleSegmentedRow(
            title = "配色",
            subtitle = "混合会把每个镜头的鲜艳配色往主题强调色偏。",
            options = HanabiColorMode.entries.toList(),
            selected = settings.hanabiColorMode,
            label = {
                when (it) {
                    HanabiColorMode.MIXED -> "混合"
                    HanabiColorMode.VIVID -> "鲜艳"
                    else -> "主题"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.HANABI_COLOR_MODE, (it as HanabiColorMode).key) },
            first = true,
        )
    }
    FoliaSettingsGroup(title = "性能") {
        StyleSegmentedRow(
            title = "画质",
            subtitle = "均衡 / 省电会降低烟花辉光的分辨率，省电还会少画一些环境火星；歌词和全屏辉光仍是全分辨率。集成显卡上卡顿时可以试试。",
            options = listOf("", "full", "balanced", "low"),
            selected = settings.hanabiRenderQuality,
            label = {
                when (it) {
                    "full" -> "全分辨率"
                    "balanced" -> "均衡"
                    "low" -> "省电"
                    else -> "跟随性能"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.HANABI_RENDER_QUALITY, it.toString()) },
            first = true,
        )
    }
}

// ---------------------------------------------------------------------------
// 商籁（sonnet）
// ---------------------------------------------------------------------------
@Composable
private fun SonnetSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "渲染质量") {
        StyleSliderRow(
            title = "纹理分辨率",
            key = LyricStyleKeys.SONNET_TEXTURE_RESOLUTION,
            value = settings.sonnetTextureResolution,
            min = 0.5f,
            max = 4f,
            step = 0.25f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        FoliaSettingRow(
            title = "提高纹理分辨率会增加 GPU 显存占用和渲染负载，可能影响性能。",
        )
    }
    FoliaSettingsGroup(title = "动态与构图") {
        StyleSliderRow(
            title = "镜头运动强度",
            key = LyricStyleKeys.SONNET_CAMERA_INTENSITY,
            value = settings.sonnetCameraIntensity,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "文字动势",
            key = LyricStyleKeys.SONNET_TYPOGRAPHY_MOTION,
            value = settings.sonnetTypographyMotion,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "背景短线密度",
            key = LyricStyleKeys.SONNET_MG_DENSITY,
            value = settings.sonnetMgDensity,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
    }
    FoliaSettingsGroup(title = "后处理") {
        StyleToggleRow(
            title = "整体后处理滤镜",
            checked = settings.sonnetPostProcessEnabled,
            onChange = { onSetting(LyricStyleKeys.SONNET_POST_PROCESS_ENABLED, it.toString()) },
            first = true,
        )
        if (settings.sonnetPostProcessEnabled) {
            StyleSliderRow(
                title = "胶片颗粒",
                key = LyricStyleKeys.SONNET_POST_PROCESS_GRAIN,
                value = settings.sonnetPostProcessGrain,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "对比度增强",
                key = LyricStyleKeys.SONNET_POST_PROCESS_CONTRAST,
                value = settings.sonnetPostProcessContrast,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "RGB 色差",
                key = LyricStyleKeys.SONNET_POST_PROCESS_RGB_SHIFT,
                value = settings.sonnetPostProcessRgbShift,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "暗角",
                key = LyricStyleKeys.SONNET_POST_PROCESS_VIGNETTE,
                value = settings.sonnetPostProcessVignette,
                min = 0f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "透镜扭曲",
                key = LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISTORTION,
                value = settings.sonnetPostProcessLensDistortion,
                min = 0f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "透镜色散",
                key = LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISPERSION,
                value = settings.sonnetPostProcessLensDispersion,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "半调网点",
                key = LyricStyleKeys.SONNET_POST_PROCESS_HALFTONE,
                value = settings.sonnetPostProcessHalftone,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
        }
    }
    FoliaSettingsGroup(title = "显示内容") {
        StyleSegmentedRow(
            title = "外层边框",
            options = listOf("none", "frame", "full"),
            selected = settings.sonnetOuterFrameMode,
            label = {
                when (it) {
                    "none" -> "完全隐藏"
                    "frame" -> "仅显示框架"
                    else -> "完全显示"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.SONNET_OUTER_FRAME_MODE, it.toString()) },
            first = true,
        )
        StyleToggleRow(
            title = "仅显示文字",
            checked = settings.sonnetShowOnlyText,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_ONLY_TEXT, it.toString()) },
        )
        StyleToggleRow(
            title = "轨迹线",
            checked = settings.sonnetShowGuide,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_GUIDE, it.toString()) },
        )
        StyleToggleRow(
            title = "主场景",
            checked = settings.sonnetShowBackgroundMg,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_MG, it.toString()) },
        )
        StyleToggleRow(
            title = "文字浮标",
            checked = settings.sonnetShowFixedGeo,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_FIXED_GEO, it.toString()) },
        )
        StyleToggleRow(
            title = "巨型装饰镂空文字",
            checked = settings.sonnetShowGiantDecorativeText,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_GIANT_DECORATIVE_TEXT, it.toString()) },
        )
        StyleToggleRow(
            title = "背景装饰",
            checked = settings.sonnetShowBackgroundDecor,
            onChange = { onSetting(LyricStyleKeys.SONNET_SHOW_BACKGROUND_DECOR, it.toString()) },
        )
        StyleToggleRow(
            title = "场景转场",
            checked = settings.sonnetEnableTransitions,
            onChange = { onSetting(LyricStyleKeys.SONNET_ENABLE_TRANSITIONS, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 米偌（miro）
// ---------------------------------------------------------------------------
@Composable
private fun MiroSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "米偌") {
        StyleToggleRow(
            title = "雾笺 · 雪夜街道",
            subtitle = "用轻量版雾笺街景和飘雪替换纸面。与背景透明互斥，播放页透明时透出桌面。",
            checked = settings.miroSnowNight,
            onChange = { checked ->
                if (checked) {
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "true")
                } else {
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                }
            },
            first = true,
        )
        StyleToggleRow(
            title = "主歌词与译文互换",
            subtitle = "逐笔书写译文，原文放在下方。没有译文的行照常书写原文。",
            checked = settings.miroSwapTranslation,
            onChange = { onSetting(LyricStyleKeys.MIRO_SWAP_TRANSLATION, it.toString()) },
        )
        StyleToggleRow(
            title = "背景透明",
            subtitle = "隐藏米偌的纸面和波纹，显示所选背景。播放页透明时透出桌面。",
            checked = settings.miroTransparent,
            onChange = { checked ->
                if (checked) {
                    onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "true")
                } else {
                    onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
                }
            },
        )
        StyleToggleRow(
            title = "关键字着色",
            checked = settings.miroKeywordColors,
            onChange = { onSetting(LyricStyleKeys.MIRO_KEYWORD_COLORS, it.toString()) },
        )
        StyleSliderRow(
            title = "主题色占比",
            subtitle = "0% 使用米偌原色，100% 让纸面、波纹、歌词和字幕跟随主题。",
            key = LyricStyleKeys.MIRO_THEME_COLOR_MIX,
            value = settings.miroThemeColorMix,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePercent,
            onSetting = onSetting,
            enabled = !settings.miroSnowNight,
        )
    }
}

// ---------------------------------------------------------------------------
// 回环（claddagh）
// ---------------------------------------------------------------------------
@Composable
private fun CladdaghSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "回环参数") {
        StyleSliderRow(
            title = "主歌词放大倍率",
            key = LyricStyleKeys.CLADDAGH_FOCUS_SCALE_RATIO,
            value = settings.claddaghFocusScaleRatio,
            min = 0f,
            max = 1.5f,
            step = 0.05f,
            format = { styleTimes(it + 1f) },
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "轨道半径",
            key = LyricStyleKeys.CLADDAGH_RADIUS_SCALE,
            value = settings.claddaghRadiusScale,
            min = 0.5f,
            max = 1.5f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "左右位置",
            key = LyricStyleKeys.CLADDAGH_POSITION_X,
            value = settings.claddaghPositionX,
            min = -40f,
            max = 40f,
            step = 1f,
            format = ::styleSignedPercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "上下位置",
            key = LyricStyleKeys.CLADDAGH_POSITION_Y,
            value = settings.claddaghPositionY,
            min = -40f,
            max = 40f,
            step = 1f,
            format = ::styleSignedPercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "轨道倾斜度",
            key = LyricStyleKeys.CLADDAGH_ELLIPSE_TILT_DEG,
            value = settings.claddaghEllipseTiltDeg,
            min = 0f,
            max = 60f,
            step = 1f,
            format = ::styleDegrees,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "中间轴线",
            checked = settings.claddaghShowAxisLine,
            onChange = { onSetting(LyricStyleKeys.CLADDAGH_SHOW_AXIS_LINE, it.toString()) },
        )
        StyleSliderRow(
            title = "主歌词字符间距",
            key = LyricStyleKeys.CLADDAGH_LETTER_SPACING_OFFSET,
            value = settings.claddaghLetterSpacingOffset,
            min = -5f,
            max = 20f,
            step = 0.5f,
            format = ::styleSpacingPx,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "显示翻译",
            checked = settings.claddaghShowTranslation,
            onChange = { onSetting(LyricStyleKeys.CLADDAGH_SHOW_TRANSLATION, it.toString()) },
        )
        if (settings.claddaghShowTranslation) {
            StyleSliderRow(
                title = "翻译放大倍率",
                key = LyricStyleKeys.CLADDAGH_TRANSLATION_SCALE,
                value = settings.claddaghTranslationScale,
                min = 0.5f,
                max = 2f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
                sub = true,
            )
            StyleSliderRow(
                title = "翻译字符间距",
                key = LyricStyleKeys.CLADDAGH_TRANSLATION_LETTER_SPACING_OFFSET,
                value = settings.claddaghTranslationLetterSpacingOffset,
                min = -5f,
                max = 20f,
                step = 0.5f,
                format = ::styleSpacingPx,
                onSetting = onSetting,
                sub = true,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 浮名（fume）
// ---------------------------------------------------------------------------
@Composable
private fun FumeSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    FoliaSettingsGroup(title = "浮名参数") {
        StyleToggleRow(
            title = "隐藏打印方块",
            checked = settings.fumeHidePrintSymbols,
            onChange = { onSetting(LyricStyleKeys.FUME_HIDE_PRINT_SYMBOLS, it.toString()) },
            first = true,
        )
        StyleToggleRow(
            title = "通用几何图形",
            checked = !settings.fumeDisableGeometricBackground,
            onChange = { onSetting(LyricStyleKeys.FUME_DISABLE_GEOMETRIC_BACKGROUND, (!it).toString()) },
        )
        StyleSliderRow(
            title = "世界背景物体透明度",
            key = LyricStyleKeys.FUME_BACKGROUND_OBJECT_OPACITY,
            value = settings.fumeBackgroundObjectOpacity,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "文字停留比例",
            key = LyricStyleKeys.FUME_TEXT_HOLD_RATIO,
            value = settings.fumeTextHoldRatio,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "摄影机移动速度",
            key = LyricStyleKeys.FUME_CAMERA_SPEED,
            value = settings.fumeCameraSpeed,
            min = 0.55f,
            max = 1.85f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSegmentedRow(
            title = "摄影机追焦方式",
            options = FumeCameraTrackingMode.entries.toList(),
            selected = settings.fumeCameraTrackingMode,
            label = { if (it == FumeCameraTrackingMode.STEPPED) "定格" else "平滑" },
            onSelect = {
                onSetting(LyricStyleKeys.FUME_CAMERA_TRACKING_MODE, (it as FumeCameraTrackingMode).key)
            },
        )
        StyleSliderRow(
            title = "当前句辉光强度",
            key = LyricStyleKeys.FUME_GLOW_INTENSITY,
            value = settings.fumeGlowIntensity,
            min = 0f,
            max = 1.8f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "大标题比例",
            key = LyricStyleKeys.FUME_HERO_SCALE,
            value = settings.fumeHeroScale,
            min = 0.82f,
            max = 1.32f,
            step = 0.02f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "手写笔画",
            subtitle = "按笔顺写出正在唱的汉字和假名，用笔顺模型生成",
            checked = settings.fumeHandwriting,
            onChange = { onSetting(LyricStyleKeys.FUME_HANDWRITING, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 时计（pendolo）
// ---------------------------------------------------------------------------
@Composable
private fun PendoloSettingsPanel(settings: LyricStyleSettings, onSetting: (String, String) -> Unit) {
    val defaults = LyricStyleSettings.DEFAULT
    val mirrored = settings.pendoloMirrorLayout
    val hubView = settings.pendoloHubView

    fun matches(target: Map<String, Any>): Boolean = target.all { (name, expected) ->
        when (name) {
            "mirrorLayout" -> settings.pendoloMirrorLayout == expected
            "wheelCenterX" -> kotlin.math.abs(settings.pendoloWheelCenterX - (expected as Float)) < 1e-6f
            "wheelCenterY" -> kotlin.math.abs(settings.pendoloWheelCenterY - (expected as Float)) < 1e-6f
            "arcRadius" -> kotlin.math.abs(settings.pendoloArcRadius - (expected as Float)) < 1e-6f
            "arcAngleDeg" -> kotlin.math.abs(settings.pendoloArcAngleDeg - (expected as Float)) < 1e-6f
            "tickSnappiness" -> kotlin.math.abs(settings.pendoloTickSnappiness - (expected as Float)) < 1e-6f
            "activeScale" -> kotlin.math.abs(settings.pendoloActiveScale - (expected as Float)) < 1e-6f
            "showGearDecor" -> settings.pendoloShowGearDecor == expected
            "showCenterGradient" -> settings.pendoloShowCenterGradient == expected
            "showCoverOnWatchFace" -> settings.pendoloShowCoverOnWatchFace == expected
            "enableLineGlow" -> settings.pendoloEnableLineGlow == expected
            "tiltDeg" -> kotlin.math.abs(settings.pendoloTiltDeg - (expected as Float)) < 1e-6f
            "tiltAxisDeg" -> kotlin.math.abs(settings.pendoloTiltAxisDeg - (expected as Float)) < 1e-6f
            "parallaxDepth" -> kotlin.math.abs(settings.pendoloParallaxDepth - (expected as Float)) < 1e-6f
            "hubView" -> settings.pendoloHubView == expected
            "hubViewHeight" -> kotlin.math.abs(settings.pendoloHubViewHeight - (expected as Float)) < 1e-6f
            "hubViewBack" -> kotlin.math.abs(settings.pendoloHubViewBack - (expected as Float)) < 1e-6f
            else -> true
        }
    }
    val groupDefaults = mapOf<String, Any>(
        "arcRadius" to defaults.pendoloArcRadius,
        "arcAngleDeg" to defaults.pendoloArcAngleDeg,
        "wheelCenterX" to defaults.pendoloWheelCenterX,
        "wheelCenterY" to defaults.pendoloWheelCenterY,
        "tickSnappiness" to defaults.pendoloTickSnappiness,
        "activeScale" to defaults.pendoloActiveScale,
        "showGearDecor" to defaults.pendoloShowGearDecor,
        "showCenterGradient" to defaults.pendoloShowCenterGradient,
        "showCoverOnWatchFace" to defaults.pendoloShowCoverOnWatchFace,
        "enableLineGlow" to defaults.pendoloEnableLineGlow,
        "mirrorLayout" to defaults.pendoloMirrorLayout,
        "tiltDeg" to defaults.pendoloTiltDeg,
        "tiltAxisDeg" to defaults.pendoloTiltAxisDeg,
        "parallaxDepth" to defaults.pendoloParallaxDepth,
        "hubView" to defaults.pendoloHubView,
        "hubViewHeight" to defaults.pendoloHubViewHeight,
        "hubViewBack" to defaults.pendoloHubViewBack,
    )
    val presetForward = groupDefaults + mapOf<String, Any>(
        "arcRadius" to 0.5f,
        "wheelCenterX" to 0.3f,
        "tickSnappiness" to 1.8f,
        "tiltDeg" to 40f,
        "tiltAxisDeg" to -10f,
        "parallaxDepth" to 2f,
        "mirrorLayout" to mirrored,
    )
    val presetTilt = groupDefaults + mapOf<String, Any>(
        "arcRadius" to 0.5f,
        "wheelCenterX" to 0.3f,
        "tiltDeg" to -53f,
        "tiltAxisDeg" to 66f,
        "parallaxDepth" to 1.65f,
        "mirrorLayout" to mirrored,
    )
    val presetHub = groupDefaults + mapOf<String, Any>(
        "hubView" to true,
        "hubViewHeight" to 1.4f,
        "hubViewBack" to 1.2f,
        "parallaxDepth" to 1f,
        "mirrorLayout" to mirrored,
    )
    fun applyPreset(target: Map<String, Any>) {
        fun f(name: String) = target[name] as Float
        fun b(name: String) = target[name] as Boolean
        onSetting(LyricStyleKeys.PENDOLO_MIRROR_LAYOUT, b("mirrorLayout").toString())
        onSetting(LyricStyleKeys.PENDOLO_WHEEL_CENTER_X, f("wheelCenterX").toString())
        onSetting(LyricStyleKeys.PENDOLO_ARC_RADIUS, f("arcRadius").toString())
        onSetting(LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG, f("arcAngleDeg").toString())
        onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW, b("hubView").toString())
        onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW_HEIGHT, f("hubViewHeight").toString())
        onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW_BACK, f("hubViewBack").toString())
        onSetting(LyricStyleKeys.PENDOLO_TILT_DEG, f("tiltDeg").toString())
        onSetting(LyricStyleKeys.PENDOLO_TILT_AXIS_DEG, f("tiltAxisDeg").toString())
        onSetting(LyricStyleKeys.PENDOLO_PARALLAX_DEPTH, f("parallaxDepth").toString())
        onSetting(LyricStyleKeys.PENDOLO_TICK_SNAPPINESS, f("tickSnappiness").toString())
        onSetting(LyricStyleKeys.PENDOLO_ACTIVE_SCALE, f("activeScale").toString())
        onSetting(LyricStyleKeys.PENDOLO_SHOW_GEAR_DECOR, (target["showGearDecor"] as PendoloGearDecor).key)
        onSetting(LyricStyleKeys.PENDOLO_SHOW_CENTER_GRADIENT, b("showCenterGradient").toString())
        onSetting(LyricStyleKeys.PENDOLO_SHOW_COVER_ON_WATCH_FACE, b("showCoverOnWatchFace").toString())
        onSetting(LyricStyleKeys.PENDOLO_ENABLE_LINE_GLOW, b("enableLineGlow").toString())
    }
    FoliaSettingsGroup(
        title = "时计参数",
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                FoliaButton(
                    onClick = { applyPreset(groupDefaults) },
                    text = "默认",
                    variant = FoliaButtonVariant.Quiet,
                    enabled = !matches(groupDefaults),
                )
                FoliaButton(
                    onClick = { applyPreset(presetForward) },
                    text = "预设 1",
                    variant = FoliaButtonVariant.Quiet,
                    enabled = !matches(presetForward),
                )
                FoliaButton(
                    onClick = { applyPreset(presetTilt) },
                    text = "预设 2",
                    variant = FoliaButtonVariant.Quiet,
                    enabled = !matches(presetTilt),
                )
                FoliaButton(
                    onClick = { applyPreset(presetHub) },
                    text = "预设 3",
                    variant = FoliaButtonVariant.Quiet,
                    enabled = !matches(presetHub),
                )
            }
        },
    ) {
        StyleToggleRow(
            title = "歌词左右镜像",
            checked = mirrored,
            onChange = { onSetting(LyricStyleKeys.PENDOLO_MIRROR_LAYOUT, it.toString()) },
            first = true,
        )
        StyleSliderRow(
            title = if (mirrored) "轮盘水平位置 (0 = 右边缘)" else "轮盘水平位置 (0 = 左边缘)",
            key = LyricStyleKeys.PENDOLO_WHEEL_CENTER_X,
            value = settings.pendoloWheelCenterX,
            min = -0.2f,
            max = 0.4f,
            step = 0.01f,
            format = { (if (it > 0f) "+" else "") + stylePercent(it) },
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "轮盘半径",
            key = LyricStyleKeys.PENDOLO_ARC_RADIUS,
            value = settings.pendoloArcRadius,
            min = 0.25f,
            max = 0.8f,
            step = 0.01f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "弧度角度",
            key = LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG,
            value = settings.pendoloArcAngleDeg,
            min = 40f,
            max = 160f,
            step = 5f,
            format = ::styleDegrees,
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "轮心视角（顺着刻度针看）",
            checked = hubView,
            onChange = { onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW, it.toString()) },
        )
        if (hubView) {
            StyleSliderRow(
                title = "视角高度",
                key = LyricStyleKeys.PENDOLO_HUB_VIEW_HEIGHT,
                value = settings.pendoloHubViewHeight,
                min = 0.4f,
                max = 3f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
            StyleSliderRow(
                title = "视角后退距离",
                key = LyricStyleKeys.PENDOLO_HUB_VIEW_BACK,
                value = settings.pendoloHubViewBack,
                min = 0.2f,
                max = 3f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
        } else {
            StyleSliderRow(
                title = "表盘倾斜",
                key = LyricStyleKeys.PENDOLO_TILT_DEG,
                value = settings.pendoloTiltDeg,
                min = -70f,
                max = 70f,
                step = 1f,
                format = ::styleDegrees,
                onSetting = onSetting,
            )
            StyleSliderRow(
                title = "倾斜轴方向 (0 = 水平)",
                key = LyricStyleKeys.PENDOLO_TILT_AXIS_DEG,
                value = settings.pendoloTiltAxisDeg,
                min = -90f,
                max = 90f,
                step = 1f,
                format = ::styleDegrees,
                onSetting = onSetting,
            )
        }
        StyleSliderRow(
            title = "分层视差（倾斜或轮心视角时生效）",
            key = LyricStyleKeys.PENDOLO_PARALLAX_DEPTH,
            value = settings.pendoloParallaxDepth,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "擒纵咬合力度",
            key = LyricStyleKeys.PENDOLO_TICK_SNAPPINESS,
            value = settings.pendoloTickSnappiness,
            min = 0.5f,
            max = 2f,
            step = 0.1f,
            format = { String.format(Locale.US, "%.1fx", it) },
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "聚焦句缩放",
            key = LyricStyleKeys.PENDOLO_ACTIVE_SCALE,
            value = settings.pendoloActiveScale,
            min = 1f,
            max = 1.6f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSegmentedRow(
            title = "机械齿轮饰线",
            options = PendoloGearDecor.entries.toList(),
            selected = settings.pendoloShowGearDecor,
            label = {
                when (it) {
                    PendoloGearDecor.NONE -> "无"
                    PendoloGearDecor.SUBTLE -> "半透明"
                    else -> "完整"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.PENDOLO_SHOW_GEAR_DECOR, (it as PendoloGearDecor).key) },
        )
        StyleToggleRow(
            title = "齿轮中央深色渐变",
            checked = settings.pendoloShowCenterGradient,
            onChange = { onSetting(LyricStyleKeys.PENDOLO_SHOW_CENTER_GRADIENT, it.toString()) },
        )
        StyleToggleRow(
            title = "表盘显示专辑封面",
            checked = settings.pendoloShowCoverOnWatchFace,
            onChange = { onSetting(LyricStyleKeys.PENDOLO_SHOW_COVER_ON_WATCH_FACE, it.toString()) },
        )
        StyleToggleRow(
            title = "线条发光效果",
            checked = settings.pendoloEnableLineGlow,
            onChange = { onSetting(LyricStyleKeys.PENDOLO_ENABLE_LINE_GLOW, it.toString()) },
        )
    }
}

// ---------------------------------------------------------------------------
// 雾笺（nebbia）
// ---------------------------------------------------------------------------
private fun toggledNebbia(choices: List<String>, on: List<String>, item: String, next: Boolean): List<String>? {
    val out = choices.filter { if (it == item) next else it in on }
    return out.ifEmpty { null }
}

@Composable
private fun NebbiaSettingsPanel(
    settings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
    playerTransparent: Boolean,
) {
    val aquarium = settings.nebbiaBehind == "aquarium"
    val snowNight = settings.nebbiaBehind == "snowNight"
    val sceneryKey = if (aquarium) "aqua" else "normal"
    fun sceneryLabel(part: String): String = when (sceneryKey to part) {
        "aqua" to "spot" -> "水面打下来的光"
        "aqua" to "buildings" -> "礁石和水草"
        "aqua" to "lights" -> "水草上的荧光粒子"
        "aqua" to "cars" -> "大气泡"
        "aqua" to "road" -> "沙底"
        "normal" to "spot" -> "聚光灯"
        "normal" to "buildings" -> "楼群"
        "normal" to "lights" -> "光斑"
        "normal" to "cars" -> "车灯"
        else -> "马路"
    }
    val layoutLabels = mapOf(
        "ribbon" to "横条",
        "lines2" to "两行错落",
        "lines3" to "三行错落",
        "cross" to "十字",
        "pillar" to "竖柱",
        "header" to "刊头",
        "badge" to "徽章",
        "columns" to "竖排几列",
        "orbit" to "环绕",
    )
    val appearLabels = mapOf("write" to "手指书写", "fade" to "慢慢显现", "breath" to "哈气后书写")
    val fadeLabels = mapOf("fog" to "慢慢起雾", "fingers" to "手指抹掉")

    // 窗外
    FoliaSettingsGroup(
        title = "窗外",
        foot = if (aquarium) {
            "水族箱里每样都能单独关掉，水和水面照下来的光一直都在。水母和荧光粒子的亮度跟着上面的「霓虹」。"
        } else {
            "窗外每样都能单独关掉，全关时只剩天色。光斑是霓虹、路灯和招牌；关掉马路时车灯和光斑也没有倒影。玻璃上的雨点在上面的滑块里调。"
        },
    ) {
        StyleSegmentedRow(
            title = "窗外",
            subtitle = if (playerTransparent) {
                "播放页透明时窗外固定透出后面；这里选的只决定水珠里折射什么（选共用背景时折射街景），关掉透明后照常画。"
            } else {
                "雨夜街景、梦海流萤（水族箱），或者用共用背景。用背景时雾变成一层半透明的雾（日间主题是白雾、夜间主题是深色的雾），擦开的字透出后面的背景；播放页透明时总是这样，透出的是桌面。"
            },
            options = NEBBIA_BEHIND,
            selected = settings.nebbiaBehind,
            label = {
                when (it) {
                    "night" -> "雨夜街景"
                    "snowNight" -> "雪夜街道"
                    "aquarium" -> "梦海流萤"
                    else -> "背景"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.NEBBIA_BEHIND, it.toString()) },
            first = true,
        )
        if (aquarium) {
            StyleSliderRow(
                title = "水母数量",
                key = LyricStyleKeys.NEBBIA_JELLIES,
                value = settings.nebbiaJellies.toFloat(),
                min = 0f,
                max = 24f,
                step = 1f,
                format = { "${it.roundToInt()}" },
                onSetting = { key, value -> onSetting(key, value.toFloatOrNull()?.roundToInt().toString()) },
            )
            StyleSliderRow(
                title = "水母大小",
                key = LyricStyleKeys.NEBBIA_JELLY_SIZE,
                value = settings.nebbiaJellySize,
                min = 0.5f,
                max = 1.8f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
            StyleSliderRow(
                title = "气泡多少",
                key = LyricStyleKeys.NEBBIA_BUBBLES,
                value = settings.nebbiaBubbles,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::stylePercent,
                onSetting = onSetting,
            )
        }
        NEBBIA_SCENERY.forEachIndexed { index, part ->
            StyleToggleRow(
                title = sceneryLabel(part),
                checked = part in settings.nebbiaScenery,
                onChange = { next ->
                    val updated = NEBBIA_SCENERY.filter { c -> if (c == part) next else c in settings.nebbiaScenery }
                    onSetting(LyricStyleKeys.NEBBIA_SCENERY, updated.joinToString(","))
                },
                enabled = !(settings.nebbiaBehind == "backdrop" && part != "spot"),
                first = !aquarium && index == 0,
            )
        }
        val rainDisabled = settings.nebbiaBehind == "backdrop" ||
            (!aquarium && ((!settings.nebbiaDirectWrite && settings.nebbiaGlass == "snow") ||
                snowNight || "spot" !in settings.nebbiaScenery || settings.nebbiaSpot <= 0f))
        StyleSegmentedRow(
            title = if (aquarium) "细气泡" else "窗外的雨",
            subtitle = if (aquarium) {
                "海底几个泉眼一直往上冒细泡；斜着冒时被水流带偏。"
            } else {
                "窗外的雨只在聚光灯的光柱里、玻璃擦干净的地方看得见；斜着落时随车速倾斜。玻璃选融雪时窗外不下雨，这项不管用。"
            },
            options = NEBBIA_RAIN,
            selected = settings.nebbiaRain,
            label = {
                when (it) {
                    "slant" -> "斜着"
                    "straight" -> "竖直"
                    else -> if (aquarium) "不冒" else "不下"
                }
            },
            onSelect = { onSetting(LyricStyleKeys.NEBBIA_RAIN, it.toString()) },
            enabled = !rainDisabled,
        )
    }

    // 雾上写字
    FoliaSettingsGroup(title = "雾上写字") {
        StyleToggleRow(
            title = "直接手写",
            subtitle = "在柔焦玻璃上逐笔写出歌词，保留背景模糊，不显示擦痕和水滴。关闭后恢复原来的玻璃和出入场效果。",
            checked = settings.nebbiaDirectWrite,
            onChange = { onSetting(LyricStyleKeys.NEBBIA_DIRECT_WRITE, it.toString()) },
            first = true,
        )
        val hideMist = settings.nebbiaDirectWrite && playerTransparent
        StyleSliderRow(
            title = "笔画粗细",
            key = LyricStyleKeys.NEBBIA_STROKE_WIDTH,
            value = settings.nebbiaStrokeWidth,
            min = 0.04f,
            max = 0.16f,
            step = 0.005f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "书写速度",
            key = LyricStyleKeys.NEBBIA_WRITE_SPEED,
            value = settings.nebbiaWriteSpeed,
            min = 0.4f,
            max = 2.5f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "手写歪斜",
            key = LyricStyleKeys.NEBBIA_JITTER,
            value = settings.nebbiaJitter,
            min = 0f,
            max = 1.5f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "手写变形",
            key = LyricStyleKeys.NEBBIA_WARP,
            value = settings.nebbiaWarp,
            min = 0f,
            max = 1.5f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "句尾画图标",
            key = LyricStyleKeys.NEBBIA_DOODLE,
            value = settings.nebbiaDoodle,
            min = 0f,
            max = 1f,
            step = 0.05f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        if (!hideMist) {
            StyleSliderRow(
                title = "雾气浓度",
                key = LyricStyleKeys.NEBBIA_MIST,
                value = settings.nebbiaMist,
                min = 0.2f,
                max = 1f,
                step = 0.01f,
                format = ::stylePercent,
                onSetting = onSetting,
            )
        }
        StyleSliderRow(
            title = "下一句开始后保持",
            key = LyricStyleKeys.NEBBIA_HOLD,
            value = settings.nebbiaHold,
            min = 0f,
            max = 6f,
            step = 0.1f,
            format = { String.format(Locale.US, "%.1fs", it) },
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = if (settings.nebbiaDirectWrite) "淡出" else "重新起雾用时",
            key = LyricStyleKeys.NEBBIA_REFOG,
            value = settings.nebbiaRefog,
            min = 0.5f,
            max = 12f,
            step = 0.5f,
            format = { String.format(Locale.US, "%.1fs", it) },
            onSetting = onSetting,
        )
        StyleToggleRow(
            title = "片尾写曲名和歌手",
            subtitle = "最后一句唱完后，在玻璃正中手写出曲名，下面写歌手，一直留到歌曲结束。",
            checked = settings.nebbiaCredits,
            onChange = { onSetting(LyricStyleKeys.NEBBIA_CREDITS, it.toString()) },
        )
    }

    if (!settings.nebbiaDirectWrite) {
        FoliaSettingsGroup(
            title = "出现",
            foot = "书写的两种开着几种就每句随机挑一种；慢慢显现和书写一起开时，只用在来不及写完的句子上。屏上写满时的哈气不受这里影响。",
        ) {
            NEBBIA_APPEAR_STYLES.forEachIndexed { index, item ->
                val checked = item in settings.nebbiaAppear
                val onlyOne = settings.nebbiaAppear.size == 1 && settings.nebbiaAppear.first() == item
                StyleToggleRow(
                    title = appearLabels[item] ?: item,
                    checked = checked,
                    onChange = { next ->
                        val list = toggledNebbia(NEBBIA_APPEAR_STYLES, settings.nebbiaAppear, item, next)
                        if (list != null) onSetting(LyricStyleKeys.NEBBIA_APPEAR, list.joinToString(","))
                    },
                    enabled = !onlyOne,
                    first = index == 0,
                )
            }
        }
        FoliaSettingsGroup(
            title = "消失",
            foot = "两种都开就每句随机。",
        ) {
            NEBBIA_FADE_STYLES.forEachIndexed { index, item ->
                val checked = item in settings.nebbiaFade
                val onlyOne = settings.nebbiaFade.size == 1 && settings.nebbiaFade.first() == item
                StyleToggleRow(
                    title = fadeLabels[item] ?: item,
                    checked = checked,
                    onChange = { next ->
                        val list = toggledNebbia(NEBBIA_FADE_STYLES, settings.nebbiaFade, item, next)
                        if (list != null) onSetting(LyricStyleKeys.NEBBIA_FADE, list.joinToString(","))
                    },
                    enabled = !onlyOne,
                    first = index == 0,
                )
            }
        }
    }

    FoliaSettingsGroup(
        title = "构图",
        foot = "每句在打开的构图里挑最合适的一种；实在放不下的长句仍按三行摆。",
    ) {
        NEBBIA_LAYOUTS.forEachIndexed { index, item ->
            val checked = item in settings.nebbiaLayouts
            val onlyOne = settings.nebbiaLayouts.size == 1 && settings.nebbiaLayouts.first() == item
            StyleToggleRow(
                title = layoutLabels[item] ?: item,
                checked = checked,
                onChange = { next ->
                    val list = toggledNebbia(NEBBIA_LAYOUTS, settings.nebbiaLayouts, item, next)
                    if (list != null) onSetting(LyricStyleKeys.NEBBIA_LAYOUTS, list.joinToString(","))
                },
                enabled = !onlyOne,
                first = index == 0,
            )
        }
    }

    FoliaSettingsGroup(title = "车窗与街景") {
        StyleSliderRow(
            title = "车速",
            key = LyricStyleKeys.NEBBIA_BUS_SPEED,
            value = settings.nebbiaBusSpeed,
            min = 0f,
            max = 3f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
            first = true,
        )
        StyleSliderRow(
            title = "霓虹",
            key = LyricStyleKeys.NEBBIA_NEON,
            value = settings.nebbiaNeon,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        if (!aquarium) {
            StyleSliderRow(
                title = "颠簸",
                key = LyricStyleKeys.NEBBIA_BUMP,
                value = settings.nebbiaBump,
                min = 0f,
                max = 2.5f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
        }
        StyleSliderRow(
            title = "聚光灯",
            key = LyricStyleKeys.NEBBIA_SPOT,
            value = settings.nebbiaSpot,
            min = 0f,
            max = 2f,
            step = 0.05f,
            format = ::styleTimes,
            onSetting = onSetting,
        )
        StyleSliderRow(
            title = "聚光灯位置",
            key = LyricStyleKeys.NEBBIA_SPOT_X,
            value = settings.nebbiaSpotX,
            min = 0f,
            max = 1f,
            step = 0.01f,
            format = ::stylePercent,
            onSetting = onSetting,
        )
        if (snowNight) {
            StyleSliderRow(
                title = "地面积雪化得多快",
                key = LyricStyleKeys.NEBBIA_SNOW_GROUND_MELT,
                value = settings.nebbiaSnowGroundMelt,
                min = 0.2f,
                max = 3f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
            StyleSliderRow(
                title = "雪地的亮度",
                key = LyricStyleKeys.NEBBIA_SNOW_GROUND_LIGHT,
                value = settings.nebbiaSnowGroundLight,
                min = 0f,
                max = 1f,
                step = 0.05f,
                format = ::styleTimes,
                onSetting = onSetting,
            )
        }
    }

    if (!settings.nebbiaDirectWrite) {
        FoliaSettingsGroup(title = "前面的玻璃") {
            StyleSegmentedRow(
                title = "玻璃上的水",
                subtitle = "雨窗：雾上挂着大大小小的水珠，下雨时雨点打在玻璃上；凝露：一层很密的细小冷凝水珠，一颗颗慢慢渗出来；融雪：雪花打在玻璃上粘住，慢慢化成水珠挂在玻璃上，并得够大才往下滑；写字的手指经过时把雪抹开，窗外不下雨。玻璃和窗外分开选，换窗外不会换玻璃。",
                options = NEBBIA_GLASS,
                selected = settings.nebbiaGlass,
                label = {
                    when (it) {
                        "rain" -> "雨窗"
                        "dew" -> "凝露"
                        else -> "融雪"
                    }
                },
                onSelect = { onSetting(LyricStyleKeys.NEBBIA_GLASS, it.toString()) },
                first = true,
            )
            when (settings.nebbiaGlass) {
                "rain" -> {
                    StyleSliderRow(
                        title = "雨点打在玻璃上",
                        key = LyricStyleKeys.NEBBIA_RAIN_HIT,
                        value = settings.nebbiaRainHit,
                        min = 0f,
                        max = 3f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                    StyleSliderRow(
                        title = "吐字时的大雨点",
                        key = LyricStyleKeys.NEBBIA_RAIN_BIG,
                        value = settings.nebbiaRainBig,
                        min = 0f,
                        max = 2f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                }
                "dew" -> {
                    StyleSliderRow(
                        title = "冷凝水珠多少",
                        key = LyricStyleKeys.NEBBIA_DEW,
                        value = settings.nebbiaDew,
                        min = 0f,
                        max = 1.5f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                    StyleSliderRow(
                        title = "冷凝水珠大小",
                        key = LyricStyleKeys.NEBBIA_DEW_SIZE,
                        value = settings.nebbiaDewSize,
                        min = 0.5f,
                        max = 2f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                    StyleSliderRow(
                        title = "冷凝水珠高光",
                        key = LyricStyleKeys.NEBBIA_DEW_GLINT,
                        value = settings.nebbiaDewGlint,
                        min = 0f,
                        max = 2f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                }
                else -> {
                    StyleSliderRow(
                        title = "雪多少",
                        key = LyricStyleKeys.NEBBIA_SNOW,
                        value = settings.nebbiaSnow,
                        min = 0f,
                        max = 3f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                    StyleSliderRow(
                        title = "雪花大小",
                        key = LyricStyleKeys.NEBBIA_SNOW_SIZE,
                        value = settings.nebbiaSnowSize,
                        min = 0.5f,
                        max = 2f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                    StyleSliderRow(
                        title = "雪化得多快",
                        key = LyricStyleKeys.NEBBIA_SNOW_MELT,
                        value = settings.nebbiaSnowMelt,
                        min = 0.25f,
                        max = 3f,
                        step = 0.05f,
                        format = ::styleTimes,
                        onSetting = onSetting,
                    )
                }
            }
        }
    }
}

/** 排版页签：字体 / 字号 / 副字幕内容开关（全局歌词排版设置）。 */
@Composable
private fun TypographySettingsPage(
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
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
                onSelect = { font -> onSetting(MonetKeys.LYRIC_FONT_STYLE, font.key) },
                label = { font ->
                    when (font) {
                        MonetLyricFontStyle.SERIF -> "四季春"
                        MonetLyricFontStyle.SANS -> "黑体"
                        MonetLyricFontStyle.MONO -> "等宽"
                    }
                },
            )
            Spacer(Modifier.height(FoliaSpacing.md))
            BackgroundSliderBlock(
                title = "字号",
                value = visuals.fontScale,
                range = if (style == LyricVisualStyle.MONET) 0.7f..1.5f else 0.7f..1.9f,
                step = 0.05f,
                format = ::stylePercent,
                onCommit = { onSetting(MonetKeys.LYRIC_FONT_SCALE, it.toString()) },
            )
            StyleToggleRow(
                title = "显示罗马音",
                checked = visuals.showRomanization,
                onChange = { checked ->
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
            StyleToggleRow(
                title = "显示翻译",
                checked = visuals.showTranslation,
                onChange = { checked ->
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

/**
 * 页签级「默认」：只重置当前页签负责的内容（对应上游窗口里每个调参 / 背景各自的 reset）。
 *
 * - 样式页签：当前样式的调参键写回默认；
 * - 背景页签：当前背景类型的调参写回默认（嵌入背景没有可重置项）；
 * - 排版页签：字体 / 字幕内容 / 肖像 / 音频可视化这些排版侧键；
 * - 字幕页签：共享底部字幕的设置；
 * - 动感页签：智能动感模式与逐效果设置。
 */
private fun resetStyleTuning(style: LyricVisualStyle, onSetting: (String, String) -> Unit) {
    when (style) {
        LyricVisualStyle.CLASSIC -> {
            onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, "true")
            onSetting(LyricStyleKeys.CLASSIC_WORD_SPACING, "0.7")
            onSetting(LyricStyleKeys.CLASSIC_BREATHING_FLOAT, "1")
            onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, "false")
            onSetting(LyricStyleKeys.CLASSIC_LEGACY_LAYOUT, "false")
            onSetting(LyricStyleKeys.CLASSIC_HANDWRITING, "false")
        }
        LyricVisualStyle.TILT -> {
            onSetting(LyricStyleKeys.TILT_SPLIT_PROBABILITY, "0.75")
            onSetting(LyricStyleKeys.TILT_STYLE_PROBABILITY, "0.35")
            onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, TiltColorScheme.DEFAULT.key)
        }
        LyricVisualStyle.PARTITA -> {
            onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, "true")
            onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, "true")
            onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, "20")
            onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, "100")
            onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, "false")
            onSetting(LyricStyleKeys.PARTITA_HANDWRITING, "false")
        }
        LyricVisualStyle.LUMIERE -> {
            // 逐项对齐上游 DEFAULT_LUMIERE_TUNING。
            onSetting(LyricStyleKeys.LUMIERE_LIGHT_INTENSITY, "1")
            onSetting(LyricStyleKeys.LUMIERE_AUDIO_RESPONSE, "1")
            onSetting(LyricStyleKeys.LUMIERE_FOG_DENSITY, "1")
            onSetting(LyricStyleKeys.LUMIERE_DARK_FIELD, "0.75")
            onSetting(LyricStyleKeys.LUMIERE_BLOOM, "1")
            onSetting(LyricStyleKeys.LUMIERE_TEXT_BLOOM, "1")
            onSetting(LyricStyleKeys.LUMIERE_UNLIT_OPACITY, "0.22")
            onSetting(LyricStyleKeys.LUMIERE_DECAY, "1")
            onSetting(LyricStyleKeys.LUMIERE_ECHO, "1")
            onSetting(LyricStyleKeys.LUMIERE_LINE_ART, "true")
            onSetting(LyricStyleKeys.LUMIERE_FRONT_BOKEH, "true")
            onSetting(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, "true")
            onSetting(LyricStyleKeys.LUMIERE_TEXT_ONLY, "false")
            onSetting(LyricStyleKeys.LUMIERE_THEME_COLOR_MIX, "0.3")
            onSetting(LyricStyleKeys.LUMIERE_HIDE_TRAILS, "false")
            onSetting(LyricStyleKeys.LUMIERE_FOG_OCTAVES, "5")
            onSetting(LyricStyleKeys.LUMIERE_MOTE_AMOUNT, "1")
            onSetting(LyricStyleKeys.LUMIERE_WINDOW_NEIGHBORS, "2")
            onSetting(LyricStyleKeys.LUMIERE_TRAILS, "true")
            onSetting(LyricStyleKeys.LUMIERE_SEAMLESS_TRANSITIONS, "true")
            onSetting(LyricStyleKeys.LUMIERE_KEYWORD_COLORS, "true")
            onSetting(LyricStyleKeys.LUMIERE_THEME_ICONS, "true")
            onSetting(LyricStyleKeys.LUMIERE_RENDER_QUALITY, "full")
            onSetting(LyricStyleKeys.LUMIERE_RENDER_SCALE, "global")
            onSetting(LyricStyleKeys.LUMIERE_RENDER_ANTIALIAS, "global")
        }
        LyricVisualStyle.TEMPERA -> {
            // 逐项对齐上游 DEFAULT_TEMPERA_TUNING。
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
        }
        LyricVisualStyle.DIORAMA -> {
            // 逐项对齐上游 DEFAULT_DIORAMA_TUNING。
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
        }
        LyricVisualStyle.SONNET -> {
            // 逐项对齐上游 DEFAULT_SONNET_TUNING。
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
            onSetting(LyricStyleKeys.SONNET_TEXTURE_RESOLUTION, "1.5")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_ENABLED, "false")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_GRAIN, "0.2")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_CONTRAST, "0")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_RGB_SHIFT, "0")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_HALFTONE, "0")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_VIGNETTE, "0.85")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISTORTION, "0.3")
            onSetting(LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISPERSION, "0.6")
        }
        LyricVisualStyle.HANABI -> {
            // 逐项对齐上游 DEFAULT_HANABI_TUNING。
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
        }
        LyricVisualStyle.MIRO -> {
            // 逐项对齐上游 miro/tuning.ts 的 defaults。
            onSetting(LyricStyleKeys.MIRO_SNOW_NIGHT, "false")
            onSetting(LyricStyleKeys.MIRO_SWAP_TRANSLATION, "false")
            onSetting(LyricStyleKeys.MIRO_TRANSPARENT, "false")
            onSetting(LyricStyleKeys.MIRO_KEYWORD_COLORS, "true")
            onSetting(LyricStyleKeys.MIRO_THEME_COLOR_MIX, "1")
        }
        LyricVisualStyle.PENDOLO -> {
            // 逐项对齐上游 DEFAULT_PENDOLO_TUNING。
            onSetting(LyricStyleKeys.PENDOLO_WHEEL_CENTER_X, "0")
            onSetting(LyricStyleKeys.PENDOLO_WHEEL_CENTER_Y, "0.5")
            onSetting(LyricStyleKeys.PENDOLO_ARC_RADIUS, "0.42")
            onSetting(LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG, "100")
            onSetting(LyricStyleKeys.PENDOLO_TICK_SNAPPINESS, "2")
            onSetting(LyricStyleKeys.PENDOLO_ACTIVE_SCALE, "1.25")
            onSetting(LyricStyleKeys.PENDOLO_SHOW_GEAR_DECOR, "subtle")
            onSetting(LyricStyleKeys.PENDOLO_SHOW_CENTER_GRADIENT, "true")
            onSetting(LyricStyleKeys.PENDOLO_SHOW_COVER_ON_WATCH_FACE, "false")
            onSetting(LyricStyleKeys.PENDOLO_ENABLE_LINE_GLOW, "false")
            onSetting(LyricStyleKeys.PENDOLO_MIRROR_LAYOUT, "false")
            onSetting(LyricStyleKeys.PENDOLO_TILT_DEG, "0")
            onSetting(LyricStyleKeys.PENDOLO_TILT_AXIS_DEG, "0")
            onSetting(LyricStyleKeys.PENDOLO_PARALLAX_DEPTH, "1")
            onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW, "false")
            onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW_HEIGHT, "1.4")
            onSetting(LyricStyleKeys.PENDOLO_HUB_VIEW_BACK, "1.2")
        }
        LyricVisualStyle.CAPPELLA -> {
            // 逐项对齐上游 DEFAULT_CAPPELLA_TUNING。
            onSetting(LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES, "true")
            onSetting(LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE, CappellaTuning.EMOJI_SOURCE_BUILTIN)
            onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, CappellaAvatarSource.COVER.key)
            onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_AVATAR_PACK, "")
            onSetting(LyricStyleKeys.CAPPELLA_CUSTOM_EMOJI_PACK, "")
        }
        LyricVisualStyle.TUNE -> {
            // 逐项对齐上游 DEFAULT_TUNE_TUNING。
            onSetting(LyricStyleKeys.TUNE_CHARACTER, TuneCharacter.ORIGINAL.id)
            onSetting(LyricStyleKeys.TUNE_SCENE, TuneSceneChoice.AUTO.key)
            onSetting(LyricStyleKeys.TUNE_KEYWORD_COLORS, "true")
        }
        LyricVisualStyle.CLADDAGH -> {
            // 逐项对齐上游 DEFAULT_CLADDAGH_TUNING。
            onSetting(LyricStyleKeys.CLADDAGH_FOCUS_SCALE_RATIO, "0.65")
            onSetting(LyricStyleKeys.CLADDAGH_RADIUS_SCALE, "1")
            onSetting(LyricStyleKeys.CLADDAGH_ELLIPSE_TILT_DEG, "45")
            onSetting(LyricStyleKeys.CLADDAGH_SHOW_AXIS_LINE, "true")
            onSetting(LyricStyleKeys.CLADDAGH_LETTER_SPACING_OFFSET, "0")
            onSetting(LyricStyleKeys.CLADDAGH_POSITION_X, "0")
            onSetting(LyricStyleKeys.CLADDAGH_POSITION_Y, "0")
            onSetting(LyricStyleKeys.CLADDAGH_SHOW_TRANSLATION, "false")
            onSetting(LyricStyleKeys.CLADDAGH_TRANSLATION_SCALE, "1")
            onSetting(LyricStyleKeys.CLADDAGH_TRANSLATION_LETTER_SPACING_OFFSET, "0")
        }
        LyricVisualStyle.FUME -> {
            // 逐项对齐上游 DEFAULT_FUME_TUNING。
            onSetting(LyricStyleKeys.FUME_HIDE_PRINT_SYMBOLS, "false")
            onSetting(LyricStyleKeys.FUME_DISABLE_GEOMETRIC_BACKGROUND, "true")
            onSetting(LyricStyleKeys.FUME_BACKGROUND_OBJECT_OPACITY, "0.5")
            onSetting(LyricStyleKeys.FUME_TEXT_HOLD_RATIO, "1")
            onSetting(LyricStyleKeys.FUME_CAMERA_TRACKING_MODE, "smooth")
            onSetting(LyricStyleKeys.FUME_CAMERA_SPEED, "1")
            onSetting(LyricStyleKeys.FUME_GLOW_INTENSITY, "1")
            onSetting(LyricStyleKeys.FUME_HERO_SCALE, "1")
            onSetting(LyricStyleKeys.FUME_HANDWRITING, "false")
        }
        LyricVisualStyle.NEBBIA -> {
            // 逐项对齐上游 DEFAULT_NEBBIA_TUNING。
            onSetting(LyricStyleKeys.NEBBIA_APPEAR, "write,fade")
            onSetting(LyricStyleKeys.NEBBIA_FADE, "fog")
            onSetting(LyricStyleKeys.NEBBIA_LAYOUTS, "ribbon,lines2,lines3,cross,pillar,header,badge,columns,orbit")
            onSetting(LyricStyleKeys.NEBBIA_BEHIND, "night")
            onSetting(LyricStyleKeys.NEBBIA_GLASS, "rain")
            onSetting(LyricStyleKeys.NEBBIA_SCENERY, "spot,buildings,lights,cars,road")
            onSetting(LyricStyleKeys.NEBBIA_RAIN, "slant")
            onSetting(LyricStyleKeys.NEBBIA_CREDITS, "true")
            onSetting(LyricStyleKeys.NEBBIA_DIRECT_WRITE, "false")
            onSetting(LyricStyleKeys.NEBBIA_JITTER, "0.6")
            onSetting(LyricStyleKeys.NEBBIA_WARP, "0.6")
            onSetting(LyricStyleKeys.NEBBIA_MIST, "0.75")
            onSetting(LyricStyleKeys.NEBBIA_HOLD, "1.2")
            onSetting(LyricStyleKeys.NEBBIA_REFOG, "4")
            onSetting(LyricStyleKeys.NEBBIA_STROKE_WIDTH, "0.09")
            onSetting(LyricStyleKeys.NEBBIA_WRITE_SPEED, "1")
            onSetting(LyricStyleKeys.NEBBIA_DOODLE, "0.3")
            onSetting(LyricStyleKeys.NEBBIA_BUS_SPEED, "1")
            onSetting(LyricStyleKeys.NEBBIA_NEON, "1")
            onSetting(LyricStyleKeys.NEBBIA_SPOT, "0.5")
            onSetting(LyricStyleKeys.NEBBIA_SPOT_X, "0.8")
            onSetting(LyricStyleKeys.NEBBIA_RAIN_HIT, "1")
            onSetting(LyricStyleKeys.NEBBIA_RAIN_BIG, "1")
            onSetting(LyricStyleKeys.NEBBIA_BUMP, "1")
            onSetting(LyricStyleKeys.NEBBIA_JELLIES, "16")
            onSetting(LyricStyleKeys.NEBBIA_JELLY_SIZE, "1")
            onSetting(LyricStyleKeys.NEBBIA_BUBBLES, "0.6")
            onSetting(LyricStyleKeys.NEBBIA_DEW, "1")
            onSetting(LyricStyleKeys.NEBBIA_DEW_SIZE, "1")
            onSetting(LyricStyleKeys.NEBBIA_DEW_GLINT, "1")
            onSetting(LyricStyleKeys.NEBBIA_SNOW, "1")
            onSetting(LyricStyleKeys.NEBBIA_SNOW_SIZE, "1")
            onSetting(LyricStyleKeys.NEBBIA_SNOW_MELT, "1")
            onSetting(LyricStyleKeys.NEBBIA_SNOW_GROUND_MELT, "1")
            onSetting(LyricStyleKeys.NEBBIA_SNOW_GROUND_LIGHT, "0.55")
        }
        // 上游 monet resetSettings：写回默认 MonetTuning；自定义肖像图是独立资产，不随重置删除。
        LyricVisualStyle.MONET -> {
            onSetting(MonetKeys.LYRIC_FONT_SCALE, MonetVisuals.DEFAULT.fontScale.toString())
            onSetting(MonetKeys.MIRROR_LAYOUT, MonetVisuals.DEFAULT.mirrorLayout.toString())
            onSetting(MonetKeys.KEYWORD_COLORING, MonetVisuals.DEFAULT.keywordColoringEnabled.toString())
            onSetting(MonetKeys.DESCRIPTION_VISIBILITY, MonetVisuals.DEFAULT.descriptionVisibility.key)
            onSetting(MonetKeys.CUSTOM_DESCRIPTION, MonetVisuals.DEFAULT.customDescription)
            onSetting(MonetKeys.PORTRAIT_SOURCE, MonetVisuals.DEFAULT.portraitSource.key)
            onSetting(MonetKeys.PORTRAIT_STYLE, MonetVisuals.DEFAULT.portraitStyle.key)
            onSetting(MonetKeys.PORTRAIT_HANGER_VISIBILITY, MonetVisuals.DEFAULT.portraitHangerVisibility.key)
            onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, MonetVisuals.DEFAULT.showAudioVisualization.toString())
            onSetting(MonetKeys.AUDIO_STYLE, MonetVisuals.DEFAULT.audioStyle.key)
            onSetting(MonetKeys.RENDER_SCALE, MonetVisuals.DEFAULT.renderScale)
        }
        LyricVisualStyle.CADENZA -> {
            onSetting(LyricStyleKeys.CADENZA_HANDWRITING, "false")
            onSetting(LyricStyleKeys.CADENZA_RENDER_SCALE, "global")
        }
        // 静止没有独立的样式调参组，样式页签只有样式选择本身。
        LyricVisualStyle.STILL -> Unit
    }
}

/** 背景页签的「默认」：按当前背景类型的调参 reset（嵌入背景在 UI 上已禁用按钮）。 */
private fun resetBackgroundSettings(mode: BackgroundMode, onSetting: (String, String) -> Unit) {
    when (mode) {
        BackgroundMode.COMMON -> {
            // 上游 common resetSettings：opacity 0.75 / coverColor false / disableVignette false / disableGeometric false。
            onSetting(BackgroundKeys.OPACITY, "0.75")
            onSetting(BackgroundKeys.USE_COVER_COLOR_BG, "false")
            onSetting(BackgroundKeys.DISABLE_VIGNETTE, "false")
            onSetting(BackgroundKeys.DISABLE_GEOMETRIC, "false")
        }
        BackgroundMode.MONET -> {
            // 上游 monet resetSettings：清掉 `monet_background_tuning` 的调参，背景图不清。
            onSetting(MonetKeys.BACKGROUND_TUNING, MonetVisuals.backgroundTuningJson(MonetVisuals.DEFAULT))
        }
        BackgroundMode.SORA -> {
            // 上游 sora resetSettings：`sora_background_tuning` 回到默认（blank=false）。
            onSetting(BackgroundKeys.SORA_TUNING, SoraBackgroundTuning.DEFAULT.toJson())
        }
        BackgroundMode.URL -> Unit
    }
}

/** 排版页签的「默认」：字体 / 副字幕开关 / 莫奈肖像 / 音频可视化。 */
private fun resetTypographySettings(onSetting: (String, String) -> Unit) {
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
    onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, MonetVisuals.DEFAULT.showAudioVisualization.toString())
    onSetting(MonetKeys.AUDIO_STYLE, MonetVisuals.DEFAULT.audioStyle.key)
}

/** 字幕页签的「默认」：共享底部字幕与副字幕内容档。 */
private fun resetSubtitleSettings(onSetting: (String, String) -> Unit) {
    onSetting(SubtitleKeys.HIDDEN, SubtitleSettings.DEFAULT.hidden.toString())
    onSetting(SubtitleKeys.LAYOUT, SubtitleSettings.DEFAULT.layout)
    onSetting(SubtitleKeys.OPACITY, SubtitleSettings.DEFAULT.opacity.toString())
    onSetting(SubtitleKeys.BACKGROUND, SubtitleSettings.DEFAULT.background.toString())
    onSetting(SubtitleKeys.UPCOMING_BLUR, SubtitleSettings.DEFAULT.upcomingBlur.toString())
    onSetting(SubtitleKeys.FONT_SCALE, SubtitleSettings.DEFAULT.fontScale.toString())
    onSetting(SubtitleKeys.CONTENT_MODE, SubtitleSettings.DEFAULT.contentMode.key)
    onSetting(MonetKeys.SHOW_TRANSLATION, SubtitleSettings.DEFAULT.showsTranslation.toString())
    onSetting(MonetKeys.SHOW_ROMANIZATION, SubtitleSettings.DEFAULT.showsRomanization.toString())
}

/** 动感页签的「默认」：智能动感模式、逐效果设置与旧版律动键。 */
private fun resetMotionSettings(onSetting: (String, String) -> Unit) {
    onSetting(SmartBeatKeys.MODE, SmartBeatMode.OFF.key)
    onSetting(SmartBeatKeys.EFFECTS, "")
    onSetting(SmartBeatKeys.LEGACY_BEAT_REACTIVE, "false")
    onSetting(SmartBeatKeys.LEGACY_BEAT_INTENSITY, "0")
}

/**
 * 群唱设置（对齐上游 `CappellaSettingsPanel`）：头像来源、自定义头像预览与上传/清空、
 * 「显示表情包」开关、表情包来源、自定义表情预览与上传/清空、导入反馈行。
 */
@Composable
private fun CappellaTuningSection(
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val avatarImages = styleSettings.cappellaCustomAvatarImages
    val emojiImages = styleSettings.cappellaCustomEmojiImages
    val hasAvatar = avatarImages.isNotEmpty()
    val hasEmoji = emojiImages.isNotEmpty()
    var feedback by remember { mutableStateOf<String?>(null) }
    var importingAvatar by remember { mutableStateOf(false) }
    var importingEmoji by remember { mutableStateOf(false) }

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
        importingAvatar = true
        feedback = null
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
            importingAvatar = false
            val (imported, failed) = result
            if (imported.isNotEmpty()) {
                setAvatars(avatarImages + imported)
            }
            feedback = when {
                imported.isNotEmpty() -> "自定义头像已更新。"
                failed > 0 -> "导入失败。"
                else -> null
            }
        }
    }

    val emojiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        importingEmoji = true
        feedback = null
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
            importingEmoji = false
            val (imported, failed) = result
            if (imported.isNotEmpty()) {
                setEmojis(emojiImages + imported)
            }
            feedback = when {
                imported.isNotEmpty() -> "自定义表情包已更新。"
                failed > 0 -> "导入失败。"
                else -> null
            }
        }
    }

    FoliaSettingsGroup(title = "群唱参数") {
        // 头像来源：上游 Row 的 below 分段（全宽铺满）。
        FoliaSettingRow(
            title = "头像来源",
            stacked = true,
            first = true,
        ) {
            FoliaSegmented(
                options = CappellaAvatarSource.entries.toList(),
                selected = styleSettings.cappellaAvatarSource,
                onSelect = { source -> onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, source.key) },
                label = { source ->
                    when (source) {
                        CappellaAvatarSource.COVER -> "封面"
                        CappellaAvatarSource.BUILTIN -> "内置头像"
                        CappellaAvatarSource.COLOR -> "色块"
                        CappellaAvatarSource.CUSTOM -> "自定义"
                    }
                },
                optionEnabled = { source -> source != CappellaAvatarSource.CUSTOM || hasAvatar },
            )
        }
        // 自定义头像预览：hint 显示已上传数量或上传提示；下方 5 列圆形槽 + 上传/清空按钮。
        FoliaSettingRow(
            title = "自定义头像预览",
            subtitle = if (hasAvatar) "已上传 ${avatarImages.size}" else "还没有自定义头像，上传后可切换到自定义来源。",
            stacked = true,
            trailing = {
                Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        FoliaButton(
                            text = if (importingAvatar) "导入中..." else "上传自定义头像",
                            enabled = !importingAvatar,
                            onClick = {
                                feedback = null
                                avatarPicker.launch(arrayOf("image/*"))
                            },
                        )
                        FoliaButton(
                            text = "清空自定义头像",
                            enabled = hasAvatar && !importingAvatar,
                            onClick = {
                                scope.launch {
                                    feedback = null
                                    withContext(Dispatchers.IO) {
                                        avatarImages.forEach {
                                            CappellaImageStore.delete(ctx, CappellaImageStore.KIND_AVATAR, it.id)
                                        }
                                    }
                                    setAvatars(emptyList())
                                    if (styleSettings.cappellaAvatarSource == CappellaAvatarSource.CUSTOM) {
                                        onSetting(LyricStyleKeys.CAPPELLA_AVATAR_SOURCE, CappellaAvatarSource.BUILTIN.key)
                                    }
                                    feedback = "自定义头像已清空。"
                                }
                            },
                        )
                    }
                    CappellaImageSlots(images = avatarImages, kind = CappellaImageStore.KIND_AVATAR, round = true)
                }
            },
        )
        StyleToggleRow(
            title = "显示表情包",
            checked = styleSettings.cappellaShowEmoMessages,
            onChange = { onSetting(LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES, it.toString()) },
        )
        if (styleSettings.cappellaShowEmoMessages) {
            FoliaSettingRow(
                title = "表情包来源",
                sub = true,
                trailing = {
                    FoliaSegmented(
                        options = listOf(CappellaTuning.EMOJI_SOURCE_BUILTIN, CappellaTuning.EMOJI_SOURCE_CUSTOM),
                        selected = styleSettings.cappellaEmojiPackSource,
                        onSelect = { source -> onSetting(LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE, source) },
                        label = { source -> if (source == CappellaTuning.EMOJI_SOURCE_CUSTOM) "自定义" else "内置" },
                        fill = false,
                        optionEnabled = { source ->
                            source != CappellaTuning.EMOJI_SOURCE_CUSTOM || hasEmoji
                        },
                    )
                },
            )
            FoliaSettingRow(
                title = "自定义表情预览",
                subtitle = if (hasEmoji) "已上传 ${emojiImages.size}" else "还没有自定义表情包，上传后才能切换到自定义。",
                sub = true,
                stacked = true,
                trailing = {
                    Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            FoliaButton(
                                text = if (importingEmoji) "导入中..." else "上传自定义表情包",
                                enabled = !importingEmoji,
                                onClick = {
                                    feedback = null
                                    emojiPicker.launch(arrayOf("image/*"))
                                },
                            )
                            FoliaButton(
                                text = "清空自定义表情包",
                                enabled = hasEmoji && !importingEmoji,
                                onClick = {
                                    scope.launch {
                                        feedback = null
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
                                        feedback = "自定义表情包已清空。"
                                    }
                                },
                            )
                        }
                        CappellaImageSlots(images = emojiImages, kind = CappellaImageStore.KIND_EMO, round = false)
                    }
                },
            )
        }
        val message = feedback
        if (message != null) {
            FoliaSettingRow(titleContent = { FoliaStatus(text = message) })
        }
    }
}

/** 群唱图片预览槽（上游 `CappellaImageSlots`）：5 列等宽；空包显示 5 个数字占位。 */
@Composable
private fun CappellaImageSlots(
    images: List<CappellaPackImage>,
    kind: String,
    round: Boolean,
) {
    val colors = FoliaTheme.colors
    val shape = if (round) CircleShape else RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (index in 0 until 5) {
            val image = images.getOrNull(index)
            if (image == null && images.isNotEmpty()) {
                // 有图但不足 5 张：上游只渲染已上传的格，空列留白。
                Spacer(Modifier.weight(1f))
                continue
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(shape)
                    .background(colors.fill),
                contentAlignment = Alignment.Center,
            ) {
                if (image != null) {
                    val ref = remember(image.id) { CappellaImageRef.File(kind, image.id) }
                    val bitmap = rememberCappellaImage(ref, 128)
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = image.name,
                            contentScale = if (round) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(
                        text = "${index + 1}",
                        color = colors.textTertiary,
                        fontSize = 11.sp,
                    )
                }
            }
        }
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

