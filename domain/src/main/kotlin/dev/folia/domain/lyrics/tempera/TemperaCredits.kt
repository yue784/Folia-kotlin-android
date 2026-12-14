package dev.folia.domain.lyrics.tempera

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** 片尾署名元数据（上游 `TemperaCreditsMetadata`）。 */
data class TemperaCreditsMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
)

/** 片尾淡入的逐帧参数（上游 `resolveTemperaCreditsFrame`）。 */
data class TemperaCreditsFrame(
    val active: Boolean,
    val lyricAlpha: Double,
    val posterAlpha: Double,
    val posterOffsetY: Double,
    val posterScale: Double,
)

/** 文本块（标题/副标题），由渲染层按 wrapWidth 折行、以中心锚点绘制在 (0, offsetY)。 */
data class TemperaTextBlock(
    val text: String,
    val fontSize: Double,
    val offsetY: Double,
    val alpha: Double,
    val wrapWidth: Double,
)

/** 海报项的内容：普通图形节点，或标题文本层。 */
sealed interface TemperaCreditsNode {
    data class Shape(val node: TemperaDrawNode) : TemperaCreditsNode
    data class Title(val title: TemperaTextBlock, val subtitle: TemperaTextBlock?) : TemperaCreditsNode
}

/** 海报里的一个动画项（与上游 CreditsItem 一致）。 */
data class TemperaCreditsItem(
    val node: TemperaCreditsNode,
    val baseX: Double,
    val baseY: Double,
    val baseAlpha: Double,
    val enterDX: Double,
    val enterDY: Double,
    val delay: Double,
    val driftX: Double,
    val driftY: Double,
    val grow: Double,
)

data class TemperaCreditsItemFrame(
    val x: Double,
    val y: Double,
    val scale: Double,
    val alpha: Double,
    val visible: Boolean,
)

data class TemperaCreditsOptions(
    val palette: TemperaPalette,
    val metadata: TemperaCreditsMetadata,
    val width: Double,
    val height: Double,
    val lyricsFontScale: Double,
    val showDecor: Boolean,
    val textInversion: Boolean,
    val fontFamily: String,
    val fontWeight: Int,
)

