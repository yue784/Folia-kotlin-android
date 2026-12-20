package dev.folia.player.ui.themepark

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.ai.ThemeAiJsonParser
import dev.folia.domain.ai.ThemeAiPrompt
import dev.folia.domain.color.HexColor
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.DualThemeCodec
import dev.folia.domain.model.FontStyle
import dev.folia.domain.model.LucideIconCatalog
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.ThemeEditorPalette
import dev.folia.domain.model.ThemeLimits
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.ThemeSpec
import dev.folia.domain.model.WordColor
import dev.folia.domain.model.toFoliaTheme
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaColorPicker
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsTabs
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.player.monet.rememberMonetCover
import dev.folia.player.ui.settings.ThemeSnapshot
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.delay
import kotlin.math.sin

private enum class ThemeEditTarget(val label: String) {
    AI("AI 主题"),
    CUSTOM("自定义主题"),
}

private enum class EditMode(val label: String) {
    LIGHT("亮色"),
    DARK("暗色"),
}

private enum class ParkTab(val id: String, val label: String) {
    COLORS("colors", "配色"),
    DETAILS("details", "信息"),
    CONTENT("content", "内容"),
    AI("ai", "AI"),
}

private enum class ColorField(val key: String, val label: String, val hint: String) {
    BACKGROUND("backgroundColor", "背景色", "页面底色"),
    PRIMARY("primaryColor", "主文字色", "正文与标题"),
    ACCENT("accentColor", "强调色", "高亮 / 按钮 / 进度"),
    SECONDARY("secondaryColor", "次文字色", "说明文字与次要信息"),
}

/**
 * 主题乐园（对应上游 `components/modal/ThemePark.tsx` + `theme-park 子组件`）。
 *
 * 四页签：配色 / 信息 / 内容 / AI；AI 与自定义两个目标各自保留一份草稿，亮暗两面分开编辑；
 * 支持取色器 + 推荐色（封面色在前）、名称 / 描述校验、wordColors / lyricsIcons 编辑、
 * 复制提示词 / 粘贴 JSON 导入草稿 / 导出草稿 JSON，以及基于当前歌曲的草稿生成。
 */
