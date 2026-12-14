package dev.folia.player.ui.player.lyric.tempera

import android.graphics.Typeface
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.lyrics.tempera.TemperaBlocks
import dev.folia.domain.lyrics.tempera.TemperaBlocksView
import dev.folia.domain.lyrics.tempera.TemperaCreditsMetadata
import dev.folia.domain.lyrics.tempera.TemperaCreditsOptions
import dev.folia.domain.lyrics.tempera.TemperaCreditsPoster
import dev.folia.domain.lyrics.tempera.TemperaDecorFragment
import dev.folia.domain.lyrics.tempera.TemperaDecorWatermark
import dev.folia.domain.lyrics.tempera.TemperaDifferenceSpec
import dev.folia.domain.lyrics.tempera.TemperaDrawNode
import dev.folia.domain.lyrics.tempera.TemperaGeometry
import dev.folia.domain.lyrics.tempera.TemperaGlyphMotionInput
import dev.folia.domain.lyrics.tempera.TemperaImageLayer
import dev.folia.domain.lyrics.tempera.TemperaImageLayerView
import dev.folia.domain.lyrics.tempera.TemperaLayout
import dev.folia.domain.lyrics.tempera.TemperaMeasure
import dev.folia.domain.lyrics.tempera.TemperaPalette
import dev.folia.domain.lyrics.tempera.TemperaParagraph
import dev.folia.domain.lyrics.tempera.TemperaProgram
import dev.folia.domain.lyrics.tempera.TemperaRandom
import dev.folia.domain.lyrics.tempera.TemperaShapes
import dev.folia.domain.lyrics.tempera.TemperaShot
import dev.folia.domain.lyrics.tempera.TemperaTuning
import dev.folia.domain.model.WordColor
import kotlin.math.max
import kotlin.math.min

/** 一个字素视图（上游 `TemperaGlyphView` 的 GPU 无关部分）。 */
class TemperaGlyphView(
    val char: String,
    val fontSize: Double,
    val baseX: Double,
    val baseY: Double,
    val color: String?,
    val motion: TemperaGlyphMotionInput,
    val shadowDX: Double,
    val shadowDY: Double,
    var depth: Double,
)

class TemperaFragmentView(
    val text: String,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val fontSize: Double,
)

class TemperaWatermarkView(
    val text: String,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val fontSize: Double,
)

/** 一个镜头的构建结果（上游 `TemperaShotView` 的纯数据 + 域对象）。 */
class TemperaShotView(
    val shot: TemperaShot,
    val blocks: TemperaBlocksView,
    val blocksVisible: Boolean,
    val images: TemperaImageLayerView,
    val glyphs: List<TemperaGlyphView>,
    val fragments: List<TemperaFragmentView>,
    val watermark: TemperaWatermarkView?,
    val revealDoneTime: Double,
    val idHash: Long,
    val echoCount: Int,
)

/** 一个段落场景的构建结果。 */
class TemperaSceneData(
    val paragraph: TemperaParagraph,
    val palette: TemperaPalette,
    val width: Double,
    val height: Double,
    val showBlocks: Boolean,
    /** 构建时是否启用字素错位阴影（等于构建时 tuning.showDecor）。 */
    val shadowEnabled: Boolean,
    val screentone: TemperaDrawNode?,
    val shots: List<TemperaShotView>,
    val textFilter: TemperaDifferenceSpec?,
)

/** 场景构建所需的全部输入（尺寸、主题、字体、调参）。 */
class TemperaBuildInput(
    val width: Double,
    val height: Double,
    val programSeed: String,
    val tuning: TemperaTuning,
    val palette: TemperaPalette,
    val fontFamilyKey: String,
    val fontWeight: Int,
    val typeface: Typeface,
    val measurer: TemperaMeasure.TextMeasurer,
    val lyricsFontScale: Double,
    val wordColors: List<WordColor>,
    val staticMode: Boolean,
    val imageHeights: Map<String, Double>,
)

/** 对应上游 `buildTemperaScene` 的纯 CPU 部分（几何/排版/节点构建）。 */
object TemperaSceneBuilder {

