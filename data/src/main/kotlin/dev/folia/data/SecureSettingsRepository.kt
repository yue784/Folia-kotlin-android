package dev.folia.data

import dev.folia.domain.ai.AiSettingsKeys
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 把普通设置与 AI 凭据合成同一个 [SettingsRepository] 视图：
 *  - 读取时把加密凭据存储里的值合并进来，上层（连接解析、AI 设置）无需关心存储位置；
 *  - 写入时凭据键路由到 [AiCredentialStore]，其余键仍写普通 DataStore；
 *  - 首次读取把旧版本落在普通设置里的 AI 密钥迁移到凭据存储并删掉明文副本。
 */
class SecureSettingsRepository(
    private val settings: SettingsRepository,
    private val credentials: AiCredentialStore,
) : SettingsRepository {

    private val migrateLock = Mutex()
    @Volatile private var migrated = false

    override val values: Flow<Map<String, String>> = flow {
        migrateLegacySecrets()
        emitAll(combine(settings.values, credentials.values) { plain, secret -> plain + secret })
    }

    private suspend fun migrateLegacySecrets() {
        if (migrated) return
        migrateLock.withLock {
            if (migrated) return
            // 迁移失败也不能让整个设置流断掉：旧键还在普通设置里，合并视图仍能读到它。
            runCatching {
                val legacy = settings.values.first().filterKeys { AiSettingsKeys.isSecretKey(it) }
                if (legacy.isNotEmpty()) {
                    legacy.forEach { (key, value) -> credentials.set(key, value) }
                    // 凭据已入加密存储：从普通设置里全部移除（包括空的旧值）。
                    legacy.keys.forEach { key -> settings.set(key, null) }
                }
            }
            migrated = true
        }
    }

    override suspend fun set(key: String, value: String?) {
        if (AiSettingsKeys.isSecretKey(key)) {
            // 先把可能残留的旧明文副本清掉，再写加密存储。
            settings.set(key, null)
            credentials.set(key, value)
        } else {
            settings.set(key, value)
        }
    }

    override suspend fun setAll(entries: Map<String, String>) {
        val secret = entries.filterKeys { AiSettingsKeys.isSecretKey(it) }
        val plain = entries.filterKeys { !AiSettingsKeys.isSecretKey(it) }
        if (plain.isNotEmpty()) settings.setAll(plain)
        if (secret.isNotEmpty()) {
            secret.forEach { (key, value) ->
                settings.set(key, null)
                credentials.set(key, value)
            }
        }
    }
}
