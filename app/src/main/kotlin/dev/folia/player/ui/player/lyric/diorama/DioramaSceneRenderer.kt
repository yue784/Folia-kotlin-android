package dev.folia.player.ui.player.lyric.diorama

import android.opengl.GLES30
import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaGeometryMode
import dev.folia.domain.lyrics.diorama.DioramaGeometryVisibility
import dev.folia.domain.lyrics.diorama.DioramaLayoutProfile
import dev.folia.domain.lyrics.diorama.DioramaLine
import dev.folia.domain.lyrics.diorama.DioramaMotionParams
import dev.folia.domain.lyrics.diorama.DioramaSubMode
import dev.folia.domain.lyrics.diorama.DioramaTuning
import dev.folia.domain.lyrics.diorama.DioramaUnitRasterMetrics
import dev.folia.domain.lyrics.diorama.LyricUnit
import dev.folia.domain.lyrics.diorama.PlacedUnitSlot
import dev.folia.domain.lyrics.diorama.Quat
import dev.folia.domain.lyrics.diorama.Rgb
import dev.folia.domain.lyrics.diorama.ResolvedGlobalLine
import dev.folia.domain.lyrics.diorama.SequencerState
import dev.folia.domain.lyrics.diorama.Vec3
import dev.folia.domain.lyrics.diorama.VisibleLineEntry
import dev.folia.domain.lyrics.diorama.Rgb.Companion.fromHex
import dev.folia.domain.lyrics.diorama.activeSegment
import dev.folia.domain.lyrics.diorama.buildDioramaCloudGeometryData
import dev.folia.domain.lyrics.diorama.buildDioramaCorridorGeometryData
import dev.folia.domain.lyrics.diorama.buildDioramaCorridorSpans
import dev.folia.domain.lyrics.diorama.buildDioramaParticleClusters
import dev.folia.domain.lyrics.diorama.buildDioramaVisibleLines
import dev.folia.domain.lyrics.diorama.layoutDioramaActiveUnits
import dev.folia.domain.lyrics.diorama.prepareDioramaKeywordMatchers
import dev.folia.domain.lyrics.diorama.recycleDioramaMoteWindow
import dev.folia.domain.lyrics.diorama.resolveDioramaKeywordUnitColors
import dev.folia.domain.lyrics.diorama.resolveDioramaLyricHop
import dev.folia.domain.lyrics.diorama.resolveDioramaMoteCircumference
import dev.folia.domain.lyrics.diorama.resolveDioramaMoteRadial
import dev.folia.domain.lyrics.diorama.resolveDioramaMotionParams
import dev.folia.domain.lyrics.diorama.resolveDioramaMountedIndices
import dev.folia.domain.lyrics.diorama.resolveDioramaUnitFill
import dev.folia.domain.lyrics.diorama.resolveProfileFrameFitScale
import dev.folia.domain.lyrics.diorama.resolveProfileMaxFitScale
import dev.folia.domain.lyrics.diorama.resolveProfileWeave
import dev.folia.domain.lyrics.diorama.resolveGradientEnergy
import dev.folia.domain.lyrics.diorama.resolveGlobal
import dev.folia.domain.lyrics.diorama.resolveNeighborLineOpacity
import dev.folia.domain.lyrics.diorama.resolveOutgoingLineOpacity
import dev.folia.domain.lyrics.diorama.resolveTextLife
import dev.folia.domain.lyrics.diorama.shouldResetDioramaUnitState
import dev.folia.domain.lyrics.diorama.splitDioramaLyricUnits
import dev.folia.domain.lyrics.diorama.totalGlobalLines
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.WordColor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 镜台场景渲染器（上游 `DioramaScene.tsx` + `dioramaSceneFrame.ts` 的 GL 线程等价物）。
 *
 * 每帧 [render]：颜色阻尼 + fog、音频包络、mote 回收与漂移、邻行 plane、当前行逐单元（辉光/灵魂/渐变/
 * 关键字/hop）、粒子场。所有上游 ref 状态在这里是字段，帧间保持；GL 资源在 [setup] 建、[release] 销毁。
 */
