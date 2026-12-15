package dev.folia.domain.lyrics.diorama

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.style.SemanticLayout
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

// 上游 dioramaSceneUnits.ts / dioramaSceneLayout.ts / dioramaSceneTypes.ts 的纯函数与结构。

/** 当前行的一个可独立渲染单元（上游 `LyricUnit`）。 */
data class LyricUnit(
    val text: String,
    val charStart: Int,
    val charEnd: Int,
    val startTime: Double,
    val endTime: Double,
)

/** 一个已定位的单元（世界单位，scale=1）；栅格纹理本身由 app 侧持有。 */
data class PlacedUnitSlot(
    val unitIndex: Int,
    val centerX: Double,
    val width: Double,
    val height: Double,
)

/** 单元栅格在 128px 栅格字体下的尺寸（上游 `DioramaUnitRaster` 的度量字段）。 */
data class DioramaUnitRasterMetrics(
    val advancePx: Double,
    val canvasWidthPx: Double,
    val canvasHeightPx: Double,
)

/** 邻行文字（上游 `VisibleLineEntry`）。 */
data class VisibleLineEntry(
    val index: Int,
    val line: DioramaLine,
    val placement: DioramaTextPlacement,
    val position: Vec3,
    val quaternion: Quat,
    val isOutgoing: Boolean,
)

/** CJK 单字成单元的判定（上游 CJK_GRAPHEME_RE，含间隔号与几何符号）。 */
private val CJK_GRAPHEME_RE =
    Regex("[\\u2E80-\\u9FFF\\u3040-\\u30FF\\uF900-\\uFAFF\\uFF66-\\uFF9F\\u2022\\u00B7\\u25A0-\\u25FF]")

/** 首字母 RTL 判定（上游 `resolveLyricTextDirection`）。 */
fun resolveDioramaTextRtl(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (Character.isLetter(cp)) {
            return isRtlCodePoint(cp)
        }
        i += Character.charCount(cp)
    }
    return false
}

private fun isRtlCodePoint(cp: Int): Boolean = when (cp) {
    in 0x0590..0x05FF, // Hebrew
    in 0x0600..0x06FF, // Arabic
    in 0x0700..0x074F, // Syriac
    in 0x0750..0x077F, // Arabic Supplement
    in 0x0780..0x07BF, // Thaana
    in 0x07C0..0x07FF, // NKo
    in 0x0800..0x083F, // Samaritan
    in 0x0840..0x085F, // Mandaic
    in 0x08A0..0x08FF, // Arabic Extended-A
    in 0xFB50..0xFDFF, // Arabic Presentation Forms-A
    in 0xFE70..0xFEFF, // Arabic Presentation Forms-B
    in 0x1E900..0x1E95F, // Adlam
    in 0x10D00..0x10D3F, // Hanifi Rohingya
    in 0x10E80..0x10EBF, // Yezidi
    -> true
    else -> false
}

/** 渐变跟唱能量（上游 `resolveGradientEnergy`）。 */
fun resolveGradientEnergy(now: Double, unit: LyricUnit): Double {
    if (now <= unit.startTime) return 0.0
    if (now < unit.endTime) {
        val span = max(unit.endTime - unit.startTime, 0.001)
        return DioramaConst.smoothstep01(DioramaConst.clamp01((now - unit.startTime) / span))
    }
    val sinceSung = now - unit.endTime
    if (sinceSung <= DioramaConst.GRADIENT_HOLD_SECONDS) return 1.0
    return 1.0 - DioramaConst.smoothstep01(
        DioramaConst.clamp01((sinceSung - DioramaConst.GRADIENT_HOLD_SECONDS) / DioramaConst.GRADIENT_TRAIL_SECONDS),
    )
}

/** 单元填色（上游 `resolveDioramaUnitFill`）：底色向目标色按进度插值。 */
fun resolveDioramaUnitFill(primary: Rgb, target: Rgb, progress: Double): Rgb =
    primary.lerp(target, DioramaConst.clamp01(progress))

