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
import kotlin.math.roundToInt

/** 主题 → 窗外夜景配色（0..1 RGB），与上游 `nebbiaPalette.ts` 一致。 */
class NebbiaPalette(
    val sky0: FloatArray,
    val sky1: FloatArray,
    val la: FloatArray,
    val lb: FloatArray,
    val lc: FloatArray,
)

/** 水族箱每帧的 uniform（对应上游 `NebbiaAquaUniforms` / `nebbiaAquarium.ts`）。 */
class NebbiaAquaUniforms(
    val jelly: FloatArray,
    val jellyColor: FloatArray,
    var jellyCount: Int,
    var bubbles: Double,
    val sway: FloatArray,
    val bursts: FloatArray,
    var burstCount: Int,
    var beatRows: Double,
    var weedIdle: Double,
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
    val snowNight: Double = 0.0,
    val day: Double = 0.0,
    val snowLight: Double = 0.0,
    val dewGlint: Double = 1.0,
    val directWrite: Boolean = false,
    val mistTint: FloatArray = floatArrayOf(0.07f, 0.08f, 0.1f),
    val aqua: NebbiaAquaUniforms? = null,
)

/**
 * 雾笺的 GLES 3.0 渲染器（移植上游 `nebbiaGl.ts`）：
 *  - 擦痕遮罩（R8，半分辨率，实例化线段，混合取最大值）；
 *  - 擦痕边 / 雨点水珠、雾上凝结水珠（两张 RGBA8 水珠纹理）；
 *  - 哈气白气（1/4 分辨率 RGBA8，画布内容变了才上传）；
 *  - 雾的预渲染（RGBA16F，1/4、1/8；凝露玻璃再加一张清晰层给细水珠折射；不支持浮点渲染目标时主画面自己算）；
 *  - 主画面（雾、擦痕、水珠折射合成，含直接手写 / 透明雾层 / 雪夜 / 白天 / 水族箱 / 凝露分支）；
 *  - 静态噪声纹理（RGBA8，改尺寸算一次）；
 *  - 雪窗雪花（实例化图集，带背光、冰折射与火彩）与凝露萤虫（实例化）。
 */
