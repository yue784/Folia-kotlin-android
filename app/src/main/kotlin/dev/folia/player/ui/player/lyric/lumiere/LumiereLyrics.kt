package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import android.util.Log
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.LyricWordSegmentation
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import dev.folia.domain.lyrics.lumiere.LumiereParams
import dev.folia.domain.lyrics.lumiere.LumiereProgram
import dev.folia.domain.lyrics.lumiere.LumiereSceneTuning
import dev.folia.domain.lyrics.lumiere.compileLumiereProgram
import dev.folia.domain.lyrics.lumiere.resolveLumiereDarkField
import dev.folia.domain.lyrics.lumiere.resolveLumierePalette
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.WordColor
import dev.folia.domain.model.RealtimeFrame
import dev.folia.player.integration.RunLog
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 绘光（lumiere）的 Compose 外壳：一个 GLES 3.0 视图铺满整幅，字幕由 [LyricStage] 另叠。
 *
 * 与花火同一种分工——Compose 只负责「歌 + 主题 + 播放进度 + 实时音频」，
 * 每帧的时间在渲染线程里外推；整曲的段落 / 镜头 / 光位在后台线程编译好再交给渲染器。
 * 排版与字号不上 Compose：转屏由 GL 线程按表面真实像素重排，
 * 所以 [LumierePrepared] 与画布尺寸无关，转屏不会先黑一屏。
 */
