package dev.folia.gl

import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 通用精灵 / 几何批：把大量带纹理的四边形、纯色三角形、粗线段合成一次 draw call。
 *
 * 与 [GlSpriteBatch] 的区别：
 *  - 支持在**加色**与**预乘**两种混合之间切换（切时自动 flush）；
 *  - 支持纯色几何（三角形、多边形、圆、粗线、圆角矩形），用于线稿、爆闪十字、色块；
 *  - 支持整层不透明度（转场淡出时逐顶点乘进去）。
 *
 * 顶点布局与 [GlSpriteBatch] 相同：`x, y, u, v, r, g, b, a`。
 * 坐标是像素、左上原点、y 向下。必须在 GL 线程使用。
 */
class GlFlexBatch(private val maxQuads: Int = 4096) {

    private val program: Int
    private val mvpLoc: Int
    private val texLoc: Int
    private val mvp = FloatArray(16)

    private val vertices = FloatArray(maxQuads * 6 * 8)
    private val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var count = 0
    private var texture = 0
    private var additive = false
    private var drawing = false
    private var released = false

    // 每次 quad/line 都 new doubleArrayOf/DoubleArray 会让逐帧绘制成千上万个短命数组，
    // 换行/转场时集中触发 GC 抖动。GL 线程单线程调用，这里复用固定暂存区。
    private val scratchPx = DoubleArray(4)
    private val scratchPy = DoubleArray(4)

    /** 整层不透明度：逐顶点乘进 alpha，不改变混合模式，也不额外 flush。 */
    var alpha: Float = 1f

    var whiteTexture: Int = 0
        private set

    init {
        program = buildProgram(VS, FS)
        mvpLoc = GLES20.glGetUniformLocation(program, "uMvp")
        texLoc = GLES20.glGetUniformLocation(program, "uTex")
        whiteTexture = makeWhite()
    }

    /**
     * 开始一帧。
     *
     * [affine] 是可选的二维世界变换 `[a, b, c, d, tx, ty]`（列主序的 2×3）：
     * `x' = a*x + c*y + tx`，`y' = b*x + d*y + ty`。绘光的镜头变换就挂在这里，
     * 这样字、线稿、浮尘、爆闪、散景与光场用的是同一个相机，而不是只有光在动。
     */
    fun begin(width: Int, height: Int, affine: FloatArray? = null) {
        check(!released) { "GlFlexBatch 已释放" }
        drawing = true
        count = 0
        texture = 0
        additive = false
        alpha = 1f
        buffer.clear()
        if (affine == null) {
            ortho(width.toFloat(), height.toFloat(), mvp)
        } else {
            orthoAffine(width.toFloat(), height.toFloat(), affine, mvp)
        }
    }

    fun end() {
        if (!drawing) return
        flush()
        drawing = false
    }

    /** 把已攒下的顶点立刻交给 GL，保持 [drawing]；切换渲染目标前后必须调用。 */
    fun flushNow() {
        if (!drawing) return
        flush()
    }

    /** 切换混合模式：加色的光效与普通的字、色块分开画。 */
    fun blend(add: Boolean) {
        if (additive == add) return
        flush()
        additive = add
    }

    val isAdditive: Boolean get() = additive

    fun quad(
        textureId: Int,
        cx: Double,
        cy: Double,
        halfW: Double,
        halfH: Double,
        rotation: Double = 0.0,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
        r: Float = 1f,
        g: Float = 1f,
        b: Float = 1f,
        a: Float = 1f,
    ) {
        if (halfW <= 0.0 || halfH <= 0.0 || a <= 0.002f) return
        val c = cos(rotation)
        val s = sin(rotation)
        val wc = halfW * c
        val ws = halfW * s
        val hc = halfH * c
        val hs = halfH * s
        scratchPx[0] = cx - wc + hs
        scratchPy[0] = cy - ws - hc
        scratchPx[1] = cx + wc + hs
        scratchPy[1] = cy + ws - hc
        scratchPx[2] = cx + wc - hs
        scratchPy[2] = cy + ws + hc
        scratchPx[3] = cx - wc - hs
        scratchPy[3] = cy - ws + hc
        emitQuad(textureId, scratchPx, scratchPy, u0, v0, u1, v1, r, g, b, a)
    }

    /** 四个角已经变换到屏幕坐标的四边形（左上、右上、右下、左下）。 */
    fun quadPoints(
        textureId: Int,
        xs: DoubleArray,
        ys: DoubleArray,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        if (a <= 0.002f) return
        emitQuad(textureId, xs, ys, u0, v0, u1, v1, r, g, b, a)
    }

    /** 纯色三角形（色块、装饰件的多边形）。 */
    fun triangle(
        x0: Double, y0: Double,
        x1: Double, y1: Double,
        x2: Double, y2: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (a <= 0.002f) return
        ensureWhite()
        if (count + 3 > maxQuads * 6) flush()
        push(x0, y0, r, g, b, a)
        push(x1, y1, r, g, b, a)
        push(x2, y2, r, g, b, a)
    }

