package dev.folia.player.ui.update

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.player.platform.AppUpdateCheckResult
import dev.folia.player.platform.UpdateCenter
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * 更新页 / 更新弹窗共用的 ViewModel：本身不持有状态，全部委托给进程级单例 [UpdateCenter]，
 * 这样两处界面读到的检查结果、下载进度和「忽略此版本」永远是一份。
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val center: UpdateCenter,
) : ViewModel() {

    val state: StateFlow<UpdateCenter.State> = center.state

    val currentVersion: String get() = center.currentVersion

    /** 启动提示用：等这次检查的最终结果。 */
    suspend fun requestCheck(): AppUpdateCheckResult = center.requestUpdateCheck()

    /** 设置页面板用：手点「检查更新 / 重新检查」，顺带清掉上一次的下载结果。 */
    fun refreshCheck() = center.refreshCheckInBackground()

    fun startDownload() = center.startUpdateDownload()

    fun install() = center.installDownloadedUpdate()

    fun ignoreVersion(version: String) = center.ignoreVersion(version)

    fun isVersionIgnored(version: String?): Boolean = center.isVersionIgnored(version)
}
