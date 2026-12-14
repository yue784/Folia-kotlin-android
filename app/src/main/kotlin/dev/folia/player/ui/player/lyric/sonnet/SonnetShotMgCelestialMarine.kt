package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * 上游 `sonnetShotMgCelestial.ts` / `sonnetShotMgMarine.ts` 的天体与海洋 MG 背景，
 * 对应 geo 变体 48..67（各 10 个 drawer）。全部开放构图、无裁剪框。
 */
internal object SonnetShotMgCelestialMarine {
    const val VARIANT_START = 48
    const val VARIANT_END = 67

    private val TAU = PI * 2

    fun build(
        variant: Int,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ): SonnetGraphics? {
        if (variant < VARIANT_START || variant > VARIANT_END) return null
        val target = SonnetGraphics(seed)
        when (variant) {
            48 -> drawSpiralGalaxy(target, radius, seed, primary, secondary)
            49 -> drawCometTrail(target, radius, seed, primary, secondary)
            50 -> drawEclipseCorona(target, radius, seed, primary, secondary)
            51 -> drawMeteorShower(target, radius, seed, primary, secondary)
            52 -> drawOrbitSatellites(target, radius, seed, primary, secondary)
            53 -> drawAuroraRibbons(target, radius, seed, primary, secondary)
            54 -> drawCrescentHalo(target, radius, seed, primary, secondary)
            55 -> drawNebulaVeil(target, radius, seed, primary, secondary)
            56 -> drawStarMap(target, radius, seed, primary, secondary)
            57 -> drawLunarTide(target, radius, seed, primary, secondary)
            58 -> drawWaveScrolls(target, radius, width, height, seed, primary, secondary)
            59 -> drawNautilus(target, radius, seed, primary, secondary)
            60 -> drawCoralBranch(target, radius, seed, primary, secondary)
            61 -> drawLighthouseBeam(target, radius, seed, primary, secondary)
            62 -> drawCompassRose(target, radius, seed, primary, secondary)
            63 -> drawSailRegatta(target, radius, seed, primary, secondary)
            64 -> drawBubbleRise(target, radius, seed, primary, secondary)
            65 -> drawTidePools(target, radius, seed, primary, secondary)
            66 -> drawSeaweedSway(target, radius, seed, primary, secondary)
            67 -> drawDeepCurrent(target, radius, width, height, seed, primary, secondary)
        }
        return target
    }

    private fun hash01(seed: Long, index: Int, salt: Long): Double = SonnetMgSupport.hash01(seed, index, salt)

    // 48: 双对数螺旋臂 + 亮核 + 自由漂浮的星尘。
    private fun drawSpiralGalaxy(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (arm in 0 until 2) {
            val offset = arm * PI + hash01(seed, arm, 101) * 0.5
            target.moveTo(cos(offset) * radius * 0.06, sin(offset) * radius * 0.05)
            val steps = 56
            for (i in 1..steps) {
                val t = i.toDouble() / steps
                val angle = offset + t * PI * 3.1
                val r = radius * (0.06 + t * 0.62)
                target.lineTo(cos(angle) * r, sin(angle) * r * 0.72)
            }
            target.stroke(if (arm == 0) primary else secondary, 2.0, 0.5 - arm * 0.12)
        }
        target.circle(0.0, 0.0, radius * 0.07).fill(primary, 0.7)
        target.circle(0.0, 0.0, radius * 0.12).stroke(primary, 1.0, 0.3)
        for (i in 0 until 14) {
            val angle = hash01(seed, i, 103) * TAU
            val r = radius * (0.2 + hash01(seed, i, 107) * 0.55)
            target.circle(cos(angle) * r, sin(angle) * r * 0.72, 1.4 + hash01(seed, i, 109) * 2.2)
                .fill(if (i % 3 == 0) secondary else primary, 0.3 + hash01(seed, i, 113) * 0.35)
        }
    }

