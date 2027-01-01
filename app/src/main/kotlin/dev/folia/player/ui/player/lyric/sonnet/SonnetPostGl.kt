package dev.folia.player.ui.player.lyric.sonnet

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import dev.folia.domain.lyrics.sonnet.SonnetPostProfile
import dev.folia.gl.GlTextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 一帧商籁后处理的输入（由 Compose 场景离屏绘制提供）。
 * `seed` 与上游 `sceneSeed` 同来源；`blurSigma` / `glitch` 来自 `SonnetTransitions.sceneFrame`，
 * 其中 `blurSigma` 已换算成后处理纹理像素（= 逻辑强度 × density × 超采样倍率），与 Compose 直接绘制的
 * `BlurEffect` 半径同一量纲。
 */
data class SonnetPostFrame(
    val bitmap: Bitmap,
    val profile: SonnetPostProfile,
    val seed: Int,
    val blurSigma: Double = 0.0,
    val glitch: Double = 0.0,
    val glitchSeed: Double = 0.0,
)

/**
 * 商籁后处理的 GLES 3.0 管线（1:1 移植上游 `sonnetPostProcess.ts` 的滤镜链）：
 * 镜头畸变/色散 → 胶片颗粒 → 对比度 → RGB 色偏 → 半调网点 → 暗角 → 转场模糊 → 单色撕裂，
 * 全部在自己渲染器的 FBO 上逐趟执行，不引入 WebView/WebGL 桥。
 */
class SonnetPostGl(context: Context) : GlTextureView(context) {
    @Volatile
    private var pending: SonnetPostFrame? = null

    private val postRenderer = SonnetPostRenderer()

    init {
        renderer = postRenderer
        renderMode = RENDERMODE_WHEN_DIRTY
        setOpaque(false)
    }

    /** 提交一帧场景位图；位图在下一次 draw 上传后由渲染器释放，调用方不要复用同一实例。 */
    fun submit(frame: SonnetPostFrame) {
        pending = frame
        invalidateFrame()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }

