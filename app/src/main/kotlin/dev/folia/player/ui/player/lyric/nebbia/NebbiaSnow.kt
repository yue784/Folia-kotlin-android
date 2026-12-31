package dev.folia.player.ui.player.lyric.nebbia

import android.graphics.Bitmap
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 雪窗运行时（1:1 移植上游 `nebbiaSnow.ts`）：
 * 窗外两层落雪、贴窗雪的飘近/粘住/融化、雪水珠物理、窗底积雪晶、与歌词笔画的水联动、冰芯。
 */
class NebbiaSnow {
    /** 一片雪：和上游 `Flake` 同字段；冰芯的打包见 [NebbiaSnowDraw]。 */
    class Flake(
        var x: Double, var y: Double, var r: Double, var rot: Double, val spin: Double,
        val kind: NebbiaSnowFlakes.Kind,
        var age: Double, val app: Double, val hold: Double, val dur: Double,
        var melt: Double,
        val ox: Double, val oy: Double, val curl: Double,
        val ff: Double, val fa: Double, val fp: Double,
        var water: Double, var drops: Array<NebbiaSnowWater.WaterDrop?>?, var quick: Boolean,
    ) {
        /** 窗底雪晶被颠簸甩落时的速度（vx、vy、spin），null 表示仍贴在窗沿。 */
        var shake: Array<Double>? = null
    }

    private val kinds = ArrayList<NebbiaSnowFlakes.Kind>()
    private val beads = ArrayList<NebbiaSnowFlakes.Kind>()
    private val byType: Map<String, List<NebbiaSnowFlakes.Kind>>

    private var inst = FloatArray(0)
    private val water = NebbiaSnowWater()
    private val fall = NebbiaSnowFall(KIND_TYPES.size)
    private val flakes = ArrayList<Flake>()
    /** 画面底边积着的雪晶。 */
    private val crystals = ArrayList<Flake>()
    private var crystalCount = 0
    private var crystalOn = false
    private var spawnAcc = 0.0
    private var w = 0.0
    private var h = 0.0
    private var k = 1.0
    private var clock = 0.0
    private var wetAt = Double.NEGATIVE_INFINITY
    private val sweepBox = doubleArrayOf(0.0, 0.0, 0.0, 0.0)

    init {
        // 图集行号：前 12 行是雪花，后 3 行是水珠冰芯。
        for (i in KIND_TYPES.indices) {
            val sh = NebbiaSnowFlakes.shape(KIND_TYPES[i])
            kinds.add(NebbiaSnowFlakes.Kind(KIND_TYPES[i], i, sh, sh.lumps))
        }
        for (i in 0 until BEAD_COUNT) {
            val sh = NebbiaSnowFlakes.shape("bead")
            beads.add(NebbiaSnowFlakes.Kind("bead", KIND_TYPES.size + i, sh, sh.lumps))
        }
        byType = TYPE_ODDS.associate { (type) -> type to kinds.filter { it.type == type } }
    }

    /** 尺寸真变了才清空玻璃上的雪和水（只换像素比、渲染倍数时不清）。 */
    fun resize(width: Double, height: Double) {
        if (width == w && height == h) return
        w = width
        h = height
        k = height / 1000.0
        water.resize(width, height)
        fall.resize(width, height)
        flakes.clear()
        crystals.clear()
        crystalCount = 0
        crystalOn = false
    }

    /** 全部贴图拼成的图集（每种一行、16 列融化阶段）与行数；只在建 GL 运行时调一次。 */
    fun atlas(): Pair<Bitmap, Int> {
        val all = kinds + beads
        return NebbiaSnowFlakes.buildAtlas(all) to all.size
    }

