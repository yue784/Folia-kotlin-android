package dev.folia.player.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/**
 * 「所有文件访问」（MANAGE_EXTERNAL_STORAGE）的查询与跳转。
 *
 * 为什么需要它：本端的曲库只有一条来源——MediaStore。而两侧的 sidecar 文件
 * （`歌曲.lrc` / `歌曲.mp3.lrc` 及 `*.t.lrc` 翻译）不在媒体库里，只能按绝对路径读，
 * 走的是 [java.io.File]。Android 10 起分区存储限制了这条路：
 *
 *  - API ≤ 29：`READ_EXTERNAL_STORAGE` 就能按路径读共享存储里的普通文件；
 *  - API 30–32：`READ_EXTERNAL_STORAGE` 仍可读，但系统已提示这条路将收紧；
 *  - API ≥ 33：`READ_MEDIA_AUDIO` 只覆盖音频本身，**非媒体文件（.lrc/.vtt）按路径读不到**，
 *    只有「所有文件访问」才能读。
 *
 * 与 sonnet 的处理一致（`FoliaNativePlugin.requestAllFilesAccess`）：这是受限权限，
 * 弹窗要不来，只能跳系统设置让用户手动开；开完返回时由存储页重新查一次状态。
 * 没开也不是错误——媒体库里的歌照常能播能列，只是同名歌词文件找不到。
 */
object StorageAccess {

    /** 是否已拿到「所有文件访问」。API < 30 没有这个概念，按已授权处理（那时读文件本来就不受限）。 */
    fun isAllFilesGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    /**
     * 跳系统设置里的「所有文件访问」页。
     *
     * 先试带包名的深链（直接落在本应用那一页），有的 ROM 不认再退到通用列表页；
     * 两个都打不开返回 false，调用方要提示用户而不是静默失败。
     */
    fun openAllFilesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val packageUri = Uri.fromParts("package", context.packageName, null)
        val direct = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(direct) }.isSuccess) return true
        val generic = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(generic) }.isSuccess
    }
}
