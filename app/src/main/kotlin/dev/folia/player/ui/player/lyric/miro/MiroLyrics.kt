package dev.folia.player.ui.player.lyric.miro

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.miro.MiroTiming
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.FontStyle as FoliaFontStyle
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyric.nebbia.NebbiaPreload
import dev.folia.player.ui.player.lyric.nebbia.paletteOf
import dev.folia.player.ui.player.monet.toMonetFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.pow
import kotlin.math.sin

/**
 * 米偌（上游 `components/visualizer/miro/VisualizerMiro.tsx`）的 Compose 外壳。
 *
 * 整屏自绘：纸面在 [MiroPaperView]（30fps 节流）、题注/手写歌词/行内字幕在 [MiroCanvasView]（逐帧），
 * 雪夜街景与飘雪在各自 GL / 2D 视图；不叠播放页共享底部字幕（上游米偌也不用 `VisualizerSubtitleOverlay`）。
 *
 * 与上游的对齐与差异：
 *  - `desktop = !isPreviewMode && transparentBackground`（播放页透明背景时不再画米偌纸面，
 *    雪夜也让位，直接透出桌面）；
 *  - `snowNight = tuning.snowNight && !desktop`；`transparent = tuning.transparent || desktop || snowNight`；
 *  - 字号沿用全局「字号」滑杆 `visuals.fontScale`（上游 `lyricsFontScale` 默认 1）；
 *  - 音频功率取 `RealtimeFrame.bass/mid` 按上游 `process(..., 3)` 的三次方口径换算到 0..1；
 *    无实时帧或完全静音时用上游的呼吸值 `(sin(now / 2000) + 1) * 20 / 255`；
 *  - 主题字体用主题 `fontStyle` 解析出的 Typeface（上游无自定义字体时回退 SimSun / KaiTi，
 *    本端无这两款字体，SERIF 落到内置四季春加糖衬线）；题注/字幕斜体用系统 `serif` 斜体。
 */
