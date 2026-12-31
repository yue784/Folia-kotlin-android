package dev.folia.player.ui.feature.playerpanel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BackgroundKeys
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetBackgroundSource
import dev.folia.domain.model.MonetBackgroundWashColorMode
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.UrlBackground
import dev.folia.domain.model.UrlBackgroundItem
import dev.folia.domain.model.generateUrlBackgroundId
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaColorPicker
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.roundToInt

/**
 * 背景页签（对应上游 `VisPlaygroundSettingsPanel.tsx` 的背景页）：
 * 顶部「背景」组用 3 列图片网格选背景类型（通用 / 莫奈 / 嵌入 / 空，按上游 order 排列），
 * 下方按当前背景渲染它自己的设置卡（上游各 `*BackgroundSettingsCard` 的完整移植）。
 */
@Composable
internal fun BackgroundSettingsPage(
    preferences: BackgroundPreferences,
    visuals: MonetVisuals,
    soraTuning: SoraBackgroundTuning,
    urlItems: List<UrlBackgroundItem>,
    urlSelectedId: String?,
    onSetting: (String, String) -> Unit,
) {
    FoliaSettingsGroup(title = "背景", first = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            FoliaPictureChoice(
                options = BackgroundMode.ORDERED,
                selected = preferences.mode,
                onSelect = { mode -> onSetting(BackgroundKeys.MODE, mode.key) },
                label = { mode -> mode.label },
                columns = 3,
                preview = { mode -> BackgroundModePicture(mode) },
            )
        }
    }
    when (preferences.mode) {
        BackgroundMode.COMMON -> CommonBackgroundSettings(preferences, onSetting)
        BackgroundMode.MONET -> MonetBackgroundSettings(visuals, onSetting)
        BackgroundMode.URL -> UrlBackgroundSettings(urlItems, urlSelectedId, onSetting)
        BackgroundMode.SORA -> SoraBackgroundSettings(soraTuning, onSetting)
    }
}

