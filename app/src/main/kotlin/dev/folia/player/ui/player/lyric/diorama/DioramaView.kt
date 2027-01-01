package dev.folia.player.ui.player.lyric.diorama

import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.RealtimeFrame
import dev.folia.gl.GlTextureView
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import kotlin.math.max
import kotlin.math.min

/**
 * 镜台的 GL 表面（[GlTextureView] 子类）+ 渲染器。
 *
 * 线程约定：Compose（主线程）通过 [update] / [setEngineInput] / [setAudio] / [setExtras] 写入 volatile
 * 快照；GL 渲染线程在 [Renderer.onDrawFrame] 里读快照、推进播放时钟与状态机、逐帧渲染。
 * 尺寸变化只重建窗口 surface（context 保留），[onSurfaceChanged] 更新投影——横竖屏因此连续。
 */
internal class DioramaView(context: Context) : GlTextureView(context) {

    // ─── 主线程写入的 volatile 输入 ───────────────────────────────────────────
    @Volatile private var positionMs = 0L
    @Volatile private var playing = false
    @Volatile var audioClock: AudioClock? = null
    @Volatile private var engineInput: DioramaEngine.Input? = null
    @Volatile private var audio = RealtimeFrame.SILENT
    @Volatile private var styleConfig: StyleConfig? = null

    /** 与尺寸无关、但由 Compose 决定的样式参数（主题色/字色/字体/调参外部项）。 */
    data class StyleConfig(
        val primaryColor: Long,
        val accentColor: Long,
        val secondaryColor: Long,
        val backgroundColor: Long,
        val wordColors: List<dev.folia.domain.model.WordColor>,
        val fontStyleKey: String,
        val fontWeight: Int,
        val lyricsFontScale: Double,
        val showLyrics: Boolean,
    )

    fun update(positionMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.playing = playing
        // 镜台自己管 elapsedTime（转场飞行 / 呼吸）与播放无关，暂停时仍要保持出帧；
        // 其它样式才跟随 playing 停帧（与上游 `paused` 时停 ticker 一致）。
        invalidateFrame()
    }

    fun setEngineInput(input: DioramaEngine.Input) {
        engineInput = input
        invalidateFrame()
    }

    fun setAudio(frame: RealtimeFrame) {
        audio = frame
        invalidateFrame()
    }

    fun setStyleConfig(config: StyleConfig) {
        styleConfig = config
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
        release()
    }

