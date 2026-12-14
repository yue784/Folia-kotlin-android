package dev.folia.player.ui.player.lyric.tempera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlin.math.max

/**
 * 凝彩图片池的本地存储（对应上游 IndexedDB 的 `tempera_layer_image_<id>`）。
 *
 * 调参里只存图片 id 与摆放参数，位图文件放在应用私有目录 `files/tempera_images/<id>`；
 * 渲染器需要「真实分辨率」来做摆放缩放与模糊烘焙，控件缩略图可以另外按小尺寸解码。
 */
object TemperaImageStore {

    private const val DIR_NAME = "tempera_images"
    /** 渲染用解码的最长边上限：摆放尺寸与图片分辨率无关，降采样只省内存不改变画面大小。 */
    private const val MAX_RENDER_EDGE = 2048

    private fun dir(context: Context): File =
        File(context.filesDir, DIR_NAME).also { if (!it.exists()) it.mkdirs() }

    private fun safeName(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun fileFor(context: Context, id: String): File = File(dir(context), safeName(id))

    fun exists(context: Context, id: String): Boolean = fileFor(context, id).isFile

    /** 把选中的图片复制进私有目录；不是合法图片时返回 false 并清理。 */
    fun importFromUri(context: Context, uri: Uri, id: String): Boolean {
        val target = fileFor(context, id)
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

    fun load(context: Context, id: String, maxEdge: Int = MAX_RENDER_EDGE): Bitmap? {
        val file = fileFor(context, id)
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

    fun delete(context: Context, id: String) {
        runCatching { fileFor(context, id).delete() }
    }
}
