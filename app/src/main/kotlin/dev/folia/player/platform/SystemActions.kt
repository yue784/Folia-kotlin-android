package dev.folia.player.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 系统层面的两个动作：开外链、写剪贴板。
 *
 * 为什么单独放一层：设置页的「项目链接」「更新日志」和帮助页的「群号复制」都要用，
 * 而 Compose 的 `LocalClipboardManager` 在各版本里 API 不同（1.7 起换成 `ClipEntry`），
 * 直接用系统的 [ClipboardManager] 更稳，也不受 Compose 版本升级影响。
 */
object SystemActions {

    /**
     * 用系统浏览器 / 对应 App 打开链接。
     *
     * 返回 false 表示这台设备上没有能处理该链接的 App（比如极简 ROM 删掉了浏览器）——
     * 调用方要据此提示用户，而不是静默什么都不发生。
     */
    fun openUrl(context: Context, url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** 写剪贴板。Android 13 起系统会自己弹「已复制」提示，所以这里不再额外弹 Toast。 */
    fun copyText(context: Context, label: String, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
