package dev.folia.player.ui.player.lyric.tempera

import android.content.Context
import android.graphics.Typeface
import android.opengl.GLES30
import android.util.Log
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.lyrics.tempera.TemperaCredits
import dev.folia.domain.lyrics.tempera.TemperaCreditsFrame
import dev.folia.domain.lyrics.tempera.TemperaCreditsItemFrame
import dev.folia.domain.lyrics.tempera.TemperaCreditsMetadata
import dev.folia.domain.lyrics.tempera.TemperaCreditsNode
import dev.folia.domain.lyrics.tempera.TemperaCreditsOptions
import dev.folia.domain.lyrics.tempera.TemperaCreditsPoster
import dev.folia.domain.lyrics.tempera.TemperaDifferenceSpec
import dev.folia.domain.lyrics.tempera.TemperaDrawNode
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.domain.lyrics.tempera.TemperaGeometry
import dev.folia.domain.lyrics.tempera.TemperaGlyphMotionFrame
import dev.folia.domain.lyrics.tempera.TemperaGroupTransform
import dev.folia.domain.lyrics.tempera.TemperaInkFlash
import dev.folia.domain.lyrics.tempera.TemperaInkNoise
import dev.folia.domain.lyrics.tempera.TemperaMotion
import dev.folia.domain.lyrics.tempera.TemperaOverlay
import dev.folia.domain.lyrics.tempera.TemperaPalette
import dev.folia.domain.lyrics.tempera.TemperaPaletteResolver
import dev.folia.domain.lyrics.tempera.TemperaProgramCompiler
import dev.folia.domain.lyrics.tempera.TemperaRandom
import dev.folia.domain.lyrics.tempera.TemperaRgb
import dev.folia.domain.lyrics.tempera.TemperaSceneFrame
import dev.folia.domain.lyrics.tempera.TemperaSceneFilters
import dev.folia.domain.lyrics.tempera.TemperaShape
import dev.folia.domain.lyrics.tempera.TemperaShapes
import dev.folia.domain.lyrics.tempera.TemperaShotFrame
import dev.folia.domain.lyrics.tempera.TemperaTransitionFrame
import dev.folia.domain.lyrics.tempera.TemperaTransitionKind
import dev.folia.domain.lyrics.tempera.TemperaTuning
import dev.folia.gl.GlTextureView
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 凝彩渲染器：上游 `createTemperaPixiRuntime.ts` + `temperaSceneBuilder.ts` 的原生 GLES 3.0 实现。
 *
 * 线程模型与 `GlTextureView` 一致，所有字段只在 GL 线程改动；
 * Compose 侧只写 `TemperaView` 的 volatile 字段，这里每帧轮询对比。
 */