/** 当前行单元状态是否要重置（上游 `shouldResetDioramaUnitState`）。 */
fun shouldResetDioramaUnitState(
    previousGlobalIndex: Int,
    globalIndex: Int,
    unitStateLength: Int?,
    unitCount: Int,
): Boolean = previousGlobalIndex != globalIndex || unitStateLength != unitCount

/** 文字按相机距离的生命周期（上游 `resolveTextLife`）。 */
fun resolveTextLife(distanceToCamera: Double): Double {
    val farT = DioramaConst.clamp01(
        (DioramaConst.TEXT_FADE_IN_END - distanceToCamera) /
            (DioramaConst.TEXT_FADE_IN_END - DioramaConst.TEXT_FADE_IN_START),
    )
    val nearT = DioramaConst.clamp01(
        (distanceToCamera - DioramaConst.TEXT_DISSOLVE_END) /
            (DioramaConst.TEXT_DISSOLVE_START - DioramaConst.TEXT_DISSOLVE_END),
    )
    val farS = farT * farT * (3.0 - 2.0 * farT)
    val nearS = nearT * nearT * (3.0 - 2.0 * nearT)
    return farS * nearS
}

/** 取景适配缩放（上游 `resolveFrameFitScale`）。 */
fun resolveFrameFitScale(renderedWidth: Double, distance: Double, verticalFovDeg: Double, aspect: Double): Double {
    if (renderedWidth <= 0.0 || distance <= 0.0) return 1.0
    val frameWidth = 2.0 * distance * tan((verticalFovDeg * DioramaConst.DEG_TO_RAD) / 2.0) * aspect
    val targetWidth = frameWidth * DioramaConst.TARGET_FRAME_WIDTH_FRACTION
    return min(1.0, max(DioramaConst.MIN_FIT_SCALE, targetWidth / renderedWidth))
}

/** 行朝向四元数（上游 `frameQuaternion`）。 */
fun frameQuaternion(frame: DioramaFrame, roll: Double = 0.0, yaw: Double = 0.0): Quat {
    val basis = Quat.fromBasis(frame.right, frame.up, Vec3(-frame.forward.x, -frame.forward.y, -frame.forward.z))
    var quat = basis
    if (yaw != 0.0) quat *= Quat.axisAngle(Vec3(0.0, 1.0, 0.0), yaw)
    if (roll != 0.0) quat *= Quat.axisAngle(Vec3(0.0, 0.0, 1.0), roll)
    return quat
}

/** 挂载哪些 GLOBAL 行（上游 `resolveDioramaMountedIndices`）。 */
fun resolveDioramaMountedIndices(
    globalIndex: Int,
    transitionOutgoingIndex: Int?,
    total: Int,
): List<Int> {
    val indices = sortedSetOf<Int>()
    fun addWindow(center: Int, behind: Int, ahead: Int) {
        val start = max(center - behind, 0)
        val end = min(center + ahead, total - 1)
        for (i in start..end) indices.add(i)
    }
    addWindow(globalIndex, DioramaConst.LINES_BEHIND, DioramaConst.LINES_AHEAD)
    if (transitionOutgoingIndex != null) {
        addWindow(transitionOutgoingIndex, DioramaConst.OUTGOING_LINES_BEHIND, DioramaConst.OUTGOING_LINES_AHEAD)
    }
    return indices.toList()
}

