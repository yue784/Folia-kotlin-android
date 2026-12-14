package dev.folia.player.ui.player.lyric.tempera

import dev.folia.domain.lyrics.tempera.TemperaInkNoise
import java.util.concurrent.atomic.AtomicReference

/**
 * 墨染噪声纹理（4 张 512×320 的 16 位场）后台生成缓存。
 *
 * 上游在第一帧开启效果后按空闲时段逐块生成 canvas；这里改为后台线程一次生成，
 * 未就绪前效果不显示（与上游 `ensureMesh` 在 4 张都就绪前返回 false 一致）。
 */
object TemperaInkNoiseCache {

    private val lock = Any()
    private var started = false
    private val texturesRef = AtomicReference<Array<IntArray>?>(null)

    fun start() {
        synchronized(lock) {
            if (started) return
            started = true
        }
        val thread = Thread({
            val built = Array(TemperaInkNoise.TEXTURE_COUNT) { index ->
                TemperaInkNoise.buildTexture(index)
            }
            texturesRef.set(built)
        }, "tempera-ink-noise")
        thread.isDaemon = true
        thread.priority = Thread.MIN_PRIORITY + 1
        thread.start()
    }

    /** 全部 4 张就绪时返回纹理字节数组（ARGB 像素），未就绪返回 null。 */
    fun textures(): Array<IntArray>? = texturesRef.get()
}
