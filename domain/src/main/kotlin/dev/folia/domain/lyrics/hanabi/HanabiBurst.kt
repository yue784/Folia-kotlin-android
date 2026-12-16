package dev.folia.domain.lyrics.hanabi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 上游 `mg/burstPlan.ts` + `mg/mgMath.ts` 的移植：烟花的解析模型。
 *
 * 一朵花展开成一组「星」，每颗星在任意时刻的位置 / 亮度 / 颜色都由闭式解算出：
 * p(τ) = p0 + v0·(1−e^{−kτ})/k + vt·(τ − (1−e^{−kτ})/k)，外加蜂的螺旋项。
 * 尾迹沿轨迹往回取几个时间点连成段。seek 到哪一刻结果都一样；按精灵池上限按比例抽稀。
 */
object HanabiBurst {

    const val TAU = PI * 2
    const val WHITE = 0xffffff
    const val GOLD = 0xffc760
    const val EMBER = 0xff9a3c
    private const val GOLDEN = 0.6180339887498949
    private const val GOLDEN_ANGLE = 2.399963229728653

    // 精灵种类（与渲染层的纹理数组下标一致）。
    // 渲染层纹理数组下标：dot=0, glow=1, star4=2, streak=3；flash 在上游映射到 glow 纹理。
    const val TEX_DOT = 0
    const val TEX_GLOW = 1
    const val TEX_STAR4 = 2
    const val TEX_STREAK = 3
    const val TEX_FLASH = 1

    fun clamp01(v: Double) = if (v <= 0) 0.0 else if (v >= 1) 1.0 else v
    fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    fun fract(v: Double) = v - floor(v)

    /** 确定性噪声：同一 (n, salt) 永远同一个 [0,1) 值。 */
    fun noise(n: Double, salt: Double = 0.0): Double = fract(sin(n * 127.1 + salt * 311.7) * 43758.5453123)

    /** 与上游 `hashString(key) >>> 0` 等价的散列值（无符号）。 */
    fun hashStringUnsigned(key: String): Long {
        var hash = 0x811c9dc5.toInt()
        for (ch in key) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash.toLong() and 0xffffffffL
    }

