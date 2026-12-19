package dev.folia.player.integration

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面加载契约（G4）。UI 只依赖这个函数类型拿图，不碰 ContentResolver。
 * 放 app 层 integration 而非 domain：domain 是纯 JVM 模块，不能出现 android.graphics.Bitmap。
 */
interface CoverLoader {
    suspend fun load(albumId: Long, sizePx: Int): Bitmap?
}

/**
 * 统一封面入口：全工程**唯一**的 [CoverLoader] 实现（由 DI 绑定）。
 *
 * - 合成专辑 id（在线歌）→ [OnlineCoverStore] 查远端 URL → [RemoteCoverLoader]；
 * - 其余（本地歌的 MediaStore 专辑 id）→ [MediaStoreCoverLoader]。
 *
 * 播放页 / 首页 / 网格 / 墙面都只依赖 `CoverLoader` 接口，不再各自拼装
 * "在线优先 + 本地回落"的分支——这正是此前每个主题各写一套的原因。
 */
class AppCoverLoader(
    context: Context,
    private val localFallback: LocalCoverStore,
) : CoverLoader {

    private val local = MediaStoreCoverLoader(context)

    override suspend fun load(albumId: Long, sizePx: Int): Bitmap? {
        if (OnlineCoverStore.isSynthetic(albumId)) {
            // 合成 id 只在远端正有效；未命中就返回 null，**不要**再丢给 MediaStore
            // （那个 id 在 MediaStore 里根本不存在，查也是白查）。
            val url = OnlineCoverStore.urlFor(albumId) ?: return null
            return RemoteCoverLoader.load(url, sizePx)
        }
        // 本地歌：先走 MediaStore albumart；缺失时走本地封面识别（内嵌 / 同目录 / 在线匹配）。
        return local.load(albumId, sizePx) ?: localFallback.load(albumId, sizePx)
    }
}

/**
 * MediaStore 封面实现：API 29+ 优先用 albums 集合的 loadThumbnail（albumart 老通道在新系统上
 * 经常抛 FileNotFoundException），失败回退 albumart 流；26–28 只走 albumart。
 * 内存 LruCache 兜底，避免大列表反复取图。
 */
class MediaStoreCoverLoader(private val context: Context) : CoverLoader {

    // 按**字节**算容量，不按张数：一张 512px 封面就是 1MB，128 张能吃掉上百兆，
    // 滑一会儿墙就 OOM（表现为"开着开着突然闪退"，堆栈尾巴全是 Bitmap）。
    // 键里带尺寸：同一个专辑的小图缓存不该顶掉大图。
    private val cache = object : LruCache<String, Bitmap>(cacheBudgetBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    override suspend fun load(albumId: Long, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (albumId < 0) return@withContext null
        val key = "$albumId@$sizePx"
        cache.get(key)?.let { return@withContext it }
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val size = Size(sizePx, sizePx)
            runCatching {
                context.contentResolver.loadThumbnail(albumsUri(albumId), size, null)
            }.getOrElse {
                runCatching {
                    context.contentResolver.loadThumbnail(ALBUM_ART_URI.append(albumId), size, null)
                }.getOrNull()
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                context.contentResolver.openInputStream(ALBUM_ART_URI.append(albumId))?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { source ->
                        Bitmap.createScaledBitmap(source, sizePx, sizePx, true)
                    }
                }
            }.getOrNull()
        }
        bitmap?.let { cache.put(key, it) }
        bitmap
    }

    /** albums 集合里的专辑行（API 29+ 支持直接 loadThumbnail 出封面）。 */
    private fun albumsUri(albumId: Long): Uri = ContentUris.withAppendedId(
        MediaStore.Audio.Albums.getContentUri(MediaStore.VOLUME_EXTERNAL),
        albumId,
    )

    private companion object {
        val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")

        /** 取堆的 1/8，夹在 8~40MB 之间：小内存机不撑爆，大内存机也不至于只留几张。 */
        fun cacheBudgetBytes(): Int {
            val eighth = Runtime.getRuntime().maxMemory() / 8
            return eighth.coerceIn(8L * 1024 * 1024, 40L * 1024 * 1024).toInt()
        }

        fun Uri.append(albumId: Long): Uri = ContentUris.withAppendedId(this, albumId)
    }
}
