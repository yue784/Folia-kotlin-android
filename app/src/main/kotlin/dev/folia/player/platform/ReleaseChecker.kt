package dev.folia.player.platform

import dev.folia.domain.update.VersionCompare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 「检查更新」的真实实现：读 GitHub 的 latest release。
 *
 * 侧载的安卓包没有应用商店渠道，唯一的发布记录就是仓库的 Releases 页面，所以这里直接问它。
 * **不下载、不静默安装**——本项目的发布物是 GitHub 上的 APK，安装由用户自己在浏览器里完成；
 * 把「找到新版本」做成一个能撒谎的进度条没有意义。
 *
 * 未授权请求有 60 次/小时的限额，够用；失败就是失败，如实告诉用户是哪一类失败。
 */
object ReleaseChecker {

    private const val OWNER_REPO = "yue784/folia-kotlin-android"

    /** 发布页（人也该去的地方，检查失败时同样给得出）。 */
    const val RELEASES_PAGE = "https://github.com/$OWNER_REPO/releases"
    const val REPOSITORY_PAGE = "https://github.com/$OWNER_REPO"

    private const val API_URL = "https://api.github.com/repos/$OWNER_REPO/releases/latest"

    sealed interface Result {
        /** 读到了最新发布。[newer] 是它相对 [currentVersion] 是否更新。 */
        data class Found(
            val tag: String,
            val title: String,
            val pageUrl: String,
            val newer: Boolean,
        ) : Result

        /** 仓库还一个发布都没建（GitHub 返回 404）。这不是错误，是「暂时没有可比的版本」。 */
        data object NoRelease : Result

        /** 网络 / 限额 / 解析失败。文案直接给用户看，所以要说人话。 */
        data class Failed(val message: String) : Result
    }

    suspend fun latest(currentVersion: String): Result = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "folia-player-android")
            }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> parse(connection.inputStream.bufferedReader().use { it.readText() }, currentVersion)
                404 -> Result.NoRelease
                403, 429 -> Result.Failed("GitHub 接口暂时限流，过一会儿再试")
                else -> Result.Failed("服务器返回 $code")
            }
        } catch (error: Exception) {
            // message 可能为 null（比如 NetworkOnMainThreadException），兜一个可读的默认值。
            Result.Failed(error.message ?: "网络不可用")
        } finally {
            connection?.disconnect()
        }
    }

    private fun parse(body: String, currentVersion: String): Result = runCatching {
        val json = JSONObject(body)
        val tag = json.optString("tag_name").ifBlank { json.optString("name") }
        val title = json.optString("name").ifBlank { tag }
        val pageUrl = json.optString("html_url").ifBlank { RELEASES_PAGE }
        Result.Found(
            tag = tag,
            title = title,
            pageUrl = pageUrl,
            newer = VersionCompare.isNewer(tag, currentVersion),
        )
    }.getOrElse { error ->
        Result.Failed("发布记录读不出来：${error.message ?: "格式不对"}")
    }
}
