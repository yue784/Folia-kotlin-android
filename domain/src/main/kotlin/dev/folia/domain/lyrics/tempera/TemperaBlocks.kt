package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 构图绘制选项（上游 `TemperaBlockOptions`，delay/span 是镜头时长的分数）。 */
data class TemperaBlockOptions(
    val alpha: Double = 1.0,
    val enterDX: Double = 0.0,
    val enterDY: Double = 0.0,
    val delay: Double = 0.0,
    val span: Double = 0.45,
    /** 落地后的缓慢确定性浮动；替代旧音频脉冲。 */
    val drift: Boolean = false,
    /** 从 pivot 水平张开（排线密度揭示）。 */
    val grow: Boolean = false,
)

/** 构图绘制契约（上游 `TemperaCompositionContext`）。 */
class TemperaCompositionContext(
    val kind: TemperaShotKind,
    val palette: TemperaPalette,
    val decor: TemperaDecorSpec,
    val width: Double,
    val height: Double,
    val seed: Long,
    val showDecor: Boolean,
    /** 所有满幅图形都必须伸出视口这么多（构图整段沿流向滑动）。 */
    val bleed: Double,
    val flowAngle: Double,
    /** 仅渐变色彩模式非空；色阶填充变成四色色带。 */
    val gradient: TemperaGradient?,
    private val itemsOut: MutableList<TemperaBlockItem>,
    private val groupsOut: MutableList<TemperaGroupTransform>,
) {
    /** 顶层容器子节点顺序：上游 createGroup / 非分组 add 都会立即 addChild 到容器。 */
    private var containerOrder = 0
    private val groupChildOrder = HashMap<TemperaGroupTransform, Int>()
    val flowX: Double get() = cos(flowAngle)
    val flowY: Double get() = sin(flowAngle)

    /** 与上游常量一致：每项错峰距离（主体交接位移由镜头容器承担）。 */
    private val carry: Double = max(width, height) * 0.09

    fun createGroup(rotation: Double, x: Double, y: Double): TemperaGroupTransform {
        val group = TemperaGroupTransform(rotation, x, y, containerOrder++)
        groupsOut += group
        return group
    }

    fun add(
        node: TemperaDrawNode,
        options: TemperaBlockOptions = TemperaBlockOptions(),
        parent: TemperaGroupTransform? = null,
    ) {
        val order = if (parent == null) {
            containerOrder++
        } else {
            val next = groupChildOrder[parent] ?: 0
            groupChildOrder[parent] = next + 1
            next
        }
        itemsOut += TemperaBlockItem(
            node = node,
            baseX = node.positionX,
            baseY = node.positionY,
            baseAlpha = options.alpha,
            enterDX = options.enterDX,
            enterDY = options.enterDY,
            delayFraction = options.delay,
            spanFraction = options.span,
            drift = options.drift,
            driftPhase = TemperaRandom.hash01(seed, itemsOut.size, 173) * Math.PI * 2,
            grow = options.grow,
            group = parent,
            order = order,
        )
    }

    internal fun carry(): Double = carry
}

data class TemperaBlockItem(
    val node: TemperaDrawNode,
    val baseX: Double,
    val baseY: Double,
    val baseAlpha: Double,
    val enterDX: Double,
    val enterDY: Double,
    /** 镜头时长的分数，update 时换算成秒。 */
    val delayFraction: Double,
    val spanFraction: Double,
    val drift: Boolean,
    val driftPhase: Double,
    val grow: Boolean,
    val group: TemperaGroupTransform? = null,
    /** 非分组项为顶层容器子节点下标；分组项为组内子节点下标。 */
    val order: Int = 0,
)

/** 一个图形项某一帧的变换（上游 `temperaBlocks.ts` updateTime 写进 node 的量）。 */
data class TemperaBlockFrame(
    val x: Double,
    val y: Double,
    val scaleX: Double,
    val scaleY: Double,
    val rotation: Double,
    val alpha: Double,
    val visible: Boolean,
)

