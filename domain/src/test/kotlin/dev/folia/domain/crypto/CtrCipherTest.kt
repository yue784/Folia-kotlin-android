package dev.folia.domain.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.Cipher

/**
 * 加密缓存的核心风险是「解出来是噪音」：CTR 的计数器错一个块，整段音频都会错位，
 * 表现成「缓存过的歌反而播不了」。这里把计数器推进与随机位置访问钉死。
 */
class CtrCipherTest {

    private val key = ByteArray(32) { (it * 7 + 3).toByte() }
    private val iv = ByteArray(16) { (it * 11 + 5).toByte() }

    private fun plain(size: Int): ByteArray = ByteArray(size) { (it * 31 + 17).toByte() }

    /** 整段加密 → 整段解密必须逐字节相同。 */
    @Test
    fun roundTripFromStart() {
        val source = plain(64 * 1024)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        val opened = CtrCipher.decryptor(key, iv, 0).doFinal(sealed)
        assertArrayEquals(source, opened)
    }

    /** 密文长度必须与明文完全一致（CTR 无填充），否则播放器会读到尾部垃圾。 */
    @Test
    fun ciphertextKeepsLength() {
        val source = plain(4097)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        assertEquals(source.size, sealed.size)
    }

    /** 从任意偏移开始解密：等价于原地拖进度。 */
    @Test
    fun randomAccessMatchesPrefix() {
        val source = plain(10_003)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        for (position in listOf(1L, 15L, 16L, 17L, 4095L, 4096L, 9999L)) {
            val decrypted = CtrCipher.decryptor(key, iv, position).doFinal(
                sealed.copyOfRange(position.toInt(), sealed.size),
            )
            assertArrayEquals(
                "偏移 $position 解出的内容与原文件不一致",
                source.copyOfRange(position.toInt(), source.size),
                decrypted,
            )
        }
    }

    /** 分段解密（模拟 ExoPlayer 多次 read）拼起来必须等于原文。 */
    @Test
    fun chunkedReadMatchesWhole() {
        val source = plain(20_000)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        val cipher = CtrCipher.decryptor(key, iv, 0)
        val out = ArrayList<Byte>()
        var cursor = 0
        val sizes = listOf(1024, 333, 4096, 7, 14_540)
        for (size in sizes) {
            val end = minOf(cursor + size, sealed.size)
            cipher.update(sealed, cursor, end - cursor)?.forEach { out += it }
            cursor = end
        }
        assertArrayEquals(source, out.toByteArray())
    }

    /** 计数器按 128 位大端进位：跨字节、跨 0xFF 都要对。 */
    @Test
    fun counterAdvancesBigEndian() {
        val base = ByteArray(16) { 0 }.also { it[15] = 0xFF.toByte() }
        val next = CtrCipher.counterAt(base, 16)
        assertEquals(1, next[14].toInt())
        assertEquals(0, next[15].toInt())

        val near = ByteArray(16) { 0xFF.toByte() }
        val wrapped = CtrCipher.counterAt(near, 16)
        assertArrayEquals(ByteArray(16), wrapped)

        assertEquals(ByteArray(16) { iv[it] }.toList(), CtrCipher.counterAt(iv, 0).toList())
    }

    /** 不同 IV 必须产出不同密文（IV 撞车是 CTR 的致命错误）。 */
    @Test
    fun differentIvDifferentCiphertext() {
        val source = plain(4096)
        val a = CtrCipher.encryptor(key, iv).doFinal(source)
        val otherIv = iv.copyOf().also { it[0] = (it[0] + 1).toByte() }
        val b = CtrCipher.encryptor(key, otherIv).doFinal(source)
        assertFalse(a.contentEquals(b))
    }

    /** 用错密钥解出来的必须不是原文（确认不是「假加密」）。 */
    @Test
    fun wrongKeyDoesNotRecover() {
        val source = plain(2048)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        val wrong = ByteArray(32) { (it + 1).toByte() }
        val opened = CtrCipher.decryptor(wrong, iv, 0).doFinal(sealed)
        assertFalse(source.contentEquals(opened))
    }

    /** 手工 CTR（标准实现）应与 CtrCipher 的计数器推进一致，作为交叉验证。 */
    @Test
    fun matchesManualCtrConstruction() {
        val position = 1234L
        val counter = CtrCipher.counterAt(iv, position)
        val manual = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                IvParameterSpec(counter),
            )
        }
        val source = plain(3000)
        val sealed = CtrCipher.encryptor(key, iv).doFinal(source)
        val tail = sealed.copyOfRange(position.toInt(), sealed.size)
        val expectedTail = source.copyOfRange(position.toInt(), source.size)
        // 手工构造的 cipher 需要先吞掉块内偏移。
        manual.update(ByteArray((position % 16).toInt()))
        assertArrayEquals(expectedTail, manual.doFinal(tail))
    }
}
