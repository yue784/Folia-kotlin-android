package dev.folia.gl

/**
 * 纯几何计算：把一张纹理的四角写进顶点数组。
 *
 * 与 GL 调用分离，便于 JVM 单测核对旋转、UV 与三角形绕序。
 * 顶点布局：`x, y, u, v, r, g, b, a`，每顶点 8 个 float；每 quad 6 个顶点（两个三角形）。
 */
object SpriteGeometry {
    const val FLOATS_PER_VERTEX = 8
    const val VERTICES_PER_QUAD = 6

    /**
     * 写入一个 quad，返回写入后的新偏移。
     *
     * @param cx 中心 x（像素，左上原点）
     * @param cy 中心 y（像素，左上原点）
     * @param halfW 半宽
     * @param halfH 半高
     * @param rotationRad 顺时针为正的旋转角（与 Android Canvas 的 rotation 一致）
     */
    fun writeQuad(
        out: FloatArray,
        offset: Int,
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        rotationRad: Float,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ): Int {
        val cos = kotlin.math.cos(rotationRad)
        val sin = kotlin.math.sin(rotationRad)

        // 局部坐标（左上原点、y 向下）的四角。
        val lx = floatArrayOf(-halfW, halfW, halfW, -halfW)
        val ly = floatArrayOf(-halfH, -halfH, halfH, halfH)
        val uu = floatArrayOf(u0, u1, u1, u0)
        val vv = floatArrayOf(v0, v0, v1, v1)

        val px = FloatArray(4)
        val py = FloatArray(4)
        for (i in 0..3) {
            px[i] = cx + lx[i] * cos - ly[i] * sin
            py[i] = cy + lx[i] * sin + ly[i] * cos
        }

        // 两个三角形：TL, TR, BL / TR, BR, BL
        val order = intArrayOf(0, 1, 3, 1, 2, 3)
        var cursor = offset
        for (index in order) {
            out[cursor++] = px[index]
            out[cursor++] = py[index]
            out[cursor++] = uu[index]
            out[cursor++] = vv[index]
            out[cursor++] = r
            out[cursor++] = g
            out[cursor++] = b
            out[cursor++] = a
        }
        return cursor
    }
}

/**
 * 精灵批：把大量纹理 quad 合成一次 draw call。
 *
 * 上游 Pixi 的 sprite 层就是这一层能力；文字、粒子、图标都走它。设计约束：
 *  - 顶点数据在 CPU 侧拼好，一次 `glBufferData` + `glDrawArrays`；
 *  - 换纹理、换投影时自动 flush，调用方不需要关心批次边界；
 *  - 混合模式固定为预乘 alpha（Android Bitmap 默认预乘），与文字图集一致。
 *
 * 必须在 GL 线程使用。
 */
class GlSpriteBatch(private val maxQuads: Int = 2048) {

    private val program = com.otaliastudios.opengl.program.GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    private val mvpLocation = android.opengl.GLES20.glGetUniformLocation(program.handle, "uMvp")
    private val textureLocation = android.opengl.GLES20.glGetUniformLocation(program.handle, "uTexture")

