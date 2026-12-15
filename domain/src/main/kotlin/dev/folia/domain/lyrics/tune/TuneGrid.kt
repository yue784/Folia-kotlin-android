package dev.folia.domain.lyrics.tune

import kotlin.math.floor

/**
 * 调谐的字符网格（上游 `tune/grid.ts` 的移植）。
 *
 * RGBA8：r = 字符码（可打印 ASCII 用码点本身，块元素用 252 + 1..3）、g = 亮度 0..255、
 * b = accent 0..255、a = 255。宽高为 1:2 的终端单元（一格里两行像素）。
 */
class TuneGrid(val cols: Int, val rows: Int) {

    val data: ByteArray = ByteArray(cols * rows * 4)
    val floor: Int = floor(rows * 0.74).toInt()
    val horizon: Int = floor(rows * 0.56).toInt()

    fun put(x: Int, y: Int, char: Char, light: Double, accent: Double = 0.0) {
        if (x < 0 || x >= cols || y < 0 || y >= rows) return
        val i = (y * cols + x) * 4
        data[i] = (char.code and 0xFF).toByte()
        data[i + 1] = clampByte(light * 255.0)
        data[i + 2] = clampByte(accent * 255.0)
        data[i + 3] = 0xFF.toByte()
    }

    /** 左对齐、以 `bottom` 为最后一行基线往上排若干行字符画（上游 `Grid.art`）。 */
    fun art(x: Int, bottom: Int, lines: List<String>, light: Double = 0.65) {
        for (row in lines.indices) {
            val line = lines[row]
            for (i in line.indices) {
                put(x + i, bottom + row + 1 - lines.size, line[i], light)
            }
        }
    }

    /** 换场景的溶解：按噪声阈值从旧网格逐格替换，`progress` 0..1（上游 `Grid.wipe`）。 */
    fun wipe(previous: TuneGrid, progress: Double) {
        for (y in 0 until rows) {
            val rowFactor = y.toDouble() / rows * 0.65
            for (x in 0 until cols) {
                if (noise(floor(x / 3.0).toInt(), y) * 0.35 + rowFactor < progress) continue
                val i = (y * cols + x) * 4
                data[i] = previous.data[i]
                data[i + 1] = previous.data[i + 1]
                data[i + 2] = previous.data[i + 2]
                data[i + 3] = previous.data[i + 3]
            }
        }
    }

    companion object {
        /** JS `Uint8Array[i] = Math.min(255, Math.max(0, v))`：夹取后向零截断。 */
        private fun clampByte(v: Double): Byte {
            val clamped = if (v < 0.0) 0.0 else if (v > 255.0) 255.0 else v
            return clamped.toInt().toByte()
        }
    }
}

/** 整数空间噪声（上游 `grid.ts` `noise`）：平移镜头时位置保持锚定在风景上。 */
fun noise(x: Int, y: Int): Double {
    var n = x * 374761393 + y * 668265263
    n = (n xor (n ushr 13)) * 1274126177
    val v = n xor (n ushr 16)
    return (v.toLong() and 0xFFFFFFFFL) / 4294967296.0
}

/** 双精度入参版本：JS `Math.imul` 先把参数 ToInt32（向零截断）。 */
fun noise(x: Double, y: Double): Double = noise(x.toInt(), y.toInt())

/** 一维地形插值（上游 `terrain`）：相邻整数噪声之间用 smoothstep 插值。 */
fun terrain(x: Double, seed: Int): Double {
    val i = floor(x).toInt()
    val f = x - i
    val a = noise(i, seed)
    return a + (noise(i + 1, seed) - a) * f * f * (3 - 2 * f)
}
