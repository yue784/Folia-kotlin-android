package dev.folia.data.online

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.folia.domain.repository.AudioKey
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 音频缓存的文件密钥管理：Keystore 主密钥（KEK）包着随机数据密钥（DEK）。
 *
 * 为什么不直接用 Keystore 里的密钥去加密文件：Keystore 的密钥设计上就不可导出
 * 字节，而 CTR 模式需要把密钥字节交给 `Cipher`。所以采用标准的信封加密：
 *
 *  - KEK：AndroidKeyStore 生成，`PURPOSE_ENCRYPT|DECRYPT`，不可导出，不出 TEE；
 *  - DEK：32 字节随机数，用 KEK + AES-GCM 包起来存 SharedPreferences；
 *  - 文件密钥：DEK + 每个文件独立的 IV（HMAC 派生）。
 *
 * 攻击者拿到 APK 或缓存文件都拿不到 DEK —— 要解密必须先在本机的 Keystore 里
 * 用 KEK 解封，而 KEK 的明文永远不会出现在进程内存之外。
 *
 * Keystore 不可用（极少数定制 ROM / 被 root 改坏的 TEE）时退化为明文存 DEK：
 * 文件仍然是密文、仍然不能直接播放，只是防护从「硬件」降到「文件系统权限」。
 * 宁可降级也不要让整个在线播放因为 Keystore 抛异常而不可用。
 */
internal class AudioCacheKeys(context: Context) {

    private val appContext = context.applicationContext

    /**
     * 懒加载：这个类在 Hilt 构造 [EncryptedAudioCache] 时就会实例化，而
     * `getSharedPreferences` 首次会同步读 XML —— 不能把它放在启动路径上。
     */
    private val prefs by lazy { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    @Volatile
    private var dekCache: ByteArray? = null

    /** Keystore 彻底坏掉：本次进程内不再重试，直接当作「没有密钥」。 */
    @Volatile
    private var unavailable = false

    @Volatile
    private var fingerprintCache: String? = null

    /** 某个缓存文件对应的密钥：同一把 DEK，IV 逐文件派生。 */
    fun derive(fileName: String): AudioKey? = runCatching {
        val dek = dek() ?: return null
        AudioKey(key = dek, iv = ivFor(dek, fileName))
    }.getOrNull()

    /**
     * 当前 DEK 的指纹（SHA-256 前 16 个 hex 字符）。
     *
     * 用作缓存子目录名：KEK 解封失败时我们会换一把新 DEK，旧密文用新密钥解必然
     * 是噪音。按指纹分目录，换密钥就等于换目录，旧文件永远不会被误读，
     * 只会被容量回收清掉。
     */
    fun fingerprint(): String? {
        fingerprintCache?.let { return it }
        val dek = dek() ?: return null
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(dek)
        val value = digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        fingerprintCache = value
        return value
    }

    private fun ivFor(dek: ByteArray, fileName: String): ByteArray {
        val mac = Mac.getInstance(MAC_ALGORITHM)
        mac.init(SecretKeySpec(dek, MAC_ALGORITHM))
        // 加前缀是为了让「音频 IV」与将来可能出现的其他 HMAC 用途互不干扰。
        return mac.doFinal("folia-audio-iv:$fileName".toByteArray(Charsets.UTF_8)).copyOf(IV_SIZE)
    }

    private fun dek(): ByteArray? {
        dekCache?.let { return it }
        if (unavailable) return null
        synchronized(this) {
            dekCache?.let { return it }
            val value = runCatching { loadOrCreateDek() }.getOrElse {
                unavailable = true
                null
            }
            dekCache = value
            return value
        }
    }

    private fun loadOrCreateDek(): ByteArray {
        prefs.getString(KEY_PLAIN_DEK, null)?.let { encoded ->
            return Base64.decode(encoded, Base64.NO_WRAP)
        }
        prefs.getString(KEY_WRAPPED_DEK, null)?.let { stored ->
            // 解封失败（例如用户清了 Keystore 但没清应用数据）：换一把新 DEK，
            // 旧缓存文件解不开会被当作未命中重新下载，不会崩。
            return runCatching { unwrap(stored) }.getOrElse { createDek() }
        }
        return createDek()
    }

    private fun createDek(): ByteArray {
        val dek = ByteArray(DEK_SIZE).also { SecureRandom().nextBytes(it) }
        val wrapped = runCatching { wrap(dek) }.getOrNull()
        if (wrapped != null) {
            prefs.edit().putString(KEY_WRAPPED_DEK, wrapped).apply()
        } else {
            prefs.edit().putString(KEY_PLAIN_DEK, Base64.encodeToString(dek, Base64.NO_WRAP)).apply()
        }
        return dek
    }

    private fun wrap(dek: ByteArray): String {
        val cipher = Cipher.getInstance(GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, kek())
        val iv = cipher.iv
        val sealed = cipher.doFinal(dek)
        // 1 字节 IV 长度 + IV + 密文：不同 ROM 的 GCM 默认 IV 长度可能不是 12。
        val payload = ByteArray(1 + iv.size + sealed.size)
        payload[0] = iv.size.toByte()
        iv.copyInto(payload, destinationOffset = 1)
        sealed.copyInto(payload, destinationOffset = 1 + iv.size)
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun unwrap(stored: String): ByteArray {
        val payload = Base64.decode(stored, Base64.NO_WRAP)
        val ivSize = payload[0].toInt()
        require(ivSize in 12..16) { "GCM IV 长度异常：$ivSize" }
        val iv = payload.copyOfRange(1, 1 + ivSize)
        val sealed = payload.copyOfRange(1 + ivSize, payload.size)
        val cipher = Cipher.getInstance(GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, kek(), GCMParameterSpec(128, iv))
        return cipher.doFinal(sealed)
    }

    private fun kek(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (store.getEntry(KEK_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEK_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // 不要求用户认证：播放应该在锁屏 / 后台继续，不能被生物识别拦住。
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "folia_audio_cache_keys"
        const val KEK_ALIAS = "folia_audio_cache_kek"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_WRAPPED_DEK = "dek_wrapped"
        const val KEY_PLAIN_DEK = "dek_plain"
        const val GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val MAC_ALGORITHM = "HmacSHA256"
        const val DEK_SIZE = 32
        const val IV_SIZE = 16
    }
}