internal class TemperaRenderer(
    private val context: Context,
    private val view: TemperaView,
) : GlTextureView.Renderer {

    // ─── 时钟与尺寸 ────────────────────────────────────────────────────────────
    private val playClock = LyricPlaybackClock()
    private var lastNowSec = 0.0
    private var surfaceW = 0
    private var surfaceH = 0
    private var density = 1.0
    private var widthDp = 0.0
    private var heightDp = 0.0
    /** 逻辑视口（dp 并夹到 ≥320×240，与上游 host 尺寸一致）。 */
    private var width = 0.0
    private var height = 0.0
    private var sized = false

    @Volatile
    private var destroyRequested = false
    private var glReady = false
    private var errorReported = false

    // ─── 样式/歌曲输入（GL 线程缓存，与 view volatile 字段对比） ───────────────
    private var renderScale = 1.0
    private var renderResolution = 1.0
    private var currentTuning: TemperaTuning = TemperaTuning.DEFAULT
    private var currentMetadata: TemperaCreditsMetadata = TemperaCreditsMetadata()
    private var currentPrepared: TemperaPrepared? = null
    private var liveSong: TemperaSongCtx? = null
    private var activeParagraphIndex = -1
    private var creditsPoster: TemperaCreditsPoster? = null
    private var creditsPalette: TemperaPalette? = null
    private var pending: TemperaPendingSwap? = null
    /** 交接进行中又收到新歌：等当前交接落幕后按宿主 drainSong 的语义继续换到最新这首。 */
    private var queuedSong: TemperaSongCtx? = null
    private val scenes = LinkedHashMap<Int, TemperaGpuScene>()
    private val retiredScenes = ArrayDeque<TemperaGpuScene>()
    private var depthOn = false
    private var depthMix = 0.0
    private var depthMixAt: Double? = null
    private var rebakeDeadlineSec: Double? = null
    private var lastDrumHits: TemperaDrumHits? = null
    private var drumTimeline: TemperaInkFlash.Timeline? = null

    // ─── GL 资源 ────────────────────────────────────────────────────────────────
    private var batch: TemperaFillBatch? = null
    private var painter: TemperaShapePainter? = null
    private var atlas: TemperaGlyphAtlas? = null
    private var blitPass: TemperaFullscreenProgram? = null
    private var diffPass: TemperaFullscreenProgram? = null
    private var lensPass: TemperaFullscreenProgram? = null
    private var noisePass: TemperaFullscreenProgram? = null
    private var contrastPass: TemperaFullscreenProgram? = null
    private var rgbShiftPass: TemperaFullscreenProgram? = null
    private var vignettePass: TemperaFullscreenProgram? = null
    private var blurPass: TemperaFullscreenProgram? = null
    private var inkPass: TemperaFullscreenProgram? = null
    private val uploadedImages = HashMap<String, TemperaUploadedImage>()
    private var inkTextures: Array<Int>? = null

    private var sceneTarget = TemperaManagedTarget(stencil = true)
    private var frameTarget = TemperaManagedTarget(stencil = false)
    private var pingA = TemperaManagedTarget(stencil = false)
    private var pingB = TemperaManagedTarget(stencil = false)
    private var textTarget = TemperaManagedTarget(stencil = false)
    private var backdropTarget = TemperaManagedTarget(stencil = false)
    private var titleTarget = TemperaManagedTarget(stencil = false)

    // ─── 帧内临时数据 ───────────────────────────────────────────────────────────
    private data class GlyphFrame(
        val glyph: TemperaGlyphView,
        val motion: TemperaGlyphMotionFrame,
        val shade: Double,
        val x: Double,
        val y: Double,
        val depthX: Double,
        val depthY: Double,
    )

    private data class TopEntry(
        val order: Int,
        val kind: Int,
        val group: TemperaGroupTransform?,
        val itemIndex: Int,
    )

    // ═══════════════════════════════════════════════════════════════════════════
    // GlTextureView.Renderer
    // ═══════════════════════════════════════════════════════════════════════════

    override fun onSurfaceCreated() {
        destroyRequested = false
        // 新上下文：旧 GL 对象已随旧上下文失效，只丢引用，不向新上下文 glDelete 旧 id。
        releaseReferencesOnContextLoss()
        try {
            val fillBatch = TemperaFillBatch()
            val shapePainter = TemperaShapePainter(fillBatch)
            val glyphAtlas = TemperaGlyphAtlas(renderResolution.toFloat())
            glyphAtlas.create()
            glyphAtlas.setOnClearFlush { fillBatch.flush() }
            batch = fillBatch
            painter = shapePainter
            atlas = glyphAtlas
            blitPass = TemperaFullscreenProgram(TemperaShaders.BLIT)
            diffPass = TemperaFullscreenProgram(TemperaShaders.DIFFERENCE)
            lensPass = TemperaFullscreenProgram(TemperaShaders.LENS)
            noisePass = TemperaFullscreenProgram(TemperaShaders.NOISE)
            contrastPass = TemperaFullscreenProgram(TemperaShaders.CONTRAST)
            rgbShiftPass = TemperaFullscreenProgram(TemperaShaders.RGB_SHIFT)
            vignettePass = TemperaFullscreenProgram(TemperaShaders.VIGNETTE)
            blurPass = TemperaFullscreenProgram(TemperaShaders.BLUR)
            inkPass = TemperaFullscreenProgram(TemperaShaders.INK_FLASH)
            lastNowSec = 0.0
            depthMixAt = null
            // 上游在运行时创建时按当前「墨染奥行」效果强度立即定下 depthOn / depthMix。
            depthOn = view.inkStrength > 0.0
            depthMix = if (depthOn) 1.0 else 0.0
            sized = false
            errorReported = false
            glReady = true
        } catch (t: Throwable) {
            Log.e(TAG, "凝彩 GL 资源初始化失败", t)
            glReady = false
            runCatching { releaseGlResources() }
        }
    }

    override fun onSurfaceChanged(w: Int, h: Int) {
        surfaceW = w
        surfaceH = h
        if (surfaceW <= 0 || surfaceH <= 0) return
        val rawDensity = view.resources.displayMetrics.density.toDouble()
        density = if (rawDensity > 0.0 && rawDensity.isFinite()) rawDensity else 1.0
        val ndpW = surfaceW / density
        val ndpH = surfaceH / density
        val nW = max(ndpW, 320.0)
        val nH = max(ndpH, 240.0)
        val changed = !sized || nW != width || nH != height || ndpW != widthDp || ndpH != heightDp
        if (!changed) return
        widthDp = ndpW
        heightDp = ndpH
        width = nW
        height = nH
        sized = true
        if (!glReady) {
            view.onSurfaceSize?.invoke(widthDp, heightDp)
            return
        }
        // resizeToHost：丢弃 staged、清空场景、重算分辨率、重建图集与海报、释放离屏目标。
        dropStaged()
        clearScenes()
        renderScale = TemperaRenderQuality.resolveOverrideScale(currentTuning.render.scale)
        val nextResolution = TemperaRenderQuality.resolveTemperaRenderResolution(width, height, currentTuning, renderScale)
        val resolutionChanged = nextResolution != renderResolution
        renderResolution = nextResolution
        if (resolutionChanged || atlas == null) recreateAtlas()
        releaseManagedTargets()
        refreshCreditsFromSceneCache()
        view.onSurfaceSize?.invoke(widthDp, heightDp)
    }

    override fun onDrawFrame() {
        if (destroyRequested) {
            if (glReady) {
                runCatching { releaseGlResources() }
            } else {
                runCatching { releaseReferencesOnContextLoss() }
            }
            return
        }
        if (!glReady) return
        val now = System.nanoTime() / 1_000_000_000.0
        try {
            if (surfaceW <= 0 || surfaceH <= 0 || !sized) {
                clearDefaultSurface()
                return
            }
            if (lastNowSec == 0.0) lastNowSec = now
            val playing = view.playing
            val dt = if (playing) max(0.0, min(0.5, now - lastNowSec)) else 0.0
            lastNowSec = now
            val audioClock = view.audioClock
            val time = if (audioClock != null) {
                audioClock.positionMs() / 1000.0
            } else {
                playClock.anchor(view.positionMs / 1000.0)
                if (playing) playClock.advance(dt)
                playClock.seconds
            }

            syncInputs(now)
            renderFrame(time, now)
            errorReported = false
        } catch (t: Throwable) {
            if (!errorReported) {
                errorReported = true
                Log.e(TAG, "凝彩渲染帧异常（跳过本帧，后续继续）", t)
            }
            runCatching { clearDefaultSurface() }
        }
    }

    /** 主线程（onDetachedFromWindow）调用：只置标记，GL 清理留给 GL 线程/上下文释放。 */
    fun destroy() {
        destroyRequested = true
    }

    override fun onReleased() {
        // GL 线程、上下文仍 current：同步释放场景缓存、图集（回收位图）、离屏目标与全部程序。
        destroyRequested = true
        if (glReady) {
            runCatching { releaseGlResources() }
        } else {
            runCatching { releaseReferencesOnContextLoss() }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // 资源生命周期
    // ═══════════════════════════════════════════════════════════════════════════

    private fun releaseReferencesOnContextLoss() {
        glReady = false
        batch = null
        painter = null
        atlas = null
        blitPass = null
        diffPass = null
        lensPass = null
        noisePass = null
        contrastPass = null
        rgbShiftPass = null
        vignettePass = null
        blurPass = null
        inkPass = null
        uploadedImages.clear()
        inkTextures = null
        pending?.staged?.release()
        pending = null
        queuedSong = null
        scenes.clear()
        retiredScenes.clear()
        activeParagraphIndex = -1
        creditsPoster = null
        creditsPalette = null
        rebakeDeadlineSec = null
        sceneTarget = TemperaManagedTarget(stencil = true)
        frameTarget = TemperaManagedTarget(stencil = false)
        pingA = TemperaManagedTarget(stencil = false)
        pingB = TemperaManagedTarget(stencil = false)
        textTarget = TemperaManagedTarget(stencil = false)
        backdropTarget = TemperaManagedTarget(stencil = false)
        titleTarget = TemperaManagedTarget(stencil = false)
        sized = false
    }

    private fun releaseGlResources() {
        glReady = false
        runCatching { scenes.values.forEach { it.release() } }
        scenes.clear()
        runCatching { retiredScenes.forEach { it.release() } }
        retiredScenes.clear()
        runCatching { pending?.staged?.release() }
        pending = null
        queuedSong = null
        activeParagraphIndex = -1
        creditsPoster = null
        creditsPalette = null
        rebakeDeadlineSec = null
        runCatching { uploadedImages.values.forEach { TemperaGlUtil.deleteTexture(it.texture) } }
        uploadedImages.clear()
        runCatching { inkTextures?.forEach { TemperaGlUtil.deleteTexture(it) } }
        inkTextures = null
        runCatching { atlas?.release() }
        atlas = null
        runCatching { batch?.release() }
        batch = null
        painter = null
        blitPass?.release(); blitPass = null
        diffPass?.release(); diffPass = null
        lensPass?.release(); lensPass = null
        noisePass?.release(); noisePass = null
        contrastPass?.release(); contrastPass = null
        rgbShiftPass?.release(); rgbShiftPass = null
        vignettePass?.release(); vignettePass = null
        blurPass?.release(); blurPass = null
        inkPass?.release(); inkPass = null
        runCatching {
            sceneTarget.release()
            frameTarget.release()
            pingA.release()
            pingB.release()
            textTarget.release()
            backdropTarget.release()
            titleTarget.release()
        }
        sized = false
    }

    private fun releaseManagedTargets() {
        sceneTarget.release()
        frameTarget.release()
        pingA.release()
        pingB.release()
        textTarget.release()
        backdropTarget.release()
        titleTarget.release()
    }

    private fun recreateAtlas() {
        atlas?.release()
        val fillBatch = batch
        val next = TemperaGlyphAtlas(renderResolution.toFloat())
        next.create()
        next.setOnClearFlush { fillBatch?.flush() }
        atlas = next
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // 输入同步 / 换歌 / 调参 / 场景缓存
    // ═══════════════════════════════════════════════════════════════════════════

    private fun syncInputs(nowSec: Double) {
        // 1) 片尾署名
        val nextMetadata = view.metadata
        if (nextMetadata != currentMetadata) {
            currentMetadata = nextMetadata
            val p = pending
            if (p != null) {
                // 与上游 setSongMetadata 一致：交接进行中只会在「已暂存但尚未切歌」的那一帧
                // 重建暂存海报，其余情况不碰屏幕上的旧海报，免得在切歌前露出新歌标题。
                if (p.prepared && p.staged != null && sized) {
                    val built = buildCreditsView(p.song, p.staged!!.data.palette, width, height)
                    p.stagedCredits = built?.first
                    p.stagedCreditsPalette = built?.second
                }
            } else if (sized && liveSong != null) {
                val pal = scenes[activeParagraphIndex.coerceAtLeast(0)]?.data?.palette
                val built = buildCreditsView(liveSong, pal, width, height)
                creditsPoster = built?.first
                creditsPalette = built?.second
            }
        }
        // 2) 调参
        val nextTuning = view.tuning
        if (nextTuning != currentTuning) applyTuning(nextTuning, nowSec)
        // 3) 歌曲级输入
        val nextPrepared = view.prepared
        if (nextPrepared !== currentPrepared) applyPrepared(nextPrepared)
        // 4) 鼓点时间线
        val hits = view.drumHits
        if (hits !== lastDrumHits) {
            lastDrumHits = hits
            drumTimeline = hits?.let { TemperaInkFlash.Timeline(it) }
        }
    }

    private fun applyTuning(next: TemperaTuning, nowSec: Double) {
        val previous = currentTuning
        currentTuning = next
        val newScale = TemperaRenderQuality.resolveOverrideScale(next.render.scale)
        val newResolution = TemperaRenderQuality.resolveTemperaRenderResolution(width, height, next, newScale)
        renderScale = newScale
        val resolutionChanged = newResolution != renderResolution
        if (resolutionChanged) {
            renderResolution = newResolution
            recreateAtlas()
        }
        if (resolutionChanged || TemperaSceneFrame.requiresSceneRebuild(previous, next)) {
            rebuildScenes()
        } else {
            scenes.values.forEach { scene ->
                scene.shots.forEach { shot -> shot.view.images.applyPool(next.layerImages) }
            }
            if (previous.depthOfField != next.depthOfField && depthOn) {
                scheduleDepthBlurRebake(nowSec)
            }
        }
    }

    private fun applyPrepared(nextPrepared: TemperaPrepared?) {
        currentPrepared = nextPrepared
        uploadedImages.values.forEach { TemperaGlUtil.deleteTexture(it.texture) }
        uploadedImages.clear()
        if (nextPrepared == null) {
            pending?.staged?.release()
            pending = null
            queuedSong = null
            liveSong = null
            clearScenes()
            creditsPoster = null
            creditsPalette = null
            return
        }
        swapSong(TemperaSongCtx(nextPrepared.songSeed, nextPrepared))
    }

    private fun swapSong(next: TemperaSongCtx) {
        // 宿主 drainSong 串行执行换歌：交接进行中再换歌时，先让当前交接走完落幕后
        // 再换到最新这首（循环每轮取最新，等价于只排一个槽位）。
        if (pending != null) {
            queuedSong = next
            return
        }
        val current = liveSong
        val direct = current == null ||
            next.seed == current.seed ||
            !sized ||
            !view.playing ||
            current.prepared.program.paragraphs.isEmpty()
        if (direct) {
            commitSongContext(next, null)
        } else {
            pending = TemperaPendingSwap(next)
        }
    }

    private fun advanceSwap(time: Double) {
        val p = pending ?: return
        if (!p.prepared) {
            p.prepared = true
            val program = p.song.prepared.program
            val index = TemperaProgramCompiler.findParagraphIndexAtTime(program, time)
            if (index in program.paragraphs.indices) {
                val scene = buildScene(p.song, index)
                if (scene != null) {
                    p.staged = scene
                    p.stagedIndex = index
                    val credits = buildCreditsView(p.song, scene.data.palette, width, height)
                    p.stagedCredits = credits?.first
                    p.stagedCreditsPalette = credits?.second
                }
            }
            return
        }
        pending = null
        val staged = if (p.staged != null) p else null
        commitSongContext(p.song, staged)
        val queued = queuedSong
        if (queued != null) {
            queuedSong = null
            swapSong(queued)
        }
    }

    private fun commitSongContext(next: TemperaSongCtx, staged: TemperaPendingSwap?) {
        liveSong = next
        if (staged != null && staged.staged != null) {
            retireScenes()
            val scene = staged.staged!!
            scenes[staged.stagedIndex] = scene
            activeParagraphIndex = staged.stagedIndex
            if (sized) {
                creditsPoster = staged.stagedCredits
                creditsPalette = staged.stagedCreditsPalette
            }
        } else {
            clearScenes()
            if (sized) {
                val built = buildCreditsView(next, null, width, height)
                creditsPoster = built?.first
                creditsPalette = built?.second
            }
        }
    }

    private fun dropStaged() {
        val p = pending ?: return
        val stagedScene = p.staged
        if (stagedScene != null) {
            stagedScene.release()
            p.staged = null
        }
        p.stagedIndex = -1
        p.stagedCredits = null
        p.stagedCreditsPalette = null
    }

    private fun retireScenes() {
        scenes.values.forEach { retiredScenes.addLast(it) }
        scenes.clear()
        activeParagraphIndex = -1
    }

    private fun clearScenes() {
        scenes.values.forEach { it.release() }
        scenes.clear()
        activeParagraphIndex = -1
    }

    private fun drainRetired(): Boolean {
        val scene = retiredScenes.removeFirstOrNull() ?: return false
        scene.release()
        return true
    }

    private fun rebuildScenes() {
        rebakeDeadlineSec = null
        dropStaged()
        clearScenes()
        if (sized) refreshCreditsFromSceneCache()
    }

    private fun refreshCreditsFromSceneCache() {
        val song = liveSong
        if (song == null || !sized) {
            creditsPoster = null
            creditsPalette = null
            return
        }
        val pal = scenes[activeParagraphIndex.coerceAtLeast(0)]?.data?.palette
        val built = buildCreditsView(song, pal, width, height)
        creditsPoster = built?.first
        creditsPalette = built?.second
    }

    private fun scheduleDepthBlurRebake(nowSec: Double) {
        rebakeDeadlineSec = nowSec + DEPTH_BLUR_REBAKE_MS / 1000.0
    }

    private fun buildScene(song: TemperaSongCtx, index: Int): TemperaGpuScene? {
        val prepared = song.prepared
        val paragraph = prepared.program.paragraphs.getOrNull(index) ?: return null
        val palette = TemperaPaletteResolver.resolve(prepared.themeColors, currentTuning, prepared.coverColors)
        val data = TemperaSceneBuilder.build(
            TemperaBuildInput(
                width = width,
                height = height,
                programSeed = prepared.program.seed,
                tuning = currentTuning,
                palette = palette,
                fontFamilyKey = prepared.fontFamilyKey,
                fontWeight = prepared.fontWeight,
                typeface = prepared.typeface,
                measurer = prepared.measurer,
                lyricsFontScale = prepared.lyricsFontScale,
                wordColors = prepared.wordColors,
                staticMode = prepared.staticMode,
                imageHeights = prepared.imageHeights,
            ),
            paragraph,
        )
        val paperWash = TemperaShapes.drawPolygonFill(
            TemperaGeometry.rectPolygon(0.0, 0.0, data.width, data.height),
            data.palette.paper,
            0.35,
        )
        return TemperaGpuScene(
            data = data,
            paperWash = paperWash,
            shots = data.shots.map { TemperaShotGpu(it) },
            depthOfFieldAtBuild = currentTuning.depthOfField.toDouble(),
            bakeActive = depthOn && !prepared.staticMode && currentTuning.depthOfField > 0f,
            buildRenderResolution = renderResolution,
            buildWidth = data.width,
        )
    }

    private fun buildCreditsView(
        song: TemperaSongCtx?,
        scenePalette: TemperaPalette?,
        w: Double,
        h: Double,
    ): Pair<TemperaCreditsPoster, TemperaPalette>? {
        if (song == null || !TemperaCreditsPoster.hasMetadata(currentMetadata)) return null
        val at = atlas ?: return null
        val prepared = song.prepared
        val palette = scenePalette ?: TemperaPaletteResolver.resolve(prepared.themeColors, currentTuning, prepared.coverColors)
        val options = TemperaCreditsOptions(
            palette = palette,
            metadata = currentMetadata,
            width = w,
            height = h,
            lyricsFontScale = prepared.lyricsFontScale,
            showDecor = currentTuning.showDecor,
            textInversion = currentTuning.textInversion,
            fontFamily = prepared.fontFamilyKey,
            fontWeight = prepared.fontWeight,
        )
        val poster = TemperaCreditsBuilder.build(options, at, prepared.typeface)
        return poster to palette
    }

    private fun ensureScene(index: Int) {
        if (scenes.containsKey(index)) return
        val song = liveSong ?: return
        if (index !in song.prepared.program.paragraphs.indices) return
        val scene = buildScene(song, index) ?: return
        scenes[index] = scene
    }

    private fun pruneScenes(activeIndex: Int) {
        val removeKeys = scenes.keys.filter { kotlin.math.abs(it - activeIndex) > 1 }
        for (key in removeKeys) {
            scenes.remove(key)?.release()
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // 每帧
    // ═══════════════════════════════════════════════════════════════════════════

    private fun updateDepthSwitch(nowSec: Double) {
        val on = view.inkStrength > 0.0
        if (on != depthOn && pending == null) {
            depthOn = on
            clearScenes()
        }
        val dt = depthMixAt?.let { max(0.0, min(0.5, nowSec - it)) } ?: 0.0
        depthMixAt = nowSec
        val step = dt / DEPTH_EASE_SECONDS
        depthMix = if (depthOn) min(1.0, depthMix + step) else max(0.0, depthMix - step)
    }

    private fun renderFrame(time: Double, nowSec: Double) {
        advanceSwap(time)
        updateDepthSwitch(nowSec)

        val deadline = rebakeDeadlineSec
        if (deadline != null && nowSec >= deadline) {
            if (pending != null) {
                rebakeDeadlineSec = nowSec + DEPTH_BLUR_REBAKE_MS / 1000.0
            } else {
                rebakeDeadlineSec = null
                dropStaged()
                clearScenes()
            }
        }

        val frameW = max(1, (width * renderResolution).roundToInt())
        val frameH = max(1, (height * renderResolution).roundToInt())
        val ft = frameTarget.ensure(frameW, frameH)
        ft.clear()
        val p = painter ?: return
        val song = liveSong
        val program = song?.prepared?.program
        if (song == null || program == null || program.paragraphs.isEmpty()) {
            // 上游空节目时直接 return，但舞台最上层的画框叠层独立存在，角标仍在。
            if (currentTuning.showCornerMarks) {
                ft.bind()
                p.begin(frameW, frameH)
                val frameRootXf = TemperaXf.scale(frameW / width, frameH / height)
                drawOverlayContent(p, frameW, frameH, frameRootXf, false, 0.0, 0.0, "#000000")
                p.flush()
            }
            presentFrame(frameW, frameH)
            return
        }

        val paragraphIndex = TemperaProgramCompiler.findParagraphIndexAtTime(program, time)
        if (paragraphIndex != activeParagraphIndex) {
            activeParagraphIndex = paragraphIndex
            ensureScene(paragraphIndex)
            pruneScenes(paragraphIndex)
        } else if (pending == null) {
            val next = paragraphIndex + 1
            val prev = paragraphIndex - 1
            if (retiredScenes.isNotEmpty()) {
                drainRetired()
            } else if (next < program.paragraphs.size && !scenes.containsKey(next)) {
                ensureScene(next)
            } else if (prev >= 0 && !scenes.containsKey(prev)) {
                ensureScene(prev)
            }
        }

        val finalParagraph = program.paragraphs.lastOrNull()
        val creditsFrame = TemperaCredits.resolveFrame(time, finalParagraph?.endTime ?: Double.POSITIVE_INFINITY)
        val hasCredits = creditsPoster != null
        val transitionsEnabled = currentTuning.enableTransitions && !song.prepared.staticMode
        val outgoingTransition = program.paragraphs.getOrNull(paragraphIndex)?.transitionOut
        val preRoll = transitionsEnabled &&
            outgoingTransition != null &&
            outgoingTransition.kind != TemperaTransitionKind.BLOCK_WIPE &&
            time >= outgoingTransition.startTime

        var wipeDrawn = false
        var wipeTravel = 0.0
        var wipeAngle = 0.0
        var wipeColor = "#000000"
        val frameRootXf = TemperaXf.scale(frameW / width, frameH / height)

        val sceneKeys = scenes.keys.toList().sorted()
        for (index in sceneKeys) {
            val scene = scenes[index] ?: continue
            val isActive = index == paragraphIndex
            val isIncoming = preRoll && index == paragraphIndex + 1
            if (!isActive && !isIncoming) {
                scene.activeShotIndex = -1
                continue
            }
            val tf = TemperaSceneFrame.resolveSceneTransitionFrame(
                program = program,
                sceneIndex = index,
                time = time,
                isIncoming = isIncoming,
                outgoingTransition = outgoingTransition,
                transitionsEnabled = transitionsEnabled,
            )
            val activeShotIndex = TemperaSceneFrame.findActiveShotIndex(scene.data.paragraph.shots, time)
            scene.activeShotIndex = activeShotIndex
            val isFinalScene = index == program.paragraphs.size - 1
            val lyricAlpha = if (isFinalScene && hasCredits) creditsFrame.lyricAlpha else 1.0
            val sceneAlpha = tf.alpha * lyricAlpha
            renderScene(scene, time, width, height, sceneAlpha, tf, song, frameW, frameH, frameRootXf, activeShotIndex)
            if (tf.wipe > 0.001 && tf.wipe < 1.999) {
                wipeDrawn = true
                wipeTravel = tf.wipe
                wipeAngle = tf.wipeAngle
                wipeColor = scene.data.palette.tone3
            }
        }

        // 片尾署名（在场景之上、墨染之下）
        p.flush()
        ft.bind()
        p.begin(frameW, frameH)
        drawCreditsIfAny(p, creditsFrame, time, finalParagraph?.endTime, song, frameW, frameH, frameRootXf)
        p.flush()

        // 墨染奥行（片尾之上、画框之下）
        drawInkFlash(time, paragraphIndex, song)

        // 画框与擦除块（舞台最上层）
        p.flush()
        ft.bind()
        p.begin(frameW, frameH)
        drawOverlayContent(p, frameW, frameH, frameRootXf, wipeDrawn, wipeTravel, wipeAngle, wipeColor)
        p.flush()

        presentFrame(frameW, frameH)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // 场景渲染
    // ═══════════════════════════════════════════════════════════════════════════

    private fun renderScene(
        scene: TemperaGpuScene,
        time: Double,
        logicalW: Double,
        logicalH: Double,
        sceneAlpha: Double,
        tf: TemperaTransitionFrame,
        song: TemperaSongCtx,
        frameW: Int,
        frameH: Int,
        frameRootXf: TemperaXf,
        activeShotIndex: Int,
    ) {
        val prepared = song.prepared
        val tuning = currentTuning
        val data = scene.data
        val p = painter ?: return
        val at = atlas ?: return

        val staticMode = prepared.staticMode
        val postEnabled = tuning.postProcessEnabled && !staticMode
        val hasLens = postEnabled && tuning.postProcessLensDistortion > 0f
        val hasNoise = postEnabled && tuning.postProcessGrain * 0.35f > 0f
        val hasContrast = postEnabled && tuning.postProcessContrast * 0.5f > 0f
        val hasRgbShift = postEnabled && tuning.postProcessRgbShift > 0f
        val hasVignette = postEnabled && tuning.postProcessVignette > 0f
        val hasBaseFilters = hasLens || hasNoise || hasContrast || hasRgbShift || hasVignette
        val transitionsEnabled = tuning.enableTransitions && !staticMode
        val blurActive = transitionsEnabled && TemperaSceneFilters.isTransitionBlurActive(tf.blur)
        val basePassRes = TemperaSceneFilters.resolvePassResolution(tuning, renderResolution) ?: renderResolution
        val passRes = when {
            blurActive -> TemperaSceneFilters.resolveTransitionBlurResolution(tuning, renderResolution)
            hasBaseFilters -> basePassRes
            else -> renderResolution
        }

        val sceneW = max(1, (logicalW * passRes).roundToInt())
        val sceneH = max(1, (logicalH * passRes).roundToInt())
        val st = sceneTarget.ensure(sceneW, sceneH)
        st.clear()
        p.begin(sceneW, sceneH)

        val rootXf = TemperaXf.scale(sceneW / logicalW, sceneH / logicalH)
        val sceneXf = TemperaXf.node(
            x = logicalW / 2.0 + tf.x * logicalW,
            y = logicalH / 2.0 + tf.y * logicalH,
            pivotX = logicalW / 2.0,
            pivotY = logicalH / 2.0,
            rotation = tf.rotation,
            scaleX = tf.scale,
            scaleY = tf.scale,
        )
        val sceneParent = rootXf.mul(sceneXf)

        if (data.showBlocks) {
            p.drawNode(scene.paperWash, sceneParent, 0.0, 0.0, 0.0, 1.0, 1.0, sceneAlpha)
            data.screentone?.let { p.drawNode(it, sceneParent, 0.0, 0.0, 0.0, 1.0, 1.0, sceneAlpha) }
        }

        val animScale = TemperaShotFrame.resolveAnimationScale(prepared.animationIntensity)
        val motionAmount = tuning.glyphMotion.toDouble() * animScale
        val typeface = prepared.typeface

        for (shotIndex in data.shots.indices) {
            val shotView = data.shots[shotIndex]
            val shot = shotView.shot
            val shotActive = shotIndex == activeShotIndex
            val handingOff = shotIndex < activeShotIndex && TemperaShotFrame.resolveShotExit(shot, time) < 1.0
            if (!shotActive && !handingOff) continue
            val shotGpu = scene.shots[shotIndex]
            val pose = TemperaShotFrame.resolveShotPose(
                shot = shot,
                idHash = shotView.idHash,
                revealDoneTime = shotView.revealDoneTime,
                time = time,
                width = logicalW,
                height = logicalH,
                tuning = tuning,
                animationIntensity = prepared.animationIntensity,
                depthMix = depthMix,
            )
            val shotLocalXf = TemperaXf.node(
                x = logicalW / 2.0 + pose.offsetX,
                y = logicalH / 2.0 + pose.offsetY,
                pivotX = logicalW / 2.0,
                pivotY = logicalH / 2.0,
                rotation = pose.rotation,
                scaleX = pose.scale,
                scaleY = pose.scale,
            )
            val shotParent = sceneParent.mul(shotLocalXf)
            val shotAlpha = sceneAlpha * pose.alpha
            val back = TemperaShotFrame.backParallax(pose)
            val front = TemperaShotFrame.frontParallax(pose)

            if (data.showBlocks && shotView.blocksVisible) {
                drawBlocks(shotView, shot.startTime, shot.endTime, shot.lyricEndTime, time, shotParent, shotAlpha)
            }

            val images = shotView.images
            if (images.depthBack) {
                drawImageLayer(
                    scene, shotGpu, shotView, time, shotParent,
                    back[0], back[1], shotAlpha, prepared, sceneW, sceneH, st,
                )
            }

            shotView.watermark?.let { wm ->
                drawWatermark(
                    scene, shotGpu, wm, shotParent,
                    back[0], back[1], shotAlpha, prepared, sceneW, sceneH, st,
                )
            }

            val glyphFrames = ArrayList<GlyphFrame>(shotView.glyphs.size)
            for (glyph in shotView.glyphs) {
                val motion = TemperaMotion.resolve(glyph.motion, time, motionAmount)
                val shade = TemperaShotFrame.glyphShade(glyph.depth, pose.glyphDepth)
                val offset = TemperaShotFrame.glyphDepthOffset(glyph.depth, pose)
                glyphFrames += GlyphFrame(
                    glyph = glyph,
                    motion = motion,
                    shade = shade,
                    x = glyph.baseX + motion.x + offset[0],
                    y = glyph.baseY + motion.y + offset[1],
                    depthX = offset[0],
                    depthY = offset[1],
                )
            }

            drawTextLayer(scene, shotView, glyphFrames, shotParent, shotAlpha, prepared, shotW = sceneW, sceneH = sceneH)
            if (shotView.echoCount > 0) {
                drawEchoes(scene, shotView, glyphFrames, shotParent, front[0], front[1], shotAlpha, prepared)
            }
            drawKeywords(scene, glyphFrames, shotParent, shotAlpha, prepared)
            if (!images.depthBack) {
                drawImageLayer(
                    scene, shotGpu, shotView, time, shotParent,
                    front[0], front[1], shotAlpha, prepared, sceneW, sceneH, st,
                )
            }
        }

        p.flush()

        // 场景级后处理链：LENS → NOISE → CONTRAST → RGB_SHIFT → VIGNETTE → 转场 BLUR
        var finalTex = st.texture
        if (hasBaseFilters || blurActive) {
            val aT = pingA.ensure(sceneW, sceneH)
            val bT = pingB.ensure(sceneW, sceneH)
            var useA = true
            fun nextOut(): TemperaTarget {
                val out = if (useA) aT else bT
                useA = !useA
                return out
            }
            if (hasLens) {
                val out = nextOut()
                out.bind()
                val input = finalTex
                lensPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform2f(prog.uniform("uSize"), logicalW.toFloat(), logicalH.toFloat())
                    GLES30.glUniform4f(
                        prog.uniform("uClamp"),
                        0.5f / sceneW, 0.5f / sceneH,
                        1f - 0.5f / sceneW, 1f - 0.5f / sceneH,
                    )
                    GLES30.glUniform1f(prog.uniform("uAspect"), (logicalW / logicalH).toFloat())
                    GLES30.glUniform1f(prog.uniform("uDistortion"), tuning.postProcessLensDistortion)
                    GLES30.glUniform1f(prog.uniform("uDispersion"), 0f)
                }, blend = false)
                finalTex = out.texture
            }
            if (hasNoise) {
                val out = nextOut()
                out.bind()
                val input = finalTex
                val sceneSeed = TemperaRandom.hash("${prepared.program.seed}:${data.paragraph.id}")
                val seed = (sceneSeed % 10000L).toFloat() / 10000f
                noisePass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform1f(prog.uniform("uNoise"), tuning.postProcessGrain * 0.35f)
                    GLES30.glUniform1f(prog.uniform("uSeed"), seed)
                }, blend = false)
                finalTex = out.texture
            }
            if (hasContrast) {
                val out = nextOut()
                out.bind()
                val input = finalTex
                contrastPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform1f(prog.uniform("uAmount"), tuning.postProcessContrast * 0.5f)
                }, blend = false)
                finalTex = out.texture
            }
            if (hasRgbShift) {
                val out = nextOut()
                out.bind()
                val input = finalTex
                rgbShiftPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform2f(prog.uniform("uSize"), logicalW.toFloat(), logicalH.toFloat())
                    GLES30.glUniform4f(
                        prog.uniform("uClamp"),
                        0.5f / sceneW, 0.5f / sceneH,
                        1f - 0.5f / sceneW, 1f - 0.5f / sceneH,
                    )
                    GLES30.glUniform1f(prog.uniform("uAmount"), tuning.postProcessRgbShift)
                }, blend = false)
                finalTex = out.texture
            }
            if (hasVignette) {
                val out = nextOut()
                out.bind()
                val input = finalTex
                vignettePass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform1f(prog.uniform("uAspect"), (logicalW / logicalH).toFloat())
                    GLES30.glUniform1f(prog.uniform("uAmount"), tuning.postProcessVignette)
                }, blend = false)
                finalTex = out.texture
            }
            if (blurActive) {
                val strength = tf.blur
                val outX = nextOut()
                outX.bind()
                val inputX = finalTex
                blurPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputX)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform2f(prog.uniform("uStep"), (strength / logicalW).toFloat(), 0f)
                }, blend = false)
                finalTex = outX.texture
                val outY = nextOut()
                outY.bind()
                val inputY = finalTex
                blurPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputY)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform2f(prog.uniform("uStep"), 0f, (strength / logicalH).toFloat())
                }, blend = false)
                finalTex = outY.texture
            }
        }

        // 场景合成到主帧（场景 alpha 已折入内容，合成 alpha=1）
        p.flush()
        val ft = frameTarget.ensure(frameW, frameH)
        ft.bind()
        p.begin(frameW, frameH)
        p.drawImage(
            textureId = finalTex,
            srcWidth = logicalW,
            srcHeight = logicalH,
            centerX = logicalW / 2.0,
            centerY = logicalH / 2.0,
            rotation = 0.0,
            scaleX = 1.0,
            scaleY = 1.0,
            alpha = 1f,
            parent = frameRootXf.mul(sceneXf),
            flipV = true,
        )
        p.flush()
    }

    // ─── 图形层 ────────────────────────────────────────────────────────────────

    private fun drawBlocks(
        view: TemperaShotView,
        shotStart: Double,
        shotEnd: Double,
        lyricEnd: Double,
        time: Double,
        shotParent: TemperaXf,
        shotAlpha: Double,
    ) {
        val p = painter ?: return
        val blocks = view.blocks
        val frames = blocks.resolveFrames(time, shotStart, shotEnd, lyricEnd)
        val groupItems = HashMap<TemperaGroupTransform, MutableList<Int>>()
        val topEntries = ArrayList<TopEntry>(blocks.groups.size + blocks.items.size)
        blocks.groups.forEach { group ->
            topEntries += TopEntry(group.order, 0, group, -1)
        }
        blocks.items.forEachIndexed { index, item ->
            val group = item.group
            if (group == null) {
                topEntries += TopEntry(item.order, 1, null, index)
            } else {
                groupItems.getOrPut(group) { ArrayList() }.add(index)
            }
        }
        topEntries.sortBy { it.order }

        fun drawItem(index: Int, parent: TemperaXf) {
            val item = blocks.items.getOrNull(index) ?: return
            val frame = frames.getOrNull(index) ?: return
            if (!frame.visible || frame.alpha <= 0.001) return
            p.drawNode(
                node = item.node,
                parent = parent,
                x = frame.x,
                y = frame.y,
                rotation = frame.rotation,
                scaleX = frame.scaleX,
                scaleY = frame.scaleY,
                alpha = frame.alpha * shotAlpha,
            )
        }

        for (entry in topEntries) {
            if (entry.kind == 1) {
                drawItem(entry.itemIndex, shotParent)
            } else {
                val group = entry.group ?: continue
                val groupParent = shotParent.mul(
                    TemperaXf.node(group.x, group.y, 0.0, 0.0, group.rotation, 1.0, 1.0),
                )
                val items = groupItems[group]?.sortedBy { blocks.items[it].order } ?: emptyList()
                for (itemIndex in items) drawItem(itemIndex, groupParent)
            }
        }
    }

    // ─── 图片层（上传 / 景深烘焙 / 视差） ───────────────────────────────────────

    private fun drawImageLayer(
        scene: TemperaGpuScene,
        shotGpu: TemperaShotGpu,
        view: TemperaShotView,
        time: Double,
        shotParent: TemperaXf,
        parallaxX: Double,
        parallaxY: Double,
        shotAlpha: Double,
        prepared: TemperaPrepared,
        sceneW: Int,
        sceneH: Int,
        st: TemperaTarget,
    ) {
        val p = painter ?: return
        val layer = view.images
        val imageId = layer.chosenId ?: return
        if (layer.placement == null) return
        val uploaded = uploadedImages[imageId] ?: run {
            val bitmap = prepared.imageBitmaps[imageId] ?: return
            val texture = TemperaGlUtil.createTextureFromBitmap(bitmap)
            TemperaUploadedImage(texture, bitmap.width, bitmap.height).also { uploadedImages[imageId] = it }
        }
        val shot = view.shot
        val frame = layer.resolveFrame(time, shot.startTime, shot.endTime, shot.lyricEndTime)
        val alpha = frame.alpha * shotAlpha
        if (!frame.visible || alpha <= 0.001) return

        if (!scene.bakeActive) {
            p.drawImage(
                textureId = uploaded.texture,
                srcWidth = uploaded.width.toDouble(),
                srcHeight = uploaded.height.toDouble(),
                centerX = frame.x + parallaxX,
                centerY = frame.y + parallaxY,
                rotation = layer.placementRotation,
                scaleX = layer.placementUniform * (if (layer.placementFlip) -1.0 else 1.0),
                scaleY = layer.placementUniform,
                alpha = alpha.toFloat(),
                parent = shotParent,
                flipV = false,
            )
            return
        }

        val blurStrength = if (layer.depthBack) {
            TEMPERA_BACK_BLUR * scene.depthOfFieldAtBuild
        } else {
            TEMPERA_FRONT_BLUR * scene.depthOfFieldAtBuild
        }
        val key = "${layer.placementUniform}|${layer.placementFlip}|${blurStrength}"
        if (shotGpu.bakedImage == null || shotGpu.bakedImageKey != key) {
            shotGpu.bakedImage?.release()
            shotGpu.bakedImage = null
            shotGpu.bakedImageKey = ""
            p.flush()
            val contentW = uploaded.width * layer.placementUniform
            val contentH = uploaded.height * layer.placementUniform
            val baked = bakeBlurred(scene, contentW, contentH, blurStrength) { xf ->
                p.drawImage(
                    textureId = uploaded.texture,
                    srcWidth = uploaded.width.toDouble(),
                    srcHeight = uploaded.height.toDouble(),
                    centerX = 0.0,
                    centerY = 0.0,
                    rotation = 0.0,
                    scaleX = layer.placementUniform * (if (layer.placementFlip) -1.0 else 1.0),
                    scaleY = layer.placementUniform,
                    alpha = 1f,
                    parent = xf,
                    flipV = false,
                )
            }
            st.bind()
            p.begin(sceneW, sceneH)
            if (baked == null) return
            shotGpu.bakedImage = baked
            shotGpu.bakedImageKey = key
        }
        val baked = shotGpu.bakedImage ?: return
        val centerX = frame.x + parallaxX + (0.5 - baked.anchorX) * baked.widthLogical
        val centerY = frame.y + parallaxY + (0.5 - baked.anchorY) * baked.heightLogical
        p.drawImage(
            textureId = baked.texture,
            srcWidth = baked.widthLogical,
            srcHeight = baked.heightLogical,
            centerX = centerX,
            centerY = centerY,
            rotation = layer.placementRotation,
            scaleX = 1.0,
            scaleY = 1.0,
            alpha = alpha.toFloat(),
            parent = shotParent,
            flipV = true,
        )
    }

    // ─── 水印 ──────────────────────────────────────────────────────────────────

    private fun drawWatermark(
        scene: TemperaGpuScene,
        shotGpu: TemperaShotGpu,
        wm: TemperaWatermarkView,
        shotParent: TemperaXf,
        parallaxX: Double,
        parallaxY: Double,
        shotAlpha: Double,
        prepared: TemperaPrepared,
        sceneW: Int,
        sceneH: Int,
        st: TemperaTarget,
    ) {
        val p = painter ?: return
        val at = atlas ?: return
        val typeface = prepared.typeface
        val colorRgb = TemperaColors.rgbOpaque(scene.data.palette.tone4)
        val alpha = 0.16 * shotAlpha
        if (!scene.bakeActive) {
            if (alpha <= 0.001) return
            p.drawText(
                text = wm.text,
                fontSize = wm.fontSize,
                x = wm.x + parallaxX,
                y = wm.y + parallaxY,
                rotation = wm.rotation,
                scaleX = 1.0,
                scaleY = 1.0,
                colorRgb = colorRgb,
                alpha = alpha.toFloat(),
                parent = shotParent,
                typeface = typeface,
                atlas = at,
            )
            return
        }
        var baked = shotGpu.bakedWatermark
        if (baked == null) {
            val glyph = at.obtain(wm.text, wm.fontSize, typeface) { p.flush() } ?: return
            val contentW = glyph.widthLogical.toDouble()
            val contentH = glyph.heightLogical.toDouble()
            p.flush()
            val strength = TEMPERA_BACK_BLUR * scene.depthOfFieldAtBuild
            baked = bakeBlurred(scene, contentW, contentH, strength) { xf ->
                p.drawText(
                    text = wm.text,
                    fontSize = wm.fontSize,
                    x = 0.0,
                    y = 0.0,
                    rotation = 0.0,
                    scaleX = 1.0,
                    scaleY = 1.0,
                    colorRgb = colorRgb,
                    alpha = 1f,
                    parent = xf,
                    typeface = typeface,
                    atlas = at,
                )
            }
            st.bind()
            p.begin(sceneW, sceneH)
            shotGpu.bakedWatermark = baked
        }
        val image = baked ?: return
        if (alpha <= 0.001) return
        val centerX = wm.x + parallaxX + (0.5 - image.anchorX) * image.widthLogical
        val centerY = wm.y + parallaxY + (0.5 - image.anchorY) * image.heightLogical
        p.drawImage(
            textureId = image.texture,
            srcWidth = image.widthLogical,
            srcHeight = image.heightLogical,
            centerX = centerX,
            centerY = centerY,
            rotation = wm.rotation,
            scaleX = 1.0,
            scaleY = 1.0,
            alpha = alpha.toFloat(),
            parent = shotParent,
            flipV = true,
        )
    }

    // ─── 文字层 / 差色滤镜 / 拖影 / 关键字 ────────────────────────────────────

    private fun drawTextLayer(
        scene: TemperaGpuScene,
        view: TemperaShotView,
        glyphFrames: List<GlyphFrame>,
        shotParent: TemperaXf,
        shotAlpha: Double,
        prepared: TemperaPrepared,
        shotW: Int,
        sceneH: Int,
    ) {
        val p = painter ?: return
        val at = atlas ?: return
        val data = scene.data
        val typeface = prepared.typeface
        val inkRgb = TemperaColors.rgbOpaque(data.palette.ink)
        val spec = data.textFilter
        val filtered = spec != null
        val sceneW = shotW
        val st = sceneTarget.ensure(sceneW, sceneH)
        if (filtered) {
            p.flush()
            val tt = textTarget.ensure(sceneW, sceneH)
            tt.clear()
            p.begin(sceneW, sceneH)
        }
        var bounds: DoubleArray? = null

        // 阴影：上游逐字 addChildAt(shadow, 0)，最终子节点顺序是字素逆序。
        if (data.shadowEnabled) {
            for (i in glyphFrames.indices.reversed()) {
                val gf = glyphFrames[i]
                val motion = gf.motion
                if (!motion.visible) continue
                val alpha = TemperaShotFrame.shadowAlpha(motion.alpha, gf.shade) * shotAlpha
                if (alpha <= 0.001) continue
                val sx = gf.x + gf.glyph.shadowDX
                val sy = gf.y + gf.glyph.shadowDY
                if (filtered) {
                    bounds = unionTextBounds(
                        bounds, gf.glyph.char, gf.glyph.fontSize, sx, sy,
                        motion.rotation, motion.scaleX, motion.scaleY, shotParent, typeface,
                    )
                }
                p.drawText(
                    text = gf.glyph.char,
                    fontSize = gf.glyph.fontSize,
                    x = sx,
                    y = sy,
                    rotation = motion.rotation,
                    scaleX = motion.scaleX,
                    scaleY = motion.scaleY,
                    colorRgb = inkRgb,
                    alpha = alpha.toFloat(),
                    parent = shotParent,
                    typeface = typeface,
                    atlas = at,
                )
            }
        }

        // 非关键字歌词字素
        for (gf in glyphFrames) {
            if (gf.glyph.color != null) continue
            val motion = gf.motion
            if (!motion.visible) continue
            val alpha = motion.alpha * gf.shade * shotAlpha
            if (alpha <= 0.001) continue
            if (filtered) {
                bounds = unionTextBounds(
                    bounds, gf.glyph.char, gf.glyph.fontSize, gf.x, gf.y,
                    motion.rotation, motion.scaleX, motion.scaleY, shotParent, typeface,
                )
            }
            p.drawText(
                text = gf.glyph.char,
                fontSize = gf.glyph.fontSize,
                x = gf.x,
                y = gf.y,
                rotation = motion.rotation,
                scaleX = motion.scaleX,
                scaleY = motion.scaleY,
                colorRgb = inkRgb,
                alpha = alpha.toFloat(),
                parent = shotParent,
                typeface = typeface,
                atlas = at,
            )
        }

        // 装饰碎片（构建时已按 showDecor 门控）
        for (fragment in view.fragments) {
            val alpha = 0.42 * shotAlpha
            if (alpha <= 0.001) continue
            if (filtered) {
                bounds = unionTextBounds(
                    bounds, fragment.text, fragment.fontSize, fragment.x, fragment.y,
                    fragment.rotation, 1.0, 1.0, shotParent, typeface,
                )
            }
            p.drawText(
                text = fragment.text,
                fontSize = fragment.fontSize,
                x = fragment.x,
                y = fragment.y,
                rotation = fragment.rotation,
                scaleX = 1.0,
                scaleY = 1.0,
                colorRgb = inkRgb,
                alpha = alpha.toFloat(),
                parent = shotParent,
                typeface = typeface,
                atlas = at,
            )
        }

        if (!filtered) return

        p.flush()
        if (bounds != null) {
            val backTex: Int
            if (spec!!.inversion) {
                val bd = backdropTarget.ensure(sceneW, sceneH)
                bd.bind()
                blitPass!!.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, st.texture)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform1f(prog.uniform("uAlpha"), 1f)
                }, blend = false)
                backTex = bd.texture
            } else {
                backTex = st.texture
            }
            st.bind()
            val clamped = clampPixelBoundsX(bounds, sceneW)
            drawDifference(
                spec = spec!!,
                frontTex = textTarget.target!!.texture,
                backTex = backTex,
                tintLeft = clamped[0],
                tintWidth = clamped[1],
                texelX = 1.5 / data.width,
                texelY = 1.5 / data.height,
                alpha = 1f,
            )
        }
        st.bind()
        p.begin(sceneW, sceneH)
    }

    private fun drawEchoes(
        scene: TemperaGpuScene,
        view: TemperaShotView,
        glyphFrames: List<GlyphFrame>,
        shotParent: TemperaXf,
        frontX: Double,
        frontY: Double,
        shotAlpha: Double,
        prepared: TemperaPrepared,
    ) {
        val p = painter ?: return
        val at = atlas ?: return
        val data = scene.data
        val typeface = prepared.typeface
        for (gf in glyphFrames) {
            val motion = gf.motion
            if (!motion.visible || motion.echoAlpha <= TemperaShotFrame.ECHO_VISIBLE_THRESHOLD) continue
            val colorRgb = TemperaColors.rgbOpaque(gf.glyph.color ?: data.palette.tone4)
            for (index in 0 until view.echoCount) {
                val depth = TemperaShotFrame.echoDepth(index)
                val alpha = TemperaShotFrame.echoAlpha(motion.echoAlpha, gf.shade, index) * shotAlpha
                if (alpha <= 0.001) continue
                val ex = gf.glyph.baseX + gf.depthX + motion.echoX * depth + frontX
                val ey = gf.glyph.baseY + gf.depthY + motion.echoY * depth + frontY
                p.drawText(
                    text = gf.glyph.char,
                    fontSize = gf.glyph.fontSize,
                    x = ex,
                    y = ey,
                    rotation = motion.rotation,
                    scaleX = motion.scaleX,
                    scaleY = motion.scaleY,
                    colorRgb = colorRgb,
                    alpha = alpha.toFloat(),
                    parent = shotParent,
                    typeface = typeface,
                    atlas = at,
                )
            }
        }
    }

    private fun drawKeywords(
        scene: TemperaGpuScene,
        glyphFrames: List<GlyphFrame>,
        shotParent: TemperaXf,
        shotAlpha: Double,
        prepared: TemperaPrepared,
    ) {
        val p = painter ?: return
        val at = atlas ?: return
        val typeface = prepared.typeface
        for (gf in glyphFrames) {
            val color = gf.glyph.color ?: continue
            val motion = gf.motion
            if (!motion.visible) continue
            val alpha = motion.alpha * gf.shade * shotAlpha
            if (alpha <= 0.001) continue
            p.drawText(
                text = gf.glyph.char,
                fontSize = gf.glyph.fontSize,
                x = gf.x,
                y = gf.y,
                rotation = motion.rotation,
                scaleX = motion.scaleX,
                scaleY = motion.scaleY,
                colorRgb = TemperaColors.rgbOpaque(color),
                alpha = alpha.toFloat(),
                parent = shotParent,
                typeface = typeface,
                atlas = at,
            )
        }
    }

    // ─── 景深烘焙（Pixi BlurFilter quality=3 / kernelSize=5） ─────────────────

    private fun bakeBlurred(
        scene: TemperaGpuScene,
        contentW: Double,
        contentH: Double,
        blurStrength: Double,
        drawContent: (TemperaXf) -> Unit,
    ): TemperaBakedImage? {
        val p = painter ?: return null
        val bp = blurPass ?: return null
        if (contentW <= 0.0 || contentH <= 0.0 || blurStrength <= 0.0) return null
        p.flush()

        val scale = scene.buildWidth / 1280.0
        val radius = blurStrength * scale
        if (radius <= 0.0) return null
        val share = if (radius >= 4.0) 0.5 else 1.0
        val bakeRes = scene.buildRenderResolution * share
        if (bakeRes <= 0.0) return null
        val pad = ceil(2.0 * radius)
        val frameX = -contentW / 2.0 - pad
        val frameY = -contentH / 2.0 - pad
        val frameW = contentW + 2.0 * pad
        val frameH = contentH + 2.0 * pad
        val bakeLogicalW = floor(frameW).toInt().coerceAtLeast(1)
        val bakeLogicalH = floor(frameH).toInt().coerceAtLeast(1)
        val bakeW = max(1, (bakeLogicalW * bakeRes).roundToInt())
        val bakeH = max(1, (bakeLogicalH * bakeRes).roundToInt())

        var source: TemperaTarget? = null
        var a: TemperaTarget? = null
        var b: TemperaTarget? = null
        try {
            source = TemperaTarget(bakeW, bakeH, withStencil = false)
            source.clear()
            p.begin(bakeW, bakeH)
            val tf = TemperaXf.scale(bakeRes, bakeRes).mul(TemperaXf.translate(-frameX, -frameY))
            drawContent(tf)
            p.flush()

            a = TemperaTarget(bakeW, bakeH, withStencil = false)
            b = TemperaTarget(bakeW, bakeH, withStencil = false)
            val logicalW = bakeW / bakeRes
            val logicalH = bakeH / bakeRes
            val initial = radius / sqrt(1.3125)

            fun pass(inputTex: Int, out: TemperaTarget, stepX: Float, stepY: Float) {
                out.bind()
                bp.draw({ prog ->
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTex)
                    GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                    GLES30.glUniform2f(prog.uniform("uStep"), stepX, stepY)
                }, blend = false)
            }

            // X 方向 3 pass：source → a → b → a
            var strength = initial
            pass(source.texture, a, (strength / logicalW).toFloat(), 0f)
            strength *= 0.5
            pass(a.texture, b, (strength / logicalW).toFloat(), 0f)
            strength *= 0.5
            pass(b.texture, a, (strength / logicalW).toFloat(), 0f)

            // Y 方向 3 pass：a → b → a → b
            strength = initial
            pass(a.texture, b, 0f, (strength / logicalH).toFloat())
            strength *= 0.5
            pass(b.texture, a, 0f, (strength / logicalH).toFloat())
            strength *= 0.5
            pass(a.texture, b, 0f, (strength / logicalH).toFloat())

            val finalTarget = b
            b = null
            return TemperaBakedImage(
                target = finalTarget,
                widthLogical = frameW,
                heightLogical = frameH,
                anchorX = -frameX / frameW,
                anchorY = -frameY / frameH,
            )
        } finally {
            source?.release()
            a?.release()
            b?.release()
        }
    }

    // ─── 差色滤镜 ──────────────────────────────────────────────────────────────

    private fun drawDifference(
        spec: TemperaDifferenceSpec,
        frontTex: Int,
        backTex: Int,
        tintLeft: Double,
        tintWidth: Double,
        texelX: Double,
        texelY: Double,
        alpha: Float,
    ) {
        val pass = diffPass ?: return
        pass.draw({ prog ->
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, frontTex)
            GLES30.glUniform1i(prog.uniform("uTexture"), 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, backTex)
            GLES30.glUniform1i(prog.uniform("uBackTexture"), 1)
            GLES30.glUniform1i(prog.uniform("uInversion"), if (spec.inversion) 1 else 0)
            GLES30.glUniform2f(prog.uniform("uTexel"), texelX.toFloat(), texelY.toFloat())
            GLES30.glUniform3f(
                prog.uniform("uInkColor"),
                spec.ink.r.toFloat(), spec.ink.g.toFloat(), spec.ink.b.toFloat(),
            )
            GLES30.glUniform3f(
                prog.uniform("uPaperColor"),
                spec.paper.r.toFloat(), spec.paper.g.toFloat(), spec.paper.b.toFloat(),
            )
            GLES30.glUniform1f(prog.uniform("uInkLuminance"), spec.inkLuminance.toFloat())
            GLES30.glUniform1f(prog.uniform("uPaperLuminance"), spec.paperLuminance.toFloat())
            GLES30.glUniform1f(prog.uniform("uBias"), spec.bias.toFloat())
            val stops = spec.tintStops
            fun stop(index: Int): TemperaRgb = stops?.getOrNull(index) ?: spec.ink
            val a0 = stop(0)
            val a1 = stop(1)
            val a2 = stop(2)
            val a3 = stop(3)
            GLES30.glUniform3f(prog.uniform("uTintA"), a0.r.toFloat(), a0.g.toFloat(), a0.b.toFloat())
            GLES30.glUniform3f(prog.uniform("uTintB"), a1.r.toFloat(), a1.g.toFloat(), a1.b.toFloat())
            GLES30.glUniform3f(prog.uniform("uTintC"), a2.r.toFloat(), a2.g.toFloat(), a2.b.toFloat())
            GLES30.glUniform3f(prog.uniform("uTintD"), a3.r.toFloat(), a3.g.toFloat(), a3.b.toFloat())
            GLES30.glUniform1f(prog.uniform("uTintAmount"), spec.tintAmount.toFloat())
            GLES30.glUniform1f(prog.uniform("uTintLeft"), tintLeft.toFloat())
            GLES30.glUniform1f(prog.uniform("uTintWidth"), tintWidth.toFloat())
            GLES30.glUniform1f(prog.uniform("uAlpha"), alpha)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        }, blend = true)
    }

    private fun unionTextBounds(
        bounds: DoubleArray?,
        text: String,
        fontSize: Double,
        x: Double,
        y: Double,
        rotation: Double,
        scaleX: Double,
        scaleY: Double,
        parent: TemperaXf,
        typeface: Typeface,
    ): DoubleArray? {
        if (text.isEmpty()) return bounds
        val at = atlas ?: return bounds
        val glyph = at.obtain(text, fontSize, typeface) { painter?.flush() } ?: return bounds
        val xf = parent.mul(TemperaXf.node(x, y, 0.0, 0.0, rotation, scaleX, scaleY))
        val hw = glyph.widthLogical / 2.0
        val hh = glyph.heightLogical / 2.0
        var minX = bounds?.get(0) ?: Double.POSITIVE_INFINITY
        var minY = bounds?.get(1) ?: Double.POSITIVE_INFINITY
        var maxX = bounds?.get(2) ?: Double.NEGATIVE_INFINITY
        var maxY = bounds?.get(3) ?: Double.NEGATIVE_INFINITY
        val xs = doubleArrayOf(-hw, hw, hw, -hw)
        val ys = doubleArrayOf(-hh, -hh, hh, hh)
        for (i in 0 until 4) {
            val px = xf.mapX(xs[i], ys[i])
            val py = xf.mapY(xs[i], ys[i])
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py
        }
        return doubleArrayOf(minX, minY, maxX, maxY)
    }

    private fun clampPixelBoundsX(bounds: DoubleArray, targetWidth: Int): DoubleArray {
        val w = targetWidth.toDouble()
        val minX = bounds[0].coerceIn(0.0, w)
        val maxX = bounds[2].coerceIn(0.0, w)
        val left = floor(minX)
        val right = ceil(maxX)
        return doubleArrayOf(left, max(1.0, right - left))
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // 片尾 / 墨染 / 画框 / 输出
    // ═══════════════════════════════════════════════════════════════════════════

    private fun drawCreditsIfAny(
        p: TemperaShapePainter,
        creditsFrame: TemperaCreditsFrame,
        time: Double,
        finalEndTime: Double?,
        song: TemperaSongCtx,
        frameW: Int,
        frameH: Int,
        frameRootXf: TemperaXf,
    ) {
        val poster = creditsPoster ?: return
        val palette = creditsPalette ?: return
        if (!creditsFrame.active) return
        val posterAlpha = creditsFrame.posterAlpha
        if (posterAlpha <= 0.001) return
        val elapsed = if (finalEndTime != null) time - finalEndTime else 0.0
        val frames = poster.resolveItems(elapsed)
        val creditsXf = TemperaXf.node(
            x = width / 2.0,
            y = height / 2.0 + creditsFrame.posterOffsetY * height,
            pivotX = 0.0,
            pivotY = 0.0,
            rotation = 0.0,
            scaleX = creditsFrame.posterScale,
            scaleY = creditsFrame.posterScale,
        )
        val creditsParent = frameRootXf.mul(creditsXf)
        p.drawNode(
            node = poster.ground,
            parent = creditsParent,
            x = 0.0,
            y = 0.0,
            rotation = 0.0,
            scaleX = 1.0,
            scaleY = 1.0,
            alpha = posterAlpha,
        )
        for (index in poster.items.indices) {
            val item = poster.items[index]
            val frame = frames.getOrNull(index) ?: continue
            if (!frame.visible || frame.alpha <= 0.001) continue
            when (val content = item.node) {
                is TemperaCreditsNode.Shape -> {
                    p.drawNode(
                        node = content.node,
                        parent = creditsParent,
                        x = frame.x,
                        y = frame.y,
                        rotation = 0.0,
                        scaleX = frame.scale,
                        scaleY = frame.scale,
                        alpha = frame.alpha * posterAlpha,
                    )
                }
                is TemperaCreditsNode.Title -> {
                    drawCreditsTitle(
                        poster, palette, content, frame, posterAlpha,
                        creditsParent, frameW, frameH, song,
                    )
                }
            }
        }
    }

    private fun drawCreditsTitle(
        poster: TemperaCreditsPoster,
        palette: TemperaPalette,
        titleNode: TemperaCreditsNode.Title,
        frame: TemperaCreditsItemFrame,
        posterAlpha: Double,
        creditsParent: TemperaXf,
        frameW: Int,
        frameH: Int,
        song: TemperaSongCtx,
    ) {
        val p = painter ?: return
        val at = atlas ?: return
        val typeface = song.prepared.typeface
        val titleParent = creditsParent.mul(
            TemperaXf.node(frame.x, frame.y, 0.0, 0.0, 0.0, frame.scale, frame.scale),
        )
        val inkRgb = TemperaColors.rgbOpaque(palette.ink)
        val blocks = ArrayList<dev.folia.domain.lyrics.tempera.TemperaTextBlock>(2)
        blocks += titleNode.title
        titleNode.subtitle?.let { blocks += it }
        val spec = poster.titleFilter
        if (spec == null) {
            for (block in blocks) {
                val lines = at.wrapLines(block.text, block.fontSize, block.wrapWidth, typeface)
                val lineHeight = at.lineHeight(block.fontSize, typeface).toDouble()
                val alpha = block.alpha * frame.alpha * posterAlpha
                p.drawWrappedText(
                    lines = lines,
                    fontSize = block.fontSize,
                    lineHeight = lineHeight,
                    centerX = 0.0,
                    centerY = block.offsetY,
                    colorRgb = inkRgb,
                    alpha = alpha.toFloat(),
                    parent = titleParent,
                    typeface = typeface,
                    atlas = at,
                )
            }
            return
        }
        p.flush()
        val tt = titleTarget.ensure(frameW, frameH)
        tt.clear()
        p.begin(frameW, frameH)
        var bounds: DoubleArray? = null
        for (block in blocks) {
            val lines = at.wrapLines(block.text, block.fontSize, block.wrapWidth, typeface)
            val lineHeight = at.lineHeight(block.fontSize, typeface).toDouble()
            val blockHeight = lineHeight * lines.size
            for (i in lines.indices) {
                val line = lines[i]
                if (line.isEmpty()) continue
                val lineY = block.offsetY - blockHeight / 2.0 + lineHeight * (i + 0.5)
                bounds = unionTextBounds(
                    bounds, line, block.fontSize, 0.0, lineY,
                    0.0, 1.0, 1.0, titleParent, typeface,
                )
            }
            val alpha = block.alpha * frame.alpha * posterAlpha
            p.drawWrappedText(
                lines = lines,
                fontSize = block.fontSize,
                lineHeight = lineHeight,
                centerX = 0.0,
                centerY = block.offsetY,
                colorRgb = inkRgb,
                alpha = alpha.toFloat(),
                parent = titleParent,
                typeface = typeface,
                atlas = at,
            )
        }
        p.flush()
        if (bounds != null) {
            val backTex: Int
            if (spec.inversion) {
                val sourceTex = frameTarget.target?.texture
                if (sourceTex != null) {
                    val bd = backdropTarget.ensure(frameW, frameH)
                    bd.bind()
                    blitPass!!.draw({ prog ->
                        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
                        GLES30.glUniform1i(prog.uniform("uTexture"), 0)
                        GLES30.glUniform1f(prog.uniform("uAlpha"), 1f)
                    }, blend = false)
                    backTex = bd.texture
                    frameTarget.target?.bind()
                } else {
                    frameTarget.target?.bind()
                    backTex = sourceTex ?: 0
                }
            } else {
                frameTarget.target?.bind()
                backTex = frameTarget.target?.texture ?: 0
            }
            val clamped = clampPixelBoundsX(bounds, frameW)
            drawDifference(
                spec = spec,
                frontTex = tt.texture,
                backTex = backTex,
                tintLeft = clamped[0],
                tintWidth = clamped[1],
                texelX = 1.5 / width,
                texelY = 1.5 / height,
                alpha = 1f,
            )
        }
        frameTarget.target?.bind()
        p.begin(frameW, frameH)
    }

    private fun ensureInkTextures(): Boolean {
        if (inkTextures != null) return true
        val raw = TemperaInkNoiseCache.textures() ?: return false
        val created = Array(TemperaInkNoise.TEXTURE_COUNT) { index ->
            TemperaGlUtil.createTextureFromArgb(
                pixels = raw[index],
                width = TemperaInkNoise.TEX_W,
                height = TemperaInkNoise.TEX_H,
                repeat = true,
            )
        }
        inkTextures = created
        return true
    }

    private fun drawInkFlash(time: Double, paragraphIndex: Int, song: TemperaSongCtx) {
        val strength = if (song.prepared.staticMode) 0.0 else view.inkStrength
        if (strength <= 0.0) return
        TemperaInkNoiseCache.start()
        val texturesReady = ensureInkTextures()
        val hits = view.drumHits
        if (hits === null) return
        val inkColor = scenes[paragraphIndex]?.data?.palette?.accent ?: song.prepared.themeColors.accentColor
        val state = TemperaInkFlash.resolveFrame(
            time, width, height, strength, hits, drumTimeline, paragraphIndex, inkColor, texturesReady,
        ) ?: return
        val ink = inkTextures ?: return
        val pass = inkPass ?: return
        val target = frameTarget.target ?: return
        painter?.flush()
        target.bind()
        val layers = state.layers
        val tex0 = ink[layers[0].textureIndex]
        val tex1 = ink[layers[1].textureIndex]
        val tex2 = ink[layers[2].textureIndex]
        val rows = FloatArray(12)
        val offsets = FloatArray(6)
        for (i in 0 until 3) {
            layers[i].rows.copyInto(rows, i * 4)
            layers[i].offsets.copyInto(offsets, i * 2)
        }
        pass.draw({ prog ->
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex0)
            GLES30.glUniform1i(prog.uniform("uStainTexture"), 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex1)
            GLES30.glUniform1i(prog.uniform("uFlashTextureA"), 1)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex2)
            GLES30.glUniform1i(prog.uniform("uFlashTextureB"), 2)
            GLES30.glUniform2f(prog.uniform("uLogicalSize"), width.toFloat(), height.toFloat())
            GLES30.glUniform4fv(prog.uniform("uRows[0]"), 3, rows, 0)
            GLES30.glUniform2fv(prog.uniform("uOffsets[0]"), 3, offsets, 0)
            GLES30.glUniform3fv(prog.uniform("uAlphas"), 1, state.alphas, 0)
            GLES30.glUniform3fv(prog.uniform("uInk"), 1, state.ink, 0)
            GLES30.glUniform1f(prog.uniform("uThreshold"), state.threshold)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        }, blend = true)
    }

    private fun drawOverlayContent(
        p: TemperaShapePainter,
        frameW: Int,
        frameH: Int,
        frameRootXf: TemperaXf,
        wipeDrawn: Boolean,
        wipeTravel: Double,
        wipeAngle: Double,
        wipeColor: String,
    ) {
        if (wipeDrawn) {
            val wipe = TemperaOverlay.resolveWipe(wipeTravel, wipeAngle, width, height)
            if (wipe.visible) {
                val node = TemperaDrawNode(
                    shape = TemperaShape.PolygonFill(
                        polygon = wipe.polygon,
                        holes = emptyList(),
                        color = wipeColor,
                        alpha = 1.0,
                        gradient = null,
                    ),
                )
                p.drawNode(
                    node = node,
                    parent = frameRootXf,
                    x = wipe.x,
                    y = wipe.y,
                    rotation = wipe.rotation,
                    scaleX = 1.0,
                    scaleY = 1.0,
                    alpha = 1.0,
                )
            }
        }
        val themeColors = view.themeColors ?: liveSong?.prepared?.themeColors ?: return
        if (!currentTuning.showCornerMarks) return
        val segments = TemperaOverlay.cornerMarkSegments(width, height, true)
        if (segments.isEmpty()) return
        val hex = colorToHex(themeColors.primaryColor)
        val node = TemperaDrawNode(
            shape = TemperaShape.Lines(
                lines = segments,
                color = hex,
                width = TemperaOverlay.CORNER_MARK_WIDTH,
                alpha = TemperaOverlay.CORNER_MARK_ALPHA,
            ),
        )
        p.drawNode(
            node = node,
            parent = frameRootXf,
            x = 0.0,
            y = 0.0,
            rotation = 0.0,
            scaleX = 1.0,
            scaleY = 1.0,
            alpha = 1.0,
        )
    }

    private fun colorToHex(color: String): String {
        val c = TemperaColors.rgbOpaque(color)
        val r = (c[0] * 255f).roundToInt().coerceIn(0, 255)
        val g = (c[1] * 255f).roundToInt().coerceIn(0, 255)
        val b = (c[2] * 255f).roundToInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02x%02x%02x", r, g, b)
    }

    private fun presentFrame(frameW: Int, frameH: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val texture = frameTarget.target?.texture ?: return
        blitPass?.draw({ prog ->
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glUniform1i(prog.uniform("uTexture"), 0)
            GLES30.glUniform1f(prog.uniform("uAlpha"), 1f)
        }, blend = false)
    }

    private fun clearDefaultSurface() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, max(1, surfaceW), max(1, surfaceH))
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    private companion object {
        const val TAG = "TemperaRenderer"
        /** 上游 `DEPTH_BLUR_REBAKE_MS`。 */
        const val DEPTH_BLUR_REBAKE_MS = 250L
        /** 上游 `DEPTH_EASE_SECONDS`。 */
        const val DEPTH_EASE_SECONDS = 0.6
        /** 上游 `TEMPERA_BACK_BLUR` / `TEMPERA_FRONT_BLUR`（`temperaDepth.ts`）。 */
        const val TEMPERA_BACK_BLUR = 1.6
        const val TEMPERA_FRONT_BLUR = 6.0
    }
}