    /** FNV-1a。 */
    fun hashString(key: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in key) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash
    }

    fun mixColor(a: Int, b: Int, t: Double): Int = HanabiColor.mix(a, b, t)

    /** 一颗星（或分裂出来的子星）。时间是绝对秒，坐标是烟花层本地像素。 */
    class Star(
        val x0: Double,
        val y0: Double,
        val vx: Double,
        val vy: Double,
        /** 阻尼（1/s）。 */
        val drag: Double,
        /** 终端下落速度（px/s），重力 = fall × drag。 */
        val fall: Double,
        /** 点燃时刻与寿命。 */
        val start: Double,
        val life: Double,
        /** 直径（px）。 */
        val size: Double,
        val color: Int,
        /** 寿命的 shift 处变成 endColor。 */
        val endColor: Int,
        val shift: Double,
        val trailColor: Int,
        /** 尾迹覆盖的时间长度（秒）与段数。 */
        val trail: Double,
        val segments: Int,
        val fadeTail: Double,
        val strobe: Double,
        val strobeFrom: Double,
        val twinkle: Double,
        val glitter: Double,
        val spiral: Double,
        val spin: Double,
        val phase: Double,
        val depth: Double,
        val tex: Int,
    ) {
        /** 抽稀次序 0..1：rank < 保留比例的星才画。 */
        var rank = 0.0
    }

    /** 开花瞬间（或千輪每一朵、分裂点、スターマイン每一发）的闪光。 */
    class Flash(
        val x: Double,
        val y: Double,
        val at: Double,
        val size: Double,
        val color: Int,
        val life: Double,
    )

    class Plan(
        val at: Double,
        /** 最后一颗星熄灭的时刻。 */
        val end: Double,
        val stars: List<Star>,
        val flashes: List<Flash>,
    )

    /** 发一个精灵：中心 (x,y)、宽高、旋转、不透明度、颜色。返回 false = 池已满。 */
    interface SparkSink {
        fun emit(texture: Int, x: Double, y: Double, width: Double, height: Double, rotation: Double, alpha: Double, tint: Int): Boolean
    }

    private fun sparkColor(palette: HanabiPalette, colors: List<Int>, i: Int): Int {
        val sparks = palette.sparks.ifEmpty { listOf(WHITE) }
        val n = sparks.size
        val index = if (colors.isNotEmpty()) colors[((i % colors.size) + colors.size) % colors.size] else i
        return sparks[((Math.round(index.toDouble()).toInt() % n) + n) % n]
    }

    /** 一个事件 → 一组星与闪光。unit = 画面短边（px）；amount = tuning.sparkAmount。 */
    fun plan(event: BurstEvent, palette: HanabiPalette, unit: Double, amount: Double): Plan {
        val spec = event.spec
        val kind = spec.kind
        val rng = HanabiRandom.rng("${event.seed}:${kind.key}")
        val r = max(4.0, spec.radius * unit * (if (event.scale != 0.0) event.scale else 1.0))
        val d = max(0.2, spec.duration)
        val at = event.at
        val n = max(0, Math.round(spec.count * max(0.0, amount)).toInt())
        val trailK = clamp01(spec.trail)
        val twinkleK = clamp01(spec.twinkle)
        val squash = event.squash
        val rotation = event.rotation
        val cosR = cos(rotation)
        val sinR = sin(rotation)
        val c0 = sparkColor(palette, spec.colors, 0)
        val c1 = sparkColor(palette, spec.colors, 1)
        val c2 = sparkColor(palette, spec.colors, 2)
        fun c(i: Int) = sparkColor(palette, spec.colors, i)
        val stars = ArrayList<Star>(n)
        val flashes = ArrayList<Flash>()
        val minSize = max(1.4, unit * 0.0022)

        fun add(
            vx: Double,
            vy: Double,
            drag: Double,
            lifeIn: Double,
            size: Double,
            color: Int,
            x0: Double = 0.0,
            y0: Double = 0.0,
            start: Double = 0.0,
            fall: Double = 0.0,
            endColor: Int = color,
            shift: Double = 1.0,
            trailColor: Int = mixColor(color, EMBER, 0.3),
            trail: Double = 0.0,
            segments: Int = if (trail > 0) 3 else 0,
            fadeTail: Double = 0.3,
            strobe: Double = 0.0,
            strobeFrom: Double = 0.0,
            twinkle: Double = 0.0,
            glitter: Double = 0.0,
            spiral: Double = 0.0,
            spin: Double = 0.0,
            depth: Double = 1.0,
            tex: Int = 0,
        ) {
            // 所有星都在 duration 之内燃尽：寿命按剩余时间截断。
            val life = min(lifeIn, d - start - 0.02)
            if (life <= 0.05) return
            stars += Star(
                x0 = event.x + x0, y0 = event.y + y0, vx = vx, vy = vy, drag = drag, fall = fall,
                start = at + start, life = life, size = max(minSize, size), color = color,
                endColor = endColor, shift = shift, trailColor = trailColor,
                trail = trail, segments = if (trail > 0) max(1, segments) else 0,
                fadeTail = fadeTail, strobe = strobe, strobeFrom = strobeFrom, twinkle = twinkle,
                glitter = glitter, spiral = spiral, spin = spin, phase = rng() * TAU, depth = depth, tex = tex,
            )
        }

        fun flash(x: Double, y: Double, delay: Double, size: Double, color: Int, life: Double = 0.32) {
            if (delay >= d) return
            flashes += Flash(
                x = event.x + x, y = event.y + y, at = at + delay, size = size,
                color = mixColor(color, WHITE, 0.7), life = min(life, d - delay),
            )
        }

        /** 球面上均匀的方向（斐波那契球 + 随机倾斜 + 抖动）。 */
        val tiltA = rng() * TAU
        val tiltCos = cos(tiltA)
        val tiltSin = sin(tiltA)
        fun sphere(i: Int, count: Int, jitter: Double = 0.25): DoubleArray {
            val z = 1 - (2 * (i + 0.5)) / count
            val rr = sqrt(max(0.0, 1 - z * z))
            val phi = i * GOLDEN_ANGLE + (rng() - 0.5) * jitter
            val x = rr * cos(phi)
            val y0 = rr * sin(phi)
            return doubleArrayOf(x, y0 * tiltCos - z * tiltSin, y0 * tiltSin + z * tiltCos)
        }
        /** 平面方向 → 压扁 + 旋转（輪、型物）。 */
        fun planar(x: Double, y: Double): DoubleArray {
            val sy = y * squash
            return doubleArrayOf(x * cosR - sy * sinR, x * sinR + sy * cosR)
        }
        fun depthOf(z: Double) = 0.62 + 0.38 * (z + 1) / 2
        fun lifeOf(low: Double, high: Double) = d * lerp(low, high, rng())

        when (kind) {
            BurstKind.KIKU -> {
                // 菊：带尾迹的球，外层末段转白、内层一小圈「芯」。
                val core = Math.round(n * 0.2).toInt()
                val main = n - core
                val k = 3.2
                for (i in 0 until main) {
                    val s = sphere(i, main)
                    val speed = r * k * (0.94 + rng() * 0.12)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.3,
                        lifeIn = lifeOf(0.78, 0.98), size = r * 0.02, color = c0,
                        endColor = mixColor(c0, WHITE, 0.65), shift = 0.7,
                        trail = 0.1 + trailK * 0.38, segments = 3, trailColor = mixColor(c0, EMBER, 0.3),
                        twinkle = twinkleK, depth = depthOf(s[2]),
                    )
                }
                for (i in 0 until core) {
                    val s = sphere(i, core)
                    val speed = r * 3.6 * 0.42 * (0.95 + rng() * 0.1)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = 3.6, fall = r * 0.2,
                        lifeIn = lifeOf(0.4, 0.55), size = r * 0.017, color = c1,
                        trail = 0.04 + trailK * 0.08, segments = 1, fadeTail = 0.2, depth = depthOf(s[2]),
                    )
                }
                flash(0.0, 0.0, 0.0, r * 1.1, c0, 0.36)
            }
            BurstKind.BOTAN -> {
                // 牡丹：没有尾迹的饱满大色点，半程变色，干脆地熄灭；芯换第三色。
                val core = Math.round(n * 0.22).toInt()
                val main = n - core
                val k = 3.6
                for (i in 0 until main) {
                    val s = sphere(i, main, 0.12)
                    val speed = r * k * (0.97 + rng() * 0.06)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.24,
                        lifeIn = lifeOf(0.85, 0.97), size = r * 0.034, color = c0, endColor = c1, shift = 0.48,
                        fadeTail = 0.12, twinkle = twinkleK * 0.6, depth = depthOf(s[2]),
                    )
                }
                for (i in 0 until core) {
                    val s = sphere(i, core, 0.12)
                    val speed = r * k * 0.5
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.2,
                        lifeIn = lifeOf(0.6, 0.72), size = r * 0.03, color = c2,
                        endColor = mixColor(c2, WHITE, 0.5), shift = 0.55,
                        fadeTail = 0.12, depth = depthOf(s[2]),
                    )
                }
                flash(0.0, 0.0, 0.0, r * 1.2, c0, 0.3)
            }
            BurstKind.YANAGI -> {
                // 柳：初速小、重力大，长长的金色尾迹一路垂下来，末段碎闪。
                val k = 2.5
                val gold = mixColor(c0, GOLD, 0.6)
                for (i in 0 until n) {
                    val s = sphere(i, n, 0.4)
                    val speed = r * k * 0.72 * (0.9 + rng() * 0.2)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed - r * 0.25, drag = k, fall = r * 0.95,
                        lifeIn = lifeOf(0.88, 0.99), size = r * 0.013, color = gold,
                        endColor = mixColor(gold, EMBER, 0.6), shift = 0.6,
                        trail = 0.35 + trailK * 0.95, segments = 4, trailColor = mixColor(gold, EMBER, 0.35),
                        fadeTail = 0.45, glitter = 0.25 + twinkleK * 0.5, depth = depthOf(s[2]) * 0.9,
                    )
                }
                flash(0.0, 0.0, 0.0, r * 0.8, gold, 0.3)
            }
            BurstKind.KAMURO -> {
                // 冠：金色、又大又密，像一把慢慢垂下的伞，全程金粉碎闪。
                val k = 3.0
                val gold = mixColor(c0, GOLD, 0.78)
                for (i in 0 until n) {
                    val s = sphere(i, n, 0.2)
                    val speed = r * k * 1.05 * (0.95 + rng() * 0.1)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed - r * 0.12, drag = k, fall = r * 0.55,
                        lifeIn = lifeOf(0.9, 0.99), size = r * 0.017, color = gold,
                        endColor = mixColor(gold, EMBER, 0.5), shift = 0.55,
                        trail = 0.45 + trailK * 0.8, segments = 4, trailColor = mixColor(gold, EMBER, 0.25),
                        fadeTail = 0.5, glitter = 0.55 + twinkleK * 0.45, depth = depthOf(s[2]),
                    )
                }
                flash(0.0, 0.0, 0.0, r * 1.3, gold, 0.42)
            }
            BurstKind.SENRIN -> {
                // 千輪：一群小花在大半径里依次开，每朵自己的颜色与闪光。
                val flowers = max(4, min(10, Math.round(n / 14.0).toInt()))
                val per = max(6, Math.round(n.toDouble() / flowers).toInt())
                val k = 4.4
                for (f in 0 until flowers) {
                    val angle = f * GOLDEN_ANGLE + rng() * 0.6
                    val dist = r * 0.78 * sqrt((f + 0.5) / flowers)
                    val ox = cos(angle) * dist
                    val oy = sin(angle) * dist
                    val delay = 0.06 + (f.toDouble() / flowers) * d * 0.42 + rng() * 0.05
                    val rr = r * (0.2 + rng() * 0.08)
                    val color = c(f)
                    for (i in 0 until per) {
                        val s = sphere(i, per, 0.3)
                        val speed = rr * k * (0.92 + rng() * 0.16)
                        add(
                            vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.16,
                            x0 = ox, y0 = oy, start = delay,
                            lifeIn = d * (0.32 + rng() * 0.12), size = r * 0.017, color = color,
                            endColor = mixColor(color, WHITE, 0.6), shift = 0.65,
                            trail = trailK * 0.08, segments = 1, fadeTail = 0.25,
                            twinkle = 0.3 + twinkleK * 0.7, depth = depthOf(s[2]),
                        )
                    }
                    flash(ox, oy, delay, rr * 1.4, color, 0.22)
                }
            }
            BurstKind.RING -> {
                // 輪：一个平面圆环，内侧第二圈，中心几颗芯。
                val k = 3.4
                val outer = Math.round(n * 0.7).toInt()
                val inner = Math.round(n * 0.2).toInt()
                val core = n - outer - inner
                fun ringOf(count: Int, reach: Double, color: Int, size: Double, lifeLow: Double) {
                    for (i in 0 until count) {
                        val p = planar(cos(TAU * i / count), sin(TAU * i / count))
                        val speed = r * k * reach * (0.99 + rng() * 0.02)
                        add(
                            vx = p[0] * speed, vy = p[1] * speed, drag = k, fall = r * 0.18,
                            lifeIn = lifeOf(lifeLow, lifeLow + 0.12), size = size, color = color,
                            endColor = mixColor(color, WHITE, 0.5), shift = 0.75,
                            trail = 0.05 + trailK * 0.2, segments = 2, twinkle = twinkleK,
                        )
                    }
                }
                ringOf(outer, 1.0, c0, r * 0.022, 0.85)
                ringOf(inner, 0.58, c1, r * 0.018, 0.7)
                for (i in 0 until core) {
                    val s = sphere(i, max(1, core))
                    val speed = r * k * 0.18
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.15,
                        lifeIn = lifeOf(0.45, 0.6), size = r * 0.02, color = c2, depth = depthOf(s[2]),
                    )
                }
                flash(0.0, 0.0, 0.0, r * 0.9, c0, 0.3)
            }
            BurstKind.HEART, BurstKind.STAR -> {
                // 型物：方向按轮廓给，所有星阻尼相同，所以形状整体放大。
                val k = 3.4
                val outline = max(12, Math.round(n * 0.88).toInt())
                for (i in 0 until outline) {
                    val u = i.toDouble() / outline
                    var x: Double
                    var y: Double
                    if (kind == BurstKind.HEART) {
                        val t = u * TAU
                        x = (16 * sin(t).pow(3)) / 17
                        y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)) / 17
                    } else {
                        // 五角星：外顶点 1、内顶点 0.4，沿十条边均匀取点。
                        val edge = u * 10
                        val e = floor(edge).toInt()
                        val f = edge - e
                        fun vertex(index: Int): DoubleArray {
                            val radius = if (index % 2 == 0) 1.0 else 0.4
                            val a = -PI / 2 + (index * PI) / 5
                            return doubleArrayOf(cos(a) * radius, sin(a) * radius)
                        }
                        val a = vertex(e)
                        val b = vertex(e + 1)
                        x = lerp(a[0], b[0], f)
                        y = lerp(a[1], b[1], f)
                    }
                    val p = planar(x, y)
                    val speed = r * k * (0.99 + rng() * 0.02)
                    add(
                        vx = p[0] * speed, vy = p[1] * speed, drag = k, fall = r * 0.1,
                        lifeIn = lifeOf(0.8, 0.92), size = r * 0.024, color = c0,
                        endColor = mixColor(c0, WHITE, 0.55), shift = 0.7,
                        trail = 0.04 + trailK * 0.1, segments = 1, fadeTail = 0.25, twinkle = twinkleK,
                    )
                }
                val core = n - outline
                for (i in 0 until core) {
                    val s = sphere(i, max(1, core))
                    val speed = r * k * 0.15
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.1,
                        lifeIn = lifeOf(0.4, 0.55), size = r * 0.018, color = c1, depth = depthOf(s[2]),
                    )
                }
                flash(0.0, 0.0, 0.0, r * 0.8, c0, 0.28)
            }
            BurstKind.PALM -> {
                // 椰：少量粗枝向外冲出再弯垂，每枝后面跟几颗碎金。
                val branches = max(6, min(14, Math.round(n / 9.0).toInt()))
                val crumbs = max(0, min(6, (n - branches) / branches))
                val k = 2.3
                val gold = mixColor(c0, GOLD, 0.45)
                for (b in 0 until branches) {
                    val angle = TAU * b / branches + (rng() - 0.5) * 0.35
                    val up = -sin(angle)
                    val reach = 1 + up * 0.15 + (rng() - 0.5) * 0.1
                    val dx = cos(angle)
                    val dy = sin(angle)
                    val speed = r * k * reach
                    add(
                        vx = dx * speed, vy = dy * speed, drag = k, fall = r * 0.7,
                        lifeIn = lifeOf(0.88, 0.98), size = r * 0.05, color = gold,
                        endColor = mixColor(gold, EMBER, 0.55), shift = 0.55,
                        trail = 0.4 + trailK * 0.55, segments = 5, trailColor = mixColor(gold, EMBER, 0.3),
                        fadeTail = 0.4, glitter = 0.3 + twinkleK * 0.4,
                    )
                    for (j in 0 until crumbs) {
                        val f = 0.9 - j * 0.1
                        add(
                            vx = dx * speed * f + (rng() - 0.5) * r * 0.3,
                            vy = dy * speed * f + (rng() - 0.5) * r * 0.3,
                            drag = k, fall = r * 0.75,
                            lifeIn = lifeOf(0.55, 0.85), size = r * 0.014,
                            color = mixColor(gold, WHITE, 0.3), trail = 0.08, segments = 1,
                            fadeTail = 0.5, glitter = 0.8,
                        )
                    }
                }
                flash(0.0, 0.0, 0.0, r * 1.0, gold, 0.4)
            }
            BurstKind.CROSSETTE -> {
                // 分裂：母星飞出一段后十字分裂成四颗子星，子星换色。
                val parents = max(6, min(16, Math.round(n / 5.0).toInt()))
                val k = 2.8
                val kc = 3.4
                val fall = r * 0.32
                for (p in 0 until parents) {
                    val angle = TAU * p / parents + (rng() - 0.5) * 0.4
                    val speed = r * k * 0.72 * (0.9 + rng() * 0.2)
                    val vx = cos(angle) * speed
                    val vy = sin(angle) * speed
                    val split = d * (0.28 + rng() * 0.08)
                    add(
                        vx = vx, vy = vy, drag = k, fall = fall, lifeIn = split, size = r * 0.024,
                        color = c0, trail = 0.08 + trailK * 0.2, segments = 2, fadeTail = 0.05,
                    )
                    // 分裂点与那一刻的速度（闭式解），子星从这里接着飞。
                    val e = exp(-k * split)
                    val f = (1 - e) / k
                    val sx = vx * f
                    val sy = vy * f + fall * (split - f)
                    val svx = vx * e
                    val svy = (vy - fall) * e + fall
                    val turn = angle + PI / 4 + (rng() - 0.5) * 0.3
                    for (q in 0 until 4) {
                        val a = turn + (q * PI) / 2
                        val cs = r * kc * 0.36
                        add(
                            vx = svx * 0.35 + cos(a) * cs, vy = svy * 0.35 + sin(a) * cs,
                            drag = kc, fall = r * 0.38, x0 = sx, y0 = sy, start = split,
                            lifeIn = d * (0.45 + rng() * 0.12), size = r * 0.018, color = c1,
                            endColor = mixColor(c1, WHITE, 0.5), shift = 0.7,
                            trail = 0.06 + trailK * 0.18, segments = 2, twinkle = twinkleK,
                        )
                    }
                    flash(sx, sy, split, r * 0.2, c1, 0.16)
                }
                flash(0.0, 0.0, 0.0, r * 0.8, c0, 0.3)
            }
            BurstKind.STROBE -> {
                // 点滅：星几乎悬停，开花后不久开始按各自相位一亮一灭。
                val k = 4.0
                val white = mixColor(c0, WHITE, 0.55)
                for (i in 0 until n) {
                    val s = sphere(i, n, 0.6)
                    val speed = r * k * 0.88 * (0.8 + rng() * 0.3)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed, drag = k, fall = r * 0.12,
                        lifeIn = lifeOf(0.85, 0.99), size = r * 0.028, color = white,
                        endColor = c(i), shift = 0.25, strobe = 7 + rng() * 7,
                        strobeFrom = 0.3 + rng() * 0.25, fadeTail = 0.15, depth = depthOf(s[2]),
                        tex = if (rng() < 0.3) 1 else 0,
                    )
                }
                flash(0.0, 0.0, 0.0, r * 0.9, white, 0.3)
            }
            BurstKind.HACHI -> {
                // 蜂：银白色小火花各自绕螺旋乱飞，发出「嗡」的一团。
                val k = 2.5
                val silver = mixColor(c0, WHITE, 0.7)
                for (i in 0 until n) {
                    val angle = rng() * TAU
                    val speed = r * k * (0.3 + rng() * 0.6)
                    add(
                        vx = cos(angle) * speed, vy = sin(angle) * speed, drag = k, fall = r * 0.25,
                        lifeIn = lifeOf(0.5, 0.98), size = r * 0.013, color = silver,
                        endColor = c(i), shift = 0.6,
                        trail = 0.08 + trailK * 0.14, segments = 2, trailColor = mixColor(silver, EMBER, 0.3),
                        spiral = r * (0.05 + rng() * 0.11), spin = (if (rng() < 0.5) -1 else 1) * (9 + rng() * 12),
                        twinkle = 0.4 + twinkleK * 0.6, fadeTail = 0.3,
                    )
                }
                flash(0.0, 0.0, 0.0, r * 0.6, silver, 0.24)
            }
            BurstKind.WILLOW_RING -> {
                // 双层：内层是（可倾斜的）平面牡丹环，外层是垂下的金柳。
                val inner = Math.round(n * 0.35).toInt()
                val outer = n - inner
                val gold = mixColor(c1, GOLD, 0.7)
                for (i in 0 until inner) {
                    val p = planar(cos(TAU * i / inner), sin(TAU * i / inner))
                    val speed = r * 3.6 * 0.46
                    add(
                        vx = p[0] * speed, vy = p[1] * speed, drag = 3.6, fall = r * 0.15,
                        lifeIn = lifeOf(0.45, 0.55), size = r * 0.03, color = c0,
                        endColor = mixColor(c0, WHITE, 0.5), shift = 0.6, fadeTail = 0.1,
                    )
                }
                for (i in 0 until outer) {
                    val s = sphere(i, outer, 0.4)
                    val speed = r * 2.6 * (0.92 + rng() * 0.12)
                    add(
                        vx = s[0] * speed, vy = s[1] * speed - r * 0.2, drag = 2.6, fall = r * 0.9,
                        lifeIn = lifeOf(0.88, 0.99), size = r * 0.013, color = gold,
                        endColor = mixColor(gold, EMBER, 0.6), shift = 0.6,
                        trail = 0.35 + trailK * 0.9, segments = 4, trailColor = mixColor(gold, EMBER, 0.3),
                        fadeTail = 0.45, glitter = 0.3 + twinkleK * 0.4, depth = depthOf(s[2]) * 0.9,
                    )
                }
                flash(0.0, 0.0, 0.0, r * 1.0, c0, 0.34)
            }
            BurstKind.MINE -> {
                // スターマイン：从事件点往上扇形连发几轮，每轮换色、扇面左右摆。
                val volleys = max(4, min(8, Math.round(d * 2.6).toInt()))
                val per = max(4, Math.round(n.toDouble() / volleys).toInt())
                val k = 1.7
                for (v in 0 until volleys) {
                    val delay = (v.toDouble() / volleys) * d * 0.55
                    val lean = (if (v % 2 == 0) -1 else 1) * (0.12 + rng() * 0.2)
                    val color = c(v)
                    val lifeV = min(0.9 + rng() * 0.5, d * 0.6)
                    for (i in 0 until per) {
                        val angle = -PI / 2 + lean + ((i + 0.5) / per - 0.5) * 1.3 + (rng() - 0.5) * 0.12
                        val speed = r * k * (1.45 + rng() * 0.45)
                        add(
                            vx = cos(angle) * speed, vy = sin(angle) * speed, drag = k, fall = r * 0.9,
                            start = delay, lifeIn = lifeV * (0.8 + rng() * 0.2), size = r * 0.02, color = color,
                            endColor = mixColor(color, WHITE, 0.6), shift = 0.7,
                            trail = 0.1 + trailK * 0.3, segments = 3, fadeTail = 0.3, twinkle = twinkleK,
                        )
                    }
                    flash(0.0, 0.0, delay, r * 0.35, color, 0.18)
                }
            }
        }

        stars.forEachIndexed { i, star -> star.rank = ((i + 1) * GOLDEN) % 1 }
        var end = at
        for (star in stars) end = max(end, star.start + star.life)
        for (item in flashes) end = max(end, item.at + item.life)
        return Plan(at, end, stars, flashes)
    }

    // ─── 闭式求值 ──────────────────────────────────────────────────────

    /** 星点燃后 tau 秒的位置（写进 out，不分配）。 */
    fun position(star: Star, tau: Double, out: DoubleArray) {
        val t = if (tau < 0) 0.0 else tau
        val e = exp(-star.drag * t)
        val f = (1 - e) / star.drag
        var x = star.x0 + star.vx * f
        var y = star.y0 + star.vy * f + star.fall * (t - f)
        if (star.spiral > 0) {
            val r = star.spiral * (1 - exp(-3 * t))
            val a = star.phase + star.spin * t
            x += r * cos(a)
            y += r * sin(a)
        }
        out[0] = x
        out[1] = y
    }

    /** 不含点滅的亮度（尾迹用）。 */
    private fun starBase(star: Star, tau: Double): Double {
        if (tau < 0 || tau > star.life) return 0.0
        val u = tau / star.life
        var b = star.depth * clamp01(tau / 0.035)
        if (u > 1 - star.fadeTail) {
            val k = (1 - u) / star.fadeTail
            b *= k * k * (3 - 2 * k)
        }
        return b
    }

    /** 星在 tau 时的亮度（0..1，超出寿命为 0）。 */
    fun brightness(star: Star, tau: Double): Double {
        var b = starBase(star, tau)
        if (b <= 0) return 0.0
        if (star.strobe > 0 && tau > star.strobeFrom) {
            val on = ((tau * star.strobe + star.phase) % 1) < 0.42
            b *= if (on) 1.0 else 0.05
        }
        val u = tau / star.life
        if (star.twinkle > 0 && u > 0.5) {
            val n = noise(floor(tau * 24), star.phase * 97)
            b *= 1 - star.twinkle * clamp01((u - 0.5) / 0.2) * (if (n < 0.45) 0.85 else 0.0)
        }
        return b
    }

    /** 星在 tau 时的颜色：变色 + 金粉碎闪时偏白。 */
    fun color(star: Star, tau: Double): Int {
        val u = tau / star.life
        var tint = if (star.shift < 1) mixColor(star.color, star.endColor, (u - star.shift) / 0.1) else star.color
        if (star.glitter > 0 && noise(floor(tau * 30), star.phase * 53) < star.glitter * 0.35) {
            tint = mixColor(tint, WHITE, 0.75)
        }
        return tint
    }

    /** 星在 tau 时的直径：随燃烧变小，金粉闪一下时变大。 */
    fun size(star: Star, tau: Double): Double {
        val u = clamp01(tau / star.life)
        var s = star.size * (1 - 0.45 * u)
        if (star.glitter > 0 && noise(floor(tau * 30), star.phase * 53) < star.glitter * 0.35) s *= 1.6
        return s
    }

    fun active(plan: Plan, time: Double) = time >= plan.at && time <= plan.end

    // ─── 画一帧 ────────────────────────────────────────────────────────

    /** 某一时刻这批烟花一共要多少个精灵（不抽稀时）。 */
    fun demand(plans: List<Plan>, time: Double): IntArray {
        var stars = 0
        var flashes = 0
        for (plan in plans) {
            if (!active(plan, time)) continue
            for (item in plan.flashes) if (time >= item.at && time < item.at + item.life) flashes += 2
            for (star in plan.stars) {
                val tau = time - star.start
                if (tau >= 0 && tau <= star.life) stars += 1 + star.segments
            }
        }
        return intArrayOf(stars, flashes)
    }

    private val scratchA = DoubleArray(2)
    private val scratchB = DoubleArray(2)

    /** 一段拖尾：从 a（新）到 b（旧）。 */
    private fun emitSegment(
        sink: SparkSink,
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        thickness: Double,
        alpha: Double,
        tint: Int,
    ): Boolean {
        val dx = ax - bx
        val dy = ay - by
        val length = hypot(dx, dy)
        if (length < 0.6 || alpha < 0.01) return true
        // 纹理的「上」是 −y：旋转后指向 a。
        val rotation = atan2(dy, dx) + PI / 2
        return sink.emit(TEX_STREAK, (ax + bx) / 2, (ay + by) / 2, thickness, length + thickness * 0.5, rotation, alpha, tint)
    }

    /**
     * 一次绘制里共用的精灵预算：闪光与火星分别进两个池（上游的普通池 / 叠加池），
     * 但同属一朵花的总上限，计数要跨两段共享。
     */
    class Emitter(val budget: Int, val sink: SparkSink) {
        var used = 0
            private set

        fun put(texture: Int, x: Double, y: Double, w: Double, h: Double, r: Double, a: Double, tint: Int): Boolean {
            if (used >= budget) return false
            if (!sink.emit(texture, x, y, w, h, r, a, tint)) return false
            used += 1
            return true
        }

        /** 抽稀后的 emit：尾迹段也走同一预算。 */
        val trimmed: SparkSink = object : SparkSink {
            override fun emit(texture: Int, x: Double, y: Double, width: Double, height: Double, rotation: Double, alpha: Double, tint: Int): Boolean =
                put(texture, x, y, width, height, rotation, alpha, tint)
        }
    }

    /** 抽稀比例：同时燃烧的精灵数超过预算时，每朵花按 rank 等比少画。 */
    fun keepRatio(demand: IntArray, budget: Int): Double {
        val total = demand[0] + demand[1]
        if (total == 0) return 0.0
        return if (total <= budget) 2.0 else max(0.0, (budget - demand[1]) * 0.97) / max(1, demand[0])
    }

    /** 开花闪光（加色层）。必须在 [drawSparks] 之前画：叠加层压在所有火星与尾迹之上。 */
    fun drawFlashes(plans: List<Plan>, time: Double, emitter: Emitter): Int {
        if (emitter.budget <= 0) return emitter.used
        for (plan in plans) {
            if (!active(plan, time)) continue
            for (item in plan.flashes) {
                val age = time - item.at
                if (age < 0 || age >= item.life) continue
                val k = age / item.life
                val alpha = clamp01(age / 0.02) * (1 - k) * (1 - k)
                val halo = item.size * (0.55 + 0.6 * sqrt(k))
                if (!emitter.put(TEX_FLASH, item.x, item.y, halo, halo, 0.0, alpha * 0.55, item.color)) return emitter.used
                val core = item.size * 0.35 * (1 - k * 0.6)
                if (!emitter.put(TEX_FLASH, item.x, item.y, core, core, 0.0, alpha, WHITE)) return emitter.used
            }
        }
        return emitter.used
    }

    /** 星与尾迹（普通层）。 */
    fun drawSparks(plans: List<Plan>, time: Double, keep: Double, emitter: Emitter): Int {
        if (emitter.budget <= 0) return emitter.used
        for (plan in plans) {
            if (!active(plan, time)) continue
            for (star in plan.stars) {
                val tau = time - star.start
                if (tau < 0 || tau > star.life || star.rank >= keep) continue
                val base = starBase(star, tau)
                if (base <= 0) continue
                position(star, tau, scratchA)
                val hx = scratchA[0]
                val hy = scratchA[1]
                val size = size(star, tau)
                if (star.segments > 0) {
                    val step = star.trail / star.segments
                    var prevX = hx
                    var prevY = hy
                    for (j in 1..star.segments) {
                        val back = max(0.0, tau - step * j)
                        position(star, back, scratchB)
                        val fade = (1 - (j - 1).toDouble() / star.segments).pow(1.3)
                        val thickness = max(1.2, size * 0.75 * (1 - 0.45 * (j.toDouble() / star.segments)))
                        if (!emitSegment(emitter.trimmed, prevX, prevY, scratchB[0], scratchB[1], thickness, base * fade * 0.95, star.trailColor)) return emitter.used
                        prevX = scratchB[0]
                        prevY = scratchB[1]
                        if (back <= 0) break
                    }
                }
                val alpha = brightness(star, tau)
                if (alpha < 0.01) continue
                val tint = color(star, tau)
                val drawn = size * 3.4
                if (!emitter.put(if (star.tex == 1) TEX_STAR4 else TEX_GLOW, hx, hy, drawn, drawn, star.phase, alpha, tint)) return emitter.used
            }
        }
        return emitter.used
    }

    // ─── 升空尾迹 ──────────────────────────────────────────────────────

    const val LAUNCH_EMBER_LIFE = 0.6
    private const val LAUNCH_EMBER_STEP = 0.032
    private const val LAUNCH_TRAIL_SEGMENTS = 5

    /** 升空尾迹结束（最后一颗火星熄灭）的时刻。 */
    fun launchEnd(launch: LaunchEvent) = launch.at + launch.duration + LAUNCH_EMBER_LIFE

    /** 弹头在进度 p 处的位置：减速上升（到顶速度为 0），左右摇曳、越到顶越稳。 */
    fun launchHead(launch: LaunchEvent, p: Double, salt: Int, out: DoubleArray) {
        val k = clamp01(p)
        val rise = 1 - (1 - k) * (1 - k)
        val span = hypot(launch.toX - launch.fromX, launch.toY - launch.fromY)
        val freq = 2.2 + noise(1.0, salt.toDouble()) * 1.6
        val phase = noise(2.0, salt.toDouble()) * TAU
        val sway = sin(k * freq * TAU + phase) * span * 0.018 * (1 - k * 0.7)
        out[0] = lerp(launch.fromX, launch.toX, rise) + sway
        out[1] = lerp(launch.fromY, launch.toY, rise)
    }

    /** 画一条升空尾迹：弹头（光点 + 白芯）、往回的拖尾段、一路掉下的火星。 */
    fun drawLaunch(launch: LaunchEvent, time: Double, unit: Double, sink: SparkSink): Boolean {
        val age = time - launch.at
        if (age < 0 || time > launchEnd(launch)) return true
        val salt = (hashStringUnsigned(launch.seed) % 100000).toInt()
        val duration = max(0.05, launch.duration)
        val color = launch.color
        val ember = mixColor(color, GOLD, 0.55)
        val size = unit * 0.009
        // 火星：固定时间间隔从弹头处掉出，各自按阻尼 + 重力的闭式解下落。
        val firstJ = max(0, Math.ceil((age - LAUNCH_EMBER_LIFE) / LAUNCH_EMBER_STEP).toInt())
        val lastJ = floor(min(age, duration) / LAUNCH_EMBER_STEP).toInt()
        for (j in firstJ..lastJ) {
            val born = j * LAUNCH_EMBER_STEP
            val tau = age - born
            if (tau < 0 || tau > LAUNCH_EMBER_LIFE) continue
            launchHead(launch, born / duration, salt, scratchB)
            val vx = (noise(j * 3.0 + 1, salt.toDouble()) - 0.5) * unit * 0.12
            val vy = (noise(j * 3.0 + 2, salt.toDouble()) - 0.2) * unit * 0.05
            val drag = 2.4
            val fall = unit * 0.09
            val e = exp(-drag * tau)
            val f = (1 - e) / drag
            val x = scratchB[0] + vx * f
            val y = scratchB[1] + vy * f + fall * (tau - f)
            val k = tau / LAUNCH_EMBER_LIFE
            val flicker = if (noise(j * 7.0 + floor(tau * 20), salt.toDouble()) < 0.3) 0.4 else 1.0
            val alpha = (1 - k).pow(1.5) * flicker * 0.85
            val s = size * (0.35 + noise(j * 5.0, salt.toDouble()) * 0.35) * (1 - k * 0.5)
            if (!sink.emit(TEX_GLOW, x, y, s * 2.6, s * 2.6, 0.0, alpha, ember)) return false
        }
        if (age > duration) return true
        val p = age / duration
        launchHead(launch, p, salt, scratchA)
        val hx = scratchA[0]
        val hy = scratchA[1]
        // 拖尾：往回五段，越旧越暗越细。
        var prevX = hx
        var prevY = hy
        for (j in 1..LAUNCH_TRAIL_SEGMENTS) {
            launchHead(launch, max(0.0, p - (0.07 * j) / duration), salt, scratchB)
            val fade = 1 - (j - 1).toDouble() / LAUNCH_TRAIL_SEGMENTS
            if (!emitSegment(sink, prevX, prevY, scratchB[0], scratchB[1], max(1.0, size * 0.9 * fade), 0.8 * fade, mixColor(color, EMBER, 0.3))) return false
            prevX = scratchB[0]
            prevY = scratchB[1]
        }
        val pulse = 0.85 + 0.15 * sin(age * 40 + salt)
        // 快到顶时弹头变暗（减速、准备开花）。
        val dim = 1 - 0.35 * clamp01((p - 0.8) / 0.2)
        if (!sink.emit(TEX_GLOW, hx, hy, size * 4.2 * pulse, size * 4.2 * pulse, 0.0, 0.9 * dim, color)) return false
        return sink.emit(TEX_DOT, hx, hy, size * 0.9, size * 0.9, 0.0, dim, mixColor(color, WHITE, 0.8))
    }

    /** 某一时刻升空尾迹要多少精灵（上限估计）。 */
    fun launchDemand(launch: LaunchEvent, time: Double): Int {
        val age = time - launch.at
        if (age < 0 || time > launchEnd(launch)) return 0
        val embers = floor(min(age, LAUNCH_EMBER_LIFE) / LAUNCH_EMBER_STEP).toInt() + 1
        return embers + (if (age <= launch.duration) LAUNCH_TRAIL_SEGMENTS + 2 else 0)
    }
}
