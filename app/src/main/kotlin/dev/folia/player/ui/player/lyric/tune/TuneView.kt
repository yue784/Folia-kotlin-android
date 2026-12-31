package dev.folia.player.ui.player.lyric.tune

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.otaliastudios.opengl.program.GlProgram
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.tune.TuneActor
import dev.folia.domain.lyrics.tune.TuneBanner
import dev.folia.domain.lyrics.tune.TuneBannerPainter
import dev.folia.domain.lyrics.tune.TuneCharacter
import dev.folia.domain.lyrics.tune.TuneEngine
import dev.folia.domain.lyrics.tune.TuneShownScene
import dev.folia.domain.lyrics.tune.TuneFallbackGlyph
import dev.folia.domain.lyrics.tune.TuneGlyphFallback
import dev.folia.domain.lyrics.tune.TuneLyricLayout
import dev.folia.domain.lyrics.tune.TunePalette
import dev.folia.domain.lyrics.tune.TunePixelFont
import dev.folia.domain.lyrics.tune.TuneProps
import dev.folia.domain.lyrics.tune.TuneSceneChoice
import dev.folia.domain.lyrics.tune.TuneStage
import dev.folia.domain.lyrics.tune.TuneBeatMark
import dev.folia.domain.lyrics.tune.TuneTones
import dev.folia.domain.lyrics.tune.TUNE_REST_POSE
import dev.folia.domain.lyrics.tune.TuneDecorations
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.WordColor
import dev.folia.gl.GlSpriteBatch
import dev.folia.gl.GlTextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 调谐（上游 `VisualizerTune` + `tune/display.ts` + `tune/lyricLayer.ts` + `tune/runtime.ts`）的 GL 表面。
 *
 * 画面由三层组成（与上游 Pixi stage 顺序一致）：
 *  1. 整屏片元着色器直接采样 RGBA8 终端字符网格（`uCells`）与 128×12 单色等宽 ASCII 图集（`uAtlas`）；
 *  2. 48×48 像素角色 sprite（像素由 domain 的 [TuneActor] 绘制，浅色纸面带 1px 描边）；
 *  3. 歌词横幅 sprite：真实颜色、整像素不透明、最近邻采样；唱过的与未唱的分两块 UV 裁剪绘制，
 *     未唱部分用 alpha 淡化，位置逐显示帧按小数格滑动（场景网格仍按 30fps 整格步进）。
 *
 * 线程约定同其它 GL 样式：Compose 主线程只写 volatile 输入；引擎推进、贴图上传与绘制都在 GL 线程。
 */
internal class TuneView(context: Context) : GlTextureView(context) {

    private val appContext = context.applicationContext

    @Volatile private var positionMs = 0L
    @Volatile private var playing = false
    @Volatile var audioClock: AudioClock? = null
    @Volatile private var songInput: SongInput? = null
    @Volatile private var styleConfig: StyleConfig? = null
    @Volatile private var beatsMs: List<Long> = emptyList()
    @Volatile private var downbeatsMs: List<Long> = emptyList()
    @Volatile private var audio: RealtimeFrame = RealtimeFrame.SILENT

    data class SongInput(val seed: String, val lines: List<ParsedLyricLine>)

    data class StyleConfig(
        val paperCss: String,
        val inkCss: String,
        val wordColors: List<WordColor>,
        val themeWeight: Int?,
        val lyricsFontScale: Double,
        val character: TuneCharacter,
        val scene: TuneSceneChoice,
        val keywordColors: Boolean,
        val beatStrength: Float,
        val calm: Boolean,
        val transparent: Boolean,
    )

    fun update(positionMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.playing = playing
        setAnimating(playing)
        invalidateFrame()
    }

    fun setSong(input: SongInput) {
        songInput = input
        invalidateFrame()
    }

    fun setStyleConfig(config: StyleConfig) {
        styleConfig = config
        invalidateFrame()
    }

    fun setExtras(beatsMs: List<Long>, downbeatsMs: List<Long>) {
        this.beatsMs = beatsMs
        this.downbeatsMs = downbeatsMs
        invalidateFrame()
    }

