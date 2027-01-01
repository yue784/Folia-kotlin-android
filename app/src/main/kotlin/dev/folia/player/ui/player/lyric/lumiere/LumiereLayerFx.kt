package dev.folia.player.ui.player.lyric.lumiere

import android.opengl.GLES20
import dev.folia.gl.GlFramebufferPool
import dev.folia.gl.GlFullscreenPass
import kotlin.math.max

/**
 * 段落转场的图层模糊（对齐上游 `lumiereSceneEntry.ts` 的 `BlurFilter`）。
 *
 * 与花火的 `HanabiBlur` 同一套做法：场景先合成到一张全屏离屏纹理（整层），再在半分辨率上
 * 做可分离高斯（每轮横一遍、竖一遍，ping-pong 两张 FBO），最后贴回屏幕。
 * 输入已经是一张完整的层纹理，所以这里不再自带场景目标。
 */
class LumiereLayerBlur {

    private val pool = GlFramebufferPool(targetCount = 2)
    private val pass = GlFullscreenPass(FRAGMENT)

    private var width = 0
    private var height = 0
    private var released = false

    private val halfWidth: Int get() = pool.width
    private val halfHeight: Int get() = pool.height

    fun ensureSize(w: Int, h: Int) {
        if (released) return
        val safeW = max(1, w)
        val safeH = max(1, h)
        if (width == safeW && height == safeH && pool.isReady) return
        width = safeW
        height = safeH
        pool.ensureSize(max(1, safeW / 2), max(1, safeH / 2))
    }

    /**
     * 把整层纹理模糊开，返回结果纹理（半分辨率、预乘 alpha）。
     *
     * @param strength 模糊强度（与 `HanabiBlur` 同量纲：传逻辑像素强度 × 画布/逻辑倍率，
     *                 使屏幕上的高斯标准差等于上游 `BlurFilter.strength`）。
     */
    fun blur(inputTexture: Int, strength: Double): Int {
        if (released || inputTexture == 0 || strength <= 0.0) return inputTexture
        val sigma = max(0.35, strength * 0.25)
        val rounds = if (strength > 6.0) 3 else 2
        var input = inputTexture
        repeat(rounds) {
            input = run(input, sigma * 0.5 / max(1, halfWidth), 0.0)
            input = run(input, 0.0, sigma * 0.5 / max(1, halfHeight))
        }
        return input
    }

    fun release() {
        if (released) return
        released = true
        pool.release()
        pass.release()
        width = 0
        height = 0
    }

    private fun run(input: Int, stepX: Double, stepY: Double): Int {
        val target = pool.next()
        target.bind()
        pass.draw(input) { p ->
            GLES20.glUniform2f(p.uniform("uStep"), stepX.toFloat(), stepY.toFloat())
        }
        return target.textureId
    }

    private companion object {
        /** 五点可分离高斯（线性采样把九次采样压成五次），与上游 BlurFilter 的观感一致。 */
        const val FRAGMENT = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform vec2 uStep;
out vec4 outColor;
void main() {
    vec4 color = texture(uTexture, vUv) * 0.2270270270;
    color += texture(uTexture, vUv + uStep * 1.3846153846) * 0.3162162162;
    color += texture(uTexture, vUv - uStep * 1.3846153846) * 0.3162162162;
    color += texture(uTexture, vUv + uStep * 3.2307692308) * 0.0702702703;
    color += texture(uTexture, vUv - uStep * 3.2307692308) * 0.0702702703;
    outColor = color;
}
"""
    }
}

/**
 * 把一整层场景纹理按「以画面中心为原点缩放 + 整体透明度」叠到当前帧缓冲（预乘 alpha）。
 * 对应上游 holder 的 `pivot = (width/2, height/2)`、`scale`、`alpha`。
 */
internal const val LUMIERE_LAYER_SHADER = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform float uScale;
uniform float uAlpha;
out vec4 outColor;
void main() {
    vec2 uv = (vUv - 0.5) / max(uScale, 0.0001) + 0.5;
    vec4 color = texture(uTexture, clamp(uv, 0.0, 1.0));
    outColor = color * uAlpha;
}
"""
