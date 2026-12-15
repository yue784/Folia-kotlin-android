package dev.folia.domain.lyrics.hanabi

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 上游 `mg/mgMath.ts` 的移植：MG 部件库共用的纯数学。
 *
 * 缓动（过冲 / 弹簧 / 阶梯）、确定性噪声、取模循环。不碰渲染，也不含任何状态。
 */
object HanabiEase {

    const val TAU = PI * 2

    fun clamp01(value: Double): Double = if (value <= 0) 0.0 else if (value >= 1) 1.0 else value

    fun clamp(value: Double, low: Double, high: Double): Double = if (value < low) low else if (value > high) high else value

    fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    fun fract(value: Double): Double = value - floor(value)

    /** 落在 [0, span) 里的取模（负数也对）。 */
    fun wrap(value: Double, span: Double): Double = value - span * floor(value / span)

    /** 平滑阶跃：0→1 之间两头缓、中间快。段落转场与片尾卡共用。 */
    fun smooth(value: Double): Double {
        val t = clamp01(value)
        return t * t * (3 - 2 * t)
    }

    /** 符号（对应 `Math.sign`）。 */
    fun sign(value: Double): Double = if (value < 0) -1.0 else if (value > 0) 1.0 else 0.0

    fun easeOutQuad(t: Double): Double {
        val x = 1 - clamp01(t)
        return 1 - x * x
    }

    fun easeOutCubic(t: Double): Double {
        val x = 1 - clamp01(t)
        return 1 - x * x * x
    }

    fun easeInCubic(t: Double): Double {
        val x = clamp01(t)
        return x * x * x
    }

    fun easeInQuad(t: Double): Double {
        val x = clamp01(t)
        return x * x
    }

    fun easeInOutCubic(t: Double): Double {
        val x = clamp01(t)
        return if (x < 0.5) 4 * x * x * x else 1 - Math.pow(-2 * x + 2, 3.0) / 2
    }

    fun easeOutExpo(t: Double): Double {
        val x = clamp01(t)
        return if (x >= 1) 1.0 else 1 - Math.pow(2.0, -10 * x)
    }

    /** 过冲：冲过 1 再落回。overshoot 越大冲得越远。 */
    fun easeOutBack(t: Double, overshoot: Double = 1.70158): Double {
        val x = clamp01(t) - 1
        return 1 + x * x * ((overshoot + 1) * x + overshoot)
    }

    /** 反向蓄力：先往回退一点再冲出去。 */
    fun easeInBack(t: Double, overshoot: Double = 1.70158): Double {
        val x = clamp01(t)
        return x * x * ((overshoot + 1) * x - overshoot)
    }

    /** 欠阻尼弹簧：从 0 弹到 1。seconds 为经过的秒数，freq 为振荡频率（Hz），decay 为衰减（1/s）。 */
    fun spring(seconds: Double, freq: Double = 2.6, decay: Double = 7.0): Double =
        if (seconds <= 0) 0.0 else 1 - Math.exp(-decay * seconds) * Math.cos(TAU * freq * seconds)

    /** 阶梯：把 0..1 量化成 steps 级（MG 的「一拍一格」）。 */
    fun stepped(t: Double, steps: Double): Double = min(1.0, floor(clamp01(t) * steps) / steps)

    /** 一拍一格地走：每个节拍用 easeOutBack 跳到下一格。 */
    fun beatSteps(beats: Double, snap: Double = 0.35): Double {
        val whole = floor(beats)
        return whole + easeOutBack(fract(beats) / snap, 2.2)
    }

    /** 确定性噪声：同一 (n, salt) 永远同一个 [0, 1) 值。 */
    fun hash01(n: Double, salt: Double = 0.0): Double =
        fract(sin(n * 127.1 + salt * 311.7) * 43758.5453123)

    /** 与上游 `hashString(key) >>> 0` 一致的无符号 32 位散列结果。 */
    fun hanabiHashUnsigned(key: String): Long = hashString(key).toLong() and 0xffffffffL

    /** 字符串 → 32 位散列（FNV-1a），给逐帧的噪声当盐。 */
    fun hashString(key: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in key) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash
    }

    /** 一颗「点」在视差层里的屏幕 y（环境层用）。 */
    fun parallaxY(y0: Double, rise: Double, parallax: Double, drift: Double, height: Double, margin: Double): Double =
        wrap(y0 + rise * parallax + drift + margin, height + margin * 2) - margin

    const val WHITE = 0xffffff
    /** 火药燃烧的金色（冠、柳、椰的主色调）。 */
    const val GOLD = 0xffc760
    /** 尾迹里的橙色火粉。 */
    const val EMBER = 0xff9a3c

    fun mixColor(a: Int, b: Int, t: Double): Int = HanabiColor.mix(a, b, t)

    /** 密度 / 数量倍率（装饰件的 `count`）：倍率为 0 时为 0，否则至少 min。 */
    fun countOf(factor: Double, base: Double, min: Int): Int =
        if (factor <= 0) 0 else max(min, Math.round(base * factor).toInt())
}