    fun build(input: TemperaBuildInput, paragraph: TemperaParagraph): TemperaSceneData {
        val width = max(input.width, 320.0)
        val height = max(input.height, 240.0)
        val tuning = input.tuning
        val palette = input.palette
        val sceneSeed = TemperaRandom.hash("${input.programSeed}:${paragraph.id}")
        val matchers = WordColoring.prepareMatchers(input.wordColors)
        val rangesByLine = HashMap<Int, List<WordColoring.ColorRange>>()
        if (matchers.isNotEmpty()) {
            for (line in paragraph.lines) {
                rangesByLine[line.sourceIndex] = WordColoring.buildRanges(line.line.fullText, matchers)
            }
        }

        var lastImageId: String? = null
        val shots = ArrayList<TemperaShotView>(paragraph.shots.size)
        paragraph.shots.forEachIndexed { shotIndex, shot ->
            val sliceSegments = ArrayList<List<dev.folia.domain.lyrics.tempera.TemperaSegment>>()
            val sliceLineIndex = ArrayList<Int>()
            for (slice in shot.slices) {
                val line = paragraph.lines.firstOrNull { it.sourceIndex == slice.lineIndex }
                val segments = line?.segments
                    ?.let { segs ->
                        val from = slice.segmentStart.coerceIn(0, segs.size)
                        val to = slice.segmentEnd.coerceIn(from, segs.size)
                        segs.subList(from, to).filter { TemperaLayout.isLayoutSegment(it) }
                    }
                    .orEmpty()
                if (segments.isNotEmpty()) {
                    sliceSegments += segments
                    sliceLineIndex += slice.lineIndex
                }
            }
            val segmentColors = sliceSegments.mapIndexed { index, segments ->
                val ranges = rangesByLine[sliceLineIndex[index]].orEmpty()
                segments.map { segment ->
                    ranges.firstOrNull { range ->
                        range.startOffset < segment.endOffset && segment.startOffset < range.endOffset
                    }?.let { TemperaColors.argbToHex(it.color) }
                }
            }
            val maxGraphemes = max(
                3,
                sliceSegments.maxOfOrNull { segments -> segments.sumOf { it.graphemes.size } } ?: 3,
            )
            val baseFontSize = max(
                34.0,
                min(150.0, (width / max(5.0, maxGraphemes * 1.05)) * 1.5),
            ) * input.lyricsFontScale

            val shotSeed = sceneSeed + shotIndex * 97L
            val blocks = TemperaBlocks.build(
                kind = shot.kind,
                decor = shot.decor,
                palette = palette,
                width = width,
                height = height,
                seed = shotSeed,
                showDecor = tuning.showDecor,
                flowAngle = shot.flowAngle,
            )
            val images = TemperaImageLayer.build(
                pool = tuning.layerImages,
                frequency = tuning.layerImageFrequency.toDouble(),
                depth = tuning.layerImageDepth,
                width = width,
                height = height,
                seed = shotSeed,
                flowAngle = shot.flowAngle,
                previousId = lastImageId,
                textureHeightOf = { id -> input.imageHeights[id] },
            )
            lastImageId = images.chosenId ?: lastImageId

            val placements = TemperaLayout.resolveWithMeasurer(
                TemperaLayout.LayoutOptions(
                    lines = sliceSegments,
                    shotKind = shot.kind,
                    width = width,
                    height = height,
                    baseFontSize = baseFontSize,
                    fontFamily = input.fontFamilyKey,
                    fontWeight = input.fontWeight,
                    seed = shotSeed,
                    segmentColors = segmentColors,
                    settleStretch = tuning.glyphSettleStretch.toDouble(),
                ),
                input.measurer,
            )
            val glyphs = ArrayList<TemperaGlyphView>(placements.size)
            for (placement in placements) {
                if (placement.char.trim().isEmpty()) continue
                glyphs += TemperaGlyphView(
                    char = placement.char,
                    fontSize = placement.fontSize,
                    baseX = placement.x,
                    baseY = placement.y,
                    color = placement.color,
                    motion = TemperaGlyphMotionInput(
                        startTime = placement.startTime,
                        settleTime = placement.settleTime,
                        endTime = placement.endTime,
                        enterX = placement.enterX,
                        enterY = placement.enterY,
                        enterRotation = placement.enterRotation,
                        enterScale = placement.enterScale,
                        rotation = placement.rotation,
                        enterStyle = placement.enterStyle,
                        releaseTime = placement.releaseTime,
                        trackingX = placement.trackingX,
                        trackingY = placement.trackingY,
                    ),
                    shadowDX = placement.fontSize * 0.06,
                    shadowDY = placement.fontSize * 0.08,
                    depth = placement.fontSize,
                )
            }
            val biggest = glyphs.maxOfOrNull { it.depth } ?: 0.0
            for (glyph in glyphs) {
                glyph.depth = if (biggest > 0) {
                    min(1.0, max(0.0, (glyph.depth / biggest - 0.4) / 0.6))
                } else {
                    1.0
                }
            }

            val watermarkSpec = shot.decor.watermark
            val watermark = if (watermarkSpec != null && tuning.showDecor) {
                buildWatermark(watermarkSpec, baseFontSize, width, height)
            } else {
                null
            }
            val fragments = if (shot.decor.fragments.isNotEmpty() && tuning.showDecor) {
                shot.decor.fragments.map { fragment -> buildFragment(fragment, baseFontSize, width, height) }
            } else {
                emptyList()
            }
            val revealDoneTime = if (glyphs.isNotEmpty()) {
                glyphs.maxOf { it.motion.settleTime }
            } else {
                shot.startTime
            }
            shots += TemperaShotView(
                shot = shot,
                blocks = blocks,
                blocksVisible = tuning.showBlocks,
                images = images,
                glyphs = glyphs,
                fragments = fragments,
                watermark = watermark,
                revealDoneTime = revealDoneTime,
                idHash = TemperaRandom.hash(shot.id),
                echoCount = if (tuning.showDecor && !input.staticMode) 2 else 0,
            )
        }

        val screentone = if (tuning.showBlocks) {
            val spacing = max(26.0, kotlin.math.sqrt((width * height) / 6000.0))
            TemperaShapes.drawSquareMarks(
                TemperaGeometry.buildDotGrid(width, height, spacing, 1.6),
                palette.tone4,
                0.05,
            )
        } else {
            null
        }
        return TemperaSceneData(
            paragraph = paragraph,
            palette = palette,
            width = width,
            height = height,
            showBlocks = tuning.showBlocks,
            shadowEnabled = tuning.showDecor,
            screentone = screentone,
            shots = shots,
            textFilter = TemperaDifferenceSpec.forTextLayer(palette, tuning.textInversion),
        )
    }

