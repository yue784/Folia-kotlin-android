package dev.folia.player.ui.player.lyric.diorama

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.Quat
import dev.folia.domain.lyrics.diorama.Rgb
import dev.folia.domain.lyrics.diorama.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.tan

/**
 * 镜台的 GLES 3.0 小工具：矩阵、着色器编译、四边形字牌程序、全屏拷贝、尘埃点程序。
 *
 * 与 three.js 的约定对齐（上游 `@react-three/fiber` 的默认管线）：
 *  - 相机看向 -Z，`fov` 是竖直视场角；
 *  - 颜色在工作空间（线性）里混合，片元在输出前做 sRGB 编码；
 *  - 上游所有材质 `transparent + depthWrite:false`，本端也关闭深度测试，按 renderOrder + 远到近排序；
 *  - Android `TextureView` 要求缓冲区是预乘 alpha：片元输出 `rgb * a`，普通混合 `ONE, ONE_MINUS_SRC_ALPHA`，
 *    加色混合 `ONE, ONE`（与既有花火/凝彩/绘光的做法一致）。
 */
internal object DioramaGl {

    const val NEAR = 0.1
    const val FAR = 2000.0

    // ─── 矩阵（列主序）─────────────────────────────────────────────────────────

    fun mat4Identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    /** 列主序 4×4 乘法：`out = a * b`。 */
    fun mat4Mul(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        for (col in 0 until 4) {
            val b0 = b[col * 4]
            val b1 = b[col * 4 + 1]
            val b2 = b[col * 4 + 2]
            val b3 = b[col * 4 + 3]
            for (row in 0 until 4) {
                out[col * 4 + row] =
                    a[row] * b0 + a[4 + row] * b1 + a[8 + row] * b2 + a[12 + row] * b3
            }
        }
        return out
    }

    /** 把四元数的旋转写进列主序矩阵的左上 3×3。 */
    private fun setRotation(q: Quat, m: FloatArray) {
        val x = q.x.toFloat(); val y = q.y.toFloat(); val z = q.z.toFloat(); val w = q.w.toFloat()
        val x2 = x + x; val y2 = y + y; val z2 = z + z
        val xx = x * x2; val xy = x * y2; val xz = x * z2
        val yy = y * y2; val yz = y * z2; val zz = z * z2
        val wx = w * x2; val wy = w * y2; val wz = w * z2
        m[0] = 1f - (yy + zz); m[4] = xy - wz; m[8] = xz + wy
        m[1] = xy + wz; m[5] = 1f - (xx + zz); m[9] = yz - wx
        m[2] = xz - wy; m[6] = yz + wx; m[10] = 1f - (xx + yy)
        m[3] = 0f; m[7] = 0f; m[11] = 0f
    }

    /** 模型矩阵：平移 × 旋转四元数 × 非均匀缩放（three `compose` 的顺序）。 */
    fun mat4Compose(
        position: Vec3,
        quaternion: Quat,
        sx: Double,
        sy: Double,
        sz: Double = 1.0,
        out: FloatArray = FloatArray(16),
    ): FloatArray {
        for (i in 0 until 16) out[i] = 0f
        setRotation(quaternion, out)
        val fx = sx.toFloat(); val fy = sy.toFloat(); val fz = sz.toFloat()
        out[0] *= fx; out[1] *= fx; out[2] *= fx
        out[4] *= fy; out[5] *= fy; out[6] *= fy
        out[8] *= fz; out[9] *= fz; out[10] *= fz
        out[12] = position.x.toFloat()
        out[13] = position.y.toFloat()
        out[14] = position.z.toFloat()
        out[15] = 1f
        return out
    }

    /** 只含平移与缩放的局部矩阵（活跃单元内部：`T(x,y,z) * S(sx,sy,1)`）。 */
    fun mat4TranslateScale(
        x: Double, y: Double, z: Double, sx: Double, sy: Double,
        out: FloatArray = FloatArray(16),
    ): FloatArray {
        for (i in 0 until 16) out[i] = 0f
        out[0] = sx.toFloat(); out[5] = sy.toFloat(); out[10] = 1f
        out[12] = x.toFloat(); out[13] = y.toFloat(); out[14] = z.toFloat(); out[15] = 1f
        return out
    }