    // 49: 彗头 + 三条弯曲尾迹 + 十字星光。
    private fun drawCometTrail(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val hx = radius * 0.34 * direction
        val hy = -radius * 0.18
        for (tail in 0 until 3) {
            val spread = (tail - 1) * radius * 0.12
            target.moveTo(hx - direction * radius * 0.04, hy + spread * 0.3)
                .bezierCurveTo(
                    hx - direction * radius * 0.35, hy + spread,
                    hx - direction * radius * 0.6, hy + radius * 0.16 + spread,
                    hx - direction * radius * (0.85 + tail * 0.06), hy + radius * 0.3 + spread * 1.2,
                )
                .stroke(if (tail == 1) secondary else primary, 3.0 - tail, 0.55 - tail * 0.12)
        }
        target.circle(hx, hy, radius * 0.09).fill(primary, 0.75)
        target.circle(hx, hy, radius * 0.14).stroke(primary, 1.0, 0.35)
        for (i in 0 until 5) {
            val x = (hash01(seed, i, 127) - 0.5) * radius * 1.4
            val y = radius * (0.1 + hash01(seed, i, 131) * 0.5)
            val s = 2.5 + hash01(seed, i, 137) * 2.5
            target.moveTo(x - s, y).lineTo(x + s, y).stroke(secondary, 1.0, 0.45)
            target.moveTo(x, y - s).lineTo(x, y + s).stroke(secondary, 1.0, 0.45)
        }
    }

    // 50: 被食圆盘 + 长短交替的日冕射线。
    private fun drawEclipseCorona(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val discR = radius * 0.24
        target.circle(0.0, 0.0, discR).fill(primary, 0.16)
        target.circle(0.0, 0.0, discR).stroke(secondary, 2.0, 0.65)
        target.circle(0.0, 0.0, discR * 1.14).stroke(primary, 1.0, 0.25)
        val rays = 28
        for (i in 0 until rays) {
            val angle = (i.toDouble() / rays) * TAU + hash01(seed, i, 139) * 0.08
            val inner = discR * 1.2
            val outer = radius * (if (i % 2 == 0) 0.6 else 0.42) * (0.85 + hash01(seed, i, 149) * 0.3)
            target.moveTo(cos(angle) * inner, sin(angle) * inner)
                .lineTo(cos(angle) * outer, sin(angle) * outer)
                .stroke(
                    if (i % 4 == 0) secondary else primary,
                    if (i % 2 == 0) 2.0 else 1.0,
                    0.3 + (i % 3) * 0.1,
                )
        }
    }

    // 51: 斜向流星轨迹 + 发光头部，全部开放端点。
    private fun drawMeteorShower(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        for (i in 0 until 8) {
            val x = (hash01(seed, i, 151) - 0.5) * radius * 1.5
            val y = -radius * 0.55 + hash01(seed, i, 157) * radius * 0.9
            val len = radius * (0.2 + hash01(seed, i, 163) * 0.3)
            val dx = direction * len
            val dy = len * 0.55
            target.moveTo(x, y).lineTo(x - dx, y - dy)
                .stroke(primary, 2.0, 0.55)
            target.moveTo(x - dx * 0.15, y - dy * 0.15 + 3.0)
                .lineTo(x - dx * 0.85, y - dy * 0.85 + 3.0)
                .stroke(secondary, 1.0, 0.3)
            target.circle(x, y, 2.0 + hash01(seed, i, 167) * 2.0)
                .fill(if (i % 2 == 0) secondary else primary, 0.7)
        }
    }

    // 52: 带缺口的轨道环 + 小型卫星菱形。
    private fun drawOrbitSatellites(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (ring in 0 until 3) {
            val r = radius * (0.28 + ring * 0.18)
            val gapStart = hash01(seed, ring, 173) * TAU
            val segs = 3 + ring
            for (s in 0 until segs) {
                val start = gapStart + (s.toDouble() / segs) * TAU
                target.arc(0.0, 0.0, r, start, start + (TAU / segs) * 0.68)
                    .stroke(
                        if (ring == 1) secondary else primary,
                        if (ring == 0) 2.0 else 1.0,
                        0.35 + ring * 0.08,
                    )
            }
            val satAngle = hash01(seed, ring, 179) * TAU
            val sx = cos(satAngle) * r
            val sy = sin(satAngle) * r
            val d = 5.0 + ring * 2.0
            target.moveTo(sx, sy - d).lineTo(sx + d, sy).lineTo(sx, sy + d)
                .lineTo(sx - d, sy).lineTo(sx, sy - d)
                .fill(secondary, 0.75)
        }
        target.circle(0.0, 0.0, radius * 0.06).fill(primary, 0.8)
    }

