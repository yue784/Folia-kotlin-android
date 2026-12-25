package dev.folia.player.integration

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面加载契约（G4）。UI 只依赖这个函数类型拿图，不碰 ContentResolver。
 * 放 app 层 integration 而非 domain：domain 是纯 JVM 模块，不能出现 android.graphics.Bitmap。
 *
 * D4 之后：全工程的位图缓存、in-flight 去重、失败集合都在 [CoverRepository]；接口的两个
 * `load` 只是它的两种调用形态（`load(albumId, size)` 给既有 UI 的 `loadCover` 参数用，
 * `load(albumId, url, size)` 是带来源的统一语义）。
 */
interface CoverLoader {
    /** 专辑 id 通道：本地 MediaStore 专辑 id，或 [OnlineCoverStore] 的在线合成 id。 */
    suspend fun load(albumId: Long, sizePx: Int): Bitmap?

    /**
     * 统一封面读取语义：`url` 非空 → 远端；否则按 `albumId` 本地 / 合成分流。
     * 与 [load] 共用同一份缓存。默认实现保证旧实现兼容（只认 albumId 的旧实现忽略 url）。
     */
    suspend fun load(albumId: Long, url: String?, sizePx: Int): Bitmap? = load(albumId, sizePx)
}

/**
 * 统一封面入口：全工程**唯一**的 [CoverLoader] 实现（由 DI 绑定，@Singleton）。
 *
 * 实际读取/缓存全部委托给进程级 [CoverRepository]（一份字节 LRU + in-flight 去重 + 失败集合），
 * 本地/远端分流在它内部完成：
 * - 合成专辑 id（在线歌）/ 传入的 URL → [OnlineCoverStore] 查远端 URL → 远端取图；
 * - 其余（本地歌的 MediaStore 专辑 id）→ MediaStore → [LocalCoverStore] 识别回落。
 *
 * 构造时把本地通道装进 [CoverRepository]：之后即使某个 Composable 直接调
 * `CoverRepository.load(...)`（头像 / 探索页 / 歌单选择器等只有 URL 的封面），命中的也是
 * 同一份缓存，不会出现第二套请求/缓存。
 */
class AppCoverLoader(
    context: Context,
    private val localFallback: LocalCoverStore,
) : CoverLoader {

    private val local = MediaStoreCoverLoader(context)

    init {
        CoverRepository.installLocalSource { albumId, sizePx ->
            local.load(albumId, sizePx) ?: localFallback.load(albumId, sizePx)
        }
    }

    override suspend fun load(albumId: Long, sizePx: Int): Bitmap? =
        CoverRepository.load(albumId, null, sizePx)

    override suspend fun load(albumId: Long, url: String?, sizePx: Int): Bitmap? =
        CoverRepository.load(albumId, url, sizePx)
}

/**
 * MediaStore 封面实现：API 29+ 优先用 albums 集合的 loadThumbnail（albumart 老通道在新系统上
 * 经常抛 FileNotFoundException），失败回退 albumart 流；26–28 只走 albumart。
 *
 * 内存缓存已收口到 [CoverRepository]（按字节 LRU），这里不再自己持有 LRU——否则从
 * `loadCover` 进来的本地封面会和 `CoverRepository.load` 直读的封面各存一份。
 */
class MediaStoreCoverLoader(private val context: Context) : CoverLoader {

    override suspend fun load(albumId: Long, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (albumId < 0) return@withContext null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
    }

    /** albums 集合里的专辑行（API 29+ 支持直接 loadThumbnail 出封面）。 */
    private fun albumsUri(albumId: Long): Uri = ContentUris.withAppendedId(
        MediaStore.Audio.Albums.getContentUri(MediaStore.VOLUME_EXTERNAL),
        albumId,
    )

    private companion object {
        val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")

        fun Uri.append(albumId: Long): Uri = ContentUris.withAppendedId(this, albumId)
    }
}