    /** 透视投影（three `PerspectiveCamera.updateProjectionMatrix`，列主序）。 */
    fun perspective(fovDeg: Double, aspect: Double, near: Double, far: Double, out: FloatArray = FloatArray(16)): FloatArray {
        val top = near * tan(fovDeg * DioramaConst.DEG_TO_RAD / 2.0)
        val bottom = -top
        val right = top * aspect
        val left = -right
        for (i in 0 until 16) out[i] = 0f
        val x = 2.0 * near / (right - left)
        val y = 2.0 * near / (top - bottom)
        val a = (right + left) / (right - left)
        val b = (top + bottom) / (top - bottom)
        val c = -(far + near) / (far - near)
        val d = -2.0 * far * near / (far - near)
        out[0] = x.toFloat()
        out[5] = y.toFloat()
        out[8] = a.toFloat()
        out[9] = b.toFloat()
        out[10] = c.toFloat()
        out[11] = -1f
        out[14] = d.toFloat()
        return out
    }

    /** 相机视图矩阵（`inverse(T(pos) * R(quat))`）。逐项直接写入 out，不再先建单位矩阵再转置。 */
    fun viewMatrix(position: Vec3, quaternion: Quat, out: FloatArray = FloatArray(16)): FloatArray {
        val x = quaternion.x.toFloat(); val y = quaternion.y.toFloat()
        val z = quaternion.z.toFloat(); val w = quaternion.w.toFloat()
        val x2 = x + x; val y2 = y + y; val z2 = z + z
        val xx = x * x2; val xy = x * y2; val xz = x * z2
        val yy = y * y2; val yz = y * z2; val zz = z * z2
        val wx = w * x2; val wy = w * y2; val wz = w * z2
        // 旋转矩阵（列主序）的转置直接填入左上 3×3。
        val r00 = 1f - (yy + zz); val r10 = xy + wz; val r20 = xz - wy
        val r01 = xy - wz; val r11 = 1f - (xx + zz); val r21 = yz + wx
        val r02 = xz + wy; val r12 = yz - wx; val r22 = 1f - (xx + yy)
        out[0] = r00; out[4] = r10; out[8] = r20
        out[1] = r01; out[5] = r11; out[9] = r21
        out[2] = r02; out[6] = r12; out[10] = r22
        out[3] = 0f; out[7] = 0f; out[11] = 0f
        val px = position.x.toFloat(); val py = position.y.toFloat(); val pz = position.z.toFloat()
        out[12] = -(out[0] * px + out[4] * py + out[8] * pz)
        out[13] = -(out[1] * px + out[5] * py + out[9] * pz)
        out[14] = -(out[2] * px + out[6] * py + out[10] * pz)
        out[15] = 1f
        return out
    }

    /** three `Matrix4.lookAt(eye, target, up)` → 相机朝向四元数。 */
    fun lookAtQuaternion(eye: Vec3, target: Vec3, up: Vec3 = Vec3(0.0, 1.0, 0.0)): Quat {
        var zAxis = (eye - target)
        if (zAxis.x * zAxis.x + zAxis.y * zAxis.y + zAxis.z * zAxis.z == 0.0) zAxis = Vec3(0.0, 0.0, 1.0)
        zAxis = zAxis.normalized()
        var xAxis = up.cross(zAxis)
        if (xAxis.x * xAxis.x + xAxis.y * xAxis.y + xAxis.z * xAxis.z == 0.0) {
            val fixedZ = if (kotlin.math.abs(up.z) == 1.0) Vec3(zAxis.x + 0.0001, zAxis.y, zAxis.z) else Vec3(zAxis.x, zAxis.y, zAxis.z + 0.0001)
            zAxis = fixedZ.normalized()
            xAxis = up.cross(zAxis)
        }
        xAxis = xAxis.normalized()
        val yAxis = zAxis.cross(xAxis)
        return Quat.fromBasis(xAxis, yAxis, zAxis)
    }

    // ─── 着色器 ──────────────────────────────────────────────────────────────

    fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Diorama shader compile failed: $log")
        }
        return shader
    }

    fun link(vertexSource: String, fragmentSource: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw RuntimeException("Diorama program link failed: $log")
        }
        return program
    }

    /** GLSL 里共享的线性 → sRGB 片段（与 three 的 `colorspace_fragment` / 上游粒子着色器同式）。 */
    const val LINEAR_TO_SRGB_GLSL = """
vec3 dioramaLinearToSrgb(vec3 c) {
    vec3 safe = max(c, vec3(0.0));
    vec3 lo = safe * 12.92;
    vec3 hi = 1.055 * pow(safe, vec3(0.41666666)) - 0.055;
    return mix(hi, lo, vec3(lessThanEqual(safe, vec3(0.0031308))));
}
"""

    // ─── 字牌（四边形）程序 ──────────────────────────────────────────────────

    private const val MESH_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uModelView;
