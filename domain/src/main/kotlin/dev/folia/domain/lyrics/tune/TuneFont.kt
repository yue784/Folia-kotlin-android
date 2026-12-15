package dev.folia.domain.lyrics.tune

import kotlin.math.ceil

/** 一个终端格里的块元素（`block`：1 = 上半，2 = 下半，3 = 整格）。 */
data class TunePixel(val x: Int, val row: Int, val block: Int)

/** 一个字符的字形：advance 宽度（格数）与按两行像素合成后的块列表。 */
data class TuneGlyph(val width: Int, val pixels: List<TunePixel>)

/** Canvas 回退画出来的字形：advance 与每行 16 位掩码（bit15 = 最左像素）。 */
class TuneFallbackGlyph(val width: Int, val rows: IntArray)

/**
 * 位图子集缺字时的回退画法（上游 `runtime.ts` 的 `canvasGlyphs`）：
 * 用系统无衬线按位图字号画字、裁成整像素。domain 不依赖 Android，由 app 侧提供实现。
 */
fun interface TuneGlyphFallback {
    fun draw(char: String, rows: Int, baseline: Int): TuneFallbackGlyph?
}

/**
 * 像素字体解析（上游 `tune/lyrics.ts` 的 `pixelFont`）。
 *
 * 字体是 Fusion Pixel Font 10px 的自定义容器 `FPX1`（见 `assets/tune/fusion-pixel-10px.fpx`）：
 * little endian：`b"FPX1"`, u8 rows, u8 baseline, u16 0, u32 n，随后
 * n×u32 升序码点、n×u8 advance、n×rows×u16 位图（bit15 = 最左像素）。
 */
class TunePixelFont private constructor(
    /** 终端行数 = ceil(位图行数 / 2)。 */
    val height: Int,
    /** 字体位图行数。 */
    val rows: Int,
    val baseline: Int,
    private val count: Int,
    private val codepoints: IntArray,
    private val advances: IntArray,
    private val bitmaps: ShortArray,
    private val fallback: TuneGlyphFallback?,
) {
    private val cache = HashMap<Int, TuneGlyph>()

    fun glyph(char: String): TuneGlyph {
        val code = char.codePointAt(0)
        cache[code]?.let { return it }
        // 升序码点的二分。
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (codepoints[mid].toLong() and 0xFFFFFFFFL < (code.toLong() and 0xFFFFFFFFL)) lo = mid + 1 else hi = mid
        }
        val found = lo < count && codepoints[lo] == code
        // 字体缺的标记与格式字符（零宽空格、连接符、变体选择符）不占宽度。
        val blank = !found && TuneChar.isBlankLike(char)
        // 子集没有的其它文字（西里尔、希腊、越南语字母、罕见汉字）交给 Canvas 按位图字号画；不行就画盒子。
        val drawn = if (found || blank) null else fallback?.draw(char, rows, baseline)
        val width = when {
            found -> advances[lo]
            blank -> if (TuneChar.isSpaceString(char)) 4 else 0
            drawn != null -> drawn.width
            else -> 10
        }
        fun bits(y: Int): Int {
            if (y >= rows) return 0
            if (found) return bitmaps[lo * rows + y].toInt() and 0xFFFF
            if (drawn != null) return drawn.rows.getOrElse(y) { 0 }
            if (blank || y < 3 || y > rows - 3) return 0
            return if (y == 3 || y == rows - 3) 0xFF00 else 0x8100
        }
        val pixels = ArrayList<TunePixel>()
        var y = 0
        while (y < rows) {
            val top = bits(y)
            val bottom = bits(y + 1)
            for (x in 0 until width) {
                val mask = 0x8000 ushr x
                val block = (if (top and mask != 0) 1 else 0) + (if (bottom and mask != 0) 2 else 0)
                if (block != 0) pixels += TunePixel(x, y / 2, block)
            }
            y += 2
        }
        val glyph = TuneGlyph(width, pixels)
        cache[code] = glyph
        return glyph
    }

    companion object {
        /**
         * 解析 FPX1 字体。`bitmaps` 以 u16 行数据按 little endian 拼成 ShortArray 存入，
         * 每个码点的第 y 行位于 `count*5` 字节之后的 `(lo*rows+y)*2` 字节处。
         */
        fun parse(bytes: ByteArray, fallback: TuneGlyphFallback? = null): TunePixelFont {
            val magic = if (bytes.size >= 12) String(bytes, 0, 4, Charsets.US_ASCII) else ""
            val rows = if (magic.isNotEmpty()) bytes[4].toInt() and 0xFF else 0
            val baseline = if (magic.isNotEmpty()) bytes[5].toInt() and 0xFF else 0
            val count = if (magic.isNotEmpty()) readU32(bytes, 8) else 0
            // 网关拿 index.html 顶替过期文件名时，不能把它当字形读。
            require(magic == "FPX1" && bytes.size >= 12 + count * (5 + rows * 2)) { "Tune: not a pixel font" }
            val codepoints = IntArray(count)
            for (i in 0 until count) codepoints[i] = readU32(bytes, 12 + i * 4)
            val advances = IntArray(count)
            val advancesStart = 12 + count * 4
            for (i in 0 until count) advances[i] = bytes[advancesStart + i].toInt() and 0xFF
            val bitmapStart = 12 + count * 5
            val totalRows = count * rows
            val bitmaps = ShortArray(totalRows)
            for (i in 0 until totalRows) {
                val off = bitmapStart + i * 2
                val lo = bytes[off].toInt() and 0xFF
                val hi = bytes[off + 1].toInt() and 0xFF
                bitmaps[i] = ((hi shl 8) or lo).toShort()
            }
            return TunePixelFont(
                height = ceil(rows / 2.0).toInt(),
                rows = rows,
                baseline = baseline,
                count = count,
                codepoints = codepoints,
                advances = advances,
                bitmaps = bitmaps,
                fallback = fallback,
            )
        }

        private fun readU32(bytes: ByteArray, offset: Int): Int {
            val b0 = bytes[offset].toInt() and 0xFF
            val b1 = bytes[offset + 1].toInt() and 0xFF
            val b2 = bytes[offset + 2].toInt() and 0xFF
            val b3 = bytes[offset + 3].toInt() and 0xFF
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }
    }
}