    /**
     * 走 `dt` 秒：落新雪、化雪、长水；`sweeps` 是这一帧扫过的几段（抹雪、吸水），
     * `wet` 是写好的笔画（只吸水），暂停时也照样算。
     */
    fun step(
        dt: Double,
        params: NebbiaSceneParams,
        sweeps: List<Float>,
        wet: List<Float>,
        wind: Double,
        outside: Boolean = true,
        glass: Boolean = true,
        strength: Double = 1.0,
        bottom: Boolean = false,
        jolt: Double = 0.0,
    ) {
        val amount = params.snow * strength
        // 落出窗底的雪有一部分积到窗沿：位置就是那片雪落下去的地方，越大颗越显眼
        fall.step(dt, if (outside) amount else 0.0, wind, if (bottom) { x, r ->
            if (amount <= 0 || crystals.size >= MAX_CRYSTALS) return@step
            if (Math.random() < 0.3 * min(1.0, amount)) {
                val cx = min(w, max(0.0, x))
                crystals.add(newCrystal(crystals.size, cx, max(2.5 * k, min(6 * k, r * 2))))
            }
        } else null)
        spawnAcc += dt * (if (glass) amount else 0.0) * 25 * w * h / (1280.0 * 720.0)
        // 窗底积雪：背底先撒一层，之后靠落出窗底的雪一点点添上来；按「积雪融化强度」化，颠簸时抖掉一部分
        if (bottom) {
            if (!crystalOn) {
                val seed = min(MAX_CRYSTALS, (10 * min(1.5, amount)).toInt())
                for (i in 0 until seed) {
                    if (crystals.size >= MAX_CRYSTALS) break
                    crystals.add(newCrystal(crystals.size))
                }
                crystalOn = true
            }
            for (i in crystals.indices.reversed()) {
                val c = crystals[i]
                val shake = c.shake
                if (shake != null) {
                    c.x += shake[0] * dt
                    c.y += shake[1] * dt
                    c.rot += shake[2] * dt
                } else if (dt > 0 && jolt > 0 && Math.random() < min(1.0, jolt * 0.06)) {
                    // 车身一震：这颗雪晶脱离窗沿，带一点横甩往下掉
                    c.shake = arrayOf(rand(-40.0, 40.0) * k, rand(140.0, 320.0) * k, rand(-4.0, 4.0))
                } else {
                    c.age += dt
                    if (c.age > c.hold) c.melt = min(1.0, c.melt + dt * params.snowGroundMelt / c.dur)
                }
                if (c.melt >= 1 || c.y > h + 80 * k) {
                    crystals[i] = crystals[crystals.size - 1]
                    crystals.removeAt(crystals.size - 1)
                }
            }
        } else if (crystalOn) {
            crystals.clear()
            crystalOn = false
        }
        crystalCount = crystals.size
        while (spawnAcc >= 1) {
            spawnAcc -= 1
            flakes.add(newFlake(params, wind))
        }
        boxOf(sweeps)
        for (i in flakes.indices.reversed()) {
            val f = flakes[i]
            val landing = f.age < f.app
            f.age += dt
            if (f.age < f.app) {
                f.rot += f.spin * (1 - f.age / f.app) * dt
                continue
            }
            if (landing && landsInWater(f, sweeps, wet)) f.quick = true
            if (f.quick) f.melt = min(1.0, f.melt + dt / QUICK_MELT)
            if (if (f.quick) f.melt >= 1 else wiped(f, sweeps) || (f.age >= f.app + f.hold && melt(f, dt * params.snowMelt))) {
                flakes[i] = flakes[flakes.size - 1]
                flakes.removeAt(flakes.size - 1)
            }
        }
        water.step(dt)
        clock += dt
        if (sweeps.isNotEmpty()) water.absorb(sweeps, 0.0)
        if (wet.isNotEmpty() && clock - wetAt >= 0.05) {
            wetAt = clock
            water.absorb(wet, 3 * k)
        }
    }

    /** 窗底一颗雪晶：贴着画面下沿，不飘、不被风带；先稳住 hold 秒，再按 dur 秒慢慢化。 */
    private fun newCrystal(i: Int, x: Double = Math.random() * w, r: Double = (2.5 + 3.5 * Math.random()) * k): Flake {
        return Flake(
            x = x,
            y = h - (1 + 20 * Math.random() * Math.random()) * k,
            r = r,
            rot = Math.random() * TAU,
            spin = 0.0,
            kind = kinds[i % kinds.size],
            // app=1、age 从 1 起：packFlake 走「贴稳」那支，一路按 melt 缩小、下沉、退到化没的阶段
            age = 1.0, app = 1.0, hold = 0.3 + 2 * Math.random(), dur = 6 + 6 * Math.random(), melt = 0.0,
            ox = 0.0, oy = 0.0, curl = 0.0, ff = 1.0, fa = 0.0, fp = 0.0,
            water = 0.0, drops = null, quick = false,
        )
    }

