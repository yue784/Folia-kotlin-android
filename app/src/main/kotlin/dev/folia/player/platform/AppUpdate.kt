package dev.folia.player.platform

import dev.folia.domain.update.VersionCompare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 应用内检查更新（对照 sonnet `services/appUpdate.ts`）。
 *
 * 版本清单读 GitHub Releases 的 latest，摊成一份小清单（version / page_url / notes /
 * assets …），再走同一条「比对版本号 → 下载 APK → 交给系统安装器」的链路。
 * 也兼容自建静态清单的形状（`version` + `download_url`）。
 *
 * 与 sonnet 一致：只负责取清单、挑产物、比版本号，不碰 UI；失败不抛异常，
 * 把能展示给用户的原因码放在 [AppUpdateCheckResult.Failed.message] 里。
 */

/** 一个可下载的发布产物（APK）。 */
data class AppReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

/** 从发布清单摊出来的一份版本信息（对照 sonnet `AppReleaseInfo`）。 */
data class AppReleaseInfo(
    /** 去掉 v 前缀的版本号，例如 0.2.2。 */
    val version: String,
    /** 原始标签，例如 v0.2.2。 */
    val tag: String,
    /** Release 标题（可能为空）。 */
    val name: String,
    /** Release 页面地址，供「打开发布页」使用。 */
    val pageUrl: String,
    /** Release 正文（更新日志）。 */
    val notes: String,
    val publishedAt: String?,
    /** 唯一可安装的 APK（按后缀挑出来的）。 */
    val apk: AppReleaseAsset?,
)

/** 检查结果（对照 sonnet `AppUpdateCheckResult`）。 */
sealed interface AppUpdateCheckResult {
    val currentVersion: String

    data class UpdateAvailable(
        override val currentVersion: String,
        val release: AppReleaseInfo,
    ) : AppUpdateCheckResult

    data class UpToDate(
        override val currentVersion: String,
        val release: AppReleaseInfo,
    ) : AppUpdateCheckResult

    /** [message] 是失败原因码（`manifest-missing` / `rate-limited` / `timeout` …），由界面翻成人话。 */
    data class Failed(
        override val currentVersion: String,
        val message: String,
    ) : AppUpdateCheckResult
}

object AppUpdate {

    private const val OWNER_REPO = "yue784/folia-kotlin-android"

    /** 发布页（人也该去的地方，检查失败时同样给得出）。 */
    const val RELEASES_PAGE = "https://github.com/$OWNER_REPO/releases"
    const val REPOSITORY_PAGE = "https://github.com/$OWNER_REPO"

    private const val MANIFEST_URL = "https://api.github.com/repos/$OWNER_REPO/releases/latest"

    /**
     * 请求超时。检查更新是个后台动作，网络对不上时不该让用户对着转圈等，
     * 超时后界面给的是一条能看懂的失败原因 + 手动入口。
     */
    private const val REQUEST_TIMEOUT_MS = 12_000

    private val RATE_LIMIT_PATTERN = Regex("HTTP (403|429)")