internal class DioramaSceneRenderer(
    private val textRasterizer: DioramaTextRasterizer,
    private val maxAnisotropy: Float,
) {
    // ─── GL 程序与资源 ────────────────────────────────────────────────────────
    private lateinit var meshProgram: DioramaGl.MeshProgram
    private lateinit var moteProgram: DioramaGl.MoteProgram
    private var quadVao = 0
    private lateinit var lineRasterCache: DioramaLineRasterCache
    val cameraRig = DioramaCameraRig()
    private val particles = DioramaParticles()

    // ─── 尺寸相关 ─────────────────────────────────────────────────────────────
    private var width = 1
    private var height = 1
    private var aspect = 1.0
    private var layout = DioramaLayoutProfile.PORTRAIT
    private val proj = FloatArray(16)
    private val view = FloatArray(16)

    // ─── 主题色阻尼 ───────────────────────────────────────────────────────────
    private data class DampedColors(var primary: Rgb, var accent: Rgb, var secondary: Rgb, var bg: Rgb)
    private var damped: DampedColors? = null

    // ─── 音频包络 ─────────────────────────────────────────────────────────────
    private var trebleEnv = 0.0
    private var powerEnv = 0.0

    // ─── mote 窗口 ────────────────────────────────────────────────────────────
    private var moteVao = 0
    private var moteVbo = 0
    private var motePositions = FloatArray(0)
    private var writtenSlots = IntArray(DioramaConst.MOTE_WINDOW_LINES)
    private var writtenInitialized = false
    private var moteCircumference = -1
    private var moteRadial = -1

    // ─── 当前行单元状态 ───────────────────────────────────────────────────────
    private var prevActiveGlobal = -1
    private var lightVals = FloatArray(0)
    private var soulVals = FloatArray(0)
    private data class UnitRaster(val baseTexture: Int, val glowTexture: Int, val metrics: DioramaUnitRasterMetrics)
    private var unitRasters = emptyList<UnitRaster>()
    private var placedUnits = emptyList<PlacedUnitSlot>()
    private var activeLineWidthWorld = 0.0
    private var hopUnit = -1
    private var hopBeats: Int? = null

    // ─── 增量键 ───────────────────────────────────────────────────────────────
    private var clusterKey: String? = null
    private var unitRasterKey: String? = null
    private var motionCacheKey: String? = null
    private var cachedMotion: DioramaMotionParams? = null
    private var transitionEpoch = 0

    // tuning/motion/目标色缓存
    private var tuningRaw: DioramaTuning? = null
    private var tuningClean: DioramaTuning? = null
    private var motionTuning: DioramaTuning? = null
    private var motionIntensity: String? = null

    private var targetHexValid = false
    private var targetPrimaryHex = 0L
    private var targetAccentHex = 0L
    private var targetSecondaryHex = 0L
    private var targetBackgroundHex = 0L
    private var targetPrimary = Rgb(0.0, 0.0, 0.0)
    private var targetAccent = Rgb(0.0, 0.0, 0.0)
    private var targetSecondary = Rgb(0.0, 0.0, 0.0)
    private var targetBackground = Rgb(0.0, 0.0, 0.0)

    private var fontKeyStyle: String? = null
    private var fontKeyWeight = -1
    private var fontKeyValue: String = ""

    // 可见行几何缓存
    private var visibleSeqRevision = -1
    private var visibleGlobal = -1
    private var visibleOutgoing: Int? = null
    private var visibleOutgoingValid = false
    private var visibleWeave = Double.NaN
    private var lookaheadIndexCache = -1
    private var lookaheadTextCache: String = ""
    private var visibleLinesCache: List<VisibleLineEntry> = emptyList()
    private var mountedCache: List<Int> = emptyList()
    private var activeResolvedCache: ResolvedGlobalLine? = null
    private var activeEntryCache: VisibleLineEntry? = null

    // 当前行时间线与单元缓存
    private var lineCacheLine: DioramaLine? = null
    private var lineCacheLocal = -1
    private var lineCachePreparedLine: DioramaPrepared.Line? = null
    private var timelineCache: List<LyricGraphemeTiming.GraphemeTiming> = emptyList()
    private var unitsCache: List<LyricUnit> = emptyList()
    private var renderEndSecCache = 0.0

    // 关键字着色缓存
    private var kwActive = false
    private var kwLine: DioramaLine? = null
    private var kwUnits: List<LyricUnit>? = null
    private var kwWordColors: List<WordColor>? = null
    private var matchersInput: List<WordColor>? = null
    private var matchersCache: List<WordColoring.Matcher> = emptyList()
    private var kwPrimary = Rgb(0.0, 0.0, 0.0)
    private var kwAccent = Rgb(0.0, 0.0, 0.0)
    private var kwBackground = Rgb(0.0, 0.0, 0.0)
    private var kwColors: Map<Int, Rgb> = emptyMap()

    // 当前行布局缓存
    private var layoutLine: DioramaLine? = null
    private var layoutUnits: List<LyricUnit>? = null
    private var layoutRastersRef: List<UnitRaster>? = null
    private var layoutScale = Double.NaN
    private var layoutPlacementScale = Double.NaN
    private var layoutAspect = Double.NaN
    private var layoutProfile: DioramaLayoutProfile? = null
    private var layoutValid = false
    private var layoutPlaced: List<PlacedUnitSlot> = emptyList()
    private var layoutFit = 1.0
    private var layoutWidthWorld = 0.0
    private var activeFit = 1.0

    // 单元栅格失效键
    private var unitLine: DioramaLine? = null
    private var unitPreparedLine: DioramaPrepared.Line? = null
    private var unitFontKey: String? = null
    private var unitLocal = -1
    private var unitEpoch = -1
    private var unitGlobal = -1

    // 下一行单元栅格预取（空闲帧分帧构建，切行直接换用）
    private var prefSegKey: String? = null
    private var prefLocal = -1
    private var prefFontKey: String? = null
    private var prefEpoch = -1
    private var prefPreparedLine: DioramaPrepared.Line? = null
    private var prefUnits: List<LyricUnit> = emptyList()
    private var prefRasters: Array<UnitRaster?> = emptyArray()
    private var prefCursor = 0

    // 粒子几何缓存
    private var particleSeqRevision = -1
    private var particleGlobal = -1
    private var particleOutgoing: Int? = null
    private var particleOutgoingValid = false
    private var particleMode: DioramaGeometryMode? = null
    private var particleWeave = Double.NaN
    private var particleSubMode: DioramaSubMode? = null
    private var particleVisibility: DioramaGeometryVisibility? = null
    private var particleScaleKey = Double.NaN
    private var particleDensityKey = -1
    private var particleHasGeometry = false

    // 邻行绘制复用池
    private class NeighborDraw {
        var dist = 0.0
        var textureId = 0
        var color: Rgb = Rgb(0.0, 0.0, 0.0)
        var opacity = 0.0
        val model = FloatArray(16)
        val mv = FloatArray(16)
    }
    private val neighborPool = ArrayList<NeighborDraw>()
    private val neighborOrder = IntArray(32)
    private var neighborCount = 0

    // 活跃单元绘制复用池
    private class PlaneSlot {
        var textureId = 0
        var color: Rgb = Rgb(0.0, 0.0, 0.0)
        var opacity = 0.0
        var additive = false
        val local = FloatArray(16)
        val mv = FloatArray(16)
    }
    private val glowPlanes = ArrayList<PlaneSlot>()
    private val soulPlanes = ArrayList<PlaneSlot>()
    private val basePlanes = ArrayList<PlaneSlot>()
    private var glowCount = 0
    private var soulCount = 0
    private var baseCount = 0
    private val groupModel = FloatArray(16)
    private val groupView = FloatArray(16)

    fun setup() {
        meshProgram = DioramaGl.MeshProgram()
        moteProgram = DioramaGl.MoteProgram()
        quadVao = DioramaGl.createUnitQuad()
        lineRasterCache = DioramaLineRasterCache(textRasterizer, maxAnisotropy)
        particles.setup()
        val vaos = IntArray(1); GLES30.glGenVertexArrays(1, vaos, 0); moteVao = vaos[0]
        val vbos = IntArray(1); GLES30.glGenBuffers(1, vbos, 0); moteVbo = vbos[0]
        resetState()
    }

    private fun resetState() {
        damped = null; trebleEnv = 0.0; powerEnv = 0.0
        prevActiveGlobal = -1; lightVals = FloatArray(0); soulVals = FloatArray(0)
        disposeUnitRasters(); hopUnit = -1; hopBeats = null
        clearPrefetchedUnits()
        unitRasterKey = null; writtenInitialized = false
        cameraRig.reset()
        visibleSeqRevision = -1; visibleGlobal = -1; visibleOutgoingValid = false
        visibleLinesCache = emptyList(); mountedCache = emptyList()
        activeResolvedCache = null; activeEntryCache = null
        lineCacheLine = null; lineCacheLocal = -1; lineCachePreparedLine = null
        timelineCache = emptyList(); unitsCache = emptyList(); renderEndSecCache = 0.0
        kwActive = false; kwLine = null; kwUnits = null; kwWordColors = null
        matchersInput = null; matchersCache = emptyList(); kwColors = emptyMap()
        layoutValid = false; layoutLine = null; layoutUnits = null; layoutRastersRef = null
        layoutPlaced = emptyList(); layoutFit = 1.0; layoutWidthWorld = 0.0
        unitLine = null; unitPreparedLine = null; unitFontKey = null
        unitLocal = -1; unitEpoch = -1; unitGlobal = -1
        neighborCount = 0; glowCount = 0; soulCount = 0; baseCount = 0
        particleSeqRevision = -1; particleGlobal = -1; particleOutgoingValid = false
        particleMode = null; particleWeave = Double.NaN; particleSubMode = null
        particleVisibility = null; particleScaleKey = Double.NaN; particleDensityKey = -1
        particleHasGeometry = false
    }

    fun onSurfaceChanged(w: Int, h: Int) {
        width = w.coerceAtLeast(1); height = h.coerceAtLeast(1)
        // 转屏时 GlTextureView 只换 window surface、不改 GL viewport 状态；这里显式同步，
        // 否则横屏仍按竖屏尺寸的 viewport 绘制，整个场景被压进左侧（竖屏宽度）区域并纵向拉伸。
        GLES30.glViewport(0, 0, width, height)
        aspect = width.toDouble() / height
        val nextLayout = DioramaLayoutProfile.resolve(width, height)
        if (nextLayout.orientation != layout.orientation) {
            // 横竖切换：构图整体重建——重置相机位姿与逐单元时序状态，避免沿用旧朝向造成抽动。
            layout = nextLayout
            resetState()
        } else {
            layout = nextLayout
        }
        DioramaGl.perspective(layout.fovDeg, aspect, DioramaGl.NEAR, DioramaGl.FAR, proj)
    }

    private fun tuningFor(prepared: DioramaPrepared): DioramaTuning {
        val raw = prepared.tuning
        val cached = tuningClean
        if (cached != null && (raw === tuningRaw || raw == tuningRaw)) return cached
        val clean = raw.sanitized()
        tuningRaw = raw; tuningClean = clean
        return clean
    }

    private fun motionFor(prepared: DioramaPrepared): DioramaMotionParams {
        val t = prepared.tuning
        val cached = cachedMotion
        if (cached != null && (t === motionTuning || t == motionTuning) && prepared.intensityKey == motionIntensity) {
            return cached
        }
        val m = resolveDioramaMotionParams(t, prepared.intensityKey)
        motionTuning = t; motionIntensity = prepared.intensityKey; cachedMotion = m
        return m
    }

    private fun updateTargetColors(prepared: DioramaPrepared) {
        val p = prepared.primaryColor
        val a = prepared.accentColor
        val s = prepared.secondaryColor
        val b = prepared.backgroundColor
        if (targetHexValid && targetPrimaryHex == p && targetAccentHex == a &&
            targetSecondaryHex == s && targetBackgroundHex == b) return
        targetPrimaryHex = p; targetAccentHex = a; targetSecondaryHex = s; targetBackgroundHex = b
        targetPrimary = fromHex(p); targetAccent = fromHex(a)
        targetSecondary = fromHex(s); targetBackground = fromHex(b)
        targetHexValid = true
    }

    private fun fontKeyFor(prepared: DioramaPrepared): String {
        val style = prepared.fontStyleKey
        val weight = prepared.fontWeight
        if (style == fontKeyStyle && weight == fontKeyWeight) return fontKeyValue
        val key = "$style|$weight"
        fontKeyStyle = style; fontKeyWeight = weight; fontKeyValue = key
        return key
    }

    private fun planeAt(list: ArrayList<PlaneSlot>, index: Int): PlaneSlot {
        while (list.size <= index) list.add(PlaneSlot())
        return list[index]
    }

    private fun distance3(a: Vec3, b: Vec3): Double =
        hypot(hypot(a.x - b.x, a.y - b.y), a.z - b.z)

    private fun updateActiveLayout(
        prepared: DioramaPrepared,
        activeLine: DioramaLine?,
        activeEntry: VisibleLineEntry?,
        units: List<LyricUnit>,
        camPos: Vec3,
    ): Double {
        val ready = activeLine != null && activeEntry != null &&
            unitRasters.size == units.size && units.isNotEmpty()
        if (!ready) {
            layoutValid = false
            placedUnits = emptyList()
            activeFit = 1.0
            activeLineWidthWorld = 0.0
            return 0.0
        }
        val entry = activeEntry!!
        val pScale = entry.placement.scale
        val scale = prepared.lyricsFontScale
        val same = layoutValid && layoutLine === activeLine && layoutUnits === units &&
            layoutRastersRef === unitRasters && layoutScale == scale &&
            layoutPlacementScale == pScale && layoutAspect == aspect && layoutProfile == layout &&
            layoutLine != null
        if (same) {
            placedUnits = layoutPlaced
            activeFit = layoutFit
            activeLineWidthWorld = layoutWidthWorld
        } else {
            val totalPx = textRasterizer.measure(activeLine!!.fullText)
            val result = layoutDioramaActiveUnits(activeLine, units, totalPx, unitRasters.map { it.metrics }) {
                textRasterizer.measure(it)
            }
            if (result == null) {
                layoutValid = false
                placedUnits = emptyList()
                activeFit = 1.0
                activeLineWidthWorld = 0.0
            } else {
                placedUnits = result.first
                val lineWidthWorld = result.second
                val rawFit = resolveProfileFrameFitScale(lineWidthWorld, layout.heroDistance, layout, aspect) *
                    pScale * scale
                activeFit = min(rawFit, resolveProfileMaxFitScale(lineWidthWorld, layout, aspect))
                activeLineWidthWorld = lineWidthWorld * activeFit
                layoutPlaced = placedUnits
                layoutFit = activeFit
                layoutWidthWorld = activeLineWidthWorld
                layoutLine = activeLine
                layoutUnits = units
                layoutRastersRef = unitRasters
                layoutScale = scale
                layoutPlacementScale = pScale
                layoutAspect = aspect
                layoutProfile = layout
                layoutValid = true
            }
        }
        return if (layoutValid) resolveTextLife(distance3(entry.position, camPos)) else 0.0
    }

    private fun clearPrefetchedUnits() {
        val arr = prefRasters
        for (i in arr.indices) {
            val r = arr[i] ?: continue
            DioramaGl.deleteTexture(r.baseTexture)
            DioramaGl.deleteTexture(r.glowTexture)
        }
        prefRasters = emptyArray()
        prefUnits = emptyList()
        prefCursor = 0
        prefSegKey = null
        prefLocal = -1
        prefFontKey = null
        prefEpoch = -1
        prefPreparedLine = null
    }

    private fun takePrefetchedUnits(
        segKey: String?, localIndex: Int, fontKey: String, epoch: Int,
        preparedLine: DioramaPrepared.Line?, units: List<LyricUnit>,
    ): List<UnitRaster>? {
        val arr = prefRasters
        if (prefCursor < arr.size) return null
        if (prefSegKey != segKey || prefLocal != localIndex || prefFontKey != fontKey ||
            prefEpoch != epoch || prefPreparedLine !== preparedLine) return null
        if (units.size != prefUnits.size) return null
        val out = ArrayList<UnitRaster>(arr.size)
        for (r in arr) out.add(r ?: return null)
        prefRasters = emptyArray()
        prefUnits = emptyList()
        prefCursor = 0
        prefSegKey = null; prefLocal = -1; prefFontKey = null; prefEpoch = -1; prefPreparedLine = null
        return out
    }

    private fun prefetchNextUnits(
        prepared: DioramaPrepared,
        resolved: ResolvedGlobalLine?,
        fontKey: String,
        linesEpoch: Int,
    ) {
        if (resolved == null) {
            if (prefRasters.isNotEmpty() || prefCursor > 0 || prefLocal != -1) clearPrefetchedUnits()
            return
        }
        val seg = resolved.segment
        val nextLocal = resolved.localIndex + 1
        val nextView = if (nextLocal < seg.span) seg.lines.getOrNull(nextLocal) else null
        val nextPrepared = if (nextView != null && nextView.fullText.isNotEmpty()) {
            prepared.lines.getOrNull(nextLocal)
        } else null
        if (nextView == null || nextPrepared == null || nextPrepared.view.fullText != nextView.fullText) {
            if (prefRasters.isNotEmpty() || prefCursor > 0 || prefLocal != -1) clearPrefetchedUnits()
            return
        }
        val same = prefSegKey == seg.key && prefLocal == nextLocal && prefFontKey == fontKey &&
            prefEpoch == linesEpoch && prefPreparedLine === nextPrepared
        if (!same) {
            clearPrefetchedUnits()
            prefSegKey = seg.key
            prefLocal = nextLocal
            prefFontKey = fontKey
            prefEpoch = linesEpoch
            prefPreparedLine = nextPrepared
            prefUnits = splitDioramaLyricUnits(nextView, nextPrepared.timeline)
            prefRasters = arrayOfNulls(prefUnits.size)
            prefCursor = 0
        }
        if (prefCursor >= prefRasters.size) return
        val unit = prefUnits[prefCursor]
        val bmp = textRasterizer.rasterUnit(unit.text)
        val baseTex = DioramaGl.uploadTextBitmap(bmp.base, maxAnisotropy)
        val glowTex = DioramaGl.uploadTextBitmap(bmp.glow, maxAnisotropy)
        bmp.base.recycle()
        bmp.glow.recycle()
        prefRasters[prefCursor] = UnitRaster(
            baseTex, glowTex,
            DioramaUnitRasterMetrics(bmp.advancePx, bmp.canvasWidthPx.toDouble(), bmp.canvasHeightPx.toDouble()),
        )
        prefCursor += 1
    }

    /**
     * 每帧渲染。
     *
     * @param owner 承载可变 sequencer 与转场 epoch 的宿主（GL 线程持有）。
     */
    fun render(
        prepared: DioramaPrepared,
        owner: DioramaSequencerStateHolder,
        now: Double, delta: Double, elapsedTime: Double,
        beatClock: DioramaBeatClock,
        bass: Double, mid: Double, treble: Double,
        showLyrics: Boolean,
    ) {
        val seq = owner.sequencer
        val globalIndex = owner.globalIndex
        val outgoingIndex = owner.transitionOutgoingIndex
        GLES30.glViewport(0, 0, width, height)
        val tuning = tuningFor(prepared)
        val motion = motionFor(prepared)
        updateTargetColors(prepared)

        // ─── 颜色阻尼 ─────────────────────────────────────────────────────────
        if (damped == null) damped = DampedColors(targetPrimary, targetAccent, targetSecondary, targetBackground)
        val k = 1 - exp(-DioramaConst.COLOR_DAMP_RATE * delta)
        damped!!.primary = damped!!.primary.lerp(targetPrimary, k)
        damped!!.accent = damped!!.accent.lerp(targetAccent, k)
        damped!!.secondary = damped!!.secondary.lerp(targetSecondary, k)
        damped!!.bg = damped!!.bg.lerp(targetBackground, k)
        val fog = damped!!.bg

        // ─── 音频包络 ─────────────────────────────────────────────────────────
        val audioK = motion.audioLevel
        val treble01 = min(1.0, treble) * audioK
        val power01 = min(1.0, bass) * audioK
        trebleEnv = DioramaConst.stepEnvelope(trebleEnv, treble01, 14.0, 3.2, delta)
        powerEnv = DioramaConst.stepEnvelope(powerEnv, power01, 18.0, 3.5, delta)

        // ─── 挂载 / 可见行（按序列修订号/读头/转场/weave 缓存）──────────────────
        val weave = resolveProfileWeave(motion, layout)
        val seqRev = seq.revision
        if (visibleSeqRevision != seqRev || visibleGlobal != globalIndex || !visibleOutgoingValid ||
            visibleOutgoing != outgoingIndex || visibleWeave != weave) {
            val total = totalGlobalLines(seq)
            val mounted = resolveDioramaMountedIndices(globalIndex, outgoingIndex, total)
            val visible = buildDioramaVisibleLines(seq, mounted, globalIndex, outgoingIndex, weave)
            visibleSeqRevision = seqRev
            visibleGlobal = globalIndex
            visibleOutgoing = outgoingIndex
            visibleOutgoingValid = true
            visibleWeave = weave
            mountedCache = mounted
            visibleLinesCache = visible
            var entry: VisibleLineEntry? = null
            for (e in visible) {
                if (e.index == globalIndex) { entry = e; break }
            }
            activeEntryCache = entry
            activeResolvedCache = resolveGlobal(seq, globalIndex)
            val laIndex = globalIndex + DioramaConst.LINES_AHEAD + 1
            val laText = resolveGlobal(seq, laIndex)?.line?.fullText ?: ""
            lookaheadIndexCache = if (laText.isNotEmpty()) laIndex else -1
            lookaheadTextCache = laText
        }
        val visibleLines = visibleLinesCache
        val mounted = mountedCache
        val activeResolved = activeResolvedCache
        val activeEntry = activeEntryCache
        val activeLine = activeResolved?.line
        val linesEpoch = activeSegment(seq)?.linesEpoch ?: 0

        val fontKey = fontKeyFor(prepared)
        lineRasterCache.setLookahead(lookaheadIndexCache, lookaheadTextCache)
        lineRasterCache.sync(visibleLines, globalIndex, fontKey, linesEpoch)
        if (outgoingIndex != null) lineRasterCache.ensureOutgoing(outgoingIndex, visibleLines)

        // ─── 当前行字素时间线 / 单元（按行缓存）──────────────────────────────────
        val localIndex = activeResolved?.localIndex ?: 0
        val preparedLine = if (activeLine != null && activeLine.fullText.isNotEmpty()) {
            prepared.lines.getOrNull(localIndex)
        } else null
        if (activeLine !== lineCacheLine || localIndex != lineCacheLocal || preparedLine !== lineCachePreparedLine) {
            lineCacheLine = activeLine
            lineCacheLocal = localIndex
            lineCachePreparedLine = preparedLine
            if (activeLine != null && preparedLine != null) {
                timelineCache = preparedLine.timeline
                renderEndSecCache = preparedLine.renderEndMs / 1000.0
                unitsCache = splitDioramaLyricUnits(activeLine, preparedLine.timeline)
            } else {
                timelineCache = emptyList()
                renderEndSecCache = activeLine?.endTime ?: 0.0
                unitsCache = emptyList()
            }
        }
        val timeline = timelineCache
        val units = unitsCache
        val renderEndSec = renderEndSecCache

        // ─── 相机 ─────────────────────────────────────────────────────────────
        cameraRig.update(
            resolved = activeResolved, timeline = timeline, renderEndSeconds = renderEndSec,
            now = now, delta = delta, elapsedTime = elapsedTime,
            activeLineWidth = activeLineWidthWorld, motion = motion,
            transitionEpoch = owner.transitionEpoch, aspect = aspect, layout = layout,
        )
        val camPos = cameraRig.position
        val camQuat = cameraRig.quaternion
        DioramaGl.viewMatrix(camPos, camQuat, view)

        // unit rasters cache by active line / font / epoch / index
        val needUnitRaster = activeLine != null && activeLine.fullText.isNotEmpty() &&
            (activeLine !== unitLine || preparedLine !== unitPreparedLine || fontKey != unitFontKey ||
                linesEpoch != unitEpoch || globalIndex != unitGlobal)
        if (needUnitRaster) {
            val adopted = takePrefetchedUnits(
                activeResolved?.segment?.key, localIndex, fontKey, linesEpoch, preparedLine, units,
            )
            if (adopted != null) {
                disposeUnitRasters()
                unitRasters = adopted
                lightVals = FloatArray(units.size); soulVals = FloatArray(units.size); hopUnit = -1
            } else {
                rebuildUnitRasters(units)
            }
            unitLine = activeLine
            unitPreparedLine = preparedLine
            unitFontKey = fontKey
            unitEpoch = linesEpoch
            unitGlobal = globalIndex
        } else if (activeLine == null || activeLine.fullText.isEmpty()) {
            if (unitRasters.isNotEmpty()) disposeUnitRasters()
            unitLine = null; unitPreparedLine = null; unitFontKey = null
            unitEpoch = -1; unitGlobal = -1
        }

        // keyword colors cache by active line / units / word colors / theme
        val keywordColors: Map<Int, Rgb>
        if (tuning.keywordColoringEnabled && activeLine != null) {
            val wordColors = prepared.wordColors
            if (wordColors !== matchersInput) {
                matchersInput = wordColors
                matchersCache = prepareDioramaKeywordMatchers(wordColors, true)
            }
            if (kwActive && kwLine === activeLine && kwUnits === units && kwWordColors === wordColors &&
                kwPrimary == targetPrimary && kwAccent == targetAccent && kwBackground == targetBackground) {
                keywordColors = kwColors
            } else {
                val resolved = resolveDioramaKeywordUnitColors(
                    activeLine.fullText, units, matchersCache, targetPrimary, targetAccent, targetBackground,
                )
                kwColors = resolved
                kwLine = activeLine
                kwUnits = units
                kwWordColors = wordColors
                kwPrimary = targetPrimary
                kwAccent = targetAccent
                kwBackground = targetBackground
                kwActive = true
                keywordColors = resolved
            }
        } else {
            kwActive = false
            keywordColors = emptyMap()
        }

        val unitLife = updateActiveLayout(prepared, activeLine, activeEntry, units, camPos)

        // ─── 绘制 ─────────────────────────────────────────────────────────────
        DioramaGl.clearTransparent(0f)
        meshProgram.begin(proj, fog)
        if (tuning.showParticles) drawMotes(seq, globalIndex, tuning, trebleEnv, powerEnv, fog, elapsedTime)
        if (showLyrics) drawNeighborLines(visibleLines, globalIndex, outgoingIndex, camPos, prepared.lyricsFontScale)
        meshProgram.end()

        drawParticles(prepared, tuning, motion, seq, globalIndex, outgoingIndex, now, delta, beatClock,
            bass, mid, treble, camPos, camQuat, fog, mounted)

        if (showLyrics && activeLine != null && activeEntry != null && units.isNotEmpty() && unitRasters.size == units.size) {
            meshProgram.begin(proj, fog)
            drawActiveUnits(activeEntry, units, unitRasters, placedUnits, activeFit, unitLife,
                now, delta, elapsedTime, powerEnv, damped!!, keywordColors, tuning, beatClock,
                prepared.beatStrength > 0f, camPos)
            meshProgram.end()
        }
        prefetchNextUnits(prepared, activeResolved, fontKey, linesEpoch)
    }

    // ─── 当前行栅格 ───────────────────────────────────────────────────────────
    private fun rebuildUnitRasters(units: List<LyricUnit>) {
        disposeUnitRasters()
        unitRasters = units.map { unit ->
            val bmp = textRasterizer.rasterUnit(unit.text)
            val baseTexture = DioramaGl.uploadTextBitmap(bmp.base, maxAnisotropy)
            val glowTexture = DioramaGl.uploadTextBitmap(bmp.glow, maxAnisotropy)
            // 像素已上传到纹理，两张原生位图立即回收，切行/切样式时不再留一堆 Bitmap 等 GC。
            bmp.base.recycle()
            bmp.glow.recycle()
            UnitRaster(
                baseTexture,
                glowTexture,
                DioramaUnitRasterMetrics(bmp.advancePx, bmp.canvasWidthPx.toDouble(), bmp.canvasHeightPx.toDouble()),
            )
        }
        lightVals = FloatArray(units.size); soulVals = FloatArray(units.size); hopUnit = -1
    }

    private fun disposeUnitRasters() {
        unitRasters.forEach { DioramaGl.deleteTexture(it.baseTexture); DioramaGl.deleteTexture(it.glowTexture) }
        unitRasters = emptyList()
    }

    // ─── motes ────────────────────────────────────────────────────────────────
    private fun drawMotes(
        seq: SequencerState, globalIndex: Int, tuning: DioramaTuning,
        trebleEnv: Double, powerEnv: Double, fog: Rgb, elapsedTime: Double,
    ) {
        val circ = resolveDioramaMoteCircumference(tuning.backgroundParticleCircumference.toDouble())
        val rad = resolveDioramaMoteRadial(tuning.backgroundParticleRadial.toDouble())
        val density = circ * rad
        val needed = DioramaConst.MOTE_WINDOW_LINES * density * 3
        if (motePositions.size != needed || circ != moteCircumference || rad != moteRadial) {
            if (moteVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(moteVbo), 0)
            motePositions = FloatArray(needed)
            val vbos = IntArray(1); GLES30.glGenBuffers(1, vbos, 0); moteVbo = vbos[0]
            writtenSlots = IntArray(DioramaConst.MOTE_WINDOW_LINES)
            writtenInitialized = false
            moteCircumference = circ; moteRadial = rad
        }
        val seed = activeSegment(seq)?.seed
        val dirty = recycleDioramaMoteWindow(motePositions, writtenSlots, seq, globalIndex, circ, rad)
        if (dirty || !writtenInitialized) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, moteVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, motePositions.size * 4, DioramaGl.makeFloatBuffer(motePositions), GLES30.GL_DYNAMIC_DRAW)
            GLES30.glBindVertexArray(moteVao)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
            GLES30.glBindVertexArray(0)
            writtenInitialized = true
        }
        val offset = Vec3(sin(elapsedTime * 0.17) * 0.12, sin(elapsedTime * 0.11 + 1.7) * 0.09, cos(elapsedTime * 0.13) * 0.12)
        val size = 0.03 * (1 + 0.42 * trebleEnv)
        val opacity = 0.16 + 0.18 * powerEnv
        val color = damped!!.secondary.lerp(damped!!.accent, 0.3)
        moteProgram.draw(moteVao, density * DioramaConst.MOTE_WINDOW_LINES, view, proj,
            offset, size, height, color, opacity, fog)
    }

    // ─── 邻行 ─────────────────────────────────────────────────────────────────
    private fun drawNeighborLines(
        visibleLines: List<VisibleLineEntry>, globalIndex: Int, outgoingIndex: Int?,
        camPos: Vec3, lyricsFontScale: Double,
    ) {
        var count = 0
        val dc = damped!!
        for (entry in visibleLines) {
            if (entry.index == globalIndex) continue
            val raster = lineRasterCache.get(entry.index) ?: continue
            val rawFit = resolveProfileFrameFitScale(raster.worldWidth, layout.heroDistance, layout, aspect) *
                entry.placement.scale * lyricsFontScale
            val fit = min(rawFit, resolveProfileMaxFitScale(raster.worldWidth, layout, aspect))
            val dist = distance3(entry.position, camPos)
            val life = resolveTextLife(dist)
            val opacity: Double
            val color: Rgb
            if (entry.isOutgoing) {
                opacity = resolveOutgoingLineOpacity(entry.index - (outgoingIndex ?: entry.index)) * life
                color = dc.primary
            } else {
                val offset = entry.index - globalIndex
                opacity = resolveNeighborLineOpacity(offset) * life
                color = if (offset < 0) dc.primary else dc.secondary
            }
            if (opacity <= 0.0005) continue
            val draw = if (count < neighborPool.size) neighborPool[count] else NeighborDraw().also { neighborPool.add(it) }
            draw.dist = dist
            draw.textureId = raster.textureId
            draw.color = color
            draw.opacity = opacity
            DioramaGl.mat4Compose(entry.position, entry.quaternion, raster.planeWidth * fit, raster.planeHeight * fit, 1.0, draw.model)
            DioramaGl.mat4Mul(view, draw.model, draw.mv)
            neighborOrder[count] = count
            count += 1
        }
        for (i in 1 until count) {
            val key = neighborOrder[i]
            val keyDist = neighborPool[key].dist
            var j = i - 1
            while (j >= 0 && neighborPool[neighborOrder[j]].dist < keyDist) {
                neighborOrder[j + 1] = neighborOrder[j]
                j -= 1
            }
            neighborOrder[j + 1] = key
        }
        neighborCount = count
        for (i in 0 until count) {
            val d = neighborPool[neighborOrder[i]]
            meshProgram.draw(d.mv, d.textureId, d.color, d.opacity, false, quadVao)
        }
    }

    // ─── 粒子 ─────────────────────────────────────────────────────────────────
    private fun drawParticles(
        prepared: DioramaPrepared, tuning: DioramaTuning, motion: DioramaMotionParams,
        seq: SequencerState, globalIndex: Int, outgoingIndex: Int?,
        now: Double, delta: Double, beatClock: DioramaBeatClock,
        bass: Double, mid: Double, treble: Double,
        camPos: Vec3, camQuat: Quat, fog: Rgb, mountedIndices: List<Int>,
    ) {
        if (!tuning.geometryVisibility.enabled) return
        val mode = tuning.geometryVisibility.mode
        val weave = resolveProfileWeave(motion, layout)
        val changed = particleSeqRevision != seq.revision || particleGlobal != globalIndex ||
            !particleOutgoingValid || particleOutgoing != outgoingIndex || particleMode != mode ||
            particleWeave != weave || particleSubMode != motion.subMode ||
            particleVisibility != tuning.geometryVisibility || particleScaleKey != tuning.particleScale ||
            particleDensityKey != tuning.particleDensity
        if (changed) {
            val clusters = if (mode == DioramaGeometryMode.CLOUDS) {
                buildDioramaParticleClusters(seq, mountedIndices, mode, motion, tuning.geometryVisibility, tuning.particleScale)
            } else emptyList()
            val spans = if (mode == DioramaGeometryMode.CORRIDOR) {
                buildDioramaCorridorSpans(seq, globalIndex, outgoingIndex, tuning.geometryVisibility, mode)
            } else emptyList()
            val has = clusters.isNotEmpty() || spans.isNotEmpty()
            if (has) {
                val data = if (mode == DioramaGeometryMode.CORRIDOR) {
                    buildDioramaCorridorGeometryData(spans, tuning.particleDensity)
                } else {
                    buildDioramaCloudGeometryData(clusters, tuning.particleDensity)
                }
                particles.uploadGeometry(data)
            }
            particleHasGeometry = has
            particleSeqRevision = seq.revision
            particleGlobal = globalIndex
            particleOutgoing = outgoingIndex
            particleOutgoingValid = true
            particleMode = mode
            particleWeave = weave
            particleSubMode = motion.subMode
            particleVisibility = tuning.geometryVisibility
            particleScaleKey = tuning.particleScale
            particleDensityKey = tuning.particleDensity
        }
        if (!particleHasGeometry) return
        particles.updateAndDraw(
            mode = mode,
            bass = bass, mid = mid, treble = treble,
            audioLevel = motion.audioLevel,
            now = now, delta = delta,
            transitionActive = outgoingIndex != null,
            readHeadLine = globalIndex,
            resetKey = activeSegment(seq)?.key ?: "x",
            beatClock = beatClock,
            view = view, proj = proj, cameraPos = camPos,
            viewportHeight = height,
            glowEnabled = tuning.particleGlowEnabled, glowIntensity = tuning.particleGlowIntensity,
            primary = targetPrimary, accent = targetAccent,
            secondary = targetSecondary, background = fog,
        )
    }

    // ─── 当前行逐单元 ─────────────────────────────────────────────────────────
    private fun drawActiveUnits(
        entry: VisibleLineEntry,
        units: List<LyricUnit>,
        rasters: List<UnitRaster>,
        placed: List<PlacedUnitSlot>,
        activeFit: Double,
        life: Double,
        now: Double, delta: Double, elapsedTime: Double, powerEnv: Double,
        dampedColors: DampedColors,
        keywordColors: Map<Int, Rgb>,
        tuning: DioramaTuning,
        beatClock: DioramaBeatClock,
        beatReactive: Boolean,
        camPos: Vec3,
    ) {
        if (shouldResetDioramaUnitState(prevActiveGlobal, entry.index, lightVals.size, units.size)) {
            lightVals = FloatArray(units.size); soulVals = FloatArray(units.size); hopUnit = -1
        }
        prevActiveGlobal = entry.index
        val lv = lightVals; val sv = soulVals

        DioramaGl.mat4Compose(entry.position, entry.quaternion, activeFit, activeFit, 1.0, groupModel)
        DioramaGl.mat4Mul(view, groupModel, groupView)

        // 渐变/辉光/灵魂颜色轴（上游调色）
        val gradientStrength = min(1.5, tuning.gradientIntensity)
        val tintSeparation = absRgb(dampedColors.accent - dampedColors.primary)
        var sungTint = dampedColors.accent
        if (tintSeparation < 0.4) {
            val deficit = 1 - tintSeparation / 0.4
            val primaryLum = (dampedColors.primary.r + dampedColors.primary.g + dampedColors.primary.b) / 3
            val accentLum = (dampedColors.accent.r + dampedColors.accent.g + dampedColors.accent.b) / 3
            val targetLum = if (primaryLum > 0.5) accentLum * (1 - 0.5 * deficit) else accentLum + (1 - accentLum) * 0.55 * deficit
            sungTint = sungTint.lerp(Rgb(targetLum, targetLum, targetLum), deficit)
        }
        val gradHot01 = DioramaConst.clamp01((gradientStrength - 0.1) / 1.4)
        val gradDeep = sungTint * (0.8 - 0.18 * gradHot01)
        val breath = 0.9 + 0.1 * sin(elapsedTime * 1.9)

        // hop（智能动感）
        val fired = beatClock.firedBeats()
        if (beatReactive && hopBeats != null && fired > hopBeats!!) {
            var picked = -1
            for (index in units.indices) {
                if (units[index].startTime <= now) picked = index
            }
            hopUnit = picked
        }
        hopBeats = fired
        val hop = if (beatReactive) resolveDioramaLyricHop(beatClock.scaledBeatImpact, beatClock.scaledDownbeatImpact) else 0.0

        glowCount = 0; soulCount = 0; baseCount = 0
        for (i in units.indices) {
            val u = units[i]
            val raster = rasters[i]
            val slot = placed.getOrNull(i) ?: continue
            val isCurrent = now >= u.startTime && now < u.endTime
            val sung = now >= u.endTime
            val span = maxOf(u.endTime - u.startTime, 0.001)
            val sungMix = if (sung) 1.0 else if (isCurrent) DioramaConst.clamp01((now - u.startTime) / span) else 0.0
            lv[i] = DioramaConst.stepEnvelope(lv[i].toDouble(), if (isCurrent) 1.0 else 0.0, 14.0, 4.5, delta).toFloat()
            val gradientEnergy = resolveGradientEnergy(now, u) * gradientStrength
            val baseOpacity = minOf(1.0, (0.5 + (0.92 - 0.5) * sungMix + 0.08 * minOf(1.0, gradientEnergy)) * life)
            val target = keywordColors[i] ?: if (tuning.gradientIntensity > 0) gradDeep else sungTint
            val progress = if (tuning.gradientIntensity > 0) gradientEnergy else lv[i] * 1.15
            val baseColor = resolveDioramaUnitFill(dampedColors.primary, target, progress)

            val lift = if (i == hopUnit) hop * slot.height else 0.0
            val planeW = slot.width
            val planeH = slot.height

            // 辉光（renderOrder 17）
            val glowStrength = min(1.5, tuning.glowIntensity)
            val glowLevel = lv[i] * life * breath * (0.6 + 0.4 * powerEnv) * glowStrength
            if (glowLevel > 0.012) {
                val p = planeAt(glowPlanes, glowCount++)
                DioramaGl.mat4TranslateScale(slot.centerX, lift, -0.01, planeW, planeH, p.local)
                DioramaGl.mat4Mul(groupView, p.local, p.mv)
                p.textureId = raster.glowTexture
                p.color = baseColor
                p.opacity = minOf(1.0, 0.9 * glowLevel)
                p.additive = true
            }
            // 灵魂（renderOrder 18）
            sv[i] = DioramaConst.stepEnvelope(sv[i].toDouble(), if (isCurrent) 1.0 else 0.0, 12.0, 2.2, delta).toFloat()
            val soulStrength = min(1.5, tuning.soulIntensity)
            val flightMix = if (sung) DioramaConst.smoothstep01(DioramaConst.clamp01((now - u.endTime) / 0.5)) else 0.0
            val activeReach = if (tuning.soulActiveEnabled) soulStrength else 0.0
            val onGlyph = (1 - flightMix) * activeReach
            val flown = flightMix * soulStrength
            val soulOpacity = minOf(1.0, 0.6 * life * sv[i] * (onGlyph + flown))
            if (soulOpacity > 0.015) {
                val soulLift = DioramaConst.LINE_FONT_SIZE * (0.06 * onGlyph + 0.5 * flown)
                val swell = 1 + 0.1 * onGlyph + 0.3 * flown
                val p = planeAt(soulPlanes, soulCount++)
                DioramaGl.mat4TranslateScale(slot.centerX, lift + soulLift, -0.005, planeW * swell, planeH * swell, p.local)
                DioramaGl.mat4Mul(groupView, p.local, p.mv)
                p.textureId = raster.baseTexture
                p.color = baseColor
                p.opacity = soulOpacity
                p.additive = true
            }
            val p = planeAt(basePlanes, baseCount++)
            DioramaGl.mat4TranslateScale(slot.centerX, lift, 0.0, planeW, planeH, p.local)
            DioramaGl.mat4Mul(groupView, p.local, p.mv)
            p.textureId = raster.baseTexture
            p.color = baseColor
            p.opacity = baseOpacity
            p.additive = false
        }
        for (i in 0 until glowCount) {
            val p = glowPlanes[i]
            meshProgram.draw(p.mv, p.textureId, p.color, p.opacity, true, quadVao)
        }
        for (i in 0 until soulCount) {
            val p = soulPlanes[i]
            meshProgram.draw(p.mv, p.textureId, p.color, p.opacity, true, quadVao)
        }
        for (i in 0 until baseCount) {
            val p = basePlanes[i]
            meshProgram.draw(p.mv, p.textureId, p.color, p.opacity, false, quadVao)
        }
    }

    fun release() {
        disposeUnitRasters()
        clearPrefetchedUnits()
        if (moteVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(moteVbo), 0)
        if (moteVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(moteVao), 0)
        lineRasterCache.disposeAll()
        particles.release()
        if (::meshProgram.isInitialized) GLES30.glDeleteProgram(meshProgram.program)
        if (::moteProgram.isInitialized) GLES30.glDeleteProgram(moteProgram.program)
        if (quadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
    }
}

/** 逐单元颜色差（线性 RGB 分量绝对值和）。 */
private fun absRgb(c: Rgb): Double = abs(c.r) + abs(c.g) + abs(c.b)

private fun length(v: Vec3): Double = hypot(hypot(v.x, v.y), v.z)