    // 53: 自顶部流下的竖向极光带，无边界。
    private fun drawAuroraRibbons(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (band in 0 until 4) {
            val x0 = -radius * 0.6 + band * radius * 0.38 + (hash01(seed, band, 181) - 0.5) * radius * 0.1
            val sway = (if (band % 2 == 0) 1.0 else -1.0) * radius * 0.2
            target.moveTo(x0, -radius * 0.75)
                .bezierCurveTo(
                    x0 + sway, -radius * 0.35,
                    x0 - sway, radius * 0.1,
                    x0 + sway * 0.6, radius * 0.55,
                )
                .stroke(
                    if (band % 2 == 0) primary else secondary,
                    7.0 - band,
                    0.16 + band * 0.05,
                )
            target.moveTo(x0 + radius * 0.06, -radius * 0.7)
                .bezierCurveTo(
                    x0 + sway + radius * 0.06, -radius * 0.3,
                    x0 - sway + radius * 0.06, radius * 0.12,
                    x0 + sway * 0.6 + radius * 0.06, radius * 0.5,
                )
                .stroke(primary, 1.0, 0.3)
        }
        for (i in 0 until 8) {
            target.circle(
                (hash01(seed, i, 191) - 0.5) * radius * 1.5,
                -radius * 0.6 + hash01(seed, i, 193) * radius * 0.5,
                1.4,
            ).fill(secondary, 0.5)
        }
    }

    // 54: 月牙 + 光环 + 垂挂的星形吊坠。
    private fun drawCrescentHalo(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val moonR = radius * 0.3
        val cx = -radius * 0.12
        val cy = -radius * 0.1
        target.moveTo(cx, cy - moonR)
        target.arc(cx, cy, moonR, -PI / 2, PI / 2, false)
        target.quadraticCurveTo(cx - moonR * 0.45, cy, cx, cy - moonR)
        target.fill(primary, 0.55)
        target.circle(cx, cy, moonR * 1.35).stroke(secondary, 1.0, 0.3)
        target.circle(cx, cy, moonR * 1.5).stroke(primary, 1.0, 0.16)
        for (i in 0 until 3) {
            val px = radius * (0.18 + i * 0.16)
            val topY = -radius * 0.5 + hash01(seed, i, 197) * radius * 0.1
            val len = radius * (0.14 + hash01(seed, i, 199) * 0.12)
            target.moveTo(px, topY).lineTo(px, topY + len).stroke(primary, 1.0, 0.4)
            val sr = 4.0 + i
            val sy = topY + len + sr
            target.moveTo(px, sy - sr).lineTo(px + sr * 0.25, sy - sr * 0.25)
                .lineTo(px + sr, sy).lineTo(px + sr * 0.25, sy + sr * 0.25)
                .lineTo(px, sy + sr).lineTo(px - sr * 0.25, sy + sr * 0.25)
                .lineTo(px - sr, sy).lineTo(px - sr * 0.25, sy - sr * 0.25)
                .lineTo(px, sy - sr)
                .stroke(secondary, 1.0, 0.6)
        }
    }

    // 55: 层叠的有机星云纱幕——闭合贝塞尔团块，无直边。
    private fun drawNebulaVeil(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (blob in 0 until 4) {
            val bx = (hash01(seed, blob, 211) - 0.5) * radius * 0.5
            val by = (hash01(seed, blob, 223) - 0.5) * radius * 0.4
            val br = radius * (0.2 + blob * 0.1)
            val wobble = hash01(seed, blob, 227) * 0.6
            target.moveTo(bx + br, by)
            target.bezierCurveTo(
                bx + br, by - br * (0.6 + wobble * 0.3),
                bx + br * 0.5, by - br,
                bx, by - br * (0.9 - wobble * 0.2),
            )
            target.bezierCurveTo(
                bx - br * 0.6, by - br * 0.8,
                bx - br, by - br * 0.3,
                bx - br * (0.85 + wobble * 0.2), by + br * 0.2,
            )
            target.bezierCurveTo(
                bx - br * 0.7, by + br * 0.7,
                bx - br * 0.2, by + br,
                bx + br * 0.3, by + br * (0.8 + wobble * 0.2),
            )
            target.bezierCurveTo(
                bx + br * 0.8, by + br * 0.6,
                bx + br, by + br * 0.4,
                bx + br, by,
            )
            target.stroke(
                if (blob % 2 == 0) primary else secondary,
                1.5,
                0.35 - blob * 0.04,
            )
            if (blob < 2) target.fill(primary, 0.05)
        }
        for (i in 0 until 10) {
            target.circle(
                (hash01(seed, i, 229) - 0.5) * radius * 1.2,
                (hash01(seed, i, 233) - 0.5) * radius * 1.0,
                1.2 + hash01(seed, i, 239) * 1.8,
            ).fill(primary, 0.25 + hash01(seed, i, 241) * 0.3)
        }
    }