/** 与 JavaScript 的 `\p{M}` / `\p{Cf}` / `\s` 对齐的字符分类（调谐多处用到）。 */
internal object TuneChar {

    /** JS `\s` 覆盖的空白字符集合（ECMAScript WhiteSpace + LineTerminator）。 */
    fun isSpaceCp(cp: Int): Boolean =
        cp == 0x09 || cp == 0x0A || cp == 0x0B || cp == 0x0C || cp == 0x0D || cp == 0x20 ||
            cp == 0xA0 || cp == 0x1680 || cp in 0x2000..0x200A || cp == 0x2028 || cp == 0x2029 ||
            cp == 0x202F || cp == 0x205F || cp == 0x3000 || cp == 0xFEFF

    fun isMarkCp(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt(),
        -> true
        else -> false
    }

    fun isFormatCp(cp: Int): Boolean = Character.getType(cp) == Character.FORMAT.toInt()

    /** 整串是单个空白字符（上游 `/\s/u.test(char)`，char 为单码点或字素）。 */
    fun isSpaceString(char: String): Boolean {
        if (char.isEmpty()) return false
        val cp = char.codePointAt(0)
        return isSpaceCp(cp)
    }

    /** 上游 `/^[.…。\s]*$/u`。 */
    fun isOnlyEllipsisOrSpace(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val c = Character.toChars(cp)
            if (!(cp == '.'.code || cp == '…'.code || cp == '。'.code || isSpaceCp(cp))) return false
            i += c.size
        }
        return true
    }

    /** 上游 `!/[\p{M}\p{Cf}\s]/u.test(char)` 取反：空白、标记或格式字符（不占宽度）。 */
    fun isBlankLike(char: String): Boolean {
        if (char.isEmpty()) return true
        val cp = char.codePointAt(0)
        return isSpaceCp(cp) || isMarkCp(cp) || isFormatCp(cp)
    }
}