    /** 一片雪：大的三成、半径 4.5–6，小的 2.5–4.5（画面高 1000 时）。 */
    private fun newFlake(params: NebbiaSceneParams, wind: Double): Flake {
        val u = Math.random()
        val type = TYPE_ODDS.first { u < it.second }.first
        val pool = byType.getValue(type)
        val r = (if (Math.random() < 0.3) rand(4.5, 6.0) else rand(2.5, 4.5)) * k * params.snowSize
        val app = rand(2.0, 3.2) / (0.75 + 0.25 * wind)
        val fall = rand(45.0, 75.0) * k * app
        val calm = 1 / (0.6 + 0.4 * wind)
        return Flake(
            x = Math.random() * w, y = Math.random() * h, r = r, rot = Math.random() * TAU,
            spin = rand(-1.33, 1.33) * (0.7 + 0.3 * wind),
            kind = pool[Math.floor(Math.random() * pool.size).toInt()],
            app = app, ox = rand(-15.0, 15.0) * k - slantOf(wind) * fall, oy = -fall,
            curl = rand(-0.2, 0.2) * calm, ff = rand(1.5, 3.5),
            fa = rand(1.0, 4.0) * k * calm, fp = Math.random() * TAU,
            age = 0.0, hold = 0.3 + Math.pow(Math.random(), 2.5) * 7,
            dur = rand(2.5, 4.5) + r / k * 0.18, melt = 0.0,
            water = 0.0, drops = null, quick = false,
        )
    }

    /** 化 rate × dt / dur：水从疙瘩渗出来、按比例分给还在的那几颗水珠；化完放开水珠，返回 true。 */
    private fun melt(f: Flake, amount: Double): Boolean {
        f.melt = min(1.0, f.melt + amount / f.dur)
        val total = waterOf(f.r, k) * f.melt
        val delta = total - f.water
        f.water = total
        if (f.drops == null && f.melt > 0.12) {
            f.drops = f.kind.lumps.map { l ->
                val p = lumpAt(f, l)
                val d = water.spawn(p[0], p[1], sqrt(max(1.0, total * l.w)), 1.0, 0.0)
                d.pin = Pair(p[0], p[1])
                d
            }.toTypedArray()
        } else {
            val drops = f.drops
            if (drops != null) {
                val lumps = f.kind.lumps
                var sw = 0.0
                for (j in drops.indices) {
                    val d = drops[j]
                    if (d != null && !d.dead) sw += lumps[j].w
                }
                for (j in drops.indices) {
                    val d = drops[j]
                    if (d != null) {
                        d.mass += delta * lumps[j].w / (sw.takeIf { it != 0.0 } ?: 1.0)
                        water.grew(d)
                    }
                }
            }
        }
        if (f.melt < 1) return false
        for (d in f.drops ?: emptyArray()) d?.pin = null
        return true
    }

    /** 疙瘩的位置转过雪花的角度，再往下挪一点（水往下坠）。 */
    private fun lumpAt(f: Flake, l: NebbiaSnowFlakes.Lump): DoubleArray {
        val s = f.r * 2 / (NebbiaSnowFlakes.SPRITE * NebbiaSnowFlakes.FILL) * NebbiaSnowFlakes.R
        val c = cos(f.rot)
        val sn = sin(f.rot)
        return doubleArrayOf(
            f.x + (l.x * c - l.y * sn) * s,
            f.y + (l.x * sn + l.y * c) * s + f.r * 0.25,
        )
    }

    /** 刚落下就沾到水：歌词的水（扫过的、写好的笔画）或一颗水珠；沾到水珠的话雪的水并进那颗。 */
    private fun landsInWater(f: Flake, sweeps: List<Float>, wet: List<Float>): Boolean {
        if (touches(f, sweeps) || touches(f, wet)) return true
        val d = water.near(f.x, f.y, f.r * 0.6)
        if (d != null) {
            d.mass += waterOf(f.r, k)
            water.wake(d)
        }
        return d != null
    }

    private fun touches(f: Flake, segs: List<Float>): Boolean {
        var p = 0
        while (p + 4 < segs.size) {
            if (segDist(f.x, f.y, segs, p) < segs[p + 4] / 2 + f.r * 0.6) return true
            p += PEN_FLOATS
        }
        return false
    }

