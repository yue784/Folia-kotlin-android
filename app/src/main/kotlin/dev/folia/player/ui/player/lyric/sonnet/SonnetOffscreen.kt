package dev.folia.player.ui.player.lyric.sonnet

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

/**
 * 把 Compose 的 [DrawScope] 绘制落到离屏 [Bitmap] 上，供商籁 GLES 后处理链作为输入纹理。
 * 用 Compose 公开的 `ImageBitmap` + `Canvas(ImageBitmap)`，原有场景绘制函数完全不用改写，
 * 保证后处理开启前后画面逐字一致。
 *
 * 早先版本反射 `AndroidCanvas.setInternalCanvas` 复用 Compose 内部类：release 包的 R8
 * 会把 `androidx.compose.ui.graphics.AndroidCanvas` 改名，反射直接抛 ClassNotFoundException
 * 导致开商籁后处理闪退。这里改用公开 API，不再依赖混淆后的类名。
 *
 * `scale` 是超采样倍率：画布放大后统一缩放到原坐标空间绘制，所有以 widthPx / heightPx
 * 为基准的排版和装饰自动按倍率同步，不会错位。
 */
object SonnetOffscreen {

    fun draw(
        widthPx: Int,
        heightPx: Int,
        scale: Float,
        density: Float,
        block: DrawScope.() -> Unit,
    ): Bitmap {
        val w = (widthPx * scale).roundToInt().coerceAtLeast(1)
        val h = (heightPx * scale).roundToInt().coerceAtLeast(1)
        val image = ImageBitmap(w, h, ImageBitmapConfig.Argb8888, hasAlpha = true)
        val canvas = ComposeCanvas(image)
        val scope = CanvasDrawScope()
        scope.drawContext.apply {
            size = Size(widthPx.toFloat(), heightPx.toFloat())
            this.canvas = canvas
            this.density = Density(density, 1f)
            if (scale != 1f) transform.scale(scale, scale)
        }
        scope.block()
        return image.asAndroidBitmap()
    }
}
