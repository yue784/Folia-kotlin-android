package dev.folia.player.ui.player.lyric.diorama

import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import dev.folia.domain.model.RealtimeFrame
import dev.folia.gl.GlTextureView
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import kotlin.math.max
import kotlin.math.min

/**
 * 镜台的 GL 表面（[GlTextureView] 子类）+ 渲染器。
 *
 * 线程约定：Compose（主线程）通过 [update] / [setEngineInput] / [setAudio] / [setBeatParams] 写入 volatile
 * 快照；GL 渲染线程在 [Renderer.onDrawFrame] 里读快照、推进播放时钟与状态机、逐帧渲染。
 * 尺寸变化只重建窗口 surface（context 保留），[onSurfaceChanged] 更新投影——横竖屏因此连续。
 */
internal class DioramaView(context: Context) : GlTextureView(context) {

    // ─── 主线程写入的 volatile 输入 ───────────────────────────────────────────
    @Volatile private var positionMs = 0L
    @Volatile private var playing = false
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
        val beatReactive: Boolean,
        val beatIntensity: Float,
        val showLyrics: Boolean,
    )

    fun update(positionMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.playing = playing
    }

    fun setEngineInput(input: DioramaEngine.Input) { engineInput = input }
    fun setAudio(frame: RealtimeFrame) { audio = frame }
    fun setStyleConfig(config: StyleConfig) { styleConfig = config }

    private val glRenderer = Renderer()
    private var destroyed = false

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    override fun onDetachedFromWindow() {
        destroyed = true
        super.onDetachedFromWindow()
        glRenderer.destroy()
    }

    fun destroy() {
        destroyed = true
        glRenderer.destroy()
    }

    /** GL 线程渲染器，整合时钟 / 引擎 / 节拍时钟 / 场景。 */
    private inner class Renderer : GlTextureView.Renderer {
        private val clock = LyricPlaybackClock()
        private val engine = DioramaEngine()
        private val holder = DioramaSequencerStateHolder()
        private val beatClock = DioramaBeatClock()
        private var sceneRenderer: DioramaSceneRenderer? = null
        private var typeface: Typeface = Typeface.DEFAULT
        private var lastNow = 0.0
        private var lastWallMs = 0L
        private var elapsed = 0.0
        /** 节拍时钟当前已接入的曲目 seed；null = 当前未启用（智能动感关闭）。 */
        private var beatSeedKey: String? = null
        /** 已安装进时钟的节拍/重拍表引用（按引用比较，异步落库后的新表也能触发重装）。 */
        private var installedBeats: List<Long>? = null
        private var installedDownbeats: List<Long>? = null
        private var broken = false
        private var loggedError = false

        override fun onSurfaceCreated() {
            try {
                typeface = resolveTypeface()
                sceneRenderer = DioramaSceneRenderer(DioramaTextRasterizer(typeface), queryAniso())
                sceneRenderer!!.setup()
                beatClock.setIntensities(styleConfig?.beatReactive ?: false, styleConfig?.beatIntensity ?: 0f)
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

        override fun onDrawFrame() {
            if (broken || destroyed) {
                DioramaGl.clearTransparent(0f)
                return
            }
            val sr = sceneRenderer ?: run { DioramaGl.clearTransparent(0f); return }
            try {
                val wall = SystemClock.elapsedRealtime()
                val dt = if (lastWallMs == 0L) 0.0 else min(0.1, max(0.0, (wall - lastWallMs) / 1000.0))
                lastWallMs = wall

                clock.anchor(positionMs / 1000.0)
                if (playing) clock.advance(dt)
                val now = clock.seconds

                // 自管 elapsedTime（转场飞行 / 呼吸），与播放无关，暂停时仍走。
                elapsed += dt

                val cfg = styleConfig
                val input = engineInput
                if (cfg == null || input == null) {
                    DioramaGl.clearTransparent(0f)
                    return
                }

                // 节拍表投递给 BeatClock（智能动感）：
                //  - 曲目变化 → beginTrack（清空旧事件，保留 fired 计数）+ resetCounter；
                //  - 节拍表本身变化（播放器异步读库，往往晚于首帧到达）→ 按引用重装事件；
                //  - 开关关闭 → stop()，让 isBeatFxReady 回到 false，粒子退回频段 onset（上游 stopBeatFx）。
                val beats = beatsMsPayload
                val downbeats = downbeatsMsPayload
                if (cfg.beatReactive) {
                    if (input.seed != beatSeedKey) {
                        beatSeedKey = input.seed
                        beatClock.beginTrack(input.seed, wall)
                        beatClock.resetCounter()
                        installedBeats = null
                        installedDownbeats = null
                    }
                    if (beats !== installedBeats || downbeats !== installedDownbeats) {
                        installedBeats = beats
                        installedDownbeats = downbeats
                        beatClock.setEvents(input.seed, beats, downbeats, wall)
                    }
                    beatClock.setIntensities(true, cfg.beatIntensity)
                } else {
                    if (beatSeedKey != null) {
                        beatSeedKey = null
                        beatClock.stop()
                        installedBeats = null
                        installedDownbeats = null
                    }
                    beatClock.setIntensities(false, 0f)
                }
                val heard = if (playing) now else null
                beatClock.step(heard, wall)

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
                    beatsMs = beatsMsPayload,
                    downbeatsMs = downbeatsMsPayload,
                    beatReactive = cfg.beatReactive,
                    beatIntensity = cfg.beatIntensity,
                    durationMs = durationMsPayload,
                )

                val realtime = audio
                sr.render(
                    prepared = prepared,
                    owner = holder,
                    now = now, delta = dt, elapsedTime = elapsed,
                    beatClock = beatClock,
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

        fun destroy() {
            sceneRenderer?.release()
            sceneRenderer = null
        }

        // 由外部（View）转发的额外 payload（节拍表/时长/调参/强度档），避免 StyleConfig 过宽。
        @Volatile var beatsMsPayload: List<Long> = emptyList()
        @Volatile var downbeatsMsPayload: List<Long> = emptyList()
        @Volatile var durationMsPayload: Long = 0L
        @Volatile var currentTuning: dev.folia.domain.lyrics.diorama.DioramaTuning? = null
        @Volatile var intensityKey: String? = "normal"

        @Suppress("UNUSED_VARIABLE")
        private val unusedLastNow get() = lastNow
    }

    /** 由 Compose 侧调用的附加输入（节拍表、时长、调参、强度档）。 */
    fun setExtras(
        beatsMs: List<Long>,
        downbeatsMs: List<Long>,
        durationMs: Long,
        tuning: dev.folia.domain.lyrics.diorama.DioramaTuning,
        intensityKey: String,
    ) {
        val r = glRenderer
        r.beatsMsPayload = beatsMs
        r.downbeatsMsPayload = downbeatsMs
        r.durationMsPayload = durationMs
        r.currentTuning = tuning
        r.intensityKey = intensityKey
    }
}
