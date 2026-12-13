package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import dev.folia.gl.GlCapabilities
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 主题 → 窗外夜景配色（0..1 RGB），与上游 `nebbiaPalette.ts` 一致。 */
class NebbiaPalette(
    val sky0: FloatArray,
    val sky1: FloatArray,
    val la: FloatArray,
    val lb: FloatArray,
    val lc: FloatArray,
)

/** 主着色器每帧的 uniform。 */
class NebbiaFrameUniforms(
    val time: Double,
    val bus: Double,
    val neon: Double,
    val sceneShiftX: Double,
    val sceneShiftY: Double,
    val spotSrcX: Double,
    val spotSrcY: Double,
    val spotSrc2X: Double,
    val spotSrc2Y: Double,
    val spotTgtX: Double,
    val spotTgtY: Double,
    val spotR: Double,
    val spotI: Double,
    val scenery: Int,
    val mist: Double,
    val edge: Double,
    val refract: Double,
    val glint: Double,
    val glassShiftX: Double,
    val glassShiftY: Double,
)

/**
 * 雾笺的 GLES 3.0 渲染器（移植上游 `nebbiaGl.ts`）：
 *  - 擦痕遮罩（R8，半分辨率，实例化线段，混合取最大值）；
 *  - 擦痕边 / 雨点水珠、雾上凝结水珠（两张 RGBA8 水珠纹理）；
 *  - 哈气白气（1/4 分辨率 RGBA8，画布内容变了才上传）；
 *  - 雾的预渲染（RGBA16F，1/4、1/8；不支持浮点渲染目标时主画面自己算）；
 *  - 主画面（雾、擦痕、水珠折射合成）；
 *  - 静态噪声纹理（RGBA8，改尺寸算一次）。
 */
class NebbiaGl(private val context: Context) {

    private var mainProg = 0
    private var fogProg = 0
    private var spriteProg = 0
    private var maskProg = 0
    private var noiseProg = 0

    private var fogOk = false
    private var spriteReady = false

    private var quadVao = 0
    private var maskVao = 0
    private var spriteVao = 0
    private var maskBuf = 0
    private var instBuf = 0
    private var cornerBuf = 0

    private var maskTex = 0
    private var maskFbo = 0
    private var dropTex = 0
    private var dropFbo = 0
    private var fieldTex = 0
    private var fieldFbo = 0
    private var breathTex = 0
    private var breathFbo = 0
    private var noiseTex = 0
    private var noiseFbo = 0
    private var fogBlurTex = 0
    private var fogBlurFbo = 0
    private var fogGlowTex = 0
    private var fogGlowFbo = 0
    private var spriteTex = 0

    private var maskW = 1
    private var maskH = 1
    private var canvasW = 1
    private var canvasH = 1
    private var widthDp = 1.0
    private var heightDp = 1.0

    private var noiseW = 0
    private var noiseH = 0
    private var noiseDirty = false
    private var noiseOk = false

    private var breathVersion = -1
    private var breathW = 0
    private var breathH = 0
    private var fieldValid = false

    private val locs = HashMap<Long, Int>()
    private var instData = FloatArray(0)

