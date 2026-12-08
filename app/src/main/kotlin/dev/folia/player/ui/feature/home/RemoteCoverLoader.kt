package dev.folia.player.ui.feature.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线歌单封面（远端 URL）的加载器。
 *
 * 本工程没有引入图片库：本地封面走 `CoverLoader`（MediaStore），而歌单墙上的在线歌单
 * 只有一串远端地址。这里用最小的 `HttpURLConnection` + 内存 LRU 兜住——
 * 同一张封面在滚动中会反复请求，没有缓存会明显卡顿。
 *
 * 失败一律返回 null（界面落回唱片占位图），不弹错：封面不是内容本身。
 */
object RemoteCoverLoader {

    /** 按 URL 缓存解码后的位图；64 张约 10~20MB，退出页面即随进程释放。 */
    private val cache = LruCache<String, Bitmap>(64)

    suspend fun load(url: String, sizePx: Int): Bitmap? {
        if (url.isBlank()) return null
        val key = "$url@$sizePx"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bitmap = runCatching { download(url, sizePx) }.getOrNull()
            if (bitmap != null) cache.put(key, bitmap)
            bitmap
        }
    }

    private fun download(url: String, sizePx: Int): Bitmap? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            // 有的 CDN 对不带 Referer 的请求回 403。
            setRequestProperty("Referer", "https://y.qq.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            // 先按目标尺寸采样，避免把 1000px 的原图整张塞进内存。
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } finally {
            connection.disconnect()
        }
    }
}
