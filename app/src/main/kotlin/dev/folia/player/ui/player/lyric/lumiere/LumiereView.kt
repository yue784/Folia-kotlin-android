package dev.folia.player.ui.player.lyric.lumiere

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import dev.folia.domain.lyrics.lumiere.LumiereParagraph
import dev.folia.domain.lyrics.lumiere.LumiereProgram
import dev.folia.domain.lyrics.lumiere.LumiereSceneTuning
import dev.folia.domain.lyrics.lumiere.LumiereSection
import dev.folia.domain.lyrics.lumiere.LumierePalette
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.gl.GlBloom
import dev.folia.gl.GlFlexBatch
import dev.folia.gl.GlFullscreenPass
import dev.folia.gl.GlRenderTarget
import dev.folia.gl.GlTextAtlas
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * 绘光的 GL 视图：一个 GLES 3.0 表面、自己的渲染循环。
 *
 * 与上游 `createLumierePixiRuntime.ts` 的分工一致——Compose 只推歌、主题、播放进度与预编译好的程序，
 * 每帧的时间只在渲染器里读，不进 Compose 状态。
 */
class LumiereView(context: Context) : GLSurfaceView(context) {

    @Volatile
    var positionMs: Long = 0L

    @Volatile
    var playing: Boolean = false

    /** 实时音频：低频驱动光柱变亮，中高频与整体响度只做轻微调制。 */
    @Volatile
    var bass: Float = 0f

    @Volatile
    var treble: Float = 0f

    @Volatile
    var rms: Float = 0f

    /** 预编译好的整曲程序与主题配色；没有时只清屏。 */
    @Volatile
    var prepared: LumierePrepared? = null

    /** 表面实际的像素尺寸，由 GL 线程在 `onSurfaceChanged` 时回推。 */
    @Volatile
    var onSurfaceSize: ((Int, Int) -> Unit)? = null

    private val renderer = LumiereRenderer(context.applicationContext, this)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(
        positionMs: Long,
        playing: Boolean,
        prepared: LumierePrepared?,
        bass: Float = 0f,
        treble: Float = 0f,
        rms: Float = 0f,
    ) {
        this.positionMs = positionMs
        this.playing = playing
        this.prepared = prepared
        this.bass = bass
        this.treble = treble
        this.rms = rms
    }

    /**
     * 只推实时音频（每帧都在变）。
     *
     * 单独一个入口是为了让 Compose 侧能用 `snapshotFlow` 在组合之外读频谱状态——
     * 塞进 `update` 的参数里会逼着整棵歌词层每帧重组。
     */
    fun setAudio(bass: Float, treble: Float, rms: Float) {
        this.bass = bass
        this.treble = treble
        this.rms = rms
    }

    override fun onDetachedFromWindow() {
        renderer.destroy()
        super.onDetachedFromWindow()
    }
}

/**
 * 预编译好的绘光数据：整曲的分段 / 镜头 / 光位、主题配色与调参、暗场底。
 *
 * 全部与画布尺寸无关——排版、字号与窗口槽位都在 GL 线程按表面真实像素建，
 * 于是转屏时只需要重排一个场景，不必回头重编程序，也不会有「尺寸对不上就先黑一屏」。
 */
class LumierePrepared(
    val program: LumiereProgram,
    val palette: LumierePalette,
    val tuning: LumiereSceneTuning,
    val darkField: Rgb,
    val darkFieldAlpha: Double,
    val seed: String,
    val animationIntensity: String?,
    val sections: List<LumiereSection>?,
)

