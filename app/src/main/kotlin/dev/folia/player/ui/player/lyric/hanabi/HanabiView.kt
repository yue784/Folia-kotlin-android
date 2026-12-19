package dev.folia.player.ui.player.lyric.hanabi

import android.content.Context
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLES30
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiProgram
import dev.folia.domain.lyrics.hanabi.HanabiRenderQuality
import dev.folia.domain.lyrics.hanabi.HanabiSceneFrames
import dev.folia.domain.lyrics.hanabi.HanabiTransitions
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.PaletteRole
import dev.folia.domain.lyrics.hanabi.hanabiChorusWeight
import dev.folia.domain.lyrics.hanabi.hanabiScreenBloomStrength
import dev.folia.domain.playback.AudioClock
import dev.folia.gl.GlRenderTarget
import dev.folia.gl.GlTextureView
import dev.folia.gl.GlTextAtlas
import dev.folia.player.integration.RunLog
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 一首歌在 GL 线程上的全部输入。
 *
 * 排版（`HanabiScene`）不依赖 GL，所以这些参数可以在后台线程拼好；场景本身由渲染器
 * 在 GL 线程按段落一段一段建（段落缓存当前段 ±1），与上游 `PixiSceneCache` 同一套节奏。
 *
 * **这里刻意不带画布尺寸**。像素尺寸只有一个真值来源：`onSurfaceChanged` 给的 GL 表面大小。
 * Compose 侧的 dp→px 换算会差 1–2px，一旦让两份尺寸各自存在、再拿它们相互校验，
 * 就等于把一个必然对不上的比较放到热路径上——之前整幅场景静默不画就是这么来的。
 */
class HanabiPrepared(
    val program: HanabiProgram,
    val theme: HanabiColor.ThemeColors,
    val tuning: HanabiTuning,
    val title: String,
    val artist: String,
    val album: String,
    val fontScale: Double,
    val typeface: Typeface,
    /** 画框装饰用的主题字体（默认字重 700；上游 resolveThemeFontWeight(theme, 700)）。 */
    val overlayTypeface: Typeface = typeface,
    /** 片尾详情字重（默认 600；上游 resolveThemeFontWeight(theme, 600)）。 */
    val detailWeight: Int = 600,
    /** 整曲节拍表（毫秒）：随拍烟花用。没有分析结果时为空，退化成不随拍。 */
    val beatsMs: List<Long> = emptyList(),
    val downbeatsMs: List<Long> = emptyList(),
    /** 智能动感 `hanabi.beatBursts` 效果强度 0..2，0 表示关闭。 */
    val beatBurstsStrength: Double = 0.0,
    /** 智能动感 `hanabi.beatPulse` 效果强度 0..2，0 表示关闭。 */
    val beatPulseStrength: Double = 0.0,
    /** 主题 lyricsIcons 里解析得到的 lucide 图标名（已去重、过滤无效项）。 */
    val icons: List<String> = emptyList(),
)

/**
 * 花火的 GL 视图：一个 GLES 3.0 表面、自己的渲染循环。
 *
 * 与上游 `createHanabiPixiRuntime.ts` 的分工一致——Compose 只推歌、配色、调参与播放进度，
 * 每帧的时间只在渲染器里读；层级是 夜空底 → 段落场景（可带转场模糊）→ 片尾卡 → 画框。
 */
class HanabiView(context: Context) : GlTextureView(context) {

    @Volatile
    var positionMs: Long = 0L

    @Volatile
    var playing: Boolean = false

    /** 统一音频时钟：有值时逐帧直接读连续播放位置；为 null 时退回快照锚定外推。 */
    @Volatile
    var audioClock: AudioClock? = null

    /** 曲目与编译好的程序；换歌时整个换掉，渲染器自己清缓存。 */
    @Volatile
    var prepared: HanabiPrepared? = null

    private val glRenderer = HanabiRenderer(context.applicationContext, this)

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(positionMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.playing = playing
        setAnimating(playing)
        invalidateFrame()
    }

    override fun onDetachedFromWindow() {
        // 先停 GL 线程（super），再丢 CPU 侧引用；GL 资源随上下文销毁回收。
        super.onDetachedFromWindow()
        glRenderer.destroy()
    }
}

