package dev.folia.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
    private val bitmap: Bitmap = AtlasBitmapPool.acquire(sizePx)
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
        // 只分配显存，不上传整张 16MB 空白位图：所有条目在首次使用前都会按区域清空并单独上传
        // （见 uploadRegion），整张上传纯属每次切样式/重建图集时白烧的带宽。
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
            sizePx, sizePx, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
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

    /**
     * 清空图集；所有既有 Entry 失效。
     *
     * 不需要（也不应该）整张重传：Entry 清空后旧像素不会再被任何顶点采样；新条目写入前
     * 都会先 CLEAR 自己的矩形（见 [obtain]）再把该矩形上传到 GPU。旧实现每次写满都
     * `eraseColor` + 整张 16MB `texImage2D`，重特效样式里图集一满就卡一下，正是这个来源。
     */
    fun clear() {
        check(!released) { "GlTextAtlas 已释放" }
        packer.reset()
        entries.clear()
        generation++
    }

    fun release() {
        if (released) return
        released = true
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
        entries.clear()
        AtlasBitmapPool.release(bitmap)
    }

    /** 供 [uploadRegion] 复用的像素/直传缓冲区，避免每个新字形都新建/回收一张 Bitmap。 */
    private var patchPixels = IntArray(0)
    private var uploadBuffer: ByteBuffer? = null

    private fun uploadRegion(x: Int, y: Int, widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        // 旧实现用 Bitmap.createBitmap(bitmap, x, y, w, h) 裁一小块再 GLUtils.texSubImage2D：
        // 每出现一个新字都要分配一张 Bitmap + 再拷一次像素 + 回收。换行时新行的字逐个
        // 进图集，连续分配回收直接拖慢一帧。这里改为复用 IntArray + direct ByteBuffer，
        // 通过 glTexSubImage2D 只上传该矩形。
        val count = widthPx * heightPx
        if (patchPixels.size < count) patchPixels = IntArray(count)
        val pixels = patchPixels
        bitmap.getPixels(pixels, 0, widthPx, x, y, widthPx, heightPx)
        var buf = uploadBuffer
        if (buf == null || buf.capacity() < count * 4) {
            buf = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())
            uploadBuffer = buf
        }
        buf.clear()
        var i = 0
        var o = 0
        while (i < count) {
            val p = pixels[i]
            buf.put(o, ((p shr 16) and 0xFF).toByte())
            buf.put(o + 1, ((p shr 8) and 0xFF).toByte())
            buf.put(o + 2, (p and 0xFF).toByte())
            buf.put(o + 3, ((p ushr 24) and 0xFF).toByte())
            i++
            o += 4
        }
        buf.position(0)
        buf.limit(count * 4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            x,
            y,
            widthPx,
            heightPx,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buf,
        )
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    /** 供调用方在绘制前设置采样状态（例如线性过滤 vs 最近邻）。 */
    fun bind(unit: Int = 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
    }

    companion object {
        /**
         * 图集位图复用池：重特效样式反复切换时每张 2048² 位图 16MB，新建/回收会带来明显
         * 原生内存分配与 GC 抖动。这里保留一张同尺寸位图循环使用（复用前不需要清空整张，
         * 每个条目写入前会清自己的区域），真正淘汰时才 recycle。
         */
        private object AtlasBitmapPool {
            private const val MAX_IDLE = 1
            private val lock = Any()
            private val idle = ArrayDeque<Bitmap>()

            fun acquire(sizePx: Int): Bitmap {
                synchronized(lock) {
                    val it = idle.iterator()
                    while (it.hasNext()) {
                        val b = it.next()
                        if (!b.isRecycled && b.width == sizePx && b.height == sizePx) {
                            it.remove()
                            return b
                        }
                    }
                }
                return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            }

            fun release(bitmap: Bitmap) {
                if (bitmap.isRecycled) return
                synchronized(lock) {
                    if (idle.size < MAX_IDLE) {
                        idle.addLast(bitmap)
                        return
                    }
                }
                bitmap.recycle()
            }
        }

        /** 常用文本画笔：抗锯齿 + 子像素定位，与 Canvas 文字默认观感一致。 */
        fun textPaint(textSizePx: Float, color: Int = Color.WHITE): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSizePx
            this.color = color
            isSubpixelText = true
        }
    }
}
