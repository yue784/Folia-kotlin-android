package dev.folia.player.ui.player.lyric.hanabi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLUtils
import dev.folia.gl.GlTextAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 二维仿射：x' = a·x + c·y + e，y' = b·x + d·y + f。
 *
 * 花火的场景是一层层嵌套的变换（镜头 → 世界旋转 → 上升 → 镜头反向转 → 镜头容器），
 * 在 CPU 侧合成一个矩阵后再画，等价于上游 Pixi 的容器树，但只有一次矩阵乘。
 */
class HanabiMatrix(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val e: Double = 0.0,
    val f: Double = 0.0,
) {
    fun applyX(x: Double, y: Double) = a * x + c * y + e

    fun applyY(x: Double, y: Double) = b * x + d * y + f

    /** 先应用 this，再应用 [outer]。 */
    fun then(outer: HanabiMatrix): HanabiMatrix = HanabiMatrix(
        a = outer.a * a + outer.c * b,
        b = outer.b * a + outer.d * b,
        c = outer.a * c + outer.c * d,
        d = outer.b * c + outer.d * d,
        e = outer.a * e + outer.c * f + outer.e,
        f = outer.b * e + outer.d * f + outer.f,
    )

    /** 旋转角（只对等比缩放 + 旋转的矩阵成立）。 */
    val rotation: Double get() = Math.atan2(b, a)
    val scale: Double get() = Math.hypot(a, b)

    companion object {
        fun translate(tx: Double, ty: Double) = HanabiMatrix(e = tx, f = ty)

        fun rotate(angle: Double): HanabiMatrix {
            val c = cos(angle)
            val s = sin(angle)
            return HanabiMatrix(a = c, b = s, c = -s, d = c)
        }

        fun scale(s: Double) = HanabiMatrix(a = s, d = s)

        /**
         * 绕 (px, py) 缩放 [s]、旋转 [angle]，最后把 pivot 挪到 (tx, ty)。
         *
         * 与 Pixi 的 pivot / scale / rotation / position 同一套语义：
         *     p′ = T(tx, ty) · R(angle) · S(s) · T(−px, −py) · p
         *
         * [then] 的语义是「先应用 this，再应用 outer」，所以必须**先减 pivot**。
         * 反过来写成 `translate(tx, ty).then(rotate).then(scale).then(translate(-px, -py))`
         * 会让 −pivot 在最后才加回，等于把 2·pivot 当位移吃进缩放与旋转里：
         * 绕中心转 10° 就偏移几百像素，整块内容被甩出屏幕——花火「有的段落只剩背景、
         * 位置全错」就是这一处。
         */
        fun about(px: Double, py: Double, s: Double, angle: Double, tx: Double, ty: Double): HanabiMatrix =
            translate(-px, -py).then(scale(s)).then(rotate(angle)).then(translate(tx, ty))
    }
}

/**
 * 花火的精灵批：带纹理的 quad 与纯色三角形走同一个着色器（纯色用 1×1 白纹理）。
 *
 * 顶点布局与 [dev.folia.gl.GlSpriteBatch] 相同（pos.xy / uv.xy / rgba），但多了两个能力：
 *  - 任意四边形（错切、梯形、半字）由调用方给四个角；
 *  - 正常 / 加色两种混合模式之间切换时自动 flush。
 */
class HanabiBatch(private val maxQuads: Int = 4096) {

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

    /**
     * 整层不透明度：段落转场时整个单元一起淡出，逐个顶点乘进去。
     * 只影响顶点色，不改变混合模式，也不额外 flush。
     */
    var alpha: Float = 1f

    /**
     * 本次 [resetFrame] 以来真正交给 GL 的顶点数。
     *
     * 一帧里会有多次 [begin]/[end]（每个段落场景、片尾卡、画框各一次），所以这个计数
     * 不随 [begin] 清零，由渲染器在一帧开始时调用 [resetFrame]。
     *
     * 诊断用：程序在、时间也在段落里，这个值却一直是 0，说明整条绘制链什么都没提交，
     * 与「画了但在屏外」是两种完全不同的故障。
     */
    var submitted: Int = 0
        private set

    /** 一帧开始：清空 [submitted] 计数。 */
    fun resetFrame() {
        submitted = 0
    }

    var whiteTexture: Int = 0
        private set

    init {
        program = buildProgram(VS, FS)
        mvpLoc = GLES20.glGetUniformLocation(program, "uMvp")
        texLoc = GLES20.glGetUniformLocation(program, "uTex")
        whiteTexture = makeWhite()
    }

    fun begin(width: Int, height: Int) {
        check(!released) { "HanabiBatch 已释放" }
        drawing = true
        count = 0
        texture = 0
        additive = false
        alpha = 1f
        buffer.clear()
        ortho(width.toFloat(), height.toFloat(), mvp)
    }

