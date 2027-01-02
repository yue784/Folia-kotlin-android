package dev.folia.player.platform

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.player.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 应用内更新的**唯一一份状态**（对照 sonnet `services/appUpdateCenter.ts`）：
 * 版本清单的检查结果 + 下载阶段 + 「忽略此版本」的记号。
 *
 * 状态有两个宿主：① 设置 → 帮助页里的更新面板；② 启动时自动弹出的更新提示。
 * 两边做的是同一件事（拉清单 → 下载 → 系统安装器），各拿一份 state 就会分叉；
 * 所以做成 Hilt 单例，两边读同一个 [state]、调同一组动作。
 */
@Singleton
class UpdateCenter @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {

    /** 下载阶段（对照 sonnet `UpdateDownloadPhase`）。 */
    sealed interface DownloadPhase {
        data object Idle : DownloadPhase

        /** [percent] 为 -1 表示总量未知（服务端没给 Content-Length）。 */
        data class Downloading(
            val receivedBytes: Long,
            val totalBytes: Long,
            val percent: Int,
        ) : DownloadPhase

        data class Downloaded(val path: String) : DownloadPhase

        data class Failed(val message: String) : DownloadPhase
    }

    enum class InstallNotice {
        None,

        /** 已经把「允许来自此来源的应用」设置页拉起来了。 */
        PermissionRequired,
    }

    data class State(
        /** 最近一次检查结果；从没查过为 null。 */
        val result: AppUpdateCheckResult? = null,
        val isChecking: Boolean = false,
        val phase: DownloadPhase = DownloadPhase.Idle,
        val installNotice: InstallNotice = InstallNotice.None,
        /** 用户跳过过的版本号；为 null 表示当前没有忽略任何版本。 */
        val ignoredVersion: String? = null,
    )

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        State(ignoredVersion = prefs.getString(KEY_IGNORED_VERSION, null)),
    )
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * 当前安装包的版本名（对应 sonnet 编译期注入的 `__APP_VERSION__`）。
     * 读自 PackageManager，带 `-rN` 迭代后缀时由 [dev.folia.domain.update.VersionCompare] 忽略。
     */
    val currentVersion: String = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.0"

    private val checkMutex = Mutex()
    private var inFlightCheck: Deferred<AppUpdateCheckResult>? = null

    /**
     * 请求检查更新。在飞的请求只有一个：启动时的自动检查和用户在设置页手点，
     * 谁先到谁用同一个结果，不会把同一份清单拉两遍。
     */
    suspend fun requestUpdateCheck(): AppUpdateCheckResult {
        val job = checkMutex.withLock {
            inFlightCheck?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
                _state.update { it.copy(isChecking = true) }
                try {
                    val next = AppUpdate.checkForUpdate(currentVersion)
                    _state.update { it.copy(result = next, isChecking = false) }
                    next
                } catch (error: CancellationException) {
                    _state.update { it.copy(isChecking = false) }
                    throw error
                } catch (error: Exception) {
                    _state.update { it.copy(isChecking = false) }
                    AppUpdateCheckResult.Failed(currentVersion, error.message ?: "check-failed")
                }
            }.also { inFlightCheck = it }
        }
        return job.await()
    }

    /**
     * 手动「检查更新」：比自动检查多一步 —— 先把上一次的下载结果清掉。
     * 版本已经可能变了，上次那个「下载完成」不该继续指向旧包。
     */
    suspend fun refreshUpdateCheck(): AppUpdateCheckResult {
        resetDownloadState()
        return requestUpdateCheck()
    }

    fun checkInBackground() {
        scope.launch { requestUpdateCheck() }
    }

    fun refreshCheckInBackground() {
        scope.launch { refreshUpdateCheck() }
    }

    // ---- 下载 / 安装 ----

    fun startUpdateDownload() {
        val result = _state.value.result as? AppUpdateCheckResult.UpdateAvailable ?: return
        val apk = result.release.apk ?: return
        if (_state.value.phase is DownloadPhase.Downloading) return
        scope.launch {
            _state.update {
                it.copy(
                    installNotice = InstallNotice.None,
                    phase = DownloadPhase.Downloading(0L, apk.sizeBytes, 0),
                )
            }
            try {
                val outcome = ApkInstaller.download(
                    context = context,
                    url = apk.downloadUrl,
                    version = result.release.version,
                    onProgress = { received, total ->
                        _state.update { current ->
                            if (current.phase !is DownloadPhase.Downloading) {
                                current
                            } else {
                                current.copy(
                                    phase = DownloadPhase.Downloading(
                                        receivedBytes = received,
                                        totalBytes = total,
                                        percent = progressPercent(received, total),
                                    ),
                                )
                            }
                        }
                    },
                )
                _state.update { it.copy(phase = DownloadPhase.Downloaded(outcome.path)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(phase = DownloadPhase.Failed(ApkInstaller.describeDownloadFailure(error)))
                }
            }
        }
    }

    fun installDownloadedUpdate() {
        val downloaded = _state.value.phase as? DownloadPhase.Downloaded ?: return
        scope.launch {
            try {
                val outcome = ApkInstaller.install(context, File(downloaded.path))
                _state.update {
                    it.copy(
                        installNotice = if (outcome == ApkInstaller.InstallOutcome.PermissionRequired) {
                            InstallNotice.PermissionRequired
                        } else {
                            InstallNotice.None
                        },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(phase = DownloadPhase.Failed(ApkInstaller.describeDownloadFailure(error)))
                }
            }
        }
    }

    fun resetDownloadState() {
        _state.update { it.copy(phase = DownloadPhase.Idle, installNotice = InstallNotice.None) }
    }

    // ---- 忽略某个版本 ----

    /** 这个版本有没有被用户跳过去。只比版本号：出了更新的版本就重新提示。 */
    fun isVersionIgnored(version: String?): Boolean =
        version != null && _state.value.ignoredVersion == version

    fun ignoreVersion(version: String) {
        // 存不下也得让「这次关掉」生效，所以下面的内存状态无论如何都改。
        runCatching { prefs.edit().putString(KEY_IGNORED_VERSION, version).apply() }
        _state.update { it.copy(ignoredVersion = version) }
    }

    private fun progressPercent(received: Long, total: Long): Int =
        if (total > 0L) ((received * 100L) / total).toInt().coerceIn(0, 100) else -1

    private companion object {
        const val PREFERENCES_NAME = "folia_update"
        const val KEY_IGNORED_VERSION = "folia_ignored_update_version"
    }
}