/** 每行摆到路径框架上（上游 `buildDioramaVisibleLines`）。 */
fun buildDioramaVisibleLines(
    sequencer: SequencerState,
    mountedIndices: List<Int>,
    globalIndex: Int,
    transitionOutgoingIndex: Int?,
    weaveScale: Double,
): List<VisibleLineEntry> {
    val result = ArrayList<VisibleLineEntry>()
    for (i in mountedIndices) {
        val resolved = resolveGlobal(sequencer, i) ?: continue
        val line = resolved.line ?: continue
        val frame = resolved.frame
        val placement = getDioramaTextPlacement(resolved.localIndex, resolved.segment.seed, weaveScale)
        val position = Vec3(
            frame.position.x + frame.right.x * placement.offsetR + frame.up.x * placement.offsetU,
            frame.position.y + frame.right.y * placement.offsetR + frame.up.y * placement.offsetU,
            frame.position.z + frame.right.z * placement.offsetR + frame.up.z * placement.offsetU,
        )
        result += VisibleLineEntry(
            index = i,
            line = line,
            placement = placement,
            position = position,
            quaternion = frameQuaternion(frame, placement.roll, placement.yaw),
            isOutgoing = transitionOutgoingIndex != null &&
                abs(i - transitionOutgoingIndex) <= abs(i - globalIndex),
        )
    }
    return result
}

/** 点云模式：挂载窗口 + 碰撞余量内的每行几何装置（上游 `buildDioramaParticleClusters`）。 */
fun buildDioramaParticleClusters(
    sequencer: SequencerState,
    mountedIndices: List<Int>,
    geometryMode: DioramaGeometryMode,
    motion: DioramaMotionParams,
    geometryVisibility: DioramaGeometryVisibility,
    particleScale: Double,
): List<DioramaParticleClusterAnchor> {
    if (geometryMode != DioramaGeometryMode.CLOUDS) return emptyList()
    val result = ArrayList<DioramaParticleClusterAnchor>()
    val mounted = mountedIndices.toHashSet()
    val clusterIndices = sortedSetOf<Int>()
    for (i in mountedIndices) {
        for (back in 0..DioramaConst.CLUSTER_COLLISION_LINE_SPAN) {
            if (i - back >= 0) clusterIndices.add(i - back)
        }
    }
    for (i in clusterIndices) {
        val resolved = resolveGlobal(sequencer, i) ?: continue
        val frame = resolved.frame
        val localIndex = resolved.localIndex
        val segment = resolved.segment
        val placement = getDioramaTextPlacement(localIndex, segment.seed, motion.weaveScale)
        val shot = getDioramaShot(localIndex, segment.lines, segment.seed, motion.subMode)
        buildFormation(localIndex, segment.seed, shot, frame, placement, particleScale).forEachIndexed { slot, piece ->
            result += DioramaParticleClusterAnchor(
                shape = piece,
                key = "$i-$slot",
                sourceLine = i,
                particleSeed = "${segment.seedKey}:$localIndex:$slot:${piece.kind.key}",
                role = "formation",
            )
        }
    }
    return selectVisibleDioramaClusters(result, geometryVisibility)
        .filter { cluster -> mounted.contains(cluster.sourceLine) }
}

/** 长廊模式：当前窗口 + 离场窗口的隧道段（上游 `buildDioramaCorridorSpans`）。 */
fun buildDioramaCorridorSpans(
    sequencer: SequencerState,
    globalIndex: Int,
    transitionOutgoingIndex: Int?,
    geometryVisibility: DioramaGeometryVisibility,
    geometryMode: DioramaGeometryMode,
): List<DioramaParticleCorridorSpan> {
    if (!geometryVisibility.enabled || geometryMode != DioramaGeometryMode.CORRIDOR) return emptyList()
    val live = buildDioramaParticleCorridorWindow(
        sequencer, globalIndex, DioramaConst.CORRIDOR_LINES_BEHIND, DioramaConst.CORRIDOR_LINES_AHEAD,
    )
    if (transitionOutgoingIndex == null) return live
    return buildDioramaParticleCorridorWindow(
        sequencer, transitionOutgoingIndex, DioramaConst.CORRIDOR_LINES_BEHIND, DioramaConst.CORRIDOR_LINES_AHEAD,
    ) + live
}