    fun end() {
        if (!drawing) return
        flush()
        drawing = false
    }

    /**
     * 把已经攒下的顶点立刻交给 GL，但保持 [drawing] 状态。
     *
     * 切换渲染目标（离屏辉光层）前后必须调用：顶点是在 flush 时按「当前绑定的 FBO」画的，
     * 攒着不交就会整批画到刚绑上去的那张离屏纹理里。
     */
    fun flushNow() {
        if (!drawing) return
        flush()
    }

    /** 切换混合模式：加色的烟花 / 星光与普通的字、色块分开画。 */
    fun blend(add: Boolean) {
        if (additive == add) return
        flush()
        additive = add
    }

    fun quad(
        textureId: Int,
        cx: Double,
        cy: Double,
        halfW: Double,
        halfH: Double,
        rotation: Double,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
        r: Float = 1f,
        g: Float = 1f,
        b: Float = 1f,
        a: Float = 1f,
    ) {
        if (halfW <= 0 || halfH <= 0 || a <= 0.002f) return
        val c = cos(rotation)
        val s = sin(rotation)
        val hw = halfW
        val hh = halfH
        val lx = doubleArrayOf(-hw, hw, hw, -hw)
        val ly = doubleArrayOf(-hh, -hh, hh, hh)
        val px = DoubleArray(4)
        val py = DoubleArray(4)
        for (i in 0..3) {
            px[i] = cx + lx[i] * c - ly[i] * s
            py[i] = cy + lx[i] * s + ly[i] * c
        }
        emitQuad(textureId, px, py, u0, v0, u1, v1, r, g, b, a)
    }

    /** 已变换到屏幕坐标的四边形（左上、右上、右下、左下）。 */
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

    /**
     * 带纹理的凸多边形（扇形三角化，顶点各带 UV）。
     *
     * wipe 的多边形蒙版把字格裁成非矩形凸多边形，普通 [quadPoints] 画不出来；
     * 这里按顶点保留 UV，字形不会被拉伸。
     */
    fun texturedPoly(
        textureId: Int,
        xs: DoubleArray,
        ys: DoubleArray,
        us: FloatArray,
        vs: FloatArray,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        val n = xs.size
        if (n < 3 || a <= 0.002f) return
        if (textureId != texture) {
            flush()
            texture = textureId
        }
        for (i in 1 until n - 1) {
            push(xs[0], ys[0], us[0], vs[0], r, g, b, a)
            push(xs[i], ys[i], us[i], vs[i], r, g, b, a)
            push(xs[i + 1], ys[i + 1], us[i + 1], vs[i + 1], r, g, b, a)
        }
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
        push(x0, y0, 0f, 0f, r, g, b, a)
        push(x1, y1, 0f, 0f, r, g, b, a)
        push(x2, y2, 0f, 0f, r, g, b, a)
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
        for (i in 0 until count) {
            val j = (i + 1) % count
            triangle(cx, cy, xs[i], ys[i], xs[j], ys[j], r, g, b, a)
        }
    }

    /** 实心圆（色块、装饰件）。 */
    fun circle(cx: Double, cy: Double, radius: Double, r: Float, g: Float, b: Float, a: Float, segments: Int = 24) {
        if (radius <= 0) return
        ensureWhite()
        for (i in 0 until segments) {
            val a0 = i.toDouble() / segments * Math.PI * 2
            val a1 = (i + 1).toDouble() / segments * Math.PI * 2
            triangle(
                cx, cy,
                cx + cos(a0) * radius, cy + sin(a0) * radius,
                cx + cos(a1) * radius, cy + sin(a1) * radius,
                r, g, b, a,
            )
        }
    }

