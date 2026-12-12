package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricFormatDetectionTest {

    @Test
    fun `plain lrc falls back to LRC`() {
        assertEquals(LyricFormat.LRC, LyricFormatDetection.detect("[00:01.00]hello\n[00:02.00]world"))
    }

    @Test
    fun `vtt detected from WEBVTT header`() {
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nhello"
        assertEquals(LyricFormat.VTT, LyricFormatDetection.detect(vtt))
    }

    @Test
    fun `ttml detected from tt root with namespace`() {
        val ttml = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">x</p></div></body></tt>"
        assertEquals(LyricFormat.TTML, LyricFormatDetection.detect(ttml))
    }

    @Test
    fun `enhanced lrc detected from angle timestamps`() {
        val lrc = "[00:01.00]<00:01.00>你<00:01.50>好"
        assertEquals(LyricFormat.ENHANCED_LRC, LyricFormatDetection.detect(lrc))
    }

    @Test
    fun `explicit file formats from extension`() {
        assertEquals(LyricFormat.QRC, LyricFormatDetection.detectFromFileName("a.qrc"))
        assertEquals(LyricFormat.YRC, LyricFormatDetection.detectFromFileName("a.YRC"))
        assertEquals(LyricFormat.KRC, LyricFormatDetection.detectFromFileName("a.krc"))
        assertEquals(LyricFormat.VTT, LyricFormatDetection.detectFromFileName("a.vtt"))
        assertEquals(LyricFormat.TTML, LyricFormatDetection.detectFromFileName("a.ttml"))
        assertNull(LyricFormatDetection.detectFromFileName("a.lrc"))
        assertNull(LyricFormatDetection.detectFromFileName(null))
    }
}
