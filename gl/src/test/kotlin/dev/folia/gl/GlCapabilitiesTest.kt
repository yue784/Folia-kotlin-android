package dev.folia.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GL 能力解析。上游对浮点 RT 有两套降级，这里保证判断标准只有一处。
 */
class GlCapabilitiesTest {

    @Test
    fun `解析 GLES 版本号`() {
        assertEquals(30, GlCapabilities.parse("OpenGL ES 3.0", null, 4096).glesVersion)
        assertEquals(32, GlCapabilities.parse("OpenGL ES 3.2 v1.r26p0-01rel0", null, 4096).glesVersion)
        assertEquals(20, GlCapabilities.parse("OpenGL ES 2.0", null, 2048).glesVersion)
        assertEquals(0, GlCapabilities.parse(null, null, 0).glesVersion)
        assertEquals(0, GlCapabilities.parse("garbage", null, 0).glesVersion)
    }

    @Test
    fun `解析扩展列表 空白分隔`() {
        val caps = GlCapabilities.parse(
            "OpenGL ES 3.2",
            "GL_EXT_color_buffer_float GL_OES_texture_float\nGL_EXT_color_buffer_half_float",
            8192,
        )
        assertEquals(
            setOf(
                "GL_EXT_color_buffer_float",
                "GL_OES_texture_float",
                "GL_EXT_color_buffer_half_float",
            ),
            caps.extensions,
        )
        assertTrue(caps.supportsFloatColorBuffer)
        assertTrue(caps.supportsHalfFloatColorBuffer)
    }

    @Test
    fun `只有半浮点扩展时也能选浮点格式`() {
        val caps = GlCapabilities.parse("OpenGL ES 3.0", "GL_EXT_color_buffer_half_float", 4096)
        assertFalse(caps.supportsFloatColorBuffer)
        assertTrue(caps.supportsHalfFloatColorBuffer)
        assertEquals(0x881A, caps.colorBufferFormat(preferFloat = true)) // GL_RGBA16F
        assertEquals(0x140B, caps.colorBufferType(0x881A)) // GL_HALF_FLOAT
    }

    @Test
    fun `没有浮点扩展时退回 RGBA8`() {
        val caps = GlCapabilities.parse("OpenGL ES 3.0", "GL_OES_vertex_array_object", 4096)
        assertFalse(caps.supportsFloatColorBuffer)
        assertFalse(caps.supportsHalfFloatColorBuffer)
        assertEquals(0x8058, caps.colorBufferFormat(preferFloat = true)) // GL_RGBA8
        assertEquals(0x1401, caps.colorBufferType(0x8058)) // GL_UNSIGNED_BYTE
    }

    @Test
    fun `maxTextureSize 非法时给安全默认`() {
        assertEquals(2048, GlCapabilities.parse("OpenGL ES 3.0", null, 0).maxTextureSize)
        assertEquals(8192, GlCapabilities.parse("OpenGL ES 3.0", null, 8192).maxTextureSize)
    }
}
