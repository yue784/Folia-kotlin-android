package dev.folia.player.ui.player.lyric.hanabi

import android.opengl.GLES20
import android.opengl.GLES30
import dev.folia.gl.GlFullscreenPass
import dev.folia.gl.GlRenderTarget
import kotlin.math.max

/**
 * 全屏辉光（对齐上游 `pixi/bloomFilter.ts` + `hanabiScreenBloom.ts`）。
 *
 * 上游把 bloom 挂在**透明的 sceneLayer** 上，夜空在它下面单独画、不进 bloom：
 *  1. 亮部提取（阈值 + 软膝）→ 逐级半分辨率降采样；
   *  2. 上采样从最小一级往回，每级 `up(更小) + same(本级降采样) * spread`；
 *  3. combine：`rgb = base + glow*(1-base.a*0.5)` + 峰值压缩，输出带 alpha 的预乘层；
   *  4. 用 normal（预乘）混合叠回天空。
 *
 * 两个之前踩过的坑，这里都按上游修掉：
 *  - **sky 不进 bloom**：base 必须是透明 sceneLayer（alpha 表达覆盖），否则夜空 area 的 base.a=1
    会让辉光处处减半、白卡被当不透明底整片烧白；
 *  - **上采样要带同级权重 spread**（0.85），否则比上游亮约 18%。
 *
 * 降采样链 `downs[0..4]` 保持降采样结果纯净；上采样写到独立的 `ups` 链，
 * 每级 `up + same*spread`，最后一次的 `ups[0]`（1/2 分辨率）就是最终辉光。
 */
class HanabiBloom(private val levels: Int = LEVELS) {

    private var base: GlRenderTarget? = null
    private val downs = ArrayList<GlRenderTarget>(LEVELS)
    private val ups = ArrayList<GlRenderTarget>(LEVELS)

    private val downPass = GlFullscreenPass(DOWN)
    private val upPass = GlFullscreenPass(UP)
    private val copyPass = GlFullscreenPass(COPY)
    private val combinePass = GlFullscreenPass(COMBINE)

    private var width = 0
    private var height = 0

    /** 场景要画进去的那张全屏目标；段落模糊切换 FBO 之后要重新绑定它。 */
    val sceneTarget: GlRenderTarget? get() = base

