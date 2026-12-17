package dev.folia.player.ui.player.lyric.cappella

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import dev.folia.domain.lyrics.cappella.CappellaPackImage
import java.io.File
import java.io.InputStream
import kotlin.math.max

/**
 * 群唱自定义头像 / 表情包的本地存储（对应上游 IndexedDB 里的 `cappella_custom_avatar_images`
 * / `cappella_custom_emoji_images`）。
 *
 * 设置里只存 `id|name` 列表（见 `CappellaStyleCodec`），图片文件放在应用私有目录
 * `files/cappella_images/{avatar,emo}/<id>`。
 */
object CappellaImageStore {

    const val KIND_AVATAR = "avatar"
    const val KIND_EMO = "emo"

    private fun dir(context: Context, kind: String): File =
        File(File(context.filesDir, "cappella_images"), kind).also { if (!it.exists()) it.mkdirs() }

    private fun safeName(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun fileFor(context: Context, kind: String, id: String): File =
        File(dir(context, kind), safeName(id))

    /** 把选中的图片复制进私有目录；不是合法图片时返回 false 并清理。 */
    fun importFromUri(context: Context, kind: String, uri: Uri, id: String): Boolean {
        val target = fileFor(context, kind, id)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.absolutePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }.getOrElse {
            runCatching { target.delete() }
            false
        }
    }

    fun load(context: Context, kind: String, id: String, maxEdge: Int = 384): Bitmap? {
        val file = fileFor(context, kind, id)
        if (!file.isFile) return null
        return decodeFile(file, maxEdge)
    }

    fun delete(context: Context, kind: String, id: String) {
        runCatching { fileFor(context, kind, id).delete() }
    }

    fun clear(context: Context, kind: String) {
        runCatching { dir(context, kind).listFiles()?.forEach { it.delete() } }
    }
}

/** 一组内置头像 / 表情（取自 `assets/cappella/`，文件顺序对齐上游 `localeCompare`）。 */
object CappellaBuiltinAssets {

    private const val AVATAR_DIR = "cappella/avatar"
    private const val EMO_DIR = "cappella/emo"

    @Volatile private var avatars: List<CappellaPackImage>? = null
    @Volatile private var emojis: List<CappellaPackImage>? = null

    fun avatars(context: Context): List<CappellaPackImage> {
        avatars?.let { return it }
        val list = listPngNames(context, AVATAR_DIR).map { file ->
            val name = file.substringBeforeLast('.')
            CappellaPackImage(id = "builtin-avatar-$name", name = name)
        }
        avatars = list
        return list
    }

    fun emojis(context: Context): List<CappellaPackImage> {
        emojis?.let { return it }
        val list = listPngNames(context, EMO_DIR).map { file ->
            val name = file.substringBeforeLast('.')
            CappellaPackImage(id = "builtin-$name", name = name)
        }
        emojis = list
        return list
    }

    private fun listPngNames(context: Context, dir: String): List<String> =
        runCatching {
            context.assets.list(dir)
                ?.filter { it.endsWith(".png", ignoreCase = true) }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())

    fun assetPath(dir: String, fileName: String): String = "$dir/$fileName"

    const val AVATAR_ASSET_DIR = AVATAR_DIR
    const val EMO_ASSET_DIR = EMO_DIR
}

/** 一张群唱图片的来源：内置资源或私有目录文件。 */
sealed class CappellaImageRef {
    abstract val key: String

    data class Asset(val path: String) : CappellaImageRef() {
        override val key: String = "asset:$path"
    }

    data class File(val kind: String, val id: String) : CappellaImageRef() {
        override val key: String = "file:$kind:$id"
    }
}

/** 群唱图片解码缓存：头像 40dp、表情最大 178dp，按上限降采样即可。 */
object CappellaImageCache {

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(context: Context, ref: CappellaImageRef, maxEdge: Int): Bitmap? {
        val key = ref.key + "@" + maxEdge
        cache.get(key)?.let { return it }
        val bitmap = when (ref) {
            is CappellaImageRef.Asset -> decodeResource(
                open = { context.assets.open(ref.path) },
                maxEdge = maxEdge,
            )
            is CappellaImageRef.File -> CappellaImageStore.load(context, ref.kind, ref.id, maxEdge)
        } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    private fun decodeResource(open: () -> InputStream, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // inJustDecodeBounds 时刻意返回 null，只看 bounds 是否读到了尺寸。
        runCatching { open().use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { open().use { BitmapFactory.decodeStream(it, null, options) } }.getOrNull()
    }
}

internal fun decodeFile(file: File, maxEdge: Int): Bitmap? {
    if (!file.isFile) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, options)
    }.getOrNull()
}

@Composable
internal fun rememberCappellaImage(ref: CappellaImageRef?, maxEdge: Int): ImageBitmap? {
    val context = LocalContext.current
    return remember(ref, maxEdge) {
        ref?.let { CappellaImageCache.load(context.applicationContext, it, maxEdge)?.asImageBitmap() }
    }
}
