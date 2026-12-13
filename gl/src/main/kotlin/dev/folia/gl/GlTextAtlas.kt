package dev.folia.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLUtils

/**
 * 文字图集：把文字先栅格化到一张 Bitmap，再作为单张纹理交给 GL。
 *
 * 为什么不用 SDF：上游本来就是「canvas 栅格 → 纹理」这条路
 * （`dioramaTextRaster.ts:6-14`、`fumeCanvasText.ts`、`machi/engine/signRaster.ts`、
 * `sonnetTextViewBuilder.ts` 均如此）。这里保持同一路径，字形与上游一致，
 * 也避免自建字体解析。
 *
 * 生命周期：必须在 GL 线程创建/使用。图集写满时不自动扩容（扩容会让既有 UV 失效），
 * [obtain] 返回 null，调用方调用 [clear] 重建并重新提交本帧用到的条目。
 */
class GlTextAtlas(
    val sizePx: Int = 2048,
    private val paddingPx: Int = 2,
) {
    data class Entry(
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        val widthPx: Int,
        val heightPx: Int,
    )

    private val packer = ShelfPacker(sizePx, sizePx, paddingPx)
    private val bitmap: Bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val entries = HashMap<String, Entry>()

    private var textureId = 0
    private var released = false

    /** 每次 [clear] 自增；调用方可用它判断缓存是否需要重投。 */
    var generation: Int = 0
        private set

    val texture: Int get() = textureId

    /** 必须在 GL 线程调用一次。 */
    fun create() {
        check(!released) { "GlTextAtlas 已释放" }
        if (textureId != 0) return
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    /**
     * 取（或新建）一条文字条目的 UV。
     *
     * @param key 缓存键，需包含文本与字体/字号/颜色等所有影响像素的参数。
     * @param widthPx 栅格宽度（像素），由调用方用 Paint.measureText 等方式算好。
     * @param heightPx 栅格高度（像素）。
     * @param draw 在 (0,0)-(widthPx,heightPx) 的局部坐标系里绘制内容。
     * @return null 表示图集已满，调用方应 [clear] 后重试。
     */
    fun obtain(
        key: String,
        widthPx: Int,
        heightPx: Int,
        draw: (Canvas, RectF) -> Unit,
    ): Entry? {
        check(!released) { "GlTextAtlas 已释放" }
        check(textureId != 0) { "先调用 create()" }
        entries[key]?.let { return it }

        val slot = packer.pack(widthPx, heightPx) ?: return null
        val bounds = RectF(
            slot.x.toFloat(),
            slot.y.toFloat(),
            (slot.x + widthPx).toFloat(),
            (slot.y + heightPx).toFloat(),
        )

        canvas.save()
        canvas.clipRect(bounds)
        // 清空本块，避免上一轮残留字影。
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.translate(slot.x.toFloat(), slot.y.toFloat())
        draw(canvas, RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()))
        canvas.restore()

        uploadRegion(slot.x, slot.y, widthPx, heightPx)

        val entry = Entry(
            u0 = slot.x.toFloat() / sizePx,
            v0 = slot.y.toFloat() / sizePx,
            u1 = (slot.x + widthPx).toFloat() / sizePx,
            v1 = (slot.y + heightPx).toFloat() / sizePx,
            widthPx = widthPx,
            heightPx = heightPx,
        )
        entries[key] = entry
        return entry
    }

    /** 清空图集并整张重传；所有既有 Entry 失效。 */
    fun clear() {
        check(!released) { "GlTextAtlas 已释放" }
        bitmap.eraseColor(Color.TRANSPARENT)
        packer.reset()
        entries.clear()
        generation++
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun release() {
        if (released) return
        released = true
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
        bitmap.recycle()
    }

    private fun uploadRegion(x: Int, y: Int, widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        // texSubImage2D 的 Bitmap 变体不接受尺寸参数，这里裁一小块再按偏移上传。
        // 单条文字通常只有几百像素见方，这点临时分配可以接受；真要优化可换成
        // glTexSubImage2D + 像素 Buffer。
        val patch = Bitmap.createBitmap(bitmap, x, y, widthPx, heightPx)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, x, y, patch)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        patch.recycle()
    }

    /** 供调用方在绘制前设置采样状态（例如线性过滤 vs 最近邻）。 */
    fun bind(unit: Int = 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
    }

    companion object {
        /** 常用文本画笔：抗锯齿 + 子像素定位，与 Canvas 文字默认观感一致。 */
        fun textPaint(textSizePx: Float, color: Int = Color.WHITE): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSizePx
            this.color = color
            isSubpixelText = true
        }
    }
}