    /** 凸（或星形）多边形：以重心为扇心。 */
    fun poly(
        xs: DoubleArray, ys: DoubleArray,
        r: Float, g: Float, b: Float, a: Float,
        count: Int = xs.size,
    ) {
        if (count < 3 || a <= 0.002f) return
        ensureWhite()
        var cx = 0.0
        var cy = 0.0
        for (i in 0 until count) {
            cx += xs[i]
            cy += ys[i]
        }
        cx /= count
        cy /= count
        ensureWhite()
        for (i in 0 until count) {
            val j = (i + 1) % count
            if (count + 3 > maxQuads * 6) flush()
            push(cx, cy, r, g, b, a)
            push(xs[i], ys[i], r, g, b, a)
            push(xs[j], ys[j], r, g, b, a)
        }
    }

    /** 实心圆。 */
    fun circle(cx: Double, cy: Double, radius: Double, r: Float, g: Float, b: Float, a: Float, segments: Int = 24) {
        if (radius <= 0.0 || a <= 0.002f) return
        ensureWhite()
        for (i in 0 until segments) {
            val a0 = i.toDouble() / segments * Math.PI * 2
            val a1 = (i + 1).toDouble() / segments * Math.PI * 2
            if (count + 3 > maxQuads * 6) flush()
            push(cx, cy, r, g, b, a)
            push(cx + cos(a0) * radius, cy + sin(a0) * radius, r, g, b, a)
            push(cx + cos(a1) * radius, cy + sin(a1) * radius, r, g, b, a)
        }
    }

