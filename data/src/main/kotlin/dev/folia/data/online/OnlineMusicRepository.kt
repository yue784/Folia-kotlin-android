package dev.folia.data.online

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.OnlineTrackCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线音乐门面实现（对应 sonnet `omni.ts`）。
 *
 * 平台清单只从这里取，UI 拿到的永远是 `OnlineMusicProvider` 接口，
 * 不出现 `KugouProvider` 这种具体类型 —— 契约 01 §2 的依赖方向不变式。
 */
class OnlineMusicRepository : OnlineMusicFacade {

    override fun providers(): List<OnlineMusicProvider> = OnlineProviderRegistry.list()

    override fun capabilitiesOf(providerId: String): ProviderCapabilities? =
        OnlineProviderRegistry.get(providerId)?.capabilities

    override suspend fun searchSongs(
        providerId: String,
        query: String,
        limit: Int,
        offset: Int,
    ): OnlinePage<OnlineSong> {
        val provider = OnlineProviderRegistry.require(providerId)
        val search = provider.search ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持搜索",
            providerId = providerId,
        )
        return search.searchSongs(query, limit, offset)
    }

    override suspend fun resolveAudioSource(song: OnlineSong): OnlineAudioSource {
        val provider = OnlineProviderRegistry.forSong(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "未注册的平台：${song.sourceRef.providerId}",
            providerId = song.sourceRef.providerId,
        )
        val playback = provider.playback ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持播放",
            providerId = provider.id,
        )
        return playback.getAudioSource(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.NOT_PLAYABLE,
            message = "${provider.displayName} 没有给出播放地址",
            providerId = provider.id,
        )
    }

    override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
        val provider = OnlineProviderRegistry.forSong(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "未注册的平台：${song.sourceRef.providerId}",
            providerId = song.sourceRef.providerId,
        )
        val lyrics = provider.lyrics ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不提供歌词",
            providerId = provider.id,
        )
        return lyrics.getLyrics(song)
    }
}

/**
 * 把在线歌落成引擎能吃的本地文件。
 *
 * 为什么必须有这一层：`EnginePlayer` 的输入是 `openFd(track)`（
 * `di/AppModule.kt:152` → `contentResolver.openFileDescriptor`），它是 C++ 引擎的
 * 唯一入口，只认本地 fd。sonnet 的 Android 端用 `LocalAudioServer` 做 HTTP 代理，
 * 但那是给 WebView 的 `<audio>` 用的；folia-kotlin 的引擎没有网络输入，所以
 * 这里下载到 cache 再交给 fd —— 不改引擎，也不改 `PlayerController` 契约。
 *
 * 缓存键用 `providerId + mediaId`：同一首歌重复播放不重复下载；URL 过期也不影响
 * 已缓存的文件。
 */
class CachedOnlineTrackCache(
    private val facade: OnlineMusicFacade,
    private val cacheDir: File,
) : OnlineTrackCache {

    /**
     * 取流地址 + 下载都在 IO 线程：调用点是 `viewModelScope`（主线程），
     * 而这两步都是阻塞 IO —— 不切线程会抛 `NetworkOnMainThreadException`，
     * 表现为「点歌没反应」而日志里只有一条 message 为 null 的异常。
     */
    override suspend fun prepare(song: OnlineSong): Track = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "online").apply { if (!exists()) mkdirs() }
        val safeName = "${song.sourceRef.providerId}-${song.sourceRef.mediaId}"
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        // 先找已缓存文件：扩展名由当初下载时推断，扫一遍同名前缀即可。
        val cached = dir.listFiles()?.firstOrNull { it.name.startsWith("$safeName.") && it.length() > 0 }
        val file = cached ?: run {
            val source = facade.resolveAudioSource(song)
            val target = File(dir, "$safeName.${extensionOf(source.url)}")
            download(source.url, target)
            target
        }
        Track(
            id = "online:${song.sourceRef.providerId}:${song.sourceRef.mediaId}",
            uri = android.net.Uri.fromFile(file).toString(),
            title = song.name,
            artist = song.artistText,
            album = song.album?.name ?: "",
            durationMs = song.durationMs,
        )
    }

    private fun extensionOf(url: String): String {
        val path = url.substringBefore('?')
        val ext = path.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("mp3", "flac", "m4a", "aac", "ogg", "wav")) ext else "mp3"
    }

    private fun download(url: String, target: File) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", HttpJson.USER_AGENT)
            val status = connection.responseCode
            if (status !in 200..299) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.NETWORK,
                    message = "下载音频失败：HTTP $status",
                    httpStatus = status,
                )
            }
            // 先写 .part 再改名：中途失败不会留下一个「看起来已缓存」的坏文件。
            val partial = File(target.parentFile, "${target.name}.part")
            connection.inputStream.use { input ->
                partial.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
        } finally {
            connection.disconnect()
        }
    }
}
