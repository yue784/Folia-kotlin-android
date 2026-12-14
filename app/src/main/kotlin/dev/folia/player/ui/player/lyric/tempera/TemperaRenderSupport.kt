package dev.folia.player.ui.player.lyric.tempera

import dev.folia.domain.lyrics.tempera.TemperaTuning
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * 凝彩渲染分辨率工具（上游 `lyricRenderQuality.ts` + `pixiTextureBudget.ts` 的纯函数转写）。
 *
 * 本端暂无全局「动画与性能」分辨率挡位，全局档位按默认（scale = 1）；样式自己的
 * `render.scale` 覆盖非 `global` 时生效。画布实际渲染倍率 = 纹理池吸附后的值。
 */
object TemperaRenderQuality {

    const val MAX_LYRIC_PIXEL_RATIO = 3.0
    const val TEXTURE_POOL_MAX_RESOLUTION_DROP = 0.25

    /** `resolveLyricPixelRatio`：base 为样式自己的像素密度，scale 为分辨率倍数。 */
    fun resolveLyricPixelRatio(base: Double, scale: Double, max: Double = MAX_LYRIC_PIXEL_RATIO): Double {
        val safeBase = if (base.isFinite() && base > 0.0) base else 1.0
        val ratio = safeBase * scale
        return if (scale > 1.0) max(safeBase, min(ratio, max)) else ratio
    }

    /** 样式覆盖里的 scale（`global`/非法值回落到 1）。 */
    fun resolveOverrideScale(override: String): Double = when (override) {
        "0.5" -> 0.5
        "0.75" -> 0.75
        "1", "1.0" -> 1.0
        "1.5" -> 1.5
        "2", "2.0" -> 2.0
        else -> 1.0
    }

    /** Pixi `nextPow2`（32 位无符号位运算语义；纹理池尺寸远小于 2^31）。 */
    fun nextPow2(value: Int): Int {
        var v = value + if (value == 0) 1 else 0
        v -= 1
        v = v or (v ushr 1)
        v = v or (v ushr 2)
        v = v or (v ushr 4)
        v = v or (v ushr 8)
        v = v or (v ushr 16)
        return v + 1
    }

    /** Pixi 纹理池为一轴分配的桶尺寸（设备像素）。 */
    fun texturePoolAxis(cssSize: Double, resolution: Double): Int =
        nextPow2(ceil(cssSize * resolution - 1e-6).toInt())

    private fun stepDownCandidate(cssSize: Double, resolution: Double): Double? {
        val bucket = texturePoolAxis(cssSize, resolution)
        if (bucket < 2) return null
        return (bucket / 2.0) / cssSize
    }

    /** `snapResolutionToTexturePool`：在允许降幅内降一档纹理池。 */
    fun snapResolutionToTexturePool(
        cssWidth: Double,
        cssHeight: Double,
        resolution: Double,
        maxDrop: Double = TEXTURE_POOL_MAX_RESOLUTION_DROP,
    ): Double {
        if (!(cssWidth.isFinite() && cssHeight.isFinite() && resolution.isFinite()) ||
            cssWidth <= 0.0 || cssHeight <= 0.0 || resolution <= 0.0
        ) {
            return resolution
        }
        val lowest = resolution * (1.0 - min(max(maxDrop, 0.0), 1.0))
        val candidates = listOfNotNull(
            stepDownCandidate(cssWidth, resolution),
            stepDownCandidate(cssHeight, resolution),
        ).filter { it > 0.0 && it < resolution && it >= lowest }

        var best = resolution
        var bestArea = texturePoolAxis(cssWidth, resolution).toLong() *
            texturePoolAxis(cssHeight, resolution).toLong()
        for (candidate in candidates) {
            val area = texturePoolAxis(cssWidth, candidate).toLong() *
                texturePoolAxis(cssHeight, candidate).toLong()
            if (area >= bestArea) continue
            bestArea = area
            best = candidate
        }
        return best
    }

    /** 凝彩画布/滤镜实际使用的渲染倍率（`resolveTemperaRenderResolution`）。 */
    fun resolveTemperaRenderResolution(
        width: Double,
        height: Double,
        tuning: TemperaTuning,
        renderScale: Double,
    ): Double {
        val ratio = resolveLyricPixelRatio(tuning.textureResolution.toDouble(), renderScale)
        return snapResolutionToTexturePool(width, height, ratio)
    }
}
