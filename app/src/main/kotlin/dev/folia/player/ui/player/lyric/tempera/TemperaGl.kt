package dev.folia.player.ui.player.lyric.tempera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import dev.folia.domain.lyrics.tempera.TemperaColorUtil
import dev.folia.player.ui.player.lyric.LyricPlaybackClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// ─── 颜色 ──────────────────────────────────────────────────────────────────

/** CSS 颜色解析与 ARGB 转换（对齐上游 `utils/colorMix.ts` + Pixi `Color` 的有效语义）。 */
object TemperaColors {

    /** 解析 `#rgb` / `#rrggbb` / `rgb(r,g,b)` / `rgba(r,g,b,a)`；不认识的颜色按白色处理。 */
    fun parse(color: String): FloatArray {
        val text = color.trim()
        if (text.isEmpty()) return floatArrayOf(1f, 1f, 1f, 1f)
        if (text.startsWith("#")) {
            val hex = text.substring(1)
            if (hex.length == 3 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                val r = hex.substring(0, 1).repeat(2).toInt(16)
                val g = hex.substring(1, 2).repeat(2).toInt(16)
                val b = hex.substring(2, 3).repeat(2).toInt(16)
                return floatArrayOf(r / 255f, g / 255f, b / 255f, 1f)
            }
            if (hex.length == 6 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                val r = hex.substring(0, 2).toInt(16)
                val g = hex.substring(2, 4).toInt(16)
                val b = hex.substring(4, 6).toInt(16)
                return floatArrayOf(r / 255f, g / 255f, b / 255f, 1f)
            }
            return floatArrayOf(1f, 1f, 1f, 1f)
        }
        val match = Regex("^rgba?\\(([^)]+)\\)$").matchEntire(text)
        if (match != null) {
            val parts = match.groupValues[1].split(',').map { it.trim().toFloatOrNull() }
            if (parts.size >= 3 && parts[0] != null && parts[1] != null && parts[2] != null) {
                val alpha = parts.getOrNull(3)?.coerceIn(0f, 1f) ?: 1f
                return floatArrayOf(
                    (parts[0]!! / 255f).coerceIn(0f, 1f),
                    (parts[1]!! / 255f).coerceIn(0f, 1f),
                    (parts[2]!! / 255f).coerceIn(0f, 1f),
                    alpha,
                )
            }
            return floatArrayOf(1f, 1f, 1f, 1f)
        }
        return floatArrayOf(1f, 1f, 1f, 1f)
    }

    /**
     * 上游 `toPixiColor`（`Color.setValue(color).toNumber()`）：RGB 24 位数值，
     * 字符串里的 alpha 在转成 number 时丢弃，绘制 alpha 由显式参数决定。
     */
    fun rgbOpaque(color: String): FloatArray {
        val c = parse(color)
        return floatArrayOf(c[0], c[1], c[2], 1f)
    }

    /** `0xAARRGGBB` → `#rrggbb`（透明通道丢弃，与凝彩调色板只认六位十六进制一致）。 */
    fun argbToHex(color: Long): String {
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        return "#${r.toString(16).padStart(2, '0')}${g.toString(16).padStart(2, '0')}${b.toString(16).padStart(2, '0')}"
    }

    fun fromColorInt(color: Int): String = argbToHex((color.toLong() and 0xFFFFFFFFL))
}

// ─── 2D 变换矩阵 ────────────────────────────────────────────────────────────

