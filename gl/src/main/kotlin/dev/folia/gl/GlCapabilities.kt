package dev.folia.gl

import android.opengl.GLES20
import android.opengl.GLES30

/**
 * 当前 EGL 上下文的 GL 能力快照。
 *
 * 上游对浮点渲染目标有两套源码级降级：
 *  - `nebbiaGl.ts`：没有浮点 RT 时主画面自己算雾，不依赖扩展；
 *  - `createMetaphorRuntime.ts:243`：检测 `EXT_color_buffer_float` 后退化。
 *
 * Android 侧同样不能假设扩展存在：GLES 3.0 只保证 RGBA8 可渲染，半浮点/浮点
 * 颜色附件要看扩展。这里把判断集中在 [supportsFloatColorBuffer] /
 * [supportsHalfFloatColorBuffer]，场景按能力选内部格式，不在各处散落字符串判断。
 */
class GlCapabilities(
    /** 规整后的版本号，30 = GLES 3.0，31 = 3.1，以此类推；无法解析时为 0。 */
    val glesVersion: Int,
    val maxTextureSize: Int,
    val extensions: Set<String>,
) {

    val isGles3: Boolean get() = glesVersion >= 30

    /** 是否能把 RGBA16F / RGBA32F 作为颜色附件（渲染到浮点纹理）。 */
    val supportsFloatColorBuffer: Boolean
        get() = extensions.contains(EXT_COLOR_BUFFER_FLOAT)

    /** 半浮点颜色附件；部分设备只有这一档。 */
    val supportsHalfFloatColorBuffer: Boolean
        get() = supportsFloatColorBuffer || extensions.contains(EXT_COLOR_BUFFER_HALF_FLOAT)

    /**
     * 选一个可渲染的颜色附件内部格式。
     *
     * @param preferFloat 场景需要 HDR 中间缓冲（bloom / 体积光）时传 true。
     * @param fallback 浮点不可用时的 8 位格式。
     */
    fun colorBufferFormat(preferFloat: Boolean, fallback: Int = GLES30.GL_RGBA8): Int = when {
        preferFloat && supportsHalfFloatColorBuffer -> GLES30.GL_RGBA16F
        else -> fallback
    }

    /** 浮点纹理还需要对应的像素类型；RGBA16F 用 HALF_FLOAT。 */
    fun colorBufferType(internalFormat: Int): Int = when (internalFormat) {
        GLES30.GL_RGBA16F, GLES30.GL_RGBA32F -> GLES30.GL_HALF_FLOAT
        else -> GLES20.GL_UNSIGNED_BYTE
    }

    override fun toString(): String =
        "GlCapabilities(gles=$glesVersion, maxTexture=$maxTextureSize, float=$supportsFloatColorBuffer)"

    companion object {
        const val EXT_COLOR_BUFFER_FLOAT = "GL_EXT_color_buffer_float"
        const val EXT_COLOR_BUFFER_HALF_FLOAT = "GL_EXT_color_buffer_half_float"

        /** 必须在 GL 线程、上下文 current 时调用。 */
        fun detect(): GlCapabilities {
            val version = GLES20.glGetString(GLES20.GL_VERSION)
            val extensionString = GLES20.glGetString(GLES20.GL_EXTENSIONS)
            val maxTexture = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0)
            val parsed = parse(version, extensionString, maxTexture[0])

            // GLES 3.0 起 `glGetString(GL_EXTENSIONS)` 可能返回 null，规范要求改用
            // `glGetStringi` 按索引取。两者都查一遍，避免在 3.x 设备上误判「无浮点 RT」。
            if (parsed.isGles3 && parsed.extensions.isEmpty()) {
                val count = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, count, 0)
                val extensions = HashSet<String>(count[0])
                for (index in 0 until count[0]) {
                    GLES30.glGetStringi(GLES30.GL_EXTENSIONS, index)?.let { extensions += it }
                }
                if (extensions.isNotEmpty()) {
                    return GlCapabilities(parsed.glesVersion, parsed.maxTextureSize, extensions)
                }
            }
            return parsed
        }

        /**
         * 纯解析，便于 JVM 单测。
         *
         * `GL_VERSION` 的典型值是 `OpenGL ES 3.2 v1.r26p0-01rel0`；也兼容只有
         * `OpenGL ES 3.0` 的裁剪实现。解析失败返回 0，调用方按 GLES2 处理。
         */
        fun parse(versionString: String?, extensionString: String?, maxTextureSize: Int): GlCapabilities {
            val version = VERSION_REGEX.find(versionString.orEmpty())
                ?.let { match ->
                    val major = match.groupValues[1].toIntOrNull() ?: return@let null
                    val minor = match.groupValues[2].toIntOrNull() ?: return@let null
                    major * 10 + minor
                } ?: 0
            val extensions = extensionString
                ?.split(' ', '\n', '\t')
                ?.filter { it.isNotBlank() }
                ?.toSet()
                .orEmpty()
            return GlCapabilities(
                glesVersion = version,
                maxTextureSize = if (maxTextureSize > 0) maxTextureSize else 2048,
                extensions = extensions,
            )
        }

        private val VERSION_REGEX = Regex("""OpenGL ES (\d+)\.(\d+)""")
    }
}