/** 片尾海报的纯数据模型（上游 `buildTemperaCreditsPoster`）。 */
class TemperaCreditsPoster internal constructor(
    val width: Double,
    val height: Double,
    val seed: Long,
    val gradient: TemperaGradient?,
    val ground: TemperaDrawNode,
    val items: List<TemperaCreditsItem>,
    val fontFamily: String,
    val fontWeight: Int,
    val titleFilter: TemperaDifferenceSpec?,
) {
    /** `elapsed` 为卡片开始后的秒数，出现前可为负。 */
    fun resolveItems(elapsed: Double): List<TemperaCreditsItemFrame> {
        val creep = creditsCreep(elapsed)
        return items.map { item ->
            val enter = TemperaEasing.easyEnter((elapsed - item.delay) / 1.1)
            TemperaCreditsItemFrame(
                x = item.baseX + item.enterDX * (1 - enter) + item.driftX * creep,
                y = item.baseY + item.enterDY * (1 - enter) + item.driftY * creep,
                scale = if (item.grow != 0.0) 1 + item.grow * creep else 1.0,
                alpha = item.baseAlpha * enter,
                visible = enter > 0.001,
            )
        }
    }

    companion object {
        /** 渐近：一直在动，永不跑远。 */
        fun creditsCreep(elapsed: Double): Double = 1 - exp(-max(0.0, elapsed) / 7.0)

        private const val CREDITS_DISC_COUNT = 3

        fun hasMetadata(metadata: TemperaCreditsMetadata): Boolean =
            !metadata.title.isNullOrBlank() || !metadata.artist.isNullOrBlank() || !metadata.album.isNullOrBlank()

        /**
         * 构建片尾海报。`measureTitleHeight` 返回标题按 wrapWidth 折行后的整块高度
         * （上游用 Pixi Text 的 `title.height` 计算副标题位置）。
         */
        fun build(
            options: TemperaCreditsOptions,
            measureTitleHeight: (text: String, fontSize: Double, wrapWidth: Double) -> Double,
        ): TemperaCreditsPoster {
            val palette = options.palette
            val metadata = options.metadata
            val width = options.width
            val height = options.height
            val seed = TemperaRandom.hash("${metadata.title ?: ""}|${metadata.artist ?: ""}")
            val diagonal = hypot(width, height)
            val bleed = diagonal * 0.25
            val halfWidth = width / 2
            val halfHeight = height / 2
            val flip = if (TemperaRandom.hash01(seed, 1, 229) > 0.5) 1.0 else -1.0
            val gradient = palette.gradient?.let {
                TemperaGradient(it, TemperaRandom.hash01(seed, 3, 197) * Math.PI * 2)
            }

            val items = ArrayList<TemperaCreditsItem>()

            fun addItem(
                node: TemperaCreditsNode,
                baseX: Double,
                baseY: Double,
                baseAlpha: Double = 1.0,
                enterDX: Double = 0.0,
                enterDY: Double = 0.0,
                delay: Double = 0.0,
                driftX: Double = 0.0,
                driftY: Double = 0.0,
                grow: Double = 0.0,
            ) {
                items += TemperaCreditsItem(
                    node = node,
                    baseX = baseX,
                    baseY = baseY,
                    baseAlpha = baseAlpha,
                    enterDX = enterDX,
                    enterDY = enterDY,
                    delay = delay,
                    driftX = driftX,
                    driftY = driftY,
                    grow = grow,
                )
            }

            fun addShape(
                node: TemperaDrawNode,
                baseAlpha: Double = 1.0,
                enterDX: Double = 0.0,
                enterDY: Double = 0.0,
                delay: Double = 0.0,
                driftX: Double = 0.0,
                driftY: Double = 0.0,
                grow: Double = 0.0,
            ) {
                addItem(
                    TemperaCreditsNode.Shape(node),
                    node.positionX,
                    node.positionY,
                    baseAlpha, enterDX, enterDY, delay, driftX, driftY, grow,
                )
            }

            val ground = TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-halfWidth - bleed, -halfHeight - bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                1.0,
                gradient,
            )

            // 块体沿色阶向上叠，最后一个入场的最亮，文字因此有真实的边界可跨。
            val tones = listOf(palette.tone2, palette.tone3, palette.tone4)
            val baseAngle = TemperaRandom.hash01(seed, 4, 241) * Math.PI * 2
            val hatchIndex = floor(TemperaRandom.hash01(seed, 5, 251) * CREDITS_DISC_COUNT).toInt() % CREDITS_DISC_COUNT

            for (index in 0 until CREDITS_DISC_COUNT) {
                val angle = baseAngle +
                    (index * Math.PI * 2) / CREDITS_DISC_COUNT +
                    (TemperaRandom.hash01(seed, index, 257) - 0.5) * 0.7
                val distance = diagonal * (0.58 + TemperaRandom.hash01(seed, index, 263) * 0.14)
                val radius = distance + diagonal * (0.06 + TemperaRandom.hash01(seed, index, 269) * 0.1)
                val polygon = TemperaGeometry.circlePolygon(0.0, 0.0, radius, 72)
                val cx = kotlin.math.cos(angle) * distance
                val cy = kotlin.math.sin(angle) * distance
                val delay = 0.08 + index * 0.16
                val enterDX = kotlin.math.cos(angle) * diagonal * 0.16
                val enterDY = kotlin.math.sin(angle) * diagonal * 0.16
                val driftX = -kotlin.math.cos(angle) * diagonal * 0.024
                val driftY = -kotlin.math.sin(angle) * diagonal * 0.024

                fun place(node: TemperaDrawNode, itemDelay: Double) {
                    val positioned = node.copy(positionX = cx, positionY = cy)
                    addShape(
                        positioned,
                        enterDX = enterDX,
                        enterDY = enterDY,
                        delay = itemDelay,
                        driftX = driftX,
                        driftY = driftY,
                    )
                }

                place(TemperaShapes.drawPolygonFill(polygon, tones[index], 1.0, gradient), delay)
                if (index == hatchIndex) {
                    place(
                        TemperaShapes.drawHatchFill(polygon, TemperaGeometry.buildHatchSpec(seed, 271), palette.paper, 0.28),
                        delay + 0.06,
                    )
                }
                place(TemperaShapes.drawPolygonOutline(polygon, palette.ink, 2.4, 0.8), delay + 0.04)
            }

            // 每个镜头都带的两层：贯穿全幅的引导线，然后角落母题。
            val crossing = TemperaGeometry.buildCrossingLines(seed, 31, width, height, 2).map { line ->
                TemperaGeometry.HatchLine(
                    line.x1 - halfWidth,
                    line.y1 - halfHeight,
                    line.x2 - halfWidth,
                    line.y2 - halfHeight,
                )
            }
            addShape(
                TemperaShapes.drawLines(crossing, palette.tone4, 1.3, 0.6),
                delay = 0.5,
                enterDX = width * 0.2,
            )

            if (options.showDecor) {
                val cornerX = halfWidth * 0.66 * flip
                val cornerY = halfHeight * 0.62
                addShape(
                    TemperaShapes.drawCrossMarks(
                        TemperaGeometry.buildCrossRow(seed, 71, cornerX - width * 0.1, cornerY, 5, width * 0.05, 8.0),
                        palette.tone4,
                        2.0,
                        0.8,
                    ),
                    delay = 0.62,
                    enterDX = -width * 0.06,
                )
                val box = TemperaGeometry.rectPolygon(-cornerX - 19, -cornerY - 19, 38.0, 38.0)
                addShape(
                    TemperaShapes.drawHatchFill(box, TemperaGeometry.buildHatchSpec(seed, 67), palette.tone4, 0.7),
                    delay = 0.68,
                    grow = 0.06,
                )
                addShape(
                    TemperaShapes.drawPolygonOutline(box, palette.tone4, 1.2, 0.6),
                    delay = 0.72,
                )
            }

            val wrapWidth = min(width * 0.72, diagonal * 0.52)
            val subtitle = listOfNotNull(
                metadata.artist?.takeIf { it.isNotEmpty() },
                metadata.album?.takeIf { it.isNotEmpty() },
            ).joinToString(" - ")
            val titleSize = max(26.0, min(width, height) * 0.085 * options.lyricsFontScale)
            val titleText = metadata.title?.trim()?.takeIf { it.isNotEmpty() } ?: "\u266A"
            val titleOffsetY = if (subtitle.isNotEmpty()) -titleSize * 0.35 else 0.0
            val titleBlock = TemperaTextBlock(
                text = titleText,
                fontSize = titleSize,
                offsetY = titleOffsetY,
                alpha = 1.0,
                wrapWidth = wrapWidth,
            )
            val subtitleBlock = if (subtitle.isNotEmpty()) {
                val titleHeight = measureTitleHeight(titleText, titleSize, wrapWidth)
                TemperaTextBlock(
                    text = subtitle,
                    fontSize = max(14.0, titleSize * 0.34),
                    offsetY = titleHeight / 2 + titleSize * 0.22,
                    alpha = 0.75,
                    wrapWidth = wrapWidth,
                )
            } else {
                null
            }

            // 标题不动，形状在它下面走，反色滤镜因此持续重新切它。
            val titleFilter = TemperaDifferenceSpec.forTextLayer(palette, options.textInversion)
            addItem(
                TemperaCreditsNode.Title(titleBlock, subtitleBlock),
                baseX = 0.0,
                baseY = 0.0,
                enterDY = diagonal * 0.03,
                delay = 0.78,
            )

            return TemperaCreditsPoster(
                width = width,
                height = height,
                seed = seed,
                gradient = gradient,
                ground = ground,
                items = items,
                fontFamily = options.fontFamily,
                fontWeight = options.fontWeight,
                titleFilter = titleFilter,
            )
        }
    }
}

/** 片尾海报层的帧决策（上游 `temperaCreditsLayer.ts`）。 */
object TemperaCredits {
    /** 最后一段结束后的片尾淡入参数。 */
    fun resolveFrame(time: Double, finalEndTime: Double): TemperaCreditsFrame {
        val lyricAlpha = 1 - TemperaEasing.easeInOut((time - finalEndTime - 0.1) / 0.9)
        val posterProgress = TemperaEasing.easeInOut((time - finalEndTime - 0.9) / 1.1)
        return TemperaCreditsFrame(
            active = time > finalEndTime + 0.35,
            lyricAlpha = lyricAlpha,
            posterAlpha = posterProgress,
            posterOffsetY = (1 - posterProgress) * 0.06,
            posterScale = 0.96 + posterProgress * 0.04,
        )
    }
}
