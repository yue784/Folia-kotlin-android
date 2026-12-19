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
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import android.view.View
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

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
 * 线程模型与 `GLSurfaceView` 一致：
 *  - [Renderer] 的三个回调都在 GL 线程；
 *  - [queueEvent] 把任务投递到 GL 线程；
 *  - 尺寸变化只重建 EGL window surface，不重建 context，因此纹理/程序不会失效。
 *
 * 帧节奏（对齐上游每个样式自己的 `requestAnimationFrame` 循环）：
 *  - GL 线程自带 Looper，用 [Choreographer] 按系统 vsync 排帧：不像「睡固定 16.7ms」
 *    那样逐渐与显示器的 vsync 错相，重特效帧耗时抖动时也不会周期性多丢一帧；
 *  - 播放暂停（[setAnimating] 为 false）或页面退到后台（窗口不可见 / 宿主 Lifecycle
 *    离开 STARTED）时不投递下一帧回调，Looper 阻塞等待唤醒，渲染线程真正 0 出帧、
 *    不轮询、不占 CPU/GPU——上游 `paused` 时也是停 ticker、只 `renderOnce`；
 *  - 停止信号走 volatile 变量 + 线程消息：旧样式的线程立刻退出，不会出现「变量被 JIT
 *    缓存、旧样式一直在画」；
 *  - 重特效样式切换时，新上下文的创建会等上一个已停止线程完成 EGL/GPU 资源释放
 *    （[GlTeardownGate]），避免新旧两套大纹理/多通道 FBO 同时驻留造成显存与 GPU 争用；
 *  - [release] 幂等，监路线程退出时在 GL 线程调用 [Renderer.onReleased]，让大位图/图集
 *    等 CPU 与 GPU 资源立即回收，而不是等 GC 反复停顿。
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

        /**
         * 视图被 [release] 且 GL 线程退出前，在 GL 线程（上下文仍当前）调用一次。
         * 渲染器应在此释放图集位图、CPU 缓存等大块资源；GL 对象随 EGL 上下文销毁也会回收，
         * 但显式释放可避免反复切换样式后等 GC 造成的堆压力与停顿。
         */
        fun onReleased() {}
    }

    @Volatile
    var renderer: Renderer? = null

    @Volatile
    var renderMode: Int = RENDERMODE_CONTINUOUSLY

    /** 与 `GLSurfaceView` 同名：进程/页面后台时不主动丢上下文，回来直接画。 */
    var preserveEGLContextOnPause: Boolean = true

    /**
     * 是否连续出帧。播放器播放时为 true；暂停后置 false，渲染线程只在 [invalidateFrame]
     * 之后补一帧。默认 true 保持旧行为，尚未接入的调用方不会因此丢帧。
     */
    @Volatile
    private var animatingState: Boolean = true

    /** 窗口可见性（onWindowVisibilityChanged）与宿主 Lifecycle 的 STARTED 状态分开记，任一为假就停帧。 */
    @Volatile
    private var windowVisible = true

    @Volatile
    private var hostActive = true

    @Volatile
    private var surface: SurfaceTexture? = null

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    /** 需要补画一帧（暂停态下的输入变化、尺寸变化、显式 requestRender）。 */
    @Volatile
    private var dirty = true

    /** 视图已释放：线程不再启动、回调忽略；重复调用 [release] 安全。 */
    @Volatile
    private var released = false

    /**
     * 渲染线程还在收尾时 `SurfaceTexture` 被销毁：不让主线程干等，交给 GL 线程退出前补释放。
     * （`onSurfaceTextureDestroyed` 返回 false 时，释放责任由应用承担。）
     */
    @Volatile
    private var pendingTextureRelease: SurfaceTexture? = null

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

    /** 与 `GLSurfaceView.requestRender` 同义；暂停态下补画一帧。 */
    fun requestRender() {
        invalidateFrame()
    }

    /** 标记输入已变化：暂停态唤醒并补一帧；连续态由下一帧（vsync）画到。 */
    fun invalidateFrame() {
        dirty = true
        thread?.wake()
    }

    /** 播放开始时恢复逐帧出帧，暂停时停掉空转（仍需 [invalidateFrame] 才会补帧）。 */
    fun setAnimating(value: Boolean) {
        if (animatingState == value) return
        animatingState = value
        if (value) dirty = true
        thread?.wake()
    }

    /** 页面 onPause / 窗口不可见：停帧，渲染线程阻塞等待唤醒。 */
    fun onPause() {
        windowVisible = false
        thread?.wake()
    }

    fun onResume() {
        windowVisible = true
        dirty = true
        thread?.wake()
    }

    /**
     * 宿主 Activity/Fragment 的 Lifecycle 进入/离开 STARTED。
     * 切到后台、锁屏、多窗口失焦时即使窗口回调没有给出 GONE，也能确保停止出帧。
     */
    fun setHostActive(active: Boolean) {
        if (hostActive == active) return
        hostActive = active
        if (active) dirty = true
        thread?.wake()
    }

    /**
     * 视图离开组合 / 被销毁时调用：幂等，停止渲染线程并丢掉渲染器引用。
     *
     * 只发停止信号并做有界等待（正常在等待中的线程会被立刻唤醒退出）。若一帧正画到一半，
     * 等待上限兜住；不在这里做无期限的 `join`，避免切样式时把主线程卡住。
     */
    fun release() {
        if (released) return
        released = true
        stopThread(RELEASE_JOIN_TIMEOUT_MS)
        // 从未启动过线程（没有 GL 上下文与资源）时直接丢引用；有线程时由线程退出前
        // 在 GL 线程回调 onReleased 并清引用。
        if (synchronized(threadLock) { thread == null }) {
            renderer = null
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (released) return
        surface = texture
        surfaceWidth = width
        surfaceHeight = height
        texture.setDefaultBufferSize(width, height)
        dirty = true
        startThread()
        thread?.wake()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        // 只更新尺寸并唤醒渲染线程；window surface 的重建与 onSurfaceChanged
        // 统一由 GL 线程在同一处完成，避免主线程和 GL 线程各报一次。
        surfaceWidth = width
        surfaceHeight = height
        dirty = true
        thread?.wake()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        surface = null
        val stopped = stopThread(SURFACE_JOIN_TIMEOUT_MS)
        if (stopped) return true
        // 渲染线程还在收尾上一帧：不阻塞主线程，交给它退出前释放纹理。
        // 交接在 threadLock 内完成，避免「线程恰好刚走完 finally」导致纹理没人释放。
        synchronized(threadLock) {
            if (thread == null) {
                runCatching { texture.release() }
                return true
            }
            pendingTextureRelease = texture
            return false
        }
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) onResume() else onPause()
    }

    override fun onDetachedFromWindow() {
        // 离开窗口先停帧；正常情况下 Compose 的 onRelease / DisposableEffect 已经调过 release()。
        stopThread(RELEASE_JOIN_TIMEOUT_MS)
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (released) return
        dirty = true
        startThread()
        thread?.wake()
    }

    private fun startThread() {
        if (released) return
        synchronized(threadLock) {
            if (thread != null) {
                thread?.wake()
                return
            }
            thread = RenderThread().also { it.start() }
        }
    }

    /**
     * 停止渲染线程并等待退出。返回 true 表示线程已退出（包括本来就没有线程）。
     * 有界等待：线程阻塞在 Looper 上会被消息立刻唤醒，只有正在执行一帧时才等到该帧结束。
     */
    private fun stopThread(waitMs: Long): Boolean {
        val t = synchronized(threadLock) { thread } ?: return true
        t.stopRendering()
        if (Thread.currentThread() === t) return true
        // waitMs <= 0：只发停止信号不等待（线程自己在当前帧结束后退出，并清理引用）。
        if (waitMs <= 0L) return !t.isAlive
        val finished = try {
            t.join(waitMs)
            !t.isAlive
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            !t.isAlive
        }
        // 只有确认退出才清引用：还在收尾一帧时保留线程句柄，下次 stopThread / 销毁回调
        // 才能知道它还没走（否则可能提前把 SurfaceTexture 释放掉）。
        if (finished) {
            synchronized(threadLock) { if (thread === t) thread = null }
        }
        return finished
    }

    /**
     * 旧样式线程的 EGL/GPU 收尾闸门：新样式线程创建 EGL 上下文前等已经 stop 的旧线程
     * 走完 onReleased + eglRelease；仍在正常运行的其它视图不受影响。
     * 等待带超时，避免某个驱动卡死一帧把新样式永久堵成黑屏。
     */
    private object GlTeardownGate {
        private val lock = Object()
        private val stopping = Collections.newSetFromMap(IdentityHashMap<Thread, Boolean>())

        fun beginStop(thread: Thread) {
            synchronized(lock) {
                stopping.add(thread)
                lock.notifyAll()
            }
        }

        fun endStop(thread: Thread) {
            synchronized(lock) {
                if (stopping.remove(thread)) lock.notifyAll()
            }
        }

        fun awaitQuiet(isStillRunning: () -> Boolean) {
            val deadline = System.nanoTime() + TEARDOWN_WAIT_TIMEOUT_MS * 1_000_000L
            synchronized(lock) {
                while (stopping.isNotEmpty() && isStillRunning() && System.nanoTime() < deadline) {
                    try {
                        lock.wait(2L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return
                    }
                }
            }
        }
    }

    /**
     * GL 线程：自带 Looper + Choreographer，持有 EGL 上下文与 window surface。
     *
     * 所有 GPU 资源只在这个线程上创建/销毁；主线程只写 volatile 字段并投递唤醒消息。
     */
    private inner class RenderThread : Thread("GlTextureViewRender") {
        /** 必须是 volatile：停止信号在其它线程写，GL 线程在等待/回调之间读。 */
        @Volatile
        private var running = true
        @Volatile
        private var handler: Handler? = null

        private val pendingWake = AtomicBoolean(false)
        private var choreographer: Choreographer? = null
        private var frameScheduled = false
        private var quitting = false

        private var egl: Egl? = null
        private var builtFor: SurfaceTexture? = null
        private var builtWidth = 0
        private var builtHeight = 0
        private var hadContext = false
        private var failureReported = false
        private var stopRegistered = false

        private val frameCallback = Choreographer.FrameCallback { onVsync() }

        fun wake() {
            val h = handler
            if (h != null) {
                h.sendEmptyMessage(MSG_WAKE)
            } else {
                pendingWake.set(true)
            }
        }

        fun stopRendering() {
            if (!running) return
            running = false
            if (!stopRegistered) {
                stopRegistered = true
                GlTeardownGate.beginStop(this)
            }
            wake()
        }

        override fun run() {
            try {
                Looper.prepare()
                val looper = Looper.myLooper()!!
                choreographer = Choreographer.getInstance()
                handler = Handler(looper) { msg ->
                    if (msg.what == MSG_WAKE) onWake()
                    true
                }
                if (pendingWake.getAndSet(false) || !running) {
                    handler?.sendEmptyMessage(MSG_WAKE)
                }
                Looper.loop()
            } catch (t: Throwable) {
                Log.e(TAG, "GL 渲染线程异常退出", t)
            } finally {
                finish()
                if (stopRegistered) GlTeardownGate.endStop(this)
            }
        }

        private fun finish() {
            frameScheduled = false
            runCatching { choreographer?.removeFrameCallback(frameCallback) }
            handler?.removeCallbacksAndMessages(null)
            handler = null

            // 视图释放时，在上下文仍 current 的 GL 线程上让渲染器立即回收大位图/图集等资源。
            if (released) {
                val r = renderer
                if (hadContext) runCatching { r?.onReleased() }
                renderer = null
            }
            egl?.release()
            egl = null
            builtFor = null
            val deferred = synchronized(threadLock) {
                if (thread === this) thread = null
                pendingTextureRelease.also { pendingTextureRelease = null }
            }
            deferred?.let { runCatching { it.release() } }
            runCatching { Looper.myLooper()?.quit() }
        }

        private fun quitThread() {
            if (quitting) return
            quitting = true
            frameScheduled = false
            runCatching { choreographer?.removeFrameCallback(frameCallback) }
            handler?.removeCallbacksAndMessages(null)
            Looper.myLooper()?.quit()
        }

        private fun shouldPause(): Boolean = !windowVisible || !hostActive

        /** 唤醒消息：处理命令；活跃时按需排一帧（vsync），暂停时彻底不排。 */
        private fun onWake() {
            if (!running) {
                quitThread()
                return
            }
            drainCommands()
            if (!running) {
                quitThread()
                return
            }
            if (shouldPause()) {
                if (frameScheduled) {
                    runCatching { choreographer?.removeFrameCallback(frameCallback) }
                    frameScheduled = false
                }
                return
            }
            if (surface == null || surfaceWidth <= 0 || surfaceHeight <= 0) return
            // 需要补帧或连续播放时排下一帧；pending 命令本身不强制出帧（可能只是查询/投递）。
            val continuous = renderMode == RENDERMODE_CONTINUOUSLY && animatingState
            if (continuous || dirty) scheduleFrame()
        }

        private fun scheduleFrame() {
            if (!running || frameScheduled || quitting || shouldPause()) return
            val c = choreographer ?: return
            frameScheduled = true
            c.postFrameCallback(frameCallback)
        }

        private fun onVsync() {
            frameScheduled = false
            if (!running) {
                quitThread()
                return
            }
            drainCommands()
            if (!running) {
                quitThread()
                return
            }
            if (shouldPause()) return
            val texture = surface ?: return
            val width = surfaceWidth
            val height = surfaceHeight
            if (width <= 0 || height <= 0) return

            if (!ensureSurface(texture, width, height)) {
                // EGL 初始化失败已排延迟重试；其它情况（自身被停止）不排。
                return
            }
            drainCommands()
            if (!running) {
                quitThread()
                return
            }
            val current = egl ?: return
            if (renderMode == RENDERMODE_WHEN_DIRTY && !dirty) return

            dirty = false
            var swapOk = true
            try {
                renderer?.onDrawFrame()
                if (!current.swap()) {
                    // surface 失效：丢掉上下文，下一轮重建。
                    swapOk = false
                    current.release()
                    egl = null
                    builtFor = null
                }
            } catch (t: Throwable) {
                // 单帧异常不该让渲染线程退出（否则画面永久冻住）。
                if (!failureReported) {
                    failureReported = true
                    Log.e(TAG, "渲染帧异常（跳过本帧，后续继续）", t)
                }
            }

            if (!swapOk) dirty = true
            if (shouldPause() || !running) return
            val continuous = renderMode == RENDERMODE_CONTINUOUSLY && animatingState
            if (continuous || dirty) scheduleFrame()
        }

        private fun ensureSurface(texture: SurfaceTexture, width: Int, height: Int): Boolean {
            if (egl == null || builtFor !== texture) {
                // 等旧样式线程把 EGL/GPU 资源彻底释放掉，避免重特效切换时两套上下文重叠。
                if (stopRegistered) return false
                GlTeardownGate.awaitQuiet { running }
                if (!running) return false
                egl?.release()
                egl = null
                val created = Egl(texture, width, height)
                if (!created.create()) {
                    if (!failureReported) {
                        failureReported = true
                        Log.e(TAG, "EGL 初始化失败：本样式暂不渲染（请确认设备支持 GLES 3.0）")
                    }
                    created.release()
                    handler?.sendEmptyMessageDelayed(MSG_WAKE, RETRY_EGL_MS)
                    return false
                }
                failureReported = false
                hadContext = true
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
                dirty = true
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
                dirty = true
            }
            return egl != null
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

        private const val MSG_WAKE = 1
        private const val RETRY_EGL_MS = 600L

        /**
         * 停止线程时主线程的等待上限。正常在阻塞/Looper 上的线程会被消息立刻唤醒退出；
         * 释放路径（切样式）完全不等，只发信号；纹理销毁路径最多等一小会儿，
         * 超时就交给 GL 线程退出前释放纹理，绝不把主线程卡住。
         */
        private const val RELEASE_JOIN_TIMEOUT_MS = 0L
        private const val SURFACE_JOIN_TIMEOUT_MS = 16L

        /** 新样式等旧样式收尾的上限；超过就放行，宁可短暂重叠也不能一直黑屏。 */
        private const val TEARDOWN_WAIT_TIMEOUT_MS = 300L
    }
}
