package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Glyph
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Pt
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphSource
import dev.folia.domain.lyrics.nebbia.NebbiaStrokeCount
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 字形来源：AnimCJK 笔顺（assets/nebbia/strokes.bin）优先，没有时用主题字体做骨架追踪。
 *
 * 笔顺数据只 mmap 一次（`NBS2` 头部自带 codepoint 索引与块偏移），按字二分定位，
 * 不再把整个文件扫一遍、也不占 Java 堆；单字结果再进 LruCache。
 */
class NebbiaGlyphFactory(
    context: Context,
    private val typeface: Typeface,
) : NebbiaGlyphSource, NebbiaStrokeCount {

    private val data: StrokeData? = NebbiaPreload.strokes(context)
    private val cache = object : LinkedHashMap<String, Any>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?): Boolean = size > 512
    }
    private val none = Any()

    override fun count(ch: String): Int =
        if (ch.length != 1) 0 else data?.strokeCount(ch.codePointAt(0)) ?: 0

    override fun glyph(ch: String): Glyph? {
        if (ch.isBlank() || ch.length != 1) return null
        cache[ch]?.let { return if (it === none) null else it as Glyph }
        val medians = data?.polylines(ch.codePointAt(0))
        val polys = if (medians != null) {
            medians.map { stroke -> NebbiaGlyphMath.catmull(stroke, 6) }
        } else {
            NebbiaSkeleton.polys(ch, typeface)
        }
        val glyph = if (polys == null) null else NebbiaGlyphMath.measure(polys)
        cache[ch] = glyph ?: none
        return glyph
    }
}

/**
 * 笔顺文件的进程级句柄。
 *
 * 进播放页之前先在后台把它映射进来，GL 线程第一次排版时就不必再读 2 MB 资源。
 * 映射本身不占堆，重复调用只做一次。
 */
object NebbiaPreload {

    private const val TAG = "NebbiaPreload"

    @Volatile
    private var data: StrokeData? = null

    @Volatile
    private var started = false

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nebbia-preload").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    /** 已经在映射就直接返回；没开始就现在映射（调用方若在主线程，请用 [warm]）。 */
    fun strokes(context: Context): StrokeData? {
        data?.let { return it }
        val app = context.applicationContext ?: context
        synchronized(this) {
            data?.let { return it }
            val loaded = StrokeData.load(app)
            data = loaded
            return loaded
        }
    }

    /** 后台预热，不阻塞调用方；失败只记日志，字形会退回字体骨架。 */
    fun warm(context: Context) {
        if (data != null || started) return
        synchronized(this) {
            if (data != null || started) return
            started = true
        }
        val app = context.applicationContext ?: context
        executor.execute {
            try {
                if (strokes(app) == null) Log.w(TAG, "笔顺资源不可用，回退字体骨架")
            } catch (t: Throwable) {
                Log.w(TAG, "笔顺预加载失败", t)
            }
        }
    }
}

/**
 * `NBS2` 笔顺文件：
 * ```
 * "NBS2" | u32 count | u32 codes[count] | u32 offsets[count] | blocks
 * block:  u16 strokeCount, 每笔 (u16 n, int16 x, int16 y ...)
 * ```
 * codes 升序，可二分；坐标是 1024 格，按上游 `y' = 900 - y` 的口径直接除以 1024。
 */
