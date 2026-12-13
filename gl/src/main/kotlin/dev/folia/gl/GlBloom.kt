package dev.folia.gl

import android.opengl.GLES20
import android.opengl.GLES30
import kotlin.math.max

/**
 * 参数化的全屏辉光：亮部提取 → 逐级降采样 → 帐篷上采样 → 预乘合成。
 *
 * 与 `hanabi` 包里的 `HanabiBloom` 是同一套算法（对齐上游 `pixi/bloomFilter.ts`），区别只在于：
 *  - **级数与 spread 是构造参数**：绘光的图形组要 6 级 / 0.9，文字组要 5 级 / 0.95；
 *  - **不自带 base 目标**：输入是别人画好的纹理，输出是一张辉光纹理，合成目标也由调用方决定。
 *    绘光有两组独立的 bloom，各自要合成回自己的层，再一起叠到屏幕上，用不了「就地覆盖」的写法。
 *
 * 必须在 GL 线程使用。
 */
class GlBloom(
    private val levels: Int = 5,
    private val spread: Double = 0.85,
) {

    private val downs = ArrayList<GlRenderTarget>(levels)
    private val ups = ArrayList<GlRenderTarget>(max(0, levels - 1))

    private val downPass = GlFullscreenPass(DOWN)
    private val upPass = GlFullscreenPass(UP)
    private val combinePass = GlFullscreenPass(COMBINE)

    private var width = 0
    private var height = 0
    private var released = false

    val targetWidth: Int get() = width
    val targetHeight: Int get() = height

    fun ensureSize(w: Int, h: Int) {
        check(!released) { "GlBloom 已释放" }
        val safeW = max(1, w)
        val safeH = max(1, h)
        if (width == safeW && height == safeH && downs.isNotEmpty()) return
        releaseTargets()
        var lw = safeW
        var lh = safeH
        repeat(levels) {
            lw = max(1, lw / 2)
            lh = max(1, lh / 2)
            downs += GlRenderTarget(lw, lh, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        }
        // 上采样目标：每级尺寸 = 对应降采样级；最小一级不需要目标。
        for (i in 0 until downs.size - 1) {
            val like = downs[i]
            ups += GlRenderTarget(like.width, like.height, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        }
        width = safeW
        height = safeH
    }

    /**
     * 跑完辉光链，返回 1/2 分辨率的辉光纹理（0 = 不可用）。
     *
     * @param sourceTexture 已经画好的源纹理（尺寸须与 [ensureSize] 一致）
     * @param threshold 亮部阈值
     * @param knee 软膝宽度
     */
    fun render(sourceTexture: Int, threshold: Double, knee: Double): Int {
        if (released || downs.isEmpty() || sourceTexture == 0) return 0

        // ── 降采样：第一级带阈值/软膝，其余只做 2×2 盒式缩小。 ──
        var input = sourceTexture
        var iw = width
        var ih = height
        for (i in downs.indices) {
            val target = downs[i]
            target.bind()
            val tx = 1.0f / iw
            val ty = 1.0f / ih
            val prefilter = i == 0
            downPass.draw(input) { p ->
                GLES20.glUniform2f(p.uniform("uTexel"), tx, ty)
                GLES20.glUniform1f(p.uniform("uThreshold"), threshold.toFloat())
                GLES20.glUniform1f(p.uniform("uKnee"), knee.toFloat())
                GLES20.glUniform1f(p.uniform("uPrefilter"), if (prefilter) 1f else 0f)
            }
            input = target.textureId
            iw = target.width
            ih = target.height
        }

        // ── 上采样：从最小级往上，每级 = 8 点帐篷(current) + same * spread。 ──
        var current = downs[downs.size - 1].textureId
        var cw = downs[downs.size - 1].width
        var ch = downs[downs.size - 1].height
        for (i in downs.size - 2 downTo 0) {
            val same = downs[i]
            val target = ups[i]
            target.bind()
            val tx = 1.0f / cw
            val ty = 1.0f / ch
            upPass.draw(current) { p ->
                GLES20.glUniform2f(p.uniform("uTexel"), tx, ty)
                GLES20.glUniform1f(p.uniform("uSpread"), spread.toFloat())
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, same.textureId)
                GLES20.glUniform1i(p.uniform("uAdd"), 1)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            current = target.textureId
            cw = target.width
            ch = target.height
        }
        GlRenderTarget.unbind()
        return current
    }

    /**
     * 把源层与辉光合成到 [frameBuffer]（0 = 屏幕），用**预乘 alpha** 叠上去。
     *
     * 源层与辉光都乘 [strength] 之外的 [layerAlpha]（段落整体淡出用），
     * 这样辉光不会比底层更亮，转场时不会出现「字没了光晕还在」。
     */
    fun composite(
        sourceTexture: Int,
        glowTexture: Int,
        strength: Double,
        frameBuffer: Int = 0,
        viewportWidth: Int = width,
        viewportHeight: Int = height,
        layerAlpha: Double = 1.0,
        tint: FloatArray = floatArrayOf(1f, 1f, 1f),
    ) {
        if (released) return
        if (frameBuffer == 0) GlRenderTarget.unbind() else GlRenderTarget.bindFramebuffer(frameBuffer)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        val scale = if (strength > 0.0) strength else 0.0
        combinePass.drawAlpha(sourceTexture) { p ->
            GLES20.glUniform1f(p.uniform("uScale"), scale.toFloat())
            GLES20.glUniform1f(p.uniform("uLayerAlpha"), layerAlpha.toFloat())
            GLES20.glUniform3f(p.uniform("uTint"), tint[0], tint[1], tint[2])
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (glowTexture == 0) sourceTexture else glowTexture)
            GLES20.glUniform1i(p.uniform("uAdd"), 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    fun release() {
        if (released) return
        released = true
        releaseTargets()
        downPass.release()
        upPass.release()
        combinePass.release()
        width = 0
        height = 0
    }

    private fun releaseTargets() {
        downs.forEach { it.release() }
        downs.clear()
        ups.forEach { it.release() }
        ups.clear()
        width = 0
        height = 0
    }

    private companion object {
        const val DOWN = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform vec2 uTexel;
uniform float uThreshold;
uniform float uKnee;
uniform float uPrefilter;
out vec4 outColor;
void main() {
    vec4 sum = texture(uTexture, vUv) * 4.0;
    sum += texture(uTexture, vUv + uTexel * vec2(-1.0, -1.0));
    sum += texture(uTexture, vUv + uTexel * vec2(1.0, -1.0));
    sum += texture(uTexture, vUv + uTexel * vec2(-1.0, 1.0));
    sum += texture(uTexture, vUv + uTexel * vec2(1.0, 1.0));
    vec4 c = sum / 8.0;
    if (uPrefilter > 0.5) {
        float br = max(c.r, max(c.g, c.b));
        float knee = max(uKnee, 1e-4);
        float soft = clamp(br - uThreshold + knee, 0.0, 2.0 * knee);
        soft = soft * soft / (4.0 * knee);
        float contrib = max(soft, br - uThreshold) / max(br, 1e-4);
        c *= clamp(contrib, 0.0, 1.0);
    }
    outColor = c;
}
"""

        const val UP = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform sampler2D uAdd;
uniform vec2 uTexel;
uniform float uSpread;
out vec4 outColor;
void main() {
    vec2 hp = uTexel;
    vec4 sum = texture(uTexture, vUv + vec2(-2.0 * hp.x, 0.0));
    sum += texture(uTexture, vUv + vec2(-hp.x, hp.y)) * 2.0;
    sum += texture(uTexture, vUv + vec2(0.0, 2.0 * hp.y));
    sum += texture(uTexture, vUv + vec2(hp.x, hp.y)) * 2.0;
    sum += texture(uTexture, vUv + vec2(2.0 * hp.x, 0.0));
    sum += texture(uTexture, vUv + vec2(hp.x, -hp.y)) * 2.0;
    sum += texture(uTexture, vUv + vec2(0.0, -2.0 * hp.y));
    sum += texture(uTexture, vUv + vec2(-hp.x, -hp.y)) * 2.0;
    vec4 up = sum / 12.0;
    vec4 same = texture(uAdd, vUv);
    outColor = up + same * uSpread;
}
"""

        /**
         * 源层 + 辉光合成（对齐上游 combineFragment）。输出预乘色，alpha 取三通道最大值与 base.a 的合并。
         * uLayerAlpha 同时作用于底色与辉光；uScale <= 0 时只输出底色。
         */
        const val COMBINE = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform sampler2D uAdd;
uniform float uScale;
uniform float uLayerAlpha;
uniform vec3 uTint;
out vec4 outColor;
void main() {
    vec4 base = texture(uTexture, vUv) * uLayerAlpha;
    vec3 g = vec3(0.0);
    if (uScale > 0.001) {
        g = texture(uAdd, vUv).rgb * uScale * uTint * uLayerAlpha;
    }
    vec3 rgb = base.rgb + g * (1.0 - base.a * 0.5);
    float peak = max(max(rgb.r, rgb.g), rgb.b);
    if (peak > 1.0) rgb = mix(rgb / peak, vec3(1.0), 0.2 * (1.0 - 1.0 / peak));
    float a = base.a + max(max(g.r, g.g), g.b) * (1.0 - base.a);
    outColor = vec4(rgb, min(max(a, max(max(rgb.r, rgb.g), rgb.b)), 1.0));
}
"""
    }
}
