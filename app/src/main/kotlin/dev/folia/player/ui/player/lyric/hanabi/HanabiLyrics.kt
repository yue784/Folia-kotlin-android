package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import android.graphics.Typeface
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiProgram
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiRenderQuality
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import dev.folia.player.integration.RunLog
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 花火（hanabi）的 Compose 外壳：一个 GLES 3.0 视图铺满整幅，字幕由 [LyricStage] 另叠。
 *
 * 换歌、换主题、拖进度都只推给视图，不重建 GL 上下文。程序（段落 / 镜头 / 事件）在后台线程
 * 编译好再交给渲染器——渲染器按段落建场景、按镜头备字形，一帧只做一件贵的事，
 * 所以进播放页立刻就有夜空与烟花，不会先黑一屏。
 */
@Composable
fun HanabiLyrics(
    lyrics: ParsedLyrics?,
    songKey: String,
    next: NextSong?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    visuals: dev.folia.domain.model.MonetVisuals,
    title: String,
    artist: String,
    album: String,
    colors: FoliaColors,
    fontScale: Float,
    beatsMs: List<Long> = emptyList(),
    downbeatsMs: List<Long> = emptyList(),
    /** 智能动感 `hanabi.beatBursts` 效果强度 0..2，0 表示关闭。 */
    beatBurstsStrength: Float = 0f,
    /** 智能动感 `hanabi.beatPulse` 效果强度 0..2，0 表示关闭。 */
    beatPulseStrength: Float = 0f,
    /** 主题词色（0xRRGGBB / ARGB Long）：花火关键字染色。 */
    wordColors: List<dev.folia.domain.model.WordColor> = emptyList(),
    /** 主题 animationIntensity：影响 timeline 的摆动幅度（calm .6 / normal 1 / chaotic 1.4）。 */
    intensity: dev.folia.domain.model.AnimationIntensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
    /** 主题字重（上游 resolveThemeFontWeight(theme, 800)）。 */
    fontWeight: Int? = null,
    /** 主题 lyricsIcons：拼贴图标贴纸与片尾金冠图标使用的 lucide 图标名。 */
    lyricsIcons: List<String> = emptyList(),
    /** 画质档（上游 tuning.renderQuality）：烟花辉光分辨率/级数与环境粒子倍率。 */
    renderQuality: HanabiRenderQuality = HanabiRenderQuality.FULL,
    /** 样式调参（上游 `hanabi_tuning`）：缺省时用默认值。 */
    styleSettings: LyricStyleSettings? = null,
    modifier: Modifier = Modifier,
) {
    val fontFamily = visuals.lyricFontStyle.toFontFamily()
    val resolver = LocalFontFamilyResolver.current
    // 字重对齐上游 `text/lyricText.ts` 的 `resolveThemeFontWeight(theme, 800)`：
    // 花火的字形是「粗体 + 深描边 + 光晕」三层叠出来的，600 会让笔画明显偏细——
    // 发光面积小、描边占比高，整屏看起来就「薄、素、像普通贴字」。
    val resolvedWeight = fontWeight?.let { ((it.coerceIn(100, 900) + 5) / 10 * 10) } ?: 800
    // 画框装饰（上游 overlay.ts）与歌词同族，默认字重 700；片尾详情默认 600；主题指定了字重时跟主题。
    val overlayWeight = fontWeight?.let { ((it.coerceIn(100, 900) + 5) / 10 * 10) } ?: 700
    val detailWeight = fontWeight?.let { ((it.coerceIn(100, 900) + 5) / 10 * 10) } ?: 600
    val typeface = remember(fontFamily, resolvedWeight) {
        runCatching {
            resolver.resolve(fontFamily, FontWeight(resolvedWeight), FontStyle.Normal).value as? Typeface ?: Typeface.DEFAULT_BOLD
        }.getOrElse { Typeface.DEFAULT_BOLD }
    }
    val overlayTypeface = remember(fontFamily, overlayWeight) {
        runCatching {
            resolver.resolve(fontFamily, FontWeight(overlayWeight), FontStyle.Normal).value as? Typeface ?: Typeface.DEFAULT_BOLD
        }.getOrElse { Typeface.DEFAULT_BOLD }
    }
    // 调参：来自设置面板的 `hanabi_*` 键，画质档由调用方传入。
    val tuning = remember(styleSettings, renderQuality) {
        styleSettings?.toHanabiTuning(renderQuality) ?: HanabiTuning(renderQuality = renderQuality)
    }
    // 夜空不透明度 ≥ 0.5 时，上游把交给场景的主题背景替换成固定暗底 #0b0d24，
    // 于是字/描边/片尾的 paper/ink 分支按暗底取；否则浅色主题会走成相反的分支。
    val theme = remember(colors, tuning.sky, tuning.textOnly, wordColors, intensity) {
        themeColorsOf(colors, tuning.sky >= 0.5 && !tuning.textOnly, wordColors).copy(
            motion = when (intensity) {
                dev.folia.domain.model.AnimationIntensity.CALM -> 0.6
                dev.folia.domain.model.AnimationIntensity.NORMAL -> 1.0
                dev.folia.domain.model.AnimationIntensity.CHAOTIC -> 1.4
            },
        )
    }

    var view by remember { mutableStateOf<HanabiView?>(null) }
    var prepared by remember { mutableStateOf<HanabiPrepared?>(null) }

    // 编译只需要歌、配色、字体这些「内容」参数——排版与画布尺寸由渲染器在 GL 线程按
    // onSurfaceChanged 的真值来做。这里不再掺一份 Compose 侧的 dp→px 尺寸，
    // 也就没有「两份尺寸对不上导致整幅不画」的可能，进播放页更是第一帧就开始编译。
    LaunchedEffect(lyrics, songKey, title, artist, album, typeface, overlayTypeface, theme, tuning, fontScale, beatsMs, downbeatsMs, beatBurstsStrength, beatPulseStrength, lyricsIcons) {
        val source = lyrics ?: EMPTY_LYRICS
        // 先把旧程序撤掉，避免用上一首的段落硬画一帧。
        prepared = null
        view?.prepared = null
        val seed = seedOf(songKey, title, artist)
        val built = withContext(Dispatchers.Default) {
            try {
                val program = HanabiProgramCache.get(seed, source)
                HanabiPrepared(
                    program = program,
                    theme = theme,
                    tuning = tuning,
                    title = title.trim(),
                    artist = artist.trim(),
                    album = album.trim(),
                    fontScale = fontScale.toDouble(),
                    typeface = typeface,
                    overlayTypeface = overlayTypeface,
                    detailWeight = detailWeight,
                    beatsMs = beatsMs,
                    downbeatsMs = downbeatsMs,
                    beatBurstsStrength = beatBurstsStrength.toDouble().coerceIn(0.0, 2.0),
                    beatPulseStrength = beatPulseStrength.toDouble().coerceIn(0.0, 2.0),
                    icons = HanabiLucide.resolveNames(lyricsIcons),
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 编译失败会让整幅只剩夜空；留一条日志，否则这种问题只能靠猜。
                Log.e("HanabiLyrics", "程序编译失败：$title / ${source.lines.size} 行", t)
                RunLog.e("Hanabi", "程序编译失败：${source.lines.size} 行", t)
                null
            }
        }
        prepared = built
        view?.prepared = built
        if (built != null) {
            RunLog.i("Hanabi", "程序就绪：${built.program.paragraphs.size} 段，${source.lines.size} 行")
        }
    }

    // 下一首：只填程序缓存，不参与当前画面。切歌时 get 直接命中，省掉编译的那一下。
    LaunchedEffect(next?.songKey) {
        val n = next ?: return@LaunchedEffect
        withContext(Dispatchers.Default) {
            try {
                HanabiProgramCache.get(seedOf(n.songKey, n.title, n.artist), n.lyrics)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.w("HanabiLyrics", "下一首预编译失败", t)
            }
        }
    }

    view?.let { GlRenderLifecycle(it) }

    AndroidView(
        factory = { ctx ->
            HanabiView(ctx).also {
                view = it
                it.audioClock = audioClock
                prepared?.let { p -> it.prepared = p }
            }
        },
        update = { v ->
            v.audioClock = audioClock
            v.update(positionMs, playing)
            prepared?.let { v.prepared = it }
        },
        onRelease = { it.release() },
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * 一个程序的缓存键：曲目 id（没有时用标题 + 歌手）+ 歌词指纹。
 *
 * 歌词指纹必须进 key，否则「歌词还没加载出来的纯间奏程序」会挡住「歌词到齐后的完整程序」。
 */
private fun seedOf(songKey: String, title: String, artist: String): String =
    if (songKey.isNotEmpty()) songKey else "${title.trim()}\u0000${artist.trim()}"

/** 没有歌词（加载中 / 纯音乐 / 加载失败）时也编译：整首都是间奏镜头，夜空照常放烟花。 */
private val EMPTY_LYRICS = ParsedLyrics(emptyList(), isWordByWord = false)

/**
 * 编译好的程序（段落 / 镜头 / 事件）按歌曲缓存：切歌回来、拖进度都不必重算。
 * 只存 [HanabiProgram]——它不含任何 GL 资源，可以跨线程传。
 */
private object HanabiProgramCache {

    private const val CAPACITY = 4
    private val entries = object : LinkedHashMap<String, HanabiProgram>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HanabiProgram>?): Boolean =
            size > CAPACITY
    }

    fun get(seed: String, lyrics: ParsedLyrics): HanabiProgram {
        val key = "$seed|${lyrics.hashCode()}"
        synchronized(entries) { entries[key]?.let { return it } }
        // 编译放在锁外：几毫秒的纯计算，别让并发的预编译互相等。
        val program = HanabiProgramCompiler.compile(
            lines = lyrics.lines.toHanabiLines(),
            seed = seed,
        )
        synchronized(entries) { entries[key] = program }
        return program
    }
}

/** 主题 → 花火的四种颜色（纯数据，与 Compose 解耦）。 */
private fun themeColorsOf(
    colors: FoliaColors,
    nightStage: Boolean,
    wordColors: List<dev.folia.domain.model.WordColor>,
): HanabiColor.ThemeColors = HanabiColor.ThemeColors(
    primary = colors.primary.toArgb() and 0xFFFFFF,
    accent = colors.accent.toArgb() and 0xFFFFFF,
    secondary = colors.secondary.toArgb() and 0xFFFFFF,
    // 0x0B0D24 = 上游 createHanabiPixiRuntime.ts 的 NIGHT_BACKGROUND。
    background = (if (nightStage) 0x0B0D24 else colors.background.toArgb()) and 0xFFFFFF,
    wordColors = wordColors.map { it.word to (it.color.toInt() and 0xFFFFFF) },
)

