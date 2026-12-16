package dev.folia.domain.lyrics.hanabi

import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 花火画质档（上游 `hanabiTuning.ts` 的 `HanabiQualityProfile` / `HANABI_QUALITY_PROFILES` 与
 * `resolveHanabiGlowQuality` 的 Kotlin 移植）。
 *
 * 画质档只动开销最大、又最不怕软的那一块：每个镜头烟花层上的辉光（离屏画一遍烟花，
 * 再走一条整条降采样链）。烟花本来就是柔光，降分辨率几乎看不出来；字、色块、拼贴和
 * 全屏辉光仍按满分辨率合成，歌词保持清晰。
 */
data class HanabiQualityProfile(
    /** 烟花辉光相对渲染分辨率的倍率（按轴）；像素数是它的平方。 */
    val glowScale: Double,
    /** 环境粒子（星点、火星、远方小烟花）数量倍率（乘在用户设置上）。 */
    val ambientScale: Double,
)

/** 烟花辉光 filter 的画质参数（上游 `HanabiGlowQuality`）。 */
data class HanabiGlowQuality(
    /** filter 分辨率相对渲染分辨率的倍率；null / 1.0 = 跟渲染分辨率（满画质）。 */
    val scale: Double,
    /** 相对满画质少降几级（分辨率降了 2^k 倍就少 k 级，辉光宽度不变）。 */
    val levelDrop: Int,
)

object HanabiQuality {

    /** 屏幕密度最多按 2 倍算：烟花是成千上万的小精灵，3 倍屏上满分辨率只换来更贵的填充。 */
    const val MAX_BASE_RESOLUTION = 2.0

    /** 允许一次纹理池吸附降多少分辨率（上游 `TEXTURE_POOL_MAX_RESOLUTION_DROP`）。 */
    const val TEXTURE_POOL_MAX_RESOLUTION_DROP = 0.25

    /** 满画质的基础降采样级数（上游 `mg/glow.ts` 的 `BASE.levels`）。 */
    const val GLOW_BASE_LEVELS = 5

    val PROFILES: Map<HanabiRenderQuality, HanabiQualityProfile> = mapOf(
        // full：与屏幕同分辨率（默认，画面与没有画质档时完全一样）。
        HanabiRenderQuality.FULL to HanabiQualityProfile(glowScale = 1.0, ambientScale = 1.0),
        // balanced：烟花辉光每轴 0.7（像素约 49%），辉光少降一级，宽度不变。
        HanabiRenderQuality.BALANCED to HanabiQualityProfile(glowScale = 0.7, ambientScale = 1.0),
        // low（省电）：烟花辉光每轴 0.5（像素 25%），环境粒子 ×0.6。
        HanabiRenderQuality.LOW to HanabiQualityProfile(glowScale = 0.5, ambientScale = 0.6),
    )

    fun profile(quality: HanabiRenderQuality): HanabiQualityProfile =
        PROFILES[quality] ?: PROFILES.getValue(HanabiRenderQuality.FULL)

    /** 环境粒子数量倍率：直接乘在用户设置上。 */
    fun ambientScale(quality: HanabiRenderQuality): Double = profile(quality).ambientScale

    /** `resolveHanabiBaseResolution(dpr)`：屏幕密度最多按 2 倍算。 */
    fun resolveBaseResolution(devicePixelRatio: Double): Double {
        val dpr = if (devicePixelRatio.isFinite() && devicePixelRatio > 0.0) devicePixelRatio else 1.0
        return min(MAX_BASE_RESOLUTION, max(1.0, dpr))
    }

    /** Pixi `nextPow2`：32 位无符号位运算语义（纹理池尺寸远小于 2^31）。 */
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
    fun texturePoolAxis(size: Double, resolution: Double): Int =
        nextPow2(ceil(size * resolution - 1e-6).toInt())

    private fun stepDownCandidate(size: Double, resolution: Double): Double? {
        val bucket = texturePoolAxis(size, resolution)
        if (bucket < 2) return null
        return (bucket / 2.0) / size
    }

    /** `snapResolutionToTexturePool`：在允许降幅内降一档纹理池。 */
    fun snapResolutionToTexturePool(
        width: Double,
        height: Double,
        resolution: Double,
        maxDrop: Double = TEXTURE_POOL_MAX_RESOLUTION_DROP,
    ): Double {
        if (!(width.isFinite() && height.isFinite() && resolution.isFinite()) ||
            width <= 0.0 || height <= 0.0 || resolution <= 0.0
        ) {
            return resolution
        }
        val lowest = resolution * (1.0 - min(max(maxDrop, 0.0), 1.0))
        val candidates = listOfNotNull(
            stepDownCandidate(width, resolution),
            stepDownCandidate(height, resolution),
        ).filter { it > 0.0 && it < resolution && it >= lowest }

        var best = resolution
        var bestArea = texturePoolAxis(width, resolution).toLong() *
            texturePoolAxis(height, resolution).toLong()
        for (candidate in candidates) {
            val area = texturePoolAxis(width, candidate).toLong() *
                texturePoolAxis(height, candidate).toLong()
            if (area >= bestArea) continue
            bestArea = area
            best = candidate
        }
        return best
    }

    /** `resolveHanabiGlowResolution`：降档时把渲染分辨率乘倍率，再按纹理池的 2 的幂分桶往下吸附。 */
    fun resolveGlowResolution(
        width: Double,
        height: Double,
        renderResolution: Double,
        quality: HanabiRenderQuality,
    ): Double {
        val glowScale = profile(quality).glowScale
        if (glowScale >= 1.0) return renderResolution
        return snapResolutionToTexturePool(width, height, renderResolution * glowScale)
    }

    /** 输入已经降了 2^k 倍，bloom 就少降 k 级。 */
    fun resolveGlowLevelDrop(renderResolution: Double, glowResolution: Double): Int {
        if (!(glowResolution > 0.0) || !(glowResolution < renderResolution)) return 0
        return max(0, log2(renderResolution / glowResolution).roundToInt())
    }

    /** `resolveHanabiGlowQuality`：辉光链的分辨率倍率与少降级数。 */
    fun resolveGlowQuality(
        width: Double,
        height: Double,
        renderResolution: Double,
        quality: HanabiRenderQuality,
    ): HanabiGlowQuality {
        val resolution = resolveGlowResolution(width, height, renderResolution, quality)
        val drop = resolveGlowLevelDrop(renderResolution, resolution)
        return HanabiGlowQuality(
            scale = if (resolution < renderResolution) resolution / renderResolution else 1.0,
            levelDrop = drop,
        )
    }

    /** 实际使用的降采样级数：满画质 5 级，按 levelDrop 减，最少 1 级。 */
    fun glowLevels(levelDrop: Int, base: Int = GLOW_BASE_LEVELS): Int = max(1, base - levelDrop)
}
