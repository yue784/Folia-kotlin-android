package dev.folia.player.ui.player.lyric.tempera

import dev.folia.domain.lyrics.tempera.TemperaCreditsPoster
import dev.folia.domain.lyrics.tempera.TemperaDrawNode
import dev.folia.player.ui.player.lyric.tempera.TemperaGlyphAtlas

/** 渲染层的图片纹理（位图像素尺寸与 GL 纹理）。 */
internal class TemperaUploadedImage(val texture: Int, val width: Int, val height: Int)

/** 景深烘焙结果：纹理保持在自己的 RenderTarget 里，随场景销毁。 */
internal class TemperaBakedImage(
    val target: TemperaTarget,
    val widthLogical: Double,
    val heightLogical: Double,
    val anchorX: Double,
    val anchorY: Double,
) {
    val texture: Int get() = target.texture
    fun release() = target.release()
}

/** 一个镜头的 GPU 侧附加状态：水印/图片的景深烘焙缓存。 */
internal class TemperaShotGpu(val view: TemperaShotView) {
    var bakedWatermark: TemperaBakedImage? = null
    var bakedImage: TemperaBakedImage? = null
    var bakedImageKey: String = ""

    fun release() {
        bakedWatermark?.release()
        bakedWatermark = null
        bakedImage?.release()
        bakedImage = null
        bakedImageKey = ""
    }
}

/** 一个段落场景（GPU 侧）：纯数据 + 每镜头的烘焙状态。 */
internal class TemperaGpuScene(
    val data: TemperaSceneData,
    val paperWash: TemperaDrawNode,
    val shots: List<TemperaShotGpu>,
    /** 场景构建时的景深参数（烘焙模糊半径与分辨率冻结在场景上，与上游一致）。 */
    val depthOfFieldAtBuild: Double,
    val bakeActive: Boolean,
    val buildRenderResolution: Double,
    val buildWidth: Double,
) {
    var activeShotIndex: Int = -1

    fun release() {
        shots.forEach { it.release() }
    }
}

/** 可按需重建尺寸的离屏目标。 */
internal class TemperaManagedTarget(private val stencil: Boolean) {
    var width: Int = 0
        private set
    var height: Int = 0
        private set
    var target: TemperaTarget? = null
        private set

    fun ensure(w: Int, h: Int): TemperaTarget {
        val cw = maxOf(1, w)
        val ch = maxOf(1, h)
        val current = target
        if (current != null && width == cw && height == ch) return current
        current?.release()
        val created = TemperaTarget(cw, ch, stencil)
        target = created
        width = cw
        height = ch
        return created
    }

    fun release() {
        target?.release()
        target = null
        width = 0
        height = 0
    }
}

internal class TemperaSongCtx(val seed: String, val prepared: TemperaPrepared)

internal class TemperaPendingSwap(val song: TemperaSongCtx) {
    var prepared: Boolean = false
    var staged: TemperaGpuScene? = null
    var stagedIndex: Int = -1
    var stagedCredits: TemperaCreditsPoster? = null
    var stagedCreditsPalette: dev.folia.domain.lyrics.tempera.TemperaPalette? = null
}
