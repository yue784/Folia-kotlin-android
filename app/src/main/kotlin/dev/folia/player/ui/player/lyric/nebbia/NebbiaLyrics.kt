package dev.folia.player.ui.player.lyric.nebbia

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 雾笺（nebbia）的 Compose 外壳：一个 GLES 3.0 视图铺满整幅，字幕由 [LyricStage] 另叠。
 *
 * 换歌、换主题、拖进度都只推给视图，不重建 GL 上下文；排版在后台预烘焙，
 * 视图先拿到什么就画什么——没有场景时画车窗，有场景时写歌词，不会停在黑屏。
 * 传入 [next] 时还会顺手把下一首也烤好，切歌瞬间直接用。
 */
@Composable
fun NebbiaLyrics(
    lyrics: ParsedLyrics?,
    songKey: String,
    next: NextSong?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    visuals: dev.folia.domain.model.MonetVisuals,
    settings: LyricStyleSettings = LyricStyleSettings.DEFAULT,
    title: String,
    artist: String,
    colors: FoliaColors,
    wordColors: List<WordColor>,
    fontScale: Float,
    widthDp: Float,
    heightDp: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fontFamily = visuals.lyricFontStyle.toFontFamily()
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(fontFamily) {
        runCatching {
            resolver.resolve(fontFamily, FontWeight(600), FontStyle.Normal).value as? Typeface ?: Typeface.DEFAULT_BOLD
        }.getOrElse { Typeface.DEFAULT_BOLD }
    }
    // 上游 `nebbiaRenderTuning`：直接手写时固定「手指书写 + 起雾」。
    val params = remember(settings) { settings.toNebbiaSceneParams() }
    // 上游 `nebbiaDayMode`：浅色主题下雨夜街景画白天阴天、风雪街道画白天雪景；水族箱与共用背景不换。
    val dayMode = if (!colors.isDark) when (params.behind) {
        "snowNight" -> "snow"
        "night" -> "rain"
        else -> "none"
    } else "none"
    val palette = remember(colors, wordColors, dayMode) { paletteOf(colors, wordColors, dayMode) }

    // 缓存键要区分「还没有歌词」和「歌词已到」：同一首歌的空场景与完整场景不能互相命中，
    // 否则歌词加载完成时会被空缓存挡住，画面永远停在片尾。
    val lyricsHash = remember(lyrics) { lyrics?.hashCode() ?: 0 }
    val songToken = remember(songKey, lyricsHash, title, artist) {
        sceneTokenOf(songKey, lyricsHash, title, artist)
    }

    var view by remember { mutableStateOf<NebbiaView?>(null) }
    var prepared by remember { mutableStateOf<NebbiaPrepared?>(null) }

    // 排版尺寸的唯一真值是 GL 表面：Compose 的约束与 SurfaceView 的实际像素之间
    // 可能差一点（inset、rounding、分屏）。用不同来源的尺寸去匹配场景，
    // 一旦对不上就会把整首排版静默丢掉，表现为「只有车窗」。
    var surface by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val buildWidth = surface?.first ?: widthDp.toDouble()
    val buildHeight = surface?.second ?: heightDp.toDouble()

    // 笔顺只有 2 MB，映射一次进程内复用；和下面的预烘焙都在后台线程，不碰首帧。
    LaunchedEffect(Unit) { NebbiaPreload.warm(context) }

    // 组合阶段就开始排版：此时 GL 表面多半还没建好，等它就绪时场景已经算完了。
    LaunchedEffect(lyrics, songToken, typeface, fontScale, buildWidth, buildHeight, params) {
        if (buildWidth <= 1 || buildHeight <= 1) {
            prepared = null
            view?.submit(null)
            return@LaunchedEffect
        }
        // 没有歌词（加载中 / 纯音乐 / 加载失败）也要构建：片尾的曲名与歌手不依赖歌词，
        // 至少让玻璃上写出这首歌叫什么，而不是一扇空窗。
        val source = lyrics ?: EMPTY_LYRICS
        val key = NebbiaSceneCache.keyOf(songToken, buildWidth, buildHeight, fontScale.toDouble(), typeface, params)
        NebbiaSceneCache.peek(key, buildWidth, buildHeight)?.let {
            prepared = it
            view?.submit(it)
            return@LaunchedEffect
        }
        // 尺寸/歌变了：先把旧场景撤掉，避免用旧坐标硬画一帧。
        prepared = null
        view?.submit(null)
        val built = withContext(Dispatchers.Default) {
            try {
                NebbiaSceneCache.build(
                    context = context,
                    typeface = typeface,
                    lyrics = source,
                    title = title,
                    artist = artist,
                    widthDp = buildWidth,
                    heightDp = buildHeight,
                    fontScale = fontScale.toDouble(),
                    songToken = songToken,
                    params = params,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 排版失败不该让播放页崩，但也不能静默——「只有车窗没有字」只能靠这条日志定位。
                Log.e("NebbiaLyrics", "预烘焙失败：$title / ${source.lines.size} 行", t)
                null
            }
        }
        prepared = built
        view?.submit(built)
    }

    // 下一首：只填缓存，不参与当前画面。切歌时 peek 直接命中。
    LaunchedEffect(next?.songKey, typeface, fontScale, buildWidth, buildHeight, params) {
        val n = next ?: return@LaunchedEffect
        if (buildWidth <= 1 || buildHeight <= 1) return@LaunchedEffect
        // 与主歌同一套算法，否则预取烤好的场景在切歌时命中不了。
        val token = sceneTokenOf(n.songKey, n.lyrics.hashCode(), n.title, n.artist)
        if (NebbiaSceneCache.peek(NebbiaSceneCache.keyOf(token, buildWidth, buildHeight, fontScale.toDouble(), typeface, params), buildWidth, buildHeight) != null) {
            return@LaunchedEffect
        }
        withContext(Dispatchers.Default) {
            try {
                NebbiaSceneCache.build(
                    context = context,
                    typeface = typeface,
                    lyrics = n.lyrics,
                    title = n.title,
                    artist = n.artist,
                    widthDp = buildWidth,
                    heightDp = buildHeight,
                    fontScale = fontScale.toDouble(),
                    songToken = token,
                    params = params,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 下一首烤失败不影响当前画面，切过去时还会再试。
                Log.w("NebbiaLyrics", "下一首预烘焙失败", t)
            }
        }
    }

    view?.let { GlRenderLifecycle(it) }

    AndroidView(
        factory = { ctx ->
            NebbiaView(ctx).also {
                view = it
                it.onSurfaceSize = { w, h ->
                    // 回调来自 GL 线程；尺寸要进 Compose 状态，必须回到主线程。
                    it.post {
                        val current = surface
                        if (current == null || abs(current.first - w) > 0.5 || abs(current.second - h) > 0.5) {
                            surface = w to h
                        }
                    }
                }
                it.audioClock = audioClock
                it.params = params
                it.daylight = !colors.isDark
                prepared?.let(it::submit)
            }
        },
        update = { v ->
            v.audioClock = audioClock
            v.params = params
            v.daylight = !colors.isDark
            v.update(positionMs, playing, palette)
            prepared?.let(v::submit)
        },
        // 样式切走/离开播放页时立刻释放：停掉渲染线程，不等视图 detach 才回收。
        onRelease = { it.release() },
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * 一首歌的缓存键：曲目 id + 歌词指纹（无歌词时为 0）+ 标题、歌手。
 *
 * 歌词指纹必须进 key，否则「空歌词的片尾场景」会挡住「歌词到齐后的完整场景」。
 */
private fun sceneTokenOf(songKey: String, lyricsHash: Int, title: String, artist: String): Int {
    var t = if (songKey.isNotEmpty()) songKey.hashCode() else title.hashCode() * 31 + artist.hashCode()
    t = t * 31 + lyricsHash
    t = t * 31 + title.hashCode()
    t = t * 31 + artist.hashCode()
    return t
}

/** 没有歌词时用它走同一条排版链路：结果是只有曲名与歌手的片尾。 */
private val EMPTY_LYRICS = ParsedLyrics(emptyList(), isWordByWord = false)

/** 设置快照 → 雾笺场景参数（上游 `nebbiaRenderTuning` 覆盖后交给场景与渲染器）。 */
private fun LyricStyleSettings.toNebbiaSceneParams(): NebbiaSceneParams {
    val direct = nebbiaDirectWrite
    return NebbiaSceneParams(
        appear = if (direct) listOf("write") else nebbiaAppear,
        fade = if (direct) listOf("fog") else nebbiaFade,
        layouts = nebbiaLayouts,
        credits = nebbiaCredits,
        jitter = nebbiaJitter.toDouble(),
        warp = nebbiaWarp.toDouble(),
        mist = nebbiaMist.toDouble(),
        hold = nebbiaHold.toDouble(),
        refog = nebbiaRefog.toDouble(),
        strokeWidth = nebbiaStrokeWidth.toDouble(),
        writeSpeed = nebbiaWriteSpeed.toDouble(),
        busSpeed = nebbiaBusSpeed.toDouble(),
        neon = nebbiaNeon.toDouble(),
        spot = nebbiaSpot.toDouble(),
        spotX = nebbiaSpotX.toDouble(),
        rainHit = nebbiaRainHit.toDouble(),
        rainBig = nebbiaRainBig.toDouble(),
        bump = nebbiaBump.toDouble(),
        scenery = nebbiaScenery,
        behind = nebbiaBehind,
        glass = nebbiaGlass,
        rain = nebbiaRain,
    )
}

/** 主题 → 夜景配色（逐行对齐上游 `nebbiaPalette.ts`）。 */
internal fun paletteOf(colors: FoliaColors, wordColors: List<WordColor>, dayMode: String = "none"): NebbiaPalette {
    val accent = rgb(colors.accent)
    val bg = rgb(colors.background)
    val vivid = buildList {
        add(rgb(colors.secondary))
        add(rgb(colors.primary))
        for (w in wordColors) add(rgb(Color(w.color)))
    }.filter {
        val hsl = toHsl(it)
        hsl[1] > 0.3 && hsl[2] > 0.25 && hsl[2] < 0.9
    }
    val ah = toHsl(accent)
    val lb = vivid.getOrNull(0) ?: fromHsl(doubleArrayOf((ah[0] + 0.55) % 1.0, ah[1], ah[2]))
    val lc = vivid.getOrNull(1) ?: fromHsl(doubleArrayOf((ah[0] + 0.9) % 1.0, ah[1], ah[2]))
    val mixed = doubleArrayOf(bg[0] * 0.7 + accent[0] * 0.3, bg[1] * 0.7 + accent[1] * 0.3, bg[2] * 0.7 + accent[2] * 0.3)
    // 上游 `RAIN_DAY_SKY`：细雨都市白天的阴天冷灰，刻意不跟主题色走；风雪街道白天用亮天光。
    val sky0 = if (dayMode == "rain") floatArrayOf(0.30f, 0.33f, 0.37f) else asSky(bg, if (dayMode == "snow") 0.62 else 0.05)
    val sky1 = if (dayMode == "rain") floatArrayOf(0.54f, 0.56f, 0.59f) else asSky(mixed, if (dayMode == "snow") 0.80 else 0.14)
    return NebbiaPalette(
        sky0 = sky0,
        sky1 = sky1,
        la = asLight(accent),
        lb = asLight(lb),
        lc = asLight(lc),
    )
}

private fun rgb(color: Color): DoubleArray = doubleArrayOf(color.red.toDouble(), color.green.toDouble(), color.blue.toDouble())

private fun toHsl(c: DoubleArray): DoubleArray {
    val max = max(c[0], max(c[1], c[2]))
    val min = min(c[0], min(c[1], c[2]))
    val l = (max + min) / 2
    val d = max - min
    if (d == 0.0) return doubleArrayOf(0.0, 0.0, l)
    val s = d / (1 - abs(2 * l - 1))
    val h = when {
        max == c[0] -> ((c[1] - c[2]) / d + 6) % 6
        max == c[1] -> (c[2] - c[0]) / d + 2
        else -> (c[0] - c[1]) / d + 4
    }
    return doubleArrayOf(h / 6, s, l)
}

private fun fromHsl(c: DoubleArray): DoubleArray {
    val h = c[0]
    val s = c[1]
    val l = c[2]
    fun k(n: Double): Double = (n + h * 12) % 12
    val a = s * min(l, 1 - l)
    fun f(n: Double): Double = l - a * max(-1.0, min(min(k(n) - 3, 9 - k(n)), 1.0))
    return doubleArrayOf(f(0.0), f(8.0), f(4.0))
}

private fun asLight(rgb: DoubleArray): FloatArray {
    val hsl = toHsl(rgb)
    val out = fromHsl(doubleArrayOf(hsl[0], max(0.55, hsl[1]), min(0.78, max(0.6, hsl[2]))))
    return floatArrayOf(out[0].toFloat(), out[1].toFloat(), out[2].toFloat())
}

private fun asSky(rgb: DoubleArray, lightness: Double): FloatArray {
    val hsl = toHsl(rgb)
    val out = fromHsl(doubleArrayOf(hsl[0], min(0.55, hsl[1]), lightness))
    return floatArrayOf(out[0].toFloat(), out[1].toFloat(), out[2].toFloat())
}