    /** GL 线程渲染器，整合时钟 / 引擎 / 场景。 */
    private inner class Renderer : GlTextureView.Renderer {
        private val clock = LyricPlaybackClock()
        private val engine = DioramaEngine()
        private val holder = DioramaSequencerStateHolder()
        private var sceneRenderer: DioramaSceneRenderer? = null
        private var typeface: Typeface = Typeface.DEFAULT
        private var lastNow = 0.0
        private var lastWallMs = 0L
        private var elapsed = 0.0
        private var broken = false
        private var loggedError = false
        private var glReleased = false

        override fun onSurfaceCreated() {
            try {
                typeface = resolveTypeface()
                sceneRenderer = DioramaSceneRenderer(DioramaTextRasterizer(typeface), queryAniso())
                sceneRenderer!!.setup()
                broken = false
            } catch (t: Throwable) {
                broken = true
                DioramaGl.logError("DioramaView", "setup failed", t)
            }
        }

        private fun queryAniso(): Float = try {
            DioramaGl.queryMaxAnisotropy()
        } catch (t: Throwable) {
            DioramaGl.logError("DioramaView", "aniso query failed", t)
            0f
        }

        private fun resolveTypeface(): Typeface {
            val key = styleConfig?.fontStyleKey ?: "serif"
            return try {
                when (key) {
                    "sans" -> Typeface.SANS_SERIF ?: Typeface.DEFAULT
                    "mono" -> Typeface.MONOSPACE ?: Typeface.DEFAULT
                    else -> Typeface.SERIF ?: Typeface.DEFAULT
                }
            } catch (t: Throwable) {
                DioramaGl.logError("DioramaView", "typeface resolve failed", t)
                Typeface.DEFAULT
            }
        }

        override fun onSurfaceChanged(w: Int, h: Int) {
            sceneRenderer?.onSurfaceChanged(w, h)
        }

        override fun onReleased() {
            destroyed = true
            if (!glReleased) {
                glReleased = true
                runCatching { sceneRenderer?.release() }
                sceneRenderer = null
            }
        }

        override fun onDrawFrame() {
            if (destroyed) {
                // GL 释放只在 GL 线程做（旧实现从主线程调 sceneRenderer.release()，没有当前上下文）。
                if (!glReleased) {
                    glReleased = true
                    runCatching { sceneRenderer?.release() }
                    sceneRenderer = null
                }
                DioramaGl.clearTransparent(0f)
                return
            }
            if (broken) {
                DioramaGl.clearTransparent(0f)
                return
            }
            val sr = sceneRenderer ?: run { DioramaGl.clearTransparent(0f); return }
            try {
                val wall = SystemClock.elapsedRealtime()
                val dt = if (lastWallMs == 0L) 0.0 else min(0.5, max(0.0, (wall - lastWallMs) / 1000.0))
                lastWallMs = wall

                val clockNow = audioClock
                val now = if (clockNow != null) {
                    clockNow.positionMs() / 1000.0
                } else {
                    clock.anchor(positionMs / 1000.0)
                    if (playing) clock.advance(dt)
                    clock.seconds
                }

                // 自管 elapsedTime（转场飞行 / 呼吸），与播放无关，暂停时仍走。
                elapsed += dt

                val cfg = styleConfig
                val input = engineInput
                if (cfg == null || input == null) {
                    DioramaGl.clearTransparent(0f)
                    return
                }

                // 推进场景状态机。
                val frame = engine.tick(input, holder, now, playing, wall) ?: run {
                    DioramaGl.clearTransparent(0f)
                    return
                }

                // 构造本帧 Prepared（歌词/主题/调参），注入预转换的 DioramaLine。
                val tuning = currentTuning ?: dev.folia.domain.lyrics.diorama.DioramaTuning.DEFAULT
                val prepared = DioramaPrepared(
                    seed = input.seed,
                    lines = engine.convertLines(frame.effectiveLines),
                    primaryColor = cfg.primaryColor,
                    accentColor = cfg.accentColor,
                    secondaryColor = cfg.secondaryColor,
                    backgroundColor = cfg.backgroundColor,
                    wordColors = cfg.wordColors,
                    tuning = tuning,
                    intensityKey = intensityKey ?: "normal",
                    lyricsFontScale = cfg.lyricsFontScale,
                    fontStyleKey = cfg.fontStyleKey,
                    fontWeight = cfg.fontWeight,
                    durationMs = durationMsPayload,
                )

                val realtime = audio
                sr.render(
                    prepared = prepared,
                    owner = holder,
                    now = now, delta = dt, elapsedTime = elapsed,
                    bass = realtime.bass.toDouble(),
                    mid = realtime.mid.toDouble(),
                    treble = realtime.treble.toDouble(),
                    showLyrics = cfg.showLyrics,
                )
                lastNow = now
            } catch (t: Throwable) {
                if (!loggedError) {
                    loggedError = true
                    DioramaGl.logError("DioramaView", "draw frame failed", t)
                }
                DioramaGl.clearTransparent(0f)
            }
        }

        // 由外部（View）转发的额外 payload（节拍表/时长/调参/强度档），避免 StyleConfig 过宽。
        @Volatile var durationMsPayload: Long = 0L
        @Volatile var currentTuning: dev.folia.domain.lyrics.diorama.DioramaTuning? = null
        @Volatile var intensityKey: String? = "normal"

        @Suppress("UNUSED_VARIABLE")
        private val unusedLastNow get() = lastNow
    }

    /** 由 Compose 侧调用的附加输入（时长、调参、强度档）。 */
    fun setExtras(
        durationMs: Long,
        tuning: dev.folia.domain.lyrics.diorama.DioramaTuning,
        intensityKey: String,
    ) {
        val r = glRenderer
        r.durationMsPayload = durationMs
        r.currentTuning = tuning
        r.intensityKey = intensityKey
        invalidateFrame()
    }
}
