package dev.folia.player.ui.player.lyric.miro

import android.content.Context
import android.opengl.GLES30
import dev.folia.gl.GlTextureView
import dev.folia.player.ui.player.lyric.nebbia.NebbiaPalette
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 米偌雪夜街景的 GL 表面（上游 `MiroSnowNight.tsx` 的 `street` 画布，WebGL2 → GLES 3.0）：
 * 一层模糊街景，固定 `uFogB = 0.048`、`uBus = 0.55`、`uNeon = 1`、`uSnowNight = 1`、
 * `uSnowLight = 0.18`、`uDay = 0`、`uScenery = 1|2|4|8`，不建玻璃、字形遮罩与楼群缓存。
 *
 * 与上游的差异：上游把画布后备分辨率压到 `≤ 384×216` 再放大，本视图直接按表面像素绘制
 * （几何比例由 `uRes = (CSS 宽, CSS 高)` 决定，画面一致，仅少一层降采样）。
 * 帧节奏沿用上游的 1/30 秒节流：`|Δt| < 1/30` 的帧沿用上一帧时间重画同一幅画面。
 */
internal class MiroSnowNightView(context: Context) : GlTextureView(context) {

    @Volatile
    var timeMs: Long = 0L

    @Volatile
    var frozen: Boolean = false

    @Volatile
    var palette: NebbiaPalette? = null

    private val glRenderer = Renderer()

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun setTime(ms: Long) {
        if (timeMs != ms) {
            timeMs = ms
            invalidateFrame()
        }
    }

    fun updateFrozen(value: Boolean) {
        if (frozen != value) {
            frozen = value
            invalidateFrame()
        }
    }

    fun updatePalette(value: NebbiaPalette) {
        palette = value
        invalidateFrame()
    }

    fun setPlaying(playing: Boolean) {
        setAnimating(playing)
        invalidateFrame()
    }

    private inner class Renderer : GlTextureView.Renderer {

        private var program = 0
        private var vao = 0
        private var vbo = 0
        private var cssW = 1f
        private var cssH = 1f
        private var previous = Double.NEGATIVE_INFINITY
        private val locs = HashMap<String, Int>()

        override fun onSurfaceCreated() {
            val v = compile(GLES30.GL_VERTEX_SHADER, MiroSnowShaders.VS)
            val f = compile(GLES30.GL_FRAGMENT_SHADER, MiroSnowShaders.FOG_FS)
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, v)
            GLES30.glAttachShader(p, f)
            GLES30.glBindAttribLocation(p, 0, "aPos")
            GLES30.glLinkProgram(p)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            if (ok[0] == 0) {
                GLES30.glDeleteProgram(p)
                return
            }
            program = p

            val arr = IntArray(1)
            GLES30.glGenVertexArrays(1, arr, 0)
            vao = arr[0]
            val buf = IntArray(1)
            GLES30.glGenBuffers(1, buf, 0)
            vbo = buf[0]
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            val tri = floatBuffer(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, tri.remaining() * 4, tri, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            GLES30.glBindVertexArray(0)

            GLES30.glUseProgram(program)
            GLES30.glUniform1f(loc("uFogB"), 0.048f)
            GLES30.glUniform1f(loc("uBus"), 0.55f)
            GLES30.glUniform1f(loc("uNeon"), 1f)
            GLES30.glUniform1f(loc("uSnowNight"), 1f)
            GLES30.glUniform1f(loc("uDay"), 0f)
            GLES30.glUniform1f(loc("uSnowLight"), 0.18f)
            GLES30.glUniform1i(loc("uScenery"), 1 or 2 or 4 or 8)
            // 与上游 WebGL 未设置时的默认值一致：无聚光灯、无场景偏移。
            GLES30.glUniform2f(loc("uSceneShift"), 0f, 0f)
            GLES30.glUniform2f(loc("uSpotSrc"), 0f, 0f)
            GLES30.glUniform2f(loc("uSpotSrc2"), 0f, 0f)
            GLES30.glUniform2f(loc("uSpotTgt"), 0f, 0f)
            GLES30.glUniform1f(loc("uSpotR"), 0f)
            GLES30.glUniform1f(loc("uSpotI"), 0f)
            previous = Double.NEGATIVE_INFINITY
        }

        override fun onSurfaceChanged(width: Int, height: Int) {
            val density = this@MiroSnowNightView.context.resources.displayMetrics.density
            cssW = width / density
            cssH = height / density
            previous = Double.NEGATIVE_INFINITY
        }

        override fun onDrawFrame() {
            if (program == 0) return
            if (cssW <= 0f || cssH <= 0f) return
            val t = if (frozen) 74.0 else timeMs / 1000.0
            val dt = if (previous.isFinite()) t - previous else Double.POSITIVE_INFINITY
            if (abs(dt) >= 1.0 / 30.0) previous = t
            val drawTime = if (previous.isFinite()) previous else 0.0
            GLES30.glUseProgram(program)
            GLES30.glUniform1f(loc("uTime"), drawTime.toFloat())
            GLES30.glUniform2f(loc("uRes"), cssW, cssH)
            val p = palette
            if (p != null) {
                GLES30.glUniform3fv(loc("uSky0"), 1, floatBuffer(p.sky0))
                GLES30.glUniform3fv(loc("uSky1"), 1, floatBuffer(p.sky1))
                GLES30.glUniform3fv(loc("uLa"), 1, floatBuffer(p.la))
                GLES30.glUniform3fv(loc("uLb"), 1, floatBuffer(p.lb))
                GLES30.glUniform3fv(loc("uLc"), 1, floatBuffer(p.lc))
            }
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glBindVertexArray(0)
        }

        override fun onReleased() {
            runCatching {
                if (program != 0) GLES30.glDeleteProgram(program)
                if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
                if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            }
            program = 0
            vbo = 0
            vao = 0
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                GLES30.glDeleteShader(s)
                throw IllegalStateException("Miro snow shader compile failed")
            }
            return s
        }

        private fun loc(name: String): Int = locs.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

        private fun floatBuffer(values: FloatArray): java.nio.FloatBuffer {
            val buf = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.put(values).position(0)
            return buf
        }
    }
}