    fun setAudio(frame: RealtimeFrame) {
        audio = frame
        invalidateFrame()
    }

    private val glRenderer = Renderer()

    /** 主线程置位、GL 线程读取：必须是 volatile，否则旧样式的循环可能一直看不到。 */
    @Volatile
    private var destroyed = false

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    override fun onDetachedFromWindow() {
        destroyed = true
        super.onDetachedFromWindow()
    }

    fun destroy() {
        destroyed = true
        // 停在组合层：停掉渲染线程；GL 资源在 GL 线程收尾或随 EGL 上下文销毁回收，
        // 不在主线程直接 glDelete*（旧实现那样做既没有当前上下文又和渲染线程抢资源）。
        release()
    }

    private class BannerSlot(val texture: Int, val width: Int, val height: Int)

    private class BeatState(
        val playing: Boolean,
        val marks: List<TuneBeatMark>,
        val heardAt: Double?,
        val lift: Double,
    )

    private inner class Renderer : GlTextureView.Renderer {

        private var widthPx = 0
        private var heightPx = 0
        private var lastWallMs = 0L
        private var broken = false
        private var errorLogged = false
        private var glReleased = false

        private var font: TunePixelFont? = null
        private var engine: TuneEngine? = null
        private var installedSeed: String? = null

        // ─── GL 资源 ──────────────────────────────────────────────────────────
        private var displayProgram: GlProgram? = null
        private var spriteBatch: GlSpriteBatch? = null
        private var gridTex = 0
        private var atlasTex = 0
        private var actorTex = 0
        private var gridTexCols = 0
        private var gridTexRows = 0
        private var atlasWeight = -1
        private var lastGridVersion = -1
        private var lastActorVersion = -1
        private var displayU: IntArray = IntArray(0)

        private var lastLyricGeneration = -1
        private var lastTonesKey: String? = null
        private var lastWeightNorm = Double.NaN
        private val slots = IdentityHashMap<TuneBanner, BannerSlot>()

        // ─── 节拍时钟（上游 beatFxLive.ts 在调谐用到的子集）────────────────────
        private var beatTrackKey: String? = null
        private var beatInstalledKey: String? = null
        private var beatInstalledBeats: List<Long>? = null
        private var beatInstalledDownbeats: List<Long>? = null
        private var beatMarks: List<TuneBeatMark> = emptyList()
        private var beatHoldUntilMs = 0L
        private var beatHeardAt: Double? = null
        private var lastStepMs = 0L

        override fun onSurfaceCreated() {
            try {
                val f = font ?: loadFont().also { font = it }
                if (f == null) {
                    broken = true
                    return
                }
                createGlResources()
                broken = false
            } catch (t: Throwable) {
                broken = true
                if (!errorLogged) {
                    errorLogged = true
                    Log.e("TuneView", "setup failed", t)
                }
            }
        }

        override fun onSurfaceChanged(width: Int, height: Int) {
            widthPx = width
            heightPx = height
        }

        private fun loadFont(): TunePixelFont? {
            return try {
                val bytes = appContext.assets.open("tune/fusion-pixel-10px.fpx").use { it.readBytes() }
                TunePixelFont.parse(bytes, canvasFallback())
            } catch (t: Throwable) {
                Log.e("TuneView", "font load failed", t)
                null
            }
        }

        private fun createGlResources() {
            // 新上下文：旧 GL 对象已失效，只清 CPU 侧记录。
            slots.clear()
            displayProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            val program = displayProgram!!
            spriteBatch = GlSpriteBatch(1024)
            val handle = program.handle
            displayU = intArrayOf(
                GLES30.glGetUniformLocation(handle, "uCells"),
                GLES30.glGetUniformLocation(handle, "uAtlas"),
                GLES30.glGetUniformLocation(handle, "uStyle"),
                GLES30.glGetUniformLocation(handle, "uPaper"),
                GLES30.glGetUniformLocation(handle, "uInk"),
                GLES30.glGetUniformLocation(handle, "uAccent"),
                GLES30.glGetUniformLocation(handle, "uPrism"),
                GLES30.glGetUniformLocation(handle, "uWeight"),
            )
            gridTex = newTexture()
            atlasTex = newTexture()
            actorTex = newTexture()
            gridTexCols = 0
            gridTexRows = 0
            atlasWeight = -1
            lastGridVersion = -1
            lastActorVersion = -1
            lastLyricGeneration = -1
            lastTonesKey = null
            lastWeightNorm = Double.NaN
            // 节拍时钟的曲目状态跨上下文无需保留；下一帧按 songKey 重建。
            beatTrackKey = null
            beatInstalledKey = null
            beatMarks = emptyList()
            beatHeardAt = null
        }

        private fun newTexture(): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        private fun uploadRgba(texture: Int, width: Int, height: Int, bytes: ByteArray) {
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buffer.put(bytes)
            buffer.position(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
            )
        }

        private fun releaseTexture(texture: Int) {
            if (texture == 0) return
            GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
        }

        override fun onDrawFrame() {
            if (destroyed) {
                if (!glReleased) {
                    glReleased = true
                    runCatching { release() }
                }
                clearTransparent()
                return
            }
            if (broken) {
                clearTransparent()
                return
            }
            val cfg = styleConfig
            val song = songInput
            val w = widthPx
            val h = heightPx
            val batch = spriteBatch
            if (cfg == null || song == null || w <= 0 || h <= 0 || batch == null) {
                clearTransparent()
                return
            }
            try {
                val wall = SystemClock.elapsedRealtime()
                val deltaMs = if (lastWallMs == 0L) 0.0 else min(160.0, max(0.0, (wall - lastWallMs).toDouble()))
                lastWallMs = wall

                var eng = engine
                if (eng == null) {
                    val f = font ?: run { clearTransparent(); return }
                    eng = TuneEngine(f, song.seed, song.lines)
                    engine = eng
                    installedSeed = song.seed
                } else if (song.seed != installedSeed || song.lines !== eng.lines) {
                    eng.setSong(song.seed, song.lines, wall.toDouble())
                    installedSeed = song.seed
                }

                // 统一音频时钟给出连续位置；没有时退回快照值（预览 / 测试）。
                val nowSec = (audioClock?.positionMs() ?: positionMs) / 1000.0
                val beat = stepBeatFx(song.seed, cfg.beatStrength, wall, nowSec, playing)
                val realtime = audio
                val silent = realtime.rms <= 0f && realtime.bass <= 0f && realtime.mid <= 0f &&
                    realtime.treble <= 0f && realtime.bands.all { it <= 0f }
                val signal = !silent
                val power: Double
                val bass: Double
                if (signal) {
                    power = realtime.rms.coerceIn(0f, 1f) * 255.0
                    bass = realtime.bass.coerceIn(0f, 1f) * 255.0
                } else {
                    // 上游无分析器时的待机呼吸：0..40。
                    val breath = (sin(wall / 2000.0) + 1.0) * 20.0
                    power = breath
                    bass = breath
                }

                val props = TuneProps(
                    now = nowSec,
                    paused = !playing,
                    staticMode = false,
                    scene = cfg.scene,
                    character = cfg.character,
                    keywordColors = cfg.keywordColors,
                    showText = true,
                    paperCss = cfg.paperCss,
                    inkCss = cfg.inkCss,
                    wordColors = cfg.wordColors,
                    themeWeight = cfg.themeWeight,
                    lyricsFontScale = cfg.lyricsFontScale,
                    reserveTop = 0.0,
                    transparent = cfg.transparent,
                    calm = cfg.calm,
                    power = power,
                    bass = bass,
                    signal = signal,
                    beats = if (beat.playing && beat.marks.size > 1) beat.marks else null,
                    heard = beat.heardAt ?: nowSec,
                    lift = beat.lift,
                    playingBeat = beat.playing,
                )
                eng.tick(deltaMs, wall.toDouble(), props, w, h)
                render(eng, w, h, batch)
            } catch (t: Throwable) {
                if (!errorLogged) {
                    errorLogged = true
                    Log.e("TuneView", "draw frame failed", t)
                }
                clearTransparent()
            }
        }

        /**
         * 上游 beatFxLive 的调谐子集：节拍表来自当前曲目的 beatsMs/downbeatsMs，切歌保持 1500ms 就绪，
         * 暂停时 heard 为 null；效果强度直接取智能动感 `tune.actorBeat` 的 0..2。
         */
        private fun stepBeatFx(
            songKey: String,
            beatStrength: Float,
            nowWallMs: Long,
            nowSec: Double,
            playingAudio: Boolean,
        ): BeatState {
            if (beatStrength <= 0f) {
                if (beatTrackKey != null) {
                    beatTrackKey = null
                    beatInstalledKey = null
                    beatInstalledBeats = null
                    beatInstalledDownbeats = null
                    beatMarks = emptyList()
                    beatHoldUntilMs = 0L
                }
                beatHeardAt = null
                lastStepMs = nowWallMs
                return BeatState(false, emptyList(), null, 1.0)
            }
            if (songKey != beatTrackKey) {
                val wasReady = beatTrackKey != null &&
                    (beatMarks.isNotEmpty() || (beatHoldUntilMs > 0 && nowWallMs < beatHoldUntilMs))
                beatHoldUntilMs = if (wasReady) max(beatHoldUntilMs, nowWallMs + READY_HOLD_MS) else 0L
                beatTrackKey = songKey
                beatInstalledKey = null
                beatInstalledBeats = null
                beatInstalledDownbeats = null
                beatMarks = emptyList()
            }
            val b = beatsMs
            val d = downbeatsMs
            if (beatInstalledKey != songKey || beatInstalledBeats !== b || beatInstalledDownbeats !== d) {
                beatInstalledKey = songKey
                beatInstalledBeats = b
                beatInstalledDownbeats = d
                beatMarks = mergeBeatMarks(b, d)
                if (beatMarks.isNotEmpty()) beatHoldUntilMs = 0L
            }
            lastStepMs = nowWallMs
            val ready = beatTrackKey != null &&
                (beatMarks.isNotEmpty() || (beatHoldUntilMs > 0 && nowWallMs < beatHoldUntilMs))
            beatHeardAt = if (playingAudio) nowSec else null
            val strength = beatStrength.toDouble().coerceIn(0.0, 2.0)
            val playing = ready
            return BeatState(
                playing = playing,
                marks = beatMarks,
                heardAt = beatHeardAt,
                lift = if (playing) strength else 1.0,
            )
        }

        private fun mergeBeatMarks(beatsMs: List<Long>, downbeatsMs: List<Long>): List<TuneBeatMark> {
            if (beatsMs.isEmpty() && downbeatsMs.isEmpty()) return emptyList()
            val downbeatSet = downbeatsMs.toHashSet()
            val beatSet = beatsMs.toHashSet()
            val result = ArrayList<TuneBeatMark>(beatsMs.size + downbeatsMs.size)
            for (ms in beatsMs) result += TuneBeatMark(ms / 1000.0, downbeatSet.contains(ms))
            for (ms in downbeatsMs) {
                if (!beatSet.contains(ms)) result += TuneBeatMark(ms / 1000.0, true)
            }
            result.sortBy { it.t }
            return result
        }

        private fun render(eng: TuneEngine, w: Int, h: Int, batch: GlSpriteBatch) {
            val program = displayProgram ?: return
            GLES30.glViewport(0, 0, w, h)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)

            // ─── 1. 终端字符网格 ────────────────────────────────────────────────
            if (gridTexCols != eng.cols || gridTexRows != eng.rows) {
                gridTexCols = eng.cols
                gridTexRows = eng.rows
                lastGridVersion = -1
            }
            val gridData = eng.gridData
            if (gridData != null && lastGridVersion != eng.gridVersion) {
                uploadRgba(gridTex, eng.cols, eng.rows, gridData)
                lastGridVersion = eng.gridVersion
            }
            if (atlasWeight != eng.weight) {
                uploadRgba(atlasTex, ATLAS_WIDTH, ATLAS_HEIGHT, buildAtlas(eng.weight))
                atlasWeight = eng.weight
            }
            val palette = eng.palette
            val accent = TuneDecorations.ACCENTS[eng.character] ?: doubleArrayOf(1.0, 1.0, 1.0)
            program.bind()
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, gridTex)
            GLES30.glUniform1i(displayU[0], 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTex)
            GLES30.glUniform1i(displayU[1], 1)
            GLES30.glUniform4f(
                displayU[2],
                eng.cols.toFloat(),
                eng.rows.toFloat(),
                if (palette.light) 1f else 0f,
                if (eng.transparent) 1f else 0f,
            )
            GLES30.glUniform3f(displayU[3], palette.paper[0].toFloat(), palette.paper[1].toFloat(), palette.paper[2].toFloat())
            GLES30.glUniform3f(displayU[4], palette.ink[0].toFloat(), palette.ink[1].toFloat(), palette.ink[2].toFloat())
            GLES30.glUniform3f(displayU[5], accent[0].toFloat(), accent[1].toFloat(), accent[2].toFloat())
            GLES30.glUniform1f(displayU[6], if (eng.character == TuneCharacter.GEMINI) 1f else 0f)
            GLES30.glUniform1f(displayU[7], eng.weightNorm.toFloat())
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            program.unbind()