class NebbiaGl(
    private val context: Context,
    private val seeThrough: Boolean = false,
    private val scene: String = "night",
    private val glass: String = "rain",
) {
    private val aqua: Boolean = scene == "aquarium"
    private val dew: Boolean = glass == "dew"
    private val snow: Boolean = scene == "snowNight" || glass == "snow"
    private val fireflies: Boolean = glass == "dew"

    private var mainProg = 0
    private var fogProg = 0
    private var spriteProg = 0
    private var maskProg = 0
    private var noiseProg = 0
    private var flakeProg = 0
    private var fireflyProg = 0

    private var fogOk = false
    private var spriteReady = false

    private var quadVao = 0
    private var maskVao = 0
    private var spriteVao = 0
    private var flakeVao = 0
    private var fireflyVao = 0
    private var maskBuf = 0
    private var instBuf = 0
    private var cornerBuf = 0
    private var flakeBuf = 0
    private var fireflyBuf = 0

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
    private var fogSharpTex = 0
    private var fogSharpFbo = 0
    private var spriteTex = 0
    private var atlasTex = 0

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
    private var flakeRows = 0
    private var flakeCols = 16

    private val locs = HashMap<Long, Int>()
    private var instData = FloatArray(0)

    fun create(caps: GlCapabilities) {
        fogOk = caps.supportsFloatColorBuffer && probeFogFramebuffer()
        mainProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.mainFs(fogOk, aqua, dew), mapOf("aPos" to 0))
        if (fogOk) fogProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.fogFs(aqua), mapOf("aPos" to 0))
        spriteProg = buildProgram(
            NebbiaShaders.SPRITE_VS, NebbiaShaders.SPRITE_FS,
            mapOf("aCorner" to 0, "aRect" to 1, "aParam" to 2),
        )
        maskProg = buildProgram(
            NebbiaShaders.MASK_VS, NebbiaShaders.MASK_FS,
            mapOf("aCorner" to 0, "aSeg" to 1, "aParam" to 2),
        )
        noiseProg = buildProgram(NebbiaShaders.VS, NebbiaShaders.noiseFs(), mapOf("aPos" to 0))
        if (snow) {
            flakeProg = buildProgram(
                NebbiaShaders.FLAKE_VS, NebbiaShaders.FLAKE_FS,
                mapOf("aCorner" to 0, "aA" to 1, "aB" to 2, "aC" to 3),
            )
        }
        if (fireflies) {
            fireflyProg = buildProgram(
                NebbiaShaders.FIREFLY_VS, NebbiaShaders.FIREFLY_FS,
                mapOf("aCorner" to 0, "aA" to 1, "aB" to 2, "aC" to 3),
            )
        }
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

        fun instVao(strideFloats: Int): Pair<Int, Int> {
            GLES30.glGenVertexArrays(1, vao, 0)
            val v = vao[0]
            GLES30.glBindVertexArray(v)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quad[0])
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            GLES30.glGenBuffers(1, buf, 0)
            val b = buf[0]
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b)
            val stride = strideFloats * 4
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glVertexAttribDivisor(1, 1)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 16)
            GLES30.glVertexAttribDivisor(2, 1)
            if (strideFloats >= 10) {
                GLES30.glEnableVertexAttribArray(3)
                GLES30.glVertexAttribPointer(3, strideFloats - 8, GLES30.GL_FLOAT, false, stride, 32)
                GLES30.glVertexAttribDivisor(3, 1)
            }
            return v to b
        }
        // 雪花 10 floats：aA(4) + aB(4) + aC(2)；萤虫 12 floats：aA(4) + aB(4) + aC(4)
        if (snow) {
            val pair = instVao(10)
            flakeVao = pair.first
            flakeBuf = pair.second
        }
        if (fireflies) {
            val pair = instVao(12)
            fireflyVao = pair.first
            fireflyBuf = pair.second
        }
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
        if (snow) atlasTex = makeTex(1)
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
            if (dew) GLES30.glUniform1i(loc(mainProg, "uFogSharp"), 1)
        }
        GLES30.glUniform1f(loc(mainProg, "uBreathThick"), 0.7f)
        GLES30.glUniform1i(loc(mainProg, "uSeeThrough"), if (seeThrough) 1 else 0)
        GLES30.glUseProgram(spriteProg)
        GLES30.glUniform1i(loc(spriteProg, "uSprite"), 5)
        if (snow && flakeProg != 0) {
            GLES30.glUseProgram(flakeProg)
            GLES30.glUniform1i(loc(flakeProg, "uAtlas"), 1)
            GLES30.glUniform1i(loc(flakeProg, "uGlow"), 7)
            GLES30.glUniform1i(loc(flakeProg, "uBehind"), 6)
            GLES30.glUniform1i(loc(flakeProg, "uLit"), if (fogOk && !seeThrough) 1 else 0)
        }
        if (fireflies && fireflyProg != 0) {
            GLES30.glUseProgram(fireflyProg)
            GLES30.glUniform1i(loc(fireflyProg, "uGlow"), 7)
            GLES30.glUniform1i(loc(fireflyProg, "uLit"), if (fogOk && !seeThrough) 1 else 0)
        }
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
            if (dew && !seeThrough) {
                val sharp = allocFog(fogSharpTex, fogSharpFbo, 1, fw, fh)
                fogSharpTex = sharp.first
                fogSharpFbo = sharp.second
            }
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

    /** 雪花图集（每种一行、16 个融化阶段一列），预乘 alpha 后上传并生成 mipmap。 */
    fun setFlakeAtlas(bmp: Bitmap, rows: Int) {
        if (!snow) return
        flakeRows = rows
        flakeCols = 16
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val bytes = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (argb in pixels) {
            val a = (argb ushr 24) and 0xff
            val r = (((argb ushr 16) and 0xff) * a + 127) / 255
            val g = (((argb ushr 8) and 0xff) * a + 127) / 255
            val b = ((argb and 0xff) * a + 127) / 255
            bytes.put(r.toByte()).put(g.toByte()).put(b.toByte()).put(a.toByte())
        }
        bytes.position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bytes)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAX_LEVEL, 4)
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
        fieldChanged: Boolean = true,
        fieldArray: FloatArray? = null,
        fieldCount: Int = 0,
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

        // 3) 水珠纹理（直接手写时不画水珠）
        if (!uniforms.directWrite) {
            renderDrops(dropTex, dropFbo, drops)
            if (fieldChanged || !fieldValid) {
                renderDrops(fieldTex, fieldFbo, field, fieldArray, fieldCount)
                fieldValid = spriteReady
            }
        }

        // 4) 静态噪声（画进去之前先从采样单元卸下，避免反馈环）
        var noiseOn = false
        if (!uniforms.directWrite && noiseOk && noiseDirty) {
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
        noiseOn = !uniforms.directWrite && noiseOk

        // 5) 雾的预渲染（透明时跳过，主画面输出预乘透明度）
        if (fogOk && !seeThrough) {
            val fw = max(1, (canvasW / 4.0).roundToInt())
            val fh = max(1, (canvasH / 4.0).roundToInt())
            val gw = max(1, (canvasW / 8.0).roundToInt())
            val gh = max(1, (canvasH / 8.0).roundToInt())
            drawFog(fogProg, fogBlurFbo, fw, fh, 0.03, uniforms, palette)
            drawFog(fogProg, fogGlowFbo, gw, gh, 0.09, uniforms, palette)
            if (dew) drawFog(fogProg, fogSharpFbo, fw, fh, 0.006, uniforms, palette)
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
        GLES30.glUniform1i(loc(mainProg, "uDirectWrite"), if (uniforms.directWrite) 1 else 0)
        GLES30.glUniform3fv(loc(mainProg, "uMistTint"), 1, floatBuffer(uniforms.mistTint))
        if (dew) GLES30.glUniform1f(loc(mainProg, "uDewGlint"), uniforms.dewGlint.toFloat())
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    /** 在主画面之后叠雪花（实例 10 floats：x、y、半径、转角、阶段、行、透明度、清晰度、横竖压扁）。 */
    fun drawFlakes(data: FloatArray, count: Int, shiftX: Float, shiftY: Float) {
        if (!snow || flakeProg == 0 || flakeRows == 0 || count <= 0) return
        GLES30.glUseProgram(flakeProg)
        GLES30.glBindVertexArray(flakeVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flakeBuf)
        bufferData(GLES30.GL_ARRAY_BUFFER, floatBuffer(data, count * 10), GLES30.GL_DYNAMIC_DRAW)
        GLES30.glUniform2f(loc(flakeProg, "uView"), widthDp.toFloat(), heightDp.toFloat())
        GLES30.glUniform2f(loc(flakeProg, "uShift"), shiftX, shiftY)
        GLES30.glUniform2f(loc(flakeProg, "uGrid"), flakeCols.toFloat(), flakeRows.toFloat())
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(0)
    }

    /** 在主画面之后叠凝露萤虫（实例 12 floats）。 */
    fun drawFireflies(data: FloatArray, count: Int) {
        if (!fireflies || fireflyProg == 0 || count <= 0) return
        GLES30.glUseProgram(fireflyProg)
        GLES30.glBindVertexArray(fireflyVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fireflyBuf)
        bufferData(GLES30.GL_ARRAY_BUFFER, floatBuffer(data, count * 12), GLES30.GL_DYNAMIC_DRAW)
        GLES30.glUniform2f(loc(fireflyProg, "uView"), widthDp.toFloat(), heightDp.toFloat())
        GLES30.glUniform1f(loc(fireflyProg, "uHalo"), 2.0f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(0)
    }

    private fun drawFog(prog: Int, fbo: Int, w: Int, h: Int, blur: Double, u: NebbiaFrameUniforms, palette: NebbiaPalette) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(prog)
        setScene(prog, u, palette)
        GLES30.glUniform1f(loc(prog, "uFogB"), blur.toFloat())
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun renderDrops(tex: Int, fbo: Int, inst: List<Float>, array: FloatArray? = null, count: Int = 0) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, widthDp.roundToInt(), heightDp.roundToInt())
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val n = if (array != null) minOf(count, array.size) else inst.size
        if (n > 0 && spriteReady) {
            GLES30.glUseProgram(spriteProg)
            GLES30.glBindVertexArray(spriteVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instBuf)
            if (array != null) {
                bufferData(GLES30.GL_ARRAY_BUFFER, floatBuffer(array, n), GLES30.GL_DYNAMIC_DRAW)
            } else {
                if (instData.size < n) instData = FloatArray((n * 1.5).toInt())
                for (i in 0 until n) instData[i] = inst[i]
                bufferData(GLES30.GL_ARRAY_BUFFER, floatBuffer(instData, n), GLES30.GL_DYNAMIC_DRAW)
            }
            GLES30.glUniform2f(
                loc(spriteProg, "uView"),
                widthDp.toFloat(), heightDp.toFloat(),
            )
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFuncSeparate(
                GLES30.GL_ONE_MINUS_DST_COLOR, GLES30.GL_ONE_MINUS_SRC_COLOR,
                GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            )
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, n / 6)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ZERO)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindVertexArray(0)
        }
    }

    private fun setScene(prog: Int, u: NebbiaFrameUniforms, p: NebbiaPalette) {
        GLES30.glUseProgram(prog)
        GLES30.glUniform2f(loc(prog, "uRes"), canvasW.toFloat(), canvasH.toFloat())
        GLES30.glUniform2f(loc(prog, "uSceneShift"), u.sceneShiftX.toFloat(), u.sceneShiftY.toFloat())
        GLES30.glUniform1f(loc(prog, "uTime"), u.time.toFloat())
        GLES30.glUniform1f(loc(prog, "uBus"), u.bus.toFloat())
        GLES30.glUniform1f(loc(prog, "uNeon"), u.neon.toFloat())
        GLES30.glUniform1f(loc(prog, "uSnowNight"), u.snowNight.toFloat())
        GLES30.glUniform1f(loc(prog, "uDay"), u.day.toFloat())
        GLES30.glUniform1f(loc(prog, "uSnowLight"), u.snowLight.toFloat())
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
        val aq = u.aqua
        if (aq != null && aqua) {
            // 着色器里是数组 uniform（uJelly[24] / uJellyC[24] / uBurst[12] / uSway），
            // glUniform4fv 的 count 是 vec4 个数，按实际长度传，不能一律传 1。
            uploadVec4Array(arrayLoc(prog, "uJelly"), aq.jelly)
            uploadVec4Array(arrayLoc(prog, "uJellyC"), aq.jellyColor)
            GLES30.glUniform1i(loc(prog, "uJellyN"), aq.jellyCount)
            GLES30.glUniform1f(loc(prog, "uBubbles"), aq.bubbles.toFloat())
            uploadVec4Array(arrayLoc(prog, "uSway"), aq.sway)
            uploadVec4Array(arrayLoc(prog, "uBurst"), aq.bursts)
            GLES30.glUniform1i(loc(prog, "uBurstN"), aq.burstCount)
            GLES30.glUniform1f(loc(prog, "uBeatRows"), aq.beatRows.toFloat())
            GLES30.glUniform1f(loc(prog, "uWeedIdle"), aq.weedIdle.toFloat())
        }
    }

    private fun uploadVec4Array(location: Int, values: FloatArray) {
        val count = values.size / 4
        if (location < 0 || count <= 0) return
        GLES30.glUniform4fv(location, count, floatBuffer(values, count * 4))
    }

    private fun arrayLoc(program: Int, name: String): Int {
        val indexed = "$name[0]"
        val l = loc(program, indexed)
        return if (l >= 0) l else loc(program, name)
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
        // name.hashCode() 为负数时直接 toLong() 会符号扩展成 0xFFFFFFFF_xxxxxxxx，
        // 与 program 的高 32 位按位或后 program 被整片覆盖：不同程序里同名 uniform
        // （uSpotR / uSceneShift / uJelly* 等在 main 与 fog 两个程序都存在）会互相串用位置。
        // 先截成无符号低 32 位再拼 program。
        val key = (program.toLong() shl 32) or (name.hashCode().toLong() and 0xffffffffL)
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

    /** 切换窗外 / 玻璃预设时释放旧上下文资源。 */
    fun release() {
        for (prog in intArrayOf(mainProg, fogProg, spriteProg, maskProg, noiseProg, flakeProg, fireflyProg)) {
            if (prog != 0) GLES30.glDeleteProgram(prog)
        }
        val vaos = intArrayOf(quadVao, maskVao, spriteVao, flakeVao, fireflyVao)
        GLES30.glDeleteVertexArrays(vaos.size, vaos, 0)
        val bufs = intArrayOf(maskBuf, instBuf, cornerBuf, flakeBuf, fireflyBuf)
        GLES30.glDeleteBuffers(bufs.size, bufs, 0)
        val textures = intArrayOf(
            maskTex, dropTex, fieldTex, breathTex, noiseTex, fogBlurTex, fogGlowTex, fogSharpTex, spriteTex, atlasTex,
        )
        GLES30.glDeleteTextures(textures.size, textures, 0)
        val fbos = intArrayOf(maskFbo, dropFbo, fieldFbo, breathFbo, noiseFbo, fogBlurFbo, fogGlowFbo, fogSharpFbo)
        GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
    }

    fun widthDp(): Double = widthDp
    fun heightDp(): Double = heightDp
}
