package dev.folia.domain.lyrics.tune

/** 画好的一条横幅像素图（0xAARRGGBB，`SCALE` 倍于终端格像素）。 */
class TuneBannerImage(val width: Int, val height: Int, val pixels: IntArray)

/**
 * 把一条横幅画成像素图（上游 `tune/lyricLayer.ts` 的 `paintBanner`）。
 *
 * 用横幅的真实颜色（墨色 + 关键字色）画整块不透明像素，最近邻采样，关键字边缘与其余字一样锐利；
 * 只有未唱部分整块按 sprite alpha 变淡。`SCALE=4`；粗字重向右加粗、细字重裁掉右缘，与网格着色器一致。
 */
object TuneBannerPainter {

    const val SCALE = 4

    fun paint(item: TuneBanner, height: Int, weightNorm: Double, tones: TuneTones): TuneBannerImage {
        val rows = 2 * height
        val width = maxOf(1, item.width * SCALE + SCALE)
        val imageHeight = maxOf(1, rows * SCALE)
        val pixels = IntArray(width * imageHeight)
        val colors = tones.of(item)
        val extend = TuneMath.jsRound(weightNorm * SCALE)

        fun fillRect(x0: Int, y0: Int, w: Int, h: Int, rgb: Int) {
            val color = (0xFF shl 24) or (rgb and 0xFFFFFF)
            val xStart = maxOf(0, x0)
            val xEnd = minOf(width, x0 + w)
            val yStart = maxOf(0, y0)
            val yEnd = minOf(imageHeight, y0 + h)
            if (xEnd <= xStart || yEnd <= yStart) return
            for (y in yStart until yEnd) {
                val row = y * width
                for (x in xStart until xEnd) pixels[row + x] = color
            }
        }

        for (i in item.letters.indices) {
            val letter = item.letters[i]
            val rgb = colors?.getOrNull(i) ?: tones.ink
            // 已点亮的像素集合：块 1 = 上半（行 row*2），2 = 下半，3 = 整格。
            val on = HashSet<Long>()
            val bits = ArrayList<IntArray>()
            for (p in letter.glyph.pixels) {
                if (p.block != 2) {
                    bits += intArrayOf(p.x, p.row * 2)
                    on += key(p.x, p.row * 2)
                }
                if (p.block != 1) {
                    bits += intArrayOf(p.x, p.row * 2 + 1)
                    on += key(p.x, p.row * 2 + 1)
                }
            }
            for (bit in bits) {
                val x = bit[0]
                val y = bit[1]
                val end = (key(x + 1, y) in on).not()
                val strokeWidth = if (end) maxOf(1, SCALE + extend) else SCALE
                fillRect((letter.offset + x) * SCALE, y * SCALE, strokeWidth, SCALE, rgb)
            }
        }
        return TuneBannerImage(width, imageHeight, pixels)
    }

    private fun key(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
}
