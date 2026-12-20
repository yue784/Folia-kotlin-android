package dev.folia.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.aiCredentialDataStore: DataStore<Preferences> by preferencesDataStore("ai_credentials")

/**
 * AI 凭据的独立存储：与普通设置分开落盘，值用 Android Keystore 的 AES/GCM 密钥加密后再存。
 *
 *  - 不进入通用设置 map 的明文存储，也不再被配置码导出（即使被导出，ConfigCodec 也会过滤凭据键）；
 *  - Keystore 不可用（极少数系统/测试环境）时退化为带前缀的明文，功能不中断，仍与普通设置隔离；
 *  - 密钥丢失/换机后密文解不开：该值按「未配置」处理，界面会要求重新输入，而不是报错崩溃。
 */
class AiCredentialStore(private val context: Context) {

    val values: Flow<Map<String, String>> = context.aiCredentialDataStore.data.map { prefs ->
        val out = LinkedHashMap<String, String>()
        prefs.asMap().forEach { (key, value) ->
            val stored = value as? String ?: return@forEach
            decrypt(stored)?.let { out[key.name] = it }
        }
        out
    }.flowOn(Dispatchers.IO)

    suspend fun set(key: String, value: String?) {
        val prefKey = stringPreferencesKey(key)
        context.aiCredentialDataStore.edit { prefs ->
            if (value == null) {
                prefs.remove(prefKey)
            } else {
                prefs[prefKey] = encrypt(value)
            }
        }
    }

    private fun encrypt(plain: String): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            ENC_PREFIX + Base64.encodeToString(iv + cipherText, Base64.NO_WRAP)
        } catch (_: Exception) {
            // Keystore 不可用：仍放在独立存储里，带明文前缀，读取时可区分。
            PLAIN_PREFIX + Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun decrypt(stored: String): String? = try {
        when {
            stored.startsWith(ENC_PREFIX) -> {
                val bytes = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
                if (bytes.size <= IV_BYTES) return null
                val iv = bytes.copyOfRange(0, IV_BYTES)
                val cipherText = bytes.copyOfRange(IV_BYTES, bytes.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
                String(cipher.doFinal(cipherText), Charsets.UTF_8)
            }
            stored.startsWith(PLAIN_PREFIX) -> {
                String(Base64.decode(stored.removePrefix(PLAIN_PREFIX), Base64.NO_WRAP), Charsets.UTF_8)
            }
            else -> stored
        }
    } catch (_: Exception) {
        null
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "folia_ai_credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val ENC_PREFIX = "enc:"
        const val PLAIN_PREFIX = "plain:"
    }
}
