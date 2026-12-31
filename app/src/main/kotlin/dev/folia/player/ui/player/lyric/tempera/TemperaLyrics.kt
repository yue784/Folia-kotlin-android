package dev.folia.player.ui.player.lyric.tempera

import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.LyricWordSegmentation
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.tempera.TemperaColorExtractor
import dev.folia.domain.lyrics.tempera.TemperaCreditsMetadata
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.domain.lyrics.tempera.TemperaMeasure
import dev.folia.domain.lyrics.tempera.TemperaProgram
import dev.folia.domain.lyrics.tempera.TemperaProgramCompiler
import dev.folia.domain.lyrics.tempera.TemperaSourceLine
import dev.folia.domain.lyrics.tempera.TemperaThemeColors
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.integration.CoverRepository
import dev.folia.player.integration.RunLog
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 凝彩（tempera）的 Compose 外壳：一个原生 GLES 3.0 视图铺满整幅，字幕由 [LyricStage] 另叠。
 *
 * 与上游 `VisualizerTempera.tsx` 一一对应：
 *  - 歌曲交接走 `useVisualizerSongCommit` 的同一套状态机（换歌时先保留旧歌，等新歌词到位或
 *    播放确认无词 2 秒后再提交）；
 *  - 纯音乐生成 60 条 8 秒间隔的 `♪` 虚拟行；`wholeLineLyrics` 变化重编节目；
 *  - 颜色渐变模式才读封面 50×50 像素做代表色；
 *  - 节目编译与排版测量在后台线程完成，渲染器在 GL 线程按表面尺寸建场景。
 */
