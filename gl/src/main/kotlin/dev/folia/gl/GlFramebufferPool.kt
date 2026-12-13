package dev.folia.gl

import android.opengl.GLES20
import android.opengl.GLES30

/**
 * 一个可渲染的颜色附件（FBO + 颜色纹理）。
 *
 * 上游 Pixi 的滤镜链、three 的 EffectComposer 都是「渲染到纹理，再拿这张纹理做下一次输入」。
 * Android 侧用 [GlFramebufferPool] 统一管理这些目标，场景不要自己 gen/delete FBO。
 */
class GlRenderTarget(
    val width: Int,
    val height: Int,
    val internalFormat: Int,
    val pixelType: Int,
) {
    val textureId: Int
    val framebufferId: Int

    var isReleased: Boolean = false
        private set

    init {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            internalFormat,
            width,
            height,
            0,
            GLES20.GL_RGBA,
            pixelType,
            null,
        )

        val framebuffers = IntArray(1)
        GLES30.glGenFramebuffers(1, framebuffers, 0)
        framebufferId = framebuffers[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            textureId,
            0,
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            release()
            throw IllegalStateException(
                "RenderTarget incomplete: ${width}x$height fmt=0x${Integer.toHexString(internalFormat)} status=0x${
                    Integer.toHexString(status)
                }",
            )
        }
    }

    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
        GLES20.glViewport(0, 0, width, height)
    }

    fun release() {
        if (isReleased) return
        GLES30.glDeleteFramebuffers(1, intArrayOf(framebufferId), 0)
        GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
        isReleased = true
    }

    companion object {
        fun unbind() {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        /** 绑回一个已经存在的 FBO（合成辉光时要知道原来画在哪个目标里）。 */
        fun bindFramebuffer(framebufferId: Int) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
        }
    }
}

/**
 * 固定数量的渲染目标池，按调用顺序轮转（ping-pong 的推广）。
 *
 * 用法：
 * ```
 * pool.ensureSize(w, h, capabilities)
 * val a = pool.next()
 * a.bind(); ...draw...
 * val b = pool.next()
 * b.bind(); fullscreenPass.draw(a.textureId)
 * ```
 *
 * 尺寸变化时整池重建；这是切横竖屏/分屏时唯一需要的重建入口。
 */
class GlFramebufferPool(
    private val targetCount: Int = 2,
    private val preferFloat: Boolean = false,
) {
    private val targets = ArrayList<GlRenderTarget>(targetCount)
    private var cursor = 0

    var width: Int = 0
        private set
    var height: Int = 0
        private set

    val isReady: Boolean get() = targets.isNotEmpty()

    /**
     * 确保池内目标为 [w]×[h]。返回是否发生了重建。
     * 必须在 GL 线程调用。
     */
    fun ensureSize(w: Int, h: Int, capabilities: GlCapabilities? = null): Boolean {
        val safeW = w.coerceAtLeast(1)
        val safeH = h.coerceAtLeast(1)
        if (targets.isNotEmpty() && width == safeW && height == safeH) return false

        release()
        val format = capabilities?.colorBufferFormat(preferFloat) ?: if (preferFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val type = capabilities?.colorBufferType(format) ?: GLES20.GL_UNSIGNED_BYTE
        width = safeW
        height = safeH
        cursor = 0
        repeat(targetCount) {
            targets += GlRenderTarget(safeW, safeH, format, type)
        }
        return true
    }

    /** 轮转到下一个渲染目标。池未初始化时抛异常，避免静默画到默认帧缓冲。 */
    fun next(): GlRenderTarget {
        check(targets.isNotEmpty()) { "GlFramebufferPool 未初始化，先调用 ensureSize()" }
        val target = targets[cursor]
        cursor = (cursor + 1) % targets.size
        return target
    }

    fun release() {
        targets.forEach { it.release() }
        targets.clear()
        width = 0
        height = 0
        cursor = 0
    }
}