uniform mat4 uProj;
out vec2 vUv;
out float vFogDepth;
void main() {
    vUv = aUv;
    vec4 mv = uModelView * vec4(aPos, 1.0);
    vFogDepth = -mv.z;
    gl_Position = uProj * mv;
}
"""

    private const val MESH_FS = """#version 300 es
precision highp float;
in vec2 vUv;
in float vFogDepth;
uniform sampler2D uTex;
uniform vec3 uColor;
uniform float uOpacity;
uniform vec3 uFogColor;
uniform float uFogNear;
uniform float uFogFar;
out vec4 outColor;
$LINEAR_TO_SRGB_GLSL
void main() {
    vec4 texel = texture(uTex, vUv);
    float alpha = texel.a * uOpacity;
    if (alpha <= 0.0) discard;
    // 字牌纹理只承载白字覆盖度（alpha）；具体颜色完全由 uColor 决定，直接乘会重复染色。
    vec3 col = uColor;
    float fogFactor = smoothstep(uFogNear, uFogFar, vFogDepth);
    col = mix(col, uFogColor, fogFactor);
    vec3 srgb = dioramaLinearToSrgb(col);
    outColor = vec4(srgb * alpha, alpha);
}
"""

    class MeshProgram {
        val program: Int = link(MESH_VS, MESH_FS)
        private val modelViewLoc = GLES30.glGetUniformLocation(program, "uModelView")
        private val projLoc = GLES30.glGetUniformLocation(program, "uProj")
        private val texLoc = GLES30.glGetUniformLocation(program, "uTex")
        private val colorLoc = GLES30.glGetUniformLocation(program, "uColor")
        private val opacityLoc = GLES30.glGetUniformLocation(program, "uOpacity")
        private val fogColorLoc = GLES30.glGetUniformLocation(program, "uFogColor")
        private val fogNearLoc = GLES30.glGetUniformLocation(program, "uFogNear")
        private val fogFarLoc = GLES30.glGetUniformLocation(program, "uFogFar")

        fun begin(proj: FloatArray, fogColor: Rgb) {
            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(projLoc, 1, false, proj, 0)
            GLES30.glUniform3f(fogColorLoc, fogColor.r.toFloat(), fogColor.g.toFloat(), fogColor.b.toFloat())
            GLES30.glUniform1f(fogNearLoc, DioramaConst.FOG_NEAR.toFloat())
            GLES30.glUniform1f(fogFarLoc, DioramaConst.FOG_FAR.toFloat())
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glUniform1i(texLoc, 0)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }

        /** 画一张字牌：`modelView = view * model`，颜色是线性工作空间。 */
        fun draw(
            modelView: FloatArray,
            textureId: Int,
            color: Rgb,
            opacity: Double,
            additive: Boolean,
            quadVao: Int,
        ) {
            if (opacity <= 0.0005) return
            // 必须每次 draw 都重申 program：begin() 之后可能被 mote/粒子程序切走（例如邻行就画在
            // drawMotes 之后），只靠 begin() 的 glUseProgram 会把字牌画到上一个程序的状态里。
            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(modelViewLoc, 1, false, modelView, 0)
            GLES30.glUniform3f(colorLoc, color.r.toFloat(), color.g.toFloat(), color.b.toFloat())
            GLES30.glUniform1f(opacityLoc, opacity.toFloat())
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
            if (additive) {
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            } else {
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            }
            GLES30.glBindVertexArray(quadVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        fun end() {
            GLES30.glBindVertexArray(0)
        }
    }

    /** 单位字牌（-0.5..0.5，UV 顶部对应图片第一行：GL 上传首行是 v=0）。 */
    fun createUnitQuad(): Int {
        val data = floatArrayOf(
            // pos.xyz, uv
            -0.5f, 0.5f, 0f, 0f, 0f,
            0.5f, 0.5f, 0f, 1f, 0f,
            -0.5f, -0.5f, 0f, 0f, 1f,
            -0.5f, -0.5f, 0f, 0f, 1f,
            0.5f, 0.5f, 0f, 1f, 0f,
            0.5f, -0.5f, 0f, 1f, 1f,
        )
        val vbo = IntArray(1)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).flip()
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glBindVertexArray(vao[0])
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, 12)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return vao[0]
    }

    // ─── 尘埃点程序（three PointsMaterial 的等价实现）────────────────────────

    private const val MOTE_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uView;
uniform mat4 uProj;
uniform vec3 uOffset;
uniform float uSize;
uniform float uViewportHeight;
out float vFogDepth;
void main() {
    vec4 mv = uView * vec4(aPos + uOffset, 1.0);
    vFogDepth = -mv.z;
    // three PointsMaterial（sizeAttenuation）的点径公式：size * pixelRatio * (cssHeight * 0.5) / -mv.z；
    // pixelRatio * cssHeight 就是绘制缓冲高度，所以这里只用 uViewportHeight，不再乘投影矩阵项。
    gl_PointSize = uSize * uViewportHeight * 0.5 / max(-mv.z, 0.1);
    gl_Position = uProj * mv;
}
"""

    private const val MOTE_FS = """#version 300 es
precision highp float;
in float vFogDepth;
uniform vec3 uColor;
uniform float uOpacity;
uniform vec3 uFogColor;
uniform float uFogNear;
uniform float uFogFar;
out vec4 outColor;
$LINEAR_TO_SRGB_GLSL
void main() {
    float alpha = uOpacity;
    if (alpha <= 0.0005) discard;
    vec3 col = mix(uColor, uFogColor, smoothstep(uFogNear, uFogFar, vFogDepth));
    vec3 srgb = dioramaLinearToSrgb(col);
    outColor = vec4(srgb * alpha, alpha);
}
"""

    class MoteProgram {
        val program: Int = link(MOTE_VS, MOTE_FS)
        private val viewLoc = GLES30.glGetUniformLocation(program, "uView")
        private val projLoc = GLES30.glGetUniformLocation(program, "uProj")
        private val offsetLoc = GLES30.glGetUniformLocation(program, "uOffset")
        private val sizeLoc = GLES30.glGetUniformLocation(program, "uSize")
        private val viewportLoc = GLES30.glGetUniformLocation(program, "uViewportHeight")
        private val colorLoc = GLES30.glGetUniformLocation(program, "uColor")
        private val opacityLoc = GLES30.glGetUniformLocation(program, "uOpacity")
        private val fogColorLoc = GLES30.glGetUniformLocation(program, "uFogColor")
        private val fogNearLoc = GLES30.glGetUniformLocation(program, "uFogNear")
        private val fogFarLoc = GLES30.glGetUniformLocation(program, "uFogFar")

        fun draw(
            vao: Int,
            count: Int,
            view: FloatArray,
            proj: FloatArray,
            offset: Vec3,
            size: Double,
            viewportHeight: Int,
            color: Rgb,
            opacity: Double,
            fogColor: Rgb,
        ) {
            if (count <= 0 || opacity <= 0.0005) return
            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(viewLoc, 1, false, view, 0)
            GLES30.glUniformMatrix4fv(projLoc, 1, false, proj, 0)
            GLES30.glUniform3f(offsetLoc, offset.x.toFloat(), offset.y.toFloat(), offset.z.toFloat())
            GLES30.glUniform1f(sizeLoc, size.toFloat())
            GLES30.glUniform1f(viewportLoc, viewportHeight.toFloat())
            GLES30.glUniform3f(colorLoc, color.r.toFloat(), color.g.toFloat(), color.b.toFloat())
            GLES30.glUniform1f(opacityLoc, opacity.toFloat())
            GLES30.glUniform3f(fogColorLoc, fogColor.r.toFloat(), fogColor.g.toFloat(), fogColor.b.toFloat())
            GLES30.glUniform1f(fogNearLoc, DioramaConst.FOG_NEAR.toFloat())
            GLES30.glUniform1f(fogFarLoc, DioramaConst.FOG_FAR.toFloat())
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, count)
            GLES30.glBindVertexArray(0)
        }
    }

    // ─── 全屏拷贝（缩放/抗锯齿解析后用）────────────────────────────────────────

    private const val BLIT_VS = """#version 300 es
out vec2 vUv;
void main() {
    float x = float((gl_VertexID & 1) << 2) - 1.0;
    float y = float((gl_VertexID & 2) << 1) - 1.0;
    vUv = vec2(x, y) * 0.5 + 0.5;
    gl_Position = vec4(x, y, 0.0, 1.0);
}
"""

    private const val BLIT_FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
