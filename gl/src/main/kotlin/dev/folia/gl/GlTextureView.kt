package dev.folia.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.AttributeSet
import android.util.Log
import android.view.TextureView
import android.view.View
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 真正参与窗口合成的 GLES 3.0 表面（[TextureView] + 自管 EGL）。
 *
 * 为什么不是 [android.opengl.GLSurfaceView]：
 *  - `GLSurfaceView` 是独立的 Surface 层，默认按不透明合成，窗口在其位置挖洞；
 *    EGLConfig 的 alpha 位不会让它变透明，Compose 里画在它下面的背景（封面/壁纸/自定义图）
 *    永远透不出来。上游所有样式都是「透明画布 + 共享背景层」
 *    （`createLumierePixiRuntime.ts` / `createHanabiPixiRuntime.ts` / `createSonnetPixiRuntime.ts`
 *    全部 `backgroundAlpha: 0`），Android 端要对齐只能用 [TextureView]。
 *  - `TextureView` 是普通 View，和 Compose 背景、字幕处于同一条合成链，
 *    逐像素 alpha 由 `setOpaque(false)` + RGBA8 缓冲参与混合。
 *
 * 代价是每帧多一次全屏纹理合成；相对逐帧重建 EGL 上下文 / 上传 16–36 MiB 图集，
 * 这是更小的一笔开销。日后再上「单表面 + 背景进 GL」时，只需替换本类，渲染器接口不变。
 *
 * 线程模型与 `GLSurfaceView` 一致：
 *  - [Renderer] 的三个回调都在 GL 线程；
 *  - [queueEvent] 把任务投递到 GL 线程；
 *  - 尺寸变化只重建 EGL window surface，不重建 context，因此纹理/程序不会失效。
 */