    /** 圆角矩形（半径按像素）。 */
    fun roundRect(
        cx: Double, cy: Double, halfW: Double, halfH: Double, radius: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val rad = max(0.0, min(radius, min(halfW, halfH)))
        if (rad <= 0.01) {
            emitSolidRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, r, g, b, a)
            return
        }
        // 十字填充 + 四角圆弧；不再每次 roundRect 都分配 doubleArrayOf/arrayOf 临时数组。
        emitSolidRect(cx - halfW + rad, cy - halfH, cx + halfW - rad, cy + halfH, r, g, b, a)
        emitSolidRect(cx - halfW, cy - halfH + rad, cx + halfW, cy + halfH - rad, r, g, b, a)
        ensureWhite()
        val corners = arrayOf(
            doubleArrayOf(cx - halfW + rad, cy - halfH + rad, Math.PI, Math.PI * 1.5),
            doubleArrayOf(cx + halfW - rad, cy - halfH + rad, Math.PI * 1.5, Math.PI * 2),
            doubleArrayOf(cx + halfW - rad, cy + halfH - rad, 0.0, Math.PI * 0.5),
            doubleArrayOf(cx - halfW + rad, cy + halfH - rad, Math.PI * 0.5, Math.PI),
        )
        for (corner in corners) {
            val ox = corner[0]
            val oy = corner[1]
            val from = corner[2]
            val to = corner[3]
            val steps = 4
            for (i in 0 until steps) {
                val a0 = from + (to - from) * i / steps
                val a1 = from + (to - from) * (i + 1) / steps
                if (count + 3 > maxQuads * 6) flush()
                push(ox, oy, r, g, b, a)
                push(ox + cos(a0) * rad, oy + sin(a0) * rad, r, g, b, a)
                push(ox + cos(a1) * rad, oy + sin(a1) * rad, r, g, b, a)
            }
        }
    }

    /** 粗线段。直接写两个三角形，避免 line→poly→triangle 的数组分配与额外三角化。 */
    fun line(
        x0: Double, y0: Double, x1: Double, y1: Double, thickness: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (a <= 0.002f) return
        val dx = x1 - x0
        val dy = y1 - y0
        val len = Math.hypot(dx, dy)
        if (len < 0.01 || thickness <= 0.01) return
        val nx = -dy / len * thickness / 2
        val ny = dx / len * thickness / 2
        val ax = x0 + nx; val ay = y0 + ny
        val bx = x1 + nx; val by = y1 + ny
        val cx = x1 - nx; val cy = y1 - ny
        val dx2 = x0 - nx; val dy2 = y0 - ny
        ensureWhite()
        if (count + 6 > maxQuads * 6) flush()
        push(ax, ay, r, g, b, a)
        push(bx, by, r, g, b, a)
        push(dx2, dy2, r, g, b, a)
        push(bx, by, r, g, b, a)
        push(cx, cy, r, g, b, a)
        push(dx2, dy2, r, g, b, a)
    }

    private fun emitSolidRect(x0: Double, y0: Double, x1: Double, y1: Double, r: Float, g: Float, b: Float, a: Float) {
        if (x1 <= x0 || y1 <= y0 || a <= 0.002f) return
        ensureWhite()
        if (count + 6 > maxQuads * 6) flush()
        push(x0, y0, r, g, b, a)
        push(x1, y0, r, g, b, a)
        push(x0, y1, r, g, b, a)
        push(x1, y0, r, g, b, a)
        push(x1, y1, r, g, b, a)
        push(x0, y1, r, g, b, a)
    }

    fun release() {
        if (released) return
        released = true
        GLES20.glDeleteProgram(program)
        if (whiteTexture != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(whiteTexture), 0)
            whiteTexture = 0
        }
    }

    private fun ensureWhite() {
        if (texture != whiteTexture) {
            flush()
            texture = whiteTexture
        }
    }

    private fun push(x: Double, y: Double, r: Float, g: Float, b: Float, a: Float) {
        push(x, y, 0f, 0f, r, g, b, a)
    }

    private fun push(x: Double, y: Double, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        if (count + 6 > maxQuads * 6) flush()
        val layer = alpha
        var cursor = count * 8
        vertices[cursor++] = x.toFloat()
        vertices[cursor++] = y.toFloat()
        vertices[cursor++] = u
        vertices[cursor++] = v
        vertices[cursor++] = r
        vertices[cursor++] = g
        vertices[cursor++] = b
        vertices[cursor++] = if (layer >= 1f) a else a * layer
        count += 1
    }

    private fun emitQuad(
        textureId: Int,
        xs: DoubleArray,
        ys: DoubleArray,
        u0: Float, v0: Float, u1: Float, v1: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (textureId != texture) {
            flush()
            texture = textureId
        }
        if (count + 6 > maxQuads * 6) flush()
        push(xs[0], ys[0], u0, v0, r, g, b, a)
        push(xs[1], ys[1], u1, v0, r, g, b, a)
        push(xs[3], ys[3], u0, v1, r, g, b, a)
        push(xs[1], ys[1], u1, v0, r, g, b, a)
        push(xs[2], ys[2], u1, v1, r, g, b, a)
        push(xs[3], ys[3], u0, v1, r, g, b, a)
    }

    private fun flush() {
        if (count == 0) return
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(mvpLoc, 1, false, mvp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(texLoc, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        if (additive) {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        } else {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        buffer.clear()
        buffer.put(vertices, 0, count * 8)
        buffer.flip()

        GLES20.glEnableVertexAttribArray(0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glEnableVertexAttribArray(2)
        val stride = 8 * 4
        // 顶点在客户端内存里：必须确保没有 VAO、没有 ARRAY_BUFFER 绑定，
        // 否则 glVertexAttribPointer 的指针会被解释成某个 VBO 内的字节偏移。
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        buffer.position(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(2)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(4)
        GLES20.glVertexAttribPointer(2, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glDisableVertexAttribArray(1)
        GLES20.glDisableVertexAttribArray(2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        count = 0
    }

    private fun makeWhite(): Int {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        pixel.put(byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        pixel.flip()
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return tex[0]
    }

    private companion object {
        /** `投影(ortho) × 二维仿射`，一步算出最终 MVP。 */
        fun orthoAffine(width: Float, height: Float, affine: FloatArray, out: FloatArray) {
            val w = if (width > 0) width else 1f
            val h = if (height > 0) height else 1f
            val a = affine[0]
            val b = affine[1]
            val c = affine[2]
            val d = affine[3]
            val tx = affine[4]
            val ty = affine[5]
            out.fill(0f)
            out[0] = 2f / w * a
            out[1] = -2f / h * b
            out[4] = 2f / w * c
            out[5] = -2f / h * d
            out[10] = 1f
            out[12] = 2f / w * tx - 1f
            out[13] = -2f / h * ty + 1f
            out[15] = 1f
        }

        fun ortho(width: Float, height: Float, out: FloatArray) {
            val w = if (width > 0) width else 1f
            val h = if (height > 0) height else 1f
            out.fill(0f)
            out[0] = 2f / w
            out[5] = -2f / h
            out[10] = 1f
            out[12] = -1f
            out[13] = 1f
            out[15] = 1f
        }

        const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
uniform mat4 uMvp;
out vec2 vUv;
out vec4 vColor;
void main() {
    vUv = aUv;
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 0.0, 1.0);
}
"""

        const val FS = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vColor;
uniform sampler2D uTex;
out vec4 outColor;
void main() {
    // 纹理是预乘的（Bitmap / 字形图集都由 Canvas 画出），顶点色再乘一次 alpha：
    // 输出必须保持预乘，否则半透明的字、暗场底与整层淡出会亮成一块实心色。
    vec4 c = texture(uTex, vUv);
    outColor = vec4(c.rgb * vColor.rgb * vColor.a, c.a * vColor.a);
}
"""

        fun buildProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] != GLES20.GL_TRUE) {
                val log = GLES20.glGetProgramInfoLog(p)
                GLES20.glDeleteProgram(p)
                throw IllegalStateException("GlFlexBatch program link failed: $log")
            }
            GLES20.glDeleteShader(v)
            GLES20.glDeleteShader(f)
            return p
        }

        fun compile(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] != GLES20.GL_TRUE) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw IllegalStateException("GlFlexBatch shader compile failed: $log")
            }
            return shader
        }
    }
}
