package dev.folia.domain.lyrics.tempera

import kotlin.math.min

/**
 * 场景级滤镜的解析规则（上游 `temperaSceneFilters.ts`）：
 * 后处理链的分辨率、转场模糊的分辨率与挂载阈值。
 */
object TemperaSceneFilters {

    /** 低于此强度转场模糊等于空 pass，应从场景上整只摘掉。 */
    const val BLUR_ACTIVE_STRENGTH = 0.01

    /** 压缩后的 pass 分辨率，永远不会高于画布本身。 */
    private fun compressedPassResolution(renderResolution: Double): Double = min(1.0, renderResolution)

    /**
     * 场景容器上每个滤镜运行的分辨率。
     * 返回 `null` 表示 `'inherit'`（继承画布实际分辨率）；开启压缩时钳到 ≤1 的固定值。
     */
    fun resolvePassResolution(tuning: TemperaTuning, renderResolution: Double): Double? =
        if (tuning.postProcessTextureCompression) compressedPassResolution(renderResolution) else null

    /** 转场模糊总在周围 pass 的一半分辨率上运行。 */
    fun resolveTransitionBlurResolution(tuning: TemperaTuning, renderResolution: Double): Double {
        val base = if (tuning.postProcessTextureCompression) compressedPassResolution(renderResolution) else renderResolution
        return base * 0.5
    }

    fun isTransitionBlurActive(strength: Double): Boolean = strength > BLUR_ACTIVE_STRENGTH
}
