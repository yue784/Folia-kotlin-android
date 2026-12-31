package dev.folia.player.ui.player.lyric

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.beatfx.BeatEffectIds
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.domain.lyrics.hanabi.HanabiRenderQuality
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FontStyle as FoliaFontStyle
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetPortraitSource
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.WordColor
import dev.folia.domain.playback.AudioClock
import dev.folia.player.ui.player.lyrics.rememberLyricClock
import dev.folia.player.ui.player.monet.MonetPoster
import dev.folia.player.ui.player.monet.rememberCustomBackground
import dev.folia.player.ui.player.lyric.diorama.DioramaLyrics
import dev.folia.player.ui.player.lyric.hanabi.HanabiLyrics
import dev.folia.player.ui.player.lyric.lumiere.LumiereLyrics
import dev.folia.player.ui.player.lyric.miro.MiroLyrics
import dev.folia.player.ui.player.lyric.nebbia.NebbiaLyrics
import dev.folia.player.ui.player.lyric.sonnet.SonnetLyrics
import dev.folia.player.ui.player.lyric.tempera.TemperaLyrics
import dev.folia.player.ui.player.lyric.tune.TuneLyrics
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors

/**
 * 播放页歌词层的统一入口：按设置里的 [LyricVisualStyle] 分发到各样式。
 *
 * 布局约定（手机竖屏 / 横屏）：
 *  - 竖屏：歌词列左右各留 24dp，顶部让开 Chrome 88dp，底部让开胶囊与字幕 132dp；
 *  - 横屏：只有莫奈是「左词右封」（它在本函数开头就转给 [MonetPoster]，自己排左侧 52%）；
 *    其余样式和竖屏一样占满整幅宽度，左右各留 32dp，顶部 24dp、底部 132dp。
 *
 * 「左词右封」是莫奈的版式而不是播放页的通用规则——上游 classic / partita 的容器是
 * `max-w-6xl` 居中 + `p-8`，从不给封面让位。样式自身再按源码的 vw / 高度上限做第二次收放。
 */
