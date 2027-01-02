package dev.folia.player.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 应用内更新的下载与安装（对照 sonnet `appUpdate.ts` 的下载 / 安装段）。
 *
 * 下载走 [HttpURLConnection] 流式写进应用私有目录（`files/updates/`），不进内存攒 Blob；
 * 安装必须交给系统安装器 —— Android 不允许应用自己静默装更新。
 * Android 8+ 上若还没开「允许来自此来源的应用」，先跳系统设置页并让界面提示回来再点一次。
 */
internal object ApkInstaller {

    data class DownloadOutcome(val path: String, val bytes: Long)

    enum class InstallOutcome {
        /** 已经把包交给系统安装器，界面弹的是系统那张确认页。 */
        Installing,

        /** 已跳到「允许来自此来源的应用」设置页；授权后用户回来再点一次安装。 */
        PermissionRequired,
    }

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val BUFFER_SIZE = 64 * 1024

    private val HTTP_4XX_PATTERN = Regex("HTTP 4(03|04)")

    suspend fun download(
        context: Context,
        url: String,
        version: String,
        onProgress: (receivedBytes: Long, totalBytes: Long) -> Unit,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "updates").apply { mkdirs() }
        val target = File(directory, "folia-kotlin-$version.apk")
        val part = File(directory, "folia-kotlin-$version.apk.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "folia-player-android")
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            // 服务端没给 Content-Length 时 total 为 0，界面退化成只报已下载量。
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: 0L
            var received = 0L
            onProgress(0L, total)
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        onProgress(received, total)
                    }
                    output.flush()
                }
            }
            if (!part.renameTo(target)) {
                // 某些文件系统 rename 不可用，退回复制后删掉半成品。
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            DownloadOutcome(target.absolutePath, received)
        } catch (error: Exception) {
            part.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun install(context: Context, apk: File): InstallOutcome = withContext(Dispatchers.Main) {
        if (!apk.exists() || apk.length() <= 0L) throw IOException("download-failed")
        if (!context.packageManager.canRequestPackageInstalls()) {
            // 没有「安装未知应用」权限：跳去系统设置页授权，回来后界面会提示再点一次。
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
            return@withContext InstallOutcome.PermissionRequired
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        InstallOutcome.Installing
    }

    /** 下载 / 安装失败的原因码（与 sonnet `describeDownloadFailure` 一致）。 */
    fun describeDownloadFailure(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            error is SocketTimeoutException || message.contains("timed out", ignoreCase = true) -> "download-timeout"
            HTTP_4XX_PATTERN.containsMatchIn(message) -> "download-http-error"
            message.contains("ENOSPC", ignoreCase = true) || message.contains("No space", ignoreCase = true) -> "download-no-space"
            message.contains("not shareable", ignoreCase = true) || message.contains("FileProvider", ignoreCase = true) -> "download-file-error"
            else -> "download-failed"
        }
    }
}