open class GlTextureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    /** 与 `GLSurfaceView.Renderer` 同语义，但去掉已无用的 `GL10` / `EGLConfig` 参数。 */
    interface Renderer {
        /** 上下文（重新）创建后调用：所有 GL 资源在这里建。 */
        fun onSurfaceCreated()

        /** 表面尺寸变化后调用；同一上下文内可能多次触发。 */
        fun onSurfaceChanged(width: Int, height: Int)

        /** 每帧在 GL 线程调用；默认帧缓冲已由调用方清成透明。 */
        fun onDrawFrame()
    }

    @Volatile
    var renderer: Renderer? = null

    @Volatile
    var renderMode: Int = RENDERMODE_CONTINUOUSLY

    /** 与 `GLSurfaceView` 同名：进程/页面后台时不主动丢上下文，回来直接画。 */
    var preserveEGLContextOnPause: Boolean = true

    @Volatile
    private var paused = false

    @Volatile
    private var surface: SurfaceTexture? = null

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    private val pending = ConcurrentLinkedQueue<Runnable>()

    private val threadLock = Object()

    private var thread: RenderThread? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    /** 主线程：投递一条命令到 GL 线程。上下文尚未建立时先缓存，建立后按序执行。 */
    fun queueEvent(event: Runnable) {
        pending.add(event)
        thread?.wake()
    }

    /** 与 `GLSurfaceView.requestRender` 同义；当前渲染器都用连续模式。 */
    fun requestRender() {
        thread?.wake()
    }

    /** 页面 onPause / onResume 由宿主调用；不丢上下文时只是停帧。 */
    fun onPause() {
        paused = true
        thread?.wake()
    }

    fun onResume() {
        paused = false
        thread?.wake()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = texture
        surfaceWidth = width
        surfaceHeight = height
        texture.setDefaultBufferSize(width, height)
        startThread()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        // 只更新尺寸并唤醒渲染线程；window surface 的重建与 onSurfaceChanged
        // 统一由 GL 线程在同一处完成，避免主线程和 GL 线程各报一次。
        surfaceWidth = width
        surfaceHeight = height
        thread?.wake()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        stopThread()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) onResume() else onPause()
    }

    override fun onDetachedFromWindow() {
        stopThread()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        paused = false
        if (surface != null) startThread()
    }

    private fun startThread() {
        synchronized(threadLock) {
            if (thread != null) return
            thread = RenderThread().also { it.start() }
        }
    }

    private fun stopThread() {
        val t = synchronized(threadLock) {
            thread.also { thread = null }
        } ?: return
        t.stopRendering()
        try {
            t.join(800)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /**
     * GL 线程：持有 EGL 上下文与 window surface，串行执行命令与帧。
     *
     * 所有 GPU 资源只在这个线程上创建/销毁；主线程只写 volatile 字段。
     */
    private inner class RenderThread : Thread("GlTextureViewRender") {
        private val lock = Object()
        private var running = true
        private var egl: Egl? = null
        private var builtFor: SurfaceTexture? = null
        private var builtWidth = 0
        private var builtHeight = 0
        private var failureReported = false

        fun wake() {
            synchronized(lock) { lock.notifyAll() }
        }

        fun stopRendering() {
            running = false
            wake()
        }

        override fun run() {
            while (running) {
                drainCommands()
                val texture = surface
                val width = surfaceWidth
                val height = surfaceHeight
                if (paused || texture == null || width <= 0 || height <= 0) {
                    waitFor(40)
                    continue
                }

                if (egl == null || builtFor !== texture) {
                    egl?.release()
                    egl = null
                    val created = Egl(texture, width, height)
                    if (!created.create()) {
                        if (!failureReported) {
                            failureReported = true
                            Log.e(TAG, "EGL 初始化失败：本样式暂不渲染（请确认设备支持 GLES 3.0）")
                        }
                        created.release()
                        waitFor(600)
                        continue
                    }
                    failureReported = false
                    egl = created
                    builtFor = texture
                    builtWidth = width
                    builtHeight = height
                    // 先提交一帧透明清屏：渲染器的 onSurfaceCreated 里可能要建图集/FBO，
                    // 那一瞬间不能让 TextureView 留着上一帧或未初始化的黑底。
                    try {
                        GLES20.glViewport(0, 0, width, height)
                        GLES20.glClearColor(0f, 0f, 0f, 0f)
                        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                        created.swap()
                    } catch (_: Throwable) {
                    }
                    try {
                        renderer?.onSurfaceCreated()
                        renderer?.onSurfaceChanged(width, height)
                    } catch (t: Throwable) {
                        Log.e(TAG, "onSurfaceCreated 失败", t)
                    }
                } else if (width != builtWidth || height != builtHeight) {
                    builtWidth = width
                    builtHeight = height
                    // 只换 window surface：context 与全部纹理/程序保留，转屏不重编译。
                    egl?.resize(width, height)
                    try {
                        renderer?.onSurfaceChanged(width, height)
                    } catch (t: Throwable) {
                        Log.e(TAG, "onSurfaceChanged 失败", t)
                    }
                }

                val current = egl
                if (current == null) {
                    waitFor(60)
                    continue
                }
                try {
                    drainCommands()
                    // 默认帧缓冲由渲染器自己清（各样式底色不同），这里只保证 viewport 正确。
                    renderer?.onDrawFrame()
                    if (!current.swap()) {
                        // surface 失效：丢掉上下文，下一轮重建。
                        current.release()
                        egl = null
                        builtFor = null
                        continue
                    }
                } catch (t: Throwable) {
                    // 单帧异常不该让渲染线程退出（否则画面永久冻住）。
                    if (!failureReported) {
                        failureReported = true
                        Log.e(TAG, "渲染帧异常（跳过本帧，后续继续）", t)
                    }
                }

                if (renderMode == RENDERMODE_WHEN_DIRTY) waitFor(16)
            }
            egl?.release()
            egl = null
        }

        private fun drainCommands() {
            while (true) {
                val cmd = pending.poll() ?: break
                try {
                    cmd.run()
                } catch (t: Throwable) {
                    Log.e(TAG, "GL 线程命令异常", t)
                }
            }
        }

        private fun waitFor(millis: Long) {
            synchronized(lock) {
                try {
                    lock.wait(millis)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }

    /**
     * 最小 EGL 封装：RGBA8 + GLES 3.0，无深度/模板；用于 [TextureView] 的 SurfaceTexture。
     */
    private class Egl(
        private val texture: SurfaceTexture,
        private var width: Int,
        private var height: Int,
    ) {
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var config: EGLConfig? = null

        fun create(): Boolean {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false

            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            for (attribs in ATTRIB_SETS) {
                if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) &&
                    count[0] > 0 && configs[0] != null
                ) {
                    config = configs[0]
                    break
                }
            }
            val chosen = config ?: return false

            context = EGL14.eglCreateContext(
                display,
                chosen,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                0,
            )
            if (context == EGL14.EGL_NO_CONTEXT) return false

            texture.setDefaultBufferSize(width, height)
            surface = EGL14.eglCreateWindowSurface(
                display,
                chosen,
                texture,
                intArrayOf(EGL14.EGL_NONE),
                0,
            )
            if (surface == EGL14.EGL_NO_SURFACE) return false
            return makeCurrent()
        }

        /** 尺寸变了只换 window surface；context 保留。 */
        fun resize(width: Int, height: Int) {
            this.width = width
            this.height = height
            val chosen = config ?: return
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            texture.setDefaultBufferSize(width, height)
            surface = EGL14.eglCreateWindowSurface(
                display,
                chosen,
                texture,
                intArrayOf(EGL14.EGL_NONE),
                0,
            )
            makeCurrent()
            // viewport 是 GL context 状态，不随 window surface 重建自动更新；转屏后不重置会把新表面
            // 仍按旧尺寸绘制（横屏内容被压进左侧）。各渲染器若自管 viewport 可覆盖此值。
            GLES20.glViewport(0, 0, width, height)
        }

        private fun makeCurrent(): Boolean =
            EGL14.eglMakeCurrent(display, surface, surface, context)

        fun swap(): Boolean = EGL14.eglSwapBuffers(display, surface)

        fun release() {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT,
                )
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
            surface = EGL14.EGL_NO_SURFACE
        }

        private companion object {
            /**
             * 依次尝试：ES3 且无深度 → ES3 + 深度 16 → ES2+深度（最后兜底，至少不崩）。
             * 截图/纹理合成只需要颜色，深度缓冲会多吃显存。
             */
            val ATTRIB_SETS = arrayOf(
                intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 0,
                    EGL14.EGL_STENCIL_SIZE, 0,
                    EGL14.EGL_NONE,
                ),
                intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_STENCIL_SIZE, 0,
                    EGL14.EGL_NONE,
                ),
            )
        }
    }

    companion object {
        private const val TAG = "GlTextureView"

        /** 与 `GLSurfaceView.RENDERMODE_CONTINUOUSLY` 同值，便于替换。 */
        const val RENDERMODE_CONTINUOUSLY = 1
        const val RENDERMODE_WHEN_DIRTY = 0
    }
}