    /** 圆角矩形（圆角半径按像素给）。 */
    fun roundRect(
        cx: Double, cy: Double, halfW: Double, halfH: Double, radius: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val rad = max(0.0, minOf(radius, halfW, halfH))
        if (rad <= 0.01) {
            val xs = doubleArrayOf(cx - halfW, cx + halfW, cx + halfW, cx - halfW)
            val ys = doubleArrayOf(cy - halfH, cy - halfH, cy + halfH, cy + halfH)
            poly(xs, ys, r, g, b, a)
            return
        }
        // 中间十字 + 四个角的扇形。
        val xs = doubleArrayOf(cx - halfW + rad, cx + halfW - rad, cx + halfW - rad, cx - halfW + rad)
        val ys = doubleArrayOf(cy - halfH, cy - halfH, cy + halfH, cy + halfH)
        poly(xs, ys, r, g, b, a)
        val xs2 = doubleArrayOf(cx - halfW, cx + halfW, cx + halfW, cx - halfW)
        val ys2 = doubleArrayOf(cy - halfH + rad, cy - halfH + rad, cy + halfH - rad, cy + halfH - rad)
        poly(xs2, ys2, r, g, b, a)
        val corners = arrayOf(
            doubleArrayOf(cx - halfW + rad, cy - halfH + rad, Math.PI, Math.PI * 1.5),
            doubleArrayOf(cx + halfW - rad, cy - halfH + rad, Math.PI * 1.5, Math.PI * 2),
            doubleArrayOf(cx + halfW - rad, cy + halfH - rad, 0.0, Math.PI * 0.5),
            doubleArrayOf(cx - halfW + rad, cy + halfH - rad, Math.PI * 0.5, Math.PI),
        )
        ensureWhite()
        for (corner in corners) {
            val ox = corner[0]
            val oy = corner[1]
            val from = corner[2]
            val to = corner[3]
            val steps = 4
            for (i in 0 until steps) {
                val a0 = from + (to - from) * i / steps
                val a1 = from + (to - from) * (i + 1) / steps
                triangle(ox, oy, ox + cos(a0) * rad, oy + sin(a0) * rad, ox + cos(a1) * rad, oy + sin(a1) * rad, r, g, b, a)
            }
        }
    }

    /** 粗线段（装饰件的线、下划线、outline 框）。 */
    fun line(
        x0: Double, y0: Double, x1: Double, y1: Double, thickness: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = Math.hypot(dx, dy)
        if (len < 0.01 || thickness <= 0.01) return
        val nx = -dy / len * thickness / 2
        val ny = dx / len * thickness / 2
        val xs = doubleArrayOf(x0 + nx, x1 + nx, x1 - nx, x0 - nx)
        val ys = doubleArrayOf(y0 + ny, y1 + ny, y1 - ny, y0 - ny)
        poly(xs, ys, r, g, b, a)
    }

    fun release() {
        if (released) return
        released = true
        GLES20.glDeleteProgram(program)
        GLES20.glDeleteTextures(1, intArrayOf(whiteTexture), 0)
        whiteTexture = 0
    }

    /** 当前是否处于加色混合（装饰件按需要切）。 */
    val isAdditive: Boolean get() = additive

