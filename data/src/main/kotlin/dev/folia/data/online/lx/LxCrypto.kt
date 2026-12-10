package dev.folia.data.online.lx

import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 音源脚本要用的几样「原生能力」。
 *
 * 为什么不在 JS 里实现：AES / RSA / zlib 用纯 JS 写一遍既慢又容易在边界条件上出错，
 * 而 Android 的 `javax.crypto` 与 `java.util.zip` 就在手边。脚本看到的仍是
 * 洛雪那套同步 API（`lx.utils.crypto.aesEncrypt` 等），调用处无感。
 *
 * 所有二进制都按 **base64** 过桥：JS 侧用 `atob/btoa` 一转，Kotlin 侧不碰字符编码问题。
 */
internal object LxCrypto {

    fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun randomBytes(size: Int): String {
        val bytes = ByteArray(size.coerceIn(0, 1 shl 20))
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * AES 加解密。脚本给的 `mode` 是洛雪那套写法（`aes-128-cbc` / `aes-192-ecb` …）。
     *
     * CBC 且 iv 为空时补 16 个 0：某些脚本就是这么用的，抛「IV 长度不对」只会让它们全挂。
     */
    fun aes(dataBase64: String, keyBase64: String, ivBase64: String, mode: String, decrypt: Boolean): String {
        val data = decode(dataBase64)
        val key = decode(keyBase64)
        val iv = decode(ivBase64)
        val upper = mode.lowercase()
        val transformation = when {
            upper.contains("gcm") -> "AES/GCM/NoPadding"
            upper.contains("ecb") -> "AES/ECB/PKCS5Padding"
            else -> "AES/CBC/PKCS5Padding"
        }
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(key, "AES")
        val op = if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE
        if (transformation.contains("ECB")) {
            cipher.init(op, keySpec)
        } else {
            val ivBytes = if (iv.size == 16) iv else ByteArray(16)
            cipher.init(op, keySpec, IvParameterSpec(ivBytes))
        }
        return Base64.getEncoder().encodeToString(cipher.doFinal(data))
    }

    /** RSA 公钥加密（PEM 或裸 base64 DER）。 */
    fun rsa(dataBase64: String, publicKey: String): String {
        val der = decode(publicKey.replace(Regex("-----[^-]+-----"), "").replace(Regex("\\s+"), ""))
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Base64.getEncoder().encodeToString(cipher.doFinal(decode(dataBase64)))
    }

    /** zlib（默认带 0x78 头）；裸 deflate 也兜一下，脚本里两种都见过。 */
    fun zlib(dataBase64: String, inflate: Boolean): String {
        val input = decode(dataBase64)
        val bytes = if (inflate) {
            runCatching { inflateWith(input, true) }.getOrElse { inflateWith(input, false) }
        } else {
            val deflater = Deflater()
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                out.write(buffer, 0, count)
            }
            deflater.end()
            out.toByteArray()
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun inflateWith(input: ByteArray, nowrap: Boolean): ByteArray {
        val inflater = Inflater(nowrap)
        inflater.setInput(input)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count == 0 && inflater.needsInput()) break
            out.write(buffer, 0, count)
        }
        inflater.end()
        if (out.size() == 0) throw IllegalStateException("解压结果为空")
        return out.toByteArray()
    }

    private fun decode(value: String): ByteArray =
        if (value.isBlank()) ByteArray(0) else Base64.getDecoder().decode(value)
}