private class LumiereRenderer(
    private val context: Context,
    private val view: LumiereView,
) : GLSurfaceView.Renderer {

    private var sprites: LumiereSprites? = null
    private var atlas: GlTextAtlas? = null
    private var raster: LumiereGlyphRaster? = null
    private var measurer: LumierePaintMeasurer? = null
    private var batch: GlFlexBatch? = null
    private var field: LumiereLightField? = null

    private var gTarget: GlRenderTarget? = null
    private var tTarget: GlRenderTarget? = null
    private var gComposite: GlRenderTarget? = null
    private var tComposite: GlRenderTarget? = null

    // 下面这些都会在构造时编译着色器 / 建纹理，**必须**在 GL 线程上有上下文之后才建。
    // 本类是在 `LumiereView` 的 init 里（主线程）构造的，那时 `glCreateShader` 全是 0，
    // 编译必然失败并抛 RuntimeException——表现就是选中样式当场闪退。
    private var graphicsBloom: GlBloom? = null
    private var textBloom: GlBloom? = null
    private var compositePass: GlFullscreenPass? = null

    private var scene: LumiereSceneGl? = null
    private var sceneIndex = -1
    private var sceneKey: Any? = null

    private var widthPx = 1
    private var heightPx = 1
    private var density = 1f

    /** GL 线程上出过一次不可恢复的错误：之后只清屏，不再每帧重试（否则会持续刷异常日志）。 */
    private var broken = false

    private val playClock = LyricPlaybackClock()
    private var lastNow = 0.0
    private var sceneTime = 0.0

    override fun onSurfaceCreated(glUnused: GL10?, config: EGLConfig?) {
        try {
            setup()
        } catch (t: Throwable) {
            // 初始化失败（驱动不支持、上下文丢失等）不该闪退，清屏保底。
            Log.e(TAG, "绘光初始化失败，本段改为清屏", t)
            broken = true
        }
    }

    private fun setup() {
        broken = false
        val s = LumiereSprites().also { it.create(view.context.resources.displayMetrics.density) }
        sprites = s
        atlas = GlTextAtlas(3072).also { it.create() }
        val typeface = lumiereTypeface(500)
        measurer = LumierePaintMeasurer(typeface, LETTER_SPACING)
        raster = LumiereGlyphRaster(atlas!!, typeface, LETTER_SPACING)
        batch = GlFlexBatch(8192)
        graphicsBloom = GlBloom(6, 0.9)
        textBloom = GlBloom(5, 0.95)
        compositePass = GlFullscreenPass(PASSTHROUGH)
        field = LumiereLightField(widthPx, heightPx)
        gTarget = null
        tTarget = null
        gComposite = null
        tComposite = null
        scene = null
        sceneIndex = -1
        sceneKey = null
        lastNow = 0.0
    }

    override fun onSurfaceChanged(glUnused: GL10?, width: Int, height: Int) {
        try {
            resize(width, height)
        } catch (t: Throwable) {
            Log.e(TAG, "绘光重建渲染目标失败", t)
            broken = true
        }
    }

    private fun resize(width: Int, height: Int) {
        density = view.context.resources.displayMetrics.density
        widthPx = max(1, width)
        heightPx = max(1, height)
        releaseTargets()
        gTarget = GlRenderTarget(widthPx, heightPx, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        tTarget = GlRenderTarget(widthPx, heightPx, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        gComposite = GlRenderTarget(widthPx, heightPx, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        tComposite = GlRenderTarget(widthPx, heightPx, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        graphicsBloom?.ensureSize(widthPx, heightPx)
        textBloom?.ensureSize(widthPx, heightPx)
        field?.resize(widthPx, heightPx)
        view.onSurfaceSize?.invoke(widthPx, heightPx)
        // 尺寸变了：场景要按新尺寸重建。
        scene = null
        sceneIndex = -1
        sceneKey = null
    }

    override fun onDrawFrame(glUnused: GL10?) {
        if (broken) {
            clearScreen()
            return
        }
        try {
            drawFrame()
        } catch (t: Throwable) {
            // 驱动兼容问题不该把整个播放页拖崩：记一次日志，之后只清屏。
            Log.e(TAG, "绘光渲染失败，本段改为清屏", t)
            broken = true
            clearScreen()
        }
    }

    private fun clearScreen() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, widthPx, heightPx)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    private fun drawFrame() {
        val prepared = view.prepared ?: return
        val g = gTarget ?: return
        val t = tTarget ?: return
        val gc = gComposite ?: return
        val tc = tComposite ?: return
        val sprite = sprites ?: return
        val text = atlas ?: return
        val glyphRaster = raster ?: return
        val measure = measurer ?: return
        val b = batch ?: return
        val lightField = field ?: return
        val gBloom = graphicsBloom ?: return
        val tBloom = textBloom ?: return
        val composite = compositePass ?: return

        // 预编译的数据与尺寸无关；尺寸变了由 onSurfaceChanged 拆掉场景按新像素重建。
        val now = System.nanoTime() / 1_000_000_000.0
        val playing = view.playing
        val dt = if (!playing) 0.0 else min(0.1, max(0.0, now - lastNow))
        lastNow = now
        if (playing) sceneTime = (sceneTime + dt) % 3600
        playClock.anchor(view.positionMs / 1000.0)
        if (playing) playClock.advance(dt)
        val time = playClock.seconds

        val index = prepared.program.paragraphIndexAt(time)
        if (scene == null || sceneIndex != index || sceneKey !== prepared) {
            scene?.let { old -> runCatching { old.release() } }
            scene = buildScene(prepared, index, glyphRaster, text, measure, sprite)
            sceneIndex = index
            sceneKey = prepared
        }
        val current = scene ?: return
        current.update(
            time = time,
            bass = view.bass.toDouble(),
            treble = view.treble.toDouble(),
            power = view.rms.toDouble(),
        )

        // ── 图形组 ──
        g.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        current.drawField(lightField)
        b.begin(widthPx, heightPx)
        current.drawGraphics(b, treble = view.treble.toDouble())
        b.end()

        val gGlow = gBloom.render(g.textureId, 0.42, 0.3)
        gc.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        gBloom.composite(
            sourceTexture = g.textureId,
            glowTexture = gGlow,
            strength = 1.5 * prepared.tuning.bloom,
            frameBuffer = gc.framebufferId,
            viewportWidth = widthPx,
            viewportHeight = heightPx,
        )

        // ── 文字组 ──
        t.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        b.begin(widthPx, heightPx)
        current.drawText(b)
        b.end()

        val tGlow = tBloom.render(t.textureId, 0.12, 0.2)
        tc.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        tBloom.composite(
            sourceTexture = t.textureId,
            glowTexture = tGlow,
            strength = 1.15 * prepared.tuning.textBloom,
            frameBuffer = tc.framebufferId,
            viewportWidth = widthPx,
            viewportHeight = heightPx,
        )

        // ── 屏幕：暗场底 → 图形组 → 文字组 → 前景 ──
        GlRenderTarget.unbind()
        GLES20.glViewport(0, 0, widthPx, heightPx)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        if (prepared.darkFieldAlpha > 0.001) {
            b.begin(widthPx, heightPx)
            b.blend(false)
            b.quad(
                textureId = b.whiteTexture,
                cx = widthPx / 2.0,
                cy = heightPx / 2.0,
                halfW = widthPx / 2.0,
                halfH = heightPx / 2.0,
                r = prepared.darkField.r.toFloat(),
                g = prepared.darkField.g.toFloat(),
                b = prepared.darkField.b.toFloat(),
                a = prepared.darkFieldAlpha.toFloat(),
            )
            b.end()
        }

        composite.drawAlpha(gc.textureId)
        composite.drawAlpha(tc.textureId)

        b.begin(widthPx, heightPx)
        current.drawFront(b)
        b.end()
    }

    private fun buildScene(
        prepared: LumierePrepared,
        index: Int,
        glyphRaster: LumiereGlyphRaster,
        textAtlas: GlTextAtlas,
        measure: LumierePaintMeasurer,
        sprite: LumiereSprites,
    ): LumiereSceneGl? {
        val program = prepared.program
        val paragraph: LumiereParagraph = program.paragraphs.getOrNull(index) ?: return null
        val previous = program.paragraphs.getOrNull(index - 1)
        // 段落开头（或与上一段隔得够久）才播星空开场。
        val opening = previous == null || paragraph.startTime - previous.endTime >= 2.5
        return LumiereSceneGl(
            paragraph = paragraph,
            widthPx = widthPx,
            heightPx = heightPx,
            sprites = sprite,
            atlas = textAtlas,
            raster = glyphRaster,
            measurer = measure,
            seed = "${prepared.seed}:${paragraph.id}",
            tuning = prepared.tuning,
            palette = prepared.palette,
            opening = opening,
            sections = prepared.sections,
            animationIntensity = prepared.animationIntensity,
        )
    }

    fun destroy() {
        releaseTargets()
        graphicsBloom?.release()
        graphicsBloom = null
        textBloom?.release()
        textBloom = null
        compositePass?.release()
        compositePass = null
        batch?.release()
        batch = null
        field?.release()
        field = null
        sprites?.release()
        sprites = null
        atlas?.release()
        atlas = null
        raster = null
        measurer = null
        scene = null
    }

    private fun releaseTargets() {
        gTarget?.release()
        tTarget?.release()
        gComposite?.release()
        tComposite?.release()
        gTarget = null
        tTarget = null
        gComposite = null
        tComposite = null
    }

    private companion object {
        const val TAG = "LumiereView"
        const val LETTER_SPACING = 0.04

        const val PASSTHROUGH = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
out vec4 outColor;
void main() {
    outColor = texture(uTexture, vUv);
}
"""
    }
}