@Composable
fun ThemeParkScreen(
    viewModel: ThemeViewModel,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val context = LocalContext.current
    val customTheme by viewModel.customTheme.collectAsStateWithLifecycle()
    val aiTheme by viewModel.aiTheme.collectAsStateWithLifecycle()
    val coverColors by viewModel.coverColors.collectAsStateWithLifecycle()
    val generation by viewModel.generation.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val settingsValues by viewModel.settingsValues.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    // 预览复用播放页当前的歌词样式与调音参数，保证「预览里看到的就是播放页的」。
    val themeGenerationSource = settingsValues["theme_generation_source"] ?: "ai"
    val lyricStyle = remember(settingsValues) { LyricVisualStyle.fromKey(settingsValues[LyricStyleKeys.STYLE]) }
    val monetVisuals = remember(settingsValues) { MonetVisuals.fromSettings(settingsValues) }
    val lyricStyleSettings = remember(settingsValues) { LyricStyleSettings.fromSettings(settingsValues) }

    var target by remember { mutableStateOf(ThemeEditTarget.AI) }
    var mode by remember { mutableStateOf(if (systemDark) EditMode.DARK else EditMode.LIGHT) }
    var hasChosenTarget by remember { mutableStateOf(false) }
    var defaultsApplied by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(ParkTab.COLORS) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    val drafts = remember { mutableStateMapOf<ThemeEditTarget, DualTheme>() }
    val previousBases = remember { mutableStateMapOf<ThemeEditTarget, DualTheme>() }

    LaunchedEffect(snapshot) {
        val snap = snapshot ?: return@LaunchedEffect
        // 用同一份快照里的主题做种子，避免从 viewModel 的多个 StateFlow 各读一次时互相错位。
        val seed = when {
            snap.activeSource == ThemeSource.CUSTOM && snap.customTheme != null -> snap.customTheme
            snap.aiTheme != null -> snap.aiTheme
            else -> viewModel.defaultCustomTheme()
        }
        val customBase = normalizeParkDual(snap.customTheme ?: seed, ThemeEditTarget.CUSTOM, seed)
        val aiBase = normalizeParkDual(snap.aiTheme ?: seed, ThemeEditTarget.AI, seed)
        listOf(ThemeEditTarget.CUSTOM to customBase, ThemeEditTarget.AI to aiBase).forEach { (key, base) ->
            val previous = previousBases[key]
            val current = drafts[key]
            // 别处保存/重新生成的主题刷新基线；但用户改到一半的草稿绝不覆盖。
            if (current == null || previous == null || current == previous) {
                drafts[key] = base
            }
            previousBases[key] = base
        }
        // 用户没手动选过目标时，跟随 App 当前生效的主题来源；与上游 resolveInitialTarget 一致。
        if (!hasChosenTarget) {
            target = resolveInitialParkTarget(snap)
        }
        // 首次读盘后对齐当前明暗，不默认落在「暗色」上。
        if (!defaultsApplied) {
            defaultsApplied = true
            val isDark = when (snap.mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }
            mode = if (isDark) EditMode.DARK else EditMode.LIGHT
        }
    }

    BackHandler(onBack = onDismiss)

    fun setStatus(text: String, error: Boolean = false) {
        status = text
        statusIsError = error
    }

    val draft = drafts[target]
    val nameValid = draft != null &&
        draft.light.name.trim().let { it.isNotEmpty() && it.length <= ThemeLimits.NAME_MAX_LENGTH } &&
        draft.dark.name.trim().let { it.isNotEmpty() && it.length <= ThemeLimits.NAME_MAX_LENGTH }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (colors.isDark) 0.6f else 0.38f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = FoliaControl.overlayPaddingH,
                    vertical = FoliaControl.overlayPaddingV,
                ),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(FoliaControl.windowHeightFraction)
                    .clip(RoundedCornerShape(FoliaControl.windowRadius))
                    .background(colors.window)
                    .border(FoliaControl.hairline, colors.line2, RoundedCornerShape(FoliaControl.windowRadius))
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    // ---- 标题栏 ----
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "主题乐园",
                                color = colors.primary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "编辑亮 / 暗双主题；AI 与自定义各保留一份草稿",
                                color = colors.textSecondary,
                                fontSize = FoliaType.hint,
                            )
                        }
                        FoliaTextButton(
                            text = "关闭",
                            onClick = onDismiss,
                            color = colors.textSecondary,
                            container = colors.fill,
                            horizontalPadding = 12.dp,
                            verticalPadding = 6.dp,
                        )
                    }

                    // ---- 目标 + 重置 / 保存 ----
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    ) {
                        FoliaSegmented(
                            options = ThemeEditTarget.entries.toList(),
                            selected = target,
                            onSelect = {
                                hasChosenTarget = true
                                target = it
                                status = null
                            },
                            label = { it.label },
                            modifier = Modifier.weight(1f),
                        )
                        FoliaTextButton(
                            text = "重置",
                            onClick = {
                                val current = drafts[target]
                                if (target == ThemeEditTarget.CUSTOM && current != null) {
                                    // 上游 reset：自定义目标只把四色重置回内置基线，名称/描述/词色/图标保留。
                                    val base = viewModel.defaultCustomTheme()
                                    drafts[target] = current.copy(
                                        light = current.light.copy(
                                            backgroundColor = base.light.backgroundColor,
                                            primaryColor = base.light.primaryColor,
                                            accentColor = base.light.accentColor,
                                            secondaryColor = base.light.secondaryColor,
                                        ),
                                        dark = current.dark.copy(
                                            backgroundColor = base.dark.backgroundColor,
                                            primaryColor = base.dark.primaryColor,
                                            accentColor = base.dark.accentColor,
                                            secondaryColor = base.dark.secondaryColor,
                                        ),
                                    )
                                    setStatus("已把自定义主题的四色重置为默认基线")
                                } else {
                                    (previousBases[target] ?: current)?.let { drafts[target] = it }
                                    setStatus("已重置为当前保存的主题")
                                }
                            },
                            color = colors.textSecondary,
                            container = colors.fill,
                            horizontalPadding = 10.dp,
                            verticalPadding = 6.dp,
                        )
                        FoliaTextButton(
                            text = when (target) {
                                ThemeEditTarget.AI -> "保存 AI 主题"
                                ThemeEditTarget.CUSTOM -> "保存并应用自定义"
                            },
                            onClick = {
                                val current = draft
                                if (current == null || !nameValid) {
                                    setStatus("亮色与暗色的主题名称都不能为空，且不超过 ${ThemeLimits.NAME_MAX_LENGTH} 字", error = true)
                                } else {
                                    val finalTheme = normalizeParkDual(current, target, previousBases[target])
                                    if (target == ThemeEditTarget.AI) {
                                        viewModel.saveAiTheme(finalTheme)
                                        setStatus("已保存 AI 主题并应用")
                                    } else {
                                        viewModel.saveCustomTheme(finalTheme)
                                        setStatus("已保存自定义主题并应用")
                                    }
                                }
                            },
                            enabled = draft != null && nameValid,
                            color = colors.onAccent,
                            container = colors.accent,
                            horizontalPadding = 12.dp,
                            verticalPadding = 6.dp,
                        )
                    }

                    // ---- 页签 ----
                    val tabs = ParkTab.entries.map { parkTab ->
                        val label = if (parkTab == ParkTab.DETAILS && !nameValid) "${parkTab.label} ·" else parkTab.label
                        parkTab.id to label
                    }
                    FoliaSettingsTabs(
                        tabs = tabs,
                        activeId = tab.id,
                        onSelect = { id -> ParkTab.entries.firstOrNull { it.id == id }?.let { tab = it } },
                        modifier = Modifier.padding(top = FoliaSpacing.xs),
                    )

                    val message = status ?: generation.error ?: generation.message
                    if (!message.isNullOrBlank()) {
                        Text(
                            text = message,
                            color = if (statusIsError || generation.error != null) colors.error else colors.textSecondary,
                            fontSize = FoliaType.hint,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (draft == null) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("正在读取主题…", color = colors.textSecondary, fontSize = FoliaType.hint)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(top = FoliaSpacing.sm)
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp),
                        ) {
                            ThemeParkPreview(
                                viewModel = viewModel,
                                dual = draft,
                                mode = mode,
                                target = target,
                                style = lyricStyle,
                                visuals = monetVisuals,
                                styleSettings = lyricStyleSettings,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                            ) {
                                FoliaSegmented(
                                    options = EditMode.entries.toList(),
                                    selected = mode,
                                    onSelect = { mode = it },
                                    label = { it.label },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            when (tab) {
                                ParkTab.COLORS -> ColorsTab(
                                    draft = draft,
                                    baseTheme = previousBases[target] ?: draft,
                                    mode = mode,
                                    coverColors = coverColors,
                                    onPatch = { patch ->
                                        drafts[target] = if (mode == EditMode.LIGHT) {
                                            draft.copy(light = patch(draft.light))
                                        } else {
                                            draft.copy(dark = patch(draft.dark))
                                        }
                                    },
                                )
                                ParkTab.DETAILS -> DetailsTab(
                                    draft = draft,
                                    mode = mode,
                                    onPatch = { patch ->
                                        drafts[target] = if (mode == EditMode.LIGHT) {
                                            draft.copy(light = patch(draft.light))
                                        } else {
                                            draft.copy(dark = patch(draft.dark))
                                        }
                                    },
                                )
                                ParkTab.CONTENT -> ContentTab(
                                    draft = draft,
                                    mode = mode,
                                    onUpdateShared = { patch ->
                                        // 只把共享字段（词色 / 重点词 / 图标）写进亮暗两侧，其余字段
                                        // （名称、描述、四色、字体、provider）保持各自原样。
                                        fun apply(spec: ThemeSpec) = spec.copy(
                                            wordColors = patch.wordColors ?: spec.wordColors,
                                            emphasisWords = patch.emphasisWords ?: spec.emphasisWords,
                                            lyricsIcons = patch.lyricsIcons ?: spec.lyricsIcons,
                                        )
                                        drafts[target] = draft.copy(
                                            light = apply(draft.light),
                                            dark = apply(draft.dark),
                                        )
                                    },
                                )
                                ParkTab.AI -> AiTab(
                                    context = context,
                                    generating = generation.generating,
                                    generateLabel = if (themeGenerationSource == "cover") "用封面取色生成草稿" else "用 AI 生成草稿",
                                    onCopyPrompt = {
                                        viewModel.requestManualPromptForCurrentSong { prompt ->
                                            copyToClipboard(context, prompt)
                                            setStatus("已复制提示词（含当前歌曲文本），可粘贴到外部 AI 工具")
                                        }
                                    },
                                    onImportJson = {
                                        val raw = readClipboard(context)
                                        // 缺失字段沿用当前目标的已保存基线（上游 replaceDraft 的
                                        // fallbackTheme=baseTheme），而不是 AI Light/Dark。
                                        val parsed = raw?.let {
                                            ThemeAiJsonParser.parseDualTheme(it, previousBases[target] ?: draft)
                                        }
                                        if (parsed != null) {
                                            drafts[target] = normalizeParkDual(parsed, target, previousBases[target])
                                            setStatus("已从剪贴板导入草稿（尚未保存）")
                                        } else {
                                            setStatus("剪贴板内容不是合法的双主题 JSON", error = true)
                                        }
                                    },
                                    onExportJson = {
                                        val exported = normalizeParkDual(draft, target, previousBases[target])
                                        copyToClipboard(context, DualThemeCodec.encode(exported))
                                        setStatus("已复制当前草稿 JSON")
                                    },
                                    onGenerate = {
                                        // 生成是异步的：发起时记下目标，结果写回发起时那一份草稿，
                                        // 用户中途切换 AI / 自定义目标不会把草稿写错边。
                                        val requestTarget = target
                                        viewModel.generateDraftFromCurrentSong { result ->
                                            result.onSuccess { dual ->
                                                drafts[requestTarget] = normalizeParkDual(
                                                    dual,
                                                    requestTarget,
                                                    previousBases[requestTarget],
                                                )
                                                if (target == requestTarget) {
                                                    setStatus("已基于当前歌曲生成主题草稿")
                                                } else {
                                                    setStatus("已生成草稿，已写入「${requestTarget.label}」")
                                                }
                                            }.onFailure { error ->
                                                if (target == requestTarget) {
                                                    setStatus(error.message ?: "生成主题失败", error = true)
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// 预览
// -------------------------------------------------------------------------------------------

private enum class PreviewSource(val label: String) {
    SAMPLE("内置示例"),
    LIVE("当前歌曲"),
}

/** 主题乐园内置示例歌词：中英混合，能同时看出 CJK 短语词色与英文整词词色。 */
private const val PREVIEW_SAMPLE_LRC = """[00:00.00]霓虹落在你的侧脸
[00:03.20]night breeze carries your name
[00:06.40]我们沿着海岸线奔跑
[00:09.60]hold me close, don't let go"""

/**
 * 主题乐园预览：与播放页使用同一套渲染（[MonetBackdrop] 背景 + [LyricStage] 歌词），
 * 上方叠主题名 / 描述，下方叠正在播放卡片、进度线与按钮；支持暂停 / 重播与
 * 「内置示例 / 当前歌曲」切换。所有颜色取自草稿主题当前正在编辑的亮/暗面。
 */
@Composable
private fun ThemeParkPreview(
    viewModel: ThemeViewModel,
    dual: DualTheme,
    mode: EditMode,
    target: ThemeEditTarget,
    style: LyricVisualStyle,
    visuals: MonetVisuals,
    styleSettings: LyricStyleSettings,
) {
    val appColors = FoliaTheme.colors
    val spec = if (mode == EditMode.LIGHT) dual.light else dual.dark
    val theme = remember(spec, mode, target) {
        spec.toFoliaTheme(id = "park-${target.name}", isDark = mode == EditMode.DARK)
    }
    val c = remember(theme) { FoliaColors.from(theme) }
    val sampleLyrics = remember { LyricParsers.parseLrc(PREVIEW_SAMPLE_LRC) }

    var source by remember { mutableStateOf(PreviewSource.SAMPLE) }
    var liveLyrics by remember { mutableStateOf<ParsedLyrics?>(null) }
    var liveLoading by remember { mutableStateOf(false) }
    var liveMessage by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(true) }
    var positionMs by remember { mutableStateOf(0L) }

    val track by viewModel.currentTrack.collectAsStateWithLifecycle()
    val cover = rememberMonetCover(track, viewModel::loadCoverBitmap)
    val lyrics = if (source == PreviewSource.LIVE) liveLyrics ?: sampleLyrics else sampleLyrics
    val totalMs = remember(lyrics) {
        ((lyrics.lines.lastOrNull()?.endMs ?: 12_000L) + 900L).coerceAtLeast(4_000L)
    }
    val previewTitle = if (source == PreviewSource.LIVE) {
        track?.title?.takeIf { it.isNotBlank() } ?: "Cappella Preview"
    } else {
        "Cappella Preview"
    }
    val previewArtist = if (source == PreviewSource.LIVE) {
        track?.artist?.takeIf { it.isNotBlank() } ?: "Folia"
    } else {
        "Folia"
    }
    val previewAlbum = if (source == PreviewSource.LIVE) track?.album.orEmpty() else ""

    val previewTrackKey = track?.stableId
    // 切换来源或切歌都重新加载：旧歌词不能配新歌标题；取消时 finally 复位 loading，
    // 否则从「当前歌曲」切回示例后再次打开会永远卡在加载中。
    LaunchedEffect(source, previewTrackKey) {
        if (source != PreviewSource.LIVE) return@LaunchedEffect
        liveLoading = true
        liveMessage = null
        liveLyrics = null
        try {
            val loaded = viewModel.loadCurrentSongPreviewLyrics()
            if (loaded != null && loaded.lines.isNotEmpty()) {
                liveLyrics = loaded
            } else {
                liveMessage = "当前没有可用的歌曲歌词，已切回内置示例"
                source = PreviewSource.SAMPLE
            }
        } finally {
            liveLoading = false
        }
    }
    LaunchedEffect(lyrics) { positionMs = 0L }
    LaunchedEffect(playing, lyrics, totalMs) {
        if (!playing) return@LaunchedEffect
        while (true) {
            delay(33)
            positionMs += 33
            if (positionMs >= totalMs) positionMs = 0L
        }
    }

    // 合成频谱帧：与上游 useThemeParkPreviewClock 同思路，让依赖 realtime 的样式在预览里也动起来。
    val frameState = remember {
        mutableStateOf(
            RealtimeFrame(
                rms = 0.24f,
                bass = 0.18f,
                mid = 0.15f,
                treble = 0.10f,
                bpm = 120f,
                beatSource = "FFT_FALLBACK",
                bands = List(12) { 0.14f + (it % 4) * 0.03f },
            ),
        )
    }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var waveMs = 0f
        fun wave(offset: Float, speed: Float, floor: Float, amplitude: Float): Float =
            floor + ((sin(waveMs * speed + offset) * 0.5f + 0.5f) * amplitude)
        while (true) {
            delay(33)
            waveMs += 33f
            val power = wave(0.2f, 0.0024f, 0.16f, 0.18f)
            val bass = wave(0.9f, 0.0032f, 0.14f, 0.20f)
            val mid = wave(2.6f, 0.0023f, 0.10f, 0.14f)
            val treble = wave(4.2f, 0.0046f, 0.08f, 0.14f)
            val kick = ((waveMs % 500f) / 500f)
            frameState.value = RealtimeFrame(
                rms = power,
                bass = bass,
                mid = mid,
                treble = treble,
                beat = kick < 0.08f,
                onBeat = kick < 0.08f,
                beatPhase = kick,
                bpm = 120f,
                beatSource = "FFT_FALLBACK",
                bands = List(12) { index ->
                    val f = index / 11f
                    (bass * (1f - f) + mid * 0.6f * f + treble * f * 0.5f).coerceIn(0.02f, 1f)
                },
                beatEnvelope = (1f - kick).coerceIn(0f, 1f),
            )
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(c.background)
                .border(1.dp, c.outline, RoundedCornerShape(FoliaRadius.lg)),
        ) {
            // 与播放页同一背景：莫奈取色/封面烘焙；静止与调谐不挂背景渲染器，露出主题底色。
            if (style != LyricVisualStyle.STILL && style != LyricVisualStyle.TUNE) {
                val stageVisuals = if (style == LyricVisualStyle.SONNET || style == LyricVisualStyle.TEMPERA) {
                    visuals.copy(backgroundLayout = MonetBackgroundLayout.FULL_OVERLAY)
                } else {
                    visuals
                }
                MonetBackdrop(
                    cover = cover,
                    colors = c,
                    visuals = stageVisuals,
                    frames = frameState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            LyricStage(
                lyrics = lyrics,
                positionMs = positionMs,
                playing = playing,
                style = style,
                visuals = visuals,
                styleSettings = styleSettings,
                intensity = spec.animationIntensity,
                title = previewTitle,
                artist = previewArtist,
                album = previewAlbum,
                colors = c,
                wordColors = theme.wordColors,
                songKey = "park-${target.name}-${source.name}",
                themeName = spec.name,
                themeDescription = spec.description.ifBlank { null },
                fontWeight = spec.fontWeight,
                lyricsIcons = spec.lyricsIcons,
                fontStyle = spec.fontStyle,
                coverImage = cover,
                coverUrl = track?.coverUrl,
                albumId = track?.albumId ?: -1L,
                loadCover = viewModel::loadCoverBitmap,
                realtime = frameState,
                compactInsets = true,
                modifier = Modifier.fillMaxSize(),
            )

            // 左上：主题名 + 描述（用草稿主题色，直观看到两档文字的对比）。
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 10.dp, end = 170.dp),
            ) {
                Text(
                    text = spec.name.ifBlank { "主题名称" },
                    color = c.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = spec.description.ifBlank { "主题描述会显示在这里" },
                    color = c.secondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 右上：预览来源与暂停/播放。
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FoliaSegmented(
                    options = PreviewSource.entries.toList(),
                    selected = source,
                    onSelect = { next ->
                        if (next != source) {
                            source = next
                            liveMessage = null
                        }
                    },
                    label = { option ->
                        if (option == PreviewSource.LIVE && liveLoading) "加载中…" else option.label
                    },
                    modifier = Modifier.width(152.dp),
                )
                FoliaTextButton(
                    text = if (playing) "暂停" else "播放",
                    onClick = { playing = !playing },
                    color = c.onAccent,
                    container = c.accent,
                    horizontalPadding = 10.dp,
                    verticalPadding = 5.dp,
                )
            }

            // 底部：正在播放卡片（主题卡片底 + 主/次文字色）+ 进度线 + 强调色按钮。
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(10.dp))
                        .background(lerp(c.background, c.primary, 0.09f))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val thumbnail = cover
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(lerp(c.background, c.accent, 0.55f)),
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Column {
                        Text(
                            text = previewTitle,
                            color = c.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = previewArtist,
                            color = c.secondary,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.primary.copy(alpha = 0.22f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(c.accent),
                    )
                }
                Text(
                    text = formatPreviewTime(positionMs),
                    color = c.secondary,
                    fontSize = 10.sp,
                )
                FoliaTextButton(
                    text = "重播",
                    onClick = {
                        positionMs = 0L
                        playing = true
                    },
                    color = c.onAccent,
                    container = c.accent.copy(alpha = 0.86f),
                    horizontalPadding = 9.dp,
                    verticalPadding = 4.dp,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "预览 ${if (target == ThemeEditTarget.AI) "AI 主题" else "自定义主题"} · ${mode.label} · ${style.label} · ${formatPreviewTime(positionMs)} / ${formatPreviewTime(totalMs)}",
                color = appColors.textSecondary,
                fontSize = FoliaType.hint,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (liveMessage != null) {
                Text(
                    text = liveMessage.orEmpty(),
                    color = appColors.error,
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatPreviewTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

// -------------------------------------------------------------------------------------------
// 配色页签
// -------------------------------------------------------------------------------------------

@Composable
private fun ColorsTab(
    draft: DualTheme,
    baseTheme: DualTheme,
    mode: EditMode,
    coverColors: List<String>,
    onPatch: ((ThemeSpec) -> ThemeSpec) -> Unit,
) {
    val colors = FoliaTheme.colors
    val spec = if (mode == EditMode.LIGHT) draft.light else draft.dark
    // 上游推荐色来自「编辑开始时的基线主题 + 封面四色」，不会随着用户拖动颜色而漂移。
    val recommended = remember(baseTheme, coverColors) {
        ThemeEditorPalette.buildRecommendedColors(baseTheme, coverColors)
    }
    var activeField by remember { mutableStateOf<ColorField?>(ColorField.ACCENT) }

    fun colorOf(field: ColorField): String = when (field) {
        ColorField.BACKGROUND -> spec.backgroundColor
        ColorField.PRIMARY -> spec.primaryColor
        ColorField.ACCENT -> spec.accentColor
        ColorField.SECONDARY -> spec.secondaryColor
    }

    fun setColor(field: ColorField, value: String) {
        onPatch { current ->
            when (field) {
                ColorField.BACKGROUND -> current.copy(backgroundColor = value)
                ColorField.PRIMARY -> current.copy(primaryColor = value)
                ColorField.ACCENT -> current.copy(accentColor = value)
                ColorField.SECONDARY -> current.copy(secondaryColor = value)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm)) {
        Text("推荐色（封面在前，点击应用到下方选中的颜色）", color = colors.textSecondary, fontSize = FoliaType.hint)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (recommended.isEmpty()) {
                Text("暂无推荐色", color = colors.textTertiary, fontSize = FoliaType.hint)
            }
            recommended.forEach { hex ->
                val rgb = HexColor.parse(hex) ?: 0xFFFFFF
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF000000L or rgb.toLong()))
                        .border(1.dp, colors.line2, CircleShape)
                        .foliaClickable {
                            activeField?.let { field -> setColor(field, hex) }
                        },
                )
            }
        }

        ColorField.entries.forEach { field ->
            val value = colorOf(field)
            val active = activeField == field
            FoliaSettingRow(
                title = field.label,
                subtitle = "${field.hint} · 当前 $value",
                sub = true,
                stacked = true,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val rgb = HexColor.parse(value) ?: 0xFFFFFF
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF000000L or rgb.toLong()))
                            .border(
                                if (active) 2.dp else 1.dp,
                                if (active) colors.accent else colors.line2,
                                RoundedCornerShape(8.dp),
                            )
                            .foliaClickable { activeField = if (active) null else field },
                    )
                    HexInputField(
                        value = value,
                        enabled = true,
                        onValueChange = { setColor(field, it) },
                        modifier = Modifier.weight(1f),
                    )
                    FoliaTextButton(
                        text = if (active) "收起" else "取色",
                        onClick = { activeField = if (active) null else field },
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 10.dp,
                        verticalPadding = 6.dp,
                    )
                }
                if (active) {
                    FoliaColorPicker(
                        value = value,
                        onChange = { setColor(field, it) },
                        swatches = recommended,
                        areaHeight = 120.dp,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HexInputField(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 输入中间态（例如刚删到 "#12"）留在本地，只有合法 #rgb / #rrggbb 才写回主题。
    var text by remember(value) { mutableStateOf(value) }
    FoliaTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            ThemeSanitizer.normalizeHexCandidate(raw)?.let(onValueChange)
        },
        modifier = modifier,
        placeholder = "#rrggbb",
        enabled = enabled,
    )
}

// -------------------------------------------------------------------------------------------
// 信息页签
// -------------------------------------------------------------------------------------------

@Composable
private fun DetailsTab(
    draft: DualTheme,
    mode: EditMode,
    onPatch: ((ThemeSpec) -> ThemeSpec) -> Unit,
) {
    val colors = FoliaTheme.colors
    val spec = if (mode == EditMode.LIGHT) draft.light else draft.dark
    val name = spec.name
    val description = spec.description
    val nameError = when {
        name.trim().isEmpty() -> "名称不能为空"
        name.trim().length > ThemeLimits.NAME_MAX_LENGTH -> "名称最多 ${ThemeLimits.NAME_MAX_LENGTH} 个字"
        else -> null
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm)) {
        FoliaSettingBlock(
            title = "主题名称（${mode.label}）",
            subtitle = nameError ?: "${name.trim().length} / ${ThemeLimits.NAME_MAX_LENGTH}；建议 10 字以内，体现情绪与明暗",
            first = true,
        ) {
            FoliaTextField(
                value = name,
                onValueChange = { raw ->
                    val clipped = if (raw.length > ThemeLimits.NAME_MAX_LENGTH * 2) raw.take(ThemeLimits.NAME_MAX_LENGTH * 2) else raw
                    onPatch { it.copy(name = clipped) }
                },
                placeholder = "例如：忧郁破晓",
            )
            if (nameError != null) {
                Text(
                    text = nameError,
                    color = colors.error,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        FoliaSettingBlock(
            title = "主题描述（${mode.label}）",
            subtitle = "${description.trim().length} / ${ThemeLimits.DESCRIPTION_MAX_LENGTH}；一句有画面感的情绪描述",
        ) {
            FoliaTextField(
                value = description,
                onValueChange = { raw ->
                    val clipped = if (raw.length > ThemeLimits.DESCRIPTION_MAX_LENGTH) {
                        raw.take(ThemeLimits.DESCRIPTION_MAX_LENGTH)
                    } else {
                        raw
                    }
                    onPatch { it.copy(description = clipped) }
                },
                placeholder = "例如：微醺的夏夜吹拂过一阵海风。",
            )
        }
        FoliaSettingRow(
            title = "提供方",
            subtitle = spec.provider.ifBlank { "未标记" },
            sub = true,
        )
    }
}

// -------------------------------------------------------------------------------------------
// 内容页签（wordColors / lyricsIcons，亮暗共用）
// -------------------------------------------------------------------------------------------

/** 内容页签只编辑这三个共享字段；回调不能拿整份 ThemeSpec 覆盖亮暗任一侧。 */
private data class ThemeSharedPatch(
    val wordColors: List<WordColor>? = null,
    val emphasisWords: List<String>? = null,
    val lyricsIcons: List<String>? = null,
)

@Composable
private fun ContentTab(
    draft: DualTheme,
    mode: EditMode,
    onUpdateShared: (ThemeSharedPatch) -> Unit,
) {
    val colors = FoliaTheme.colors
    val shared = draft.light
    val emphasisAccent = HexColor.parse(if (mode == EditMode.LIGHT) draft.light.accentColor else draft.dark.accentColor) ?: 0xEA580C
    var draftWord by remember { mutableStateOf("") }
    var draftColor by remember { mutableStateOf("#ffffff") }
    var draftEmphasis by remember { mutableStateOf("") }
    var draftIcon by remember { mutableStateOf("") }
    val iconValid = draftIcon.isBlank() || LucideIconCatalog.has(draftIcon)

    Column(modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm)) {
        FoliaSettingBlock(
            title = "关键词颜色（${shared.wordColors.size} / ${ThemeLimits.WORD_COLOR_LIMIT}）",
            subtitle = "亮 / 暗共用同一组词色；英文词不含标点与空格，颜色为 #rrggbb",
            first = true,
        ) {
            shared.wordColors.forEachIndexed { index, entry ->
                WordColorRow(
                    entry = entry,
                    onChange = { next ->
                        val list = shared.wordColors.toMutableList()
                        if (index in list.indices) {
                            list[index] = next
                            onUpdateShared(ThemeSharedPatch(wordColors = list))
                        }
                    },
                    onRemove = {
                        val list = shared.wordColors.toMutableList()
                        if (index in list.indices) {
                            list.removeAt(index)
                            onUpdateShared(ThemeSharedPatch(wordColors = list))
                        }
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FoliaTextField(
                    value = draftWord,
                    onValueChange = { draftWord = it },
                    modifier = Modifier.weight(1.2f),
                    placeholder = "词语",
                )
                HexInputField(
                    value = draftColor,
                    enabled = true,
                    onValueChange = { draftColor = it },
                    modifier = Modifier.weight(0.9f),
                )
                FoliaTextButton(
                    text = "添加",
                    onClick = {
                        val word = draftWord.trim()
                        val rgb = HexColor.parse(draftColor)
                        if (rgb != null && word.isNotEmpty() && shared.wordColors.size < ThemeLimits.WORD_COLOR_LIMIT) {
                            onUpdateShared(
                                ThemeSharedPatch(
                                    wordColors = shared.wordColors + WordColor(
                                        word = word,
                                        color = 0xFF000000L or rgb.toLong(),
                                    ),
                                ),
                            )
                            draftWord = ""
                        }
                    },
                    enabled = draftWord.trim().isNotEmpty() &&
                        shared.wordColors.size < ThemeLimits.WORD_COLOR_LIMIT &&
                        HexColor.parse(draftColor) != null,
                    color = colors.primary,
                    container = colors.fill,
                    horizontalPadding = 10.dp,
                    verticalPadding = 6.dp,
                )
            }
        }

        FoliaSettingBlock(
            title = "重点词（${shared.emphasisWords.size} / ${ThemeLimits.EMPHASIS_WORD_LIMIT}）",
            subtitle = "一行歌词的情绪核心词；渲染时用当前亮 / 暗面的强调色上色，无需再写进词色表",
        ) {
            shared.emphasisWords.forEachIndexed { index, word ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF000000L or emphasisAccent.toLong()))
                            .border(1.dp, colors.line2, CircleShape),
                    )
                    Text(
                        text = word,
                        color = colors.primary,
                        fontSize = FoliaType.hint,
                        modifier = Modifier.weight(1f),
                    )
                    FoliaTextButton(
                        text = "移除",
                        onClick = {
                            val list = shared.emphasisWords.toMutableList()
                            if (index in list.indices) {
                                list.removeAt(index)
                                onUpdateShared(ThemeSharedPatch(emphasisWords = list))
                            }
                        },
                        color = colors.textSecondary,
                        container = colors.fill,
                        horizontalPadding = 8.dp,
                        verticalPadding = 4.dp,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FoliaTextField(
                    value = draftEmphasis,
                    onValueChange = { draftEmphasis = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "重点词，如 侧脸",
                )
                FoliaTextButton(
                    text = "添加",
                    onClick = {
                        val word = draftEmphasis.trim()
                        if (word.isNotEmpty() &&
                            shared.emphasisWords.size < ThemeLimits.EMPHASIS_WORD_LIMIT &&
                            shared.emphasisWords.none { it.equals(word, ignoreCase = true) }
                        ) {
                            onUpdateShared(ThemeSharedPatch(emphasisWords = shared.emphasisWords + word))
                            draftEmphasis = ""
                        }
                    },
                    enabled = draftEmphasis.trim().isNotEmpty() &&
                        shared.emphasisWords.size < ThemeLimits.EMPHASIS_WORD_LIMIT &&
                        shared.emphasisWords.none { it.equals(draftEmphasis.trim(), ignoreCase = true) },
                    color = colors.primary,
                    container = colors.fill,
                    horizontalPadding = 10.dp,
                    verticalPadding = 6.dp,
                )
            }
        }

        FoliaSettingBlock(
            title = "歌词图标（${shared.lyricsIcons.size} / ${ThemeLimits.LYRICS_ICON_LIMIT}）",
            subtitle = "Lucide 图标 PascalCase 名称（如 CloudRain、Star、Heart），亮 / 暗共用",
        ) {
            shared.lyricsIcons.forEachIndexed { index, icon ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = icon,
                        color = if (LucideIconCatalog.has(icon)) colors.primary else colors.error,
                        fontSize = FoliaType.hint,
                        modifier = Modifier.weight(1f),
                    )
                    if (!LucideIconCatalog.has(icon)) {
                        Text("无效图标名", color = colors.error, fontSize = FoliaType.hint)
                    }
                    FoliaTextButton(
                        text = "移除",
                        onClick = {
                            val list = shared.lyricsIcons.toMutableList()
                            if (index in list.indices) {
                                list.removeAt(index)
                                onUpdateShared(ThemeSharedPatch(lyricsIcons = list))
                            }
                        },
                        color = colors.textSecondary,
                        container = colors.fill,
                        horizontalPadding = 8.dp,
                        verticalPadding = 4.dp,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FoliaTextField(
                    value = draftIcon,
                    onValueChange = { draftIcon = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "图标名，如 CloudRain",
                )
                FoliaTextButton(
                    text = "添加",
                    onClick = {
                        val icon = draftIcon.trim()
                        if (LucideIconCatalog.has(icon) &&
                            icon !in shared.lyricsIcons &&
                            shared.lyricsIcons.size < ThemeLimits.LYRICS_ICON_LIMIT
                        ) {
                            onUpdateShared(ThemeSharedPatch(lyricsIcons = shared.lyricsIcons + icon))
                            draftIcon = ""
                        }
                    },
                    enabled = LucideIconCatalog.has(draftIcon.trim()) &&
                        draftIcon.trim() !in shared.lyricsIcons &&
                        shared.lyricsIcons.size < ThemeLimits.LYRICS_ICON_LIMIT,
                    color = colors.primary,
                    container = colors.fill,
                    horizontalPadding = 10.dp,
                    verticalPadding = 6.dp,
                )
            }
            if (!iconValid) {
                Text(
                    text = "「${draftIcon.trim()}」不在支持的 Lucide 图标表内",
                    color = colors.error,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun WordColorRow(
    entry: WordColor,
    onChange: (WordColor) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val hex = HexColor.format((entry.color and 0xFFFFFF).toInt())
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var word by remember(entry.word) { mutableStateOf(entry.word) }
        FoliaTextField(
            value = word,
            onValueChange = { raw ->
                word = raw
                onChange(entry.copy(word = raw))
            },
            modifier = Modifier.weight(1.1f),
            placeholder = "词语",
        )
        HexInputField(
            value = hex,
            enabled = true,
            onValueChange = { normalized ->
                val rgb = HexColor.parse(normalized)
                if (rgb != null) onChange(entry.copy(color = 0xFF000000L or rgb.toLong()))
            },
            modifier = Modifier.weight(0.9f),
        )
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color(0xFF000000L or (entry.color and 0xFFFFFFL)))
                .border(1.dp, colors.line2, CircleShape),
        )
        FoliaTextButton(
            text = "移除",
            onClick = onRemove,
            color = colors.textSecondary,
            container = colors.fill,
            horizontalPadding = 8.dp,
            verticalPadding = 4.dp,
        )
    }
}

// -------------------------------------------------------------------------------------------
// AI 页签
// -------------------------------------------------------------------------------------------

@Composable
private fun AiTab(
    context: Context,
    generating: Boolean,
    generateLabel: String,
    onCopyPrompt: () -> Unit,
    onImportJson: () -> Unit,
    onExportJson: () -> Unit,
    onGenerate: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth().padding(top = FoliaSpacing.sm)) {
        FoliaSettingBlock(
            title = "AI 生成与导入",
            subtitle = "导入只替换草稿，不会直接保存；确认预览后再点顶部保存",
            first = true,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    FoliaTextButton(
                        text = if (generating) "生成中…" else generateLabel,
                        onClick = onGenerate,
                        enabled = !generating,
                        color = colors.onAccent,
                        container = colors.accent,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                    FoliaTextButton(
                        text = "复制提示词",
                        onClick = onCopyPrompt,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    FoliaTextButton(
                        text = "粘贴 JSON 导入草稿",
                        onClick = onImportJson,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                    FoliaTextButton(
                        text = "导出草稿 JSON",
                        onClick = onExportJson,
                        color = colors.primary,
                        container = colors.fill,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                }
            }
        }
        FoliaSettingRow(
            title = "说明",
            subtitle = "生成草稿使用「设置 → 连接 → AI 服务」里的连接与外观页的「主题生成来源」；未配置密钥或调用失败时会给出提示，不会伪造主题",
            sub = true,
            stacked = true,
        ) {}
    }
}

// -------------------------------------------------------------------------------------------
// 工具
// -------------------------------------------------------------------------------------------

private fun resolveInitialParkTarget(snap: ThemeSnapshot): ThemeEditTarget {
    if (snap.activeSource == ThemeSource.CUSTOM && snap.customTheme != null) return ThemeEditTarget.CUSTOM
    if (snap.activeSource == ThemeSource.AI) return ThemeEditTarget.AI
    return if (snap.aiTheme != null) ThemeEditTarget.AI else ThemeEditTarget.CUSTOM
}

private fun normalizeParkDual(
    dual: DualTheme,
    target: ThemeEditTarget,
    fallback: DualTheme?,
): DualTheme {
    val provider = if (target == ThemeEditTarget.CUSTOM) "Custom" else "AI"
    fun normalizeSpec(spec: ThemeSpec, fallbackSpec: ThemeSpec, sideName: String): ThemeSpec = spec.copy(
        name = spec.name.trim().ifEmpty { sideName },
        provider = spec.provider.trim().ifEmpty { provider },
        wordColors = spec.wordColors.map { it.copy(word = it.word.trim()) }.filter { it.word.isNotEmpty() },
    )
    val fallbackNormalized = fallback?.let { fb ->
        DualTheme(
            light = normalizeSpec(fb.light, fb.light, "Theme Park Light"),
            dark = normalizeSpec(fb.dark, fb.dark, "Theme Park Dark"),
        )
    }
    val withMeta = DualTheme(
        light = normalizeSpec(dual.light, fallback?.light ?: ThemeSanitizer.FALLBACK_LIGHT, "Theme Park Light"),
        dark = normalizeSpec(dual.dark, fallback?.dark ?: ThemeSanitizer.FALLBACK_DARK, "Theme Park Dark"),
    )
    return ThemeSanitizer.normalizeDraft(withMeta, fallbackNormalized)
}

private fun defaultDualTheme(provider: String, lightName: String, darkName: String): DualTheme {
    fun spec(
        name: String,
        bg: String,
        primary: String,
        accent: String,
        secondary: String,
    ) = ThemeSpec(
        name = name,
        description = "",
        backgroundColor = bg,
        primaryColor = primary,
        accentColor = accent,
        secondaryColor = secondary,
        fontStyle = FontStyle.SANS,
        animationIntensity = AnimationIntensity.NORMAL,
        wordColors = emptyList(),
        lyricsIcons = emptyList(),
        provider = provider,
    )
    return DualTheme(
        light = spec(lightName, "#F5F5F4", "#1C1917", "#EA580C", "#44403C"),
        dark = spec(darkName, "#09090B", "#F4F4F5", "#F4F4F5", "#71717A"),
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(android.content.ClipData.newPlainText("Folia Theme", text))
}

private fun readClipboard(context: Context): String? {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