    /** 这一帧扫过的几段合起来的外框（含线宽的一半）：框外的雪不用一段段算距离。 */
    private fun boxOf(segs: List<Float>) {
        val b = sweepBox
        b[0] = Double.POSITIVE_INFINITY
        b[1] = Double.POSITIVE_INFINITY
        b[2] = Double.NEGATIVE_INFINITY
        b[3] = Double.NEGATIVE_INFINITY
        var p = 0
        while (p + 4 < segs.size) {
            val hw = segs[p + 4] / 2.0
            b[0] = minOf(b[0], segs[p].toDouble() - hw, segs[p + 2].toDouble() - hw)
            b[1] = minOf(b[1], segs[p + 1].toDouble() - hw, segs[p + 3].toDouble() - hw)
            b[2] = maxOf(b[2], segs[p].toDouble() + hw, segs[p + 2].toDouble() + hw)
            b[3] = maxOf(b[3], segs[p + 1].toDouble() + hw, segs[p + 3].toDouble() + hw)
            p += PEN_FLOATS
        }
    }

    /** 扫到这片雪：雪当帧化开，水（包括底下已经化出的水珠）当作并进了歌词的水，不在玻璃上留下。 */
    private fun wiped(f: Flake, sweeps: List<Float>): Boolean {
        val b = sweepBox
        val m = f.r * 0.6
        if (f.x + m < b[0] || f.x - m > b[2] || f.y + m < b[1] || f.y - m > b[3]) return false
        var p = 0
        while (p + 4 < sweeps.size) {
            if (segDist(f.x, f.y, sweeps, p) > sweeps[p + 4] / 2 + f.r * 0.6) {
                p += PEN_FLOATS
                continue
            }
            for (d in f.drops ?: emptyArray()) if (d != null) water.kill(d)
            return true
        }
        return false
    }

    /** 水珠走过的地方擦开雾（画进擦痕遮罩），停下后保持 hold 秒、用 refog 秒回雾。 */
    fun drawFog(ctx: NebbiaSegments, params: NebbiaSceneParams) {
        water.drawFog(ctx, params.hold, params.refog)
    }

    /** 水珠实例，画进水珠纹理（和雨窗的凝结水珠同一个位置）。 */
    fun instances(out: ArrayList<Float>): ArrayList<Float> = water.instances(out)

    /** 上一次 instances() 改没改水珠（没改时水珠纹理不用重画）。 */
    val changed: Boolean get() = water.changed

    /**
     * 这一帧的雪花实例：窗外落雪在前、贴玻璃的雪、底边雪晶、结冰水珠的冰芯、写字留下的冰芯。
     */
    fun flakeInstances(inkIce: List<Float> = emptyList()): Pair<FloatArray, Int> {
        val n = fall.count
        inst = NebbiaSnowDraw.packFlakes(flakes, inst, n)
        fall.pack(inst, clock)
        var count = n + flakes.size
        val c = NebbiaSnowDraw.packCrystals(crystals, crystalCount, inst, count)
        inst = c.first
        count += c.second
        val ice = NebbiaSnowDraw.packIce(water.drops, { water.sizeX(it) / 4 }, beads, inst, count)
        inst = ice.first
        count += ice.second
        val cores = NebbiaSnowDraw.packInkIce(inkIce, beads, inst, count)
        inst = cores.first
        return inst to count + cores.second
    }

    private companion object {
        const val PEN_FLOATS = 5
        const val QUICK_MELT = 0.25
        const val TAU = 2.0 * Math.PI
        const val MAX_CRYSTALS = 48
        const val BEAD_COUNT = 3
        val KIND_TYPES = listOf(
            "clump", "clump", "clump", "clump", "clump", "clump", "clump",
            "star", "star", "star", "star", "star",
        )
        val TYPE_ODDS = listOf("clump" to 0.6, "star" to 1.0)
        fun rand(a: Double, b: Double): Double = a + Math.random() * (b - a)
        /** 水珠看得见的半径和雪花半径是对数关系，雪花调大时水只慢慢多。 */
        fun waterOf(r: Double, k: Double): Double = Math.pow(4 * 4.5 * Math.log(1 + r / k / 2.5) * k, 2.0)
        fun segDist(x: Double, y: Double, segs: List<Float>, p: Int): Double {
            val ax = segs[p].toDouble()
            val ay = segs[p + 1].toDouble()
            val dx = segs[p + 2] - ax
            val dy = segs[p + 3] - ay
            val l2 = dx * dx + dy * dy
            val u = if (l2 > 0) max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / l2)) else 0.0
            return hypot(x - ax - dx * u, y - ay - dy * u)
        }
    }
}
