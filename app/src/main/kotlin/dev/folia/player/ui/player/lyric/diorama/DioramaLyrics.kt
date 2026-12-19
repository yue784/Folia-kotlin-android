package dev.folia.player.ui.player.lyric.diorama

import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import android.graphics.Typeface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 镜台（上游 `VisualizerDiorama.tsx`）的 Compose 入口。
 *
 * 只负责把播放页的状态（歌词/时间/主题/设置/节拍表/实时频谱）转成 GL 线程的 volatile 输入；
 * 提交门、幻影行、sequencer、转场、相机与全部渲染都在 GL 线程（[DioramaView]）完成。
 *
 * 字号来源：上游 diorama 用全局 `lyricsFontScale`（默认 1）；本端共用「字号」滑杆写
 * `visuals.fontScale`（默认 1.2），这里沿用该值——字号滑杆因此同样作用于 3D 文字。默认值的差异
 * （1.2 vs 1）已在实现对照文档登记。
 */
@Composable
fun DioramaLyrics(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    visuals: dev.folia.domain.model.MonetVisuals,
    styleSettings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    wordColors: List<WordColor> = emptyList(),
    songKey: String = "",
    nextSong: NextSong? = null,
    beatsMs: List<Long> = emptyList(),
    downbeatsMs: List<Long> = emptyList(),
    durationMs: Long = 0L,
    realtime: State<RealtimeFrame>? = null,
    /** 智能动感 `diorama.ripple` 的效果强度 0..2（0 = 关闭）。 */
    beatStrength: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = remember { DioramaView(context) }

    // 调参：设置 → DioramaTuning（domain 已实现）。
    val tuning = remember(styleSettings) { styleSettings.toDioramaTuning() }
    val intensityKey = remember(intensity) {
        when (intensity) {
            AnimationIntensity.CALM -> "calm"
            AnimationIntensity.CHAOTIC -> "chaotic"
            AnimationIntensity.NORMAL -> "normal"
        }
    }

    // 主题色：Compose Color → 0xRRGGBB Long（Rgb.fromHex 按 sRGB 解释）。
    val primaryHex = colorToHex(colors.primary)
    val accentHex = colorToHex(colors.accent)
    val secondaryHex = colorToHex(colors.secondary)
    val backgroundHex = colorToHex(colors.background)

    val fontStyleKey = remember(visuals.lyricFontStyle) { visuals.lyricFontStyle.key }
    // 字重：上游 resolveThemeFontWeight(theme,700)。本端按 serif 档 700，其余同。
    val fontWeight = 700

    // 主题色/字色/字体/调参变化时投递样式快照。
    LaunchedEffect(
        primaryHex, accentHex, secondaryHex, backgroundHex, wordColors,
        fontStyleKey, visuals.fontScale, beatStrength,
        styleSettings,
    ) {
        view.setStyleConfig(
            DioramaView.StyleConfig(
                primaryColor = primaryHex,
                accentColor = accentHex,
                secondaryColor = secondaryHex,
                backgroundColor = backgroundHex,
                wordColors = wordColors,
                fontStyleKey = fontStyleKey,
                fontWeight = fontWeight,
                lyricsFontScale = visuals.fontScale.toDouble(),
                beatStrength = beatStrength,
                // 上游 `showText` 是外部 props（默认 true），本端无独立的「主歌词显隐」状态源；
                // `subtitleOverlayLayout == "off"` 只关 LyricStage 的共享字幕层，不作用于 3D 歌词，
                // 故此处恒 true（与上游调用方默认传值一致）。平台差异已登记在对照文档。
                showLyrics = true,
            ),
        )
    }

    // 额外输入：节拍表 / 时长 / 调参 / 强度档。
    LaunchedEffect(beatsMs, downbeatsMs, durationMs, tuning, intensityKey) {
        view.setExtras(
            beatsMs = beatsMs,
            downbeatsMs = downbeatsMs,
            durationMs = durationMs,
            tuning = tuning,
            intensityKey = intensityKey,
        )
    }

    // 歌词快照：seed 用 songKey（切歌的原子 id），lines 用解析后的行。
    LaunchedEffect(songKey, lyrics) {
        view.setEngineInput(
            DioramaEngine.Input(
                seed = songKey.ifEmpty { "diorama" },
                lines = lyrics?.lines ?: emptyList(),
            ),
        )
    }

    // 播放位置 / 播放态：只写 volatile，不重组。
    LaunchedEffect(positionMs, playing, audioClock) {
        view.audioClock = audioClock
        view.update(positionMs, playing)
    }

    // 实时频谱：snapshotFlow 收集 State，逐帧推给 GL 线程。
    if (realtime != null) {
        LaunchedEffect(realtime) {
            androidx.compose.runtime.snapshotFlow { realtime.value }
                .distinctUntilChanged()
                .collect { frame -> view.setAudio(frame) }
        }
    }

    GlRenderLifecycle(view)

    DisposableEffect(view) {
        onDispose { view.release() }
    }

    AndroidView(
        factory = { view },
        update = { /* 所有更新走上面的 LaunchedEffect → volatile 输入 */ },
        onRelease = { it.release() },
        modifier = modifier.fillMaxSize(),
    )
}

/** Compose Color → 0xRRGGBB（Alpha 丢弃；Rgb.fromHex 按 sRGB 解释）。 */
private fun colorToHex(color: Color): Long {
    val argb = color.toArgb()
    return (argb.toLong() and 0x00FFFFFFL)
}

