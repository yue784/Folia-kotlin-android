package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** 用户图片池在镜头里的放置（上游 `temperaImageLayer.ts`）。 */
data class TemperaImagePlacement(
    val x: Double,
    val y: Double,
    val scale: Double,
    val rotation: Double,
    val opacity: Double,
    val flip: Boolean,
)

/** 图片层某一帧的变换（统一缩放与翻转由 `uniformScale`/`flip` 决定，烘焙模糊时另行处理）。 */
data class TemperaImageLayerFrame(
    val x: Double,
    val y: Double,
    val alpha: Double,
    val visible: Boolean,
)

/**
 * 一个镜头选中的图片及其逐帧推进（上游 `buildTemperaImageLayer` 的纯数据部分）。
 * 贴图解码、渲染、景深模糊烘焙由渲染层处理。
 */
class TemperaImageLayerView internal constructor(
    val depthBack: Boolean,
    val chosenId: String?,
    val rotation: Double,
    val uniform: Double,
    val flip: Boolean,
    private val seed: Long,
    private val flowX: Double,
    private val flowY: Double,
    private val carry: Double,
    private val width: Double,
    private val height: Double,
    private val textureHeight: Double,
    private var image: TemperaLayerImage?,
) {
    var baseX: Double = 0.0
        private set
    var baseY: Double = 0.0
        private set
    var baseAlpha: Double = 1.0
        private set
    var placementRotation: Double = rotation
        private set
    var placementUniform: Double = uniform
        private set
    var placementFlip: Boolean = flip
        private set

    /** 解析后的当前摆放（供渲染层取缩放/翻转/旋转）。 */
    var placement: TemperaImagePlacement? = null
        private set

    private val creepScale: Double = 0.6 + TemperaRandom.hash01(seed, 8, 283) * 0.8

    init {
        if (image != null) {
            applyPlacement(image!!)
        }
    }

    private fun applyPlacement(image: TemperaLayerImage) {
        val resolved = TemperaImageLayer.resolvePlacement(image, seed)
        placement = resolved
        val uniformScale = if (textureHeight > 0) (height * resolved.scale) / textureHeight else 1.0
        placementRotation = resolved.rotation
        placementUniform = uniformScale
        placementFlip = resolved.flip
        baseX = resolved.x * width
        baseY = resolved.y * height
        baseAlpha = resolved.opacity
    }

    /** 池子里的摆放参数变了（拖动滑块）时原地重算，不重建场景。 */
    fun applyPool(pool: List<TemperaLayerImage>) {
        val next = pool.firstOrNull { it.id == chosenId } ?: return
        image = next
        applyPlacement(next)
    }

    fun resolveFrame(time: Double, shotStart: Double, shotEnd: Double, lyricEnd: Double? = null): TemperaImageLayerFrame {
        if (image == null) return TemperaImageLayerFrame(0.0, 0.0, 0.0, false)
        val duration = max(shotEnd - shotStart, 0.2)
        val paceDuration = max((lyricEnd ?: shotEnd) - shotStart, 0.2)
        val progress = TemperaEasing.clamp01((time - shotStart) / duration)
        // 图片比图形项慢一点蠕动，读作纵深而不是整幅画面一起滑。
        val creep = TemperaEasing.easeInOut(progress) * carry * 0.35 * creepScale
        val enter = TemperaEasing.easyEnter((time - shotStart - paceDuration * 0.1) / (paceDuration * 0.5))
        return TemperaImageLayerFrame(
            x = baseX + flowX * creep,
            y = baseY + flowY * creep,
            alpha = baseAlpha * enter,
            visible = enter > 0.001,
        )
    }
}

/** 构建图片层（上游 `buildTemperaImageLayer` 的选图与初始摆放）。 */
object TemperaImageLayer {

    private val ALIGN_BANDS = mapOf(
        TemperaLayerImageAlign.LEFT to (0.14 to 0.32),
        TemperaLayerImageAlign.CENTER to (0.4 to 0.6),
        TemperaLayerImageAlign.RIGHT to (0.68 to 0.86),
        TemperaLayerImageAlign.FREE to (0.12 to 0.88),
    )

