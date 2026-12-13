package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import dev.folia.gl.GlCapabilities
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * 雾笺的 GL 视图：一个 GLES 3.0 表面、自己的渲染循环。
 * 与上游 `createNebbiaRuntime.ts` 的分工一致——Compose 只推歌、主题、播放进度与预烘焙好的场景，
 * 每帧的时间只在渲染器里读，不进 Compose 状态。
 */
class NebbiaView(context: Context) : GLSurfaceView(context) {

    @Volatile
    var positionMs: Long = 0L

    @Volatile
    var playing: Boolean = false

    /** 主题配色；场景与排版已经由 [NebbiaSceneCache] 预烘焙好，这里只剩颜色。 */
    @Volatile
    var palette: NebbiaPalette? = null

    /** 后台预烘焙好的排版；没有时渲染器只画车窗，不阻塞首帧。 */
    @Volatile
    var prepared: NebbiaPrepared? = null

    /**
     * 表面实际的 dp 尺寸，由 GL 线程在 `onSurfaceChanged` 时回推。
     *
     * 排版必须按这个尺寸算：Compose 的约束和 SurfaceView 的实际像素可能不一致，
     * 用两套尺寸互相匹配，一旦差一点就会把整首排版丢掉。
     */
    @Volatile
    var onSurfaceSize: ((Double, Double) -> Unit)? = null

    private val renderer = NebbiaRenderer(context.applicationContext, this)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(positionMs: Long, playing: Boolean, palette: NebbiaPalette) {
        this.positionMs = positionMs
        this.playing = playing
        this.palette = palette
    }

    fun submit(p: NebbiaPrepared?) {
        prepared = p
    }

    override fun onDetachedFromWindow() {
        renderer.destroy()
        super.onDetachedFromWindow()
    }
}

private class NebbiaRenderer(
    private val context: Context,
    private val view: NebbiaView,
) : GLSurfaceView.Renderer {

    private var gl: NebbiaGl? = null
    private var mask: NebbiaMask? = null
    private val motion = NebbiaGlassMotion()
    private val spot = NebbiaSpot()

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
    private val params = NebbiaSceneParams()

    override fun onSurfaceCreated(glUnused: GL10?, config: EGLConfig?) {
        val caps = GlCapabilities.detect()
        val renderer = NebbiaGl(context)
        renderer.create(caps)
        gl = renderer
        mask = null
    }

    override fun onSurfaceChanged(glUnused: GL10?, width: Int, height: Int) {
        // 用视图自己的 resources（Activity 的），不要用 applicationContext：
        // 系统「显示大小」或分屏时两者的 density 会不一致，dp ↔ px 就换错比例。
        density = view.context.resources.displayMetrics.density
        widthDp = width / density.toDouble()
        heightDp = height / density.toDouble()
        gl?.resize(width, height, density)
        val m = mask ?: NebbiaMask(0.5 * density).also { mask = it }
        m.resize(widthDp, heightDp)
        motion.buildField(widthDp, heightDp)
        // 排版按表面尺寸算：这是唯一能保证「算出来的坐标就是画出来的坐标」的来源。
        view.onSurfaceSize?.invoke(widthDp, heightDp)
    }

    override fun onDrawFrame(glUnused: GL10?) {
        val renderer = gl ?: return
        val m = mask ?: return
        val palette = view.palette ?: DEFAULT_PALETTE
        if (widthDp <= 1 || heightDp <= 1) return

        // 预烘焙的场景只在与当前表面同尺寸时可用；尺寸变了就先只画窗，等新的算完。
        val scene = view.prepared?.takeIf { it.fits(widthDp, heightDp) }
        val laid: List<NebbiaLaidLine> = scene?.laid ?: emptyList()
        val hits = scene?.hits ?: emptyHits

        val now = System.nanoTime() / 1_000_000_000.0
        val playing = view.playing
        val dt = if (!playing) 0.0 else min(0.1, max(0.0, now - lastNow))
        lastNow = now
        if (playing) sceneTime = (sceneTime + dt) % 3600

        // 快照只是锚点，写字时间靠渲染线程逐帧外推，才能看到一笔一笔写出来的过程。
        // 直接读 snapshot.positionMs 是几百毫秒一跳的阶梯值，一个 1s 的字两三跳就写满了。
        playClock.anchor(view.positionMs / 1000.0)
        if (playing) playClock.advance(dt)
        val t = playClock.seconds

        motion.beginFrame(now, !playing)
        hits.advance(
            t, 0.0, params.rainHit,
            NebbiaHits.lifeOf(params.refog, NebbiaScene.FIXED_BEAD_HOLD),
            widthDp, heightDp,
        )
        m.draw(laid, t, now, params, motion, hits, params.rainBig)
        spot.update(laid, t, dt)
        motion.fieldInstances(fieldInst)

        val shake = motion.shake()
        val aspect = widthDp / heightDp
        val srcY = 0.595
        val spotOn = params.spot > 0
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
            spotR = max(0.02, spot.r / heightDp * 0.75),
            spotI = if (spotOn) spot.i * params.spot else 0.0,
            scenery = SCENERY_ALL,
            mist = params.mist,
            edge = FIXED_EDGE,
            refract = FIXED_REFRACT,
            glint = FIXED_GLINT,
            glassShiftX = -shake[0] * 0.35 / widthDp,
            glassShiftY = -shake[1] * 0.35 / heightDp,
        )
        renderer.render(
            mask = m.ctx,
            breath = m.breath,
            drops = motion.drops,
            field = fieldInst,
            uniforms = uniforms,
            palette = palette,
            maskScale = 0.5 * density,
            breathActive = m.breath.active,
        )
    }

    fun destroy() {
        gl = null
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
        /** buildings(1) lights(2) cars(4) road(8) rain(16) slant(32)。 */
        const val SCENERY_ALL = 63
    }
}