    /**
     * 分配或复用的辉光目标。
     *
     * @param scale 目标相对全屏的倍率（画质档降档时 < 1：烟花层按更低分辨率离屏，辉光链也跟着变小）
     */
    fun ensureSize(w: Int, h: Int, scale: Double = 1.0) {
        val factor = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val safeW = max(1, Math.round(w * factor).toInt())
        val safeH = max(1, Math.round(h * factor).toInt())
        if (base != null && width == safeW && height == safeH) return
        releaseTargets()
        base = GlRenderTarget(safeW, safeH, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        var lw = safeW
        var lh = safeH
        repeat(max(1, levels)) {
            lw = max(1, lw / 2)
            lh = max(1, lh / 2)
            downs += GlRenderTarget(lw, lh, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        }
        // 上采样目标：每级尺寸 = 对应降采样级，最后一级（最小）不需要目标。
        for (i in 0 until downs.size - 1) {
            val like = downs[i]
            ups += GlRenderTarget(like.width, like.height, GLES30.GL_RGBA8, GLES20.GL_UNSIGNED_BYTE)
        }
        width = safeW
        height = safeH
    }

    /**
     * 绑定全屏目标并清空。bloom 的输入永远是**透明的 sceneLayer**（未画到的地方 alpha=0），
     * 天空不进这一层——这是对齐上游的关键：这样夜空 area 的辉光能全量晕开，
     * 白卡（不透明、alpha=1）只吃一半辉光，不会一片死白。
     */
    fun begin() {
        val target = base ?: return
        target.bind()
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /**
     * 跑完辉光链，返回 1/2 分辨率的最终辉光纹理（没有可用的目标时返回 0）。
     *
     * @param threshold 亮部阈值：低于它的像素完全不发光（上游全屏 bloom 用 0.5）
     * @param knee 软膝宽度，让阈值附近平滑过渡，避免出现一圈硬边
     */
    fun end(threshold: Double, knee: Double): Int {
        val source = base ?: return 0
        if (downs.isEmpty()) return 0

        // ── 降采样：第一级带阈值/软膝，其余只做 2×2 盒式缩小。结果留在 downs 里当 same。 ──
        var input = source.textureId
        var iw = source.width
        var ih = source.height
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

        // ── 上采样：从最小级往上，每级 = 8 点帐篷(current) + same(downs[i]) * spread。 ──
        // 输出写进独立的 ups[i]（尺寸与 downs[i] 一致），不污染 downs 的降采样结果。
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
                GLES20.glUniform1f(p.uniform("uSpread"), SPREAD.toFloat())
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
        return current
    }

    /**
     * 把透明 sceneLayer 与辉光合成到目标帧缓冲（默认屏幕），用**预乘 alpha**叠加。
     *
     * @param tint 辉光的色偏（上游全屏层用 [1, 0.95, 0.98]，烟花层用暖白）
     * @param frameBuffer 目标 FBO；0 = 屏幕
     * @param opaqueSource true = 全屏场景层（走 combine + 预乘叠加）；
     *                     false = 透明光场（烟花层，原图与辉光都加色叠回）
     */
    fun composite(
        bloomTexture: Int,
        strength: Double,
        tint: FloatArray = floatArrayOf(1f, 1f, 1f),
        frameBuffer: Int = 0,
        opaqueSource: Boolean = true,
        destWidth: Int = -1,
        destHeight: Int = -1,
    ) {
        val target = base ?: return
        if (frameBuffer == 0) GlRenderTarget.unbind() else GlRenderTarget.bindFramebuffer(frameBuffer)
        // 画质档把辉光层画小了，合成时要按目标帧缓冲的尺寸铺满（线性采样放大回原尺寸）。
        GLES20.glViewport(0, 0, if (destWidth > 0) destWidth else target.width, if (destHeight > 0) destHeight else target.height)
        if (opaqueSource) {
            // 全屏层：一次采样 base + glow，走上游的预乘 + 峰值压缩；结果带 alpha，用
            // 预乘混合（ONE, ONE_MINUS_SRC_ALPHA）叠回屏幕上的天空。
            combinePass.drawAlpha(target.textureId) { p ->
                GLES20.glUniform1f(p.uniform("uScale"), strength.toFloat())
                GLES20.glUniform3f(p.uniform("uTint"), tint[0], tint[1], tint[2])
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (bloomTexture == 0) target.textureId else bloomTexture)
                GLES20.glUniform1i(p.uniform("uAdd"), 1)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        } else {
            // 透明光场（烟花层）：原图与辉光都用加色叠加，不能直写（直写会盖掉透明部分）。
            copyPass.draw(target.textureId, blend = true) { p ->
                GLES20.glUniform1f(p.uniform("uScale"), 1f)
                GLES20.glUniform3f(p.uniform("uTint"), 1f, 1f, 1f)
            }
            if (bloomTexture == 0 || strength <= 0.001) return
            copyPass.draw(bloomTexture, blend = true) { p ->
                GLES20.glUniform1f(p.uniform("uScale"), strength.toFloat())
                GLES20.glUniform3f(p.uniform("uTint"), tint[0], tint[1], tint[2])
            }
        }
    }

    fun release() {
        releaseTargets()
        downPass.release()
        upPass.release()
        copyPass.release()
        combinePass.release()
        width = 0
        height = 0
    }

    private fun releaseTargets() {
        downs.forEach { it.release() }
        downs.clear()
        ups.forEach { it.release() }
        ups.clear()
        base?.release()
        base = null
    }

    private companion object {

        /** 降采样级数：5 级在 1080 宽上最小一级约 33px，光晕足够宽。 */
        const val LEVELS = 5

        /** 每级上采样时同级降采样结果的权重（上游 bloomFilter.ts 的 spread）。 */
        const val SPREAD = 0.85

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

        /**
         * 8 点帐篷核上采样：每级 = up(current) + same * spread（对齐上游 upFragment）。
         * uTexel 用 current（更小一级）的 texel，帐篷核张开更宽；same 与输出同尺寸，
         * 用同一 vUv 采样即可。
         */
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
         * 透明 sceneLayer + 辉光合成（上游 bloomFilter.ts 的 combineFragment）。
         *
         * 一次 draw 同时采样 base（uTexture / unit0）与 glow（uAdd / unit1）：
         *  - 辉光按底色 alpha 预乘（1 - base.a * 0.5）：不透明的白卡只吃一半辉光；
         *  - 超过 1 时按最大通道整体缩回、保留色相，只让一小部分转白（防死白块）。
         * 输出仍是预乘色（rgb 已含 alpha），由 drawAlpha 用 ONE, ONE_MINUS_SRC_ALPHA
         * 叠回屏幕上的天空——与 Pixi filter 的 normal 混合一致。
         * uScale <= 0 时直通 base。
         */
        const val COMBINE = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform sampler2D uAdd;
uniform float uScale;
uniform vec3 uTint;
out vec4 outColor;
void main() {
    vec4 base = texture(uTexture, vUv);
    if (uScale <= 0.001) {
        outColor = base;
        return;
    }
    vec3 g = texture(uAdd, vUv).rgb * uScale * uTint;
    vec3 rgb = base.rgb + g * (1.0 - base.a * 0.5);
    float peak = max(max(rgb.r, rgb.g), rgb.b);
    if (peak > 1.0) rgb = mix(rgb / peak, vec3(1.0), 0.2 * (1.0 - 1.0 / peak));
    float a = base.a + max(max(g.r, g.g), g.b) * (1.0 - base.a);
    outColor = vec4(rgb, min(max(a, max(max(rgb.r, rgb.g), rgb.b)), 1.0));
}
"""

        /** 辉光纹理直通 + 强度 + 色偏：透明光场（烟花层）加色合成时用。 */
        const val COPY = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform float uScale;
uniform vec3 uTint;
out vec4 outColor;
void main() {
    vec4 c = texture(uTexture, vUv);
    outColor = vec4(c.rgb * uScale * uTint, c.a);
}
"""
    }
}