    fun create(caps: GlCapabilities) {
        fogOk = caps.supportsFloatColorBuffer && probeFogFramebuffer()
        mainProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.mainFs(fogOk), mapOf("aPos" to 0))
        if (fogOk) fogProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.FOG_FS, mapOf("aPos" to 0))
        spriteProg = buildProgram(
            NebbiaShaders.SPRITE_VS, NebbiaShaders.SPRITE_FS,
            mapOf("aCorner" to 0, "aRect" to 1, "aParam" to 2),
        )
        maskProg = buildProgram(
            NebbiaShaders.MASK_VS, NebbiaShaders.MASK_FS,
            mapOf("aCorner" to 0, "aSeg" to 1, "aParam" to 2),
        )
        noiseProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.NOISE_FS, mapOf("aPos" to 0))
        createGeometry()
        createSamplerTextures()
        bindSamplers()
        loadSprite()
    }

    private fun probeFogFramebuffer(): Boolean {
        val tex = IntArray(1)
        val fb = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, 1, 1, 0,
            GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null,
        )
        GLES30.glGenFramebuffers(1, fb, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, tex[0], 0,
        )
        val ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDeleteFramebuffers(1, fb, 0)
        GLES30.glDeleteTextures(1, tex, 0)
        return ok
    }

    private fun createGeometry() {
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        quadVao = vao[0]
        val buf = IntArray(1)
        GLES30.glGenBuffers(1, buf, 0)
        cornerBuf = buf[0]
        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cornerBuf)
        bufferData(
            GLES30.GL_ARRAY_BUFFER,
            floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)),
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        // 遮罩实例
        GLES30.glGenVertexArrays(1, vao, 0)
        maskVao = vao[0]
        GLES30.glBindVertexArray(maskVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cornerBuf)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glGenBuffers(1, buf, 0)
        maskBuf = buf[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, maskBuf)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 24, 16)
        GLES30.glVertexAttribDivisor(2, 1)

        // 水珠精灵实例
        GLES30.glGenVertexArrays(1, vao, 0)
        spriteVao = vao[0]
        GLES30.glBindVertexArray(spriteVao)
        val quad = IntArray(1)
        GLES30.glGenBuffers(1, quad, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quad[0])
        bufferData(
            GLES30.GL_ARRAY_BUFFER,
            floatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)),
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glGenBuffers(1, buf, 0)
        instBuf = buf[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instBuf)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 24, 16)
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glBindVertexArray(0)
    }

    private fun createSamplerTextures() {
        maskTex = makeTex(2)
        maskFbo = makeFbo(maskTex)
        dropTex = makeTex(3)
        dropFbo = makeFbo(dropTex)
        fieldTex = makeTex(4)
        fieldFbo = makeFbo(fieldTex)
        spriteTex = makeTex(5)
        breathTex = makeTex(8)
        breathFbo = makeFbo(breathTex)
        noiseTex = makeTex(15)
        noiseFbo = makeFbo(noiseTex)
    }

    private fun bindSamplers() {
        GLES30.glUseProgram(mainProg)
        GLES30.glUniform1i(loc(mainProg, "uMask"), 2)
        GLES30.glUniform1i(loc(mainProg, "uDrop"), 3)
        GLES30.glUniform1i(loc(mainProg, "uField"), 4)
        GLES30.glUniform1i(loc(mainProg, "uBreath"), 8)
        GLES30.glUniform1i(loc(mainProg, "uNoise"), 15)
        if (fogOk) {
            GLES30.glUniform1i(loc(mainProg, "uFogBlur"), 6)
            GLES30.glUniform1i(loc(mainProg, "uFogGlow"), 7)
        }
        GLES30.glUniform1f(loc(mainProg, "uBreathThick"), 0.7f)
        GLES30.glUniform1i(loc(mainProg, "uSeeThrough"), 0)
        GLES30.glUseProgram(spriteProg)
        GLES30.glUniform1i(loc(spriteProg, "uSprite"), 5)
        GLES30.glUseProgram(0)
    }

    fun resize(widthPx: Int, heightPx: Int, density: Float) {
        canvasW = max(1, widthPx)
        canvasH = max(1, heightPx)
        widthDp = canvasW / density.toDouble()
        heightDp = canvasH / density.toDouble()
        maskW = max(1, (canvasW * 0.5f).roundToInt())
        maskH = max(1, (canvasH * 0.5f).roundToInt())
        fieldValid = false

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, maskW, maskH, 0,
            GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, null,
        )
        attach(maskFbo, maskTex)

        for ((unit, tex) in listOf(3 to dropTex, 4 to fieldTex)) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, widthDp.roundToInt(), heightDp.roundToInt(), 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
        }
        attach(dropFbo, dropTex)
        attach(fieldFbo, fieldTex)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 8)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, breathTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
            max(1, (widthDp * 0.25).roundToInt()), max(1, (heightDp * 0.25).roundToInt()), 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
        )
        attach(breathFbo, breathTex)
        breathVersion = -1
        breathW = 0
        breathH = 0

        var maxTex = 2048
        val arr = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, arr, 0)
        if (arr[0] > 0) maxTex = arr[0]
        noiseOk = canvasW <= maxTex && canvasH <= maxTex
        if (noiseOk) {
            noiseW = canvasW
            noiseH = canvasH
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 15)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, noiseTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, noiseW, noiseH, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            attach(noiseFbo, noiseTex)
            noiseDirty = true
        }

        if (fogOk) {
            val fw = max(1, (canvasW / 4.0).roundToInt())
            val fh = max(1, (canvasH / 4.0).roundToInt())
            val blur = allocFog(fogBlurTex, fogBlurFbo, 6, fw, fh)
            fogBlurTex = blur.first
            fogBlurFbo = blur.second
            val gw = max(1, (canvasW / 8.0).roundToInt())
            val gh = max(1, (canvasH / 8.0).roundToInt())
            val glow = allocFog(fogGlowTex, fogGlowFbo, 7, gw, gh)
            fogGlowTex = glow.first
            fogGlowFbo = glow.second
        }
    }

    private fun allocFog(tex: Int, fbo: Int, unit: Int, w: Int, h: Int): Pair<Int, Int> {
        val t = if (tex == 0) makeTex(unit) else tex
        val f = if (fbo == 0) makeFbo(t) else fbo
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0,
            GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null,
        )
        attach(f, t)
        return t to f
    }

    fun render(
        mask: NebbiaSegments,
        breath: NebbiaBreathMask?,
        drops: List<Float>,
        field: List<Float>,
        uniforms: NebbiaFrameUniforms,
        palette: NebbiaPalette,
        maskScale: Double,
        breathActive: Boolean,
    ) {
        // 1) 擦痕遮罩
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, maskFbo)
        GLES30.glViewport(0, 0, maskW, maskH)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (mask.count > 0) {
            GLES30.glUseProgram(maskProg)
            GLES30.glBindVertexArray(maskVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, maskBuf)
            bufferData(
                GLES30.GL_ARRAY_BUFFER,
                floatBuffer(mask.data, mask.count * NebbiaSegments.SEGMENT_FLOATS),
                GLES30.GL_DYNAMIC_DRAW,
            )
            GLES30.glUniform2f(loc(maskProg, "uView"), maskW.toFloat(), maskH.toFloat())
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendEquation(GLES30.GL_MAX)
            // 上游 WebGL 从不改 blendFunc，默认就是 (ONE, ZERO)，于是 MAX 就是纯取大。
            // 这里必须显式写回来：否则会继承上一帧水珠的 (ONE_MINUS_DST_COLOR, ONE_MINUS_SRC_COLOR)，
            // MAX 方程下每叠一段就自乘一次 (1-dst)，笔画密集处衰减到 0，整片雾一个字都擦不出来。
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ZERO)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, mask.count)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindVertexArray(0)
        }

        // 2) 白气
        if (breath != null && breathActive && breath.version != breathVersion) {
            val bmp = breath.bitmap
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 8)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, breathTex)
            if (bmp.width == breathW && bmp.height == breathH) {
                GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
            } else {
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                breathW = bmp.width
                breathH = bmp.height
            }
            breathVersion = breath.version
        }

        // 3) 水珠纹理
        renderDrops(dropTex, dropFbo, drops)
        renderDrops(fieldTex, fieldFbo, field)
        fieldValid = spriteReady

        // 4) 静态噪声（画进去之前先从采样单元卸下，避免反馈环）
        var noiseOn = false
        if (noiseOk && noiseDirty) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 15)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, noiseFbo)
            GLES30.glViewport(0, 0, noiseW, noiseH)
            GLES30.glUseProgram(noiseProg)
            GLES30.glBindVertexArray(quadVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, noiseTex)
            noiseDirty = false
        }
        noiseOn = noiseOk

        // 5) 雾的预渲染
        if (fogOk) {
            drawFog(fogProg, fogBlurFbo, 0.03, uniforms, palette)
            drawFog(fogProg, fogGlowFbo, 0.09, uniforms, palette)
        }

        // 6) 主画面
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, canvasW, canvasH)
        GLES30.glUseProgram(mainProg)
        setScene(mainProg, uniforms, palette)
        GLES30.glUniform1f(loc(mainProg, "uMist"), uniforms.mist.toFloat())
        GLES30.glUniform1f(loc(mainProg, "uEdge"), uniforms.edge.toFloat())
        GLES30.glUniform1f(loc(mainProg, "uRefract"), uniforms.refract.toFloat())
        GLES30.glUniform1f(loc(mainProg, "uGlint"), uniforms.glint.toFloat())
        GLES30.glUniform2f(
            loc(mainProg, "uGlassShift"),
            uniforms.glassShiftX.toFloat(), uniforms.glassShiftY.toFloat(),
        )
        GLES30.glUniform1i(loc(mainProg, "uBreathOn"), if (breathActive) 1 else 0)
        GLES30.glUniform1i(loc(mainProg, "uNoiseOn"), if (noiseOn) 1 else 0)
        GLES30.glUniform3f(loc(mainProg, "uMistTint"), 0.07f, 0.08f, 0.1f)
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun drawFog(prog: Int, fbo: Int, blur: Double, u: NebbiaFrameUniforms, palette: NebbiaPalette) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        val tex = if (fbo == fogBlurFbo) fogBlurTex else fogGlowTex
        val w: Int
        val h: Int
        // FBO 尺寸从纹理参数里拿不到，这里按 canvas 的比例算
        if (blur < 0.05) {
            w = max(1, (canvasW / 4.0).roundToInt())
            h = max(1, (canvasH / 4.0).roundToInt())
        } else {
            w = max(1, (canvasW / 8.0).roundToInt())
            h = max(1, (canvasH / 8.0).roundToInt())
        }
        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(prog)
        setScene(prog, u, palette)
        GLES30.glUniform1f(loc(prog, "uFogB"), blur.toFloat())
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun renderDrops(tex: Int, fbo: Int, inst: List<Float>) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, widthDp.roundToInt(), heightDp.roundToInt())
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (inst.isNotEmpty() && spriteReady) {
            if (instData.size < inst.size) instData = FloatArray((inst.size * 1.5).toInt())
            for (i in inst.indices) instData[i] = inst[i]
            GLES30.glUseProgram(spriteProg)
            GLES30.glBindVertexArray(spriteVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instBuf)
            bufferData(
                GLES30.GL_ARRAY_BUFFER,
                floatBuffer(instData, inst.size),
                GLES30.GL_DYNAMIC_DRAW,
            )
            GLES30.glUniform2f(
                loc(spriteProg, "uView"),
                widthDp.toFloat(), heightDp.toFloat(),
            )
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFuncSeparate(
                GLES30.GL_ONE_MINUS_DST_COLOR, GLES30.GL_ONE_MINUS_SRC_COLOR,
                GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            )
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, inst.size / 6)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ZERO)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindVertexArray(0)
        }
    }

    private fun setScene(prog: Int, u: NebbiaFrameUniforms, p: NebbiaPalette) {
        GLES30.glUniform2f(loc(prog, "uRes"), canvasW.toFloat(), canvasH.toFloat())
        GLES30.glUniform2f(loc(prog, "uSceneShift"), u.sceneShiftX.toFloat(), u.sceneShiftY.toFloat())
        GLES30.glUniform1f(loc(prog, "uTime"), u.time.toFloat())
        GLES30.glUniform1f(loc(prog, "uBus"), u.bus.toFloat())
        GLES30.glUniform1f(loc(prog, "uNeon"), u.neon.toFloat())
        GLES30.glUniform3fv(loc(prog, "uSky0"), 1, floatBuffer(p.sky0))
        GLES30.glUniform3fv(loc(prog, "uSky1"), 1, floatBuffer(p.sky1))
        GLES30.glUniform3fv(loc(prog, "uLa"), 1, floatBuffer(p.la))
        GLES30.glUniform3fv(loc(prog, "uLb"), 1, floatBuffer(p.lb))
        GLES30.glUniform3fv(loc(prog, "uLc"), 1, floatBuffer(p.lc))
        GLES30.glUniform2f(loc(prog, "uSpotSrc"), u.spotSrcX.toFloat(), u.spotSrcY.toFloat())
        GLES30.glUniform2f(loc(prog, "uSpotSrc2"), u.spotSrc2X.toFloat(), u.spotSrc2Y.toFloat())
        GLES30.glUniform2f(loc(prog, "uSpotTgt"), u.spotTgtX.toFloat(), u.spotTgtY.toFloat())
        GLES30.glUniform1f(loc(prog, "uSpotR"), u.spotR.toFloat())
        GLES30.glUniform1f(loc(prog, "uSpotI"), u.spotI.toFloat())
        GLES30.glUniform1i(loc(prog, "uScenery"), u.scenery)
    }

    private fun loadSprite() {
        try {
            val bmp = context.assets.open("nebbia/raindrop.png").use { BitmapFactory.decodeStream(it) }
            if (bmp != null) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 5)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, spriteTex)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER,
                    GLES30.GL_LINEAR_MIPMAP_LINEAR,
                )
                spriteReady = true
                bmp.recycle()
            }
        } catch (_: Throwable) {
            spriteReady = false
        }
    }

    private fun makeTex(unit: Int): Int {
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun makeFbo(tex: Int): Int {
        val f = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        attach(f[0], tex)
        return f[0]
    }

    private fun attach(fbo: Int, tex: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, tex, 0,
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun buildProgram(vs: String, fs: String, attribs: Map<String, Int>): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        for ((name, index) in attribs) GLES30.glBindAttribLocation(p, index, name)
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw IllegalStateException("Nebbia program link failed: $log")
        }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw IllegalStateException("Nebbia shader compile failed: $log")
        }
        return s
    }

    private fun loc(program: Int, name: String): Int {
        val key = (program.toLong() shl 32) or name.hashCode().toLong()
        return locs.getOrPut(key) { GLES30.glGetUniformLocation(program, name) }
    }

    private fun bufferData(target: Int, data: FloatBuffer, usage: Int) {
        GLES30.glBufferData(target, data.remaining() * 4, data, usage)
    }

    private fun floatBuffer(values: FloatArray, length: Int = values.size): FloatBuffer {
        val buf = ByteBuffer.allocateDirect(length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(values, 0, length).position(0)
        return buf
    }

    fun widthDp(): Double = widthDp
    fun heightDp(): Double = heightDp
}