private class HanabiRenderer(
    private val context: Context,
    private val view: HanabiView,
) : GlTextureView.Renderer {

    // 这几个由 GL 线程建立、由主线程的 destroy() 置空，所以要 volatile：
    // 保证渲染循环能看到「视图已经走了」这件事，不会拿旧对象继续画。
    @Volatile
    private var batch: HanabiBatch? = null

    @Volatile
    private var sky: HanabiSkyShader? = null

    @Volatile
    private var atlas: GlTextAtlas? = null

    @Volatile
    private var glyphs: HanabiGlyphs? = null

    private var glyphTypeface: Typeface? = null
    private var glyphOverlayTypeface: Typeface? = null

    @Volatile
    private var blur: HanabiBlur? = null

    /** 全屏辉光；场景先画进它的离屏目标，最后与原图加色合成。 */
    @Volatile
    private var bloom: HanabiBloom? = null

    /** 视图已移除（主线程置位）：GL 线程不再碰任何 CPU 引用，资源随 EGL 上下文销毁回收。 */
    @Volatile
    private var released = false

    /**
     * 这一帧所有场景应该画进去的目标；null 表示直接画屏幕。
     *
     * 段落转场的模糊要切到自己的 FBO，切完必须回到这里——否则被模糊的那一段会被贴到屏幕上，
     * 而同一帧的其它元素还留在离屏目标里，画面就只剩一半。
     */
    private var frameTarget: GlRenderTarget? = null

    /** 粒子纹理（8 张白色位图）：建在 GL 线程，尺寸随密度。 */
    @Volatile
    private var textures: IntArray? = null

    private var width = 0
    private var height = 0
    private var density = 1f

    private var lastNow = 0.0
    private val clock = LyricPlaybackClock()

    /** 当前这份 [HanabiPrepared]；换歌、换配色、换尺寸都会换对象。 */
    private var current: HanabiPrepared? = null
    private val scenes = HashMap<Int, HanabiScene>()
    private var credits: HanabiCredits? = null
    private var creditsPalette: HanabiPalette? = null
    private var overlayPalette: HanabiPalette? = null

    private val skyStops = DoubleArray(4)
    private val skyColors = IntArray(4)
    private val screenXs = DoubleArray(4)
    private val screenYs = DoubleArray(4)

    override fun onSurfaceCreated() {
        // 上下文重建：所有 GL 对象作废，场景缓存也一起丢（字形 UV、纹理 id 都变了）。
        batch?.release()
        sky?.release()
        atlas?.release()
        blur?.release()
        bloom?.release()
        textures?.forEach { id -> GLES20.glDeleteTextures(1, intArrayOf(id), 0) }
        batch = HanabiBatch()
        sky = HanabiSkyShader()
        atlas = GlTextAtlas(2048).also { it.create() }
        blur = HanabiBlur()
        bloom = HanabiBloom()
        frameTarget = null
        textures = null
        glyphs = null
        glyphTypeface = null
        glyphOverlayTypeface = null
        releaseScenes()
        credits = null
        current = null
    }

    override fun onSurfaceChanged(w: Int, h: Int) {
        // 用视图自己的 resources（Activity 的），不要用 applicationContext：
        // 系统「显示大小」或分屏时两者的 density 会不一致，dp ↔ px 就换错比例。
        density = view.context.resources.displayMetrics.density
        width = w
        height = h
        // 纹理与场景都按尺寸烘焙，尺寸变了先全部作废，等渲染器按新尺寸重建。
        textures?.forEach { id -> GLES20.glDeleteTextures(1, intArrayOf(id), 0) }
        textures = null
        releaseScenes()
        credits?.release()
        credits = null
        GLES20.glViewport(0, 0, w, h)
    }

    /**
     * 一帧。
     *
     * 绘制本身可能在任意一处抛异常（着色器、纹理上传、装饰件的几何计算、离屏帧缓冲……）。
     * 只要异常逃出 `onDrawFrame`，GLSurfaceView 的渲染线程就会直接退出，画面永久冻在最后一帧——
     * 表现为「只有背景」。所以这里整帧兜住：记一次限流日志，丢掉这一帧，下一帧照常继续。
     */
    override fun onDrawFrame() {
        try {
            drawFrame()
        } catch (t: Throwable) {
            reportFrameError(t)
        }
    }

    private fun drawFrame() {
        if (released) return
        val b = batch ?: return
        val s = sky ?: return
        val a = atlas ?: return
        b.resetFrame()
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        if (width <= 1 || height <= 1) return

        val p = view.prepared
        // 夜空不透明度不到 1 时透出来的是主题背景色，不是黑。
        val theme = p?.theme ?: DEFAULT_THEME
        val background = theme.background

        // 没有程序时只画夜空：直接到屏幕，不必为一张静态底图跑辉光。
        if (p == null) {
            GLES20.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            resolveSky(theme, skyStops, skyColors)
            s.draw(skyStops, skyColors, tuningSky(null), width, height)
            return
        }

        val now = System.nanoTime() / 1_000_000_000.0
        val playing = view.playing
        val dt = if (!playing) 0.0 else min(0.5, max(0.0, now - lastNow))
        lastNow = now
        // 有统一音频时钟就直接读连续时间；没有时以快照为锚点逐帧外推——
        // positionMs 是几百毫秒一跳的阶梯值，直接读看不到上升、开花、写字。
        val audioClock = view.audioClock
        val time = if (audioClock != null) {
            audioClock.positionMs() / 1000.0
        } else {
            clock.anchor(view.positionMs / 1000.0)
            if (playing) clock.advance(dt)
            clock.seconds
        }

        // 天空画到屏幕（对齐上游 stage 的第一层 sky.view）：它是独立的底，**不进 bloom**。
        // 程序还没编译好、字形还没栅格时，屏幕上也得先有夜幕与烟花底子，不能是一块黑。
        GLES20.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, width, height)
        // 清成透明：夜空自己按 tuning.sky 给 alpha，余下的部分透出播放页背景
        // （上游 createHanabiPixiRuntime.ts 的 sky 层同样叠在共享背景上）。
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        resolveSky(theme, skyStops, skyColors)
        s.draw(skyStops, skyColors, tuningSky(p.tuning), width, height)

        // 全屏辉光：只挂在透明的 sceneLayer（字 / 烟花 / 拼贴 / 卡片）上，不含天空。
        // 整体辉光常驻，副歌再叠一层（上游 hanabiScreenBloom.ts 的同一公式）。
        val bloomer = bloom
        val bloomStrength = hanabiScreenBloomStrength(
            p.tuning.bloom,
            p.tuning.chorusBloom,
            hanabiChorusWeight(p.program.chorus, time),
        )
        val useBloom = bloomer != null && bloomStrength > 0.01
        if (useBloom) {
            // 场景图元画进透明的离屏层；跑完辉光再连同 sceneLayer 一起预乘叠回屏幕上的天空。
            bloomer!!.ensureSize(width, height)
            bloomer.begin()
            frameTarget = bloomer.sceneTarget
        } else {
            // 没有辉光时场景直接叠到已经画好的天空上。
            frameTarget = null
        }

        if (current !== p) {
            current = p
            releaseScenes()
            credits?.release()
            credits = null
            creditsPalette = null
            overlayPalette = null
        }
        val g = ensureGlyphs(p, a)
        val tex = ensureTextures(p)

        val frames = HanabiSceneFrames.resolve(p.program, time, true)
        val wanted = HashSet<Int>(4)
        for (layer in frames.layers) wanted += layer.index
        wanted += frames.activeIndex - 1
        wanted += frames.activeIndex + 1
        // 丢掉缓存的段落要把行纹理一起还给 GL；否则每换一段就漏一批纹理。
        scenes.entries.removeAll { (index, scene) ->
            val drop = index !in wanted || index !in p.program.paragraphs.indices
            if (drop) scene.release()
            drop
        }

        for (layer in frames.layers) {
            val scene = scenes[layer.index]
                ?: buildScene(p, layer.index, tex)?.also { scenes[layer.index] = it }
                ?: continue
            scene.setGlyphs(g)
            scene.bindTypeface(p.typeface)
        }

        // 片尾：最后一句唱完，歌词 1.2 秒淡出（同时加模糊），0.3 秒起片尾卡 0.8 秒淡入。
        val end = p.program.lyricEndTime
        val hasCredits = end != null && (p.title.isNotBlank() || p.artist.isNotBlank() || p.album.isNotBlank())
        val afterEnd = hasCredits && time > end
        val lyricAlpha = if (afterEnd) HanabiCredits.lyricAlpha(time, end) else 1.0
        val lyricBlur = if (afterEnd) (1.0 - lyricAlpha) * 6 else 0.0

        val spinTurn = if (p.tuning.textOnly) 0.0 else p.tuning.spin * HanabiScene.spinDirection(p.program.seed)
        // 随拍推镜（上游 `hanabi.beatPulse`）：每拍整层轻推一下，小节第一拍推得更深、左右交替轻摆。
        val beatPulseStrength = p.beatPulseStrength
        val pulseTransform = if (beatPulseStrength > 0.0) {
            val pulse = dev.folia.domain.lyrics.hanabi.HanabiBeat.pulse(p.beatsMs, p.downbeatsMs, time)
            dev.folia.domain.lyrics.hanabi.HanabiBeat.pulseTransform(
                pulse[0] * beatPulseStrength,
                pulse[1] * beatPulseStrength,
                pulse[2],
            )
        } else {
            doubleArrayOf(1.0, 0.0)
        }
        val beatScale = pulseTransform[0]
        val beatTilt = pulseTransform[1]
        var probedScene: HanabiScene? = null
        var probedFrame: HanabiTransitions.Frame? = null
        for (layer in frames.layers) {
            val scene = scenes[layer.index] ?: continue
            val alpha = layer.alpha * lyricAlpha
            if (alpha <= 0.002) continue
            val frame = HanabiTransitions.Frame(
                alpha = alpha,
                // 推镜作用在 sceneLayer 整层（上游 createHanabiPixiRuntime.ts），不与镜头变换重复：
                // scene.draw 里 frame 是外层容器变换，镜头容器在它内部。
                scale = layer.scale * beatScale,
                blur = max(layer.blur, lyricBlur),
                y = layer.y,
                rotation = layer.rotation * spinTurn + beatTilt,
            )
            if (layer.index == frames.activeIndex) {
                probedScene = scene
                probedFrame = frame
            }
            drawScene(scene, time, frame, b, a, tex)
        }
        noteOffscreen(probedScene, probedFrame, time, frames.activeIndex)

        // 场景画完：跑辉光链，把原图与辉光合成回屏幕。
        // 阈值比烟花层自己的辉光高（0.5 对 0.2）：只有字的白、烟花、贴纸亮边进辉光，画面不至于整片发灰。
        // 片尾卡与画框在上游不属于辉光层，所以放在合成之后画。
        if (useBloom) {
            val glowTexture = bloomer!!.end(SCREEN_BLOOM_THRESHOLD, SCREEN_BLOOM_KNEE)
            bloomer.composite(glowTexture, bloomStrength, tint = SCREEN_BLOOM_TINT)
            frameTarget = null
        }

        if (afterEnd) {
            val poster = HanabiCredits.posterAlpha(time, end)
            if (poster > 0.002) {
                val card = credits ?: buildCredits(p, g, a, tex)
                if (card != null) {
                    credits = card
                    b.begin(width, height)
                    b.alpha = poster.toFloat()
                    card.draw(time - end, b, a.texture)
                    b.alpha = 1f
                    b.end()
                }
            }
        }

        if (p.tuning.overlayFrame && !p.tuning.textOnly) {
            val palette = overlayPalette ?: HanabiColor.resolvePalette(PaletteRole.KAWAII, p.theme, p.tuning.colorMode)
                .also { overlayPalette = it }
            b.begin(width, height)
            HanabiOverlay.draw(b, width.toDouble(), height.toDouble(), palette, HanabiPainter(b, HanabiMatrix(), a.texture, g, tex))
            b.end()
        }

        // 一帧只做一件贵的事：先把字形备好（GL 线程才能真正栅格），再预建下一段。
        var working = false
        for (scene in scenes.values) {
            if (!working) working = scene.prepare(time)
        }
        if (!working) {
            val next = frames.activeIndex + 1
            if (next in p.program.paragraphs.indices && !scenes.containsKey(next)) {
                buildScene(p, next, tex)?.let { scenes[next] = it }
            }
        }

        noteFrame(b.submitted, time, frames.activeIndex, p.program.paragraphs.size)
    }

    // ─── 诊断 ───

    private var reportedOnScreen = false
    private var lastEmptyNote = Double.NEGATIVE_INFINITY
    private var lastOffscreenNote = Double.NEGATIVE_INFINITY
    private var lastErrorAt = 0L
    private var lastErrorText = ""

    /**
     * 屏外诊断：图元提交了、但矩阵把内容整体推出了画面。
     *
     * 和「空帧」（一个顶点都没交）是两种完全不同的故障，在屏幕上却一模一样——都只剩夜空。
     * 每 2 秒算一次当前段的可见性摘要：有字可见却没有一个字落在画面内，就把字的包围盒
     * 写进日志。这能直接区分「坐标算错」和「矩阵错位」，不需要再靠猜。
     */
    private fun noteOffscreen(
        scene: HanabiScene?,
        frame: HanabiTransitions.Frame?,
        time: Double,
        activeIndex: Int,
    ) {
        if (scene == null || frame == null) return
        if (time < lastOffscreenNote + 2.0) return
        lastOffscreenNote = time
        val probes = try {
            scene.probe(time, frame)
        } catch (t: Throwable) {
            return
        }
        val visible = probes.sumOf { it.visibleGlyphs }
        val onScreen = probes.sumOf { it.onScreenGlyphs }
        val burning = probes.sumOf { it.burstsTotal }
        val bursts = probes.sumOf { it.burstsOnScreen }
        if (onScreen > 0 || bursts > 0) return
        if (visible <= 0 && burning <= 0) return
        val bounds = probes.firstNotNullOfOrNull { it.screenBounds }
        val box = bounds?.joinToString("×") { "%.0f".format(it) } ?: "-"
        RunLog.w(
            "Hanabi",
            "屏外帧：t=${"%.2f".format(time)} 段=$activeIndex 可见字=$visible 屏内=0 烟花=$bursts/$burning 字包围盒=$box",
        )
    }

    private fun restoreFrameTarget() {
        val target = frameTarget
        if (target != null) {
            target.bind()
        } else {
            GLES20.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, width, height)
        }
    }

    /**
     * 帧级异常兜底。
     *
     * GL 线程抛异常 = 渲染循环停止 = 画面永久冻住，这是比「少画一帧」严重得多的故障。
     * 限流上报（同一异常 5 秒一次），让用户导出运行日志就能看到真因，而不是只看到一片夜空。
     */
    private fun reportFrameError(t: Throwable) {
        val text = "${t.javaClass.simpleName}: ${t.message}"
        val now = android.os.SystemClock.elapsedRealtime()
        if (text == lastErrorText && now - lastErrorAt < 5_000L) return
        lastErrorText = text
        lastErrorAt = now
        android.util.Log.e("HanabiView", "绘制帧失败（已跳过这一帧）", t)
        RunLog.e("Hanabi", "绘制帧失败（已跳过这一帧）", t)
    }

    /**
     * 一帧的可见性结论。
     *
     * 只记录状态**变化**，不刷屏：第一次真的提交了图元时报一条「已上屏」，
     * 之后若出现「有时间、有段落、却一个图元都没提交」的空帧，每 2 秒报一条。
     * 两者能把「程序没来」「场景没建」「建了但没画」三种情况彻底分开。
     */
    private fun noteFrame(submitted: Int, time: Double, activeIndex: Int, paragraphs: Int) {
        if (submitted > 0) {
            if (!reportedOnScreen) {
                reportedOnScreen = true
                RunLog.i("Hanabi", "场景已上屏：${width}×${height}，首帧提交 $submitted 顶点")
            }
            return
        }
        if (reportedOnScreen) return
        if (time < lastEmptyNote + 2.0) return
        lastEmptyNote = time
        RunLog.w(
            "Hanabi",
            "空帧：t=${"%.2f".format(time)} 段=$activeIndex/$paragraphs 场景=${scenes.size} 布局=${width}×${height}",
        )
    }

    /** 场景画法：不需要模糊时直接画；需要时先离屏，模糊，再贴回屏幕。 */
    private fun drawScene(
        scene: HanabiScene,
        time: Double,
        frame: HanabiTransitions.Frame,
        batch: HanabiBatch,
        atlas: GlTextAtlas,
        textures: IntArray,
    ) {
        val camera = scene.timeline.camera(time)
        if (frame.blur <= BLUR_EPSILON) {
            batch.begin(width, height)
            scene.draw(time, batch, textures, atlas.texture, frame, camera)
            batch.end()
            return
        }
        val b = blur ?: return
        b.ensureSize(width, height)
        b.beginScene()
        batch.begin(width, height)
        scene.draw(time, batch, textures, atlas.texture, frame, camera)
        batch.end()
        val out = b.blur(frame.blur)
        b.end()
        // 模糊把 FBO 切到了自己的离屏目标；画完必须回到这一帧的目标（辉光离屏或屏幕），
        // 否则这一段会被单独贴到屏幕上、而同一帧的其它元素还留在离屏目标里。
        restoreFrameTarget()
        if (out == 0) return
        batch.begin(width, height)
        batch.blend(false)
        screenXs[0] = 0.0
        screenXs[1] = width.toDouble()
        screenXs[2] = width.toDouble()
        screenXs[3] = 0.0
        screenYs[0] = 0.0
        screenYs[1] = 0.0
        screenYs[2] = height.toDouble()
        screenYs[3] = height.toDouble()
        // 离屏纹理的 v 轴朝上，跟屏幕坐标相反，这里把上下翻回来。
        batch.quadPoints(out, screenXs, screenYs, 0f, 1f, 1f, 0f, 1f, 1f, 1f, 1f)
        batch.end()
    }

    private fun buildScene(p: HanabiPrepared, index: Int, textures: IntArray): HanabiScene? =
        try {
            HanabiScene.build(
                program = p.program,
                index = index,
                width = width.toDouble(),
                height = height.toDouble(),
                theme = p.theme,
                tuning = p.tuning,
                textures = textures,
                fontScale = p.fontScale,
                opening = p.title.takeIf { it.isNotBlank() }?.let {
                    HanabiCollage.Opening(it, p.artist.takeIf { a -> a.isNotBlank() })
                },
                beatsMs = p.beatsMs,
                downbeatsMs = p.downbeatsMs,
                beatBurstsStrength = p.beatBurstsStrength,
                typeface = p.typeface,
                density = density,
                icons = p.icons,
            )
        } catch (t: Throwable) {
            // 一段排不出来不该让整个播放页黑掉：记一条日志，这一段留白，下一帧还会再试。
            android.util.Log.e("HanabiView", "段落 ${index} 构建失败", t)
            null
        }

    private fun buildCredits(
        p: HanabiPrepared,
        g: HanabiGlyphs,
        atlas: GlTextAtlas,
        textures: IntArray,
    ): HanabiCredits? = try {
        val palette = creditsPalette
            ?: HanabiColor.resolvePalette(PaletteRole.KAWAII, p.theme, p.tuning.colorMode).also { creditsPalette = it }
        HanabiCredits(
            width = width.toDouble(),
            height = height.toDouble(),
            palette = palette,
            tuning = p.tuning,
            textures = textures,
            glyphs = g,
            atlas = atlas.texture,
            fontScale = p.fontScale,
            title = p.title,
            artist = p.artist,
            album = p.album,
            collageTypeface = p.typeface,
            resolution = min(2.0, max(1.0, density.toDouble())),
            detailWeight = p.detailWeight,
            icons = p.icons,
        ).takeIf { it.hasContent }
    } catch (t: Throwable) {
        android.util.Log.e("HanabiView", "片尾卡构建失败", t)
        null
    }

    /** 字形图集绑定到当前字体；换字体等于换一整套 UV，场景缓存必须重建。 */
    private fun ensureGlyphs(p: HanabiPrepared, atlas: GlTextAtlas): HanabiGlyphs {
        val existing = glyphs
        if (existing != null && glyphTypeface === p.typeface && glyphOverlayTypeface === p.overlayTypeface) return existing
        val fresh = HanabiGlyphs(atlas, p.typeface, density, overlayTypeface = p.overlayTypeface)
        glyphs = fresh
        glyphTypeface = p.typeface
        glyphOverlayTypeface = p.overlayTypeface
        releaseScenes()
        credits?.release()
        credits = null
        return fresh
    }

    private fun ensureTextures(p: HanabiPrepared): IntArray {
        textures?.let { return it }
        // 上游 resolveHanabiBaseResolution(dpr) = min(2, max(1, dpr))。
        val base = min(2.0, max(1.0, density.toDouble()))
        return HanabiTextures.create(base).also { textures = it }
    }

    /** GL 线程：丢掉所有缓存的段落场景，并把每行的字形纹理还给 GL。 */
    private fun releaseScenes() {
        for (scene in scenes.values) scene.release()
        scenes.clear()
    }

    /**
     * 视图被移除时调用（主线程）。
     *
     * 这里只丢引用，不碰 GL：GL 对象只能在没有当前上下文的线程上安全释放，
     * 真正的显存随 EGL 上下文销毁一起回收。下一次 [onSurfaceCreated] 会在 GL 线程上重建。
     */
    fun destroy() {
        // 主线程只置 volatile 标记：清空字段/清空 scenes 会和仍在收尾一帧的 GL 线程构成数据竞争；
        // 视图移除后渲染器与 CPU 引用交给 GC，显存随 EGL 上下文销毁一起回收。
        released = true
    }

    private companion object {
        /** 模糊低于这个强度就直画：一次离屏 + 四遍全屏采样不便宜。 */
        const val BLUR_EPSILON = 0.3
        const val NIGHT_BACKGROUND = 0xFF0B0D24.toInt()

        /** 全屏辉光的亮部阈值与软膝（上游 `hanabiScreenBloom` 同一组数）。 */
        const val SCREEN_BLOOM_THRESHOLD = 0.5
        const val SCREEN_BLOOM_KNEE = 0.3
        /** 上游全屏层辉光的冷白色偏（烟花层用暖白，见 HanabiScene.GLOW_TINT）。 */
        val SCREEN_BLOOM_TINT = floatArrayOf(1f, 0.95f, 0.98f)

        /** 程序还没准备好时的默认主题：深靛夜空 + 暖桃强调，跟上游 `hanabiSky` 默认一致。 */
        val DEFAULT_THEME = HanabiColor.ThemeColors(
            primary = 0xFFB7A7FF.toInt(),
            accent = 0xFFFF9E7A.toInt(),
            secondary = 0xFF7FD6FF.toInt(),
            background = NIGHT_BACKGROUND,
        )

        fun tuningSky(tuning: HanabiTuning?): Double {
            // 上游 `textOnly ? 0 : tuning.sky`：只显示文字时连夜空都不要。
            if (tuning?.textOnly == true) return 0.0
            return (tuning?.sky ?: 0.85).coerceIn(0.0, 1.0)
        }

        fun red(color: Int) = ((color shr 16) and 255) / 255f

        fun green(color: Int) = ((color shr 8) and 255) / 255f

        fun blue(color: Int) = (color and 255) / 255f
    }
}