@Composable
fun LyricStage(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    /** 全应用统一的连续音频时钟：逐帧外推的歌词时间来自它，避免 50ms 快照把动画拽成阶梯。 */
    audioClock: AudioClock? = null,
    style: LyricVisualStyle,
    visuals: MonetVisuals,
    styleSettings: LyricStyleSettings,
    /** 全局歌词画布分辨率与抗锯齿（「动画与性能」），各样式可单独覆盖。 */
    lyricRenderQuality: dev.folia.domain.model.LyricRenderQuality = dev.folia.domain.model.LyricRenderQuality.DEFAULT,
    /** 共享底部字幕的样式与显隐配置（隐藏 / 内容档 / 档位 / 不透明度 / 柔光底 / 下一句模糊 / 缩放）。 */
    subtitleSettings: SubtitleSettings = SubtitleSettings.DEFAULT,
    intensity: AnimationIntensity,
    title: String,
    artist: String,
    album: String = "",
    colors: FoliaColors,
    wordColors: List<WordColor> = emptyList(),
    onSeek: (Long) -> Unit = {},
    /** 曲目 id：雾笺的版面缓存以它为种子，避免同一首歌换了个歌词对象就重排。 */
    songKey: String = "",
    /** 下一首（歌词已提前解析）：雾笺与花火会在后台把它也烤好，切歌瞬间直接上字。 */
    nextSong: NextSong? = null,
    /** 花火：整曲节拍表（毫秒），随拍烟花用；没有分析结果时为空。 */
    beatsMs: List<Long> = emptyList(),
    downbeatsMs: List<Long> = emptyList(),
    /** 歌曲总时长（毫秒）：绘光的尾奏与纯音乐间奏镜头按它铺满，0 表示未知。 */
    durationMs: Long = 0L,
    /** 实时频谱：绘光的低频抬亮光柱。用 State 传，避免每帧把整棵歌词层重组。 */
    realtime: State<RealtimeFrame>? = null,
    /** 当前曲目封面地址与专辑 id：凝彩渐变取色用。 */
    coverUrl: String? = null,
    albumId: Long = -1L,
    loadCover: (suspend (Long, Int) -> android.graphics.Bitmap?)? = null,
    /** 当前曲目的鼓点时间线（凝彩墨染用）。 */
    drumHits: TemperaDrumHits? = null,
    /** 主题字重（调谐用来解析像素横幅的加粗/收细；null 走上游默认 500）。 */
    fontWeight: Int? = null,
    /** 主题 lyricsIcons（花火拼贴图标贴纸 / 片尾图标）。 */
    lyricsIcons: List<String> = emptyList(),
    /** 花火画质档（上游 tuning.renderQuality）；null = 跟随性能模式（精简装饰档用 balanced）。 */
    renderQuality: HanabiRenderQuality? = null,
    /** 播放页背景透明（调谐着色器的 `uStyle.w`：纸色是否让开给壁纸）。 */
    transparentBackground: Boolean = false,
    /** 主题名（莫奈描述胶囊的末级回落）。 */
    themeName: String = "",
    /** 主题描述（莫奈描述胶囊 `theme.description`）。 */
    themeDescription: String? = null,
    /** 主题字体档位（莫奈取主题 fontStyle，与其它样式共用同一数据源）。 */
    fontStyle: FoliaFontStyle = FoliaFontStyle.SANS,
    /** 当前曲目封面（莫奈肖像列复用背景那张，不重复解码）。 */
    coverImage: ImageBitmap? = null,
    /** 莫奈肖像拖动位置写回（-150..0）。 */
    onPortraitOffsetChange: (Float) -> Unit = {},
    /** 智能动感设置：各样式按效果 id 取自己的强度（0..2）。 */
    smartBeat: SmartBeatSettings = SmartBeatSettings.DEFAULT,
    /** 主题乐园等小尺寸预览：收紧上下留白，避免歌词被挤成一条缝。 */
    compactInsets: Boolean = false,
    /** 静态模式（`enable_static_mode`）：米偌雪夜纸面停在 t = 74 且不随音频起伏。 */
    staticMode: Boolean = false,
    /** 是否样式预览（上游 `isPreviewMode`）：米偌预览里不进入「桌面透明」分支。 */
    isPreviewMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val clock = rememberLyricClock(positionMs, playing, audioClock)
    // 上游只有莫奈有「关键词着色」样式开关；其它样式的关键词恒着色，不能因为莫奈开关关掉
    // 就整片没有词色。Diorama / Lumiere / Tune 仍由各自 tuning 的开关控制。
    val stageVisuals = if (style == LyricVisualStyle.MONET) visuals else visuals.copy(keywordColoringEnabled = true)
    // 歌词层统一走主题有色基字色：整句字色跟随主题，而不是永远近白的 primary。
    val stageColors = colors.forLyrics()
    if (style == LyricVisualStyle.MONET) {
        val customPortrait = rememberCustomBackground(
            if (visuals.portraitSource == MonetPortraitSource.CUSTOM) visuals.portraitImageUri else null,
            maxPx = 1080,
        )
        val useCustomPortrait = visuals.portraitSource == MonetPortraitSource.CUSTOM && customPortrait != null
        MonetPoster(
            lyrics = lyrics,
            clock = clock,
            title = title,
            artist = artist,
            album = album,
            themeName = themeName,
            themeDescription = themeDescription,
            colors = stageColors,
            visuals = visuals,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            animationIntensity = intensity,
            lyricsIcons = lyricsIcons,
            cover = if (useCustomPortrait) customPortrait else coverImage,
            coverKey = if (useCustomPortrait) {
                songKey + "|" + visuals.portraitImageUri.orEmpty()
            } else {
                songKey + "|" + coverUrl.orEmpty()
            },
            wordColors = wordColors,
            frames = realtime,
            audioRenderQuality = lyricRenderQuality,
            onSeek = onSeek,
            onPortraitOffsetChange = onPortraitOffsetChange,
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    val fontFamily = visuals.lyricFontStyle.toFontFamily()

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val density = LocalDensity.current

        if (style == LyricVisualStyle.STILL) {
            // 静止样式不渲染背景，也不占左栏：整屏居中，只让开顶部与底部控制。
            StillLyrics(
                lyrics = lyrics,
                clock = clock,
                visuals = stageVisuals,
                colors = stageColors,
                fontFamily = fontFamily,
                wordColors = wordColors,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = when {
                            compactInsets -> 36.dp
                            landscape -> 16.dp
                            else -> 56.dp
                        },
                        bottom = when {
                            compactInsets -> 44.dp
                            landscape -> 16.dp
                            else -> 96.dp
                        },
                    ),
            )
            return@BoxWithConstraints
        }

        if (style == LyricVisualStyle.NEBBIA || style == LyricVisualStyle.HANABI ||
            style == LyricVisualStyle.LUMIERE || style == LyricVisualStyle.SONNET ||
            style == LyricVisualStyle.TEMPERA || style == LyricVisualStyle.DIORAMA ||
            style == LyricVisualStyle.TUNE || style == LyricVisualStyle.MIRO
        ) {
            // 在 Box 之外取值：进入 content lambda 后隐式接收者变成 BoxScope，取不到 maxWidth/maxHeight。
            val stageWidth = maxWidth
            val stageHeight = maxHeight
            // 雾笺是一整幅车窗、花火是一整片夜空、绘光是「透明画布 + 暗场」：都不占歌词列、不套左右留白。
            // 这里**不能**铺不透明底色：上游三款样式都画在共享背景层之上
            // （`VisualizerShell.tsx` 的容器是 transparent，绘光再叠 6% 主题色暗场、花火夜空按 tuning.sky 给 alpha）。
            // 铺一块纯色会把封面/壁纸背景整块盖掉，绘光的暗场也会变成「叠在黑上」。
            Box(modifier = Modifier.fillMaxSize()) {
                // 按 style 建独立组：切样式时旧样式的整个子树（GL 视图 / 帧循环 / 预处理协程）
                // 立即离开组合并释放，而不是留在原位置等状态被复用。
                key(style) {
                when (style) {
                    LyricVisualStyle.NEBBIA -> NebbiaLyrics(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        title = title,
                        artist = artist,
                        colors = stageColors,
                        wordColors = wordColors,
                        fontScale = 1f,
                        widthDp = stageWidth.value,
                        heightDp = stageHeight.value,
                        songKey = songKey,
                        next = nextSong,
                    )

                    LyricVisualStyle.HANABI -> HanabiLyrics(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        visuals = stageVisuals,
                        title = title,
                        artist = artist,
                        album = album,
                        colors = stageColors,
                        fontScale = 1f,
                        songKey = songKey,
                        next = nextSong,
                        beatsMs = beatsMs,
                        downbeatsMs = downbeatsMs,
                        beatBurstsStrength = smartBeat.strengthOf(BeatEffectIds.HANABI_BEAT_BURSTS),
                        beatPulseStrength = smartBeat.strengthOf(BeatEffectIds.HANABI_BEAT_PULSE),
                        wordColors = wordColors,
                        intensity = intensity,
                        fontWeight = fontWeight,
                        lyricsIcons = lyricsIcons,
                        renderQuality = renderQuality
                            ?: styleSettings.hanabiRenderQuality
                                .let { key -> HanabiRenderQuality.entries.firstOrNull { it.key == key } }
                            ?: if (dev.folia.player.ui.theme.LocalPerformanceMode.current) {
                                HanabiRenderQuality.BALANCED
                            } else {
                                HanabiRenderQuality.FULL
                            },
                        styleSettings = styleSettings,
                    )

                    LyricVisualStyle.SONNET -> SonnetLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = with(density) { stageWidth.toPx().toInt() },
                        heightPx = with(density) { stageHeight.toPx().toInt() },
                        colors = stageColors,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        wordColors = wordColors,
                        songKey = songKey,
                        intensity = intensity,
                        beatsMs = beatsMs,
                        downbeatsMs = downbeatsMs,
                        beatStrength = smartBeat.strengthOf(BeatEffectIds.SONNET_LENS_TEAR),
                        lyricRenderQuality = lyricRenderQuality,
                    )

                    LyricVisualStyle.TEMPERA -> TemperaLyrics(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        clock = clock,
                        visuals = stageVisuals,
                        colors = stageColors,
                        wordColors = wordColors,
                        intensity = intensity,
                        settings = styleSettings,
                        globalRenderScale = lyricRenderQuality.scale,
                        title = title,
                        artist = artist,
                        album = album,
                        songKey = songKey,
                        next = nextSong,
                        widthDp = stageWidth.value,
                        heightDp = stageHeight.value,
                        coverUrl = coverUrl,
                        albumId = albumId,
                        loadCover = loadCover,
                        drumHits = drumHits,
                        beatStrength = smartBeat.strengthOf(BeatEffectIds.TEMPERA_INK_FLASH),
                    )

                    LyricVisualStyle.DIORAMA -> DioramaLyrics(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        visuals = stageVisuals,
                        styleSettings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        wordColors = wordColors,
                        songKey = songKey,
                        nextSong = nextSong,
                        beatsMs = beatsMs,
                        downbeatsMs = downbeatsMs,
                        durationMs = durationMs,
                        realtime = realtime,
                        beatStrength = smartBeat.strengthOf(BeatEffectIds.DIORAMA_RIPPLE),
                    )

                    LyricVisualStyle.TUNE -> TuneLyrics(
                        lyrics = lyrics,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        visuals = stageVisuals,
                        styleSettings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        wordColors = wordColors,
                        songKey = songKey,
                        fontWeight = fontWeight,
                        transparentBackground = transparentBackground,
                        beatsMs = beatsMs,
                        downbeatsMs = downbeatsMs,
                        realtime = realtime,
                        beatStrength = smartBeat.strengthOf(BeatEffectIds.TUNE_ACTOR_BEAT),
                    )

                    LyricVisualStyle.MIRO -> MiroLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        playing = playing,
                        visuals = visuals,
                        styleSettings = styleSettings,
                        // 米偌的调色板直接取原始主题色（上游 `theme.backgroundColor/accentColor/...`），
                        // 不能吃 `colors.forLyrics()` 的二次混色。
                        colors = colors,
                        wordColors = wordColors,
                        title = title,
                        artist = artist,
                        fontWeight = fontWeight,
                        fontStyle = fontStyle,
                        subtitleSettings = subtitleSettings,
                        transparentBackground = transparentBackground,
                        isPreviewMode = isPreviewMode,
                        staticMode = staticMode,
                        realtime = realtime,
                        quality = lyricRenderQuality,
                    )

                    else -> LumiereLyrics(
                        lyrics = lyrics,
                        songKey = songKey,
                        next = nextSong,
                        positionMs = positionMs,
                        playing = playing,
                        audioClock = audioClock,
                        colors = stageColors,
                        wordColors = wordColors,
                        keywordColoring = visuals.keywordColoringEnabled,
                        lyricsIcons = lyricsIcons,
                        globalRenderQuality = lyricRenderQuality,
                        intensity = intensity,
                        settings = styleSettings,
                        durationMs = durationMs,
                        realtime = realtime,
                    )
                }
                }
                // 米偌自带行内翻译/罗马音（上游不用共享底部字幕层），不叠这一层。
                if (subtitleSettings.visible && style != LyricVisualStyle.MIRO) {
                    LyricSubtitleOverlay(
                        lyrics = lyrics,
                        clock = clock,
                        subtitle = subtitleSettings,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        widthPx = with(density) { stageWidth.toPx().toInt() },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = if (compactInsets || landscape) 20.dp else 24.dp,
                                end = if (compactInsets || landscape) 20.dp else 24.dp,
                                bottom = when {
                                    compactInsets -> 40.dp
                                    landscape -> 76.dp
                                    else -> 124.dp
                                },
                            ),
                    )
                }
            }
            return@BoxWithConstraints
        }

        val horizontalPad = when {
            compactInsets -> 14.dp
            landscape -> 32.dp
            else -> 24.dp
        }
        val columnWidth = maxWidth - horizontalPad * 2
        val topPad = when {
            compactInsets -> 36.dp
            landscape -> 24.dp
            else -> 88.dp
        }
        // 横屏底部只有两层：胶囊（8–64）与字幕（76–98），歌词从 116 起。
        // 频谱条只跟莫奈走，其余样式不必再为它留位置；留这 18dp 是让最后一块
        // 与字幕之间还有一口气（云阶的列高常常正好填满歌词区）。
        val bottomPad = when {
            compactInsets -> 44.dp
            landscape -> 116.dp
            else -> 132.dp
        }
        val columnPx = with(density) { columnWidth.toPx().toInt() }
        val contentHeight = maxHeight - topPad - bottomPad
        val contentPx = with(density) { contentHeight.toPx().toInt() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = topPad,
                    bottom = bottomPad,
                ),
            // 横竖屏都居中：其余样式的歌词列在横屏下已经是整幅宽度，不再需要靠左。
            contentAlignment = Alignment.Center,
        ) {
            key(style) {
            when (style) {
                LyricVisualStyle.CLASSIC -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    ClassicLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.PARTITA -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    PartitaLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.TILT -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    TiltLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.CADENZA -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    CadenzaLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                        quality = lyricRenderQuality,
                    )
                }

                LyricVisualStyle.CLADDAGH -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    CladdaghLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.CAPPELLA -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    CappellaLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                        title = title,
                        coverImage = coverImage,
                        coverUrl = coverUrl,
                        songKey = songKey,
                        tuning = styleSettings.toCappellaTuning(),
                    )
                }

                LyricVisualStyle.FUME -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    FumeLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                        quality = lyricRenderQuality,
                    )
                }

                LyricVisualStyle.PENDOLO -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    PendoloLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = stageVisuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = stageColors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                        beatStrength = smartBeat.strengthOf(BeatEffectIds.PENDOLO_DRUMHEAD),
                        drumHits = drumHits,
                        coverImage = coverImage,
                        quality = lyricRenderQuality,
                    )
                }

                // 莫奈、静止、雾笺、花火、绘光与米偌在进入这里之前已经 return。
                LyricVisualStyle.MONET, LyricVisualStyle.STILL, LyricVisualStyle.NEBBIA,
                LyricVisualStyle.HANABI, LyricVisualStyle.LUMIERE, LyricVisualStyle.SONNET,
                LyricVisualStyle.TEMPERA, LyricVisualStyle.DIORAMA, LyricVisualStyle.TUNE,
                LyricVisualStyle.MIRO -> Unit
            }
            }
        }

        // 共享底部字幕：流光 / 倾诉 / 云阶 / 心象 / 回环 / 群唱 / 浮名都用上游的
        // VisualizerSubtitleOverlay；时计（pendolo）自己在弧线上排翻译行，不再叠这一层。
        // 隐藏开关 / 内容「不显示」/ 本端 `off` 档统一由 [SubtitleSettings.visible] 拦下。
        if (subtitleSettings.visible && (
            style == LyricVisualStyle.CLASSIC ||
                style == LyricVisualStyle.TILT ||
                style == LyricVisualStyle.PARTITA ||
                style == LyricVisualStyle.CADENZA ||
                style == LyricVisualStyle.CLADDAGH ||
                style == LyricVisualStyle.CAPPELLA ||
                style == LyricVisualStyle.FUME
            )
        ) {
            LyricSubtitleOverlay(
                lyrics = lyrics,
                clock = clock,
                subtitle = subtitleSettings,
                colors = stageColors,
                fontFamily = fontFamily,
                widthPx = with(density) { columnWidth.toPx().toInt() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(columnWidth)
                    // 横屏 76dp：紧贴在胶囊（8–64）上方。
                    .padding(
                        bottom = when {
                            compactInsets -> 40.dp
                            landscape -> 76.dp
                            else -> 124.dp
                        },
                    ),
            )
        }
    }
}