/** 背景类型字形（面板步进行的 48×30 字形盒与图片网格共用同一套画法）。 */
@Composable
internal fun BackgroundModeGlyph(mode: BackgroundMode, modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.4.dp.toPx()
        val primary = colors.textSecondary
        val secondary = colors.textSecondary.copy(alpha = 0.55f)
        when (mode) {
            BackgroundMode.COMMON -> {
                val path = Path().apply {
                    moveTo(w * 0.16f, h * 0.78f)
                    lineTo(w * 0.40f, h * 0.30f)
                    lineTo(w * 0.64f, h * 0.78f)
                    close()
                }
                drawPath(path, color = primary, style = Stroke(stroke))
                drawCircle(color = secondary, radius = w * 0.11f, center = Offset(w * 0.76f, h * 0.34f))
            }
            BackgroundMode.MONET -> {
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(w * 0.14f, h * 0.20f),
                    size = Size(w * 0.72f, h * 0.60f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f),
                    style = Stroke(stroke),
                )
                drawLine(
                    color = secondary,
                    start = Offset(w * 0.84f, h * 0.36f),
                    end = Offset(w * 0.34f, h * 0.78f),
                    strokeWidth = stroke,
                )
            }
            BackgroundMode.URL -> {
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(w * 0.10f, h * 0.18f),
                    size = Size(w * 0.80f, h * 0.64f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f),
                    style = Stroke(stroke),
                )
                drawLine(
                    color = secondary,
                    start = Offset(w * 0.10f, h * 0.38f),
                    end = Offset(w * 0.90f, h * 0.38f),
                    strokeWidth = stroke,
                )
            }
            BackgroundMode.SORA -> {
                val cx = w * 0.50f
                val cy = h * 0.48f
                val path = Path().apply {
                    moveTo(cx, cy - h * 0.30f)
                    lineTo(cx + w * 0.10f, cy - h * 0.08f)
                    lineTo(cx + w * 0.28f, cy)
                    lineTo(cx + w * 0.10f, cy + h * 0.08f)
                    lineTo(cx, cy + h * 0.30f)
                    lineTo(cx - w * 0.10f, cy + h * 0.08f)
                    lineTo(cx - w * 0.28f, cy)
                    lineTo(cx - w * 0.10f, cy - h * 0.08f)
                    close()
                }
                drawPath(path, color = primary, style = Stroke(stroke))
                drawCircle(color = secondary, radius = stroke * 0.7f, center = Offset(w * 0.24f, h * 0.70f))
                drawCircle(color = secondary, radius = stroke * 0.7f, center = Offset(w * 0.78f, h * 0.64f))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 通用
// ---------------------------------------------------------------------------

@Composable
private fun CommonBackgroundSettings(
    preferences: BackgroundPreferences,
    onSetting: (String, String) -> Unit,
) {
    FoliaSettingsGroup(bare = true) {
        FoliaSettingRow(
            title = "禁用暗角",
            subtitle = "关闭几何背景自带的边缘暗角，建议配合透明背景使用。",
            first = true,
            trailing = {
                FoliaToggle(
                    checked = preferences.disableVignette,
                    onCheckedChange = { onSetting(BackgroundKeys.DISABLE_VIGNETTE, it.toString()) },
                )
            },
        )
        FoliaSettingRow(
            title = "隐藏通用几何背景",
            subtitle = "隐藏播放页的通用几何背景图形。",
            trailing = {
                FoliaToggle(
                    checked = preferences.disableGeometricBackground,
                    onCheckedChange = { onSetting(BackgroundKeys.DISABLE_GEOMETRIC, it.toString()) },
                )
            },
        )
    }
    FoliaSettingsGroup(title = "封面背景") {
        FoliaSettingRow(
            title = "添加封面色彩",
            subtitle = "使用当前歌曲封面生成歌词动画背景色彩。",
            first = true,
            trailing = {
                FoliaToggle(
                    checked = preferences.useCoverColorBg,
                    onCheckedChange = { onSetting(BackgroundKeys.USE_COVER_COLOR_BG, it.toString()) },
                )
            },
        )
        if (preferences.useCoverColorBg) {
            BackgroundSliderBlock(
                title = "叠层透明度",
                value = preferences.backgroundOpacity,
                range = 0f..1f,
                step = 0.05f,
                format = ::percentLabel,
                onCommit = { onSetting(BackgroundKeys.OPACITY, it.toString()) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 空（星空）
// ---------------------------------------------------------------------------

@Composable
private fun SoraBackgroundSettings(
    tuning: SoraBackgroundTuning,
    onSetting: (String, String) -> Unit,
) {
    FoliaSettingsGroup(title = "空背景") {
        FoliaSettingRow(
            title = "完全空白",
            subtitle = "不再渲染 WebGL 星空，只显示静态纯色画面：夜间纯黑，日间纯白。适合搭配视频层使用。",
            first = true,
            trailing = {
                FoliaToggle(
                    checked = tuning.blank,
                    onCheckedChange = { blank ->
                        onSetting(BackgroundKeys.SORA_TUNING, SoraBackgroundTuning(blank = blank).toJson())
                    },
                )
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 嵌入（URL 列表）
// ---------------------------------------------------------------------------

@Composable
private fun UrlBackgroundSettings(
    items: List<UrlBackgroundItem>,
    selectedId: String?,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    var isAdding by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var draftUrl by remember { mutableStateOf("") }
    var draftNote by remember { mutableStateOf("") }

    fun resetDraft() {
        draftUrl = ""
        draftNote = ""
        isAdding = false
        editingId = null
    }

    fun writeList(next: List<UrlBackgroundItem>) {
        onSetting(BackgroundKeys.URL_LIST, UrlBackground.encodeList(next))
    }

    fun addItem() {
        val url = UrlBackground.normalizeUrl(draftUrl) ?: return
        val item = UrlBackgroundItem(
            id = generateUrlBackgroundId(),
            url = url,
            note = draftNote.trim().ifEmpty { url },
        )
        writeList(items + item)
        onSetting(BackgroundKeys.URL_SELECTED_ID, item.id)
        resetDraft()
    }

    fun saveEdit() {
        val id = editingId ?: return
        val url = UrlBackground.normalizeUrl(draftUrl) ?: return
        val next = items.map { item ->
            if (item.id == id) {
                UrlBackground.sanitizeItem(item.id, url, draftNote.trim().ifEmpty { url }) ?: item
            } else {
                item
            }
        }
        writeList(next)
        resetDraft()
    }

    fun deleteItem(id: String) {
        val next = items.filter { it.id != id }
        writeList(next)
        if (selectedId == id) {
            onSetting(BackgroundKeys.URL_SELECTED_ID, next.firstOrNull()?.id.orEmpty())
        }
    }

    @Composable
    fun DraftRow(onSave: () -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FoliaTextField(
                value = draftUrl,
                onValueChange = { draftUrl = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "https://example.com",
                singleLine = true,
            )
            FoliaTextField(
                value = draftNote,
                onValueChange = { draftNote = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "备注（方便查看）",
                singleLine = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                FoliaButton(
                    text = "取消",
                    onClick = { resetDraft() },
                )
                Spacer(Modifier.width(8.dp))
                FoliaButton(
                    text = "保存",
                    onClick = onSave,
                    enabled = draftUrl.trim().isNotEmpty(),
                )
            }
        }
    }

    FoliaSettingsGroup(
        title = "嵌入背景",
        foot = "将网页显示为播放页背景。注意：部分网站禁止被嵌入其他页面中显示，可能无法正常加载。",
    ) {
        items.forEachIndexed { index, item ->
            if (editingId == item.id) {
                if (index == 0) {
                    // 草稿行的第一行也不画 top hairline。
                    Box(Modifier.fillMaxWidth()) {
                        DraftRow(onSave = { saveEdit() })
                    }
                } else {
                    DraftRow(onSave = { saveEdit() })
                }
            } else {
                val selected = item.id == selectedId
                FoliaSettingRow(
                    title = item.note,
                    subtitle = item.url,
                    first = index == 0,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) 5.dp else 1.5.dp,
                                        color = if (selected) colors.accent else colors.textTertiary,
                                        shape = CircleShape,
                                    )
                                    .foliaClickable { onSetting(BackgroundKeys.URL_SELECTED_ID, item.id) },
                            )
                            Spacer(Modifier.width(4.dp))
                            FoliaIconButton(
                                icon = FoliaIcons.Pencil,
                                contentDescription = "编辑",
                                onClick = {
                                    isAdding = false
                                    editingId = item.id
                                    draftUrl = item.url
                                    draftNote = item.note
                                },
                                size = 28.dp,
                                iconSize = 14.dp,
                                tint = colors.textSecondary,
                            )
                            FoliaIconButton(
                                icon = FoliaIcons.Trash2,
                                contentDescription = "删除",
                                onClick = { deleteItem(item.id) },
                                size = 28.dp,
                                iconSize = 14.dp,
                                tint = colors.textSecondary,
                            )
                        }
                    },
                )
            }
        }
        if (isAdding) {
            DraftRow(onSave = { addItem() })
        } else {
            FoliaSettingRow(
                title = if (items.isEmpty()) "暂无 URL" else "",
                first = items.isEmpty(),
                trailing = {
                    FoliaButton(
                        text = "添加 URL",
                        icon = FoliaIcons.Add,
                        onClick = {
                            editingId = null
                            draftUrl = ""
                            draftNote = ""
                            isAdding = true
                        },
                    )
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 莫奈（四分组完整对齐上游 MonetBackgroundSettingsCard）
// ---------------------------------------------------------------------------

@Composable
private fun MonetBackgroundSettings(
    visuals: MonetVisuals,
    onSetting: (String, String) -> Unit,
) {
    val colors = FoliaTheme.colors
    val context = LocalContext.current
    var feedback by remember { mutableStateOf<String?>(null) }
    val hasImage = visuals.customBackgroundUri != null
    val imageName = visuals.customBackgroundUri
        ?.substringAfterLast('/')
        ?.substringAfterLast(':')
        ?.takeIf { it.isNotBlank() }

    fun update(transform: (MonetVisuals) -> MonetVisuals) {
        val next = transform(visuals)
        onSetting(MonetKeys.BACKGROUND_TUNING, MonetVisuals.backgroundTuningJson(next))
    }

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
            update { it.copy(backgroundSource = MonetBackgroundSource.UPLOADED_GLOBAL) }
            feedback = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                ?.takeIf { it.isNotBlank() } ?: "已选择背景图"
        } else {
            feedback = null
        }
    }

    // ---- 背景来源 ----
    FoliaSettingsGroup(title = "背景来源") {
        FoliaSettingRow(
            title = "背景来源",
            first = true,
            trailing = {
                FoliaSegmented(
                    options = listOf(MonetBackgroundSource.COVER_DERIVED, MonetBackgroundSource.UPLOADED_GLOBAL),
                    selected = visuals.backgroundSource,
                    onSelect = { source -> update { it.copy(backgroundSource = source) } },
                    label = { source ->
                        if (source == MonetBackgroundSource.UPLOADED_GLOBAL) "自定义图片" else "封面"
                    },
                    optionEnabled = { source -> source != MonetBackgroundSource.UPLOADED_GLOBAL || hasImage },
                )
            },
        )
        FoliaSettingRow(
            title = "上传背景图",
            subtitle = feedback ?: imageName ?: "-",
            trailing = {
                FoliaButton(
                    text = "上传背景图",
                    icon = FoliaIcons.ImagePlus,
                    onClick = { pickImage.launch(arrayOf("image/*")) },
                )
                Spacer(Modifier.width(6.dp))
                FoliaButton(
                    text = "清空背景图",
                    icon = FoliaIcons.Trash2,
                    enabled = hasImage,
                    onClick = {
                        onSetting(MonetKeys.BACKGROUND_IMAGE, "")
                        if (visuals.backgroundSource == MonetBackgroundSource.UPLOADED_GLOBAL) {
                            update { it.copy(backgroundSource = MonetBackgroundSource.COVER_DERIVED) }
                        }
                        feedback = null
                    },
                )
            },
        )
    }

    // ---- 布局与对齐 ----
    FoliaSettingsGroup(title = "布局与对齐") {
        FoliaSettingBlock(title = "布局模式", first = true) {
            FoliaPictureChoice(
                options = listOf(
                    MonetBackgroundLayout.HALF_PANE_GRADIENT,
                    MonetBackgroundLayout.FULL_OVERLAY,
                ),
                selected = visuals.backgroundLayout,
                onSelect = { layout -> update { it.copy(backgroundLayout = layout) } },
                label = { layout ->
                    if (layout == MonetBackgroundLayout.FULL_OVERLAY) "全屏叠色" else "半屏渐变"
                },
                columns = 4,
                preview = { layout -> MonetLayoutPicture(layout) },
            )
        }
        if (visuals.backgroundLayout == MonetBackgroundLayout.HALF_PANE_GRADIENT) {
            BackgroundSliderBlock(
                title = "图片水平偏移",
                value = visuals.backgroundHalfPaneOffsetX,
                range = -40f..40f,
                step = 2f,
                format = { "${it.roundToInt()}%" },
                onCommit = { value -> update { it.copy(backgroundHalfPaneOffsetX = value) } },
            )
        }
        FoliaSettingRow(
            title = "缓慢漂移",
            subtitle = "让背景图缓慢缩放漂移。图片会预先放大一点，保证移动时不会露出边缘。",
            trailing = {
                FoliaToggle(
                    checked = visuals.backgroundDriftEnabled,
                    onCheckedChange = { enabled -> update { it.copy(backgroundDriftEnabled = enabled) } },
                )
            },
        )
        if (visuals.backgroundDriftEnabled) {
            BackgroundSliderBlock(
                title = "漂移幅度",
                value = visuals.backgroundDriftStrength,
                range = 0f..1f,
                step = 0.05f,
                format = ::percentLabel,
                onCommit = { value -> update { it.copy(backgroundDriftStrength = value) } },
            )
        }
    }

    // ---- 视觉增强与滤镜 ----
    FoliaSettingsGroup(title = "视觉增强与滤镜") {
        BackgroundSliderBlock(
            title = "背景模糊",
            value = visuals.backgroundBlurPx,
            range = 0f..60f,
            step = 2f,
            format = { "${it.roundToInt()}px" },
            onCommit = { value -> update { it.copy(backgroundBlurPx = value) } },
            first = true,
        )
        BackgroundSliderBlock(
            title = "饱和度",
            value = visuals.backgroundSaturation,
            range = 0f..2f,
            step = 0.05f,
            format = ::percentLabel,
            onCommit = { value -> update { it.copy(backgroundSaturation = value) } },
        )
        BackgroundSliderBlock(
            title = "去色",
            value = visuals.backgroundGrayscale,
            range = 0f..1f,
            step = 0.02f,
            format = ::percentLabel,
            onCommit = { value -> update { it.copy(backgroundGrayscale = value) } },
        )
    }

    // ---- 叠色与水洗 ----
    FoliaSettingsGroup(title = "叠色与水洗") {
        BackgroundSliderBlock(
            title = "主题叠色强度",
            value = visuals.backgroundOverlayOpacity,
            range = 0f..1f,
            step = 0.02f,
            format = ::percentLabel,
            onCommit = { value -> update { it.copy(backgroundOverlayOpacity = value) } },
            first = true,
        )
        BackgroundSliderBlock(
            title = "水洗重着色",
            value = visuals.backgroundWash,
            range = 0f..1f,
            step = 0.02f,
            format = ::percentLabel,
            onCommit = { value -> update { it.copy(backgroundWash = value) } },
        )
        FoliaSettingRow(
            title = "竖向纹理",
            subtitle = "在背景上绘制细竖线纹理。",
            trailing = {
                FoliaToggle(
                    checked = visuals.backgroundStreaksEnabled,
                    onCheckedChange = { enabled -> update { it.copy(backgroundStreaksEnabled = enabled) } },
                )
            },
        )
        FoliaSettingRow(
            title = "水洗色彩",
            trailing = {
                FoliaSegmented(
                    options = listOf(MonetBackgroundWashColorMode.THEME, MonetBackgroundWashColorMode.CUSTOM),
                    selected = visuals.backgroundWashColorMode,
                    onSelect = { mode -> update { it.copy(backgroundWashColorMode = mode) } },
                    label = { mode ->
                        if (mode == MonetBackgroundWashColorMode.CUSTOM) "自定义" else "主题色"
                    },
                )
            },
        )
        if (visuals.backgroundWashColorMode == MonetBackgroundWashColorMode.CUSTOM) {
            FoliaSettingBlock(title = "自定义水洗色") {
                FoliaColorPicker(
                    value = visuals.backgroundWashCustomColor,
                    onChange = { value ->
                        val hex = MonetVisuals.normalizeHexColor(value) ?: return@FoliaColorPicker
                        update { it.copy(backgroundWashCustomColor = hex) }
                    },
                    areaHeight = 180.dp,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(parseHexColor(visuals.backgroundWashCustomColor)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = visuals.backgroundWashCustomColor.uppercase(),
                        color = colors.textSecondary,
                        fontSize = FoliaType.hint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonetLayoutPicture(layout: MonetBackgroundLayout) {
    val colors = FoliaTheme.colors
    if (layout == MonetBackgroundLayout.FULL_OVERLAY) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.textTertiary),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to colors.textTertiary,
                            0.30f to colors.textTertiary,
                            0.62f to Color.Transparent,
                            1f to Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}

// ---------------------------------------------------------------------------
// 公共小件
// ---------------------------------------------------------------------------

private fun percentLabel(value: Float): String = "${(value * 100f).roundToInt()}%"

private fun parseHexColor(raw: String): Color {
    val hex = raw.trim().removePrefix("#")
    if (hex.length != 6) return Color.Unspecified
    val value = hex.toLongOrNull(16) ?: return Color.Unspecified
    return Color(0xFF000000L or value)
}

/**
 * 滑条设置块：本地草稿拖动、松手落库，复用 kit 的 `FoliaSettingBlock` + 叠放版 `FoliaSlider`。
 * 对应上游 `SliderRow`（label 在上、数值显示在轨道右侧）。
 */
@Composable
internal fun BackgroundSliderBlock(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    first: Boolean = false,
    sub: Boolean = false,
) {
    var draft by remember(value) { mutableStateOf(value) }
    val steps = (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0)
    FoliaSettingRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        enabled = enabled,
        sub = sub,
        first = first,
        stacked = true,
        trailing = {
            FoliaSlider(
                value = draft,
                onValueChange = { draft = it },
                onValueChangeFinished = { onCommit(draft) },
                valueRange = range,
                steps = steps,
                enabled = enabled,
                stacked = true,
                showValue = true,
                format = format,
            )
        },
    )
}
