package dev.folia.domain.lyrics.tune

/**
 * 48 × 48 像素画布（上游 `actor.ts` / `portraits.ts` / `props.ts` 使用的 Canvas 2D 的最小等价物）：
 * 只支持平移与水平镜像（`translate` / `scale(-1, 1)`）、矩形裁剪（`clipRect`）与 1px 矩形填充。
 * 像素是 ARGB（0 为透明），与 Android `Bitmap` 的 `ARGB_8888` 布局一致，可直接上传 GL。
 */
class TuneCanvas(val width: Int = 48, val height: Int = 48) {

    val pixels = IntArray(width * height)

    private var ax = 1
    private var dySign = 1
    private var tx = 0
    private var ty = 0
    private var clipLeft = 0
    private var clipTop = 0
    private var clipRight = width
    private var clipBottom = height
    private val stack = ArrayList<IntArray>()

    fun clear() {
        pixels.fill(0)
    }

    fun save() {
        stack.add(intArrayOf(ax, dySign, tx, ty, clipLeft, clipTop, clipRight, clipBottom))
    }

    fun restore() {
        val state = stack.removeAt(stack.size - 1)
        ax = state[0]
        dySign = state[1]
        tx = state[2]
        ty = state[3]
        clipLeft = state[4]
        clipTop = state[5]
        clipRight = state[6]
        clipBottom = state[7]
    }

    /** `ctx.translate(x, y)`：平移按当前矩阵的方向叠加。 */
    fun translate(x: Int, y: Int) {
        tx += ax * x
        ty += dySign * y
    }

    /** `ctx.scale(sx, sy)`，这里只用到水平镜像 `scale(-1, 1)`。 */
    fun scale(sx: Int, sy: Int) {
        ax *= sx
        dySign *= sy
    }

    /** `ctx.beginPath(); ctx.rect(...); ctx.clip()`：把当前矩阵下的矩形并进设备空间裁剪区。 */
    fun clipRect(x: Int, y: Int, w: Int, h: Int) {
        val lx0 = minOf(x, x + w)
        val lx1 = maxOf(x, x + w)
        val ly0 = minOf(y, y + h)
        val ly1 = maxOf(y, y + h)
        val x0 = if (ax < 0) ax * lx1 + tx else ax * lx0 + tx
        val x1 = if (ax < 0) ax * lx0 + tx else ax * lx1 + tx
        val y0 = if (dySign < 0) dySign * ly1 + ty else dySign * ly0 + ty
        val y1 = if (dySign < 0) dySign * ly0 + ty else dySign * ly1 + ty
        clipLeft = maxOf(clipLeft, x0)
        clipTop = maxOf(clipTop, y0)
        clipRight = minOf(clipRight, x1)
        clipBottom = minOf(clipBottom, y1)
    }

    /** `ctx.fillRect(x, y, w, h)`，`color` 为 ARGB（0xFFRRGGBB 或带 alpha 的描边色）。 */
    fun fillRect(x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w == 0 || h == 0) return
        var rx = x
        var ry = y
        var rw = w
        var rh = h
        if (rw < 0) {
            rx += rw
            rw = -rw
        }
        if (rh < 0) {
            ry += rh
            rh = -rh
        }
        val dx0 = if (ax < 0) ax * (rx + rw) + tx else ax * rx + tx
        val dx1 = if (ax < 0) ax * rx + tx else ax * (rx + rw) + tx
        val dy0 = if (dySign < 0) dySign * (ry + rh) + ty else dySign * ry + ty
        val dy1 = if (dySign < 0) dySign * ry + ty else dySign * (ry + rh) + ty
        val x0 = maxOf(clipLeft, dx0, 0)
        val x1 = minOf(clipRight, dx1, width)
        val y0 = maxOf(clipTop, dy0, 0)
        val y1 = minOf(clipBottom, dy1, height)
        if (x0 >= x1 || y0 >= y1) return
        for (py in y0 until y1) {
            val row = py * width
            for (px in x0 until x1) pixels[row + px] = color
        }
    }

    fun alphaAt(x: Int, y: Int): Int =
        if (x < 0 || y < 0 || x >= width || y >= height) 0 else (pixels[y * width + x] ushr 24) and 0xFF
}

/** 解析 `#rrggbb` 为不透明 ARGB。 */
internal fun tuneHex(hex: String): Int {
    val start = if (hex.startsWith("#")) 1 else 0
    return (0xFF shl 24) or hex.substring(start).toInt(16)
}