    private fun buildWatermark(
        watermark: TemperaDecorWatermark,
        baseFontSize: Double,
        width: Double,
        height: Double,
    ): TemperaWatermarkView? {
        if (watermark.text.trim().isEmpty()) return null
        return TemperaWatermarkView(
            text = watermark.text,
            x = watermark.x * width,
            y = watermark.y * height,
            rotation = watermark.rotation,
            fontSize = max(48.0, baseFontSize * watermark.scale),
        )
    }

    private fun buildFragment(
        fragment: TemperaDecorFragment,
        baseFontSize: Double,
        width: Double,
        height: Double,
    ): TemperaFragmentView = TemperaFragmentView(
        text = fragment.char,
        x = fragment.x * width,
        y = fragment.y * height,
        rotation = fragment.rotation,
        fontSize = max(12.0, baseFontSize * fragment.scale),
    )
}

/** 片尾海报的构建入口（标题高度用 Android 字体折行量出）。 */
object TemperaCreditsBuilder {
    fun measureTitleHeight(
        atlas: TemperaGlyphAtlas,
        typeface: Typeface,
        text: String,
        fontSize: Double,
        wrapWidth: Double,
    ): Double {
        val lines = atlas.wrapLines(text, fontSize, wrapWidth, typeface)
        val lineHeight = atlas.lineHeight(fontSize, typeface).toDouble()
        return lines.size * lineHeight
    }

    fun build(
        options: TemperaCreditsOptions,
        atlas: TemperaGlyphAtlas,
        typeface: Typeface,
    ): TemperaCreditsPoster = TemperaCreditsPoster.build(options) { text, fontSize, wrapWidth ->
        measureTitleHeight(atlas, typeface, text, fontSize, wrapWidth)
    }
}
