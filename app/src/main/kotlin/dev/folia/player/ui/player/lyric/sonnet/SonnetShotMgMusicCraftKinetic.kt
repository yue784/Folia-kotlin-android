package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color

/**
 * 上游 `sonnetShotMgMusic.ts`（geo 变体 68–75）、`sonnetShotMgCraft.ts`（76–85）与
 * `sonnetShotMgKinetic.ts`（86–99）的移植：扩展 MG 的后三组（音乐 / 手工 / 动能技术），共 32 个。
 *
 * 每个变体的绘制与上游逐条对应：`AnimatedGraphics` 的路径命令由 [SonnetGraphics] 记录并按下发进度生长，
 * 这里只负责按原文的数值与表达式把路径写进去（`seed` 是 0..2^32-1 的无符号数，这里用 `Long` 保留该语义；
 * 奇偶用 `seed % 2L == 0L`，抖动一律走 `SonnetMgSupport.hash01(seed, index, salt)`，与 `visualizerHash01`
 * 同一套 32 位语义）。
 *
 * 上游的 `resolveSonnetShotMgBleed` 对应 [SonnetMgSupport.bleed]；只有用到 bleed 的变体才接收
 * `width/height`（68、73、75、89、95、97），其余变体只吃 `radius`。
 */
internal object SonnetShotMgMusicCraftKinetic {

    const val VARIANT_START = 68
    const val VARIANT_END = 99

    private val TAU = Math.PI * 2

    /** 73 号钢琴卷帘里黑键的位置（上游 `[1, 3, 6, 8, 10].includes(i % 12)`）。 */
    private val PIANO_BLACK_KEYS = setOf(1, 3, 6, 8, 10)

