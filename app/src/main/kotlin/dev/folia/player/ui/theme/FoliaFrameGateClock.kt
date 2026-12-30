package dev.folia.player.ui.theme

import androidx.compose.runtime.MonotonicFrameClock
import dev.folia.domain.settings.MotionSettingsKeys

/**
 * 全局动效帧率闸门，对齐 `chthollyphile/folia-major` 的 `frameRateLimiter.ts`。
 *
 * 上游包装 `window.requestAnimationFrame`；Android/Compose 的对应注入点是
 * `MonotonicFrameClock`——通过 `View.createLifecycleAwareWindowRecomposer` 把它装进
 * 根 `Recomposer`，全站 `animate*AsState` / `Animatable` / `AnimatedVisibility` 以及
 * 重组帧都会经过这里，因此这是一道**真正的全局帧率限制**，而不是只限播放页或歌词层。
 *
 * 帧率运行时可改：设置变化时调用 [setMaxFps]，不需要重建 Composition。
 * 同一放行帧内所有等待者共享同一个 `frameTimeNanos` 并一起通过，避免多个动画互相错帧
 * （对应上游 `processNativeFrame` 一次 flush 全部 RAF 回调）。
 */
class FoliaFrameGateClock(
    private val delegate: MonotonicFrameClock,
    maxFps: Int? = null,
) : MonotonicFrameClock {

    @Volatile
    private var minIntervalNanos: Long = 0L

    @Volatile
    private var lastAllowedFrameNanos: Long = Long.MIN_VALUE

    init {
        setMaxFps(maxFps)
    }

    /** `null` 或 `<= 0` 表示不限制（默认，对齐上游 `off`）。 */
    fun setMaxFps(fps: Int?) {
        minIntervalNanos = if (fps == null || fps <= 0) 0L else 1_000_000_000L / fps
    }

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        while (true) {
            val result: Any? = delegate.withFrameNanos { time ->
                val interval = minIntervalNanos
                val last = lastAllowedFrameNanos
                if (
                    interval > 0L &&
                    last != Long.MIN_VALUE &&
                    time - last < interval
                ) {
                    Skipped
                } else {
                    lastAllowedFrameNanos = time
                    onFrame(time)
                }
            }
            if (result !== Skipped) {
                @Suppress("UNCHECKED_CAST")
                return result as R
            }
        }
    }

    private object Skipped
}

/** 从设置表解析当前帧率上限：开关关闭或档位非法时返回 `null`（不限制）。 */
fun resolveFrameRateCap(values: Map<String, String>): Int? {
    if (values[MotionSettingsKeys.FRAME_RATE] != "true") return null
    return values[MotionSettingsKeys.FRAME_RATE_VALUE]?.toIntOrNull()
        ?.takeIf { it in MotionSettingsKeys.FRAME_RATE_OPTIONS }
}
