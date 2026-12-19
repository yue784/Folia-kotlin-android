package dev.folia.player.integration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 本地歌曲封面识别与补全。
 *
 * MediaStore 的 albumart 缺失时（无内嵌封面、专辑 id 查不到图）按顺序尝试：
 *  1. 本会话 / 磁盘缓存（`filesDir/local-covers/a_<albumId>.img`）；
 *  2. 音频文件的**内嵌封面**（[MediaMetadataRetriever.embeddedPicture]，ID3/FLAC/MP4 cover）；
 *  3. 同目录封面图（`cover.*` / `folder.*` / `album.*` / `front.*` 或目录里唯一一张图）；
 *  4. **在线严格匹配**（歌名规范化一致 + 歌手命中 + 时长接近）取专辑封面下回来。
 *
 * 识别结果缩到 600px JPEG 落盘，下次启动直接命中；失败也记 7 天负缓存避免反复网络请求。
 * [LibraryCatalog] 每次扫描后调用 [updateTracks] 提供 albumId → 曲目，供按需解析。
 */
@Singleton
class LocalCoverStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val online: OnlineMusicFacade,
) {
    private val dir = File(context.filesDir, "local-covers")

    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    @Volatile
    private var byAlbum: Map<Long, List<Track>> = emptyMap()

    private val _version = MutableStateFlow(0)
    /** 封面缓存变化版本；需要刷新的页面可观察它重建 key。 */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val locks = ConcurrentHashMap<Long, Mutex>()

    fun updateTracks(tracks: List<Track>) {
        byAlbum = tracks.filter { it.albumId >= 0 }.groupBy { it.albumId }
        _version.value += 1
    }

    /** 已识别好的缓存文件（通知栏 / Lite 等直接用 content/file URI 的场景）。 */
    fun cachedFileFor(albumId: Long): File? {
        if (albumId < 0) return null
        val file = File(dir, "a_$albumId.img")
        return file.takeIf { it.isFile && it.length() > 0 }
    }

    suspend fun load(albumId: Long, sizePx: Int): Bitmap? {
        if (albumId < 0) return null
        val key = "$albumId@$sizePx"
        memory.get(key)?.let { return it }
        val lock = locks.getOrPut(albumId) { Mutex() }
        val file = lock.withLock { ensureCached(albumId) } ?: return null
        return withContext(Dispatchers.IO) {
            val bitmap = decodeSampled(file, sizePx)
            if (bitmap != null) memory.put(key, bitmap)
            bitmap
        }
    }

    /** 解析并缓存指定专辑的封面文件；失败返回 null（写负缓存）。 */
    private suspend fun ensureCached(albumId: Long): File? = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = File(dir, "a_$albumId.img")
        if (target.isFile && target.length() > 0) return@withContext target
        val miss = File(dir, "a_$albumId.miss")
        if (miss.isFile && System.currentTimeMillis() - miss.lastModified() < MISS_TTL_MS) {
            return@withContext null
        }
        val tracks = byAlbum[albumId].orEmpty()
        if (tracks.isEmpty()) return@withContext null

        var bytes: ByteArray? = null
        // 1) 音频内嵌封面
        for (track in tracks) {
            bytes = embeddedCover(track) ?: continue
            if (bytes.isNotEmpty()) break
            bytes = null
        }
        // 2) 同目录封面图
        if (bytes == null) {
            for (track in tracks) {
                bytes = folderCover(track) ?: continue
                if (bytes.isNotEmpty()) break
                bytes = null
            }
        }
        // 3) 在线严格匹配取专辑封面
        if (bytes == null) {
            val track = tracks.firstOrNull { it.title.isNotBlank() }
            if (track != null) {
                val matched = runCatching {
                    online.matchOnlineSong(
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = track.durationMs,
                    )
                }.getOrNull()
                val url = matched?.album?.coverUrl?.takeIf { it.isNotBlank() }
                if (url != null) bytes = downloadCover(url)
            }
        }

        if (bytes == null || bytes.isEmpty()) {
            runCatching { miss.writeText("1") }
            return@withContext null
        }
        val saved = saveScaled(target, bytes)
        if (saved) {
            miss.delete()
            _version.value += 1
            target
        } else {
            runCatching { miss.writeText("1") }
            null
        }
    }

    private fun embeddedCover(track: Track): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(track.uri))
            retriever.embeddedPicture?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun folderCover(track: Track): ByteArray? {
        if (track.folderPath.isBlank()) return null
        val files = runCatching {
            File(track.folderPath).listFiles()?.filter {
                it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS && it.length() in 1..MAX_COVER_BYTES
            }
        }.getOrNull().orEmpty()
        if (files.isEmpty()) return null
        val preferred = files.firstOrNull { file ->
            val base = file.nameWithoutExtension.lowercase()
            base in COVER_NAMES || COVER_PREFIXES.any { base.startsWith(it) }
        } ?: files.singleOrNull()
        return preferred?.let { runCatching { it.readBytes() }.getOrNull() }
    }

    private fun downloadCover(url: String): ByteArray? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            setRequestProperty("Referer", "https://y.qq.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val bytes = input.readBytes()
                bytes.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES }
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun saveScaled(target: File, raw: ByteArray): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= CACHE_MAX_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            raw, 0, raw.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return false
        val side = maxOf(decoded.width, decoded.height)
        val scaled = if (side <= CACHE_MAX_PX) decoded else {
            val ratio = CACHE_MAX_PX.toFloat() / side
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 86, out) }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    private fun decodeSampled(file: File, sizePx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private companion object {
        const val CACHE_MAX_PX = 600
        const val MAX_COVER_BYTES = 12 * 1024 * 1024
        const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1000
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp")
        val COVER_NAMES = setOf("cover", "folder", "album", "front", "poster", "artwork", "thumb")
        val COVER_PREFIXES = listOf("cover", "folder", "album", "front")
    }
}