    /**
     * 按 geo 变体号构建素材；68..99 之外返回 null。
     * 结果与上游一致：同一 `seed`/`radius`/尺寸总是画出同一套命令。
     */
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
            // ---- 音乐（68–75） ----
            68 -> drawSoundWave(target, radius, width, height, seed, primary, secondary)
            69 -> drawVinylGrooves(target, radius, seed, primary, secondary)
            70 -> drawEqualizerBloom(target, radius, seed, primary, secondary)
            71 -> drawNoteArc(target, radius, primary, secondary)
            72 -> drawTuningFork(target, radius, seed, primary, secondary)
            73 -> drawPianoRibbon(target, radius, width, height, primary, secondary)
            74 -> drawMetronome(target, radius, seed, primary, secondary)
            75 -> drawStaffWave(target, radius, width, height, seed, primary, secondary)
            // ---- 手工（76–85） ----
            76 -> drawOrigamiCrane(target, radius, seed, primary, secondary)
            77 -> drawPaperPlaneTrail(target, radius, seed, primary, secondary)
            78 -> drawWeaveBand(target, radius, primary, secondary)
            79 -> drawKnotLoop(target, radius, primary, secondary)
            80 -> drawStitchSampler(target, radius, primary, secondary)
            81 -> drawFoldedFan(target, radius, primary, secondary)
            82 -> drawRibbonCurl(target, radius, seed, primary, secondary)
            83 -> drawPatchworkTrio(target, radius, primary, secondary)
            84 -> drawDreamcatcher(target, radius, seed, primary, secondary)
            85 -> drawTasselDrop(target, radius, seed, primary, secondary)
            // ---- 动能 / 技术（86–99） ----
            86 -> drawPendulumWave(target, radius, seed, primary, secondary)
            87 -> drawDominoArc(target, radius, seed, primary, secondary)
            88 -> drawGearCluster(target, radius, seed, primary, secondary)
            89 -> drawCircuitDelta(target, radius, width, height, seed, primary, secondary)
            90 -> drawSignalTower(target, radius, primary, secondary)
            91 -> drawSpiralStair(target, radius, seed, primary, secondary)
            92 -> drawWaterfallLines(target, radius, seed, primary, secondary)
            93 -> drawPinwheel(target, radius, seed, primary, secondary)
            94 -> drawRippleDrop(target, radius, seed, primary, secondary)
            95 -> drawSuspensionBridge(target, radius, width, height, primary, secondary)
            96 -> drawFieldLines(target, radius, primary, secondary)
            97 -> drawPrismBeam(target, radius, width, height, primary, secondary)
            98 -> drawEchoArcs(target, radius, primary, secondary)
            99 -> drawKiteString(target, radius, seed, primary, secondary)
            else -> return null
        }
        return target
    }

    // ------------------------------------------------------------------ 音乐

    /** 68 `sound-wave`：沿开放中轴镜像的对称波形。 */
    private fun drawSoundWave(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val steps = 72
        val envelope = { t: Double ->
            Math.sin(t * Math.PI) * (0.4 + 0.6 * SonnetMgSupport.hash01(seed, Math.round(t * 12).toInt(), 401L))
        }
        for (mirror in listOf(-1, 1)) {
            target.moveTo(-bleed.x, 0.0)
            for (i in 1..steps) {
                val t = i.toDouble() / steps
                val x = -bleed.x + t * bleed.x * 2
                val y = mirror * Math.sin(t * TAU * 5 + seed * 0.13) * radius * 0.22 * envelope(t)
                target.lineTo(x, y)
            }
            target.stroke(if (mirror < 0) primary else secondary, if (mirror < 0) 2.0 else 1.0, 0.55)
        }
        target.moveTo(-bleed.x, 0.0).lineTo(bleed.x, 0.0).stroke(primary, 1.0, 0.18)
    }

    /** 69 `vinyl-grooves`：带缺口的唱片纹槽与唱臂。 */
    private fun drawVinylGrooves(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        for (groove in 0 until 7) {
            val r = radius * (0.2 + groove * 0.08)
            val gapAt = SonnetMgSupport.hash01(seed, groove, 409L) * TAU
            target.arc(0.0, 0.0, r, gapAt, gapAt + TAU * 0.86)
                .stroke(if (groove % 3 == 0) secondary else primary, if (groove % 3 == 0) 2.0 else 1.0, 0.3 + groove * 0.05)
        }
        target.circle(0.0, 0.0, radius * 0.12).stroke(primary, 2.0, 0.6)
        target.circle(0.0, 0.0, radius * 0.03).fill(secondary, 0.8)
        // 唱臂：从角落轴枢扫进来。
        val pivotX = radius * 0.62
        val pivotY = -radius * 0.52
        target.circle(pivotX, pivotY, radius * 0.035).stroke(primary, 2.0, 0.6)
        target.moveTo(pivotX, pivotY)
            .lineTo(radius * 0.18, -radius * 0.1)
            .stroke(primary, 3.0, 0.5)
        target.circle(radius * 0.18, -radius * 0.1, 3.0).fill(secondary, 0.8)
    }

    /** 70 `equalizer-bloom`：沿浅底弧绽放的均衡器条。 */
    private fun drawEqualizerBloom(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bars = 17
        for (i in 0 until bars) {
            val t = i.toDouble() / (bars - 1)
            val x = -radius * 0.66 + t * radius * 1.32
            val arcY = radius * 0.5 - Math.sin(t * Math.PI) * radius * 0.12
            val h = radius * (0.08 + Math.sin(t * Math.PI) * 0.3 * (0.5 + SonnetMgSupport.hash01(seed, i, 419L) * 0.8))
            target.moveTo(x, arcY).lineTo(x, arcY - h)
                .stroke(if (i % 4 == 0) secondary else primary, 3.0, 0.5 + Math.sin(t * Math.PI) * 0.25)
            target.circle(x, arcY - h - 4.0, 1.6).fill(secondary, 0.55)
        }
    }

    /** 71 `note-arc`：沿弧线排开的五个八分音符，共用一条不闭合的符杠。 */
    private fun drawNoteArc(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val headR = radius * 0.045
        val points = ArrayList<Pair<Double, Double>>()
        for (i in 0 until 5) {
            val t = i.toDouble() / 4
            val x = -radius * 0.55 + t * radius * 1.1
            val y = radius * 0.22 - Math.sin(t * Math.PI * 0.9) * radius * 0.34
            points += x to y
            target.circle(x, y, headR).fill(if (i == 2) secondary else primary, 0.8)
            target.moveTo(x + headR, y).lineTo(x + headR, y - radius * 0.16)
                .stroke(if (i == 2) secondary else primary, 2.0, 0.65)
        }
        // 符杠连接符干顶端，越过最后一个音符后保持开放。
        target.moveTo(points[0].first + headR, points[0].second - radius * 0.16)
        for (i in 1 until points.size) {
            target.lineTo(points[i].first + headR, points[i].second - radius * 0.16)
        }
        target.lineTo(points[4].first + radius * 0.12, points[4].second - radius * 0.13)
        target.stroke(primary, 3.0, 0.5)
        // 从第一个音符卷出的一根飘带。
        target.moveTo(points[0].first + headR, points[0].second - radius * 0.16)
            .quadraticCurveTo(
                points[0].first + radius * 0.1, points[0].second - radius * 0.1,
                points[0].first + radius * 0.06, points[0].second - radius * 0.02,
            )
            .stroke(secondary, 1.5, 0.5)
    }

    /** 72 `tuning-fork`：音叉，两侧各发三圈声波弧。 */
    private fun drawTuningFork(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val fx = (if (seed % 2L == 0L) -1.0 else 1.0) * radius * 0.08
        val topY = -radius * 0.4
        val prongW = radius * 0.05
        val prongGap = radius * 0.1
        val uY = radius * 0.02
        // 两股叉齿 + U 弯 + 柄，按段拆成各自开放的路径。
        target.moveTo(fx - prongGap / 2 - prongW, topY).lineTo(fx - prongGap / 2 - prongW, uY)
            .stroke(primary, 2.5, 0.65)
        target.moveTo(fx + prongGap / 2 + prongW, topY).lineTo(fx + prongGap / 2 + prongW, uY)
            .stroke(primary, 2.5, 0.65)
        target.arc(fx, uY, prongGap / 2 + prongW, 0.0, Math.PI)
            .stroke(primary, 2.5, 0.65)
        target.moveTo(fx, uY + prongGap / 2 + prongW).lineTo(fx, radius * 0.42)
            .stroke(primary, 3.0, 0.6)
        target.circle(fx, radius * 0.46, radius * 0.035).stroke(secondary, 2.0, 0.6)
        // 叉齿左右的振动弧。
        for (side in -1..1 step 2) {
            for (ring in 0 until 3) {
                val r = radius * (0.14 + ring * 0.1)
                val cx = fx + side * radius * 0.06
                val cy = topY + radius * 0.1
                target.arc(
                    cx,
                    cy,
                    r,
                    if (side < 0) Math.PI * 0.6 else -Math.PI * 0.4,
                    if (side < 0) Math.PI * 1.4 else Math.PI * 0.4,
                ).stroke(if (ring == 1) secondary else primary, 1.5, 0.42 - ring * 0.1)
            }
        }
    }

    /** 73 `piano-ribbon`：浅飘带曲线上的琴键，长短条交替。 */
    private fun drawPianoRibbon(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        // 飘带导引曲线，两端开放。
        target.moveTo(-bleed.x, radius * 0.18)
            .bezierCurveTo(-radius * 0.3, -radius * 0.05, radius * 0.3, radius * 0.3, bleed.x, radius * 0.05)
            .stroke(primary, 1.0, 0.25)
        val keys = 12
        for (i in 0 until keys) {
            val t = i.toDouble() / (keys - 1)
            val x = -radius * 0.6 + t * radius * 1.2
            val baseY = radius * 0.18 + Math.sin(t * Math.PI) * -radius * 0.1 + t * -radius * 0.06
            val black = (i % 12) in PIANO_BLACK_KEYS
            val len = radius * (if (black) 0.14 else 0.24)
            target.moveTo(x, baseY).lineTo(x, baseY - len)
                .stroke(if (black) secondary else primary, if (black) 4.0 else 3.0, if (black) 0.7 else 0.45)
        }
    }

    /** 74 `metronome`：倾斜摆锤的节拍器与回声弧。 */
    private fun drawMetronome(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val cx = 0.0
        val baseY = radius * 0.4
        val topY = -radius * 0.36
        // 收分机身轮廓，底边左起开放。
        target.moveTo(cx - radius * 0.2, baseY).lineTo(cx - radius * 0.06, topY)
            .stroke(primary, 2.0, 0.6)
        target.moveTo(cx + radius * 0.2, baseY).lineTo(cx + radius * 0.06, topY)
            .stroke(primary, 2.0, 0.6)
        target.moveTo(cx - radius * 0.06, topY).lineTo(cx + radius * 0.06, topY)
            .stroke(primary, 2.0, 0.6)
        // 摆锤。
        val tilt = (SonnetMgSupport.hash01(seed, 0, 431L) - 0.5) * 0.9
        val pivotY = radius * 0.16
        val tipX = cx + Math.sin(tilt) * radius * 0.5
        val tipY = pivotY - Math.cos(tilt) * radius * 0.5
        target.circle(cx, pivotY, radius * 0.03).fill(secondary, 0.85)
        target.moveTo(cx, pivotY).lineTo(tipX, tipY).stroke(secondary, 2.0, 0.7)
        target.rect(tipX - 4.0, tipY - 4.0, 8.0, 8.0).fill(secondary, 0.7)
        // 随摆锤扫动的回声弧。
        for (i in 0 until 3) {
            val r = radius * (0.24 + i * 0.12)
            target.arc(cx, pivotY, r, -Math.PI / 2 - 0.5 - i * 0.1, -Math.PI / 2 + 0.5 + i * 0.1)
                .stroke(primary, 1.0, 0.3 - i * 0.06)
        }
    }

    /** 75 `staff-wave`：五条随 bleed 起伏的谱线加几颗自由音符。 */
    private fun drawStaffWave(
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
            val y0 = -radius * 0.16 + line * radius * 0.08
            val lift = (if (line % 2 == 0) 1 else -1) * radius * 0.05
            target.moveTo(-bleed.x, y0)
                .bezierCurveTo(-radius * 0.3, y0 + lift, radius * 0.3, y0 - lift, bleed.x, y0)
                .stroke(primary, 1.0, 0.3 + (if (line == 2) 0.15 else 0.0))
        }
        for (i in 0 until 4) {
            val x = -radius * 0.45 + i * radius * 0.3 + (SonnetMgSupport.hash01(seed, i, 439L) - 0.5) * radius * 0.08
            val y = -radius * 0.16 + Math.floor(SonnetMgSupport.hash01(seed, i, 443L) * 5) * radius * 0.08
            target.circle(x, y, radius * 0.032).fill(if (i % 2 == 0) secondary else primary, 0.85)
            target.moveTo(x + radius * 0.032, y).lineTo(x + radius * 0.032, y - radius * 0.14)
                .stroke(if (i % 2 == 0) secondary else primary, 1.5, 0.6)
        }
    }

    // ------------------------------------------------------------------ 手工

    /** 76 `origami-crane`：折纸鹤线稿，含两处轻填充的折面。 */
    private fun drawOrigamiCrane(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val s = radius * 0.34
        // 身体菱形。
        target.moveTo(0.0, -s * 0.3).lineTo(direction * s * 0.5, 0.0).lineTo(0.0, s * 0.35).lineTo(-direction * s * 0.5, 0.0)
            .lineTo(0.0, -s * 0.3)
            .stroke(primary, 2.0, 0.6)
        // 抬起的翅膀。
        target.moveTo(0.0, -s * 0.3).lineTo(-direction * s * 0.15, -s * 0.95).lineTo(direction * s * 0.28, -s * 0.1)
            .stroke(primary, 1.5, 0.5)
        target.moveTo(0.0, -s * 0.3).lineTo(-direction * s * 0.15, -s * 0.95).lineTo(-direction * s * 0.42, s * 0.02)
            .fill(primary, 0.07)
        // 颈 + 头。
        target.moveTo(direction * s * 0.5, 0.0)
            .lineTo(direction * s * 0.78, -s * 0.62)
            .lineTo(direction * s * 0.98, -s * 0.5)
            .stroke(secondary, 1.5, 0.6)
        // 尾。
        target.moveTo(-direction * s * 0.5, 0.0).lineTo(-direction * s * 0.85, -s * 0.5)
            .stroke(primary, 1.5, 0.5)
        // 折痕。
        target.moveTo(0.0, -s * 0.3).lineTo(0.0, s * 0.35).stroke(secondary, 1.0, 0.3)
        target.moveTo(-direction * s * 0.5, 0.0).lineTo(direction * s * 0.5, 0.0)
            .stroke(secondary, 1.0, 0.3)
    }

    /** 77 `paper-plane-trail`：纸飞机与它身后分段回环的尾迹。 */
    private fun drawPaperPlaneTrail(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val px = radius * 0.4 * direction
        val py = -radius * 0.28
        val s = radius * 0.16
        // 飞机：两个折叠三角。
        target.moveTo(px + direction * s, py).lineTo(px - direction * s * 0.8, py - s * 0.55).lineTo(px - direction * s * 0.35, py)
            .lineTo(px + direction * s, py)
            .stroke(primary, 2.0, 0.65)
        target.moveTo(px + direction * s, py).lineTo(px - direction * s * 0.35, py).lineTo(px - direction * s * 0.8, py + s * 0.4)
            .stroke(secondary, 1.5, 0.5)
        // 尾迹：三段刻意留缺口的弧。
        for (seg in 0 until 3) {
            val start = Math.PI * (0.1 + seg * 0.55)
            target.arc(px - direction * radius * 0.35, py + radius * 0.3, radius * (0.34 + seg * 0.06), start, start + Math.PI * 0.4)
                .stroke(if (seg == 1) secondary else primary, 1.5, 0.45 - seg * 0.08)
        }
    }

    /** 78 `weave-band`：竖条靠缺口压在两条横带之上，做出上下交织。 */
    private fun drawWeaveBand(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val bandY = listOf(-radius * 0.12, radius * 0.12)
        val strips = 7
        // 先画横带（在下），每个隔一个交叉点断开。
        bandY.forEachIndexed { row, y ->
            for (i in 0 until strips) {
                val x0 = -radius * 0.63 + i * radius * 0.18
                if ((i + row) % 2 == 0) {
                    target.moveTo(x0 + radius * 0.02, y).lineTo(x0 + radius * 0.16, y)
                        .stroke(if (row == 0) primary else secondary, 5.0, 0.4)
                } else {
                    target.moveTo(x0 - radius * 0.05, y).lineTo(x0 + radius * 0.02, y)
                        .stroke(if (row == 0) primary else secondary, 5.0, 0.4)
                    target.moveTo(x0 + radius * 0.16, y).lineTo(x0 + radius * 0.23, y)
                        .stroke(if (row == 0) primary else secondary, 5.0, 0.4)
                }
            }
        }
        // 竖条压在留出缺口的交叉点上。
        for (i in 0 until strips) {
            val x = -radius * 0.54 + i * radius * 0.18
            val overRow = i % 2
            val y = bandY[overRow]
            target.moveTo(x, y - radius * 0.05).lineTo(x, y + radius * 0.05)
                .stroke(primary, 6.0, 0.6)
            target.moveTo(x, bandY[1 - overRow] - radius * 0.03).lineTo(x, bandY[1 - overRow] + radius * 0.03)
                .stroke(secondary, 2.0, 0.3)
        }
    }

    /** 79 `knot-loop`：8 字结，分段绘制、交叉处留缺口。 */
    private fun drawKnotLoop(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val s = radius * 0.34
        // 左环：在右环压过处断开。
        target.moveTo(0.0, 0.0)
        target.bezierCurveTo(-s * 0.9, -s * 0.9, -s * 1.5, -s * 0.2, -s * 0.8, s * 0.28)
        target.stroke(primary, 3.0, 0.6)
        target.moveTo(-s * 0.62, s * 0.34)
        target.bezierCurveTo(-s * 0.3, s * 0.44, -s * 0.12, s * 0.2, 0.0, 0.0)
        target.stroke(primary, 3.0, 0.6)
        // 右环：在左环压过处断开。
        target.moveTo(s * 0.12, -s * 0.08)
        target.bezierCurveTo(s * 0.6, -s * 0.6, s * 1.4, -s * 0.3, s * 0.9, s * 0.2)
        target.stroke(secondary, 3.0, 0.6)
        target.moveTo(s * 0.72, s * 0.26)
        target.bezierCurveTo(s * 0.4, s * 0.4, s * 0.05, s * 0.14, -s * 0.06, s * 0.04)
        target.stroke(secondary, 3.0, 0.6)
        // 飘出去的线头。
        target.moveTo(0.0, 0.0).bezierCurveTo(-s * 0.2, s * 0.5, -s * 0.4, s * 0.8, -s * 0.3, s * 1.1)
            .stroke(primary, 2.0, 0.4)
        target.moveTo(s * 0.06, -s * 0.02).bezierCurveTo(s * 0.3, -s * 0.5, s * 0.5, -s * 0.8, s * 0.42, -s * 1.05)
            .stroke(secondary, 2.0, 0.4)
    }

    /** 80 `stitch-sampler`：向两端淡出的十字绣排。 */
    private fun drawStitchSampler(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        fun stitch(x: Double, y: Double, size: Double, color: Color, alpha: Double) {
            target.moveTo(x - size, y - size).lineTo(x + size, y + size).stroke(color, 1.5, alpha)
            target.moveTo(x + size, y - size).lineTo(x - size, y + size).stroke(color, 1.5, alpha)
        }
        for (row in 0 until 4) {
            val y = -radius * 0.36 + row * radius * 0.24
            val count = 7 - Math.abs(row - 1.5)
            var i = 0
            while (i < count) {
                val x = (i - (count - 1) / 2) * radius * 0.16 + (row % 2) * radius * 0.08
                val edgeFade = 1 - Math.abs(i - (count - 1) / 2) / (count / 2 + 0.5)
                stitch(x, y, 4.0 + (row % 2), if ((i + row) % 3 == 0) secondary else primary, 0.25 + edgeFade * 0.4)
                i += 1
            }
        }
    }

    /** 81 `folded-fan`：从轴枢展开的扇骨、双护弧，顶部开放。 */
    private fun drawFoldedFan(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val pivotY = radius * 0.42
        val ribs = 11
        val spread = Math.PI * 0.9
        for (i in 0 until ribs) {
            val angle = -Math.PI / 2 - spread / 2 + (i.toDouble() / (ribs - 1)) * spread
            val len = radius * (0.5 + Math.sin((i.toDouble() / (ribs - 1)) * Math.PI) * 0.12)
            target.moveTo(0.0, pivotY)
                .lineTo(Math.cos(angle) * len, pivotY + Math.sin(angle) * len)
                .stroke(if (i % 2 == 0) primary else secondary, if (i == 5) 2.5 else 1.5, 0.5)
        }
        target.arc(0.0, pivotY, radius * 0.5, -Math.PI / 2 - spread / 2, -Math.PI / 2 + spread / 2)
            .stroke(primary, 2.0, 0.45)
        target.arc(0.0, pivotY, radius * 0.58, -Math.PI / 2 - spread / 2 + 0.06, -Math.PI / 2 + spread / 2 - 0.06)
            .stroke(secondary, 1.0, 0.3)
        target.circle(0.0, pivotY, radius * 0.03).fill(secondary, 0.8)
    }

    /** 82 `ribbon-curl`：采样螺旋的卷曲礼带 + 一条平行回声描边。 */
    private fun drawRibbonCurl(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val cx = radius * 0.15 * (if (seed % 2L == 0L) 1.0 else -1.0)
        val start = SonnetMgSupport.hash01(seed, 0, 449L) * TAU
        for (echo in 0..1) {
            val offset = echo * radius * 0.035
            target.moveTo(cx + Math.cos(start) * radius * 0.06, -radius * 0.1 + Math.sin(start) * radius * 0.06 + offset)
            val steps = 64
            for (i in 1..steps) {
                val t = i.toDouble() / steps
                val angle = start + t * TAU * 2.4
                val r = radius * (0.06 + t * 0.42)
                target.lineTo(cx + Math.cos(angle) * r, -radius * 0.1 + Math.sin(angle) * r * 0.8 + offset)
            }
            target.stroke(if (echo == 0) primary else secondary, if (echo == 0) 3.0 else 1.0, if (echo == 0) 0.55 else 0.3)
        }
        // 线头向上翘。
        val endAngle = start + TAU * 2.4
        val ex = cx + Math.cos(endAngle) * radius * 0.48
        val ey = -radius * 0.1 + Math.sin(endAngle) * radius * 0.38
        target.moveTo(ex, ey).quadraticCurveTo(ex + radius * 0.1, ey - radius * 0.12, ex + radius * 0.16, ey - radius * 0.04)
            .stroke(primary, 2.0, 0.5)
    }

    /** 83 `patchwork-trio`：三个交叠的拼布三角，内侧条纹按轮廓手工算。 */
    private fun drawPatchworkTrio(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val configs = listOf(
            PatchSpec(-radius * 0.22, -radius * 0.05, radius * 0.3, true),
            PatchSpec(radius * 0.18, -radius * 0.12, radius * 0.24, false),
            PatchSpec(radius * 0.05, radius * 0.2, radius * 0.2, true),
        )
        configs.forEachIndexed { index, cfg ->
            val (x, y, s, up) = cfg
            val topY = if (up) y - s * 0.6 else y
            val baseY = if (up) y + s * 0.4 else y + s
            target.moveTo(x, topY).lineTo(x + s * 0.55, baseY).lineTo(x - s * 0.55, baseY).lineTo(x, topY)
                .stroke(if (index == 1) secondary else primary, 2.0, 0.55)
            // 内侧条纹直接算在轮廓内 — 不需要遮罩。
            for (stripe in 1..3) {
                val t = stripe / 4.0
                val sy = topY + (baseY - topY) * t
                val half = s * 0.55 * (if (up) t else 1 - t)
                target.moveTo(x - half, sy).lineTo(x + half, sy)
                    .stroke(if (index == 1) primary else secondary, 1.0, 0.35)
            }
        }
    }

    /** 84 `dreamcatcher`：圆环、向偏心轴心收拢的辐网与垂下的羽毛。 */
    private fun drawDreamcatcher(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val ringR = radius * 0.32
        val cy = -radius * 0.12
        target.circle(0.0, cy, ringR).stroke(primary, 2.0, 0.6)
        val hubX = radius * 0.05
        val hubY = cy - radius * 0.03
        for (i in 0 until 8) {
            val angle = (i / 8.0) * TAU + 0.2
            val rimX = Math.cos(angle) * ringR * 0.92
            val rimY = cy + Math.sin(angle) * ringR * 0.92
            target.moveTo(rimX, rimY).lineTo(hubX, hubY)
                .stroke(if (i % 2 == 0) primary else secondary, 1.0, 0.4)
        }
        target.circle(hubX, hubY, radius * 0.035).stroke(secondary, 1.5, 0.6)
        // 三条垂绳带羽枝；底端保持开放。
        for (i in -1..1) {
            val sx = i * ringR * 0.55
            val topY = cy + Math.sqrt(Math.max(0.0, ringR * ringR - sx * sx))
            val len = radius * (0.22 + (1 - Math.abs(i)) * 0.12 + SonnetMgSupport.hash01(seed, i + 1, 457L) * 0.06)
            target.moveTo(sx, topY).lineTo(sx, topY + len).stroke(primary, 1.0, 0.45)
            val featherY = topY + len
            target.moveTo(sx, featherY).lineTo(sx, featherY + radius * 0.12)
                .stroke(secondary, 1.5, 0.55)
            for (barb in 1..3) {
                val by = featherY + barb * radius * 0.03
                val bl = radius * 0.04 * (1 - barb * 0.18)
                target.moveTo(sx, by).lineTo(sx - bl, by + radius * 0.02)
                    .stroke(secondary, 1.0, 0.4)
                target.moveTo(sx, by).lineTo(sx + bl, by + radius * 0.02)
                    .stroke(secondary, 1.0, 0.4)
            }
        }
    }

    /** 85 `tassel-drop`：短横杆下垂的错落流苏线，末端带珠。 */
    private fun drawTasselDrop(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val barY = -radius * 0.4
        target.moveTo(-radius * 0.3, barY).lineTo(radius * 0.3, barY)
            .stroke(primary, 2.0, 0.4)
        val threads = 7
        for (i in 0 until threads) {
            val x = -radius * 0.27 + i * radius * 0.09
            val len = radius * (0.3 + SonnetMgSupport.hash01(seed, i, 461L) * 0.35)
            val sway = (SonnetMgSupport.hash01(seed, i, 463L) - 0.5) * radius * 0.08
            target.moveTo(x, barY)
                .quadraticCurveTo(x + sway, barY + len * 0.6, x + sway * 0.6, barY + len)
                .stroke(if (i % 2 == 0) primary else secondary, 1.5, 0.45)
            target.circle(x + sway * 0.6, barY + len + 3.0, 2.5)
                .fill(if (i % 3 == 0) secondary else primary, 0.6)
        }
    }

    // ------------------------------------------------------------------ 动能 / 技术

    /** 86 `pendulum-wave`：沿弧线错相排开的摆杆与摆球。 */
    private fun drawPendulumWave(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val pivotY = -radius * 0.42
        val bobs = 9
        for (i in 0 until bobs) {
            val x = -radius * 0.5 + (i.toDouble() / (bobs - 1)) * radius
            val len = radius * (0.4 + i * 0.035)
            val swing = Math.sin(i * 0.9 + seed * 0.07) * 0.35
            val bx = x + Math.sin(swing) * len
            val by = pivotY + Math.cos(swing) * len
            target.moveTo(x, pivotY).lineTo(bx, by)
                .stroke(primary, 1.0, 0.4)
            target.circle(bx, by, 3.5 + (i % 3))
                .fill(if (i % 2 == 0) secondary else primary, 0.7)
        }
        target.moveTo(-radius * 0.58, pivotY).lineTo(radius * 0.58, pivotY)
            .stroke(primary, 2.0, 0.35)
    }

    /** 87 `domino-arc`：沿弧线逐一倾倒的骨牌，每块再转一格。 */
    private fun drawDominoArc(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val count = 10
        val arcR = radius * 0.55
        for (i in 0 until count) {
            val angle = Math.PI * 1.15 + (i.toDouble() / (count - 1)) * Math.PI * 0.7
            val bx = Math.cos(angle) * arcR
            val by = Math.sin(angle) * arcR + radius * 0.5
            val tilt = (i.toDouble() / (count - 1)) * 1.1 * (if (seed % 2L == 0L) 1.0 else -1.0)
            val w = radius * 0.035
            val h = radius * 0.14
            val cos = Math.cos(tilt)
            val sin = Math.sin(tilt)
            val corner = { cx: Double, cy: Double ->
                Pair(bx + cx * cos - cy * sin, by + cx * sin + cy * cos)
            }
            val (x1, y1) = corner(-w, 0.0)
            val (x2, y2) = corner(w, 0.0)
            val (x3, y3) = corner(w, -h * 2)
            val (x4, y4) = corner(-w, -h * 2)
            target.moveTo(x1, y1).lineTo(x2, y2).lineTo(x3, y3).lineTo(x4, y4).lineTo(x1, y1)
                .stroke(if (i % 3 == 0) secondary else primary, 1.5, 0.55)
        }
    }

    /** 88 `gear-cluster`：三只啮合的齿轮，由圆环与径向齿构成。 */
    private fun drawGearCluster(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val gears = listOf(
            GearSpec(0.0, 0.0, radius * 0.26, 10),
            GearSpec(radius * 0.42, -radius * 0.2, radius * 0.16, 8),
            GearSpec(-radius * 0.4, radius * 0.22, radius * 0.13, 7),
        )
        gears.forEachIndexed { gi, gear ->
            val color = if (gi == 1) secondary else primary
            target.circle(gear.x, gear.y, gear.r).stroke(color, 2.0, 0.55)
            target.circle(gear.x, gear.y, gear.r * 0.3).stroke(color, 1.5, 0.45)
            val offset = SonnetMgSupport.hash01(seed, gi, 467L) * TAU
            for (t in 0 until gear.teeth) {
                val angle = offset + (t.toDouble() / gear.teeth) * TAU
                target.moveTo(gear.x + Math.cos(angle) * gear.r, gear.y + Math.sin(angle) * gear.r)
                    .lineTo(gear.x + Math.cos(angle) * gear.r * 1.18, gear.y + Math.sin(angle) * gear.r * 1.18)
                    .stroke(color, 3.0, 0.5)
            }
        }
    }

    /** 89 `circuit-delta`：带 45° 折弯与节点焊盘的走线，不画板框。 */
    private fun drawCircuitDelta(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val lanes = 4
        for (lane in 0 until lanes) {
            val y = -radius * 0.36 + lane * radius * 0.24
            val bendX = -radius * 0.3 + SonnetMgSupport.hash01(seed, lane, 479L) * radius * 0.6
            val drop = (if (lane % 2 == 0) 1 else -1) * radius * 0.08
            target.moveTo(-bleed.x, y)
                .lineTo(bendX - Math.abs(drop), y)
                .lineTo(bendX, y + drop)
                .lineTo(bleed.x, y + drop)
                .stroke(if (lane == 1) secondary else primary, 1.5, 0.45)
            target.circle(bendX, y + drop, 3.0).fill(secondary, 0.7)
            target.circle(-bleed.x * 0.55, y, 2.5).stroke(primary, 1.0, 0.5)
        }
    }

    /** 90 `signal-tower`：信号塔桅杆 + 两侧放射的波弧。 */
    private fun drawSignalTower(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val baseY = radius * 0.45
        val topY = -radius * 0.3
        target.moveTo(-radius * 0.12, baseY).lineTo(0.0, topY).lineTo(radius * 0.12, baseY)
            .stroke(primary, 2.0, 0.6)
        for (brace in 1..3) {
            val y = baseY - (baseY - topY) * (brace / 4.0)
            val half = radius * 0.12 * (1 - brace / 4.5)
            target.moveTo(-half, y).lineTo(half, y - radius * 0.06)
                .stroke(primary, 1.0, 0.4)
        }
        target.circle(0.0, topY, radius * 0.03).fill(secondary, 0.9)
        for (side in -1..1 step 2) {
            for (ring in 0 until 3) {
                val r = radius * (0.12 + ring * 0.13)
                target.arc(
                    0.0,
                    topY,
                    r,
                    if (side < 0) Math.PI * 0.75 else -Math.PI * 0.25,
                    if (side < 0) Math.PI * 1.25 else Math.PI * 0.25,
                ).stroke(if (ring == 1) secondary else primary, 1.5, 0.45 - ring * 0.1)
            }
        }
    }

    /** 91 `spiral-stair`：错落上升的螺旋楼梯，踏面与踢面各成折线。 */
    private fun drawSpiralStair(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val steps = 12
        val startAngle = SonnetMgSupport.hash01(seed, 0, 487L) * TAU
        for (i in 0 until steps) {
            val angle = startAngle + i * 0.42
            val r = radius * (0.14 + i * 0.04)
            val x = Math.cos(angle) * r
            val y = radius * 0.4 - i * radius * 0.055
            val tread = radius * 0.09
            target.moveTo(x, y)
                .lineTo(x + Math.cos(angle) * tread, y + Math.sin(angle) * tread * 0.4)
                .stroke(if (i % 3 == 0) secondary else primary, 2.0, 0.55)
            target.moveTo(x + Math.cos(angle) * tread, y + Math.sin(angle) * tread * 0.4)
                .lineTo(
                    x + Math.cos(angle) * tread,
                    y + Math.sin(angle) * tread * 0.4 - radius * 0.055,
                )
                .stroke(primary, 1.0, 0.35)
        }
        // 中轴，顶部开放。
        target.moveTo(0.0, radius * 0.45).lineTo(0.0, -radius * 0.35)
            .stroke(primary, 2.0, 0.3)
    }

    /** 92 `waterfall-lines`：错落长度的垂落水流与下方水花弧。 */
    private fun drawWaterfallLines(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val streams = 9
        for (i in 0 until streams) {
            val x = -radius * 0.5 + (i.toDouble() / (streams - 1)) * radius +
                (SonnetMgSupport.hash01(seed, i, 491L) - 0.5) * radius * 0.05
            val topY = -radius * 0.6 + SonnetMgSupport.hash01(seed, i, 499L) * radius * 0.15
            val len = radius * (0.55 + SonnetMgSupport.hash01(seed, i, 503L) * 0.35)
            target.moveTo(x, topY).lineTo(x, topY + len)
                .stroke(
                    if (i % 3 == 0) secondary else primary,
                    if (i % 3 == 0) 2.0 else 1.0,
                    0.4 + (i % 3) * 0.08,
                )
        }
        for (i in 0 until 5) {
            val x = -radius * 0.4 + i * radius * 0.2
            target.arc(x, radius * 0.5, radius * 0.07, Math.PI, TAU)
                .stroke(secondary, 1.0, 0.4)
        }
    }

    /** 93 `pinwheel`：四叶风车，弯曲的叶片绕轴心。 */
    private fun drawPinwheel(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val hubR = radius * 0.05
        for (blade in 0 until 4) {
            val angle = (blade / 4.0) * TAU + SonnetMgSupport.hash01(seed, 0, 509L) * 0.5
            val tipR = radius * 0.5
            val tx = Math.cos(angle) * tipR
            val ty = Math.sin(angle) * tipR
            val edgeAngle = angle + 0.7
            target.moveTo(Math.cos(angle) * hubR, Math.sin(angle) * hubR)
                .quadraticCurveTo(
                    Math.cos(edgeAngle) * tipR * 0.55, Math.sin(edgeAngle) * tipR * 0.55,
                    tx, ty,
                )
                .stroke(if (blade % 2 == 0) primary else secondary, 2.0, 0.55)
            target.moveTo(tx, ty)
                .lineTo(Math.cos(angle + 0.45) * tipR * 0.62, Math.sin(angle + 0.45) * tipR * 0.62)
                .stroke(if (blade % 2 == 0) primary else secondary, 1.5, 0.4)
        }
        target.circle(0.0, 0.0, hubR).fill(secondary, 0.8)
        target.circle(0.0, 0.0, radius * 0.56).stroke(primary, 1.0, 0.15)
    }

    /** 94 `ripple-drop`：落下的水滴与断开的水纹弧 — 不碰画面边缘。 */
    private fun drawRippleDrop(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val dx = (SonnetMgSupport.hash01(seed, 0, 521L) - 0.5) * radius * 0.2
        // 水滴。
        target.moveTo(dx, -radius * 0.52)
        target.bezierCurveTo(dx + radius * 0.07, -radius * 0.36, dx + radius * 0.06, -radius * 0.3, dx, -radius * 0.27)
        target.bezierCurveTo(dx - radius * 0.06, -radius * 0.3, dx - radius * 0.07, -radius * 0.36, dx, -radius * 0.52)
        target.stroke(secondary, 2.0, 0.65)
        // 断续水纹：交替位置留缺口。
        for (ring in 0 until 4) {
            val r = radius * (0.14 + ring * 0.13)
            val y = radius * 0.25
            val gapAt = SonnetMgSupport.hash01(seed, ring, 523L) * TAU
            target.arc(dx, y, r, gapAt, gapAt + TAU * 0.72)
                .stroke(if (ring % 2 == 0) primary else secondary, if (ring == 0) 2.0 else 1.0, 0.5 - ring * 0.09)
        }
        // 撞击水冠。
        target.moveTo(dx - radius * 0.05, radius * 0.2).lineTo(dx - radius * 0.02, radius * 0.12)
            .stroke(primary, 1.5, 0.5)
        target.moveTo(dx + radius * 0.05, radius * 0.2).lineTo(dx + radius * 0.02, radius * 0.12)
            .stroke(primary, 1.5, 0.5)
    }

    /** 95 `suspension-bridge`：下垂主缆、两座塔与开放的桥面线。 */
    private fun drawSuspensionBridge(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val deckY = radius * 0.3
        val towerX = radius * 0.34
        val towerTop = -radius * 0.28
        target.moveTo(-bleed.x, deckY).lineTo(bleed.x, deckY)
            .stroke(primary, 2.0, 0.5)
        for (side in listOf(-1, 1)) {
            val x = side * towerX
            target.moveTo(x - radius * 0.03, deckY).lineTo(x - radius * 0.03, towerTop)
                .stroke(primary, 2.0, 0.55)
            target.moveTo(x + radius * 0.03, deckY).lineTo(x + radius * 0.03, towerTop)
                .stroke(primary, 2.0, 0.55)
            target.moveTo(x - radius * 0.04, towerTop + radius * 0.08).lineTo(x + radius * 0.04, towerTop + radius * 0.08)
                .stroke(secondary, 1.5, 0.45)
        }
        // 主缆：三段二次曲线，两端越过画布。
        target.moveTo(-bleed.x, deckY - radius * 0.1)
            .quadraticCurveTo(-towerX, towerTop - radius * 0.06, -towerX, towerTop)
            .stroke(secondary, 1.5, 0.5)
        target.moveTo(-towerX, towerTop)
            .quadraticCurveTo(0.0, deckY - radius * 0.04, towerX, towerTop)
            .stroke(secondary, 1.5, 0.5)
        target.moveTo(towerX, towerTop)
            .quadraticCurveTo(bleed.x, deckY - radius * 0.1, bleed.x, deckY - radius * 0.06)
            .stroke(secondary, 1.5, 0.5)
        // 中央跨的吊索。
        for (i in 1 until 7) {
            val t = i / 7.0
            val x = -towerX + t * towerX * 2
            val cableY = (1 - t) * (1 - t) * towerTop +
                2 * (1 - t) * t * (deckY - radius * 0.04) + t * t * towerTop
            target.moveTo(x, cableY).lineTo(x, deckY)
                .stroke(primary, 1.0, 0.35)
        }
    }

    /** 96 `field-lines`：穿过两极的磁力线环，上下镜像。 */
    private fun drawFieldLines(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        val poleGap = radius * 0.2
        for (loop in 0 until 4) {
            val bulge = radius * (0.2 + loop * 0.16)
            for (mirror in listOf(-1, 1)) {
                target.moveTo(0.0, -poleGap)
                target.bezierCurveTo(
                    mirror * bulge, -poleGap - radius * 0.1,
                    mirror * bulge, poleGap + radius * 0.1,
                    0.0, poleGap,
                )
                target.stroke(if (loop % 2 == 0) primary else secondary, if (loop == 0) 2.0 else 1.0, 0.5 - loop * 0.08)
            }
        }
        target.circle(0.0, -poleGap, radius * 0.04).fill(secondary, 0.85)
        target.circle(0.0, poleGap, radius * 0.04).fill(primary, 0.85)
        target.moveTo(-radius * 0.1, -poleGap).lineTo(radius * 0.1, -poleGap)
            .stroke(secondary, 1.5, 0.5)
        target.moveTo(-radius * 0.1, poleGap).lineTo(radius * 0.1, poleGap)
            .stroke(primary, 1.5, 0.5)
    }

    /** 97 `prism-beam`：一束入射线被棱镜散成扇形光谱。 */
    private fun drawPrismBeam(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        primary: Color,
        secondary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val s = radius * 0.24
        val topY = -s * 0.7
        val baseY = s * 0.55
        target.moveTo(0.0, topY).lineTo(s * 0.8, baseY).lineTo(-s * 0.8, baseY).lineTo(0.0, topY)
            .stroke(primary, 2.0, 0.6)
        target.moveTo(0.0, topY).lineTo(s * 0.8, baseY).lineTo(-s * 0.8, baseY).lineTo(0.0, topY)
            .fill(primary, 0.06)
        // 自左缘射入的光束。
        val entryX = -s * 0.35
        val entryY = s * 0.05
        target.moveTo(-bleed.x, entryY + radius * 0.12).lineTo(entryX, entryY)
            .stroke(secondary, 2.5, 0.6)
        // 向右缘散开的扇形。
        for (ray in 0 until 4) {
            val exitY = -radius * 0.1 + ray * radius * 0.09
            target.moveTo(s * 0.4, entryY - radius * 0.05)
                .lineTo(bleed.x, exitY)
                .stroke(if (ray == 1) secondary else primary, 1.5, 0.45 - ray * 0.05)
        }
    }

    /** 98 `echo-arcs`：在两面看不见的墙之间弹跳的回声弧，逐跳错位。 */
    private fun drawEchoArcs(
        target: SonnetGraphics,
        radius: Double,
        primary: Color,
        secondary: Color,
    ) {
        for (hop in 0 until 5) {
            val side = if (hop % 2 == 0) -1 else 1
            val cx = side * radius * 0.52
            val cy = -radius * 0.35 + hop * radius * 0.18
            val r = radius * (0.14 + hop * 0.045)
            target.arc(
                cx,
                cy,
                r,
                if (side < 0) -Math.PI / 2 else Math.PI / 2,
                if (side < 0) Math.PI / 2 else Math.PI * 1.5,
            ).stroke(if (hop % 2 == 0) primary else secondary, 2.0 - hop * 0.2, 0.55 - hop * 0.07)
            target.circle(cx + (if (side < 0) r else -r) * 0.4, cy + r * 0.6, 1.8)
                .fill(secondary, 0.5)
        }
    }

    /** 99 `kite-string`：菱形风筝、交叉骨、尾结与一根长自由线。 */
    private fun drawKiteString(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val kx = radius * 0.22 * (if (seed % 2L == 0L) 1.0 else -1.0)
        val ky = -radius * 0.3
        val kw = radius * 0.16
        val kh = radius * 0.22
        target.moveTo(kx, ky - kh).lineTo(kx + kw, ky).lineTo(kx, ky + kh).lineTo(kx - kw, ky).lineTo(kx, ky - kh)
            .stroke(primary, 2.0, 0.6)
        target.moveTo(kx, ky - kh).lineTo(kx, ky + kh).stroke(secondary, 1.0, 0.4)
        target.moveTo(kx - kw, ky).lineTo(kx + kw, ky).stroke(secondary, 1.0, 0.4)
        target.moveTo(kx, ky - kh).lineTo(kx + kw, ky).lineTo(kx, ky + kh).lineTo(kx - kw, ky).lineTo(kx, ky - kh)
            .fill(primary, 0.06)
        // 带垂度采样的线；尾结是各自独立的命令，好让线保持一整笔（一次成长）。
        val bows = ArrayList<Pair<Double, Double>>()
        target.moveTo(kx, ky + kh)
        val stringSteps = 24
        for (i in 1..stringSteps) {
            val t = i.toDouble() / stringSteps
            val x = kx - t * radius * 0.5 + Math.sin(t * Math.PI * 2.2) * radius * 0.08
            val y = ky + kh + t * radius * 0.6
            target.lineTo(x, y)
            if (i == 7 || i == 13 || i == 19) bows += x to y
        }
        target.stroke(primary, 1.5, 0.5)
        bows.forEach { (x, y) ->
            val bowS = radius * 0.035
            target.moveTo(x, y).lineTo(x - bowS, y - bowS).lineTo(x, y - bowS * 0.3).lineTo(x + bowS, y - bowS)
                .lineTo(x, y)
                .stroke(secondary, 1.0, 0.55)
        }
    }

    // ------------------------------------------------------------------ 小结构

    /** 83 号拼布三角的版面参数。 */
    private data class PatchSpec(val x: Double, val y: Double, val s: Double, val up: Boolean)

    /** 88 号齿轮的版面参数。 */
    private data class GearSpec(val x: Double, val y: Double, val r: Double, val teeth: Int)
}
