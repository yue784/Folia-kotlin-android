package dev.folia.player.integration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线封面（远端 URL）的下载实现 —— 全工程**唯一**一套远端取图/解码逻辑。
 *
 * D4 之后它**不再是缓存入口**：内存 LRU、in-flight 去重、失败集合都收口在 [CoverRepository]，
 * 这里只保留 [fetch]（下载 + 按目标尺寸采样解码，失败返回 null、界面落回占位图）。
 * [load] 为历史调用点保留，直接转发共享仓库 —— 即使还有未迁移的调用点，命中的也是同一份缓存，
 * 不会再出现「各屏一套远端 LRU」。
 */
object RemoteCoverLoader {

    /** 兼容入口：等价于 [CoverRepository.loadUrl]（同一份缓存与 in-flight 去重）。 */
    suspend fun load(url: String, sizePx: Int): Bitmap? = CoverRepository.loadUrl(url, sizePx)

    /** 下载并按目标尺寸采样解码；只由 [CoverRepository] 在缓存未命中时调用。 */
    internal suspend fun fetch(url: String, sizePx: Int): Bitmap? {
        if (url.isBlank() || sizePx <= 0) return null
        return withContext(Dispatchers.IO) {
            try {
                download(url, sizePx)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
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
