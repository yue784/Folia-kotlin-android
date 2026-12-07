package dev.folia.engine

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.DefaultRenderersFactory

/**
 * 把 [FoliaDspAudioProcessor] 接入 ExoPlayer 的音频输出链。
 *
 * ExoPlayer 默认在 `DefaultAudioSink` 里把解码后的 PCM 直接写 AudioTrack；
 * 这里覆写 [buildAudioSink]，在写 AudioTrack 之前插入我们的十节调音处理器。
 * 强制 float 输出（`setEnableFloatOutput(true)`）是为了让 DSP 以浮点精度处理，
 * 避免在链路中被提前量化成 16-bit。
 */
@UnstableApi
internal class FoliaRenderersFactory(
    context: Context,
    private val dsp: FoliaDspAudioProcessor,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(dsp))
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}
