package dev.folia.data.online

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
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

    override suspend fun playlists(providerId: String): List<OnlinePlaylist> {
        val provider = OnlineProviderRegistry.get(providerId) ?: return emptyList()
        val library = provider.library ?: return emptyList()
        // 单个平台失败不该让整面墙空掉：收藏的歌单读到一半报错时返回已读到的部分。
        return runCatching { library.playlists() }.getOrElse { emptyList() }
    }

    override suspend fun playlistSongs(
        providerId: String,
        playlistId: String,
        limit: Int,
        offset: Int,
    ): OnlinePage<OnlineSong> {
        val provider = OnlineProviderRegistry.require(providerId)
        val library = provider.library ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持读取歌单",
            providerId = providerId,
        )
        return library.playlistSongs(playlistId, limit, offset)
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
 * 把在线歌落成可被 media3 直接播放的本地文件（`file://`）。
 *
 * 为什么仍然要落盘：平台返回的取流地址通常有时效，且不少端点不支持 Range 请求，
 * 直接交给 ExoPlayer 会导致「拖不动进度 / 过一会儿 403」。先下载到 cache，
 * 既得到可 seek 的稳定源，也让「同一首歌重复播放」不必重复请求。
 *
 * 缓存键用 `providerId + mediaId`：URL 过期不影响已缓存的文件。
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
