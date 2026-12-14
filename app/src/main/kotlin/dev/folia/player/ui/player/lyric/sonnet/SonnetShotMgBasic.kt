package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 上游 `sonnetShotMg.ts` 的 MG 几何变体 0..17 与 `sonnetAdditionalShotMg.ts` 的 18..23。
 *
 * 只记录几何命令，不处理外层旋转、固定几何或装饰层；坐标与数值逐项沿用上游。
 */
internal object SonnetShotMgBasic {
    const val VARIANT_START = 0
    const val VARIANT_END = 23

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
            0 -> drawGeo0(target, radius, primary)
            1 -> drawGeo1(target, radius, primary)
            2 -> drawGeo2(target, radius, primary)
            3 -> drawGeo3(target, radius, seed, primary)
            4 -> drawGeo4(target, radius, primary)
            5 -> drawGeo5(target, radius, primary)
            6 -> drawGeo6(target, radius, width, height, seed, primary)
            7 -> drawGeo7(target, radius, seed, primary)
            8 -> drawGeo8(target, radius, primary)
            9 -> drawGeo9(target, radius, primary)
            10 -> drawGeo10(target, radius, seed, primary)
            11 -> drawGeo11(target, radius, primary)
            12 -> drawGeo12(target, radius, primary)
            13 -> drawGeo13(target, radius, primary, secondary)
            14 -> drawGeo14(target, radius, seed, primary)
            15 -> drawGeo15(target, radius, seed, primary)
            16 -> drawGeo16(target, radius, seed, primary)
            17 -> drawGeo17(target, radius, seed, primary)
            18 -> drawContourAtlas(target, radius, seed, primary, secondary)
            19 -> drawRadialWave(target, radius, seed, primary, secondary)
            20 -> drawTransitBlueprint(target, radius, width, height, seed, primary, secondary)
            21 -> drawChronograph(target, radius, seed, primary, secondary)
            22 -> drawFoldedRibbons(target, radius, width, height, seed, primary, secondary)
            23 -> drawHalftonePoster(target, radius, width, height, seed, primary, secondary)
        }
        return target
    }

    // Variant 0: Huge circular frame with sunburst
    private fun drawGeo0(target: SonnetGraphics, radius: Double, primary: Color) {
        target.circle(0.0, 0.0, radius * 0.6).stroke(primary, 6.0, 0.8)
        target.circle(0.0, 0.0, radius * 0.58).stroke(primary, 2.0, 0.4)
        for (i in 0 until 32) {
            val angle = (i / 32.0) * PI * 2
            val r1 = radius * (0.3 + (i % 3) * 0.05)
            val r2 = radius * 0.55
            target.moveTo(cos(angle) * r1, sin(angle) * r1)
                .lineTo(cos(angle) * r2, sin(angle) * r2)
                .stroke(primary, 1.0, 0.2 + (i % 2) * 0.1)
        }
    }

    // Variant 1: Nested Diamonds
    private fun drawGeo1(target: SonnetGraphics, radius: Double, primary: Color) {
        val r = radius * 0.7
        target.moveTo(0.0, -r).lineTo(r, 0.0).lineTo(0.0, r).lineTo(-r, 0.0).lineTo(0.0, -r)
            .stroke(primary, 6.0, 0.8)
        target.moveTo(0.0, -r * 0.96).lineTo(r * 0.96, 0.0).lineTo(0.0, r * 0.96).lineTo(-r * 0.96, 0.0)
            .lineTo(0.0, -r * 0.96).stroke(primary, 2.0, 0.4)
        target.moveTo(0.0, -r * 0.4).lineTo(r * 0.4, 0.0).lineTo(0.0, r * 0.4).lineTo(-r * 0.4, 0.0)
            .lineTo(0.0, -r * 0.4).stroke(primary, 1.0, 0.6)
        target.moveTo(-r, 0.0).lineTo(r, 0.0).stroke(primary, 1.0, 0.3)
        target.moveTo(0.0, -r).lineTo(0.0, r).stroke(primary, 1.0, 0.3)
    }

    // Variant 2: Tech Hexagon Grid
    private fun drawGeo2(target: SonnetGraphics, radius: Double, primary: Color) {
        fun drawHex(x: Double, y: Double, r: Double, w: Double, a: Double) {
            target.moveTo(x + r * sin(0.0), y - r * cos(0.0))
            for (j in 1..6) target.lineTo(x + r * sin(j * PI / 3), y - r * cos(j * PI / 3))
            target.stroke(primary, w, a)
        }
        drawHex(0.0, 0.0, radius * 0.6, 6.0, 0.8)
        drawHex(0.0, 0.0, radius * 0.57, 2.0, 0.4)
        drawHex(0.0, 0.0, radius * 0.25, 1.0, 0.5)
        // Draw connecting spokes
        for (j in 0 until 6) {
            val angle = j * PI / 3 - PI / 6
            target.moveTo(cos(angle) * radius * 0.25, sin(angle) * radius * 0.25)
                .lineTo(cos(angle) * radius * 0.57, sin(angle) * radius * 0.57)
                .stroke(primary, 2.0, 0.4)
        }
    }

    // Variant 3: Organic Molecules
    private fun drawGeo3(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        val molVariant = SonnetMgSupport.moleculeVariant(seed)
        if (molVariant == 0) {
            // Sub-variant 0: Benzene Cluster
            val hexR = radius * 0.22
            fun drawBenzene(cx: Double, cy: Double, scale: Double, rotationOffset: Double = 0.0) {
                val r = hexR * scale
                target.moveTo(cx + r * sin(rotationOffset), cy - r * cos(rotationOffset))
                for (j in 1..6) {
                    target.lineTo(
                        cx + r * sin(j * PI / 3 + rotationOffset),
                        cy - r * cos(j * PI / 3 + rotationOffset),
                    )
                }
                target.stroke(primary, 3.0, 0.8)

                // Double bonds
                for (j in 0 until 6 step 2) {
                    val innerR = r * 0.82
                    target.moveTo(
                        cx + innerR * sin(j * PI / 3 + rotationOffset),
                        cy - innerR * cos(j * PI / 3 + rotationOffset),
                    ).lineTo(
                        cx + innerR * sin((j + 1) * PI / 3 + rotationOffset),
                        cy - innerR * cos((j + 1) * PI / 3 + rotationOffset),
                    ).stroke(primary, 2.0, 0.5)
                }
            }

            val rMain = hexR * 1.2
            drawBenzene(0.0, 0.0, 1.2) // Central ring

            // Right fused ring
            val dx = sin(PI / 3) * rMain * 2
            drawBenzene(dx, 0.0, 1.2)

            // Left-top fused ring
            val branchDist = sin(PI / 3) * rMain * 2
            drawBenzene(-sin(PI / 6) * branchDist, -cos(PI / 6) * branchDist, 1.2)

            // Connecting structural line
            target.moveTo(0.0, rMain)
                .lineTo(0.0, rMain + radius * 0.2)
                .lineTo(radius * 0.15, rMain + radius * 0.35)
                .stroke(primary, 2.0, 0.6)
        } else if (molVariant == 1) {
            // Sub-variant 1: Caffeine/Serotonin-like (Fused hexagon + pentagon + branches)
            val hexR = radius * 0.22
            target.moveTo(0.0, -hexR)
            for (j in 1..6) target.lineTo(hexR * sin(j * PI / 3), -hexR * cos(j * PI / 3))
            target.stroke(primary, 3.0, 0.8)

            target.moveTo(hexR * 0.8 * sin(PI / 3), -hexR * 0.8 * cos(PI / 3))
                .lineTo(hexR * 0.8 * sin(2 * PI / 3), -hexR * 0.8 * cos(2 * PI / 3))
                .stroke(primary, 2.0, 0.5)
            target.moveTo(hexR * 0.8 * sin(4 * PI / 3), -hexR * 0.8 * cos(4 * PI / 3))
                .lineTo(hexR * 0.8 * sin(5 * PI / 3), -hexR * 0.8 * cos(5 * PI / 3))
                .stroke(primary, 2.0, 0.5)

            val px1 = hexR * sqrt(3.0) / 2
            val py1 = -hexR / 2
            val px2 = hexR * sqrt(3.0) / 2
            val py2 = hexR / 2
            val pentTopX = px1 + hexR * 0.8
            val pentTopY = py1 - hexR * 0.1
            val pentMidX = px1 + hexR * 1.2
            val pentMidY = 0.0
            val pentBotX = px2 + hexR * 0.8
            val pentBotY = py2 + hexR * 0.1

            target.moveTo(px1, py1).lineTo(pentTopX, pentTopY).lineTo(pentMidX, pentMidY)
                .lineTo(pentBotX, pentBotY).lineTo(px2, py2).stroke(primary, 3.0, 0.8)

            fun drawBranch(sx: Double, sy: Double, angle: Double, len: Double, node: Boolean) {
                val ex = sx + cos(angle) * len
                val ey = sy + sin(angle) * len
                target.moveTo(sx, sy).lineTo(ex, ey).stroke(primary, 2.0, 0.6)
                if (node) target.circle(ex, ey, 6.0).stroke(primary, 2.0, 0.8)
            }

            drawBranch(0.0, -hexR, -PI / 2, radius * 0.15, true)
            drawBranch(-hexR * sqrt(3.0) / 2, hexR / 2, PI * 0.8, radius * 0.2, true)
            drawBranch(-hexR * sqrt(3.0) / 2, -hexR / 2, -PI * 0.8, radius * 0.15, false)
            drawBranch(pentMidX, pentMidY, 0.0, radius * 0.18, false)
            drawBranch(pentMidX + radius * 0.18, pentMidY, PI / 4, radius * 0.1, true)
        } else {
            // Sub-variant 2: Linear Polymer Chain (Zig-Zag backbone with functional groups)
            val segLen = radius * 0.18
            val steps = 7
            val startX = -segLen * (steps / 2.0) * cos(PI / 6)
            val pts = ArrayList<Pair<Double, Double>>()

            var cx = startX
            var cy = 0.0
            pts.add(cx to cy)
            for (i in 0 until steps) {
                cx += segLen * cos(PI / 6)
                cy = (if (i % 2 == 0) 1.0 else -1.0) * segLen * sin(PI / 6)
                pts.add(cx to cy)
            }

            target.moveTo(pts[0].first, pts[0].second)
            for (i in 1..steps) target.lineTo(pts[i].first, pts[i].second)
            target.stroke(primary, 3.0, 0.8)

            // Offset normal for double bond
            val nx = -sin(PI / 6) * 6
            val ny = cos(PI / 6) * 6
            target.moveTo(pts[1].first + nx, pts[1].second + ny)
                .lineTo(pts[2].first + nx, pts[2].second + ny)
                .stroke(primary, 2.0, 0.5)

            for (i in 1 until steps) {
                val angle = if (i % 2 == 0) PI / 2 else -PI / 2
                val bx = pts[i].first
                val by = pts[i].second + sin(angle) * segLen * 0.6
                target.moveTo(pts[i].first, pts[i].second).lineTo(bx, by).stroke(primary, 2.0, 0.5)
                if (i % 2 != 0) {
                    target.circle(bx, by, 5.0).stroke(primary, 2.0, 0.8)
                } else {
                    target.moveTo(bx, by).lineTo(bx + segLen * 0.5, by - segLen * 0.3)
                        .stroke(primary, 2.0, 0.5)
                }
            }
        }
    }

    // Variant 4: Atomic electron orbitals (intersecting ellipses)
    private fun drawGeo4(target: SonnetGraphics, radius: Double, primary: Color) {
        val ellR = radius * 0.7
        for (i in 0 until 3) {
            val angle = i * PI / 3
            val steps = 60
            for (j in 0..steps) {
                val t = j * PI * 2 / steps
                val ex = cos(t) * ellR
                val ey = sin(t) * ellR * 0.18
                val rx = ex * cos(angle) - ey * sin(angle)
                val ry = ex * sin(angle) + ey * cos(angle)
                if (j == 0) target.moveTo(rx, ry) else target.lineTo(rx, ry)
            }
            target.stroke(primary, 1.0, 0.3)
        }
        // Add a small nucleus core
        target.circle(0.0, 0.0, radius * 0.05).fill(primary, 0.8)
    }

    // Variant 5: Planet with Rings & Orbits
    private fun drawGeo5(target: SonnetGraphics, radius: Double, primary: Color) {
        val planetR = radius * 0.25
        // Planet body
        target.circle(0.0, 0.0, planetR).fill(primary, 0.15).stroke(primary, 2.0, 0.8)
        // Planet texture (some arcs)
        target.moveTo(-planetR * 0.7, -planetR * 0.5)
            .quadraticCurveTo(0.0, -planetR * 0.2, planetR * 0.7, -planetR * 0.5)
            .stroke(primary, 1.0, 0.4)
        target.moveTo(-planetR * 0.9, 0.0).quadraticCurveTo(0.0, planetR * 0.3, planetR * 0.9, 0.0)
            .stroke(primary, 1.0, 0.4)
        // Rings
        val ringRx = radius * 0.6
        val ringRy = radius * 0.15
        val angle = PI / 6 // 30 degrees tilt

        fun drawTiltedEllipse(rx: Double, ry: Double, w: Double, a: Double, segments: Int = 60) {
            for (j in 0..segments) {
                val t = j * PI * 2 / segments
                val ex = cos(t) * rx
                val ey = sin(t) * ry
                val rotX = ex * cos(angle) - ey * sin(angle)
                val rotY = ex * sin(angle) + ey * cos(angle)

                if (j == 0) target.moveTo(rotX, rotY) else target.lineTo(rotX, rotY)
            }
            target.stroke(primary, w, a)
        }

        drawTiltedEllipse(ringRx, ringRy, 4.0, 0.5)
        drawTiltedEllipse(ringRx * 1.1, ringRy * 1.15, 1.0, 0.3)
        drawTiltedEllipse(ringRx * 1.25, ringRy * 1.3, 2.0, 0.2)

        // Distant orbit path
        target.circle(0.0, 0.0, radius * 0.7).stroke(primary, 1.0, 0.2)
        target.circle(cos(PI / 4) * radius * 0.7, sin(PI / 4) * radius * 0.7, 8.0).fill(primary, 0.6)
    }

    // Variant 6: Abstract Wireframe Mountains (Cyberpunk grid landscape)
    private fun drawGeo6(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
    ) {
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val w = bleed.x * 1.08
        val h = radius * 0.8
        val baseY = radius * 0.2

        // Draw a sun/moon in background
        target.circle(0.0, baseY - h * 0.6, radius * 0.3).stroke(primary, 2.0, 0.4)
        for (i in 0 until 5) {
            target.moveTo(-bleed.x, baseY - h * 0.6 + i * 15)
                .lineTo(bleed.x, baseY - h * 0.6 + i * 15)
                .stroke(primary, 1.0, 0.3)
        }

        // Draw mountain peaks (layered polygons)
        val peaks = 7
        for (layer in 0 until 3) {
            val layerW = w * (1 + layer * 0.2)
            val layerH = h * (0.5 + layer * 0.25)
            target.moveTo(-layerW / 2, baseY)
            for (i in 1 until peaks) {
                val px = -layerW / 2 + (layerW / peaks) * i
                val py = baseY - layerH * (0.3 + 0.7 * abs(sin((seed + layer * 11 + i * 7).toDouble())))
                target.lineTo(px, py)
            }
            target.lineTo(layerW / 2, baseY)
            target.stroke(primary, 3.0 - layer, 0.6 - layer * 0.15)
        }

        // Base line
        target.moveTo(-w, baseY).lineTo(w, baseY).stroke(primary, 4.0, 0.8)

        // Grid floor
        for (i in 0 until 5) {
            val gridY = baseY + Math.pow(i.toDouble(), 1.5) * 12
            target.moveTo(-w, gridY).lineTo(w, gridY).stroke(primary, 1.0, 0.4 - i * 0.08)
        }

        // Perspective lines
        for (i in -4..4) {
            target.moveTo(i * radius * 0.2, baseY).lineTo(i * bleed.x * 0.32, bleed.y)
                .stroke(primary, 1.0, 0.3)
        }
    }

    // Variant 7: Radar / Concentric Target
    private fun drawGeo7(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        for (i in 1..6) {
            val r = radius * 0.15 * i
            target.circle(0.0, 0.0, r).stroke(primary, if (i % 2 == 0) 2.0 else 1.0, 0.2 + (i % 3) * 0.1)
        }
        // Crosshairs
        target.moveTo(-radius * 0.9, 0.0).lineTo(radius * 0.9, 0.0).stroke(primary, 1.0, 0.4)
        target.moveTo(0.0, -radius * 0.9).lineTo(0.0, radius * 0.9).stroke(primary, 1.0, 0.4)

        // Radar sweep arc
        target.moveTo(0.0, 0.0)
        target.arc(0.0, 0.0, radius * 0.75, 0.0, PI / 4)
        target.lineTo(0.0, 0.0)
        target.fill(primary, 0.1)
        target.stroke(primary, 2.0, 0.5)

        // Outer tick marks
        val rOuter = radius * 0.8
        for (i in 0 until 72) {
            val angle = (i / 72.0) * PI * 2
            val len = if (i % 18 == 0) 20.0 else if (i % 6 == 0) 10.0 else 5.0
            target.moveTo(cos(angle) * rOuter, sin(angle) * rOuter)
                .lineTo(cos(angle) * (rOuter + len), sin(angle) * (rOuter + len))
                .stroke(primary, 1.0, 0.4)
        }

        // Floating target lock
        val lockAngle = (seed % 360).toInt() * PI / 180
        val lockR = radius * 0.45
        val lx = cos(lockAngle) * lockR
        val ly = sin(lockAngle) * lockR
        target.rect(lx - 15, ly - 15, 30.0, 30.0).stroke(primary, 2.0, 0.8)
        target.moveTo(lx, ly - 20).lineTo(lx, ly + 20).stroke(primary, 1.0, 0.6)
        target.moveTo(lx - 20, ly).lineTo(lx + 20, ly).stroke(primary, 1.0, 0.6)
    }

    // Variant 8: Technical HUD Decorative Frame
    private fun drawGeo8(target: SonnetGraphics, radius: Double, primary: Color) {
        val fw = radius * 0.85
        val fh = radius * 0.65

        // Corner brackets
        val bracketSize = radius * 0.15
        fun drawBracket(cx: Double, cy: Double, sx: Double, sy: Double) {
            target.moveTo(cx - sx * bracketSize, cy)
                .lineTo(cx, cy)
                .lineTo(cx, cy - sy * bracketSize)
                .stroke(primary, 3.0, 0.7)
            // Inner accent
            target.moveTo(cx - sx * bracketSize * 0.8, cy - sy * 8.0)
                .lineTo(cx - sx * 8.0, cy - sy * 8.0)
                .lineTo(cx - sx * 8.0, cy - sy * bracketSize * 0.8)
                .stroke(primary, 1.0, 0.4)
        }
        drawBracket(-fw, -fh, -1.0, -1.0)
        drawBracket(fw, -fh, 1.0, -1.0)
        drawBracket(-fw, fh, -1.0, 1.0)
        drawBracket(fw, fh, 1.0, 1.0)

        // Rulers
        var i = -fw + 20
        while (i < fw - 20) {
            val tick = if (i % 60.0 == 0.0) 12.0 else 6.0
            target.moveTo(i, -fh).lineTo(i, -fh - tick).stroke(primary, 1.0, 0.5)
            target.moveTo(i, fh).lineTo(i, fh + tick).stroke(primary, 1.0, 0.5)
            i += 20
        }

        // Center target reticle
        target.circle(0.0, 0.0, radius * 0.1).stroke(primary, 2.0, 0.4)
        target.moveTo(-radius * 0.15, 0.0).lineTo(radius * 0.15, 0.0).stroke(primary, 1.0, 0.4)
        target.moveTo(0.0, -radius * 0.15).lineTo(0.0, radius * 0.15).stroke(primary, 1.0, 0.4)

        // Data blocks
        target.rect(-fw, -fh + 20, 10.0, 40.0).fill(primary, 0.5)
        target.rect(-fw, -fh + 65, 10.0, 15.0).fill(primary, 0.3)
        target.rect(fw - 10, fh - 60, 10.0, 40.0).fill(primary, 0.5)
    }

    // Variant 9: Isometric 3D Cubes
    private fun drawGeo9(target: SonnetGraphics, radius: Double, primary: Color) {
        fun drawCube(cx: Double, cy: Double, size: Double, alpha: Double) {
            val dy = size * 0.5 // Isometric projection roughly
            val dx = size * 0.866 // sqrt(3)/2

            // Top face
            target.moveTo(cx, cy - size)
                .lineTo(cx + dx, cy - dy)
                .lineTo(cx, cy)
                .lineTo(cx - dx, cy - dy)
                .lineTo(cx, cy - size)
                .fill(primary, alpha * 0.15)
                .stroke(primary, 2.0, alpha * 0.8)

            // Right face
            target.moveTo(cx, cy)
                .lineTo(cx + dx, cy - dy)
                .lineTo(cx + dx, cy + size - dy)
                .lineTo(cx, cy + size)
                .lineTo(cx, cy)
                .fill(primary, alpha * 0.3)
                .stroke(primary, 2.0, alpha * 0.8)

            // Left face
            target.moveTo(cx, cy)
                .lineTo(cx - dx, cy - dy)
                .lineTo(cx - dx, cy + size - dy)
                .lineTo(cx, cy + size)
                .lineTo(cx, cy)
                .fill(primary, alpha * 0.05)
                .stroke(primary, 2.0, alpha * 0.8)
        }

        drawCube(0.0, 0.0, radius * 0.35, 0.8)
        drawCube(radius * 0.4, -radius * 0.15, radius * 0.2, 0.5)
        drawCube(-radius * 0.45, radius * 0.25, radius * 0.25, 0.6)
        drawCube(0.0, radius * 0.45, radius * 0.15, 0.4)

        // Background connection lines
        target.moveTo(0.0, 0.0).lineTo(radius * 0.4, -radius * 0.15).stroke(primary, 1.0, 0.3)
        target.moveTo(0.0, 0.0).lineTo(-radius * 0.45, radius * 0.25).stroke(primary, 1.0, 0.3)
    }

    // Variant 10: Constellation Network
    private fun drawGeo10(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        target.circle(0.0, 0.0, radius * 0.75).stroke(primary, 1.0, 0.2)
        target.circle(0.0, 0.0, radius * 0.73).stroke(primary, 2.0, 0.1)

        val nodes = ArrayList<Pair<Double, Double>>()
        for (i in 0 until 18) {
            val r = radius * (0.1 + ((seed * 17 + i * 23) % 65).toInt() / 100.0)
            val angle = ((seed * 11 + i * 37) % 360).toInt() * PI / 180
            nodes.add(cos(angle) * r to sin(angle) * r)
        }

        // Draw nodes and connect nearby nodes
        for (i in nodes.indices) {
            target.circle(nodes[i].first, nodes[i].second, 3.0).fill(primary, 0.7)
            target.circle(nodes[i].first, nodes[i].second, 6.0).stroke(primary, 1.0, 0.3)

            for (j in i + 1 until nodes.size) {
                val dist = hypot(nodes[i].first - nodes[j].first, nodes[i].second - nodes[j].second)
                if (dist < radius * 0.45) {
                    target.moveTo(nodes[i].first, nodes[i].second)
                        .lineTo(nodes[j].first, nodes[j].second)
                        .stroke(primary, 1.0, 0.4 * (1 - dist / (radius * 0.45)))
                }
            }
        }
    }

    // Variant 11: Moon and Lunar Phases
    private fun drawGeo11(target: SonnetGraphics, radius: Double, primary: Color) {
        val moonR = radius * 0.4
        // Draw a large crescent moon using path
        target.moveTo(0.0, -moonR)
        // Outer arc
        target.arc(0.0, 0.0, moonR, -PI / 2, PI / 2, false)
        // Inner arc to create crescent
        target.quadraticCurveTo(-moonR * 0.4, 0.0, 0.0, -moonR)
        target.fill(primary, 0.8)

        // Draw a full moon wireframe behind it
        target.circle(0.0, 0.0, moonR).stroke(primary, 1.0, 0.3)

        // Draw lunar phase orbit
        val orbitR = radius * 0.65
        target.circle(0.0, 0.0, orbitR).stroke(primary, 1.0, 0.2)

        // Draw mini moons (phases)
        for (i in 0 until 8) {
            val angle = (i / 8.0) * PI * 2 - PI / 2
            val mx = cos(angle) * orbitR
            val my = sin(angle) * orbitR

            target.circle(mx, my, 8.0).stroke(primary, 1.0, 0.5)

            if (i == 0) { // New Moon
                // empty
            } else if (i == 4) { // Full Moon
                target.circle(mx, my, 6.0).fill(primary, 0.8)
            } else { // Partial
                target.moveTo(mx, my - 6).arc(mx, my, 6.0, -PI / 2, PI / 2, i > 4)
                    .lineTo(mx, my - 6).fill(primary, 0.5)
            }
        }

        // Some geometric stars
        fun drawStar(sx: Double, sy: Double, sr: Double) {
            target.moveTo(sx, sy - sr).lineTo(sx + sr * 0.2, sy - sr * 0.2)
                .lineTo(sx + sr, sy).lineTo(sx + sr * 0.2, sy + sr * 0.2)
                .lineTo(sx, sy + sr).lineTo(sx - sr * 0.2, sy + sr * 0.2)
                .lineTo(sx - sr, sy).lineTo(sx - sr * 0.2, sy - sr * 0.2)
                .fill(primary, 0.7)
        }
        drawStar(-radius * 0.4, -radius * 0.5, 12.0)
        drawStar(radius * 0.5, -radius * 0.3, 8.0)
        drawStar(-radius * 0.2, radius * 0.5, 15.0)
    }

    // Variant 12: Geometric Floral / Botanical (Lotus)
    private fun drawGeo12(target: SonnetGraphics, radius: Double, primary: Color) {
        val petalLen = radius * 0.5
        fun drawPetal(angle: Double, length: Double, width: Double, alpha: Double) {
            val cx = 0.0
            val cy = 0.0
            val endX = cx + cos(angle) * length
            val endY = cy + sin(angle) * length
            val ctrlDist = length * 0.5

            // Left curve
            val lca = angle - width
            val c1x = cx + cos(lca) * ctrlDist
            val c1y = cy + sin(lca) * ctrlDist

            // Right curve
            val rca = angle + width
            val c2x = cx + cos(rca) * ctrlDist
            val c2y = cy + sin(rca) * ctrlDist

            target.moveTo(cx, cy)
            target.quadraticCurveTo(c1x, c1y, endX, endY)
            target.quadraticCurveTo(c2x, c2y, cx, cy)
            target.stroke(primary, 1.0, alpha)
            if (alpha > 0.5) target.fill(primary, alpha * 0.2)
        }

        // Multi-layered lotus
        for (layer in 0 until 4) {
            val petals = 8 + layer * 4
            val currentLen = petalLen * (1 - layer * 0.2)
            val currentWidth = 0.3 - layer * 0.05
            val offset = layer * (PI / petals)
            for (i in 0 until petals) {
                val angle = (i / petals.toDouble()) * PI * 2 + offset
                drawPetal(angle, currentLen, currentWidth, 0.8 - layer * 0.15)
            }
        }

        // Central stamen
        target.circle(0.0, 0.0, radius * 0.08).stroke(primary, 2.0, 0.8)
        target.circle(0.0, 0.0, radius * 0.03).fill(primary, 0.9)

        // Geometric stems/vines looping around
        val stemR = radius * 0.65
        for (i in 0 until 3) {
            val startAngle = (i / 3.0) * PI * 2
            target.moveTo(cos(startAngle) * stemR, sin(startAngle) * stemR)
            target.bezierCurveTo(
                cos(startAngle + 1) * stemR * 1.2, sin(startAngle + 1) * stemR * 1.2,
                cos(startAngle + 2) * stemR * 0.8, sin(startAngle + 2) * stemR * 0.8,
                cos(startAngle + 3) * stemR, sin(startAngle + 3) * stemR,
            ).stroke(primary, 1.0, 0.4)

            // Add some leaf nodes on the vines
            val lx = cos(startAngle + 1.5) * stemR * 1.05
            val ly = sin(startAngle + 1.5) * stemR * 1.05
            target.circle(lx, ly, 4.0).fill(primary, 0.6)
        }
    }

    // Variant 13: Sacred Geometry (Seed of Life)
    private fun drawGeo13(target: SonnetGraphics, radius: Double, primary: Color, secondary: Color) {
        val soflR = radius * 0.25 // radius of each circle
        fun drawIntersectingCircle(cx: Double, cy: Double, alpha: Double) {
            target.circle(cx, cy, soflR).stroke(primary, 1.5, alpha)
        }

        // Center circle (stronger)
        drawIntersectingCircle(0.0, 0.0, 0.35)

        // 6 surrounding circles
        for (i in 0 until 6) {
            val angle = (i / 6.0) * PI * 2
            val cx = cos(angle) * soflR
            val cy = sin(angle) * soflR
            drawIntersectingCircle(cx, cy, 0.2) // Mid opacity
        }

        // 12 outer circles for next layer
        for (i in 0 until 12) {
            val angle = (i / 12.0) * PI * 2
            // The distance for the next layer is soflR * sqrt(3)
            val dist = if (i % 2 == 0) soflR * 2 else soflR * sqrt(3.0)
            val cx = cos(angle) * dist
            val cy = sin(angle) * dist
            target.circle(cx, cy, soflR).stroke(secondary, 1.0, 0.1) // Recessive secondary color
        }

        // Bounding circles
        target.circle(0.0, 0.0, soflR * 3).stroke(primary, 1.5, 0.2)
        target.circle(0.0, 0.0, soflR * 3.1).stroke(secondary, 1.0, 0.08)

        // Radial connection lines (barely visible to avoid spiderweb feel)
        for (i in 0 until 12) {
            val angle = (i / 12.0) * PI * 2
            target.moveTo(cos(angle) * soflR * 0.5, sin(angle) * soflR * 0.5)
                .lineTo(cos(angle) * soflR * 3, sin(angle) * soflR * 3)
                .stroke(secondary, 1.0, 0.05)
        }
    }

    // Variant 14: Large translucent architectural monoliths
    private fun drawGeo14(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        drawSonnetSolidCuboid(
            target, radius * 0.18 * direction, radius * 0.03, radius * 0.62, radius * 0.7,
            radius * 0.22 * direction, -radius * 0.16, primary, 0.34,
        )
        drawSonnetSolidCuboid(
            target, -radius * 0.48 * direction, radius * 0.24, radius * 0.28, radius * 0.38,
            radius * 0.12 * direction, -radius * 0.09, primary, 0.24,
        )
        drawSonnetSolidCuboid(
            target, radius * 0.55 * direction, -radius * 0.3, radius * 0.2, radius * 0.26,
            radius * 0.09 * direction, -radius * 0.07, primary, 0.2,
        )
    }

    // Variant 15: Floating triangular prisms
    private fun drawGeo15(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        drawSonnetTriangularPrism(
            target, -radius * 0.12 * direction, radius * 0.02, radius * 0.72, radius * 0.68,
            radius * 0.18 * direction, -radius * 0.13, primary, 0.34,
        )
        drawSonnetTriangularPrism(
            target, radius * 0.48 * direction, radius * 0.26, radius * 0.28, radius * 0.25,
            -radius * 0.08 * direction, -radius * 0.06, primary, 0.22,
        )
        drawSonnetTriangularPrism(
            target, -radius * 0.5 * direction, -radius * 0.3, radius * 0.2, radius * 0.18,
            radius * 0.06 * direction, -radius * 0.05, primary, 0.18,
        )
    }

    // Variant 16: Faceted hexagonal solids
    private fun drawGeo16(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        drawSonnetHexagonalPrism(
            target, radius * 0.12 * direction, 0.0, radius * 0.68, radius * 0.72,
            radius * 0.2 * direction, -radius * 0.14, primary, 0.32,
        )
        drawSonnetHexagonalPrism(
            target, -radius * 0.48 * direction, radius * 0.27, radius * 0.25, radius * 0.28,
            radius * 0.07 * direction, -radius * 0.05, primary, 0.2,
        )
        drawSonnetHexagonalPrism(
            target, radius * 0.52 * direction, -radius * 0.3, radius * 0.18, radius * 0.2,
            -radius * 0.06 * direction, -radius * 0.045, primary, 0.17,
        )
    }

    // Variant 17: Trapezoid prisms and low architectural plinths
    private fun drawGeo17(target: SonnetGraphics, radius: Double, seed: Long, primary: Color) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        drawSonnetTrapezoidPrism(
            target, radius * 0.12 * direction, radius * 0.04, radius * 0.3, radius * 0.68,
            radius * 0.62, radius * 0.18 * direction, -radius * 0.13, primary, 0.34,
        )
        drawSonnetTrapezoidPrism(
            target, -radius * 0.42 * direction, radius * 0.28, radius * 0.2, radius * 0.38,
            radius * 0.22, radius * 0.08 * direction, -radius * 0.06, primary, 0.21,
        )
        drawSonnetTrapezoidPrism(
            target, radius * 0.5 * direction, -radius * 0.3, radius * 0.2, radius * 0.12,
            radius * 0.22, -radius * 0.06 * direction, -radius * 0.05, primary, 0.18,
        )
    }

    // Variant 18: Contour Atlas
    private fun drawContourAtlas(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val steps = 48
        for (ring in 0 until 8) {
            val baseRadius = radius * (0.16 + ring * 0.075)
            for (step in 0..steps) {
                val angle = (step / steps.toDouble()) * PI * 2
                val ripple = sin(angle * 3 + seed * 0.07 + ring) * radius * 0.018 +
                    cos(angle * 5 - seed * 0.03 + ring * 0.7) * radius * 0.012
                val x = cos(angle) * (baseRadius + ripple) + sin(ring * 1.7) * radius * 0.055
                val y = sin(angle) * (baseRadius + ripple) * 0.72 + cos(ring * 1.3) * radius * 0.035
                if (step == 0) target.moveTo(x, y) else target.lineTo(x, y)
            }
            target.stroke(
                if (ring % 3 == 0) secondary else primary,
                if (ring % 3 == 0) 2.0 else 1.0,
                0.2 + ring * 0.045,
            )
        }
        target.moveTo(-radius * 0.78, radius * 0.52)
            .lineTo(-radius * 0.58, radius * 0.52)
            .lineTo(-radius * 0.58, radius * 0.46)
            .lineTo(-radius * 0.38, radius * 0.46)
            .stroke(primary, 3.0, 0.64)
    }

    // Variant 19: Radial Wave
    private fun drawRadialWave(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val bars = 64
        for (index in 0 until bars) {
            val angle = (index / bars.toDouble()) * PI * 2
            val signal = 0.5 + 0.5 * sin(index * 1.83 + seed * 0.11)
            val inner = radius * (0.29 + signal * 0.035)
            val outer = radius * (0.43 + signal * 0.21)
            target.moveTo(cos(angle) * inner, sin(angle) * inner)
                .lineTo(cos(angle) * outer, sin(angle) * outer)
                .stroke(
                    if (index % 8 == 0) secondary else primary,
                    if (index % 8 == 0) 3.0 else 1.0,
                    if (index % 2 == 0) 0.58 else 0.32,
                )
        }
        target.circle(0.0, 0.0, radius * 0.24).stroke(primary, 5.0, 0.7)
        target.circle(0.0, 0.0, radius * 0.68).stroke(secondary, 1.0, 0.18)
        target.circle(0.0, 0.0, radius * 0.72).stroke(primary, 2.0, 0.12)
    }

    // Variant 20: Transit Blueprint
    private fun drawTransitBlueprint(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val routes = listOf(
            listOf(
                -0.72 to -0.38, -0.38 to -0.38, -0.38 to 0.08,
                0.08 to 0.08, 0.08 to 0.52, 0.68 to 0.52,
            ),
            listOf(
                -0.62 to 0.58, -0.62 to 0.24, -0.14 to 0.24, -0.14 to -0.52,
                0.5 to -0.52, 0.5 to -0.2, 0.74 to -0.2,
            ),
            listOf(
                -0.78 to -0.06, -0.5 to -0.06, -0.5 to -0.62,
                0.24 to -0.62, 0.24 to 0.3, 0.72 to 0.3,
            ),
        )

        routes.forEachIndexed { routeIndex, route ->
            val first = route[0]
            val last = route[route.size - 1]
            target.moveTo(-bleed.x * direction, first.second * radius)
            route.forEach { (x, y) ->
                val px = x * radius * direction
                val py = y * radius
                target.lineTo(px, py)
            }
            target.lineTo(bleed.x * direction, last.second * radius)
            target.stroke(
                if (routeIndex == 1) secondary else primary,
                if (routeIndex == 0) 5.0 else 2.0,
                0.34 + routeIndex * 0.12,
            )
            route.forEachIndexed { pointIndex, (x, y) ->
                if (pointIndex == 0 || pointIndex == route.size - 1 || (pointIndex + routeIndex) % 2 == 0) {
                    val px = x * radius * direction
                    val py = y * radius
                    target.circle(px, py, if (pointIndex == 0) 10.0 else 6.0)
                        .fill(if (pointIndex % 2 == 0) primary else secondary, 0.72)
                    target.circle(px, py, if (pointIndex == 0) 16.0 else 11.0)
                        .stroke(primary, 1.0, 0.36)
                }
            }
        }
    }

    // Variant 21: Chronograph
    private fun drawChronograph(
        target: SonnetGraphics,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val rings = listOf(0.2, 0.38, 0.62)
        rings.forEachIndexed { index, scale ->
            target.circle(0.0, 0.0, radius * scale).stroke(
                if (index == 1) secondary else primary,
                if (index == 2) 4.0 else 2.0,
                0.3 + index * 0.13,
            )
        }
        for (tick in 0 until 48) {
            val angle = (tick / 48.0) * PI * 2
            val outer = radius * 0.72
            val inner = outer - radius * (if (tick % 4 == 0) 0.11 else 0.045)
            target.moveTo(cos(angle) * inner, sin(angle) * inner)
                .lineTo(cos(angle) * outer, sin(angle) * outer)
                .stroke(
                    if (tick % 4 == 0) secondary else primary,
                    if (tick % 4 == 0) 3.0 else 1.0,
                    0.5,
                )
        }
        val handAngle = ((seed % 60).toInt() / 60.0) * PI * 2 - PI / 2
        val secondAngle = (((seed * 7) % 60).toInt() / 60.0) * PI * 2 - PI / 2
        target.moveTo(-cos(handAngle) * radius * 0.12, -sin(handAngle) * radius * 0.12)
            .lineTo(cos(handAngle) * radius * 0.55, sin(handAngle) * radius * 0.55)
            .stroke(primary, 6.0, 0.74)
        target.moveTo(0.0, 0.0)
            .lineTo(cos(secondAngle) * radius * 0.65, sin(secondAngle) * radius * 0.65)
            .stroke(secondary, 2.0, 0.72)
        target.circle(0.0, 0.0, radius * 0.055).fill(primary, 0.85)
    }

    // Variant 22: Folded Ribbons
    private fun drawFoldedRibbons(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        for (band in 0 until 5) {
            val y = (-0.5 + band * 0.25) * radius
            val offset = (if (band % 2 == 0) 1.0 else -1.0) * direction
            target.moveTo(-bleed.x, y)
                .bezierCurveTo(
                    -radius * 0.38, y - radius * 0.28 * offset,
                    radius * 0.18, y + radius * 0.28 * offset,
                    bleed.x, y,
                )
                .stroke(
                    if (band % 2 == 0) primary else secondary,
                    if (band == 2) 12.0 else 5.0,
                    0.24 + band * 0.08,
                )
            target.moveTo(-bleed.x, y + radius * 0.055)
                .bezierCurveTo(
                    -radius * 0.38, y - radius * 0.28 * offset + radius * 0.055,
                    radius * 0.18, y + radius * 0.28 * offset + radius * 0.055,
                    bleed.x, y + radius * 0.055,
                )
                .stroke(primary, 1.0, 0.3)
        }
        target.moveTo(-radius * 0.34, -bleed.y).lineTo(-radius * 0.34, -radius * 0.18)
            .stroke(primary, 2.0, 0.18)
        target.moveTo(radius * 0.34, radius * 0.18).lineTo(radius * 0.34, bleed.y)
            .stroke(primary, 2.0, 0.18)
    }

    // Variant 23: Halftone Poster
    private fun drawHalftonePoster(
        target: SonnetGraphics,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ) {
        val spacing = radius * 0.17
        val bleed = SonnetMgSupport.bleed(width, height, radius)
        val columns = ceil((bleed.x * 2) / spacing).toInt() + 2
        val rows = ceil((bleed.y * 2) / spacing).toInt() + 2
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val x = (column - (columns - 1) / 2.0) * spacing
                val y = (row - (rows - 1) / 2.0) * spacing
                val distance = hypot(x, y) / radius
                val pulse = 0.5 + 0.5 * sin(column * 0.9 + row * 1.4 + seed * 0.08)
                val dotRadius = radius *
                    (0.009 + maxOf(0.0, 0.72 - distance) * 0.034 + pulse * 0.012)
                target.circle(x, y, dotRadius).fill(
                    if ((row + column) % 5 == 0) secondary else primary,
                    0.24 + pulse * 0.5,
                )
            }
        }
        target.moveTo(-bleed.x, -bleed.y * 0.72).lineTo(bleed.x, -bleed.y * 0.72)
            .stroke(secondary, 2.0, 0.28)
        target.moveTo(-bleed.x * 0.58, -bleed.y).lineTo(-bleed.x * 0.58, bleed.y)
            .stroke(primary, 1.0, 0.2)
    }
}