    private val vertices = FloatArray(maxQuads * SpriteGeometry.VERTICES_PER_QUAD * SpriteGeometry.FLOATS_PER_VERTEX)
    private val vertexBuffer = java.nio.ByteBuffer
        .allocateDirect(vertices.size * 4)
        .order(java.nio.ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val mvp = FloatArray(16)

    private var vertexCount = 0
    private var activeTexture = 0
    private var drawing = false
    private var released = false

    val capacityQuads: Int get() = maxQuads

    /** 开始一批绘制。[widthPx]/[heightPx] 是目标表面尺寸，坐标系为左上原点、y 向下。 */
    fun begin(widthPx: Int, heightPx: Int) {
        check(!released) { "GlSpriteBatch 已释放" }
        drawing = true
        vertexCount = 0
        activeTexture = 0
        vertexBuffer.clear()
        ortho(widthPx.toFloat(), heightPx.toFloat(), mvp)
    }

    /**
     * 追加一个 quad。批次满时自动 flush，不会丢内容。
     * 颜色为线性 0..1，alpha 按预乘处理：调用方传的是「已乘 alpha」的颜色。
     */
    fun draw(
        textureId: Int,
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        rotationRad: Float = 0f,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
        r: Float = 1f,
        g: Float = 1f,
        b: Float = 1f,
        a: Float = 1f,
    ) {
        check(drawing) { "先调用 begin()" }
        if (vertexCount + SpriteGeometry.VERTICES_PER_QUAD > maxQuads * SpriteGeometry.VERTICES_PER_QUAD) {
            flush()
        }
        if (textureId != activeTexture) {
            if (vertexCount > 0) flush()
            activeTexture = textureId
        }
        val offset = vertexCount * SpriteGeometry.FLOATS_PER_VERTEX
        SpriteGeometry.writeQuad(
            out = vertices,
            offset = offset,
            cx = cx,
            cy = cy,
            halfW = halfW,
            halfH = halfH,
            rotationRad = rotationRad,
            u0 = u0,
            v0 = v0,
            u1 = u1,
            v1 = v1,
            r = r,
            g = g,
            b = b,
            a = a,
        )
        vertexCount += SpriteGeometry.VERTICES_PER_QUAD
    }

    /** 结束并提交剩余顶点。 */
    fun end() {
        if (!drawing) return
        flush()
        drawing = false
    }

    fun release() {
        if (released) return
        released = true
        program.release()
    }

    private fun flush() {
        if (vertexCount == 0) return
        program.bind()
        android.opengl.GLES20.glUniformMatrix4fv(mvpLocation, 1, false, mvp, 0)
        android.opengl.GLES20.glActiveTexture(android.opengl.GLES20.GL_TEXTURE0)
        android.opengl.GLES20.glBindTexture(android.opengl.GLES20.GL_TEXTURE_2D, activeTexture)
        android.opengl.GLES20.glUniform1i(textureLocation, 0)

        vertexBuffer.clear()
        vertexBuffer.put(vertices, 0, vertexCount * SpriteGeometry.FLOATS_PER_VERTEX)
        vertexBuffer.flip()

        android.opengl.GLES20.glEnable(android.opengl.GLES20.GL_BLEND)
        android.opengl.GLES20.glBlendFunc(
            android.opengl.GLES20.GL_ONE,
            android.opengl.GLES20.GL_ONE_MINUS_SRC_ALPHA,
        )
        android.opengl.GLES20.glDisable(android.opengl.GLES20.GL_DEPTH_TEST)

        android.opengl.GLES20.glEnableVertexAttribArray(0)
        android.opengl.GLES20.glEnableVertexAttribArray(1)
        android.opengl.GLES20.glEnableVertexAttribArray(2)

        val stride = SpriteGeometry.FLOATS_PER_VERTEX * 4
        vertexBuffer.position(0)
        android.opengl.GLES20.glVertexAttribPointer(
            0, 2, android.opengl.GLES20.GL_FLOAT, false, stride, vertexBuffer,
        )
        vertexBuffer.position(2)
        android.opengl.GLES20.glVertexAttribPointer(
            1, 2, android.opengl.GLES20.GL_FLOAT, false, stride, vertexBuffer,
        )
        vertexBuffer.position(4)
        android.opengl.GLES20.glVertexAttribPointer(
            2, 4, android.opengl.GLES20.GL_FLOAT, false, stride, vertexBuffer,
        )

        android.opengl.GLES20.glDrawArrays(android.opengl.GLES20.GL_TRIANGLES, 0, vertexCount)

        android.opengl.GLES20.glDisableVertexAttribArray(0)
        android.opengl.GLES20.glDisableVertexAttribArray(1)
        android.opengl.GLES20.glDisableVertexAttribArray(2)
        android.opengl.GLES20.glBindTexture(android.opengl.GLES20.GL_TEXTURE_2D, 0)
        program.unbind()

        vertexCount = 0
        vertexBuffer.clear()
    }

    private companion object {
        /** 正交投影：像素坐标（左上原点、y 向下）→ NDC。列主序。 */
        fun ortho(width: Float, height: Float, out: FloatArray) {
            val w = if (width > 0f) width else 1f
            val h = if (height > 0f) height else 1f
            out.fill(0f)
            out[0] = 2f / w
            out[5] = -2f / h
            out[10] = 1f
            out[12] = -1f
            out[13] = 1f
            out[15] = 1f
        }

        /** GLSL ES 3.00：与上游 Pixi/three 的裁剪版本同方言。 */
        const val VERTEX_SHADER = """#version 300 es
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

        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vColor;
uniform sampler2D uTexture;
out vec4 outColor;
void main() {
    outColor = texture(uTexture, vUv) * vColor;
}
"""
    }
}