@Composable
internal fun MiroLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    playing: Boolean,
    visuals: MonetVisuals,
    styleSettings: LyricStyleSettings,
    colors: FoliaColors,
    wordColors: List<WordColor>,
    title: String,
    artist: String,
    fontWeight: Int?,
    fontStyle: FoliaFontStyle,
    subtitleSettings: SubtitleSettings,
    transparentBackground: Boolean,
    isPreviewMode: Boolean,
    staticMode: Boolean,
    realtime: State<RealtimeFrame>? = null,
    quality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tuning = remember(styleSettings) { styleSettings.toMiroTuning() }
    val originalLines = remember(lyrics) { lyrics?.lines ?: emptyList() }
    val lines = remember(originalLines, tuning.swapTranslation) {
        MiroTiming.swapLines(originalLines, tuning.swapTranslation)
    }
    val desktop = !isPreviewMode && transparentBackground
    val snowNight = tuning.snowNight && !desktop
    val transparent = tuning.transparent || desktop || snowNight
    val light = !colors.isDark
    val palette = remember(colors, light, tuning.themeColorMix) {
        miroPalette(colors, light, tuning.themeColorMix)
    }
    val snowPalette = remember(colors, wordColors) { paletteOf(colors, wordColors) }

    val resolver = LocalFontFamilyResolver.current
    val weight = remember(fontWeight) { normalizeThemeWeight(fontWeight) }
    // 上游 paperTheme：主题无自定义 fontFamily 时补 SimSun（雪夜 KaiTi）。
    // 本端无这两款字体，SANS 回退到内置「四季春加糖 CJK SC」衬线（SERIF），
    // 比系统无衬线体更贴近上游宋体/楷体的纸面手写观感。
    val lyricsStyle = if (fontStyle == FoliaFontStyle.SANS) FoliaFontStyle.SERIF else fontStyle
    val lyricsTypeface = remember(lyricsStyle, weight) {
        runCatching {
            resolver.resolve(lyricsStyle.toMonetFontFamily(), FontWeight(weight), FontStyle.Normal).value as? Typeface
        }.getOrNull() ?: Typeface.SERIF
    }
    val serifItalic = remember {
        runCatching { Typeface.create("serif", Typeface.ITALIC) }.getOrNull() ?: Typeface.SERIF
    }
    val sansMedium = remember {
        runCatching { Typeface.create("sans-serif-medium", Typeface.NORMAL) }.getOrNull() ?: Typeface.SANS_SERIF
    }
    val sans = remember { Typeface.SANS_SERIF }

    val renderScale = quality.scaleFactor.toFloat()
    val spec = remember(
        lines, palette, snowNight, transparent, tuning.keywordColors, visuals.fontScale,
        subtitleSettings, title, artist, lyricsTypeface, serifItalic, sansMedium, sans,
        staticMode, wordColors, renderScale,
    ) {
        MiroSpec(
            lines = lines,
            palette = palette,
            light = light,
            snowNight = snowNight,
            transparent = transparent,
            keywordColors = tuning.keywordColors,
            lyricsFontScale = visuals.fontScale,
            subtitleFontScale = subtitleSettings.fontScale,
            subtitleMode = subtitleSettings.contentMode,
            subtitleVisible = subtitleSettings.visible,
            title = title,
            artist = artist,
            lyricsTypeface = lyricsTypeface,
            subtitleTypeface = serifItalic,
            sansMediumTypeface = sansMedium,
            sansTypeface = sans,
            frozen = staticMode,
            staticMode = staticMode,
            wordColors = if (wordColors.isEmpty()) null else wordColors,
            renderScale = renderScale,
        )
    }

    val paperView = remember { MiroPaperView(context) }
    val canvasView = remember { MiroCanvasView(context) }
    var snowStreet by remember { mutableStateOf<MiroSnowNightView?>(null) }
    var snowFlakes by remember { mutableStateOf<MiroSnowFlakesView?>(null) }

    LaunchedEffect(Unit) { NebbiaPreload.warm(context) }

    // 逐帧时钟与实时音频帧只在快照流里读，Compose 组合本身不订阅它们，避免每帧整树重组。
    // 三张视图直接由这里驱动；暂停时只有 seek（快照变化）才触发一次重绘。
    LaunchedEffect(clock, realtime, isPreviewMode) {
        snapshotFlow {
            val ms = clock.value
            val frame = realtime?.value
            Pair(ms, frame)
        }.collect { (ms, frame) ->
            val power = powerRatioOf(frame, isPreviewMode)
            paperView.setTime(ms, power)
            canvasView.setTime(ms, power)
            snowStreet?.setTime(ms)
            snowFlakes?.setTime(ms)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (snowNight) {
            // 上游 MiroSnowNight 的叠层：底 #172236 → 街景（opacity-70）→ 竖直渐变 → 飘雪。
            Box(Modifier.fillMaxSize().background(Color(0xFF172236)))
            AndroidView(
                factory = { ctx ->
                    MiroSnowNightView(ctx).also {
                        it.alpha = 0.7f
                        snowStreet = it
                    }
                },
                update = { view ->
                    view.updatePalette(snowPalette)
                    view.updateFrozen(staticMode)
                    view.setPlaying(playing)
                },
                onRelease = { snowStreet = null },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x40FFF1D8),
                            0.5f to Color(0x33172236),
                            1f to Color(0x80101A30),
                        ),
                    ),
            )
            AndroidView(
                factory = { ctx ->
                    MiroSnowFlakesView(ctx).also { snowFlakes = it }
                },
                update = { view -> view.frozen = staticMode },
                onRelease = { snowFlakes = null },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!transparent) {
            AndroidView(
                factory = { paperView },
                update = { view ->
                    view.updateSpec(palette, staticMode)
                    view.renderScale = renderScale
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        AndroidView(
            factory = { canvasView },
            update = { view -> view.updateSpec(spec) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 上游 `resolveThemeFontWeight`：夹 100..900 后按 10 取整，缺省 400。 */
private fun normalizeThemeWeight(fontWeight: Int?): Int {
    val value = fontWeight ?: return 400
    val clamped = value.coerceIn(100, 900)
    return ((clamped + 5) / 10) * 10
}

/**
 * 上游 `audioPower` 口径换算成 0..1 的纸面振幅比例：
 *  - 预览（`useThemeParkPreviewClock` / `useClockTap`）直接给 `audioPower = wave(0.2, 0.0024, 0.16, 0.18)`，
 *    对应本端主题乐园合成帧的 `rms`，`audioPowerMax = 1`；
 *  - 播放桥（`usePlaybackVisualizerBridge`）先 `bass^1.8`、`lowMid^2`，再 `((bass + lowMid) / 2)^3`；
 *    本端 [RealtimeFrame] 有 `bass` / `mid`（0..1），以 `mid` 近似上游 `lowMid`；
 *  - 无实时帧或全零时用上游呼吸值 `(sin(now / 2000) + 1) * 20 / 255`。
 */
private fun powerRatioOf(frame: RealtimeFrame?, preview: Boolean): Float {
    val silent = frame == null || (
        frame.rms <= 0f && frame.bass <= 0f && frame.mid <= 0f && frame.treble <= 0f &&
            frame.bands.all { it <= 0f }
        )
    if (silent) {
        val breath = (sin(System.currentTimeMillis() / 2000.0) + 1.0) * 20.0
        return (breath / 255.0).toFloat()
    }
    if (preview) return frame.rms.coerceIn(0f, 1f)
    val bass = frame.bass.coerceIn(0f, 1f).toDouble().pow(1.8)
    val lowMid = frame.mid.coerceIn(0f, 1f).toDouble().pow(2.0)
    return ((bass + lowMid) / 2.0).pow(3.0).toFloat()
}
