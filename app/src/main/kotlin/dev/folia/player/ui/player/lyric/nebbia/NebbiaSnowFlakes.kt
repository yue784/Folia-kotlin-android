package dev.folia.player.ui.player.lyric.nebbia

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.BlurMaskFilter

/** 雪花图集与形状（上游 `nebbiaSnowFlakes.ts` 的 Android Canvas 等价实现）。 */
object NebbiaSnowFlakes {
    const val SPRITE = 64
    const val R = SPRITE * 0.42
    const val STAGES = 16
    const val FILL = 0.84
    const val TAU = 2.0 * Math.PI

    class Lump(val x: Double, val y: Double, var w: Double)
    class Kind(val type: String, val row: Int, val shape: Shape, val lumps: List<Lump>)

    class Disc(val x: Double, val y: Double, val r: Double, val a: Double)
    class Branch(val at: Double, val len: Double, val ang: Double, val side: Int)
    class Arm(val ang: Double, val len: Double, val w: Double, val branches: List<Branch>)
    class Speck(val x: Double, val y: Double, val r: Double)
    class Shape(val arms: List<Arm>, val discs: List<Disc>, val specks: List<Speck>, val lumps: List<Lump>)

    private fun rand(a: Double, b: Double): Double = a + Math.random() * (b - a)
    private fun smooth(a: Double, b: Double, v: Double): Double {
        val t = (v - a) / (b - a).coerceAtLeast(1e-6)
        val c = t.coerceIn(0.0, 1.0)
        return c * c * (3 - 2 * c)
    }

    internal fun shape(type: String): Shape {
        val arms = ArrayList<Arm>()
        val discs = ArrayList<Disc>()
        val specks = ArrayList<Speck>()
        val armWidth = rand(0.13, 0.18)
        fun branchesFor(len: Double): List<Branch> {
            val out = ArrayList<Branch>()
            var at = rand(0.2, 0.4)
            while (at < len - 0.08) {
                if (Math.random() >= 0.3) {
                    out.add(Branch(at, rand(0.1, 0.3) * (1 - at), rand(0.85, 1.2),
                        if (Math.random() < 0.25) (if (Math.random() < 0.5) 1 else -1) else 0))
                }
                at += rand(0.14, 0.28)
            }
            return out
        }
        if (type == "bead") {
            discs.add(Disc(rand(-0.05, 0.05), rand(-0.05, 0.05), rand(0.45, 0.55), 0.95))
            val n = 4 + Math.floor(Math.random() * 3).toInt()
            for (i in 0 until n) {
                val a = Math.random() * TAU
                val dd = rand(0.15, 0.32)
                discs.add(Disc(Math.cos(a) * dd, Math.sin(a) * dd, rand(0.18, 0.3), rand(0.55, 0.8)))
            }
            val m = 5 + Math.floor(Math.random() * 3).toInt()
            for (i in 0 until m) arms.add(Arm(Math.random() * TAU, rand(0.45, 0.75), rand(0.04, 0.07), emptyList()))
        } else if (type == "clump") {
            var px = 0.0
            var py = 0.0
            var pa = Math.random() * TAU
            val n = 7 + Math.floor(Math.random() * 10).toInt()
            for (i in 0 until n) {
                discs.add(Disc(px, py, rand(0.1, 0.22), rand(0.6, 0.95)))
                pa += rand(-1.6, 1.6)
                val step = rand(0.07, 0.15)
                px = (px + Math.cos(pa) * step).coerceIn(-0.42, 0.42)
                py = (py + Math.sin(pa) * step).coerceIn(-0.42, 0.42)
            }
        } else {
            discs.add(Disc(0.0, 0.0, rand(0.1, 0.22), 0.9))
            val base = rand(0.7, 1.0)
            val chipped = HashSet<Int>()
            if (Math.random() < 0.5) chipped.add(Math.floor(Math.random() * 6).toInt())
            if (chipped.isNotEmpty() && Math.random() < 0.3) chipped.add(Math.floor(Math.random() * 6).toInt())
            for (i in 0 until 6) {
                if (chipped.contains(i) && Math.random() < 0.4) continue
                val len = base * rand(0.86, 1.0) * (if (chipped.contains(i)) rand(0.3, 0.6) else 1.0)
                arms.add(Arm(i * TAU / 6 + rand(-0.05, 0.05), len, armWidth * rand(0.9, 1.1), branchesFor(len)))
            }
            if (Math.random() < 0.5) discs.add(Disc(rand(-0.2, 0.2), rand(-0.2, 0.2), rand(0.12, 0.25), 0.6))
        }
        val nSpecks = 6 + Math.floor(Math.random() * 14).toInt()
        for (i in 0 until nSpecks) {
            if (arms.isNotEmpty() && Math.random() < 0.6) {
                val arm = arms[Math.floor(Math.random() * arms.size).toInt()]
                val at = Math.random() * arm.len
                specks.add(Speck(Math.cos(arm.ang) * at + rand(-0.04, 0.04), Math.sin(arm.ang) * at + rand(-0.04, 0.04), rand(0.025, 0.06)))
            } else {
                val d = discs[Math.floor(Math.random() * discs.size).toInt()]
                val a = Math.random() * TAU
                val dd = Math.random() * d.r
                specks.add(Speck(d.x + Math.cos(a) * dd, d.y + Math.sin(a) * dd, rand(0.03, 0.07)))
            }
        }
        val lumps = discs.sortedByDescending { it.r }.take(3).map { Lump(it.x, it.y, it.r * it.r) }
        val sw = lumps.sumOf { it.w }
        for (l in lumps) l.w /= sw
        return Shape(arms, discs, specks, lumps)
    }