            // ─── 2. 角色 sprite + 3. 歌词横幅 ───────────────────────────────────
            batch.begin(w, h)
            if (eng.actorVersion > 0 && lastActorVersion != eng.actorVersion) {
                uploadActor(eng.actorPixels)
                lastActorVersion = eng.actorVersion
            }
            if (eng.actorVersion > 0) {
                val spriteScale = min(w, h) / 115.0
                val cx = floor(eng.actorX * w / eng.cols + 0.5).toFloat()
                val cy = floor(eng.actorY * h / eng.rows + 0.5).toFloat()
                val half = 24.0 * spriteScale
                val centerY = (cy - eng.actorAnchor * spriteScale + half).toFloat()
                batch.draw(
                    actorTex,
                    cx,
                    centerY,
                    half.toFloat(),
                    half.toFloat(),
                )
            }

            // 歌词层：重建代际 / 着色 key / 字重变化时清空横幅贴图（上游 lyricLayer.clear / setWeight）。
            if (lastLyricGeneration != eng.lyricGeneration ||
                lastTonesKey != eng.tones.key ||
                lastWeightNorm != eng.weightNorm
            ) {
                releaseSlots()
                lastLyricGeneration = eng.lyricGeneration
                lastTonesKey = eng.tones.key
                lastWeightNorm = eng.weightNorm
            }
            val layout = eng.layout
            val cellW = eng.cellWidth.toFloat()
            val cellH = eng.cellHeight.toFloat()
            val used = HashSet<TuneBanner>()
            for (entry in layout) {
                val item = entry.item
                used += item
                val slot = slots[item] ?: createSlot(item, eng).also { slots[item] = it }
                val split = when {
                    entry.lit < 0 -> 0
                    entry.lit >= item.letters.size -> item.width + 1
                    else -> item.letters[entry.lit].offset
                }
                val x = (entry.left * cellW).toFloat()
                val top = item.y * cellH
                val bannerHeight = eng.bannerHeight
                drawBannerPiece(batch, slot, item, 0, split, 1f, x, top, cellW, cellH, bannerHeight)
                drawBannerPiece(batch, slot, item, split, item.width + 1, entry.light.toFloat(), x, top, cellW, cellH, bannerHeight)
            }
            if (slots.isNotEmpty()) {
                val iterator = slots.entries.iterator()
                while (iterator.hasNext()) {
                    val e = iterator.next()
                    if (e.key !in used) {
                        releaseTexture(e.value.texture)
                        iterator.remove()
                    }
                }
            }
            batch.end()
        }

        private fun createSlot(item: TuneBanner, eng: TuneEngine): BannerSlot {
            val painted = TuneBannerPainter.paint(item, eng.bannerHeight, eng.weightNorm, eng.tones)
            val tex = newTexture()
            uploadPixels(tex, painted.width, painted.height, painted.pixels)
            return BannerSlot(tex, painted.width, painted.height)
        }

        private fun drawBannerPiece(
            batch: GlSpriteBatch,
            slot: BannerSlot,
            item: TuneBanner,
            from: Int,
            to: Int,
            alpha: Float,
            x: Float,
            top: Float,
            cellW: Float,
            cellH: Float,
            heightCells: Int,
        ) {
            if (to <= from) return
            val texW = slot.width.toFloat()
            val u0 = (from * TuneBannerPainter.SCALE) / texW
            val u1 = (to * TuneBannerPainter.SCALE) / texW
            val destLeft = x + from * cellW
            val destWidth = (to - from) * cellW
            val destHeight = heightCells * cellH
            val halfW = destWidth / 2f
            val halfH = destHeight / 2f
            val cx = destLeft + halfW
            val cy = top + halfH
            batch.draw(
                slot.texture,
                cx,
                cy,
                halfW,
                halfH,
                0f,
                u0,
                0f,
                u1,
                1f,
                alpha,
                alpha,
                alpha,
                alpha,
            )
        }

        private fun uploadPixels(texture: Int, width: Int, height: Int, pixels: IntArray) {
            val out = ByteArray(width * height * 4)
            var o = 0
            for (p in pixels) {
                out[o++] = ((p ushr 16) and 0xFF).toByte()
                out[o++] = ((p ushr 8) and 0xFF).toByte()
                out[o++] = (p and 0xFF).toByte()
                out[o++] = ((p ushr 24) and 0xFF).toByte()
            }
            uploadRgba(texture, width, height, out)
        }

        private fun uploadActor(pixels: IntArray) {
            val out = ByteArray(48 * 48 * 4)
            var o = 0
            for (p in pixels) {
                val a = (p ushr 24) and 0xFF
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                // 预乘 alpha 上传：GlSpriteBatch 的混合为 ONE / ONE_MINUS_SRC_ALPHA。
                out[o++] = ((r * a + 127) / 255).toByte()
                out[o++] = ((g * a + 127) / 255).toByte()
                out[o++] = ((b * a + 127) / 255).toByte()
                out[o++] = a.toByte()
            }
            uploadRgba(actorTex, 48, 48, out)
        }

        private fun releaseSlots() {
            for (slot in slots.values) releaseTexture(slot.texture)
            slots.clear()
        }

        private fun clearTransparent() {
            GLES30.glViewport(0, 0, max(1, widthPx), max(1, heightPx))
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }

        private fun canvasFallback(): TuneGlyphFallback = TuneGlyphFallback { char, rows, baseline ->
            if (rows > 32) return@TuneGlyphFallback null
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = baseline.toFloat()
                typeface = Typeface.SANS_SERIF
                textAlign = Paint.Align.LEFT
            }
            canvas.drawText(char, 0f, baseline.toFloat(), paint)
            val width = min(16, max(1, floor(paint.measureText(char) + 0.5).toInt()))
            val px = IntArray(16 * rows)
            bitmap.getPixels(px, 0, 16, 0, 0, 16, rows)
            val masks = IntArray(rows)
            for (y in 0 until rows) {
                var mask = 0
                for (x in 0 until width) {
                    val a = (px[y * 16 + x] ushr 24) and 0xFF
                    if (a > 110) mask = mask or (0x8000 ushr x)
                }
                masks[y] = mask
            }
            if (masks.any { it != 0 }) TuneFallbackGlyph(width + 1, masks) else null
        }

        private fun buildAtlas(weight: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 20f
                textAlign = Paint.Align.CENTER
                typeface = if (Build.VERSION.SDK_INT >= 28) {
                    Typeface.create(Typeface.MONOSPACE, weight, false)
                } else {
                    Typeface.create(Typeface.MONOSPACE, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
                }
            }
            val fm = paint.fontMetrics
            val baseline = 12f - (fm.ascent + fm.descent) / 2f
            for (code in 33 until 127) {
                val ch = code.toChar().toString()
                val measured = paint.measureText(ch)
                val oldScale = paint.textScaleX
                if (measured > 12f) paint.textScaleX = 12f / measured
                canvas.drawText(ch, code * 12f + 6f, baseline, paint)
                paint.textScaleX = oldScale
            }
            val px = IntArray(ATLAS_WIDTH * ATLAS_HEIGHT)
            bitmap.getPixels(px, 0, ATLAS_WIDTH, 0, 0, ATLAS_WIDTH, ATLAS_HEIGHT)
            val out = ByteArray(px.size * 4)
            var o = 0
            for (p in px) {
                out[o++] = 255.toByte()
                out[o++] = 255.toByte()
                out[o++] = 255.toByte()
                out[o++] = ((p ushr 24) and 0xFF).toByte()
            }
            bitmap.recycle()
            return out
        }

        fun release() {
            engine?.let { TuneShownScene.withdrawShownScene(it) }
            releaseSlots()
            spriteBatch?.release()
            spriteBatch = null
            displayProgram?.release()
            displayProgram = null
            gridTex = 0
            atlasTex = 0
            actorTex = 0
            atlasWeight = -1
            lastGridVersion = -1
            lastActorVersion = -1
            lastLyricGeneration = -1
        }
    }

    private companion object {
        const val ATLAS_WIDTH = 128 * 12
        const val ATLAS_HEIGHT = 24
        const val READY_HOLD_MS = 1500L

        const val VERTEX_SHADER = """#version 300 es
out vec2 vUV;
void main() {
    float x = gl_VertexID == 1 ? 2.0 : 0.0;
    float y = gl_VertexID == 2 ? 2.0 : 0.0;
    vec2 p = vec2(x, y);
    vUV = p;
    gl_Position = vec4(p * vec2(2.0, -2.0) + vec2(-1.0, 1.0), 0.0, 1.0);
}
"""

        const val FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUV;
out vec4 finalColor;
uniform sampler2D uCells;
uniform sampler2D uAtlas;
uniform vec4 uStyle;
uniform vec3 uPaper;
uniform vec3 uInk;
uniform vec3 uAccent;
uniform float uPrism;
uniform float uWeight;

float block(float code, float y) {
    if (code < 253.) return 0.;
    return code > 254. ? 1. : (code > 253. ? step(0.5, y) : 1. - step(0.5, y));
}
void main() {
    vec2 p = vUV * uStyle.xy;
    vec2 local = fract(p);
    vec3 cell = texture(uCells, (floor(p) + 0.5) / uStyle.xy).rgb;
    float code = floor(cell.r * 255. + 0.5);
    float a = cell.g * (code > 252. ? block(code, local.y)
        : texture(uAtlas, vec2((code + local.x) / 128., local.y)).a);
    if (cell.b == 0. && uWeight > 0. && local.x < uWeight && p.x >= 1.) {
        vec3 prev = texture(uCells, (floor(p) + vec2(-0.5, 0.5)) / uStyle.xy).rgb;
        if (prev.b == 0.) a = max(a, prev.g * block(floor(prev.r * 255. + 0.5), local.y));
    } else if (cell.b == 0. && code > 252. && uWeight < 0. && local.x > 1. + uWeight) {
        vec3 next = texture(uCells, (floor(p) + vec2(1.5, 0.5)) / uStyle.xy).rgb;
        a *= next.b == 0. ? block(floor(next.r * 255. + 0.5), local.y) : 0.;
    }
    vec3 accent = mix(uAccent, uAccent * 0.55, uStyle.z);
    if (uPrism > 0.5 && cell.b > 0.) {
        accent = mix(vec3(0.35, 0.88, 1.), vec3(1., 0.53, 0.93), smoothstep(0.56, 1., cell.b));
        accent *= 1. - uStyle.z * 0.45;
    }
    vec3 ink = mix(uInk, accent, min(1., cell.b * 1.2));
    finalColor = mix(vec4(uPaper, 1.) * (1. - uStyle.w), vec4(ink, 1.), a);
}
"""
    }
}