    // 56: 测量式星图——淡十字网格 + 一组明亮星座。
    private fun drawStarMap(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (gx in 0 until 5) {
            for (gy in 0 until 4) {
                val x = -radius * 0.6 + gx * radius * 0.3
                val y = -radius * 0.45 + gy * radius * 0.3
                target.moveTo(x - 3.0, y).lineTo(x + 3.0, y).stroke(primary, 1.0, 0.18)
                target.moveTo(x, y - 3.0).lineTo(x, y + 3.0).stroke(primary, 1.0, 0.18)
            }
        }
        val nodes = 6
        var px = 0.0
        var py = 0.0
        for (i in 0 until nodes) {
            val x = -radius * 0.5 + hash01(seed, i, 251) * radius
            val y = -radius * 0.4 + hash01(seed, i, 257) * radius * 0.8
            if (i > 0) {
                target.moveTo(px, py).lineTo(x, y).stroke(secondary, 1.5, 0.55)
            }
            target.circle(x, y, 3.0).fill(primary, 0.8)
            target.circle(x, y, 6.5).stroke(primary, 1.0, 0.3)
            px = x
            py = y
        }
    }

    // 57: 上方月亮 + 下方开放潮汐弧——天空与海洋之间的桥。
    private fun drawLunarTide(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val mx = radius * 0.28 * (if (seed % 2L == 0L) 1.0 else -1.0)
        val my = -radius * 0.34
        target.circle(mx, my, radius * 0.16).fill(primary, 0.2)
        target.circle(mx, my, radius * 0.16).stroke(primary, 2.0, 0.6)
        target.arc(mx, my, radius * 0.24, PI * 0.2, PI * 0.8).stroke(secondary, 1.0, 0.35)
        for (row in 0 until 4) {
            val y = radius * (0.05 + row * 0.14)
            val arcs = 6 - row
            for (i in 0 until arcs) {
                val x = -radius * 0.62 + i * radius * 0.24 + (row % 2) * radius * 0.12
                target.arc(x, y, radius * 0.09, PI, TAU)
                    .stroke(
                        if (row % 2 == 0) primary else secondary,
                        if (row == 0) 2.0 else 1.0,
                        0.45 - row * 0.07,
                    )
            }
        }
    }

    // 58: 横跨整个 bleed 宽度的重复浪峰弧行。
    private fun drawWaveScrolls(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        for (row in 0 until 4) {
            val y = -radius * 0.3 + row * radius * 0.22
            val crestR = radius * 0.1
            val step = crestR * 2.1
            val count = ceil((bleed.x * 2) / step).toInt()
            for (i in 0 until count) {
                val x = -bleed.x + i * step + (row % 2) * crestR
                target.arc(x, y, crestR, PI, TAU)
                    .stroke(
                        if ((i + row) % 3 == 0) secondary else primary,
                        if (row == 1) 2.0 else 1.0,
                        0.42 - row * 0.06,
                    )
            }
        }
        for (i in 0 until 6) {
            target.circle(
                (hash01(seed, i, 263) - 0.5) * bleed.x * 1.4,
                -radius * 0.55 + hash01(seed, i, 269) * radius * 0.25,
                1.6,
            ).fill(secondary, 0.4)
        }
    }

    // 59: 鹦鹉螺壳——采样的对数螺线 + 腔室隔线，外端开口。
    private fun drawNautilus(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val turns = 2.6
        val steps = 90
        val startAngle = hash01(seed, 0, 271) * TAU
        target.moveTo(cos(startAngle) * radius * 0.04, sin(startAngle) * radius * 0.04)
        for (i in 1..steps) {
            val t = i.toDouble() / steps
            val angle = startAngle + t * turns * TAU
            val r = radius * (0.04 + t * 0.5)
            target.lineTo(cos(angle) * r, sin(angle) * r * 0.94)
        }
        target.stroke(primary, 2.5, 0.65)
        // 腔室隔线从螺线核心向外、按增长的半径辐射。
        for (i in 1..8) {
            val t = i.toDouble() / 9
            val angle = startAngle + t * turns * TAU
            val r = radius * (0.04 + t * 0.5)
            target.moveTo(cos(angle) * r * 0.55, sin(angle) * r * 0.52)
                .lineTo(cos(angle) * r, sin(angle) * r * 0.94)
                .stroke(secondary, 1.0, 0.35)
        }
        target.circle(0.0, 0.0, radius * 0.05).stroke(primary, 1.5, 0.5)
    }

