package dev.folia.player.ui.themepark

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.color.HexColor
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeEditorPalette
import dev.folia.domain.model.ThemeLimits
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.ThemeSpec
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaColorPicker
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 主题快速编辑 Sheet（对应 sonnet `ThemeQuickEditor.tsx` + `ThemeColorParts.tsx`）：
 *
 * 从控制页主题组调色板按钮打开——主题乐园配色页的「小份版本」：
 * 顶部样例条（预览这组颜色下的歌词 / 播放卡 / 按钮）→ 亮暗切换 → 四个色井（背景 / 主文字 /
 * 强调 / 次文字）→ 主题名 → 一个取色器（含封面色在前的推荐色）→ 恢复默认 / 保存并应用。
 *
 * 编辑目标跟随当前生效来源：自定义来源改自定义主题，否则改歌曲主题（保存后写按曲缓存并应用）。
 * 只做手动编辑，AI 提示词导入 / 复制 JSON 等能力本端没有对应入口，不画假按钮。
 */
@Composable
fun ThemeQuickEditorSheet(
    viewModel: ThemeViewModel,
    isDaylight: Boolean,
    onDismiss: () -> Unit,
) {
    val customTheme by viewModel.customTheme.collectAsStateWithLifecycle()
    val generatedTheme by viewModel.generatedTheme.collectAsStateWithLifecycle()
    val activeSource by viewModel.activeSource.collectAsStateWithLifecycle()
    val coverColors by viewModel.coverColors.collectAsStateWithLifecycle()
    val editCustom = activeSource == ThemeSource.CUSTOM && customTheme != null
    val initialTheme = remember {
        val seed = if (editCustom) {
            customTheme ?: viewModel.defaultCustomTheme()
        } else {
            generatedTheme ?: runCatching { viewModel.themeParkSeedTheme() }.getOrDefault(viewModel.defaultCustomTheme())
        }
        ThemeSanitizer.sanitizeDualTheme(seed)
    }
    val defaultTheme = remember { viewModel.defaultCustomTheme() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            ThemeQuickEditorCard(
                editCustom = editCustom,
                initialTheme = initialTheme,
                defaultTheme = defaultTheme,
                isDaylight = isDaylight,
                coverColors = coverColors,
                onDismiss = onDismiss,
                onSave = { finalTheme ->
                    if (editCustom) viewModel.saveCustomTheme(finalTheme) else viewModel.saveGeneratedTheme(finalTheme)
                    onDismiss()
                },
                modifier = Modifier
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.md)
                    .fillMaxWidth(0.96f)
                    .widthIn(max = 520.dp),
            )
        }
    }
}

/**
 * 快速编辑卡片本体（与宿主解耦，便于独立预览 / 截图测试）。
 *
 * [editCustom] 决定重置基线：自定义目标只把四色重置回内置基线（保留名称 / 描述 / 词色），
 * 歌曲目标整份回到打开时的草稿。保存前按 [ThemeSanitizer] 清洗并按名称规则校验。
 */
