package dev.folia.player.ui.player.lyric.nebbia

/**
 * 擦痕遮罩的线段收集器（移植上游 `nebbiaSegments.ts`）：照 2D 画布的 `setTransform / moveTo / lineTo / stroke`
 * 用法收线段，但不光栅化；每帧由 GPU 一次实例化画完，混合取最大值。
 *
 * 每段 6 个数：x0, y0, x1, y1, 线宽（遮罩像素）, 亮度 0..1。
 */
class NebbiaSegments(initialSegments: Int = 4096) {

    var data = FloatArray(SEGMENT_FLOATS * initialSegments)
        private set

    var count = 0
        private set

    private var a = 1f
    private var b = 0f
    private var c = 0f
    private var d = 1f
    private var e = 0f
    private var f = 0f

    /** 当前变换的缩放（矩阵都是旋转 × 等比缩放）。 */
    private var k = 1f

    /** 当前路径的点（已变换），一个子路径一段，NaN 分开。 */
    private val path = ArrayList<Float>(256)

    fun clear() {
        count = 0
        path.clear()
    }

    fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        this.a = a
        this.b = b
        this.c = c
        this.d = d
        this.e = e
        this.f = f
        this.k = kotlin.math.hypot(a, b)
    }

    fun moveTo(x: Float, y: Float) {
        if (path.isNotEmpty()) {
            path.add(Float.NaN)
            path.add(Float.NaN)
        }
        lineTo(x, y)
    }

    fun lineTo(x: Float, y: Float) {
        path.add(a * x + c * y + e)
        path.add(b * x + d * y + f)
    }

    /** 描当前路径（宽度在当前变换下），再清掉路径。只有一个点的子路径不画。 */
    fun stroke(width: Float, v: Float) {
        val w = width * k
        var i = 2
        while (i < path.size) {
            val x0 = path[i - 2]
            val y0 = path[i - 1]
            val x1 = path[i]
            val y1 = path[i + 1]
            if (!x1.isNaN() && !x0.isNaN()) push(x0, y0, x1, y1, w, v)
            i += 2
        }
        path.clear()
    }

    private fun push(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, v: Float) {
        if ((count + 1) * SEGMENT_FLOATS > data.size) {
            data = data.copyOf(data.size * 2)
        }
        val o = count * SEGMENT_FLOATS
        data[o] = x0
        data[o + 1] = y0
        data[o + 2] = x1
        data[o + 3] = y1
        data[o + 4] = w
        data[o + 5] = v
        count += 1
    }

    companion object {
        const val SEGMENT_FLOATS = 6
    }
}