    // 60: 自底部生长的珊瑚枝，带分叉枝干与枝尖芽。
    private fun drawCoralBranch(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val baseX = (if (seed % 2L == 0L) -1.0 else 1.0) * radius * 0.12
        fun fork(
            x: Double,
            y: Double,
            angle: Double,
            len: Double,
            strokeWidth: Double,
            depth: Int,
            limb: Int,
        ) {
            val ex = x + cos(angle) * len
            val ey = y + sin(angle) * len
            target.moveTo(x, y)
                .quadraticCurveTo(
                    x + cos(angle + 0.3) * len * 0.5,
                    y + sin(angle + 0.3) * len * 0.5,
                    ex, ey,
                )
                .stroke(
                    if (depth == 0) secondary else primary,
                    strokeWidth,
                    0.6 - depth * 0.12,
                )
            target.circle(ex, ey, strokeWidth * 0.9).fill(secondary, 0.5)
            if (depth < 2) {
                val spread = 0.55 + hash01(seed, limb, 277) * 0.3
                fork(ex, ey, angle - spread, len * 0.62, maxOf(1.0, strokeWidth - 1), depth + 1, limb * 2 + 1)
                fork(ex, ey, angle + spread * 0.8, len * 0.68, maxOf(1.0, strokeWidth - 1), depth + 1, limb * 2 + 2)
            }
        }
        fork(baseX, radius * 0.62, -PI / 2, radius * 0.34, 3.0, 0, 0)
        // 几颗脱离枝干的珊瑚虫在附近漂浮。
        for (i in 0 until 5) {
            target.circle(
                baseX + (hash01(seed, i, 281) - 0.5) * radius * 0.9,
                radius * (0.3 + hash01(seed, i, 283) * 0.3),
                1.8,
            ).fill(primary, 0.35)
        }
    }

    // 61: 矮岩上的灯塔 + 扇形散开的双光束 + 开放海弧。
    private fun drawLighthouseBeam(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val bx = -radius * 0.3 * direction
        val baseY = radius * 0.42
        // 塔身：收分的梯形轮廓，无底边。
        target.moveTo(bx - radius * 0.09, baseY)
            .lineTo(bx - radius * 0.05, baseY - radius * 0.42)
            .lineTo(bx + radius * 0.05, baseY - radius * 0.42)
            .lineTo(bx + radius * 0.09, baseY)
            .stroke(primary, 2.0, 0.6)
        target.rect(bx - radius * 0.07, baseY - radius * 0.52, radius * 0.14, radius * 0.1)
            .stroke(primary, 1.5, 0.55)
        target.circle(bx, baseY - radius * 0.47, radius * 0.025).fill(secondary, 0.9)
        // 双光束向开阔的右侧展开。
        for (beam in 0 until 2) {
            val spread = radius * (0.1 + beam * 0.12)
            target.moveTo(bx, baseY - radius * 0.47)
                .lineTo(bx + direction * radius * 0.85, baseY - radius * 0.47 - spread)
                .stroke(secondary, 1.5, 0.4 - beam * 0.1)
            target.moveTo(bx, baseY - radius * 0.47)
                .lineTo(bx + direction * radius * 0.85, baseY - radius * 0.47 + spread)
                .stroke(secondary, 1.5, 0.4 - beam * 0.1)
        }
        // 下方海弧，互不相连。
        for (i in 0 until 5) {
            val x = -radius * 0.6 + i * radius * 0.3
            target.arc(x, radius * 0.56, radius * 0.1, PI, TAU)
                .stroke(primary, 1.0, 0.35)
        }
    }