    /** 取一次清单并和 [currentVersion] 比较。任何失败都折成 [AppUpdateCheckResult.Failed]。 */
    suspend fun checkForUpdate(currentVersion: String): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            parseCheckResult(fetchManifest(), currentVersion)
        } catch (error: SocketTimeoutException) {
            AppUpdateCheckResult.Failed(currentVersion, "timeout")
        } catch (error: Exception) {
            AppUpdateCheckResult.Failed(currentVersion, describeFetchFailure(error))
        }
    }

    /**
     * 解析一份 GitHub Release（或兼容的静态清单）应答并比对版本。
     * 单列出来是为了不碰网络也能验证版本比对与产物挑选。
     */
    internal fun parseCheckResult(body: String, currentVersion: String): AppUpdateCheckResult {
        val manifest = toManifest(JSONObject(body))
            ?: return AppUpdateCheckResult.Failed(currentVersion, "empty-manifest")
        val version = manifest.version.removePrefix("v").removePrefix("V").trim()
        if (version.isEmpty()) return AppUpdateCheckResult.Failed(currentVersion, "empty-manifest")

        val apk = pickReleaseAsset(manifest.assets, "apk")
            ?: manifest.downloadUrl
                ?.takeIf { assetExtensionOf(it) == "apk" }
                ?.let { AppReleaseAsset(name = fileNameOf(it), downloadUrl = it, sizeBytes = manifest.size) }
            ?: return AppUpdateCheckResult.Failed(currentVersion, "no-apk")

        val release = AppReleaseInfo(
            version = version,
            tag = manifest.version,
            name = manifest.name,
            pageUrl = manifest.pageUrl,
            notes = manifest.notes,
            publishedAt = manifest.publishedAt,
            apk = apk,
        )
        return if (VersionCompare.compare(version, currentVersion) > 0) {
            AppUpdateCheckResult.UpdateAvailable(currentVersion, release)
        } else {
            AppUpdateCheckResult.UpToDate(currentVersion, release)
        }
    }

    /**
     * 从产物列表里挑出要装的那一个。
     *
     * 只按后缀挑，不认文件名格式（CI 的产物名会变，后缀不会）。同一后缀有多个时
     * 优先带 `release` 的，其次取体积大的（真正的安装包总比校验文件大）。
     */
    internal fun pickReleaseAsset(assets: List<AppReleaseAsset>, extension: String): AppReleaseAsset? {
        val candidates = assets.filter { assetExtensionOf(it.name) == extension.lowercase() }
        if (candidates.isEmpty()) return null
        val preferred = candidates.filter { it.name.contains("release", ignoreCase = true) }
        return (preferred.ifEmpty { candidates }).maxByOrNull { it.sizeBytes }
    }

    private fun fetchManifest(): String {
        val connection = (URL(MANIFEST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = REQUEST_TIMEOUT_MS
            readTimeout = REQUEST_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "folia-player-android")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    /** 把失败原因翻成 sonnet 的失败码。未知原因保留原样，界面会兜底成「检查失败」。 */
    internal fun describeFetchFailure(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            RATE_LIMIT_PATTERN.containsMatchIn(message) -> "rate-limited"
            message.contains("HTTP 404") -> "manifest-missing"
            error is SocketTimeoutException || message.contains("timed out", ignoreCase = true) -> "timeout"
            else -> message.ifBlank { "check-failed" }
        }
    }

    private data class Manifest(
        val version: String,
        val name: String,
        val pageUrl: String,
        val notes: String,
        val publishedAt: String?,
        val downloadUrl: String?,
        val size: Long,
        val assets: List<AppReleaseAsset>,
    )

    /**
     * 把 GitHub Releases 的 latest 应答摊成清单形状。
     * 也认原本那份静态清单形状（`version` + `download_url`）。
     */
    private fun toManifest(json: JSONObject): Manifest? {
        val explicitVersion = json.stringOrNull("version")
        val explicitDownload = json.stringOrNull("download_url")
        if (explicitVersion != null || explicitDownload != null) {
            val version = explicitVersion ?: return null
            return Manifest(
                version = version,
                name = json.stringOrNull("name") ?: version,
                pageUrl = json.stringOrNull("page_url") ?: RELEASES_PAGE,
                notes = json.stringOrNull("notes") ?: "",
                publishedAt = json.stringOrNull("published_at"),
                downloadUrl = explicitDownload,
                size = json.optLong("size").coerceAtLeast(0L),
                assets = parseAssets(json.optJSONArray("assets")),
            )
        }
        val tag = json.stringOrNull("tag_name") ?: return null
        return Manifest(
            version = tag,
            name = json.stringOrNull("name") ?: tag,
            pageUrl = json.stringOrNull("html_url") ?: RELEASES_PAGE,
            notes = json.stringOrNull("body") ?: "",
            publishedAt = json.stringOrNull("published_at"),
            downloadUrl = null,
            size = 0L,
            assets = parseAssets(json.optJSONArray("assets")),
        )
    }

    private fun parseAssets(array: JSONArray?): List<AppReleaseAsset> {
        if (array == null) return emptyList()
        val assets = ArrayList<AppReleaseAsset>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val name = item.stringOrNull("name") ?: continue
            val url = item.stringOrNull("browser_download_url") ?: continue
            assets += AppReleaseAsset(name, url, item.optLong("size").coerceAtLeast(0L))
        }
        return assets
    }

    private fun JSONObject.stringOrNull(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).trim().takeIf { it.isNotEmpty() }

    /** 解析产物后缀名。`folia-sonnet-0.7.19-release.apk` → `apk`；带查询串也认。 */
    private fun assetExtensionOf(nameOrUrl: String): String {
        val withoutQuery = nameOrUrl.substringBefore('?').substringBefore('#')
        val dot = withoutQuery.lastIndexOf('.')
        return if (dot == -1) "" else withoutQuery.substring(dot + 1).lowercase()
    }

    /** 从下载地址里取文件名：`.../folia-v0.2.2.apk?x=1` → `folia-v0.2.2.apk`。 */
    private fun fileNameOf(url: String): String {
        val withoutQuery = url.substringBefore('?').substringBefore('#')
        val slash = withoutQuery.lastIndexOf('/')
        val name = if (slash == -1) withoutQuery else withoutQuery.substring(slash + 1)
        return name.ifBlank { "folia-update.apk" }
    }
}
