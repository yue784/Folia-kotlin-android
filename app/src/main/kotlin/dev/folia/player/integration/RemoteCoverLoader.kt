package dev.folia.player.integration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线封面（远端 URL）的统一加载器 —— 全工程**唯一**一套远端取图实现。
 *
 * 所有主题（网格 / 墙面 / 播放页 / 播放条 / 头像）都共用这一份内存 LRU，
 * 不允许各自再 new 一套下载逻辑。本地封面走 [MediaStoreCoverLoader]，
 * 二者由 [AppCoverLoader] 按 albumId / URL 统一分流。
 *
 * 失败一律返回 null（界面落回唱片占位图），不弹错：封面不是内容本身。
 */
object RemoteCoverLoader {

    /**
     * 按 URL 缓存解码后的位图。容量按**字节**算（24MB 上限）：
     * 按张数算的话，一张 1000px 的封面就是 4MB，64 张直接把堆吃光。
     */
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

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