    // 62: 罗盘玫瑰——长轴指针 + 一段开放的角度刻度弧。
    private fun drawCompassRose(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val roseR = radius * 0.42
        for (i in 0 until 8) {
            val angle = (i.toDouble() / 8) * TAU - PI / 2
            val long = i % 2 == 0
            val len = if (long) roseR else roseR * 0.55
            val halfWidth = if (long) 0.09 else 0.06
            // 指针 = 自中心发出的细三角。
            val tx = cos(angle) * len
            val ty = sin(angle) * len
            val lx = cos(angle + halfWidth) * roseR * 0.16
            val ly = sin(angle + halfWidth) * roseR * 0.16
            val rx = cos(angle - halfWidth) * roseR * 0.16
            val ry = sin(angle - halfWidth) * roseR * 0.16
            target.moveTo(lx, ly).lineTo(tx, ty).lineTo(rx, ry)
                .stroke(
                    if (long) primary else secondary,
                    if (long) 2.0 else 1.0,
                    if (long) 0.65 else 0.45,
                )
            if (long && i % 4 == 0) {
                target.moveTo(lx, ly).lineTo(tx, ty).lineTo(rx, ry)
                    .fill(primary, 0.1)
            }
        }
        target.circle(0.0, 0.0, roseR * 0.14).stroke(primary, 1.5, 0.6)
        target.circle(0.0, 0.0, roseR * 0.05).fill(secondary, 0.8)
        // 角度刻度只沿一段开放弧——刻意不做成闭合刻度盘。
        val arcStart = hash01(seed, 0, 293) * TAU
        for (i in 0..24) {
            val angle = arcStart + (i.toDouble() / 24) * PI * 1.2
            val inner = roseR * 1.12
            val outer = inner + (if (i % 6 == 0) 10.0 else 5.0)
            target.moveTo(cos(angle) * inner, sin(angle) * inner)
                .lineTo(cos(angle) * outer, sin(angle) * outer)
                .stroke(primary, 1.0, 0.4)
        }
    }

    // 63: 三艘抽象帆船，带弧形船帆与开放水面短划。
    private fun drawSailRegatta(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (boat in 0 until 3) {
            val scale = 1.0 - boat * 0.24
            val bx = (boat - 1) * radius * 0.44 + (hash01(seed, boat, 307) - 0.5) * radius * 0.08
            val by = radius * (0.28 - boat * 0.12)
            val mastH = radius * 0.34 * scale
            target.moveTo(bx, by).lineTo(bx, by - mastH)
                .stroke(primary, 2.0, 0.6)
            // 弧形帆：二次曲线做帆后缘。
            target.moveTo(bx, by - mastH)
                .quadraticCurveTo(bx + radius * 0.2 * scale, by - mastH * 0.55, bx, by - mastH * 0.08)
                .stroke(if (boat == 1) secondary else primary, 1.5, 0.55)
            target.moveTo(bx, by - mastH * 0.92)
                .lineTo(bx - radius * 0.13 * scale, by - mastH * 0.1)
                .lineTo(bx, by - mastH * 0.1)
                .stroke(primary, 1.0, 0.4)
            // 船体：浅弧，两端开放。
            target.moveTo(bx - radius * 0.15 * scale, by)
                .quadraticCurveTo(bx, by + radius * 0.07 * scale, bx + radius * 0.15 * scale, by)
                .stroke(primary, 2.0, 0.55)
        }
        for (i in 0 until 7) {
            val x = -radius * 0.66 + i * radius * 0.22
            val y = radius * (0.42 + (i % 2) * 0.05)
            target.moveTo(x, y).lineTo(x + radius * 0.1, y)
                .stroke(secondary, 1.0, 0.35)
        }
    }

    // 64: 三列上升气泡，较大的气泡带高光弧。
    private fun drawBubbleRise(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (column in 0 until 3) {
            val x = (column - 1) * radius * 0.34 + (hash01(seed, column, 311) - 0.5) * radius * 0.12
            val count = 5 + column
            for (i in 0 until count) {
                val t = i.toDouble() / count
                val y = radius * 0.55 - t * radius * 1.05
                val wobble = (hash01(seed, column * 10 + i, 313) - 0.5) * radius * 0.08
                val r = radius * (0.02 + t * 0.055)
                target.circle(x + wobble, y, r)
                    .stroke(if (i % 3 == 0) secondary else primary, 1.0, 0.35 + t * 0.35)
                if (r > radius * 0.05) {
                    target.arc(x + wobble, y, r * 0.55, PI * 1.1, PI * 1.6)
                        .stroke(secondary, 1.0, 0.5)
                }
            }
        }
    }

