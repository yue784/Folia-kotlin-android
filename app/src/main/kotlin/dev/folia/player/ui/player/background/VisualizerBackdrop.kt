package dev.folia.player.ui.player.background

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.UrlBackgroundItem
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.player.monet.rememberCustomBackground
import dev.folia.player.ui.theme.FoliaColors

/**
 * 播放页 / 主题乐园预览的统一背景宿主（对应上游 `VisualizerBackdrop` 的 `render` 分派）：
 * 按 [BackgroundPreferences.mode] 选四种背景之一：
 *
 * - `common`（默认）：通用几何 + 可选封面流体；
 * - `monet`：莫奈烘焙背景（来源、布局、漂移、洗色）；
 * - `url`：嵌入网页背景；
 * - `sora`：星空着色器（可切「完全空白」）。
 *
 * 调用方负责在播放页透明背景开启、或样式自身不挂背景（STILL / TUNE）时不调用本组件。
 */
@Composable
fun VisualizerBackdrop(
    preferences: BackgroundPreferences,
    visuals: MonetVisuals,
    soraTuning: SoraBackgroundTuning,
    urlItems: List<UrlBackgroundItem>,
    urlSelectedId: String?,
    colors: FoliaColors,
    isDaylight: Boolean,
    cover: ImageBitmap?,
    frames: State<RealtimeFrame>?,
    songKey: String?,
    lyricsIcons: List<String>,
    staticMode: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when (preferences.mode) {
            BackgroundMode.COMMON -> {
                CommonBackground(
                    colors = colors,
                    preferences = preferences.copy(
                        disableGeometricBackground = preferences.disableGeometricBackground || staticMode,
                    ),
                    cover = cover,
                    frames = frames,
                    // 上游 seed = currentSongId ?? 'geometry-' + visualizerMode。
                    seed = if (staticMode) null else (songKey?.takeIf { it.isNotBlank() } ?: "geometry-common"),
                    paused = paused,
                    lyricsIcons = lyricsIcons,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BackgroundMode.MONET -> {
                val uploadedImage = rememberCustomBackground(visuals.customBackgroundUri)
                MonetBackdrop(
                    cover = cover,
                    colors = colors,
                    visuals = visuals,
                    frames = frames,
                    customImage = uploadedImage,
                    isDaylight = isDaylight,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BackgroundMode.URL -> {
                UrlBackgroundLayer(
                    items = urlItems,
                    selectedId = urlSelectedId,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BackgroundMode.SORA -> {
                SoraBackground(
                    colors = colors,
                    isDaylight = isDaylight,
                    blank = soraTuning.blank,
                    paused = paused || staticMode,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
