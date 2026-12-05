package dev.folia.data.online

import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 酷狗概念版（lite）登录的加密工具。
 *
 * 逐行对应 `kugou.js:187-197 / 391-431`：
 *  - `kgAesEncryptHex` → [aesEncryptHex]
 *  - `kgAesEncryptParams` → [encryptParams]
 *  - `kgAesDecryptParams` → [decryptParams]
 *  - `kgRsaEncryptRaw` → [rsaEncryptRaw]
 *
 * 之所以不用第三方库：`CryptoJS.AES` 在这里就是 AES-CBC/Pkcs7（`javax.crypto` 原生支持），
 * RSA 是「数据左对齐补 128 字节 + BigInt 模幂」，也不是标准 PKCS#1 —— 用 `Cipher` 的
 * RSA 反而算错。全部用 JDK/Android 标准库即可，零新依赖。
 *
 * **hex 必须小写**：`CryptoJS.enc.Hex.stringify` 输出小写，服务端按收到的 body 原串验签，
 * 一个大写字母就会让 `signature` 对不上（返回 `err signature`）。
 */
internal object KugouConceptCrypto {

    /** p3：登录凭证（`KG_LOGIN_AES_KEY` / `KG_LOGIN_AES_IV`，`kugou.js:187-188`）。 */
    private const val LOGIN_AES_KEY = "c24f74ca2820225badc01946dba4fdf7"
    private const val LOGIN_AES_IV = "adc01946dba4fdf7"

    /** t2：设备签名（`KG_LITE_T2_KEY` / `KG_LITE_T2_IV`，`kugou.js:189-190`）。 */
    private const val T2_KEY = "fd14b35e3f81af3817a20ae7adae7020"
    private const val T2_IV = "17a20ae7adae7020"

    /** t1：网页票据（`KG_LITE_T1_KEY` / `KG_LITE_T1_IV`，`kugou.js:191-192`）。 */
    private const val T1_KEY = "5e4ef500e9597fe004bd09a46d8add98"
    private const val T1_IV = "04bd09a46d8add98"

    /** 概念版 RSA 公钥（`KG_RSA_MODULUS` / `KG_RSA_EXP`，`kugou.js:193-197`）。 */
    private val RSA_MODULUS = BigInteger(
        "c40a2d0da76511f3bb1cc2bbd3afbd8bea83b4d6b05b6c13eb8920c53f1af7679b32ba0d0edb843240ef1b836efed3ee240734c14c1399fd6594d16af22f52525d14d72e0155c6dcc8638d4f7bb94f3a0b1f4c29f991972f2a160a25eb0a9e724336be7f69bbd319ffab1c6dd8470b021dc434f3faba89f4a2a01b33bdbdd08b",
        16,
    )
    private val RSA_EXP = BigInteger.valueOf(65537)
    private const val RSA_KEY_BYTES = 128

    /** t2 里嵌的固定设备口令（`kugou.js:598`）。 */
    const val T2_DEVICE_SECRET = "0f607264fc6318a92b9e13c65db7cd3c"

    /** 一次登录的临时 AES 钥匙，`params` 用。[key] 是随机 16 位原文（送 RSA），派生密钥取 md5。 */
    data class ParamsEnvelope(val str: String, val key: String)

    /** `kgEncryptParams({})`：随机临时钥匙 + 它派生的 AES 密文。 */
    fun encryptParams(): ParamsEnvelope {
        val temporaryKey = randomString(16)
        val derived = md5Hex(temporaryKey)
        val iv = derived.substring(16)
        return ParamsEnvelope(
            str = aesEncryptHex("{}", derived, iv),
            key = temporaryKey,
        )
    }

    /** `kgAesEncryptHex({ clienttime, token }, LOGIN_AES_*)` → p3。 */
    fun encryptP3(clienttime: Long, token: String): String =
        aesEncryptHex("{\"clienttime\":$clienttime,\"token\":\"$token\"}", LOGIN_AES_KEY, LOGIN_AES_IV)

    /** `kgAesEncryptHex("guid|secret|mac|dev|now", T2_*)` → t2。 */
    fun encryptT2(guid: String, secret: String, mac: String, dev: String, nowMs: Long): String =
        aesEncryptHex("$guid|$secret|$mac|$dev|$nowMs", T2_KEY, T2_IV)

    /** `kgAesEncryptHex("t1|now", T1_*)` → t1。 */
    fun encryptT1(t1: String, nowMs: Long): String =
        aesEncryptHex("$t1|$nowMs", T1_KEY, T1_IV)

    /** `kgRsaEncryptRaw({ clienttime_ms, key })` → pk。 */
    fun encryptPk(clienttimeMs: Long, temporaryKey: String): String {
        val text = "{\"clienttime_ms\":$clienttimeMs,\"key\":\"$temporaryKey\"}"
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= RSA_KEY_BYTES) { "RSA 明文超过 128 字节" }
        // 上游是把数据左对齐写进 128 字节数组，其余补 0（不是 PKCS#1 padding）。
        val padded = ByteArray(RSA_KEY_BYTES)
        System.arraycopy(bytes, 0, padded, 0, bytes.size)
        val encrypted = BigInteger(1, padded).modPow(RSA_EXP, RSA_MODULUS)
        return encrypted.toString(16).padStart(RSA_KEY_BYTES * 2, '0')
    }

    /**
     * 解 `secu_params`（`kgAesDecryptParams`）：会员字段是加密下发的，
     * 不解密就会把会员账号当成普通账号，付费曲照样取不到地址。
     */
    fun decryptParams(hex: String, temporaryKey: String): String? = try {
        val derived = md5Hex(temporaryKey)
        val iv = derived.substring(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(derived.toByteArray(StandardCharsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
        )
        String(cipher.doFinal(hexToBytes(hex)), StandardCharsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    /** CryptoJS 的 `AES.encrypt(Utf8.parse(text), Utf8.parse(key), {iv, CBC, Pkcs7})` → hex。 */
    private fun aesEncryptHex(text: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
        )
        return bytesToHex(cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val unsigned = byte.toInt() and 0xFF
            append(HEX_DIGITS[unsigned ushr 4])
            append(HEX_DIGITS[unsigned and 0x0F])
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        return ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    /** `kgRandomString`：小写字母 + 数字。 */
    private fun randomString(length: Int): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val random = SecureRandom()
        return buildString(length) {
            repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
    }

    private const val HEX_DIGITS = "0123456789abcdef"
}
