package dev.folia.player.ui.player.lyric.tune

import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 调谐（上游 `VisualizerTune`）的 Compose 入口：把播放页状态转成 GL 线程输入。
 *
 * 字号沿用全局「字号」滑杆（`visuals.fontScale`，默认 1.2）；上游调谐按
 * `clamp(lyricsFontScale, 0.65, 1.35)` 夹取，超过 1.35 后不再变大（默认值差异已登记）。
 * 顶部和声预留：本端尚无和声字幕实现，`reserveTop` 传 0。
 */
@Composable
fun TuneLyrics(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
    visuals: MonetVisuals,
    styleSettings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    wordColors: List<WordColor> = emptyList(),
    songKey: String = "",
    fontWeight: Int? = null,
    transparentBackground: Boolean = false,
    beatsMs: List<Long> = emptyList(),
    downbeatsMs: List<Long> = emptyList(),
    realtime: State<RealtimeFrame>? = null,
    /** 智能动感「演员踩点」（tune.actorBeat）效果强度 0..2，0 表示关闭。 */
    beatStrength: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = remember { TuneView(context) }

    val tuning = remember(styleSettings) { styleSettings.toTuneTuning() }
    val paperCss = colorToCss(colors.background)
    val inkCss = colorToCss(colors.primary)

    LaunchedEffect(
        paperCss, inkCss, wordColors, fontWeight, visuals.fontScale,
        tuning, intensity, transparentBackground, beatStrength,
    ) {
        view.setStyleConfig(
            TuneView.StyleConfig(
                paperCss = paperCss,
                inkCss = inkCss,
                wordColors = wordColors,
                themeWeight = fontWeight,
                lyricsFontScale = visuals.fontScale.toDouble(),
                character = tuning.character,
                scene = tuning.scene,
                keywordColors = tuning.keywordColors,
                beatStrength = beatStrength,
                calm = intensity == AnimationIntensity.CALM,
                transparent = transparentBackground,
            ),
        )
    }

    LaunchedEffect(songKey, lyrics) {
        view.setSong(TuneView.SongInput(songKey.ifEmpty { "tune" }, lyrics?.lines ?: emptyList()))
    }

    LaunchedEffect(positionMs, playing, audioClock) {
        view.audioClock = audioClock
        view.update(positionMs, playing)
    }

    LaunchedEffect(beatsMs, downbeatsMs) {
        view.setExtras(beatsMs, downbeatsMs)
    }

    if (realtime != null) {
        LaunchedEffect(realtime) {
            snapshotFlow { realtime.value }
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

private fun colorToCss(color: Color): String {
    val argb = color.toArgb()
    return "#%06x".format(argb and 0x00FFFFFF)
}
