package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.PreviewPlaceholder
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 歌词样式出图：流光 / 静止 / 倾诉 / 云阶 × 竖屏 / 横屏。
 *
 * 只为肉眼校对排版（是否出界、是否压到封面卡、行距是否合理），不做像素断言。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LyricStylesPortraitScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun classic() = shot("lyric-classic-portrait", LyricVisualStyle.CLASSIC, 5_200L)

    /** 正在「飞进来」的一帧：4.98s 时第 6 个字刚进入 active，弹簧走到一半。 */
    @Test
    fun classicFlyIn() = shot("lyric-classic-flyin", LyricVisualStyle.CLASSIC, 4_830L, advanceMs = 150)

    @Test
    fun still() = shot("lyric-still-portrait", LyricVisualStyle.STILL)

    @Test
    fun tilt() = shot("lyric-tilt-portrait", LyricVisualStyle.TILT)

    @Test
    fun partita() = shot("lyric-partita-portrait", LyricVisualStyle.PARTITA, 5_650L)

    /**
     * 云阶的入场：4.7s 时第三块刚跳过 150ms 预读窗口、正从引导线一侧往中间落位，
     * 前两块已停在位（一块 passed、一块 active），第四块还没入场——三层同框。
     */
    @Test
    fun partitaFlyIn() = shot("lyric-partita-flyin", LyricVisualStyle.PARTITA, 4_700L, advanceMs = 120)

    /** 英文多字母词：验证逐字素错开发光（`wordGlow.ts` 的 `total > 1` 分支）。 */
    @Test
    fun classicLatin() = shot(
        "lyric-classic-latin",
        LyricVisualStyle.CLASSIC,
        positionMs = 1_650L,
        advanceMs = 500,
        lyrics = sampleLatinLyrics(),
    )

    // ---- 第二批：心象 / 回环 / 群唱 / 浮名 / 时计 ----

    @Test
    fun cadenza() = shot("lyric-cadenza-portrait", LyricVisualStyle.CADENZA, 5_400L, advanceMs = 900)

    @Test
    fun claddagh() = shot("lyric-claddagh-portrait", LyricVisualStyle.CLADDAGH, 5_400L, advanceMs = 900)

    @Test
    fun cappella() = shot("lyric-cappella-portrait", LyricVisualStyle.CAPPELLA, 5_400L, advanceMs = 900)

    @Test
    fun fume() = shot("lyric-fume-portrait", LyricVisualStyle.FUME, 5_400L, advanceMs = 900)

    @Test
    fun pendolo() = shot("lyric-pendolo-portrait", LyricVisualStyle.PENDOLO, 5_400L, advanceMs = 900)

    /** 时计的棘轮转动中途：换行后 120ms，轨道还没走到位。 */
    @Test
    fun pendoloTick() = shot("lyric-pendolo-tick", LyricVisualStyle.PENDOLO, 7_080L, advanceMs = 120)

    // ---- 商籁 M1：海报排版 + 镜头 ----

    @Test
    fun sonnet() = shot("lyric-sonnet-portrait", LyricVisualStyle.SONNET, 5_400L, advanceMs = 900)

    /**
     * 镜台：GLES 3.0 场景走 `GlTextureView`(TextureView)。Robolectric 无硬件渲染器，
     * `TextureView.draw` 会抛「deferredUpdater invalid」，故只做挂载冒烟（setContent + 推进时钟），
     * 不调用 view.draw 截图；横竖屏 aspect 投影由真实设备验证。其余 Compose 样式仍走 [shot] 出图。
     */
    @Test
    fun diorama() = mountOnly(LyricVisualStyle.DIORAMA, 5_400L, advanceMs = 900)

    /** 调谐：GLES 3.0 像素网格 + TextrueView，同镜台只做挂载冒烟。 */
    @Test
    fun tune() = mountOnly(LyricVisualStyle.TUNE, 5_400L, advanceMs = 900)

    /** 花火：GLES 3.0 场景（TextureView），Robolectric 下同镜台 / 调谐只做挂载冒烟。 */
    @Test
    fun hanabi() = mountOnly(LyricVisualStyle.HANABI, 5_400L, advanceMs = 900)

    /** 米偌（上游样歌「神文之诗」+ 深色主题）：竖屏出图核对比例排版与逐字书写。 */
    @Test
    fun miro() = shot(
        "lyric-miro-portrait",
        LyricVisualStyle.MIRO,
        5_100L,
        advanceMs = 900,
        lyrics = PreviewPlaceholder.DEFAULT.lyrics,
        title = "Cappella Preview",
        isPreviewMode = true,
    )

    /** 米偌浅色主题：核对上游纸面原色（暖米白 + 橄榄波纹）在竖屏下的表现。 */
    @Test
    fun miroLight() = shot(
        "lyric-miro-light-portrait",
        LyricVisualStyle.MIRO,
        5_100L,
        advanceMs = 900,
        lyrics = PreviewPlaceholder.DEFAULT.lyrics,
        title = "Cappella Preview",
        colors = FoliaColors.from(DomainFoliaTheme.DAYLIGHT),
        isPreviewMode = true,
    )

    /** TextureView / GL 样式：只验证 Compose 装配与时钟推进不崩，不做像素捕获。 */
    private fun mountOnly(
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
    ) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = sampleLyrics(),
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = "夜行",
                            artist = "Folia",
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(advanceMs)
    }

    private fun shot(
        name: String,
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
        lyrics: ParsedLyrics = sampleLyrics(),
        title: String = "夜行",
        colors: FoliaColors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
        isPreviewMode: Boolean = false,
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = lyrics,
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = title,
                            artist = "Folia",
                            colors = colors,
                            isPreviewMode = isPreviewMode,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(advanceMs)
        capture(name)
    }

    private fun capture(name: String) {
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}

