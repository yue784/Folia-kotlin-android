package dev.folia.gl

import android.opengl.GLES20
import com.otaliastudios.opengl.program.GlProgram

/**
 * 全屏三角形 pass：不带顶点缓冲，用 `gl_VertexID` 生成覆盖屏幕的三角形。
 *
 * 上游滤镜（Pixi 的 bloom / glitch / difference，three 的 bloom / FXAA / SMAA）
 * 本质都是「输入一张纹理，按片元着色器输出到另一张纹理」。这里只提供最薄的
 * 承载：一个 program + 一次 `glDrawArrays(GL_TRIANGLES, 0, 3)`。
 *
 * 片元着色器为 GLSL ES 3.00，统一约定：
 *  - `in vec2 vUv;` 屏幕 UV，左上原点；
 *  - `uniform sampler2D uTexture;` 输入纹理；
 *  - `out vec4 outColor;` 输出。
 */
class GlFullscreenPass(fragmentShader: String) {

    private val program = GlProgram(VERTEX_SHADER, fragmentShader)
    private val inputLocation = GLES20.glGetUniformLocation(program.handle, "uTexture")
    private var released = false

    /**
     * uniform 位置缓存：`glGetUniformLocation` 在驱动里是一次名字查找，
     * bloom 链每帧几十次，低端机上能占掉零点几毫秒。名字集合在 program 生命周期内固定，
     * 缓存不会失效（同一个 GL 线程使用）。
     */
    private val uniformLocations = HashMap<String, Int>(8)

    /** 取 uniform 位置；不存在时返回 -1（与 GL 语义一致，调用方自行判断）。 */
    fun uniform(name: String): Int = uniformLocations.getOrPut(name) {
        GLES20.glGetUniformLocation(program.handle, name)
    }

    /**
     * 绘制到当前绑定的帧缓冲。
     *
     * @param inputTexture 输入颜色纹理
     * @param blend 是否用加色混合（`ONE, ONE`）叠到当前帧缓冲；辉光合成要用，
     *              不叠的话上采样会把上一级的结果直接覆盖掉。
     * @param setUniforms 在 program 绑定后设置额外 uniform（例如半径、强度）
     */
    fun draw(
        inputTexture: Int,
        blend: Boolean = false,
        setUniforms: ((GlFullscreenPass) -> Unit)? = null,
    ) {
        check(!released) { "GlFullscreenPass 已释放" }
        program.bind()
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexture)
        GLES20.glUniform1i(inputLocation, 0)
        setUniforms?.invoke(this)
        if (blend) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        program.unbind()
    }

    /**
     * 预乘 alpha 合成绘制（`ONE, ONE_MINUS_SRC_ALPHA`）。
     *
     * Pixi 的滤镜默认是 normal 混合，在预乘 alpha 体系下就是这四个因子：
     * 把一张「带 alpha 的层」叠到已有底图（如天空）上，而不是加色或整片覆盖。
     * bloom 的 combine 输出正是这种预乘层，所以要走这条路叠回屏幕。
     */
    fun drawAlpha(inputTexture: Int, setUniforms: ((GlFullscreenPass) -> Unit)? = null) {
        check(!released) { "GlFullscreenPass 已释放" }
        program.bind()
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexture)
        GLES20.glUniform1i(inputLocation, 0)
        setUniforms?.invoke(this)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        program.unbind()
    }

    fun release() {
        if (released) return
        released = true
        program.release()
    }

    private companion object {
        /** 全屏三角形：三个顶点直接由顶点序号算出，覆盖 (-1,-1)..(1,1)。 */
        // 全屏三角形：三个顶点交出 (0,0) (2,0) (0,2)，屏幕内插值正好覆盖 0..1。
        // 不能用 `gl_VertexID << 1` / `& 2` 那套写法——GLSL ES 3.00 没有位运算符
        // （3.10 才加入），部分驱动会放过，真机按 3.00 严格判定直接编译失败。
        const val VERTEX_SHADER = """#version 300 es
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

/**
 * 后处理链：按顺序跑若干 [GlFullscreenPass]，中间结果用 2 张 FBO 轮转。
 *
 * 这是 Pixi 滤镜链与 three EffectComposer 的最小公共模型。样式只需要给出
 * 片元着色器清单与 uniform 设置，不需要自己管 ping-pong。
 */
class GlPostChain(private val fragmentShaders: List<String>) {

    private val pool = GlFramebufferPool(targetCount = 2)
    private val passes = fragmentShaders.map { GlFullscreenPass(it) }

    val passCount: Int get() = passes.size
    private var released = false

    /**
     * 依次执行所有 pass，返回最终纹理 id。
     *
     * 调用前源纹理已渲染完成；调用后帧缓冲解绑回默认目标。
     * 必须在 GL 线程调用。
     */
    fun render(sourceTexture: Int, widthPx: Int, heightPx: Int, capabilities: GlCapabilities? = null): Int =
        render(sourceTexture, widthPx, heightPx, capabilities) { _, _ -> }

    /**
     * 带自定义 uniform 的版本：每个 pass 执行前回调，调用方可按 index 设置参数。
     * 这是主入口；[render] 只是它的无参重载。
     */
    fun render(
        sourceTexture: Int,
        widthPx: Int,
        heightPx: Int,
        capabilities: GlCapabilities?,
        beforePass: (index: Int, pass: GlFullscreenPass) -> Unit,
    ): Int {
        check(!released) { "GlPostChain 已释放" }
        if (passes.isEmpty()) return sourceTexture
        pool.ensureSize(widthPx, heightPx, capabilities)

        var input = sourceTexture
        passes.forEachIndexed { index, pass ->
            val target = pool.next()
            target.bind()
            GLES20.glViewport(0, 0, target.width, target.height)
            pass.draw(input) {
                beforePass(index, pass)
            }
            input = target.textureId
        }
        GlRenderTarget.unbind()
        GLES20.glViewport(0, 0, widthPx, heightPx)
        return input
    }

    fun release() {
        if (released) return
        released = true
        passes.forEach { it.release() }
        pool.release()
    }

    companion object {
        /** 常用的直通片元着色器，兼作自定义滤镜的模板。 */
        const val PASSTHROUGH_FRAGMENT = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
out vec4 outColor;
void main() {
    outColor = texture(uTexture, vUv);
}
"""
    }
}