/** 2x3 仿射矩阵：`x' = a*x + c*y + tx`，`y' = b*x + d*y + ty`。 */
data class TemperaXf(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val tx: Double = 0.0,
    val ty: Double = 0.0,
) {
    fun mul(other: TemperaXf): TemperaXf = TemperaXf(
        a = a * other.a + c * other.b,
        b = b * other.a + d * other.b,
        c = a * other.c + c * other.d,
        d = b * other.c + d * other.d,
        tx = a * other.tx + c * other.ty + tx,
        ty = b * other.tx + d * other.ty + ty,
    )

    fun mapX(x: Double, y: Double): Double = a * x + c * y + tx
    fun mapY(x: Double, y: Double): Double = b * x + d * y + ty
    fun scaled(s: Double): TemperaXf = TemperaXf(a * s, b * s, c * s, d * s, tx * s, ty * s)

    companion object {
        val IDENTITY = TemperaXf()

        fun translate(x: Double, y: Double) = TemperaXf(tx = x, ty = y)
        fun scale(sx: Double, sy: Double) = TemperaXf(a = sx, d = sy)
        fun rotate(radians: Double): TemperaXf {
            val c = cos(radians)
            val s = sin(radians)
            return TemperaXf(a = c, b = s, c = -s, d = c)
        }

        /** 容器语义：pivot 为本地轴心，先平移 `-pivot`，再旋转/缩放，最后放到 `(x,y)`。 */
        fun node(x: Double, y: Double, pivotX: Double, pivotY: Double, rotation: Double, scaleX: Double, scaleY: Double): TemperaXf =
            translate(x, y)
                .mul(rotate(rotation))
                .mul(scale(scaleX, scaleY))
                .mul(translate(-pivotX, -pivotY))
    }
}

// ─── 着色器程序 ─────────────────────────────────────────────────────────────

class TemperaProgram(vertexSource: String, fragmentSource: String) {

    val handle: Int

    init {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        val log = GLES30.glGetProgramInfoLog(program)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            GLES30.glDeleteProgram(program)
            throw IllegalStateException("Tempera 着色器链接失败: $log")
        }
        handle = program
    }

    private val locations = HashMap<String, Int>()

    fun uniform(name: String): Int = locations.getOrPut(name) {
        GLES30.glGetUniformLocation(handle, name)
    }

    fun use() {
        GLES30.glUseProgram(handle)
    }

    fun release() {
        GLES30.glDeleteProgram(handle)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Tempera 着色器编译失败: $log\n$source")
        }
        return shader
    }
}

// ─── 离屏目标（颜色 + 可选模板） ──────────────────────────────────────────────

class TemperaTarget(val width: Int, val height: Int, withStencil: Boolean = true) {

    val texture: Int
    val framebuffer: Int
    private val stencilBuffer: Int

    init {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        texture = tex[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
        )
        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        framebuffer = fbo[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0,
        )
        var rb = 0
        if (withStencil) {
            val buffers = IntArray(1)
            GLES30.glGenRenderbuffers(1, buffers, 0)
            rb = buffers[0]
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH24_STENCIL8, width, height)
            GLES30.glFramebufferRenderbuffer(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_STENCIL_ATTACHMENT, GLES30.GL_RENDERBUFFER, rb,
            )
        }
        stencilBuffer = rb
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            release()
            throw IllegalStateException("TemperaTarget 不完整: ${width}x$height status=0x${Integer.toHexString(status)}")
        }
    }

    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, width, height)
    }

    fun clear(colorR: Float = 0f, colorG: Float = 0f, colorB: Float = 0f, colorA: Float = 0f) {
        bind()
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(colorR, colorG, colorB, colorA)
        GLES30.glStencilMask(0xFF)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT)
    }

    fun release() {
        if (stencilBuffer != 0) {
            GLES30.glDeleteRenderbuffers(1, intArrayOf(stencilBuffer), 0)
        }
        GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
    }
}

// ─── 全屏 pass ──────────────────────────────────────────────────────────────

/**
 * 全屏三角形 pass（GLES 3.0，`gl_VertexID`，无顶点缓冲）。
 * 着色器约定：`in vec2 vUv; out vec4 outColor;`，`vUv` 与输出纹理同向（GL 底左原点）。
 * 输入纹理采样由调用方在 `setUniforms` 之外通过固定 `uTexture`（以及额外 sampler）绑定。
 */