/**
 * 每个镜头的网点 MG 层（上游 `temperaBlocks.ts`）：
 * 只按绝对时间驱动图形项的入场/漂移/生长；没有退场斜坡（退场由镜头容器整体滑出）。
 */
class TemperaBlocksView internal constructor(
    val items: List<TemperaBlockItem>,
    val groups: List<TemperaGroupTransform>,
    private val flowX: Double,
    private val flowY: Double,
    private val carry: Double,
) {
    /** 对应上游 `updateTime(time, shotStart, shotEnd, lyricEnd)`，返回每项的帧。 */
    fun resolveFrames(
        time: Double,
        shotStart: Double,
        shotEnd: Double,
        lyricEnd: Double? = null,
    ): List<TemperaBlockFrame> {
        val duration = max(shotEnd - shotStart, 0.2)
        val paceDuration = max((lyricEnd ?: shotEnd) - shotStart, 0.2)
        val progress = TemperaEasing.clamp01((time - shotStart) / duration)
        // 沿流向的稳定慢爬：镜头也走同一轴，下一个构图到达时画面始终在动。
        val creep = TemperaEasing.easeInOut(progress) * carry * 0.35
        val budget = max(0.5, paceDuration)

        return items.map { item ->
            val rawDelay = TemperaMotion.resolveShotPacedDuration(paceDuration, item.delayFraction, 0.0, 1.4)
            val rawSpan = TemperaMotion.resolveShotPacedDuration(paceDuration, item.spanFraction, 0.7, 2.6)
            // 短镜头压缩整个错峰，而不是丢掉迟到的项。
            val compress = min(1.0, budget / (rawDelay + rawSpan))
            val delay = rawDelay * compress
            val span = rawSpan * compress
            val enter = TemperaEasing.easyEnter((time - shotStart - delay) / span)
            val alpha = item.baseAlpha * enter
            val visible = enter > 0.001
            val behind = (1 - enter) * carry - creep
            val x = item.baseX + item.enterDX * (1 - enter) - flowX * behind
            val y = item.baseY + item.enterDY * (1 - enter) - flowY * behind
            var scaleX = 1.0
            var scaleY = 1.0
            var rotation = 0.0
            if (item.drift || item.grow) {
                val float = if (item.drift) 1 + sin(time * 0.5 + item.driftPhase) * 0.02 else 1.0
                scaleX = if (item.grow) max(0.0001, enter) * float else float
                scaleY = float
                if (item.drift) rotation = sin(time * 0.33 + item.driftPhase) * 0.012
            }
            TemperaBlockFrame(
                x = x,
                y = y,
                scaleX = scaleX,
                scaleY = scaleY,
                rotation = rotation,
                alpha = alpha,
                visible = visible,
            )
        }
    }
}

/** 构建镜头图形层（上游 `buildTemperaBlocks`）。 */
object TemperaBlocks {

    fun build(
        kind: TemperaShotKind,
        decor: TemperaDecorSpec,
        palette: TemperaPalette,
        width: Double,
        height: Double,
        seed: Long,
        showDecor: Boolean,
        flowAngle: Double,
    ): TemperaBlocksView {
        val items = ArrayList<TemperaBlockItem>()
        val groups = ArrayList<TemperaGroupTransform>()
        val carry = max(width, height) * 0.09
        val gradient = palette.gradient?.let { ramp ->
            TemperaGradient(ramp, TemperaRandom.hash01(seed, 3, 197) * Math.PI * 2)
        }
        val context = TemperaCompositionContext(
            kind = kind,
            palette = palette,
            decor = decor,
            width = width,
            height = height,
            seed = seed,
            showDecor = showDecor,
            bleed = carry + max(width, height) * 0.08,
            flowAngle = flowAngle,
            gradient = gradient,
            itemsOut = items,
            groupsOut = groups,
        )
        TemperaCompositionRegistry.draw(context)
        return TemperaBlocksView(
            items = items,
            groups = groups,
            flowX = cos(flowAngle),
            flowY = sin(flowAngle),
            carry = carry,
        )
    }
}