@Composable
internal fun ThemeQuickEditorCard(
    editCustom: Boolean,
    initialTheme: DualTheme,
    defaultTheme: DualTheme,
    isDaylight: Boolean,
    coverColors: List<String>,
    onDismiss: () -> Unit,
    onSave: (DualTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val normalizedInitial = remember(initialTheme) { ThemeSanitizer.sanitizeDualTheme(initialTheme) }
    var draft by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var mode by remember { mutableStateOf(if (isDaylight) QuickMode.LIGHT else QuickMode.DARK) }
    var activeField by remember { mutableStateOf(QuickColorField.ACCENT) }
    val recommended = remember(normalizedInitial, coverColors) {
        ThemeEditorPalette.buildRecommendedColors(normalizedInitial, coverColors)
    }

    val lightNameValid = draft.light.name.trim().let {
        it.isNotEmpty() && it.length <= ThemeLimits.NAME_MAX_LENGTH
    }
    val darkNameValid = draft.dark.name.trim().let {
        it.isNotEmpty() && it.length <= ThemeLimits.NAME_MAX_LENGTH
    }
    val nameValid = lightNameValid && darkNameValid
    val spec = if (mode == QuickMode.LIGHT) draft.light else draft.dark

    fun patchSpec(patch: (ThemeSpec) -> ThemeSpec) {
        draft = if (mode == QuickMode.LIGHT) {
            draft.copy(light = patch(draft.light))
        } else {
            draft.copy(dark = patch(draft.dark))
        }
    }

    fun colorOf(field: QuickColorField): String = when (field) {
        QuickColorField.BACKGROUND -> spec.backgroundColor
        QuickColorField.PRIMARY -> spec.primaryColor
        QuickColorField.ACCENT -> spec.accentColor
        QuickColorField.SECONDARY -> spec.secondaryColor
    }

    fun writeColor(field: QuickColorField, value: String) {
        patchSpec { current ->
            when (field) {
                QuickColorField.BACKGROUND -> current.copy(backgroundColor = value)
                QuickColorField.PRIMARY -> current.copy(primaryColor = value)
                QuickColorField.ACCENT -> current.copy(accentColor = value)
                QuickColorField.SECONDARY -> current.copy(secondaryColor = value)
            }
        }
    }

    fun reset() {
        if (editCustom) {
            draft = draft.copy(
                light = draft.light.copy(
                    backgroundColor = defaultTheme.light.backgroundColor,
                    primaryColor = defaultTheme.light.primaryColor,
                    accentColor = defaultTheme.light.accentColor,
                    secondaryColor = defaultTheme.light.secondaryColor,
                ),
                dark = draft.dark.copy(
                    backgroundColor = defaultTheme.dark.backgroundColor,
                    primaryColor = defaultTheme.dark.primaryColor,
                    accentColor = defaultTheme.dark.accentColor,
                    secondaryColor = defaultTheme.dark.secondaryColor,
                ),
            )
        } else {
            draft = normalizedInitial
        }
    }

    fun save() {
        if (!nameValid) return
        val finalTheme = ThemeSanitizer.sanitizeDualTheme(
            draft.copy(
                light = draft.light.copy(name = draft.light.name.trim(), description = draft.light.description.trim()),
                dark = draft.dark.copy(name = draft.dark.name.trim(), description = draft.dark.description.trim()),
            ),
            normalizedInitial,
        )
        onSave(finalTheme)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(FoliaRadius.window))
            .background(colors.window)
            .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.window))
            .foliaTap(onClick = {})
            .verticalScroll(rememberScrollState())
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.md),
    ) {
        // ---- 标题栏 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (editCustom) "快速编辑自定义主题" else "快速编辑歌曲主题",
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (editCustom) "改完保存即生效；四色 / 名称分亮暗两面" else "保存后应用到当前歌曲并记住它",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
            FoliaTextButton(
                text = "恢复默认",
                onClick = ::reset,
                color = colors.textSecondary,
            )
            FoliaIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "关闭快速编辑",
                onClick = onDismiss,
                size = 28.dp,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 样例条 ----
        ThemeQuickSample(spec)

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 亮暗切换 ----
        FoliaSegmented(
            options = QuickMode.entries.toList(),
            selected = mode,
            onSelect = { mode = it },
            label = { if (it == QuickMode.LIGHT) "亮色" else "暗色" },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 四个色井 ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(colors.fill)
                .padding(vertical = FoliaSpacing.xs),
        ) {
            QuickColorField.entries.forEach { field ->
                val active = activeField == field
                val value = colorOf(field)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(if (active) colors.raise else Color.Transparent)
                        .foliaClickable { activeField = field }
                        .padding(horizontal = FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(quickHex(value))
                            .border(1.dp, colors.line2, CircleShape),
                    )
                    Text(
                        text = field.label,
                        color = if (active) colors.primary else colors.textSecondary,
                        fontSize = FoliaType.row,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = value.uppercase(),
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                }
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 主题名 ----
        val name = spec.name
        val nameError = when {
            name.trim().isEmpty() -> "名称不能为空"
            name.trim().length > ThemeLimits.NAME_MAX_LENGTH ->
                "名称最多 ${ThemeLimits.NAME_MAX_LENGTH} 个字"
            else -> null
        }
        FoliaTextField(
            value = name,
            onValueChange = { raw ->
                val clipped = raw.take(ThemeLimits.NAME_MAX_LENGTH * 2)
                patchSpec { it.copy(name = clipped) }
            },
            label = "主题名称（${if (mode == QuickMode.LIGHT) "亮色" else "暗色"}）",
            placeholder = "例如：忧郁破晓",
        )
        if (nameError != null) {
            Text(
                text = nameError,
                color = colors.error,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 取色器卡片 ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaRadius.xl))
                .background(colors.card)
                .border(1.dp, colors.line, RoundedCornerShape(FoliaRadius.xl))
                .padding(FoliaSpacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                Text(
                    text = activeField.label,
                    color = colors.primary,
                    fontSize = FoliaType.row,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = activeField.hint,
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(10.dp))
            FoliaColorPicker(
                value = colorOf(activeField),
                onChange = { value -> writeColor(activeField, value) },
                swatches = recommended,
                areaHeight = 140.dp,
            )
        }

        Spacer(Modifier.height(FoliaSpacing.md))

        // ---- 底部按钮 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Text(
                text = "颜色改动即时在样例条预览",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier.weight(1f),
            )
            FoliaTextButton(
                text = "取消",
                onClick = onDismiss,
                color = colors.textSecondary,
                container = colors.fill,
                horizontalPadding = 12.dp,
                verticalPadding = 7.dp,
            )
            FoliaTextButton(
                text = "保存并应用",
                onClick = ::save,
                enabled = nameValid,
                color = colors.onAccent,
                container = colors.accent,
                horizontalPadding = 14.dp,
                verticalPadding = 7.dp,
            )
        }
    }
}