/** 同一组歌词，横屏单独一个类（Robolectric 的屏幕尺寸按类生效）。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w852dp-h393dp-xxhdpi")
class LyricStylesLandscapeScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun classic() = shot("lyric-classic-landscape", LyricVisualStyle.CLASSIC, 6_850L)

    @Test
    fun tilt() = shot("lyric-tilt-landscape", LyricVisualStyle.TILT)

    @Test
    fun partita() = shot("lyric-partita-landscape", LyricVisualStyle.PARTITA, 6_850L)

    @Test
    fun cadenza() = shot("lyric-cadenza-landscape", LyricVisualStyle.CADENZA, 5_400L, advanceMs = 900)

    @Test
    fun claddagh() = shot("lyric-claddagh-landscape", LyricVisualStyle.CLADDAGH, 5_400L, advanceMs = 900)

    @Test
    fun cappella() = shot("lyric-cappella-landscape", LyricVisualStyle.CAPPELLA, 5_400L, advanceMs = 900)

    @Test
    fun fume() = shot("lyric-fume-landscape", LyricVisualStyle.FUME, 5_400L, advanceMs = 900)

    @Test
    fun pendolo() = shot("lyric-pendolo-landscape", LyricVisualStyle.PENDOLO, 5_400L, advanceMs = 900)

    @Test
    fun sonnet() = shot("lyric-sonnet-landscape", LyricVisualStyle.SONNET, 5_400L, advanceMs = 900)

    /**
     * 镜台横屏：TextureView 无法在 Robolectric 下捕获像素（见竖屏类说明），
     * 只做挂载冒烟，验证宽幅 aspect 下 Compose 装配与时钟推进不崩。
     */
    @Test
    fun diorama() = mountOnly(LyricVisualStyle.DIORAMA, 5_400L, advanceMs = 900)

    /** 调谐横屏：只做挂载冒烟（TextureView 在 Robolectric 下不能捕获像素）。 */
    @Test
    fun tune() = mountOnly(LyricVisualStyle.TUNE, 5_400L, advanceMs = 900)

    /** 花火横屏：只做挂载冒烟（TextureView 在 Robolectric 下不能捕获像素）。 */
    @Test
    fun hanabi() = mountOnly(LyricVisualStyle.HANABI, 5_400L, advanceMs = 900)

    /** 米偌横屏（上游样歌「神文之诗」+ 深色主题）：核对宽幅比例排版与逐字书写。 */
    @Test
    fun miro() = shot(
        "lyric-miro-landscape",
        LyricVisualStyle.MIRO,
        6_000L,
        lyrics = PreviewPlaceholder.DEFAULT.lyrics,
        title = "Cappella Preview",
        isPreviewMode = true,
    )

    /** 米偌横屏浅色主题：核对上游纸面原色在宽幅下的表现。 */
    @Test
    fun miroLight() = shot(
        "lyric-miro-light-landscape",
        LyricVisualStyle.MIRO,
        6_000L,
        lyrics = PreviewPlaceholder.DEFAULT.lyrics,
        title = "Cappella Preview",
        colors = FoliaColors.from(DomainFoliaTheme.DAYLIGHT),
        isPreviewMode = true,
    )

    /** TextureView / GL 样式：只验证 Compose 装配与时钟推进不崩，不做像素捕获。 */
    private fun mountOnly(
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
    ) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = sampleLyrics(),
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = "夜行",
                            artist = "Folia",
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(advanceMs)
    }

    private fun shot(
        name: String,
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
        lyrics: ParsedLyrics = sampleLyrics(),
        title: String = "夜行",
        colors: FoliaColors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
        isPreviewMode: Boolean = false,
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = lyrics,
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = title,
                            artist = "Folia",
                            colors = colors,
                            isPreviewMode = isPreviewMode,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_200)
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}

/** 英文逐词歌词：每个词都是多字母，用来验证逐字素发光路径。 */
internal fun sampleLatinLyrics(): ParsedLyrics {
    val words = listOf("Lights", "come", "on", "one", "by", "one")
    val start = 0L
    val end = 3_000L
    val per = (end - start) / words.size
    val parsedWords = words.mapIndexed { index, word ->
        ParsedLyricWord(
            text = word,
            startMs = start + per * index,
            endMs = start + per * (index + 1),
        )
    }
    return ParsedLyrics(
        lines = listOf(
            ParsedLyricLine(
                startMs = start,
                endMs = end,
                text = "Lights come on one by one",
                translation = "一盏一盏亮起",
                words = parsedWords,
            ),
        ),
        isWordByWord = true,
    )
}

internal fun sampleLyrics(): ParsedLyrics {
    val rows = listOf(
        Triple(0L, 3_000L, "夜色落在窗台上"),
        Triple(3_000L, 7_000L, "灯火一盏一盏亮起"),
        Triple(7_000L, 11_000L, "雨停之后我们出发"),
        Triple(11_000L, 15_000L, "沿着没有名字的河"),
    )
    val translations = listOf(
        "Night falls on the windowsill",
        "Lights come on one by one",
        "We leave after the rain stops",
        "Along the nameless river",
    )
    val lines = rows.mapIndexed { index, (start, end, text) ->
        val span = (end - start) * 9 / 10
        val n = text.length
        val words = text.mapIndexed { i, ch ->
            ParsedLyricWord(
                text = ch.toString(),
                startMs = start + span * i / n,
                endMs = start + span * (i + 1) / n,
            )
        }
        ParsedLyricLine(
            startMs = start,
            endMs = end,
            text = text,
            translation = translations[index],
            words = words,
        )
    }
    return ParsedLyrics(lines = lines, isWordByWord = true)
}