/** 当前行拆成逐字 / 逐词单元（上游 `splitDioramaLyricUnits`）。 */
fun splitDioramaLyricUnits(
    activeLine: DioramaLine?,
    activeLineTimeline: List<LyricGraphemeTiming.GraphemeTiming>,
): List<LyricUnit> {
    if (activeLine == null || activeLineTimeline.isEmpty()) return emptyList()
    val graphemes = SemanticLayout.splitGraphemes(activeLine.fullText)
    val charOffsets = ArrayList<Int>(graphemes.size)
    var acc = 0
    for (g in graphemes) {
        charOffsets.add(acc)
        acc += g.length
    }
    val units = ArrayList<LyricUnit>()
    fun pushUnit(from: Int, to: Int) {
        val text = graphemes.subList(from, to).joinToString("")
        if (text.trim().isEmpty()) return
        units += LyricUnit(
            text = text,
            charStart = charOffsets.getOrElse(from) { 0 },
            charEnd = charOffsets.getOrElse(to - 1) { 0 } + (graphemes.getOrNull(to - 1)?.length ?: 1),
            startTime = activeLineTimeline[from].startMs / 1000.0,
            endTime = activeLineTimeline[to - 1].endMs / 1000.0,
        )
    }
    var i = 0
    while (i < activeLineTimeline.size) {
        val g = graphemes.getOrElse(i) { "" }
        if (g.trim().isEmpty()) {
            i += 1
            continue
        }
        if (CJK_GRAPHEME_RE.containsMatchIn(g)) {
            pushUnit(i, i + 1)
            i += 1
            continue
        }
        val wordIndex = activeLineTimeline[i].wordIndex
        var j = i + 1
        while (
            j < activeLineTimeline.size &&
            activeLineTimeline[j].wordIndex == wordIndex &&
            graphemes.getOrElse(j) { "" }.trim().isNotEmpty() &&
            !CJK_GRAPHEME_RE.containsMatchIn(graphemes.getOrElse(j) { "" })
        ) {
            j += 1
        }
        pushUnit(i, j)
        i = j
    }
    return units
}

/**
 * 把当前行单元按整行前缀测量定位（上游 `layoutDioramaActiveUnits` 的几何部分）。
 * `totalPx` 与 `measurePrefix` 均由 app 侧文字栅格器的同款 Paint 测量。
 */
fun layoutDioramaActiveUnits(
    activeLine: DioramaLine?,
    units: List<LyricUnit>,
    totalPx: Double,
    metrics: List<DioramaUnitRasterMetrics>,
    measurePrefix: (String) -> Double,
): Pair<List<PlacedUnitSlot>, Double>? {
    if (activeLine == null || activeLine.fullText.isEmpty() || units.isEmpty()) return null
    val worldPerPx = DioramaConst.LINE_FONT_SIZE / DioramaTextRasterConst.RASTER_FONT_PX
    val full = activeLine.fullText
    val rtl = resolveDioramaTextRtl(full)
    val slots = units.mapIndexed { index, unit ->
        val prefixPx = measurePrefix(full.substring(0, unit.charStart))
        val raster = metrics[index]
        val startPx = prefixPx + raster.advancePx / 2.0
        PlacedUnitSlot(
            unitIndex = index,
            centerX = (if (rtl) totalPx / 2.0 - startPx else -totalPx / 2.0 + startPx) * worldPerPx,
            width = raster.canvasWidthPx * worldPerPx,
            height = raster.canvasHeightPx * worldPerPx,
        )
    }
    return Pair(slots, totalPx * worldPerPx)
}

/** 文字栅格常量（上游 `dioramaTextRaster.ts`）。 */
object DioramaTextRasterConst {
    const val RASTER_FONT_PX = 128
    const val DEFAULT_FONT_WEIGHT = 700
    const val LINE_BAND_EM = 1.4
    const val GLOW_PAD_EM = 0.7
    const val PLAIN_PAD_EM = 0.2
    const val MAX_CANVAS_PX = 4096
    const val GLOW_BLUR_EM = 0.16

    fun buildDioramaFontSpec(fontStack: String, fontWeight: Int = DEFAULT_FONT_WEIGHT): String =
        "$fontWeight ${RASTER_FONT_PX}px $fontStack"
}