out vec4 outColor;
void main() {
    outColor = texture(uTex, vUv);
}
"""

    class BlitProgram {
        private val program: Int = link(BLIT_VS, BLIT_FS)
        private val texLoc = GLES30.glGetUniformLocation(program, "uTex")
        private var vao = 0

        fun create() {
            val arr = IntArray(1)
            GLES30.glGenVertexArrays(1, arr, 0)
            vao = arr[0]
        }

        fun draw(textureId: Int) {
            GLES30.glUseProgram(program)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
            GLES30.glUniform1i(texLoc, 0)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glBindVertexArray(0)
        }

        fun release() {
            if (vao != 0) {
                GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
                vao = 0
            }
            GLES30.glDeleteProgram(program)
        }
    }

    // ─── 纹理 ────────────────────────────────────────────────────────────────

    /** 查询各向异性过滤支持；返回 0 表示扩展不可用。 */
    fun queryMaxAnisotropy(): Float {
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: return 0f
        if (!ext.contains("GL_EXT_texture_filter_anisotropic")) return 0f
        val values = FloatArray(1)
        GLES30.glGetFloatv(0x84FF, values, 0) // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
        return values[0].let { if (it.isFinite() && it > 1f) it else 0f }
    }

    /** 上传像素临时直传缓冲（按 GL 线程复用；换行时整行大纹理不再每次分配数 MB 数组）。 */
    private class UploadScratch {
        var buffer: ByteBuffer? = null
        val textureIds = IntArray(1)
    }

    private val uploadScratch: ThreadLocal<UploadScratch> = ThreadLocal.withInitial { UploadScratch() }

    /**
     * 把一张白字（alpha 覆盖）Bitmap 上传为 sRGB 纹理。
     *
     * 片元只取纹理的 alpha 作为覆盖度（颜色由 uColor 决定），所以这里直接把位图像素拷入复用的
     * 直接缓冲上传，不再 `getPixels` + 逐像素转白 + `ByteArray` + `wrap` 四重临时分配。
     */
    fun uploadTextBitmap(bitmap: android.graphics.Bitmap, maxAnisotropy: Float): Int {
        val w = bitmap.width
        val h = bitmap.height
        val byteCount = w * h * 4
        val scratch = uploadScratch.get()
        var buf = scratch.buffer
        if (buf == null || buf.capacity() < byteCount) {
            buf = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
            scratch.buffer = buf
        }
        buf.clear()
        bitmap.copyPixelsToBuffer(buf)
        buf.position(0)
        buf.limit(byteCount)
        val id = scratch.textureIds
        GLES30.glGenTextures(1, id, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        // three.js 的 CanvasTexture 默认 generateMipmaps=true + LinearMipmapLinearFilter。
        // 用 trilinear mipmap 替代纯 LINEAR：远端缩小的文字（邻行）在无 mipmap 时会出现
        // 摩尔纹/百叶窗条纹，正是竖屏点阵块与横屏竖条纹的主要成因。
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        if (maxAnisotropy > 1f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, 0x84FE, kotlin.math.min(4f, maxAnisotropy))
        }
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_SRGB8_ALPHA8,
            w,
            h,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf,
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return id[0]
    }

    fun deleteTexture(id: Int) {
        if (id == 0) return
        val ids = uploadScratch.get().textureIds
        ids[0] = id
        GLES30.glDeleteTextures(1, ids, 0)
    }

    fun clearTransparent(clearAlpha: Float = 0f) {
        GLES30.glClearColor(0f, 0f, 0f, clearAlpha)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun makeFloatBuffer(data: FloatArray): FloatBuffer {
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).flip()
        return fb
    }

    fun logError(tag: String, message: String, t: Throwable) {
        Log.e(tag, message, t)
    }

    /** 记住 GL 错误只在调试用；正式路径不每帧查询。 */
    @Suppress("unused")
    fun checkGl(tag: String, where: String) {
        val err = GLES30.glGetError()
        if (err != GLES20.GL_NO_ERROR) Log.w(tag, "GL error 0x${Integer.toHexString(err)} at $where")
    }
}