private enum class QuickMode { LIGHT, DARK }

private enum class QuickColorField(val label: String, val hint: String) {
    BACKGROUND("背景色", "页面底色"),
    PRIMARY("主文字色", "正文与标题"),
    ACCENT("强调色", "高亮 / 按钮 / 进度"),
    SECONDARY("次文字色", "说明文字与次要信息"),
    ;
}

/** 样例条（对应 sonnet `ThemeQuickSample`）：歌词行 + 正在播放卡 + 强调色按钮。 */
@Composable
private fun ThemeQuickSample(spec: ThemeSpec) {
    val bg = quickHex(spec.backgroundColor)
    val fg = quickHex(spec.primaryColor)
    val accent = quickHex(spec.accentColor)
    val secondary = quickHex(spec.secondaryColor)
    val accentText = if (accent.luminance() > 0.55f) Color.Black else Color.White

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(FoliaRadius.xl))
            .background(bg)
            .border(1.dp, FoliaTheme.colors.line, RoundedCornerShape(FoliaRadius.xl)),
    ) {
        // 次色光晕：半透明径向渐变，模拟歌词背景的色雾。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(secondary.copy(alpha = 0.28f), Color.Transparent),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = fg.copy(alpha = 0.42f))) { append("霓虹落在 ") }
                        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append("你") }
                        withStyle(SpanStyle(color = fg)) { append(" 的侧脸") }
                    },
                    fontSize = FoliaType.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "night breeze carries your name",
                    color = secondary,
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                )
            }
            // 正在播放卡
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(FoliaRadius.md))
                    .background(fg.copy(alpha = 0.09f))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(FoliaRadius.sm))
                        .background(accent.copy(alpha = 0.55f)),
                )
                Column {
                    Text(
                        text = "夜行列车",
                        color = fg,
                        fontSize = FoliaType.tag,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "Folia",
                        color = secondary,
                        fontSize = FoliaType.tag,
                        maxLines = 1,
                    )
                }
            }
            // 强调色按钮（只是样例，不响应点击）
            Box(
                modifier = Modifier
                    .clip(FoliaRadius.pill)
                    .background(accent)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "播放",
                    color = accentText,
                    fontSize = FoliaType.hint,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** `#rrggbb` → 不透明 Compose 颜色（样例条与色井只负责显示主题草稿色，不读界面主题）。 */
private fun quickHex(value: String): Color {
    val rgb = HexColor.parse(value) ?: 0xFFFFFF
    return Color(0xFF000000L or rgb.toLong())
}
