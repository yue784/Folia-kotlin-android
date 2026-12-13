package dev.folia.player.ui.player.lyric.lumiere

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLUtils
import kotlin.math.PI

/**
 * 程序生成的光学小贴图：柔光点（浮尘、字下光晕）、四芒星闪点、散景圆斑、横向拉丝。
 *
 * 移植自上游 `light/sprites.ts`：白色预乘、着色靠顶点色，整个运行时建一份、销毁时释放。
 * 必须在 GL 线程创建 / 使用。
 */
class LumiereSprites {

    var dot: Int = 0
        private set
    var star: Int = 0
        private set
    var bokeh: Int = 0
        private set
    var streak: Int = 0
        private set

    private val uploaded = ArrayList<Int>(4)

    /** @param scale 设备像素比，贴图按它放大，避免高 DPI 下发虚。 */
    fun create(scale: Float = 1f) {
        val s = scale.coerceIn(0.5f, 4f)
        dot = upload(drawDot((128 * s).toInt().coerceIn(64, 512)))
        star = upload(drawStar((256 * s).toInt().coerceIn(128, 768)))
        bokeh = upload(drawBokeh((128 * s).toInt().coerceIn(64, 512)))
        streak = upload(drawStreak((512 * s).toInt().coerceIn(256, 1024), (32 * s).toInt().coerceIn(16, 96)))
    }

    fun release() {
        if (uploaded.isEmpty()) return
        GLES20.glDeleteTextures(uploaded.size, uploaded.toIntArray(), 0)
        uploaded.clear()
        dot = 0
        star = 0
        bokeh = 0
        streak = 0
    }

    private fun upload(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        bitmap.recycle()
        uploaded += ids[0]
        return ids[0]
    }

    private fun canvasOf(width: Int, height: Int): Pair<Bitmap, Canvas> {
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        return bitmap to Canvas(bitmap)
    }

    private fun drawDot(size: Int): Bitmap {
        val (bitmap, canvas) = canvasOf(size, size)
        val r = size / 2.0f
        val gradient = RadialGradient(
            r, r, r,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(184, 255, 255, 255),
                Color.argb(51, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.18f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return bitmap
    }

    private fun drawStar(size: Int): Bitmap {
        val (bitmap, canvas) = canvasOf(size, size)
        val r = size / 2.0f
        val halo = RadialGradient(
            r, r, r * 0.5f,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(204, 255, 255, 255),
                Color.argb(36, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.12f, 0.4f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = halo })
        // 四条芒：细长的菱形，中间亮两端尖。
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        fun ray(angle: Double, length: Float, thickness: Float, alpha: Int) {
            canvas.save()
            canvas.translate(r, r)
            canvas.rotate((angle * 180.0 / PI).toFloat())
            paint.shader = LinearGradient(
                0f, 0f, length, 0f,
                Color.argb(alpha, 255, 255, 255), Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP,
            )
            val path = android.graphics.Path()
            path.moveTo(0f, -thickness)
            path.lineTo(length, 0f)
            path.lineTo(0f, thickness)
            path.close()
            canvas.drawPath(path, paint)
            canvas.restore()
        }
        for (i in 0 until 4) ray((PI / 2) * i, r * 0.98f, size * 0.018f, 242)
        for (i in 0 until 4) ray((PI / 2) * i + PI / 4, r * 0.42f, size * 0.01f, 115)
        return bitmap
    }

    private fun drawBokeh(size: Int): Bitmap {
        val (bitmap, canvas) = canvasOf(size, size)
        val r = size / 2.0f
        val gradient = RadialGradient(
            r, r, r * 0.96f,
            intArrayOf(
                Color.argb(89, 255, 255, 255),
                Color.argb(107, 255, 255, 255),
                Color.argb(191, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.78f, 0.9f, 1f),
            Shader.TileMode.CLAMP,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient }
        canvas.drawCircle(r, r, r * 0.96f, paint)
        return bitmap
    }

    private fun drawStreak(width: Int, height: Int): Bitmap {
        val (bitmap, canvas) = canvasOf(width, height)
        val horizontal = LinearGradient(
            0f, 0f, width.toFloat(), 0f,
            intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(255, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = horizontal }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        // destination-in：用竖向渐变把上下两端擦掉，成一条中段实、两端虚的光带。
        val vertical = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(255, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = vertical
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), maskPaint)
        return bitmap
    }
}