@Composable
fun LumiereLyrics(
    lyrics: ParsedLyrics?,
    songKey: String,
    /** 下一首：只预编译程序，切歌时缓存直接命中。 */
    next: NextSong? = null,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    colors: FoliaColors,
    intensity: AnimationIntensity,
    settings: LyricStyleSettings,
    /** 主题词色：命中的关键字点亮时带词色（字 / 光晕 / 闪点 / 十字爆闪），与其它样式共用词色表。 */
    wordColors: List<WordColor> = emptyList(),
    /** 关键词着色开关（全局 + 样式）；关闭时词色不影响文字，仍走 lit / unlit 主题色。 */
    keywordColoring: Boolean = true,
    /** 主题 lyricsIcons：绘光把图标画成线稿散落在文字区外。 */
    lyricsIcons: List<String> = emptyList(),
    /** 全局歌词渲染画质（分辨率倍数 + 抗锯齿）；样式覆盖叠在它上面。 */
    globalRenderQuality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
    /** 歌曲总时长（毫秒）：尾奏与纯音乐的间奏镜头按它铺满，0 表示未知。 */
    durationMs: Long = 0L,
    /** 实时频谱：用 `snapshotFlow` 在组合之外读，避免每帧重组整棵歌词层。 */
    realtime: State<RealtimeFrame>? = null,
    modifier: Modifier = Modifier,
) {
    val renderQuality = remember(settings, globalRenderQuality) {
        LyricRenderQuality.resolve(globalRenderQuality, settings.lumiereRenderScale, settings.lumiereRenderAntialias)
    }
    val seamless = remember(settings) { settings.lumiereSeamlessTransitions }
    val tuning = remember(settings, renderQuality) { settings.toLumiereTuning(renderQuality) }
    val accent = remember(colors) { hexOf(colors.accent) }
    val primary = remember(colors) { hexOf(colors.primary) }
    val secondary = remember(colors) { hexOf(colors.secondary) }
    val background = remember(colors) { hexOf(colors.background) }

    val palette = remember(accent, primary, secondary, tuning) {
        resolveLumierePalette(accent, primary, secondary, tuning.themeColorMix)
    }
    val effectiveWordColors = remember(wordColors, keywordColoring, tuning.keywordColors) {
        if (keywordColoring && tuning.keywordColors) wordColors else emptyList()
    }
    val dark = remember(background, tuning) { resolveLumiereDarkField(background, tuning.darkField) }
    val motion = remember(intensity) { animationIntensityKey(intensity) }

    var view by remember { mutableStateOf<LumiereView?>(null) }
    var prepared by remember { mutableStateOf<LumierePrepared?>(null) }

    LaunchedEffect(lyrics, songKey, palette, dark, tuning, motion, durationMs, effectiveWordColors, lyricsIcons, renderQuality, seamless) {
        val source = lyrics ?: EMPTY_LYRICS
        // 先把旧程序撤掉，避免用上一首的段落硬画一帧。
        prepared = null
        view?.prepared = null
        val seed = songKey.ifEmpty { "lumiere" }
        val seconds = if (durationMs > 0) durationMs / 1000.0 else null
        val built = withContext(Dispatchers.Default) {
            try {
                val program = LumiereProgramCache.get(seed, source, seconds, seamless)
                LumierePrepared(
                    program = program,
                    palette = palette,
                    tuning = tuning,
                    darkField = dark.color,
                    darkFieldAlpha = dark.alpha,
                    seed = seed,
                    animationIntensity = motion,
                    wordColors = effectiveWordColors,
                    themeIcons = lyricsIcons,
                    sections = program.paragraphs.firstOrNull()?.sections,
                    renderQuality = renderQuality,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 编译失败会让整幅只剩暗场；留一条日志，否则这种问题只能靠猜。
                Log.e("LumiereLyrics", "程序编译失败：${source.lines.size} 行", t)
                RunLog.e("Lumiere", "程序编译失败：${source.lines.size} 行", t)
                null
            }
        }
        prepared = built
        view?.prepared = built
        if (built != null) {
            RunLog.i("Lumiere", "程序就绪：${built.program.paragraphs.size} 段，${source.lines.size} 行")
        }
    }

    // 下一首：只填程序缓存，不参与当前画面。切歌时 get 直接命中，省掉编译。
    LaunchedEffect(next?.songKey, next?.lyrics, seamless) {
        val n = next ?: return@LaunchedEffect
        withContext(Dispatchers.Default) {
            runCatching {
                LumiereProgramCache.get(
                    seed = n.songKey.ifEmpty { "lumiere" },
                    lyrics = n.lyrics,
                    duration = if (n.durationMs > 0) n.durationMs / 1000.0 else null,
                    seamless = seamless,
                )
            }
        }
    }

    // 频谱：在组合之外读状态，只写进 GL 视图的 volatile 字段。
    LaunchedEffect(view, realtime) {
        val source = realtime ?: return@LaunchedEffect
        snapshotFlow { source.value }.collect { frame ->
            view?.setAudio(frame.bass, frame.treble, frame.rms)
        }
    }

    view?.let { GlRenderLifecycle(it) }

    AndroidView(
        factory = { ctx ->
            LumiereView(ctx).also {
                view = it
                it.audioClock = audioClock
                prepared?.let { p -> it.prepared = p }
            }
        },
        update = { v ->
            v.audioClock = audioClock
            v.update(positionMs, playing, prepared)
        },
        onRelease = { it.release() },
        modifier = modifier.fillMaxSize(),
    )
}

/** 没有歌词（加载中 / 纯音乐 / 加载失败）时也编译：整首都是间奏光位，光场照常亮。 */
private val EMPTY_LYRICS = ParsedLyrics(emptyList(), isWordByWord = false)

/** 主题动画强度 → 上游的字符串（`calm` / `normal` / `chaotic`），运镜幅度按它缩放。 */
private fun animationIntensityKey(intensity: AnimationIntensity): String = when (intensity) {
    AnimationIntensity.CALM -> "calm"
    AnimationIntensity.CHAOTIC -> "chaotic"
    AnimationIntensity.NORMAL -> "normal"
}

/** 设置面板的 13 个键 → 绘光场景的调参（画质档折进倍频上限与浮尘数量）。 */
private fun LyricStyleSettings.toLumiereTuning(quality: LyricRenderQuality = LyricRenderQuality.DEFAULT): LumiereSceneTuning {
    val maxFogOctaves = when (lumiereRenderQuality) {
        "balanced" -> 4.0
        "low" -> 3.0
        else -> 6.0
    }
    val moteScale = if (lumiereRenderQuality == "low") 0.6 else 1.0
    return LumiereSceneTuning(
    lightIntensity = lumiereLightIntensity.toDouble(),
    audioResponse = lumiereAudioResponse.toDouble(),
    fogDensity = lumiereFogDensity.toDouble(),
    darkField = lumiereDarkField.toDouble(),
    bloom = lumiereBloom.toDouble(),
    textBloom = lumiereTextBloom.toDouble(),
    unlitOpacity = lumiereUnlitOpacity.toDouble(),
    decay = lumiereDecay.toDouble(),
    echo = lumiereEcho.toDouble(),
    lineArt = lumiereLineArt,
    frontBokeh = lumiereFrontBokeh,
    overlayFrame = lumiereOverlayFrame,
    textOnly = lumiereTextOnly,
    themeColorMix = lumiereThemeColorMix.toDouble(),
    fogOctaves = minOf(lumiereFogOctaves.toDouble(), maxFogOctaves),
    moteAmount = lumiereMoteAmount.toDouble() * moteScale,
    windowNeighbors = lumiereWindowNeighbors,
    trails = lumiereTrails,
    hideTrails = lumiereHideTrails,
    keywordColors = lumiereKeywordColors,
    themeIcons = lumiereThemeIcons,
)
}

/** Compose 颜色 → `#AARRGGBB`（`rgbOf` 认这个格式，取其中的 RGB）。 */
private fun hexOf(color: Color): String = String.format("#%08X", color.toArgb())

/**
 * 编译好的程序按歌曲缓存：切歌回来、拖进度都不必重算。
 * 只存 [LumiereProgram]——它不含任何 GL 资源，可以跨线程传。
 */
private object LumiereProgramCache {

    private const val CAPACITY = 4
    private val entries = object : LinkedHashMap<String, LumiereProgram>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LumiereProgram>?): Boolean =
            size > CAPACITY
    }

    fun get(seed: String, lyrics: ParsedLyrics, duration: Double?, seamless: Boolean = false): LumiereProgram {
        // 分词指纹单独进 key：窗口几何/词形按公共分词切词，重分词后必须重编译。
        val segmentationKey = lyrics.lines.joinToString("|") { LyricWordSegmentation.wordSegmentationKey(it) }
        val key = "$seed|${duration ?: 0.0}|$segmentationKey|${lyrics.hashCode()}|$seamless"
        synchronized(entries) { entries[key]?.let { return it } }
        // 编译放在锁外：几毫秒的纯计算，别让并发的预编译互相等。
        val program = compileLumiereProgram(
            lines = lyrics.lines.toHanabiLines(),
            seed = seed,
            params = LumiereParams(),
            duration = duration,
            seamless = seamless,
        )
        synchronized(entries) { entries[key] = program }
        return program
    }
}