class StrokeData private constructor(
    private val buf: ByteBuffer,
    private val count: Int,
    private val offsetsBase: Int,
) {

    fun strokeCount(cp: Int): Int {
        val i = indexOf(cp)
        if (i < 0) return 0
        return buf.getShort(blockStart(i)).toInt() and 0xFFFF
    }

    fun polylines(cp: Int): List<List<Pt>>? {
        val i = indexOf(cp)
        if (i < 0) return null
        var p = blockStart(i)
        val strokeCount = buf.getShort(p).toInt() and 0xFFFF
        p += 2
        val out = ArrayList<List<Pt>>(strokeCount)
        repeat(strokeCount) {
            val n = buf.getShort(p).toInt() and 0xFFFF
            p += 2
            val pts = ArrayList<Pt>(n)
            var q = p
            repeat(n) {
                val x = buf.getShort(q).toDouble() / 1024.0
                val y = buf.getShort(q + 2).toDouble() / 1024.0
                q += 4
                pts += Pt(x, y)
            }
            p = q
            out += pts
        }
        return out
    }

    private fun blockStart(i: Int): Int = buf.getInt(offsetsBase + i * 4)

    private fun indexOf(cp: Int): Int {
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = buf.getInt(CODES + mid * 4)
            when {
                v < cp -> lo = mid + 1
                v > cp -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    companion object {
        private const val CODES = 8

        fun load(context: Context): StrokeData? = try {
            val mapped = map(context)
            if (mapped == null) {
                null
            } else if (
                mapped.get(0) != 'N'.code.toByte() || mapped.get(1) != 'B'.code.toByte() ||
                mapped.get(2) != 'S'.code.toByte() || mapped.get(3) != '2'.code.toByte()
            ) {
                Log.w("NebbiaPreload", "笔顺文件版本不匹配，忽略")
                null
            } else {
                val count = mapped.getInt(4)
                StrokeData(mapped, count, CODES + count * 4)
            }
        } catch (t: Throwable) {
            Log.w("NebbiaPreload", "笔顺文件读取失败", t)
            null
        }

        /** 优先 mmap（资源未压缩时可行），退化成读进堆内存。 */
        private fun map(context: Context): ByteBuffer? {
            try {
                val afd = context.assets.openFd("nebbia/strokes.bin")
                try {
                    val start = afd.startOffset
                    val length = afd.declaredLength
                    if (length in 1..Int.MAX_VALUE.toLong()) {
                        FileInputStream(afd.fileDescriptor).use { fis ->
                            val mapped: MappedByteBuffer =
                                fis.channel.map(FileChannel.MapMode.READ_ONLY, start, length)
                            return mapped.order(ByteOrder.LITTLE_ENDIAN)
                        }
                    }
                } finally {
                    runCatching { afd.close() }
                }
            } catch (_: Throwable) {
                // 资源被压缩 / 分片，走下面的整读
            }
            val bytes = context.assets.open("nebbia/strokes.bin").use { it.readBytes() }
            return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        }
    }
}

/**
 * 字体骨架（移植上游 `nebbiaSkeleton.ts`）：把字画到 96×96 画布，Zhang-Suen 细化成单像素骨架，
 * 再追踪成折线、RDP 化简、Chaikin 磨圆；笔顺按从上到下、从左到右估。
 */
object NebbiaSkeleton {

    private const val SK = 96

    fun polys(ch: String, typeface: Typeface): List<List<Pt>>? {
        val bitmap = Bitmap.createBitmap(SK, SK, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = SK * 0.78f
            this.typeface = typeface
        }
        canvas.drawText(ch, SK / 2f, SK * 0.8f, paint)
        val pixels = IntArray(SK * SK)
        bitmap.getPixels(pixels, 0, SK, 0, 0, SK, SK)
        bitmap.recycle()
        val img = ByteArray(SK * SK)
        for (i in img.indices) img[i] = if ((pixels[i] shr 16 and 0xFF) > 110) 1 else 0
        thin(img)
        val traced = trace(img)
        val result = traced.map { p ->
            chaikin(rdp(p, 1.2), 2).map { Pt(it.x / SK, it.y / SK) }
        }.toMutableList()
        for (i in result.indices) {
            val p = result[i]
            if (p.isEmpty()) continue
            val a = p.first()
            val b = p.last()
            if (a.y + a.x * 0.6 > b.y + b.x * 0.6) {
                result[i] = p.asReversed()
            }
        }
        result.sortWith(compareBy { minOfY(it) * 0.6 + minOfX(it) })
        return result.ifEmpty { null }
    }

    private fun minOfX(p: List<Pt>): Double = p.minOf { it.x }
    private fun minOfY(p: List<Pt>): Double = p.minOf { it.y }

    private fun thin(img: ByteArray) {
        fun at(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= SK || y >= SK) 0 else img[y * SK + x].toInt()
        var changed = true
        while (changed) {
            changed = false
            for (pass in 0..1) {
                val del = ArrayList<Int>()
                for (y in 0 until SK) for (x in 0 until SK) {
                    if (img[y * SK + x].toInt() == 0) continue
                    val n = intArrayOf(
                        at(x, y - 1), at(x + 1, y - 1), at(x + 1, y), at(x + 1, y + 1),
                        at(x, y + 1), at(x - 1, y + 1), at(x - 1, y), at(x - 1, y - 1),
                    )
                    val b = n.sum()
                    if (b < 2 || b > 6) continue
                    var a = 0
                    for (i in 0 until 8) if (n[i] == 0 && n[(i + 1) % 8] == 1) a += 1
                    if (a != 1) continue
                    if (pass == 0) {
                        if (n[0] * n[2] * n[4] != 0 || n[2] * n[4] * n[6] != 0) continue
                    } else {
                        if (n[0] * n[2] * n[6] != 0 || n[0] * n[4] * n[6] != 0) continue
                    }
                    del += y * SK + x
                }
                for (i in del) img[i] = 0
                if (del.isNotEmpty()) changed = true
            }
        }
    }

    private fun trace(img: ByteArray): List<List<Pt>> {
        val nx = intArrayOf(1, 0, -1, 0, 1, -1, -1, 1)
        val ny = intArrayOf(0, 1, 0, -1, 1, 1, -1, -1)
        fun on(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && x < SK && y < SK && img[y * SK + x].toInt() == 1
        fun deg(x: Int, y: Int): Int = (0 until 8).count { on(x + nx[it], y + ny[it]) }
        val seen = ByteArray(SK * SK)
        val polys = ArrayList<List<Pt>>()

        fun isolated(p: List<Pt>): Boolean = p.all { q ->
            (0 until 8).all { k ->
                val x = q.x.toInt() + nx[k]
                val y = q.y.toInt() + ny[k]
                !on(x, y) || p.any { it.x.toInt() == x && it.y.toInt() == y }
            }
        }

        fun walk(sx: Int, sy: Int) {
            var x = sx
            var y = sy
            val p = ArrayList<Pt>()
            p += Pt(x.toDouble(), y.toDouble())
            seen[y * SK + x] = 1
            var dirX = 0
            var dirY = 0
            var hasDir = false
            while (true) {
                var bestScore = -9.0
                var bx = 0
                var by = 0
                var bdx = 0
                var bdy = 0
                var found = false
                for (k in 0 until 8) {
                    val ax = x + nx[k]
                    val ay = y + ny[k]
                    if (!on(ax, ay) || seen[ay * SK + ax].toInt() == 1) continue
                    val score = if (hasDir) {
                        (nx[k] * dirX + ny[k] * dirY) / hypot(nx[k].toDouble(), ny[k].toDouble())
                    } else {
                        0.0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bx = ax
                        by = ay
                        bdx = nx[k]
                        bdy = ny[k]
                        found = true
                    }
                }
                if (!found) break
                x = bx
                y = by
                dirX = bdx
                dirY = bdy
                hasDir = true
                seen[y * SK + x] = 1
                p += Pt(x.toDouble(), y.toDouble())
            }
            if (p.size >= 4) {
                polys += p
            } else if (isolated(p)) {
                polys += if (p.size > 1) p else listOf(p[0], Pt(p[0].x + 1, p[0].y + 1))
            }
        }

        for (y in 0 until SK) for (x in 0 until SK) {
            if (img[y * SK + x].toInt() == 1 && deg(x, y) == 1 && seen[y * SK + x].toInt() == 0) walk(x, y)
        }
        for (y in 0 until SK) for (x in 0 until SK) {
            if (img[y * SK + x].toInt() == 1 && seen[y * SK + x].toInt() == 0) walk(x, y)
        }
        return polys
    }

    private fun rdp(pts: List<Pt>, eps: Double): List<Pt> {
        if (pts.size < 3) return pts
        val a = pts.first()
        val b = pts.last()
        val l = hypot(b.x - a.x, b.y - a.y).let { if (it == 0.0) 1.0 else it }
        var idx = 0
        var dmax = 0.0
        for (i in 1 until pts.size - 1) {
            val d = abs((b.x - a.x) * (a.y - pts[i].y) - (a.x - pts[i].x) * (b.y - a.y)) / l
            if (d > dmax) { dmax = d; idx = i }
        }
        return if (dmax > eps) rdp(pts.subList(0, idx + 1), eps).dropLast(1) + rdp(pts.subList(idx, pts.size), eps)
        else listOf(a, b)
    }

    private fun chaikin(input: List<Pt>, iterations: Int): List<Pt> {
        var pts = input
        for (k in 0 until iterations) {
            if (pts.size <= 2) break
            val o = ArrayList<Pt>()
            o += pts.first()
            for (i in 0 until pts.size - 1) {
                val p = pts[i]
                val q = pts[i + 1]
                o += Pt(p.x * 0.75 + q.x * 0.25, p.y * 0.75 + q.y * 0.25)
                o += Pt(p.x * 0.25 + q.x * 0.75, p.y * 0.25 + q.y * 0.75)
            }
            o += pts.last()
            pts = o
        }
        return pts
    }
}