@Composable
fun TemperaLyrics(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    clock: State<Long>,
    visuals: MonetVisuals,
    colors: FoliaColors,
    wordColors: List<WordColor>,
    intensity: AnimationIntensity,
    settings: LyricStyleSettings,
    globalRenderScale: String = "1",
    title: String,
    artist: String,
    album: String,
    songKey: String,
    next: NextSong?,
    widthDp: Float,
    heightDp: Float,
    coverUrl: String? = null,
    albumId: Long = -1L,
    loadCover: (suspend (Long, Int) -> Bitmap?)? = null,
    drumHits: TemperaDrumHits? = null,
    /** 智能动感「墨染奥行」（tempera.inkFlash）效果强度 0..2，0 表示关闭。 */
    beatStrength: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val fontFamily = visuals.lyricFontStyle.toFontFamily()
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(fontFamily) {
        runCatching {
            resolver.resolve(fontFamily, FontWeight(600), FontStyle.Normal).value as? Typeface
                ?: Typeface.DEFAULT
        }.getOrElse { Typeface.DEFAULT }
    }
    val fontFamilyKey = remember(visuals.lyricFontStyle) {
        when (visuals.lyricFontStyle.key) {
            "serif" -> "serif"
            "mono" -> "monospace"
            else -> "sans-serif"
        }
    }
    val fontWeight = 600
    val measurer = remember(typeface) { PaintTemperaMeasurer(typeface) }

    val tuning = remember(settings, globalRenderScale) { settings.toTemperaTuning(globalRenderScale) }
    val staticMode = false
    val lyricsFontScale = 1.0

    val themeColors = remember(colors) {
        TemperaThemeColors(
            backgroundColor = colors.background.toTemperaHex(),
            primaryColor = colors.primary.toTemperaHex(),
            accentColor = colors.accent.toTemperaHex(),
            secondaryColor = colors.secondary.toTemperaHex(),
        )
    }
    val metadata = remember(title, artist, album) {
        TemperaCreditsMetadata(
            title = title.ifBlank { null },
            artist = artist.ifBlank { null },
            album = album.ifBlank { null },
        )
    }

    val seed = songKey.ifEmpty { "tempera" }
    val committed = rememberCommittedSong(seed, lyrics, positionMs, playing, audioClock)
    val committedSeed = committed.seed

    // 封面代表色：只有渐变模式需要，其余模式完全由主题推出。
    val needsCoverColors = tuning.colorMode == dev.folia.domain.lyrics.tempera.TemperaColorMode.GRADIENT
    var coverColors by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(coverUrl, albumId, needsCoverColors) {
        if (!needsCoverColors || (coverUrl.isNullOrBlank() && albumId < 0L)) {
            coverColors = emptyList()
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                // 远端 / 本地封面统一走共享入口（D4）：远端地址直接交给 CoverRepository（与其它屏
                // 共享 url@size 缓存）；本地曲仍走注入的 loadCover → 同一份 CoverRepository。
                val bitmap = if (!coverUrl.isNullOrBlank()) {
                    CoverRepository.load(albumId, coverUrl, 128)
                } else {
                    loadCover?.invoke(albumId, 128)
                }
                bitmap?.let { extractCoverColors(it) } ?: emptyList()
            }.getOrElse { emptyList() }
        }
        coverColors = loaded
    }

    // 图片池：调参里只有 id 与摆放参数，位图从应用私有目录解码（按 id 集合变化触发）。
    var imageBitmaps by remember { mutableStateOf(emptyMap<String, Bitmap>()) }
    var imageHeights by remember { mutableStateOf(emptyMap<String, Double>()) }
    val layerImageIds = remember(tuning.layerImages) { tuning.layerImages.map { it.id } }
    LaunchedEffect(layerImageIds) {
        if (layerImageIds.isEmpty()) {
            imageBitmaps = emptyMap()
            imageHeights = emptyMap()
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            val bitmaps = HashMap<String, Bitmap>()
            val heights = HashMap<String, Double>()
            layerImageIds.forEach { id ->
                TemperaImageStore.load(context, id)?.let { bitmap ->
                    bitmaps[id] = bitmap
                    heights[id] = bitmap.height.toDouble()
                }
            }
            bitmaps to heights
        }
        imageBitmaps = loaded.first
        imageHeights = loaded.second
    }

    var view by remember { mutableStateOf<TemperaView?>(null) }
    var prepared by remember { mutableStateOf<TemperaPrepared?>(null) }
    var compileFailed by remember { mutableStateOf(false) }

    val wholeLineLyrics = tuning.wholeLineLyrics
    LaunchedEffect(
        committedSeed,
        committed.lyrics,
        committed.isInstrumental,
        wholeLineLyrics,
        themeColors,
        coverColors,
        lyricsFontScale,
        staticMode,
        typeface,
        wordColors,
        intensity,
        imageBitmaps,
        imageHeights,
    ) {
        prepared = null
        view?.prepared = null
        compileFailed = false
        val sourceLyrics = committed.lyrics
        // 后台线程不能直接读 Compose 状态（by remember { mutableStateOf(...) }）：
        // 状态若创建在当前快照之后，跨线程读会抛 "Reading a state that was created after
        // the snapshot was taken"，进而把 compileFailed 置真、整屏掉回纯文本兜底。
        // 这里在主线程先把值取到局部变量，再交给 Dispatchers.Default。
        val sourceInstrumental = committed.isInstrumental
        val sourceCoverColors = coverColors
        val sourceImageBitmaps = imageBitmaps
        val sourceImageHeights = imageHeights
        val built = withContext(Dispatchers.Default) {
            try {
                val program = TemperaProgramCache.get(
                    seed = committedSeed,
                    lyrics = sourceLyrics,
                    virtual = sourceInstrumental,
                    wholeLineLyrics = wholeLineLyrics,
                )
                TemperaPrepared(
                    songSeed = committedSeed,
                    program = program,
                    themeColors = themeColors,
                    coverColors = sourceCoverColors,
                    lyricsFontScale = lyricsFontScale,
                    staticMode = staticMode,
                    fontFamilyKey = fontFamilyKey,
                    fontWeight = fontWeight,
                    typeface = typeface,
                    measurer = measurer,
                    wordColors = wordColors,
                    animationIntensity = intensity,
                    imageBitmaps = sourceImageBitmaps,
                    imageHeights = sourceImageHeights,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e("TemperaLyrics", "程序编译失败：${sourceLyrics?.lines?.size ?: 0} 行", t)
                RunLog.e("Tempera", "程序编译失败：${sourceLyrics?.lines?.size ?: 0} 行", t)
                null
            }
        }
        if (built == null) {
            compileFailed = true
        } else {
            prepared = built
            view?.prepared = built
            RunLog.i("Tempera", "程序就绪：${built.program.paragraphs.size} 段")
        }
    }

    // 下一首只填节目缓存，切歌时 get 直接命中。
    LaunchedEffect(next?.songKey, next?.lyrics, wholeLineLyrics) {
        val n = next ?: return@LaunchedEffect
        withContext(Dispatchers.Default) {
            runCatching {
                TemperaProgramCache.get(
                    seed = n.songKey.ifEmpty { "tempera" },
                    lyrics = n.lyrics,
                    virtual = false,
                    wholeLineLyrics = wholeLineLyrics,
                )
            }
        }
    }

    // 智能动感「墨染奥行」：上游效果强度 0..2（SmartBeatSettings.strengthOf 已夹取并处理开关）。
    val inkStrength = if (beatStrength.isFinite()) beatStrength.toDouble().coerceIn(0.0, 2.0) else 0.0

    // 活跃行下标：有统一音频时钟时播放中 `positionMs` 被调用方保持在 0（避免每 50ms
    // 重组整层），不能直接拿它二分；用逐帧时钟 + derivedStateOf 只在换行时通知。
    val activeLineIndex by remember(lyrics?.lines, clock) {
        val lines = lyrics?.lines.orEmpty()
        derivedStateOf {
            if (lines.isEmpty()) -1 else findLineIndex(lines, clock.value)
        }
    }
    val activeLineText = lyrics?.lines?.getOrNull(activeLineIndex)?.text
    val fallbackVisible = compileFailed || (prepared != null && prepared!!.program.paragraphs.isEmpty())
    val fallbackText = if (fallbackVisible && !committed.isInstrumental) {
        activeLineText?.takeIf { it.isNotBlank() } ?: "等待音乐…"
    } else {
        null
    }

    Box(modifier = modifier.fillMaxSize()) {
        view?.let { GlRenderLifecycle(it) }

    AndroidView(
            factory = { ctx ->
                TemperaView(ctx).also {
                    view = it
                    it.audioClock = audioClock
                    prepared?.let { p -> it.prepared = p }
                }
            },
            update = { v ->
                v.audioClock = audioClock
                v.prepared = prepared
                v.tuning = tuning
                v.themeColors = themeColors
                v.metadata = metadata
                v.inkStrength = inkStrength
                v.drumHits = drumHits
                v.update(positionMs, playing)
            },
            onRelease = { it.release() },
            modifier = Modifier.fillMaxSize(),
        )
        if (fallbackText != null) {
            // clamp(2rem, 5.4 * lyricsFontScale vw, 5.6rem)，1rem = 16px。
            val widthPx = with(density) { widthDp.dp.toPx().toDouble() }
            val px = min(max(32.0 * lyricsFontScale, widthPx * 0.054 * lyricsFontScale), 89.6 * lyricsFontScale)
            val fontSize = with(density) { px.toFloat().toSp() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = fallbackText,
                    color = colors.primary,
                    fontSize = fontSize,
                    fontWeight = FontWeight(fontWeight),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 与上游 `songHandover.ts` 同一套「当前曲目」闸门：换歌时等新歌词到位或确认纯音乐再提交。 */
private data class CommittedTemperaSong(
    val seed: String,
    val lyrics: ParsedLyrics?,
    val isInstrumental: Boolean,
)

@Composable
private fun rememberCommittedSong(
    seed: String,
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock?,
): CommittedTemperaSong {
    val lines = lyrics?.lines.orEmpty()
    val signature = remember(lines) { lyricsSignature(lines) }
    var committed by remember { mutableStateOf(CommittedTemperaSong(seed, lyrics, false)) }
    val latestLyrics = rememberUpdatedState(lyrics)
    val latestPosition = rememberUpdatedState(positionMs)
    val latestPlaying = rememberUpdatedState(playing)
    val latestAudioClock = rememberUpdatedState(audioClock)
    val committedSeedState = rememberUpdatedState(committed.seed)
    val committedSignatureState = rememberUpdatedState(
        lyricsSignature(committed.lyrics?.lines.orEmpty()),
    )
    val committedInstrumentalState = rememberUpdatedState(committed.isInstrumental)

    LaunchedEffect(seed, signature) {
        val committedSeed = committedSeedState.value
        val committedSignature = committedSignatureState.value
        val committedInstrumental = committedInstrumentalState.value
        var decision: Int = 0 // 0 idle, 1 commit normal, 2 watch
        var commitInstrumental = false
        if (seed == committedSeed) {
            if (signature.isEmpty()) {
                if (!committedInstrumental) decision = 2
            } else if (signature != committedSignature) {
                decision = 1
            }
        } else if (signature.isNotEmpty() && signature != committedSignature) {
            decision = 1
        } else {
            decision = 2
        }
        if (decision == 1) {
            committed = CommittedTemperaSong(seed, latestLyrics.value, commitInstrumental)
        } else if (decision == 2) {
            var sawPlaybackReset = false
            val startWall = System.nanoTime()
            while (true) {
                delay(16)
                val livePosition = if (latestPlaying.value) {
                    latestAudioClock.value?.positionMs() ?: latestPosition.value
                } else {
                    latestPosition.value
                }
                val playbackTime = livePosition / 1000.0
                if (!sawPlaybackReset && playbackTime < 1.0) sawPlaybackReset = true
                val elapsedMs = (System.nanoTime() - startWall) / 1_000_000.0
                // 与上游 VisualizerTempera 一致：readyGraceMs 传 3000（不是默认 8000）。
                if ((sawPlaybackReset && playbackTime >= 2.0) || elapsedMs >= 3000.0) {
                    committed = CommittedTemperaSong(seed, null, true)
                    break
                }
            }
        }
    }
    return committed
}

private fun lyricsSignature(lines: List<ParsedLyricLine>): String {
    if (lines.isEmpty()) return ""
    var hash = 2166136261L
    lines.forEachIndexed { index, line ->
        if (line.words.isNotEmpty()) {
            hash = (hash xor index.toLong()) and 0xFFFFFFFFL
            hash = (hash * 16777619L) and 0xFFFFFFFFL
            hash = (hash xor 1L) and 0xFFFFFFFFL
            hash = (hash * 16777619L) and 0xFFFFFFFFL
            line.words.forEach { word ->
                hash = (hash xor word.text.length.toLong()) and 0xFFFFFFFFL
                hash = (hash * 16777619L) and 0xFFFFFFFFL
            }
        }
        // 保存分词 / 预切也是歌词内容的一部分：只改分词时签名也必须变，否则换歌闸门不会提交新歌词。
        val segmentation = LyricWordSegmentation.wordSegmentationKey(line)
        if (segmentation.isNotEmpty()) {
            hash = (hash xor index.toLong() xor 0x51ED270BL) and 0xFFFFFFFFL
            hash = (hash * 16777619L) and 0xFFFFFFFFL
            hash = (hash xor segmentation.hashCode().toLong()) and 0xFFFFFFFFL
            hash = (hash * 16777619L) and 0xFFFFFFFFL
        }
    }
    return "${lines.size}|${lines.firstOrNull()?.text.orEmpty()}|${hash.toString(16)}"
}

private object TemperaProgramCache {

    private const val CAPACITY = 4
    private val entries = object : LinkedHashMap<String, TemperaProgram>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TemperaProgram>?): Boolean =
            size > CAPACITY
    }

    fun get(
        seed: String,
        lyrics: ParsedLyrics?,
        virtual: Boolean,
        wholeLineLyrics: Boolean,
    ): TemperaProgram {
        val lines: List<TemperaSourceLine> = when {
            virtual -> TemperaProgramCompiler.virtualLines()
            lyrics != null && lyrics.lines.isNotEmpty() ->
                lyrics.lines.mapIndexed { index, line -> TemperaProgramCompiler.sourceLine(index, line) }

            else -> emptyList()
        }
        // 分词指纹单独进 key：TemperaProgramCache 里保存的是切好的 segments，重分词后必须重编译。
        val segmentationKey = lines.joinToString("|") {
            LyricWordSegmentation.wordSegmentationKey(it.wordSegments, it.autoWordSegments)
        }
        val key = "$seed|$virtual|$wholeLineLyrics|$segmentationKey|${lines.hashCode()}"
        synchronized(entries) { entries[key]?.let { return it } }
        val program = TemperaProgramCompiler.compileLines(lines, seed, wholeLineLyrics)
        synchronized(entries) { entries[key] = program }
        return program
    }
}

private fun androidx.compose.ui.graphics.Color.toTemperaHex(): String =
    TemperaColors.fromColorInt(toArgb())

/** Android Paint 的字宽测量，作为 domain 的 [TemperaMeasure.TextMeasurer]。 */
private class PaintTemperaMeasurer(private val typeface: Typeface) : TemperaMeasure.TextMeasurer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = this@PaintTemperaMeasurer.typeface
        isSubpixelText = true
    }
    private var cachedSize = -1f

    @Synchronized
    override fun measure(text: String, fontSize: Double, fontFamily: String, fontWeight: Int): Double {
        if (text.isEmpty()) return 0.0
        val size = max(fontSize, 0.1).toFloat()
        if (size != cachedSize) {
            paint.textSize = size
            cachedSize = size
        }
        return paint.measureText(text).toDouble()
    }
}

/** 与上游 `loadImagePixels` + `extractRepresentativeColors` 一致：缩到 50×50 再取代表色。 */
private fun extractCoverColors(source: Bitmap): List<String> {
    val scaled = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(scaled)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }
        canvas.drawBitmap(
            source,
            null,
            android.graphics.Rect(0, 0, 50, 50),
            paint,
        )
        val pixels = IntArray(50 * 50)
        scaled.getPixels(pixels, 0, 50, 0, 0, 50, 50)
        return TemperaColorExtractor.extractFromPixels(pixels, 5)
    } finally {
        scaled.recycle()
    }
}