    /** 把形状画成密度图（alpha 就是厚度），按 blur 像素模糊。 */
    private fun density(sh: Shape, blur: Float): ByteArray {
        val bmp = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(SPRITE / 2f, SPRITE / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (blur > 0f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        for (d in sh.discs) {
            val cx = (d.x * R).toFloat()
            val cy = (d.y * R).toFloat()
            val rr = (d.r * R).toFloat().coerceAtLeast(0.5f)
            paint.shader = RadialGradient(cx, cy, rr, Color.argb((255 * d.a).toInt(), 255, 255, 255),
                Color.argb((255 * d.a * 0.6).toInt(), 255, 255, 255), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rr, paint)
        }
        paint.shader = null
        for (a in sh.arms) {
            c.save()
            c.rotate((a.ang * 180 / Math.PI).toFloat())
            paint.color = Color.argb(140, 255, 255, 255)
            paint.strokeWidth = (a.w * R).toFloat()
            c.drawLine(0f, 0f, (a.len * R).toFloat(), 0f, paint)
            paint.color = Color.argb(107, 215, 215, 215)
            paint.strokeWidth = (a.w * R * 0.75).toFloat()
            for (b in a.branches) for (s in intArrayOf(-1, 1)) {
                if (b.side != 0 && b.side != s) continue
                c.drawLine(
                    (b.at * R).toFloat(), 0f,
                    ((b.at + Math.cos(b.ang) * b.len) * R).toFloat(),
                    (s * Math.sin(b.ang) * b.len * R).toFloat(), paint,
                )
            }
            c.restore()
        }
        paint.color = Color.argb(242, 255, 255, 255)
        for (s in sh.specks) c.drawCircle((s.x * R).toFloat(), (s.y * R).toFloat(), (s.r * R).toFloat().coerceAtLeast(0.5f), paint)
        val pixels = IntArray(SPRITE * SPRITE)
        bmp.getPixels(pixels, 0, SPRITE, 0, 0, SPRITE, SPRITE)
        val out = ByteArray(pixels.size)
        for (i in pixels.indices) out[i] = ((pixels[i] ushr 24) and 0xff).toByte()
        return out
    }

    /** 生成全部种类 × 16 阶段的图集（第 row 行是第 row 种，第 col 列是融化阶段）。 */
    fun buildAtlas(kinds: List<Kind>): Bitmap {
        val atlas = Bitmap.createBitmap(SPRITE * STAGES, SPRITE * kinds.size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        val snow = intArrayOf(228, 236, 250)
        val wetCol = intArrayOf(196, 212, 236)
        val dark = intArrayOf(16, 20, 30)
        for (kind in kinds) {
            val sh = kind.shape
            val D = density(sh, 0.35f)
            val S = density(sh, 2f)
            val cell = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ARGB_8888)
            val px = IntArray(SPRITE * SPRITE)
            for (s in 0 until STAGES) {
                val m = s / (STAGES - 1.0)
                val t = m * 0.85
                for (i in px.indices) {
                    val d = (D[i].toInt() and 0xff) / 255.0
                    val ds = (S[i].toInt() and 0xff) / 255.0
                    val keep = smooth(t, t + 0.3, d)
                    val ice = keep * (0.88 - 0.45 * m)
                    val wet = if (m > 0) smooth(t - 0.2, t, d) * smooth(0.04, 0.12, d) * (1 - keep) * 0.32 * minOf(1.0, m * 2) else 0.0
                    val halo = minOf(1.0, ds * 2) * (1 - keep) * 0.2 * (1 - m)
                    val a2 = ice + wet
                    if (a2 + halo < 0.004) {
                        px[i] = 0
                        continue
                    }
                    val spec = smooth(0.8, 1.0, d) * (1 - m)
                    val a = a2 + halo * (1 - a2)
                    val rgb = IntArray(3)
                    for (ch in 0 until 3) {
                        val sc = snow[ch] + (255 - snow[ch]) * spec
                        val c2 = if (a2 > 0) (sc * ice + wetCol[ch] * wet) / a2 else 0.0
                        rgb[ch] = ((c2 * a2 + dark[ch] * halo * (1 - a2)) / a).toInt().coerceIn(0, 255)
                    }
                    px[i] = Color.argb((a * 255).toInt().coerceIn(0, 255), rgb[0], rgb[1], rgb[2])
                }
                cell.setPixels(px, 0, SPRITE, 0, 0, SPRITE, SPRITE)
                canvas.drawBitmap(cell, (s * SPRITE).toFloat(), (kind.row * SPRITE).toFloat(), null)
            }
            cell.recycle()
        }
        return atlas
    }

    fun kinds(): List<Kind> {
        val types = listOf(
            "clump", "clump", "clump", "clump", "clump", "clump", "clump",
            "star", "star", "star", "star", "star",
        )
        val out = types.mapIndexed { i, t -> val sh = shape(t); Kind(t, i, sh, sh.lumps) }.toMutableList()
        for (i in 0 until 3) {
            val sh = shape("bead")
            out.add(Kind("bead", types.size + i, sh, sh.lumps))
        }
        return out
    }
}
