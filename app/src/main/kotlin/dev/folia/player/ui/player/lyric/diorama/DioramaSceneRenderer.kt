package dev.folia.player.ui.player.lyric.diorama

import android.opengl.GLES30
import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaGeometryMode
import dev.folia.domain.lyrics.diorama.DioramaLayoutProfile
import dev.folia.domain.lyrics.diorama.DioramaLine
import dev.folia.domain.lyrics.diorama.DioramaMotionParams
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
        clusterKey = null; unitRasterKey = null; writtenInitialized = false
        cameraRig.reset()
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

    private fun motionFor(prepared: DioramaPrepared): DioramaMotionParams {
        val t = prepared.tuning
        val key = "${t.cameraSpeed}|${t.motionAmount}|${t.audioReactivity}|${prepared.intensityKey}"
        if (motionCacheKey == key && cachedMotion != null) return cachedMotion!!
        val m = resolveDioramaMotionParams(t, prepared.intensityKey)
        motionCacheKey = key; cachedMotion = m
        return m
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
        // 每帧声明一次 viewport：别的样式/外部代码可能改过 GL viewport，且转屏后必须与投影 aspect 对齐。
        GLES30.glViewport(0, 0, width, height)
        val tuning = prepared.tuning.sanitized()
        val motion = motionFor(prepared)

        // ─── 颜色阻尼 ─────────────────────────────────────────────────────────
        val targetPrimary = fromHex(prepared.primaryColor)
        val targetAccent = fromHex(prepared.accentColor)
        val targetSecondary = fromHex(prepared.secondaryColor)
        val targetBg = fromHex(prepared.backgroundColor)
        if (damped == null) damped = DampedColors(targetPrimary, targetAccent, targetSecondary, targetBg)
        val k = 1 - exp(-DioramaConst.COLOR_DAMP_RATE * delta)
        damped!!.primary = damped!!.primary.lerp(targetPrimary, k)
        damped!!.accent = damped!!.accent.lerp(targetAccent, k)
        damped!!.secondary = damped!!.secondary.lerp(targetSecondary, k)
        damped!!.bg = damped!!.bg.lerp(targetBg, k)
        val fog = damped!!.bg

        // ─── 音频包络（上游 0..255 → 0..1）──────────────────────────────────
        val audioK = motion.audioLevel
        val treble01 = min(1.0, treble) * audioK
        val power01 = min(1.0, bass) * audioK // 上游 audioPower=(bass+lowMid)/2，本端以 bass 近似
        trebleEnv = DioramaConst.stepEnvelope(trebleEnv, treble01, 14.0, 3.2, delta)
        powerEnv = DioramaConst.stepEnvelope(powerEnv, power01, 18.0, 3.5, delta)

        // ─── 挂载 / 可见行 ────────────────────────────────────────────────────
        val total = totalGlobalLines(seq)
        val mounted = resolveDioramaMountedIndices(globalIndex, outgoingIndex, total)
        val visibleLines = buildDioramaVisibleLines(
            seq, mounted, globalIndex, outgoingIndex, resolveProfileWeave(motion, layout),
        )
        val activeResolved = resolveGlobal(seq, globalIndex)
        val activeEntry = visibleLines.firstOrNull { it.index == globalIndex }
        val activeLine = activeResolved?.line
        val linesEpoch = activeSegment(seq)?.linesEpoch ?: 0

        val fontKey = "${prepared.fontStyleKey}|${prepared.fontWeight}"
        lineRasterCache.sync(visibleLines, globalIndex, fontKey, linesEpoch)
        if (outgoingIndex != null) lineRasterCache.ensureOutgoing(outgoingIndex, visibleLines)

        // ─── 当前行字素时间线 / 单元 ──────────────────────────────────────────
        var timeline = emptyList<Pair<Long, Long>>()
        var units = emptyList<LyricUnit>()
        var renderEndSec = (activeLine?.endTime ?: 0.0)
        if (activeLine != null && activeLine.fullText.isNotEmpty()) {
            val localIndex = activeResolved?.localIndex ?: 0
            val preparedLine = prepared.lines.getOrNull(localIndex)
            if (preparedLine != null) {
                val t = LyricGraphemeTiming.buildLineGraphemeTimeline(preparedLine.parsed)
                timeline = t.map { it.startMs to it.endMs }
                renderEndSec = preparedLine.renderEndMs / 1000.0
                units = splitDioramaLyricUnits(activeLine, t)
            }
        }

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

        // ─── 当前行栅格 ───────────────────────────────────────────────────────
        val unitKey = "${activeLine?.fullText ?: ""}|$fontKey|$linesEpoch|$globalIndex"
        if (activeLine != null && activeLine.fullText.isNotEmpty() && unitKey != unitRasterKey) {
            rebuildUnitRasters(units)
            unitRasterKey = unitKey
        } else if (activeLine == null || activeLine.fullText.isEmpty()) {
            disposeUnitRasters(); unitRasterKey = null
        }

        // 关键字着色（用 colorTargets，与上游一致）
        val keywordColors = if (tuning.keywordColoringEnabled && activeLine != null) {
            val matchers = prepareDioramaKeywordMatchers(prepared.wordColors, true)
            resolveDioramaKeywordUnitColors(activeLine.fullText, units, matchers, targetPrimary, targetAccent, targetBg)
        } else emptyMap()

        // ─── 当前行布局 + fit ─────────────────────────────────────────────────
        var unitLife = 0.0
        var activeFit = 1.0
        if (activeLine != null && activeEntry != null && unitRasters.size == units.size && units.isNotEmpty()) {
            val totalPx = textRasterizer.measure(activeLine.fullText)
            val layout = layoutDioramaActiveUnits(activeLine, units, totalPx, unitRasters.map { it.metrics }) {
                textRasterizer.measure(it)
            }
            if (layout != null) {
                placedUnits = layout.first
                val lineWidthWorld = layout.second
                val rawFit = resolveProfileFrameFitScale(lineWidthWorld, this@DioramaSceneRenderer.layout.heroDistance, this@DioramaSceneRenderer.layout, aspect) *
                    activeEntry.placement.scale * prepared.lyricsFontScale
                // 兜底：乘完 placement.scale / lyricsFontScale 后仍不能超过「镜头最近处」的可视宽度，
                // 否则手机竖屏整行会左右出框（桌面宽屏因 fit 被上限顶住而不显）。
                activeFit = min(
                    rawFit,
                    resolveProfileMaxFitScale(lineWidthWorld, this@DioramaSceneRenderer.layout, aspect),
                )
                activeLineWidthWorld = lineWidthWorld * activeFit
                unitLife = resolveTextLife(length(activeEntry.position - camPos))
            }
        } else {
            activeLineWidthWorld = 0.0
        }

        // ─── 绘制 ─────────────────────────────────────────────────────────────
        DioramaGl.clearTransparent(0f)
        meshProgram.begin(proj, fog)
        if (tuning.showParticles) drawMotes(seq, globalIndex, tuning, trebleEnv, powerEnv, fog, elapsedTime)
        if (showLyrics) drawNeighborLines(visibleLines, globalIndex, outgoingIndex, camPos, prepared.lyricsFontScale)
        meshProgram.end()

        drawParticles(prepared, tuning, motion, seq, globalIndex, outgoingIndex, now, delta, beatClock,
            bass, mid, treble, camPos, camQuat, fog)

        if (showLyrics && activeLine != null && activeEntry != null && units.isNotEmpty() && unitRasters.size == units.size) {
            meshProgram.begin(proj, fog)
            drawActiveUnits(activeEntry, units, unitRasters, placedUnits, activeFit, unitLife,
                now, delta, elapsedTime, powerEnv, damped!!, keywordColors, tuning, beatClock,
                prepared.beatStrength > 0f, camPos)
            meshProgram.end()
        }
    }

    // ─── 当前行栅格 ───────────────────────────────────────────────────────────
    private fun rebuildUnitRasters(units: List<LyricUnit>) {
        disposeUnitRasters()
        unitRasters = units.map { unit ->
            val bmp = textRasterizer.rasterUnit(unit.text)
            UnitRaster(
                DioramaGl.uploadTextBitmap(bmp.base, maxAnisotropy),
                DioramaGl.uploadTextBitmap(bmp.glow, maxAnisotropy),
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
        val drawables = ArrayList<Pair<Double, () -> Unit>>()
        for (entry in visibleLines) {
            if (entry.index == globalIndex) continue
            val raster = lineRasterCache.get(entry.index) ?: continue
            val rawFit = resolveProfileFrameFitScale(raster.worldWidth, layout.heroDistance, layout, aspect) *
                entry.placement.scale * lyricsFontScale
            val fit = min(rawFit, resolveProfileMaxFitScale(raster.worldWidth, layout, aspect))
            val life = resolveTextLife(length(entry.position - camPos))
            val opacity: Double
            val color: Rgb
            if (entry.isOutgoing) {
                opacity = resolveOutgoingLineOpacity(entry.index - (outgoingIndex ?: entry.index)) * life
                color = damped!!.primary
            } else {
                val offset = entry.index - globalIndex
                opacity = resolveNeighborLineOpacity(offset) * life
                color = if (offset < 0) damped!!.primary else damped!!.secondary
            }
            if (opacity <= 0.0005) continue
            // 邻行 plane 必须用栅格的真实宽高比（上游 planeGeometry=[canvasWidthPx*worldPerPx,
            // canvasHeightPx*worldPerPx] 再 scale.setScalar(fit)）。之前误用单位方形 quad × (fit,fit)，
            // 把宽幅整行文字压成正方形，远端缩小后采样成竖排条纹/点阵马赛克。
            val model = DioramaGl.mat4Compose(
                entry.position, entry.quaternion,
                raster.planeWidth * fit, raster.planeHeight * fit, 1.0,
            )
            val mv = DioramaGl.mat4Mul(view, model)
            val dist = length(entry.position - camPos)
            drawables += dist to {
                meshProgram.draw(mv, raster.textureId, color, opacity, additive = false, quadVao = quadVao)
            }
        }
        drawables.sortByDescending { it.first }
        drawables.forEach { it.second() }
    }

    // ─── 粒子 ─────────────────────────────────────────────────────────────────
    private fun drawParticles(
        prepared: DioramaPrepared, tuning: DioramaTuning, motion: DioramaMotionParams,
        seq: SequencerState, globalIndex: Int, outgoingIndex: Int?,
        now: Double, delta: Double, beatClock: DioramaBeatClock,
        bass: Double, mid: Double, treble: Double,
        camPos: Vec3, camQuat: Quat, fog: Rgb,
    ) {
        if (!tuning.geometryVisibility.enabled) return
        val mode = tuning.geometryVisibility.mode
        val total = totalGlobalLines(seq)
        val mounted = resolveDioramaMountedIndices(globalIndex, outgoingIndex, total)
        val clusters = if (mode == DioramaGeometryMode.CLOUDS) {
            buildDioramaParticleClusters(seq, mounted, mode, motion, tuning.geometryVisibility, tuning.particleScale)
        } else emptyList()
        val spans = if (mode == DioramaGeometryMode.CORRIDOR) {
            buildDioramaCorridorSpans(seq, globalIndex, outgoingIndex, tuning.geometryVisibility, mode)
        } else emptyList()
        if (clusters.isEmpty() && spans.isEmpty()) return

        val key = "${activeSegment(seq)?.key}|${clusters.size}|${spans.size}|${tuning.particleDensity}|$mode"
        if (key != clusterKey) {
            val data = if (mode == DioramaGeometryMode.CORRIDOR) {
                buildDioramaCorridorGeometryData(spans, tuning.particleDensity)
            } else {
                buildDioramaCloudGeometryData(clusters, tuning.particleDensity)
            }
            particles.uploadGeometry(data)
            clusterKey = key
        }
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
            primary = fromHex(prepared.primaryColor), accent = fromHex(prepared.accentColor),
            secondary = fromHex(prepared.secondaryColor), background = fog,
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

        val groupModel = DioramaGl.mat4Compose(entry.position, entry.quaternion, activeFit, activeFit, 1.0)
        val groupView = DioramaGl.mat4Mul(view, groupModel)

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
            units.forEachIndexed { index, u -> if (u.startTime <= now) picked = index }
            hopUnit = picked
        }
        hopBeats = fired
        val hop = if (beatReactive) resolveDioramaLyricHop(beatClock.scaledBeatImpact, beatClock.scaledDownbeatImpact) else 0.0

        data class Plane(val order: Int, val dist: Double, val mv: FloatArray, val tex: Int, val color: Rgb, val opacity: Double, val additive: Boolean)
        val planes = ArrayList<Plane>()
        val dist = length(entry.position - camPos)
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
                val glowLocal = DioramaGl.mat4TranslateScale(slot.centerX, lift, -0.01, planeW, planeH)
                planes += Plane(17, dist, DioramaGl.mat4Mul(groupView, glowLocal), raster.glowTexture,
                    baseColor, minOf(1.0, 0.9 * glowLevel), true)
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
                val soulLocal = DioramaGl.mat4TranslateScale(slot.centerX, lift + soulLift, -0.005, planeW * swell, planeH * swell)
                planes += Plane(18, dist, DioramaGl.mat4Mul(groupView, soulLocal), raster.baseTexture,
                    baseColor, soulOpacity, true)
            }
            // 本体（renderOrder 19）
            val baseLocal = DioramaGl.mat4TranslateScale(slot.centerX, lift, 0.0, planeW, planeH)
            planes += Plane(19, dist, DioramaGl.mat4Mul(groupView, baseLocal), raster.baseTexture,
                baseColor, baseOpacity, false)
        }
        planes.sortWith(compareBy<Plane> { it.order }.thenByDescending { it.dist })
        planes.forEach { meshProgram.draw(it.mv, it.tex, it.color, it.opacity, it.additive, quadVao) }
    }

    fun release() {
        disposeUnitRasters()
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