    // 65: 相互叠压的有机潮池环 + 内部卵石圆点。
    private fun drawTidePools(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (pool in 0 until 4) {
            val px = (hash01(seed, pool, 317) - 0.5) * radius * 0.7
            val py = (hash01(seed, pool, 331) - 0.2) * radius * 0.5
            val pr = radius * (0.16 + hash01(seed, pool, 337) * 0.12)
            target.moveTo(px + pr, py)
            target.bezierCurveTo(
                px + pr, py - pr * 0.7,
                px + pr * 0.4, py - pr,
                px, py - pr * 0.9,
            )
            target.bezierCurveTo(
                px - pr * 0.7, py - pr * 0.8,
                px - pr, py - pr * 0.2,
                px - pr * 0.9, py + pr * 0.3,
            )
            target.bezierCurveTo(
                px - pr * 0.6, py + pr * 0.8,
                px + pr * 0.2, py + pr,
                px + pr * 0.6, py + pr * 0.7,
            )
            target.bezierCurveTo(
                px + pr * 0.95, py + pr * 0.5,
                px + pr, py + pr * 0.3,
                px + pr, py,
            )
            target.stroke(if (pool % 2 == 0) primary else secondary, 1.5, 0.45)
            for (pebble in 0 until 3) {
                target.circle(
                    px + (hash01(seed, pool * 4 + pebble, 347) - 0.5) * pr,
                    py + (hash01(seed, pool * 4 + pebble, 349) - 0.5) * pr * 0.7,
                    1.6 + pebble,
                ).fill(secondary, 0.45)
            }
        }
    }

    // 66: 自底部摇曳的高大海藻叶片 + 漂浮气泡。
    private fun drawSeaweedSway(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (blade in 0 until 6) {
            val x = -radius * 0.55 + blade * radius * 0.22 + (hash01(seed, blade, 353) - 0.5) * radius * 0.06
            val h = radius * (0.4 + hash01(seed, blade, 359) * 0.3)
            val sway = (if (blade % 2 == 0) 1.0 else -1.0) * radius * 0.12
            target.moveTo(x, radius * 0.62)
                .bezierCurveTo(
                    x + sway, radius * 0.62 - h * 0.4,
                    x - sway, radius * 0.62 - h * 0.7,
                    x + sway * 0.5, radius * 0.62 - h,
                )
                .stroke(
                    if (blade % 2 == 0) primary else secondary,
                    2.0,
                    0.5 - blade * 0.03,
                )
            target.circle(x + sway * 0.5, radius * 0.62 - h, 2.0).fill(secondary, 0.5)
        }
        for (i in 0 until 6) {
            target.circle(
                (hash01(seed, i, 367) - 0.5) * radius * 1.1,
                -radius * 0.5 + hash01(seed, i, 373) * radius * 0.5,
                1.4 + hash01(seed, i, 379) * 1.6,
            ).stroke(primary, 1.0, 0.35)
        }
    }

    // 67: 成层的水平洋流线 + 散落的鱼形折线。
    private fun drawDeepCurrent(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        for (line in 0 until 5) {
            val y = -radius * 0.4 + line * radius * 0.2
            val lift = (if (line % 2 == 0) 1.0 else -1.0) * radius * 0.06
            target.moveTo(-bleed.x, y)
                .bezierCurveTo(-radius * 0.3, y + lift, radius * 0.3, y - lift, bleed.x, y)
                .stroke(
                    if (line == 2) secondary else primary,
                    if (line == 2) 2.0 else 1.0,
                    0.32 + (line % 3) * 0.07,
                )
        }
        // 鱼形折线逆流而游，按 seed 错开。
        for (i in 0 until 6) {
            val x = (hash01(seed, i, 383) - 0.5) * radius * 1.2
            val y = -radius * 0.3 + hash01(seed, i, 389) * radius * 0.6
            val s = 5.0 + hash01(seed, i, 397) * 4.0
            val flip = if (i % 2 == 0) 1.0 else -1.0
            target.moveTo(x - s * flip, y - s * 0.5).lineTo(x, y).lineTo(x - s * flip, y + s * 0.5)
                .stroke(secondary, 1.5, 0.55)
        }
    }
}