    private val VERTICAL_ALIGN_BANDS = mapOf(
        TemperaLayerImageVerticalAlign.TOP to (0.14 to 0.32),
        TemperaLayerImageVerticalAlign.CENTER to (0.4 to 0.6),
        TemperaLayerImageVerticalAlign.BOTTOM to (0.68 to 0.86),
        TemperaLayerImageVerticalAlign.FREE to (0.12 to 0.88),
    )

    /** 由种子决定一张图在一个镜头里的落点，任何一次 seek 都重绘同一帧。 */
    fun resolvePlacement(image: TemperaLayerImage, seed: Long): TemperaImagePlacement {
        val horizontal = ALIGN_BANDS[image.align] ?: ALIGN_BANDS.getValue(TemperaLayerImageAlign.FREE)
        val vertical = VERTICAL_ALIGN_BANDS[image.verticalAlign] ?: VERTICAL_ALIGN_BANDS.getValue(TemperaLayerImageVerticalAlign.BOTTOM)
        return TemperaImagePlacement(
            x = horizontal.first + (horizontal.second - horizontal.first) * TemperaRandom.hash01(seed, 1, 251),
            y = vertical.first + (vertical.second - vertical.first) * TemperaRandom.hash01(seed, 2, 257),
            scale = image.scale.toDouble() * (0.9 + TemperaRandom.hash01(seed, 3, 263) * 0.2),
            rotation = (TemperaRandom.hash01(seed, 4, 269) - 0.5) * 0.08,
            opacity = image.opacity.toDouble(),
            flip = TemperaRandom.hash01(seed, 5, 271) > 0.5,
        )
    }

    /** 为镜头挑一张图，或一张都不挑；`previousId` 避免相邻镜头重复同一张。 */
    fun resolveShotImage(
        pool: List<TemperaLayerImage>,
        frequency: Double,
        seed: Long,
        previousId: String?,
    ): TemperaLayerImage? {
        if (pool.isEmpty()) return null
        if (TemperaRandom.hash01(seed, 6, 277) >= TemperaEasing.clamp01(frequency)) return null
        val start = (floor(TemperaRandom.hash01(seed, 7, 281) * pool.size).toInt() % pool.size + pool.size) % pool.size
        for (offset in pool.indices) {
            val candidate = pool[(start + offset) % pool.size]
            if (candidate.id != previousId) return candidate
        }
        return pool[start]
    }

    /**
     * 构建某个镜头的图片层。`textureHeightOf` 返回 null 表示贴图尚未就绪/缺失，
     * 此时层为空但 `chosenId` 仍记录选中项（下一镜仍会避开它）。
     */
    fun build(
        pool: List<TemperaLayerImage>,
        frequency: Double,
        depth: TemperaLayerImageDepth,
        width: Double,
        height: Double,
        seed: Long,
        flowAngle: Double,
        previousId: String?,
        textureHeightOf: (String) -> Double?,
    ): TemperaImageLayerView {
        val flowX = cos(flowAngle)
        val flowY = sin(flowAngle)
        val carry = max(width, height) * 0.09
        val chosen = resolveShotImage(pool, frequency, seed, previousId)
        val textureHeight = chosen?.let { textureHeightOf(it.id) }
        if (chosen == null || textureHeight == null) {
            return TemperaImageLayerView(
                depthBack = depth == TemperaLayerImageDepth.BACK,
                chosenId = chosen?.id,
                rotation = 0.0,
                uniform = 1.0,
                flip = false,
                seed = seed,
                flowX = flowX,
                flowY = flowY,
                carry = carry,
                width = width,
                height = height,
                textureHeight = textureHeight ?: 0.0,
                image = null,
            )
        }
        val placement = resolvePlacement(chosen, seed)
        val uniform = if (textureHeight > 0) (height * placement.scale) / textureHeight else 1.0
        return TemperaImageLayerView(
            depthBack = depth == TemperaLayerImageDepth.BACK,
            chosenId = chosen.id,
            rotation = placement.rotation,
            uniform = uniform,
            flip = placement.flip,
            seed = seed,
            flowX = flowX,
            flowY = flowY,
            carry = carry,
            width = width,
            height = height,
            textureHeight = textureHeight,
            image = chosen,
        )
    }
}
