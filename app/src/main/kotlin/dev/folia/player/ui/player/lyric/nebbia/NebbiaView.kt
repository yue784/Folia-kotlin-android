package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Bitmap
import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import dev.folia.domain.playback.AudioClock
import dev.folia.gl.GlCapabilities
import dev.folia.gl.GlTextureView
import kotlin.math.max
import kotlin.math.min

/**
 * 雾笺的 GL 视图：一个 GLES 3.0 表面、自己的渲染循环。
 * 与上游 `createNebbiaRuntime.ts` 的分工一致——Compose 只推歌、主题、播放进度与预烘焙好的场景，
 * 每帧的时间只在渲染器里读，不进 Compose 状态。
 */
class NebbiaView(context: Context) : GlTextureView(context) {

    @Volatile
    var positionMs: Long = 0L

    @Volatile
    var playing: Boolean = false

    /** 统一音频时钟：有值时逐帧直接读连续播放位置；为 null 时退回快照锚定外推。 */
    @Volatile
    var audioClock: AudioClock? = null

    /** 主题配色；场景与排版已经由 [NebbiaSceneCache] 预烘焙好，这里只剩颜色。 */
    @Volatile
    var palette: NebbiaPalette? = null

    /** 后台预烘焙好的排版；没有时渲染器只画车窗，不阻塞首帧。 */
    @Volatile
    var prepared: NebbiaPrepared? = null

    /** 雾笺调参（上游 `nebbiaRenderTuning` 归一化后的值）；只在构建场景与逐帧绘制时读取。 */
    @Volatile
    var params: NebbiaSceneParams = NebbiaSceneParams()

    /** 浅色主题：细雨都市画白天的阴天街景、风雪街道画白天雪景；水族箱和共用背景不换。 */
    @Volatile
    var daylight: Boolean = false

    /**
     * 表面实际的 dp 尺寸，由 GL 线程在 `onSurfaceChanged` 时回推。
     *
     * 排版必须按这个尺寸算：Compose 的约束和 SurfaceView 的实际像素可能不一致，
     * 用两套尺寸互相匹配，一旦差一点就会把整首排版丢掉。
     */
    @Volatile
    var onSurfaceSize: ((Double, Double) -> Unit)? = null

    private val glRenderer = NebbiaRenderer(context.applicationContext, this)

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(positionMs: Long, playing: Boolean, palette: NebbiaPalette) {
        this.positionMs = positionMs
        this.playing = playing
        this.palette = palette
        setAnimating(playing)
        invalidateFrame()
    }

    fun submit(p: NebbiaPrepared?) {
        prepared = p
        invalidateFrame()
    }
}