/** 夜空底配色（上游 `hanabiSky.ts:resolveHanabiSkyStops`）：四段 HSL，色相往主题强调色偏 30%。 */
private fun resolveSky(theme: HanabiColor.ThemeColors, stops: DoubleArray, colors: IntArray) {
    val accent = hslOf(theme.accent)
    val saturation = accent[1]
    fun lean(base: Double): Double = if (saturation < 0.2) base else leanHue(base, accent[0], 0.3)
    stops[0] = 0.0
    stops[1] = 0.45
    stops[2] = 0.82
    stops[3] = 1.0
    colors[0] = hslColor(lean(0.66), 0.62, 0.06)
    colors[1] = hslColor(lean(0.7), 0.5, 0.11)
    colors[2] = hslColor(lean(0.8), 0.48, 0.19)
    colors[3] = hslColor(lean(0.9), 0.55, 0.27)
}

/** 色相沿最短方向往 target 转 amount。 */
private fun leanHue(from: Double, to: Double, amount: Double): Double {
    var delta = to - from
    if (delta > 0.5) delta -= 1
    if (delta < -0.5) delta += 1
    return from + delta * amount
}

private fun hslOf(color: Int): DoubleArray {
    val r = ((color shr 16) and 255) / 255.0
    val g = ((color shr 8) and 255) / 255.0
    val b = (color and 255) / 255.0
    val max = max(r, max(g, b))
    val min = min(r, min(g, b))
    val l = (max + min) / 2
    if (max == min) return doubleArrayOf(0.0, 0.0, l)
    val d = max - min
    val s = if (l > 0.5) d / (2 - max - min) else d / (max + min)
    val h = when (max) {
        r -> (g - b) / d + (if (g < b) 6 else 0)
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    }
    return doubleArrayOf(h / 6, s, l)
}

private fun hslColor(h: Double, s: Double, l: Double): Int {
    val hue = ((h % 1) + 1) % 1
    val sat = s.coerceIn(0.0, 1.0)
    val light = l.coerceIn(0.0, 1.0)
    fun channel(n: Double): Int {
        val k = (n + hue * 12) % 12
        val a = sat * min(light, 1 - light)
        val v = light - a * max(-1.0, min(min(k - 3, 9 - k), 1.0))
        return (v.coerceIn(0.0, 1.0) * 255).roundToInt()
    }
    return (0xFF shl 24) or (channel(0.0) shl 16) or (channel(8.0) shl 8) or channel(4.0)
}
