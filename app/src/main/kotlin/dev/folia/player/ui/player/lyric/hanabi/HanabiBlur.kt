package dev.folia.player.ui.player.lyric.hanabi

import android.opengl.GLES20
import android.opengl.GLES30
import dev.folia.gl.GlFramebufferPool
import dev.folia.gl.GlFullscreenPass
import dev.folia.gl.GlRenderTarget
import kotlin.math.max

/**
 * 段落转场的模糊（上游 Pixi 的 `BlurFilter`，见 `hanabiSceneEntry.ts:applyHanabiLayerFrame`）。
 *
 * 一个场景单元不能直接画到屏幕上再模糊——那会把夜空底和别的段落一起糊掉。所以：
 *  1. [beginScene] 把整个单元画进一张全屏离屏纹理；
 *  2. [blur] 在半分辨率上做可分离高斯（每轮横一遍、竖一遍，ping-pong 两张 FBO）；
 *  3. 调用方把结果贴回屏幕。
 *
 * 上游用的是 `strength`（逻辑像素）+ `quality: 3`、半分辨率；这里同样是半分辨率，
 * 强度按轮数分档：弱模糊两轮就够，强模糊三轮才不出现方块状的核。
 */
class HanabiBlur {

    private val pool = GlFramebufferPool(targetCount = 2)
    private val pass = GlFullscreenPass(FRAGMENT)

    private var scene: GlRenderTarget? = null
    private var width = 0
    private var height = 0

    /** 池里的目标尺寸；模糊半径要按它换成纹素。 */
    private val halfWidth: Int get() = pool.width
    private val halfHeight: Int get() = pool.height

    fun ensureSize(w: Int, h: Int) {
        val safeW = max(1, w)
        val safeH = max(1, h)
        if (scene != null && width == safeW && height == safeH) return
        scene?.release()
        scene = GlRenderTarget(safeW, safeH, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        pool.ensureSize(max(1, safeW / 2), max(1, safeH / 2))
        width = safeW
        height = safeH
    }

    /** 绑定离屏目标并清空：接着用 [HanabiBatch] 正常画这个单元。 */
    fun beginScene() {
        val target = scene ?: return
        target.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /**
     * 把刚画好的单元模糊开，返回结果纹理（半分辨率、预乘 alpha）。
     *
     * @param strength 逻辑像素的模糊强度（与上游同一个量纲）。
     */
    fun blur(strength: Double): Int {
        val target = scene ?: return 0
        // 半分辨率上一个纹素是 2 个逻辑像素；五点核的 1.3846 / 3.2308 系数是按 sigma = 2 纹素推的，
        // 所以步长取 sigma 的一半。
        val sigma = (strength * 0.25).coerceAtLeast(0.35)
        val rounds = if (strength > 6) 3 else 2
        var input = target.textureId
        repeat(rounds) {
            input = run(input, sigma * 0.5 / max(1, halfWidth), 0.0)
            input = run(input, 0.0, sigma * 0.5 / max(1, halfHeight))
        }
        return input
    }

    /** 解绑离屏目标，把视口还给屏幕。 */
    fun end() {
        GlRenderTarget.unbind()
        GLES20.glViewport(0, 0, width, height)
    }

    fun release() {
        scene?.release()
        scene = null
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
        /** 五点可分离高斯（线性采样把九次采样压成五次）。 */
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
