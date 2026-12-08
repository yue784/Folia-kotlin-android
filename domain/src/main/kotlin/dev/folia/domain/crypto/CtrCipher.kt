package dev.folia.domain.crypto

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 音频缓存的 AES-256-CTR 加解密。
 *
 * 选 CTR 而不是 GCM/CBC 的理由：CTR 是流式的，密文长度与明文完全相等，
 * 且可以**任意位置随机访问** —— ExoPlayer 拖动进度时要从文件的第 N 字节开始读，
 * CBC/GCM 都得从头解到那里，CTR 只要把计数器往前跳 `N / 16` 个块。
 *
 * 代价是 CTR 不提供完整性校验，且 (key, iv) 绝不能重复。这里 IV 由文件名
 * （平台 + 曲目 id 的哈希）逐文件派生，天然不会撞。
 *
 * 放在 domain 是刻意的：写入侧（data 下载）与读取侧（engine 播放）必须用
 * **同一套** 计数器推进逻辑，任何一边单独改都会让缓存「读出来是噪音」。
 */
object CtrCipher {

    private const val TRANSFORMATION = "AES/CTR/NoPadding"
    private const val BLOCK_SIZE = 16

    /** 流式加密（从头写）。 */
    fun encryptor(key: ByteArray, iv: ByteArray): Cipher =
        newCipher(Cipher.ENCRYPT_MODE, key, iv, position = 0)

    /**
     * 从明文的第 [position] 字节开始解密。
     *
     * @param position 已解密的字节偏移（等于 `DataSpec.position`）。
     */
    fun decryptor(key: ByteArray, iv: ByteArray, position: Long): Cipher =
        newCipher(Cipher.DECRYPT_MODE, key, iv, position)

    private fun newCipher(mode: Int, key: ByteArray, iv: ByteArray, position: Long): Cipher {
        require(key.size == 32) { "AES-256 需要 32 字节密钥" }
        require(iv.size == BLOCK_SIZE) { "CTR 需要 16 字节 IV" }
        require(position >= 0) { "偏移不能为负：$position" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(counterAt(iv, position)))
        val skip = (position % BLOCK_SIZE).toInt()
        if (skip > 0) {
            // CTR 的 keystream 是逐字节连续的：吞掉块内偏移那几个字节的输出来对齐，
            // 不这样做会把第 N 字节当成块首，解出来整段错位。
            val discarded = cipher.update(ByteArray(skip))
            check(discarded == null || discarded.size == skip) {
                "CTR 对齐失败：期望 $skip 字节，实际 ${discarded?.size}"
            }
        }
        return cipher
    }

    /**
     * 把 IV 当作 128 位大端计数器，加上 `position / 16` 个块。
     *
     * 单测覆盖了跨字节进位与溢出回绕：AES-CTR 的计数器标准行为就是 mod 2^128。
     */
    fun counterAt(iv: ByteArray, position: Long): ByteArray {
        require(iv.size == BLOCK_SIZE) { "CTR 需要 16 字节 IV" }
        val counter = iv.copyOf()
        var blocks = position / BLOCK_SIZE
        if (blocks == 0L) return counter
        var index = counter.size - 1
        while (index >= 0 && blocks != 0L) {
            val sum = (counter[index].toLong() and 0xFFL) + (blocks and 0xFFL)
            counter[index] = sum.toByte()
            blocks = (blocks ushr 8) + (sum ushr 8)
            index--
        }
        return counter
    }
}
