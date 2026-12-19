package dev.folia.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class LyricCryptoTest {

    private fun deflate(text: String): ByteArray {
        val deflater = Deflater()
        deflater.setInput(text.toByteArray(Charsets.UTF_8))
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            out.write(buffer, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    @Test
    fun `KRC 解密 XOR 与 zlib 解压`() {
        val original = "[00:10.00]Hello Kugou KRC lyrics"
        val compressed = deflate(original)
        val key = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
        val encrypted = ByteArray(4 + compressed.size)
        encrypted[0] = 'k'.code.toByte()
        encrypted[1] = 'r'.code.toByte()
        encrypted[2] = 'c'.code.toByte()
        encrypted[3] = '1'.code.toByte()
        for (index in compressed.indices) {
            encrypted[4 + index] = ((compressed[index].toInt() and 0xFF) xor key[index % key.size]).toByte()
        }
        assertEquals(original, LyricCrypto.krcDecrypt(encrypted))
    }

    @Test
    fun `QRC hex 解密 3DES 与 zlib 解压`() {
        val hex = "4C44FAEC4E31E0B2A7BB00311750F43BBB02CBF57063BB9AF4F9DBF264FA524A" +
            "2FC65FFF530911B213746791390CAD982757BF951136069CCF95E35B68210A56"
        val expected = "[ti:Fixture Song]\n[00:01.00]Hello world\n[00:03.00]Second line\n\n"
        assertEquals(expected, LyricCrypto.qrcDecrypt(hex))
        assertEquals(expected, LyricCrypto.qrcDecrypt(" ${hex.lowercase()}\n"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `QRC 空数据拒绝解密`() {
        LyricCrypto.qrcDecrypt(ByteArray(0))
    }

    @Test
    fun `纯音乐提示语识别与伴随行`() {
        assertTrue(LyricTextRules.isPureMusicLyricText("[00:00.00]纯音乐请欣赏"))
        assertTrue(LyricTextRules.isPureMusicLyricText("[00:00.00]纯音乐,请欣赏"))
        assertTrue(LyricTextRules.isPureMusicLyricText("[00:00.00] 纯音乐 请欣赏"))
        assertTrue(LyricTextRules.isPureMusicLyricText("[00:00.00] 作曲 : 某某\n[00:01.00]纯音乐，请欣赏"))
        assertTrue(LyricTextRules.isPureMusicLyricText("[0,500]<0,300,0>纯<300,200,0>音乐请欣赏"))
        assertFalse(LyricTextRules.isPureMusicLyricText("[00:00.00]我在唱纯音乐"))
        assertFalse(LyricTextRules.isPureMusicLyricText(""))
        assertFalse(LyricTextRules.isPureMusicLyricText(null))
    }
}