private class NebbiaRenderer(
    private val context: Context,
    private val view: NebbiaView,
) : GlTextureView.Renderer {

    @Volatile
    private var gl: NebbiaGl? = null
    private var glConfig: Triple<Boolean, String, String>? = null
    /** 上一次 GL 初始化失败时的配置与时间：失败后按 [GL_RETRY_SECONDS] 节流重试，避免每帧反复编译着色器。 */
    private var glFailConfig: Triple<Boolean, String, String>? = null
    private var glFailAt = 0.0
    private var mask: NebbiaMask? = null
    private val motion = NebbiaGlassMotion()
    private val spot = NebbiaSpot()
    private val aquarium = NebbiaAquarium()
    private val condensation = NebbiaCondensation()
    private val fireflies = NebbiaFireflies()
    private val snow = NebbiaSnow()
    private var flakeAtlas: Pair<Bitmap, Int>? = null

    /** 场景没就绪时用它顶着：不产生任何雨点，只是让遮罩照常清空。 */
    private val emptyHits = NebbiaHits(0)

    private var widthDp = 1.0
    private var heightDp = 1.0
    private var density = 1f

    private var sceneTime = 0.0
    private var lastNow = 0.0
    /** 逐帧外推的播放时钟：写字、雨点、聚光灯都读它，不能用阶梯式的 snapshot.positionMs。 */
    private val playClock = NebbiaPlaybackClock()
    private val fieldInst = ArrayList<Float>(4096)
    private val params: NebbiaSceneParams get() = view.params

    private fun ensureGl() {
        val p = params
        val config = Triple(p.behind == "backdrop", p.behind, p.glass)
        if (gl != null && glConfig == config) return
        val now = System.nanoTime() / 1_000_000_000.0
        if (gl == null && glFailConfig == config && now - glFailAt < GL_RETRY_SECONDS) return
        runCatching { gl?.release() }
        gl = null
        glConfig = null
        val renderer = NebbiaGl(context, config.first, config.second, config.third)
        try {
            renderer.create(GlCapabilities.detect())
            renderer.resize(widthPx, heightPx, density)
            if (p.glass == "snow" || p.behind == "snowNight") {
                val atlas = flakeAtlas ?: snow.atlas().also { flakeAtlas = it }
                renderer.setFlakeAtlas(atlas.first, atlas.second)
            }
        } catch (t: Throwable) {
            // 编译/链接失败或图集失败只记日志并节流重试，不让异常每一帧重新编译着色器。
            android.util.Log.e("NebbiaRenderer", "Nebbia GL 初始化失败：$config", t)
            dev.folia.player.integration.RunLog.e("Nebbia", "GL 初始化失败：$config", t)
            runCatching { renderer.release() }
            glFailConfig = config
            glFailAt = now
            return
        }
        gl = renderer
        glConfig = config
        glFailConfig = null
        // 注意：mask 不随 GL 重建销毁——它只是 CPU 侧线段/白气遮罩，与 GL 上下文无关；
        // 之前在这里置空会让 onDrawFrame 里 `mask ?: return` 永久停画（切玻璃/窗外配置后只剩背景）。
    }

    private var widthPx = 1
    private var heightPx = 1

    override fun onSurfaceCreated() {
        ensureGl()
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        // 用视图自己的 resources（Activity 的），不要用 applicationContext：
        // 系统「显示大小」或分屏时两者的 density 会不一致，dp ↔ px 就换错比例。
        density = view.context.resources.displayMetrics.density
        widthPx = width
        heightPx = height
        widthDp = width / density.toDouble()
        heightDp = height / density.toDouble()
        // GL 侧按需重建（配置切过时 gl 还是旧尺寸）；重建失败已在 ensureGl 里记日志，不影响下面的 CPU 状态
        runCatching { gl?.resize(width, height, density) }
            .onFailure { android.util.Log.e("NebbiaRenderer", "GL resize 失败", it) }
        val m = mask ?: NebbiaMask(0.5 * density).also { mask = it }
        m.resize(widthDp, heightDp)
        runCatching { motion.buildField(widthDp, heightDp) }
            .onFailure { android.util.Log.e("NebbiaRenderer", "雨滴场初始化失败", it) }
        // 各子场景的初始化互不依赖：任何一个失败都不该把遮罩/尺寸回调一起带崩成「只有背景」
        runCatching { condensation.build(widthDp, heightDp) }
            .onFailure { android.util.Log.e("NebbiaRenderer", "凝露初始化失败", it) }
        runCatching { fireflies.resize(widthDp, heightDp) }
            .onFailure { android.util.Log.e("NebbiaRenderer", "萤虫初始化失败", it) }
        runCatching { snow.resize(widthDp, heightDp) }
            .onFailure { android.util.Log.e("NebbiaRenderer", "雪窗初始化失败", it) }
        val pal = view.palette ?: DEFAULT_PALETTE
        runCatching { aquarium.setPalette(pal.la, pal.lb, pal.lc) }
        // 排版按表面尺寸算：这是唯一能保证「算出来的坐标就是画出来的坐标」的来源。
        view.onSurfaceSize?.invoke(widthDp, heightDp)
    }

    override fun onDrawFrame() {
        ensureGl()
        val renderer = gl ?: return
        val m = mask ?: NebbiaMask(0.5 * density).also {
            it.resize(widthDp, heightDp)
            mask = it
        }
        val palette = view.palette ?: DEFAULT_PALETTE
        if (widthDp <= 1 || heightDp <= 1) return

        // 预烘焙的场景只在与当前表面同尺寸时可用；尺寸变了就先只画窗，等新的算完。
        val scene = view.prepared?.takeIf { it.fits(widthDp, heightDp) }
        val laid: List<NebbiaLaidLine> = scene?.laid ?: emptyList()
        val hits = scene?.hits ?: emptyHits

        val now = System.nanoTime() / 1_000_000_000.0
        val playing = view.playing
        val dt = if (!playing) 0.0 else min(0.5, max(0.0, now - lastNow))
        lastNow = now
        if (playing) sceneTime = (sceneTime + dt) % 3600

        // 有统一音频时钟就直接读连续时间（引擎平滑外推）；没有时退回快照锚定 + 逐帧外推，
        // 不能直接读几百毫秒一跳的 snapshot.positionMs，否则 1s 的字两三跳就写满了。
        val audioClock = view.audioClock
        val t = if (audioClock != null) {
            audioClock.positionMs() / 1000.0
        } else {
            playClock.anchor(view.positionMs / 1000.0)
            if (playing) playClock.advance(dt)
            playClock.seconds
        }

        val isAqua = params.behind == "aquarium"
        val isDew = params.glass == "dew"
        val glassSnow = params.glass == "snow"
        val snowScene = params.behind == "snowNight"
        val hasSnow = glassSnow || snowScene
        m.collectInk = isDew || glassSnow
        m.collectIce = glassSnow
        val daylight = view.daylight && !isAqua && params.behind != "backdrop"
        motion.bump = params.bump
        motion.beginFrame(now, !playing)
        hits.advance(
            t, 0.0, params.rainHit,
            NebbiaHits.lifeOf(params.refog, NebbiaScene.FIXED_BEAD_HOLD),
            widthDp, heightDp,
        )
        m.draw(laid, t, now, params, motion, hits, params.rainBig)
        spot.update(laid, t, dt)
        motion.fieldInstances(fieldInst)

        val aquaUniforms = if (isAqua) {
            aquarium.step(dt, sceneTime, widthDp / heightDp, params, palette)
        } else null
        if (hasSnow) {
            snow.step(
                if (playing) dt else 0.0, params, m.sweeps, m.wet,
                if (isAqua) 0.0 else params.busSpeed,
                outside = !isAqua, glass = glassSnow, strength = 1.0,
                bottom = snowScene, jolt = motion.jolt(),
            )
            if (glassSnow) snow.drawFog(m.ctx, params)
        }
        if (isDew) condensation.touchInk(m.sweeps, m.wet, params.dewSize)

        val shake = motion.shake()
        val aspect = widthDp / heightDp
        val srcY = if (isAqua) -0.04 else 0.595
        val spotOn = "spot" in params.scenery
        // 上游 `nebbiaFrameUniforms.ts`：buildings(1) lights(2) cars(4) road(8) rain(16) slant(32)。
        // 雪夜街道或融雪玻璃时街景不下雨（窗外下的是雪的精灵）。
        var sceneryBits = 0
        if ("buildings" in params.scenery) sceneryBits = sceneryBits or 1
        if ("lights" in params.scenery) sceneryBits = sceneryBits or 2
        if ("cars" in params.scenery) sceneryBits = sceneryBits or 4
        if ("road" in params.scenery) sceneryBits = sceneryBits or 8
        if (params.behind != "snowNight" && params.glass != "snow" && !isAqua) {
            sceneryBits = sceneryBits or when (params.rain) {
                "slant" -> 16 or 32
                "straight" -> 16
                else -> 0
            }
        }
        val mistTint = if (daylight) floatArrayOf(0.86f, 0.89f, 0.92f) else floatArrayOf(0.07f, 0.08f, 0.1f)
        val snowLight = params.snowGroundLight.coerceIn(0.0, 1.0).let {
            if (daylight) 0.67 + 0.33 * it else 0.33 * it
        }
        val uniforms = NebbiaFrameUniforms(
            time = sceneTime,
            bus = params.busSpeed,
            neon = params.neon,
            sceneShiftX = -shake[0] / widthDp,
            sceneShiftY = -shake[1] / heightDp,
            spotSrcX = params.spotX * aspect,
            spotSrcY = srcY,
            spotSrc2X = (1 - params.spotX) * aspect,
            spotSrc2Y = srcY,
            spotTgtX = spot.x / widthDp * aspect,
            spotTgtY = spot.y / heightDp,
            spotR = max(0.02, spot.r / heightDp * 0.75) * aquarium.spotScale(),
            spotI = if (spotOn) spot.i * params.spot else 0.0,
            scenery = sceneryBits,
            mist = params.mist,
            edge = FIXED_EDGE,
            refract = FIXED_REFRACT,
            glint = FIXED_GLINT,
            glassShiftX = -shake[0] * 0.35 / widthDp,
            glassShiftY = -shake[1] * 0.35 / heightDp,
            snowNight = if (params.behind == "snowNight") 1.0 else 0.0,
            day = if (daylight) 1.0 else 0.0,
            snowLight = snowLight,
            dewGlint = params.dewGlint,
            directWrite = params.directWrite,
            mistTint = mistTint,
            aqua = aquaUniforms,
        )

        val dewField = if (!params.directWrite && isDew) {
            condensation.instances(if (playing) dt else 0.0, params.dew, params.dewSize)
        } else null
        val snowField = if (!params.directWrite && glassSnow) snow.instances(fieldInst) else null
        renderer.render(
            mask = m.ctx,
            breath = m.breath,
            drops = motion.drops,
            field = snowField ?: fieldInst,
            uniforms = uniforms,
            palette = palette,
            maskScale = 0.5 * density,
            breathActive = m.breath.active,
            fieldChanged = when {
                isDew -> condensation.changed
                glassSnow -> snow.changed
                else -> true
            },
            fieldArray = dewField?.first,
            fieldCount = dewField?.second ?: 0,
        )
        if (hasSnow) {
            val (data, count) = snow.flakeInstances(m.ice)
            renderer.drawFlakes(
                data, count,
                (-uniforms.glassShiftX * widthDp).toFloat(),
                (-uniforms.glassShiftY * heightDp).toFloat(),
            )
        }
        if (isDew) {
            val (data, count) = fireflies.step(if (playing) dt else 0.0)
            renderer.drawFireflies(data, count)
        }
    }

    /** GL 线程退出前在上下文仍 current 时释放程序/纹理；不能在主线程调 GL。 */
    override fun onReleased() {
        gl?.release()
        gl = null
        glConfig = null
    }

    private companion object {
        /** 表面刚建好、Compose 还没推配色时先用它，避免首帧因为没颜色而什么都不画。 */
        val DEFAULT_PALETTE = NebbiaPalette(
            sky0 = floatArrayOf(0.02f, 0.03f, 0.05f),
            sky1 = floatArrayOf(0.05f, 0.06f, 0.11f),
            la = floatArrayOf(0.80f, 0.62f, 0.42f),
            lb = floatArrayOf(0.42f, 0.60f, 0.80f),
            lc = floatArrayOf(0.70f, 0.42f, 0.78f),
        )
        const val FIXED_EDGE = 0.6
        const val FIXED_REFRACT = 1.0
        const val FIXED_GLINT = 1.0
        /** GL 初始化失败后的重试间隔（秒）。 */
        const val GL_RETRY_SECONDS = 2.0
    }
}
