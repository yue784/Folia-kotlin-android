package dev.folia.gl

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

/** 每帧音频特征。字段与 `RealtimeFrame` 对齐，场景按需取用。 */
data class GlAudioFeatures(
    val rms: Float = 0f,
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val beat: Float = 0f,
    val beatPhase: Float = 0f,
    val bpm: Float = 0f,
    val downbeat: Boolean = false,
)

/** 主题色快照（ARGB）。GL 场景不要直接读 Compose 主题，统一由宿主每帧带入。 */
data class GlPalette(
    val primary: Int,
    val accent: Int,
    val background: Int,
    val text: Int,
)

/** 场景宿主每帧交给渲染器的上下文。 */
data class GlFrameContext(
    val deltaSeconds: Float,
    val widthPx: Int,
    val heightPx: Int,
    val quality: GlRenderQuality,
)

/** 一帧歌词的完整输入。 */
data class GlLyricFrame(
    val positionMs: Long,
    val playing: Boolean,
    val context: GlFrameContext,
    val palette: GlPalette,
    val features: GlAudioFeatures,
)

/**
 * 一个 GL 歌词场景的生命周期。
 *
 * 实现方注意：
 *  - [onCreate] 在上下文（重新）创建后调用，所有 GL 资源必须在这里建；
 *  - 上下文真丢失时不会调用 [release]（旧对象已随上下文销毁，名字可能被新上下文复用），
 *    而是调用 [onContextLost]，只清理 CPU 侧资源；
 *  - [draw] 每帧在 GL 线程调用，默认帧缓冲已清空为透明。
 */
interface GlLyricScene {
    fun onCreate(capabilities: GlCapabilities) {}
    fun onSizeChanged(widthPx: Int, heightPx: Int) {}
    fun draw(frame: GlLyricFrame)
    fun onContextLost() {}
    fun release() {}
}

/**
 * GL 歌词场景宿主：一个 `GLSurfaceView`（GLES 3.0 上下文）承载所有 GL 样式。
 *
 * 与上游 `pixiRuntimeHost.ts` 的约定一致：
 *  - **一个表面，按 style 换 scene**，不按样式建多个 context；
 *  - 上下文重建时就地重建 scene，旧画面由 `GLSurfaceView` 自身的 surface 保留策略兜底；
 *  - 帧驱动跟随 vsync（`RENDERMODE_CONTINUOUSLY`），歌词时钟由 Compose 侧提供。
 *
 * 这个 View 只负责生命周期与帧循环，不含任何样式逻辑；Compose 侧用 `AndroidView` 包它。
 */
class GlSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    initialQuality: GlRenderQuality = GlRenderQuality.DEFAULT,
    msaaSamples: Int = 0,
) : GLSurfaceView(context, attrs) {

    /** 上下文事件，供上层做「保留旧画面直到新场景就绪」的交接。 */
    enum class ContextEvent { CREATED, RESTORED }

    @Volatile
    var sceneFactory: ((GlCapabilities) -> GlLyricScene?)? = null

    /** 返回 null 表示本帧不画（例如歌词时钟未就绪）。 */
    @Volatile
    var frameSource: ((GlFrameContext) -> GlLyricFrame?)? = null

    @Volatile
    var contextListener: ((ContextEvent) -> Unit)? = null

    @Volatile
    private var quality: GlRenderQuality = initialQuality

    private val renderer = SceneRenderer()
    private var createdOnce = false

    init {
        setEGLContextClientVersion(3)
        if (msaaSamples > 0) {
            setEGLConfigChooser(MsaaConfigChooser(msaaSamples))
        } else {
            // 16 位深度给 three 系（diorama / metaphor / machi）用；没有模板缓冲需求。
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        }
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    /**
     * 更新质量档位。`scale` 立即生效（下一帧的 [GlFrameContext] 就带着新值）；
     * `antialias` 若对应 MSAA，则只在下次上下文重建时生效——EGL 配置在
     * `setRenderer` 之后无法更改，这是平台约束，不假装能热切。
     */
    fun setRenderQuality(quality: GlRenderQuality) {
        this.quality = quality
    }

    /**
     * 在 GL 线程换 scene。旧 scene 先 [GlLyricScene.release] 再建新的；
     * 若上下文尚未创建，则等 `onSurfaceCreated` 时按 factory 创建。
     */
    fun swapScene(factory: ((GlCapabilities) -> GlLyricScene?)?) {
        sceneFactory = factory
        queueEvent {
            renderer.replaceScene()
        }
    }

    private inner class SceneRenderer : GLSurfaceView.Renderer {
        private var scene: GlLyricScene? = null
        private var capabilities: GlCapabilities? = null
        private var widthPx = 0
        private var heightPx = 0
        private var lastFrameNanos = 0L
        private var contextCreated = false

        fun replaceScene() {
            scene?.release()
            scene = null
            capabilities?.let { caps ->
                scene = sceneFactory?.invoke(caps)
                scene?.onCreate(caps)
                if (widthPx > 0 && heightPx > 0) scene?.onSizeChanged(widthPx, heightPx)
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val caps = GlCapabilities.detect()
            capabilities = caps
            if (contextCreated) {
                // 上下文重建：旧 GL 资源已失效，只清 CPU 侧，不再对旧名字调 glDelete。
                scene?.onContextLost()
                scene = null
            }
            scene = sceneFactory?.invoke(caps)
            scene?.onCreate(caps)
            if (widthPx > 0 && heightPx > 0) scene?.onSizeChanged(widthPx, heightPx)
            lastFrameNanos = System.nanoTime()
            val event = if (createdOnce) ContextEvent.RESTORED else ContextEvent.CREATED
            createdOnce = true
            contextCreated = true
            contextListener?.invoke(event)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            widthPx = width
            heightPx = height
            scene?.onSizeChanged(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val now = System.nanoTime()
            val delta = if (lastFrameNanos == 0L) 0f else ((now - lastFrameNanos) / 1_000_000_000.0).toFloat()
            lastFrameNanos = now
            val frameContext = GlFrameContext(
                deltaSeconds = delta.coerceIn(0f, 0.1f),
                widthPx = widthPx,
                heightPx = heightPx,
                quality = quality,
            )
            val frame = frameSource?.invoke(frameContext) ?: return

            GLES20.glViewport(0, 0, widthPx, heightPx)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            scene?.draw(frame)
        }
    }

    /**
     * 带 MSAA 的 EGL 配置选择器。抗锯齿打开时优先要多重采样，
     * 设备不支持则退回无 MSAA 的配置，不让渲染直接失败。
     */
    private class MsaaConfigChooser(private val samples: Int) : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val msaa = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_SAMPLE_BUFFERS, 1,
                EGL10.EGL_SAMPLES, samples,
                EGL10.EGL_NONE,
            )
            choose(egl, display, msaa)?.let { return it }

            val plain = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_NONE,
            )
            return choose(egl, display, plain)
                ?: throw IllegalStateException("没有可用的 EGLConfig（RGBA8888 / GLES2 位）")
        }

        private fun choose(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val ok = egl.eglChooseConfig(display, attribs, configs, 1, count)
            return if (ok && count[0] > 0) configs[0] else null
        }

        private companion object {
            const val EGL_OPENGL_ES2_BIT = 4
        }
    }
}