class TemperaFullscreenProgram(fragmentShader: String) {

    private val program = TemperaProgram(FS_VERTEX, fragmentShader)

    fun uniform(name: String): Int = program.uniform(name)

    fun draw(before: (TemperaProgram) -> Unit = {}, blend: Boolean = false) {
        program.use()
        before(program)
        if (blend) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    fun release() = program.release()

    companion object {
        const val FS_VERTEX = """#version 300 es
out vec2 vUv;
void main() {
    float x = gl_VertexID == 1 ? 2.0 : 0.0;
    float y = gl_VertexID == 2 ? 2.0 : 0.0;
    vec2 p = vec2(x, y);
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""
    }
}

// ─── 图形/文字批处理 ─────────────────────────────────────────────────────────

/**
 * 通用 2D 三角形批（实色 / 渐变 / 文字图集 / 纹理混色）。
 * 所有顶点坐标已是离屏目标像素坐标（左上原点），上传前翻成 NDC。
 */
class TemperaFillBatch(private val maxVertices: Int = 32768) {

    private val program = TemperaProgram(VERTEX, FRAGMENT)
    private val vao: Int
    private val vbo: Int
    private val data = FloatArray(maxVertices * STRIDE)
    private val buffer: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var vertexCount = 0
    private var targetWidth = 1
    private var targetHeight = 1
    private var mode = 0
    private var currentTexture = 0
    private var gradActive = false
    private val currentStops = FloatArray(16) { 1f }
    private val stopsUniform = IntArray(16)

    init {
        val arrays = IntArray(1)
        GLES30.glGenVertexArrays(1, arrays, 0)
        vao = arrays[0]
        val buffers = IntArray(1)
        GLES30.glGenBuffers(1, buffers, 0)
        vbo = buffers[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val strideBytes = STRIDE * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, strideBytes, 8)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, strideBytes, 16)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun begin(width: Int, height: Int) {
        targetWidth = max(1, width)
        targetHeight = max(1, height)
        vertexCount = 0
        mode = 0
        currentTexture = 0
        gradActive = false
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glColorMask(true, true, true, true)
    }

    fun end() {
        flush()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
    }

    fun solid(r: Float, g: Float, b: Float, a: Float) {
        val nextMode = 0
        val nextGrad = false
        if (mode != nextMode || gradActive != nextGrad) flush()
        mode = nextMode
        gradActive = nextGrad
        // 颜色打包在顶点里，批内可混色；只有 mode/纹理变化需要 flush。
        pendingColor[0] = r; pendingColor[1] = g; pendingColor[2] = b; pendingColor[3] = a
    }

    fun gradient(stops: FloatArray, r: Float, g: Float, b: Float, a: Float) {
        if (mode != 0 || !gradActive || !currentStops.contentEquals(stops)) flush()
        mode = 0
        gradActive = true
        stops.copyInto(currentStops)
        pendingColor[0] = r; pendingColor[1] = g; pendingColor[2] = b; pendingColor[3] = a
    }

    fun glyphTexture(texture: Int, r: Float, g: Float, b: Float, a: Float) {
        if (mode != 1 || currentTexture != texture) flush()
        mode = 1
        currentTexture = texture
        gradActive = false
        pendingColor[0] = r; pendingColor[1] = g; pendingColor[2] = b; pendingColor[3] = a
    }

    fun imageTexture(texture: Int, alpha: Float) {
        if (mode != 2 || currentTexture != texture) flush()
        mode = 2
        currentTexture = texture
        gradActive = false
        pendingColor[0] = 1f; pendingColor[1] = 1f; pendingColor[2] = 1f; pendingColor[3] = alpha
    }

    private val pendingColor = floatArrayOf(1f, 1f, 1f, 1f)

    fun vertex(x: Float, y: Float, u: Float, v: Float, grad: Float) {
        if (vertexCount >= maxVertices) flush()
        var cursor = vertexCount * STRIDE
        data[cursor++] = x
        data[cursor++] = y
        data[cursor++] = u
        data[cursor++] = v
        data[cursor++] = pendingColor[0]
        data[cursor++] = pendingColor[1]
        data[cursor++] = pendingColor[2]
        data[cursor++] = pendingColor[3]
        data[cursor] = grad
        vertexCount += 1
    }

    fun flush() {
        if (vertexCount == 0) return
        program.use()
        buffer.clear()
        buffer.put(data, 0, vertexCount * STRIDE)
        buffer.flip()
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * STRIDE * 4, buffer)
        GLES30.glUniform2f(program.uniform("uViewport"), targetWidth.toFloat(), targetHeight.toFloat())
        GLES30.glUniform1i(program.uniform("uMode"), mode)
        GLES30.glUniform1i(program.uniform("uTex"), 0)
        if (mode != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, currentTexture)
        }
        if (gradActive) {
            // 数组 uniform 的位置按首元素取一次，再连续上传 16 个 float。
            stopsUniform[0] = program.uniform("uStops[0]")
            GLES30.glUniform4fv(stopsUniform[0], 4, currentStops, 0)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        vertexCount = 0
    }

    fun release() {
        program.release()
        GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }

    private companion object {
        const val STRIDE = 9

        const val VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
layout(location = 3) in float aGrad;
uniform vec2 uViewport;
out vec2 vUv;
out vec4 vColor;
out float vGrad;
void main() {
    vUv = aUv;
    vColor = aColor;
    vGrad = aGrad;
    vec2 ndc = vec2(aPos.x / uViewport.x * 2.0 - 1.0, 1.0 - aPos.y / uViewport.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
}
"""

        const val FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
in vec4 vColor;
in float vGrad;
uniform int uMode;
uniform sampler2D uTex;
uniform vec4 uStops[4];
out vec4 outColor;
void main() {
    vec4 c;
    if (uMode == 0) {
        if (vGrad >= 0.0) {
            float t = clamp(vGrad, 0.0, 1.0) * 3.0;
            int i = int(floor(t));
            float f = fract(t);
            vec3 g = mix(uStops[i].rgb, uStops[min(i + 1, 3)].rgb, f);
            c = vec4(g, vColor.a);
        } else {
            c = vColor;
        }
    } else if (uMode == 1) {
        float a = texture(uTex, vUv).a;
        c = vec4(vColor.rgb, vColor.a * a);
    } else {
        // 图片/烘焙纹理已按预乘上传或渲染：只乘顶点 alpha，不再二次乘 alpha。
        vec4 s = texture(uTex, vUv);
        outColor = vec4(s.rgb * vColor.a, s.a * vColor.a);
        return;
    }
    c.rgb *= c.a;
    outColor = c;
}
"""
    }
}

// ─── 纹理上传/工具 ──────────────────────────────────────────────────────────

object TemperaGlUtil {

    fun createTextureFromBitmap(bitmap: Bitmap): Int {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        val texture = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texture
    }

    fun createTextureFromArgb(pixels: IntArray, width: Int, height: Int, repeat: Boolean = false): Int {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        val texture = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        val buffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        for (pixel in pixels) {
            buffer.put((pixel and 0xFF).toByte()) // B
            buffer.put(((pixel ushr 8) and 0xFF).toByte()) // G
            buffer.put(((pixel ushr 16) and 0xFF).toByte()) // R
            buffer.put(((pixel ushr 24) and 0xFF).toByte()) // A
        }
        buffer.position(0)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texture
    }

    fun deleteTexture(texture: Int) {
        if (texture != 0) GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
    }
}

// ─── 文字图集 ────────────────────────────────────────────────────────────────

/**
 * 白色字形图集（着色时用顶点色乘出颜色/alpha）。
 * 图集满时清空重投；调用方在 clear 前先 flush 当前批，避免未提交的 UV 失效。
 */
class TemperaGlyphAtlas(private val renderScale: Float) {

    data class Glyph(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        val widthLogical: Float,
        val heightLogical: Float,
    )

    private val atlas = dev.folia.gl.GlTextAtlas(2048, 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        textAlign = Paint.Align.LEFT
        color = Color.WHITE
    }
    var texture: Int = 0
        private set
    private var flushedOnClear: (() -> Unit)? = null

    fun create() {
        atlas.create()
        texture = atlas.texture
    }

    fun setOnClearFlush(callback: () -> Unit) {
        flushedOnClear = callback
    }

    /** 逻辑字号下的行高（字体度量：descent - ascent）。 */
    fun lineHeight(fontSize: Double, typeface: Typeface): Float {
        paint.typeface = typeface
        paint.textSize = fontSize.toFloat()
        val fm = paint.fontMetrics
        return fm.descent - fm.ascent
    }

    fun measureWidth(text: String, fontSize: Double, typeface: Typeface): Float {
        paint.typeface = typeface
        paint.textSize = fontSize.toFloat()
        return paint.measureText(text)
    }

    /** 在给定逻辑字号下折行（按词/CJK 字符贪心，宽度用 Paint.measureText）。 */
    fun wrapLines(text: String, fontSize: Double, maxWidth: Double, typeface: Typeface): List<String> {
        if (text.isEmpty()) return listOf("")
        paint.typeface = typeface
        paint.textSize = fontSize.toFloat()
        val lines = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            if (paragraph.isEmpty()) {
                lines += ""
                continue
            }
            val builder = StringBuilder()
            var index = 0
            while (index < paragraph.length) {
                val cp = paragraph.codePointAt(index)
                val count = Character.charCount(cp)
                val char = paragraph.substring(index, index + count)
                val candidate = builder.toString() + char
                if (builder.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                    lines += builder.toString().trimEnd()
                    builder.setLength(0)
                    if (char == " ") {
                        index += count
                        continue
                    }
                }
                builder.append(char)
                index += count
            }
            lines += builder.toString()
        }
        return lines.ifEmpty { listOf("") }
    }

    /**
     * 取单个字形（可为多字符文本，例如水印整词）：返回图集 UV 与逻辑宽高。
     * [flushBeforeClear] 在图集满需要清空前调用，避免未提交的顶点引用已清空的图集。
     */
    fun obtain(
        text: String,
        fontSizeLogical: Double,
        typeface: Typeface,
        flushBeforeClear: () -> Unit,
    ): Glyph? {
        if (text.isEmpty()) return null
        val px = max(1f, (fontSizeLogical * renderScale).toFloat())
        val key = "${System.identityHashCode(typeface)}|${px}|$text"
        paint.typeface = typeface
        paint.textSize = px
        val fm = paint.fontMetrics
        val widthPx = max(1, floor(paint.measureText(text)).toInt() + 2)
        val heightPx = max(1, floor(fm.descent - fm.ascent).toInt() + 2)
        val baseline = -fm.ascent + 1f
        fun attempt(): dev.folia.gl.GlTextAtlas.Entry? = atlas.obtain(key, widthPx, heightPx) { canvas, _ ->
            canvas.drawText(text, 1f, baseline, paint)
        }
        var entry = attempt()
        if (entry == null) {
            // 图集满：先让调用方把已排队的顶点送进 GPU，再清空重投。
            flushBeforeClear()
            atlas.clear()
            texture = atlas.texture
            entry = attempt()
            if (entry == null) return null
        }
        return Glyph(
            u0 = entry.u0,
            v0 = entry.v0,
            u1 = entry.u1,
            v1 = entry.v1,
            widthLogical = entry.widthPx / renderScale,
            heightLogical = entry.heightPx / renderScale,
        )
    }

    fun clear() {
        atlas.clear()
        texture = atlas.texture
    }

    fun release() {
        atlas.release()
        texture = 0
    }
}