    private inner class SonnetPostRenderer : Renderer {
        private val programs = HashMap<String, Int>()
        private var quadVao = 0
        private var quadBuf = 0
        private var sceneTex = 0
        private var pingTex = intArrayOf(0, 0)
        private var pingFbo = intArrayOf(0, 0)
        private var passW = 0
        private var passH = 0
        private var surfaceW = 1
        private var surfaceH = 1
        private var consumed: SonnetPostFrame? = null

        override fun onSurfaceCreated() {
            programs["lens"] = build(SonnetPostShaders.VS, SonnetPostShaders.LENS_FS)
            programs["noise"] = build(SonnetPostShaders.VS, SonnetPostShaders.NOISE_FS)
            programs["contrast"] = build(SonnetPostShaders.VS, SonnetPostShaders.CONTRAST_FS)
            programs["rgbShift"] = build(SonnetPostShaders.VS, SonnetPostShaders.RGB_SHIFT_FS)
            programs["halftone"] = build(SonnetPostShaders.VS, SonnetPostShaders.HALFTONE_FS)
            programs["vignette"] = build(SonnetPostShaders.VS, SonnetPostShaders.VIGNETTE_FS)
            programs["glitch"] = build(SonnetPostShaders.VS, SonnetPostShaders.GLITCH_FS)
            programs["blur"] = build(SonnetPostShaders.VS, SonnetPostShaders.BLUR_FS)
            programs["blit"] = build(SonnetPostShaders.VS, SonnetPostShaders.BLIT_FS)
            val vaos = IntArray(1)
            val bufs = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            GLES30.glGenBuffers(1, bufs, 0)
            quadVao = vaos[0]
            quadBuf = bufs[0]
            GLES30.glBindVertexArray(quadVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuf)
            val quad = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
            val bb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder())
            for (v in quad) bb.putFloat(v)
            bb.position(0)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, bb.capacity(), bb, GLES30.GL_STATIC_DRAW,
            )
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            GLES30.glBindVertexArray(0)
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            sceneTex = tex[0]
            configureTex(sceneTex)
        }

        override fun onSurfaceChanged(width: Int, height: Int) {
            surfaceW = width
            surfaceH = height
            GLES30.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame() {
            val frame = pending ?: return
            consumed?.bitmap?.recycle()
            consumed = frame
            pending = null
            val bmp = frame.bitmap
            val w = bmp.width
            val h = bmp.height
            if (w < 1 || h < 1) return
            if (w != passW || h != passH) allocate(w, h)

            // 上传场景（翻转行序，使纹理 v=0 对应画面底边，与 Pixi 的 WebGL 坐标一致）。
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTex)
            val bytes = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            val px = IntArray(w)
            for (y in h - 1 downTo 0) {
                bmp.getPixels(px, 0, w, 0, y, w, 1)
                for (argb in px) {
                    val a = (argb ushr 24) and 0xff
                    bytes.put(((((argb ushr 16) and 0xff) * a + 127) / 255).toByte())
                        .put(((((argb ushr 8) and 0xff) * a + 127) / 255).toByte())
                        .put((((argb and 0xff) * a + 127) / 255).toByte())
                        .put(a.toByte())
                }
            }
            bytes.position(0)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
                w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bytes,
            )

            val p = frame.profile
            var src = sceneTex
            var dst = 0
            fun pass(name: String, configure: (Int) -> Unit) {
                val targetTex = pingTex[dst]
                val targetFbo = pingFbo[dst]
                val prog = programs.getValue(name)
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
                GLES30.glViewport(0, 0, w, h)
                GLES30.glClearColor(0f, 0f, 0f, 0f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                GLES30.glUseProgram(prog)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src)
                setCommon(prog, w, h)
                configure(prog)
                GLES30.glBindVertexArray(quadVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                GLES30.glBindVertexArray(0)
                src = targetTex
                dst = 1 - dst
            }

            // 与上游 createSonnetPostProcessFilters + container.filters 的顺序一致。
            if (p.lensDistortion > 0 || p.lensDispersion > 0) {
                pass("lens") { prog ->
                    uniform1f(prog, "uDistortion", p.lensDistortion.toFloat())
                    uniform1f(prog, "uDispersion", p.lensDispersion.toFloat())
                }
            }
            if (p.noise > 0) {
                pass("noise") { prog ->
                    uniform1f(prog, "uNoise", p.noise.toFloat())
                    // 上游 seed: (seed % 10_000) / 10_000；为 0 时 Pixi 的 rand 全为 0.5，颗粒消失，故保底非零。
                    uniform1f(prog, "uSeed", ((frame.seed % 10000).toFloat() / 10000f).let { if (it <= 0f) 0.0001f else it })
                }
            }
            if (p.contrast > 0) {
                pass("contrast") { prog -> uniform1f(prog, "uAmount", p.contrast.toFloat()) }
            }
            if (p.rgbShift > 0) {
                pass("rgbShift") { prog -> uniform1f(prog, "uAmount", p.rgbShift.toFloat()) }
            }
            if (p.halftone > 0) {
                pass("halftone") { prog ->
                    uniform1f(prog, "uAmount", p.halftone.toFloat())
                    uniform4f(prog, "uInputPixel", w.toFloat(), h.toFloat(), 1f / w, 1f / h)
                }
            }
            if (p.vignette > 0) {
                pass("vignette") { prog -> uniform1f(prog, "uAmount", p.vignette.toFloat()) }
            }
            if (frame.blurSigma > 0) {
                val sigma = maxOf(0.35, frame.blurSigma).toFloat()
                pass("blur") { prog ->
                    uniform2f(prog, "uStep", 1f / w, 0f)
                    uniform1f(prog, "uSigma", sigma)
                }
                pass("blur") { prog ->
                    uniform2f(prog, "uStep", 0f, 1f / h)
                    uniform1f(prog, "uSigma", sigma)
                }
            }
            if (frame.glitch > 0) {
                pass("glitch") { prog ->
                    uniform1f(prog, "uAmount", frame.glitch.toFloat())
                    uniform1f(prog, "uSeed", frame.glitchSeed.toFloat())
                }
            }

            // 抄到默认帧缓冲（保留透明背景）。
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceW, surfaceH)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            val blit = programs.getValue("blit")
            GLES30.glUseProgram(blit)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src)
            setCommon(blit, w, h)
            // 末趟抄到默认帧缓冲：按表面像素铺满，输入纹理按超采样倍率采样。
            uniform4f(blit, "uOutputFrame", 0f, 0f, surfaceW.toFloat(), surfaceH.toFloat())
            uniform4f(blit, "uOutputTexture", surfaceW.toFloat(), surfaceH.toFloat(), 1f, 0f)
            GLES30.glBindVertexArray(quadVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)
        }

        private fun allocate(w: Int, h: Int) {
            if (pingTex[0] != 0) {
                GLES30.glDeleteTextures(2, pingTex, 0)
                GLES30.glDeleteFramebuffers(2, pingFbo, 0)
            }
            GLES30.glGenTextures(2, pingTex, 0)
            GLES30.glGenFramebuffers(2, pingFbo, 0)
            for (i in 0 until 2) {
                configureTex(pingTex[i])
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
                )
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pingFbo[i])
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, pingTex[i], 0)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            passW = w
            passH = h
        }

        private fun configureTex(tex: Int) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }

        private fun setCommon(prog: Int, w: Int, h: Int) {
            uniform1i(prog, "uTexture", 0)
            uniform4f(prog, "uInputSize", w.toFloat(), h.toFloat(), 1f / w, 1f / h)
            uniform4f(prog, "uInputClamp", 0.5f / w, 0.5f / h, 1f - 0.5f / w, 1f - 0.5f / h)
            uniform4f(prog, "uOutputFrame", 0f, 0f, w.toFloat(), h.toFloat())
            uniform4f(prog, "uOutputTexture", w.toFloat(), h.toFloat(), 1f, 0f)
        }

        private fun uniform1i(prog: Int, name: String, v: Int) {
            val loc = GLES30.glGetUniformLocation(prog, name)
            if (loc >= 0) GLES30.glUniform1i(loc, v)
        }

        private fun uniform1f(prog: Int, name: String, v: Float) {
            val loc = GLES30.glGetUniformLocation(prog, name)
            if (loc >= 0) GLES30.glUniform1f(loc, v)
        }

        private fun uniform2f(prog: Int, name: String, x: Float, y: Float) {
            val loc = GLES30.glGetUniformLocation(prog, name)
            if (loc >= 0) GLES30.glUniform2f(loc, x, y)
        }

        private fun uniform4f(prog: Int, name: String, x: Float, y: Float, z: Float, w: Float) {
            val loc = GLES30.glGetUniformLocation(prog, name)
            if (loc >= 0) GLES30.glUniform4f(loc, x, y, z, w)
        }

        private fun build(vs: String, fs: String): Int {
            val v = compile(GLES30.GL_VERTEX_SHADER, vs)
            val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, v)
            GLES30.glAttachShader(prog, f)
            GLES30.glLinkProgram(prog)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(prog)
                GLES30.glDeleteProgram(prog)
                throw IllegalStateException("Sonnet post-program link failed: $log")
            }
            return prog
        }

        private fun compile(type: Int, src: String): Int {
            val sh = GLES30.glCreateShader(type)
            GLES30.glShaderSource(sh, src)
            GLES30.glCompileShader(sh)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(sh)
                GLES30.glDeleteShader(sh)
                throw IllegalStateException("Sonnet post-shader compile failed: $log")
            }
            return sh
        }

        override fun onReleased() {
            consumed?.bitmap?.recycle()
            consumed = null
            for (p in programs.values) GLES30.glDeleteProgram(p)
            programs.clear()
            if (pingTex[0] != 0) GLES30.glDeleteTextures(2, pingTex, 0)
            if (pingFbo[0] != 0) GLES30.glDeleteFramebuffers(2, pingFbo, 0)
            if (sceneTex != 0) GLES30.glDeleteTextures(1, intArrayOf(sceneTex), 0)
            if (quadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
            if (quadBuf != 0) GLES30.glDeleteBuffers(1, intArrayOf(quadBuf), 0)
        }
    }
}