    private fun ensureWhite() {
        if (texture != whiteTexture) {
            flush()
            texture = whiteTexture
        }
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
        // 0=左上 1=右上 2=右下 3=左下 → 两个三角形。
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
        // 这个批的顶点在客户端内存里，前提是「没有 VAO、没有 ARRAY_BUFFER 绑定」。
        // GLES 会把 glVertexAttribPointer 的指针解释成当前 VBO 内的字节偏移，别人（天空、
        // 离屏通道）留下的绑定会让这里读到完全无关的数据——所以每次提交都自己把状态摆正，
        // 不依赖调用方。缺了这两行，顶点数照常提交，屏幕上却一个三角形都看不见。
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        buffer.position(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(2)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(4)
        GLES20.glVertexAttribPointer(2, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        submitted += count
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

    companion object {
        internal fun ortho(width: Float, height: Float, out: FloatArray) {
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

        internal fun buildProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glBindAttribLocation(p, 0, "aPos")
            GLES20.glBindAttribLocation(p, 1, "aUv")
            GLES20.glBindAttribLocation(p, 2, "aColor")
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) error("HanabiBatch link: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteShader(v)
            GLES20.glDeleteShader(f)
            return p
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) error("HanabiBatch compile: " + GLES20.glGetShaderInfoLog(s))
            return s
        }

        private const val VS = """#version 300 es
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

        private const val FS = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vColor;
uniform sampler2D uTex;
out vec4 outColor;
void main() {
    // Android 的 Bitmap 是预乘的（画布画出来的纹理 rgb 已经乘过 alpha），
    // 用 (ONE, ONE_MINUS_SRC_ALPHA) 混合就必须继续输出预乘色：rgb 再乘顶点 alpha，
    // 否则半透明的字、辉光边缘会亮成一块实心白。
    vec4 c = texture(uTex, vUv);
    outColor = vec4(c.rgb * vColor.rgb * vColor.a, c.a * vColor.a);
}
"""
    }
}

/**
 * 夜空底：一整块竖向渐变（上深靛、中堇、近地平线一抹桃紫的祭典光），色相往主题强调色偏一点。
 *
 * 上游把渐变画进 canvas 再当纹理；这里直接一个全屏三角形 + 四个色标，拖滑块只改 uniform。
 */
class HanabiSkyShader {

    private val program: Int
    private val mvpLoc: Int
    private val stopLoc: IntArray
    private val colorsLoc: IntArray
    private val alphaLoc: Int
    private val vao: Int
    private val vbo: Int
    private val mvp = FloatArray(16)

    init {
        program = HanabiBatch.buildProgram(VS, FS)
        mvpLoc = GLES20.glGetUniformLocation(program, "uMvp")
        alphaLoc = GLES20.glGetUniformLocation(program, "uAlpha")
        stopLoc = IntArray(4) { GLES20.glGetUniformLocation(program, "uStop$it") }
        colorsLoc = IntArray(4) { GLES20.glGetUniformLocation(program, "uColor$it") }
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES20.glGenBuffers(1, ids, 0)
        vbo = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        val data = floatArrayOf(
            -1f, -1f, 0f, 1f,
            3f, -1f, 2f, 1f,
            -1f, 3f, 0f, -1f,
        )
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).flip()
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 4 * 4, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 4 * 4, 2 * 4)
        GLES30.glBindVertexArray(0)
        // VAO 已经把 vbo 记在自己身上了，全局的 ARRAY_BUFFER 必须解绑回 0。
        //
        // 这不是洁癖：GLES 规定 glVertexAttribPointer 的指针在 ARRAY_BUFFER 非 0 时会被当作
        // "该 VBO 内的字节偏移"。天空是全场唯一用 VBO 的地方，一旦把绑定漏给后面，
        // HanabiBatch（客户端内存顶点）的每一个属性指针都会变成 VBO 偏移，GPU 读到的是天空
        // 那 12 个 float 和越界垃圾——顶点数照常提交，屏幕上却一个三角形都看不见。
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(stops: DoubleArray, colors: IntArray, alpha: Double, width: Int, height: Int) {
        if (alpha <= 0.002) return
        // 全屏三角形的顶点本来就是 NDC（-1..3），不能再乘 ortho——那会把整块夜空压成屏幕一角的一个点。
        identity(mvp)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(mvpLoc, 1, false, mvp, 0)
        for (i in 0..3) {
            GLES20.glUniform1f(stopLoc[i], stops[i].toFloat())
            GLES20.glUniform3f(
                colorsLoc[i],
                ((colors[i] shr 16) and 255) / 255f,
                ((colors[i] shr 8) and 255) / 255f,
                (colors[i] and 255) / 255f,
            )
        }
        GLES20.glUniform1f(alphaLoc, alpha.toFloat())
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES30.glBindVertexArray(vao)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun release() {
        GLES20.glDeleteProgram(program)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
    }

    private companion object {
        /** 单位矩阵：天空顶点已是裁剪空间坐标，直接透传。 */
        fun identity(out: FloatArray) {
            out.fill(0f)
            out[0] = 1f
            out[5] = 1f
            out[10] = 1f
            out[15] = 1f
        }

        const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uMvp;
out float vT;
void main() {
    vT = aUv.y;
    gl_Position = uMvp * vec4(aPos, 0.0, 1.0);
}
"""

        const val FS = """#version 300 es
precision mediump float;
in float vT;
uniform float uStop0;
uniform float uStop1;
uniform float uStop2;
uniform float uStop3;
uniform vec3 uColor0;
uniform vec3 uColor1;
uniform vec3 uColor2;
uniform vec3 uColor3;
uniform float uAlpha;
out vec4 outColor;
void main() {
    float t = clamp(vT, 0.0, 1.0);
    vec3 color = uColor3;
    if (t <= uStop1) {
        color = mix(uColor0, uColor1, clamp((t - uStop0) / max(1e-4, uStop1 - uStop0), 0.0, 1.0));
    } else if (t <= uStop2) {
        color = mix(uColor1, uColor2, clamp((t - uStop1) / max(1e-4, uStop2 - uStop1), 0.0, 1.0));
    } else {
        color = mix(uColor2, uColor3, clamp((t - uStop2) / max(1e-4, uStop3 - uStop2), 0.0, 1.0));
    }
    outColor = vec4(color * uAlpha, uAlpha);
}
"""
    }
}

/** 花火的纹理：粒子与字形都由 Android Canvas 画成白色位图，着色靠顶点色。 */
object HanabiTextures {

    const val TEX_DOT = 0
    const val TEX_GLOW = 1
    const val TEX_STAR4 = 2
    const val TEX_STREAK = 3
    const val TEX_RING = 4
    const val TEX_SQUARE = 5
    const val TEX_TRIANGLE = 6
    const val TEX_PETAL = 7
    const val TEX_COUNT = 8

    private fun bitmap(w: Int, h: Int): Bitmap = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)

    private fun upload(bmp: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        bmp.recycle()
        return ids[0]
    }

    fun create(resolution: Double): IntArray {
        val scale = minOf(4.0, maxOf(0.5, resolution))
        fun px(base: Int) = max(4, minOf(1024, Math.round(base * scale).toInt()))
        val ids = IntArray(TEX_COUNT)

        ids[TEX_DOT] = upload(dot(px(32)))
        ids[TEX_GLOW] = upload(glow(px(96)))
        ids[TEX_STAR4] = upload(star4(px(96)))
        ids[TEX_STREAK] = upload(streak(px(16), px(128)))
        ids[TEX_RING] = upload(ring(px(160)))
        ids[TEX_SQUARE] = upload(square(px(8)))
        ids[TEX_TRIANGLE] = upload(triangle(px(48)))
        ids[TEX_PETAL] = upload(petal(px(32), px(44)))
        return ids
    }

    private fun dot(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        val canvas = Canvas(bmp)
        val r = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            r, r, r,
            intArrayOf(0xffffffff.toInt(), 0xffffffff.toInt(), 0x00ffffff),
            floatArrayOf(0f, max(0f, 1f - 2f / r), 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(r, r, r, paint)
        return bmp
    }

    private fun glow(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        val canvas = Canvas(bmp)
        val r = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            r, r, r,
            intArrayOf(
                0xffffffff.toInt(), 0xf2ffffff.toInt(), 0x8cffffff.toInt(),
                0x2effffff, 0x0dffffff, 0x00ffffff,
            ),
            floatArrayOf(0f, 0.1f, 0.22f, 0.42f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(r, r, r, paint)
        return bmp
    }

    private fun star4(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        val canvas = Canvas(bmp)
        val c = size / 2f
        val r = size * 0.48f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            c, c, r * 0.5f,
            intArrayOf(0xe6ffffff.toInt(), 0x00ffffff),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(c, c, r * 0.5f, paint)
        val star = Paint(Paint.ANTI_ALIAS_FLAG)
        star.color = 0xffffffff.toInt()
        val path = android.graphics.Path()
        val pinch = r * 0.1f
        path.moveTo(c, c - r)
        path.quadTo(c + pinch, c - pinch, c + r, c)
        path.quadTo(c + pinch, c + pinch, c, c + r)
        path.quadTo(c - pinch, c + pinch, c - r, c)
        path.quadTo(c - pinch, c - pinch, c, c - r)
        path.close()
        canvas.drawPath(path, star)
        return bmp
    }

    private fun streak(width: Int, height: Int): Bitmap {
        val bmp = bitmap(width, height)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(0xffffffff.toInt(), 0x99ffffff.toInt(), 0x47ffffff),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        // 横向软边：用 DST_IN 再乘一层横向渐变。
        val mask = Paint(Paint.ANTI_ALIAS_FLAG)
        mask.shader = android.graphics.LinearGradient(
            0f, 0f, width.toFloat(), 0f,
            intArrayOf(0x00ffffff, 0xd9ffffff.toInt(), 0xffffffff.toInt(), 0xd9ffffff.toInt(), 0x00ffffff),
            floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        mask.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        return bmp
    }

    private fun ring(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        val canvas = Canvas(bmp)
        val c = size / 2f
        val line = max(1.5f, size * 0.05f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = 0xffffffff.toInt()
        canvas.drawCircle(c, c, c - line, paint)
        return bmp
    }

    private fun square(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        Canvas(bmp).drawColor(0xffffffff.toInt())
        return bmp
    }

    private fun triangle(size: Int): Bitmap {
        val bmp = bitmap(size, size)
        val canvas = Canvas(bmp)
        val c = size / 2f
        val r = size * 0.48f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xffffffff.toInt()
        val path = android.graphics.Path()
        for (i in 0..2) {
            val a = -Math.PI / 2 + i * Math.PI * 2 / 3
            val x = c + cos(a).toFloat() * r
            val y = c + sin(a).toFloat() * r + r * 0.12f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
        return bmp
    }

    private fun petal(width: Int, height: Int): Bitmap {
        val bmp = bitmap(width, height)
        val canvas = Canvas(bmp)
        val cx = width / 2f
        val top = height * 0.06f
        val bottom = height * 0.96f
        val notch = height * 0.16f
        val path = android.graphics.Path()
        path.moveTo(cx, bottom)
        path.cubicTo(cx - width * 0.62f, height * 0.62f, cx - width * 0.5f, top, cx - width * 0.14f, top)
        path.lineTo(cx, top + notch)
        path.lineTo(cx + width * 0.14f, top)
        path.cubicTo(cx + width * 0.5f, top, cx + width * 0.62f, height * 0.62f, cx, bottom)
        path.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xffffffff.toInt()
        canvas.drawPath(path, paint)
        return bmp
    }
}

/** 字形图集：一次栅格一行字（可带描边、光晕、两半），UV 交给 [GlTextAtlas]。 */
class HanabiGlyphs(
    private val atlas: GlTextAtlas,
    val typeface: android.graphics.Typeface,
    private val density: Float,
    /**
     * 印章专用衬线字体。
     *
     * 上游 `STAMP_FONT` 是明朝体（Hiragino Mincho / Noto Serif JP / Songti）900 字重，
     * 印章那种「方框里一个瘦硬的字」全靠它；用歌词的同一套黑体栅格，印章会变成一块圆胖的色块。
     * Android 的系统 serif 就是 Noto Serif，字形结构对得上。
     */
    val serifTypeface: android.graphics.Typeface = hanabiSerifTypeface(),
    /** 画框装饰（上游 resolveThemeFontWeight(theme, 700)）用；与歌词同族不同字重。 */
    private val overlayTypeface: android.graphics.Typeface = typeface,
) {

    class Entry(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        /** 纹理里画字用的字号（px）：精灵缩放 = 显示字号 / px。 */
        val px: Double,
        /** 这一格在纹理里的边长（px）。 */
        val cell: Double,
    )

    private val cache = HashMap<String, Entry>()
    var generation: Int = -1
        private set

    fun entry(char: String, sizePx: Double, variant: Int, serif: Boolean = false, style: Int = 0): Entry? {
        val px = Math.ceil(sizePx * 1.12)
        val faceKey = when {
            serif -> "s"
            style == 1 -> "o"
            else -> "n"
        }
        val key = "$char|${px.toInt()}|$variant|$faceKey"
        cache[key]?.let { return it }
        val cell = cellSide(px, variant)
        val face = when {
            serif -> serifTypeface
            style == 1 -> overlayTypeface
            else -> typeface
        }
        val e = atlas.obtain(key, cell, cell) { canvas, rect ->
            paintGlyph(canvas, rect, char, px.toFloat(), variant, face)
        } ?: return null
        val entry = Entry(e.u0, e.v0, e.u1, e.v1, px, cell.toDouble())
        cache[key] = entry
        return entry
    }

    /** 图集满了：清空重建（既有 Entry 全部失效，调用方按 [generation] 重取）。 */
    fun rebuild() {
        atlas.clear()
        cache.clear()
        generation = atlas.generation
    }

    /** 一整行小字（片尾卡的歌手 / 专辑）：按字号与字距排好，栅格成一条纹理。 */
    class Raster(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        val width: Double,
        val height: Double,
    )

    fun label(text: String, sizePx: Double, letterSpacing: Double, bold: Boolean): Raster? {
        if (text.isEmpty() || sizePx <= 1) return null
        val key = "label|$text|${sizePx.roundToInt()}|${(letterSpacing * 100).roundToInt()}|$bold"
        val measure = Paint(Paint.ANTI_ALIAS_FLAG)
        measure.typeface = if (bold) Typeface.create(typeface, Typeface.BOLD) else typeface
        measure.textSize = sizePx.toFloat()
        val spacing = (letterSpacing * sizePx).toFloat()
        var width = 0f
        for (ch in text) {
            width += measure.measureText(ch.toString()) + spacing
        }
        width = max(1f, width - spacing)
        val height = sizePx * 1.4
        val e = atlas.obtain(key, Math.ceil(width.toDouble()).toInt() + 4, Math.ceil(height).toInt() + 4) { canvas, rect ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.typeface = measure.typeface
            paint.textSize = sizePx.toFloat()
            paint.color = 0xffffffff.toInt()
            paint.textAlign = Paint.Align.LEFT
            val baseline = rect.top + (rect.height() - (paint.descent() + paint.ascent())) / 2 + 2
            var x = rect.left + 2f
            for (ch in text) {
                canvas.drawText(ch.toString(), x, baseline, paint)
                x += paint.measureText(ch.toString()) + spacing
            }
        } ?: return null
        return Raster(e.u0, e.v0, e.u1, e.v1, e.widthPx.toDouble(), e.heightPx.toDouble())
    }

    /**
     * 片尾详情（上游 `pixi.Text` + `wordWrap: true` + `wordWrapWidth: width * 0.7`）：
     * 主题字族、指定字重（默认 600）、水平居中、按宽度换行（英文优先在空格断，CJK 按字断）。
     */
    fun labelBlock(
        text: String,
        sizePx: Double,
        letterSpacing: Double,
        weight: Int = 600,
        maxWidth: Double = Double.POSITIVE_INFINITY,
    ): Raster? {
        if (text.isEmpty() || sizePx <= 1) return null
        val face = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                Typeface.create(typeface, weight, false)
            } else {
                Typeface.create(typeface, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            }
        }.getOrDefault(typeface)
        val key = "block|$text|${sizePx.roundToInt()}|${(letterSpacing * 100).roundToInt()}|$weight|${maxWidth.roundToInt()}"
        val measure = Paint(Paint.ANTI_ALIAS_FLAG)
        measure.typeface = face
        measure.textSize = sizePx.toFloat()
        val spacing = (letterSpacing * sizePx).toFloat()
        fun lineWidth(line: String): Float {
            if (line.isEmpty()) return 0f
            var w = 0f
            for (ch in line) w += measure.measureText(ch.toString()) + spacing
            return max(0f, w - spacing)
        }
        // 贪心换行：逐字累加，超宽时优先回退到最后一个空格，否则按字断开（CJK）。
        val lines = ArrayList<String>()
        for (para in text.split('\n')) {
            if (para.isEmpty()) {
                lines.add("")
                continue
            }
            var current = StringBuilder()
            var lastSpace = -1
            for (ch in para) {
                current.append(ch)
                if (ch == ' ') lastSpace = current.length - 1
                if (maxWidth.isFinite() && lineWidth(current.toString()) > maxWidth && current.length > 1) {
                    val cut = if (lastSpace > 0) lastSpace else current.length - 1
                    val head = current.substring(0, cut).trimEnd()
                    val rest = current.substring(if (lastSpace > 0) lastSpace + 1 else cut)
                    lines.add(head)
                    current = StringBuilder(rest)
                    lastSpace = -1
                }
            }
            if (current.isNotEmpty() || lines.isEmpty()) lines.add(current.toString())
        }
        val fm = measure.fontMetrics
        val lineHeight = fm.descent - fm.ascent + fm.leading
        val maxW = lines.maxOf { lineWidth(it) }
        val width = max(1.0, Math.ceil(maxW.toDouble()))
        val height = max(1.0, Math.ceil((lines.size * lineHeight).toDouble()))
        val e = atlas.obtain(key, Math.ceil(width).toInt() + 4, Math.ceil(height).toInt() + 4) { canvas, rect ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.typeface = face
            paint.textSize = sizePx.toFloat()
            paint.color = 0xffffffff.toInt()
            paint.textAlign = Paint.Align.LEFT
            val top = rect.top + 2f
            val centerX = rect.centerX()
            lines.forEachIndexed { index, line ->
                val lineTop = top + index * lineHeight
                val baseline = lineTop + lineHeight / 2 - (fm.ascent + fm.descent) / 2
                var x = centerX - lineWidth(line) / 2
                for (ch in line) {
                    canvas.drawText(ch.toString(), x, baseline, paint)
                    x += paint.measureText(ch.toString()) + spacing
                }
            }
        } ?: return null
        return Raster(e.u0, e.v0, e.u1, e.v1, e.widthPx.toDouble(), e.heightPx.toDouble())
    }

    fun cellSide(px: Double, variant: Int): Int = hanabiCellSide(px, variant)

    private fun paintGlyph(canvas: Canvas, rect: RectF, char: String, px: Float, variant: Int, face: Typeface) =
        hanabiPaintGlyph(canvas, rect, char, px, variant, face)
}

/** 印章字体：系统 serif，API 28 起能直接要 900 字重。 */
internal fun hanabiSerifTypeface(): Typeface =
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        Typeface.create(Typeface.SERIF, 900, false)
    } else {
        Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

/** 一个字形格子的边长（像素）：字身 + 描边 / 辉光的余量 + 过滤留边。 */
internal fun hanabiCellSide(px: Double, variant: Int): Int {
    val outline = if (variant == 1) px * 0.085 else 0.0
    val glow = if (variant == 2) px * 0.32 else 0.0
    return Math.ceil(px * 1.3 + 2 * max(outline, glow) + 4).toInt()
}

/**
 * 把一个字画进 [rect]（白色，靠 tint 上色）。
 *
 * variant：0 正文；1 描边（先描后填，硬阴影 / 描边层用）；2 辉光（模糊、半透明）。
 * 文字行与装饰件的印章共用这一套栅格，保证同一个字在任何层里形状完全一致。
 */
internal fun hanabiPaintGlyph(
    canvas: Canvas,
    rect: RectF,
    char: String,
    px: Float,
    variant: Int,
    typeface: Typeface,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.typeface = typeface
    paint.textSize = px
    paint.textAlign = Paint.Align.CENTER
    paint.color = 0xffffffff.toInt()
    val cx = rect.centerX()
    val cy = rect.centerY() - (paint.ascent() + paint.descent()) / 2
    when (variant) {
        1 -> {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = px * 0.085f * 2f
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawText(char, cx, cy, paint)
            paint.style = Paint.Style.FILL
            canvas.drawText(char, cx, cy, paint)
        }
        2 -> {
            paint.maskFilter = android.graphics.BlurMaskFilter(px * 0.22f, android.graphics.BlurMaskFilter.Blur.NORMAL)
            paint.alpha = 217
            canvas.drawText(char, cx, cy, paint)
            canvas.drawText(char, cx, cy, paint)
        }
        else -> canvas.drawText(char, cx, cy, paint)
    }
}

/**
 * 一行歌词的私有字形纹理。
 *
 * 上游每行歌词是一个 `PIXI.Text`，自带一张纹理；这里的对应物是「一行一张小图集」：
 * 这一行用到的字（正文 / 描边 / 辉光三个变体）一次性排进一张按需大小的纹理，
 * 行不再可见时整张删掉。行与行之间不共享，因此不会互相挤占。
 *
 * 之前所有行共用一张 2048² 全局图集：一段 9 个镜头 × 一行 12 字 × 3 个变体，
 * 排布面积远超一张图集，装不下时只能整张清空重建；重建会让**其他仍在显示的行**的 UV 一起失效，
 * 字随之消失（画面上只剩色块），而下一帧又重建——表现就是「字永远出不来、只有彩条」。
 *
 * 必须在 GL 线程使用（[upload] 会建纹理）。
 */
class HanabiRowGlyphs(private val typeface: Typeface) {

    /** 需要栅格的一个字。 */
    class Need(val char: String, val sizePx: Double, val variant: Int) {
        val key: String = "$char|${Math.ceil(sizePx * 1.12).toInt()}|$variant"
    }

    /** 一个字在行纹理里的位置与栅格字号。 */
    class Entry(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        /** 纹理里画字用的字号（px）：精灵缩放 = 显示字号 / px。 */
        val px: Double,
        /** 这一格在纹理里的边长（px）。 */
        val cell: Double,
    )

    private val entries = HashMap<String, Entry>()
    private var textureId: Int = 0
    private var width: Int = 0
    private var height: Int = 0

    val texture: Int get() = textureId
    val uploaded: Boolean get() = textureId != 0

    fun entry(char: String, sizePx: Double, variant: Int): Entry? =
        entries[Need(char, sizePx, variant).key]

    /**
     * 一次性把 [needs] 排进纹理并上传。
     *
     * 排版用 1024 宽的货架，放不下换 2048；仍然放不下返回 false（调用方降级到只有正文）。
     * 返回 true 后 [entry] 才可用。重复调用是空操作。
     */
    fun upload(needs: List<Need>): Boolean {
        if (uploaded) return true
        if (needs.isEmpty()) return false
        val unique = LinkedHashMap<String, Need>()
        for (need in needs) unique[need.key] = need
        for (canvasWidth in intArrayOf(1024, 2048)) {
            val packer = dev.folia.gl.ShelfPacker(canvasWidth, MAX_SIDE, 2)
            val placed = ArrayList<Pair<Need, dev.folia.gl.ShelfPacker.Slot>>(unique.size)
            var ok = true
            for (need in unique.values) {
                val px = Math.ceil(need.sizePx * 1.12)
                val side = hanabiCellSide(px, need.variant)
                val slot = packer.pack(side, side)
                if (slot == null) {
                    ok = false
                    break
                }
                placed += need to slot
            }
            if (!ok) continue
            val usedHeight = max(64, (packer.packedHeight + 63) / 64 * 64)
            if (usedHeight > MAX_SIDE) continue
            paint(canvasWidth, usedHeight, placed)
            return true
        }
        return false
    }

    private fun paint(canvasWidth: Int, canvasHeight: Int, placed: List<Pair<Need, dev.folia.gl.ShelfPacker.Slot>>) {
        val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for ((need, slot) in placed) {
            val rect = RectF(slot.x.toFloat(), slot.y.toFloat(), (slot.x + slot.width).toFloat(), (slot.y + slot.height).toFloat())
            canvas.save()
            canvas.clipRect(rect)
            canvas.translate(slot.x.toFloat(), slot.y.toFloat())
            hanabiPaintGlyph(
                canvas,
                RectF(0f, 0f, slot.width.toFloat(), slot.height.toFloat()),
                need.char,
                Math.ceil(need.sizePx * 1.12).toFloat(),
                need.variant,
                typeface,
            )
            canvas.restore()
            entries[need.key] = Entry(
                u0 = slot.x.toFloat() / canvasWidth,
                v0 = slot.y.toFloat() / canvasHeight,
                u1 = (slot.x + slot.width).toFloat() / canvasWidth,
                v1 = (slot.y + slot.height).toFloat() / canvasHeight,
                px = Math.ceil(need.sizePx * 1.12),
                cell = slot.width.toDouble(),
            )
        }
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        bitmap.recycle()
        width = canvasWidth
        height = canvasHeight
    }

    /** GL 线程：删掉这张纹理。之后这个对象不可再用。 */
    fun release() {
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
        entries.clear()
        width = 0
        height = 0
    }

    private companion object {
        const val MAX_SIDE = 2048
    }
}
