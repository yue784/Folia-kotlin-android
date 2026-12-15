package dev.folia.domain.lyrics.tune

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 户外场景（飞行 / 山丘 / 雪地）的字符画：日月、山脊、地面、树与营地
 * （上游 `tune/landscape.ts` 的 1:1 移植）。行距按终端 1:2 的格子比例换算。
 */
object TuneLandscape {

    private fun halo(g: TuneGrid, t: Double) {
        val r = minOf(g.cols * 0.21, g.rows * 0.174)
        var y = floor(g.horizon - 1.2 * r).toInt()
        while (y < g.horizon + r) {
            for (x in 0 until g.cols) {
                val dx = (x - g.cols / 2.0) / (2 * r)
                val d = hypot(dx, (y - g.horizon) / r)
                val k = if (dx < 0) x + y else x - y
                if (d < 0.58) {
                    g.put(x, y, if (noise(x + floor(t * 2).toInt(), y) > 0.93) '~' else ' ', 0.24)
                } else if (d < 1 && abs(dx) < 0.8) {
                    g.put(x, y, if (noise(x, y) > 0.97) '^' else 'V', 0.85 - 0.4 * d)
                } else if (d < 1.16 && k % (if (d < 1) 3 else 4) == 0) {
                    g.put(x, y, if (dx < 0) '/' else '\\', 0.44)
                }
            }
            y += 1
        }
        for (i in 0 until 6) {
            val x = floor((noise(i, 22) * g.cols + t * (1.5 + i * 0.6)) % (g.cols + 18)).toInt()
            val len = 5 + floor(noise(i, 21) * 13).toInt()
            g.art(x - 18, floor(g.horizon - r * (0.62 + i * 0.06)).toInt(), listOf("-".repeat(len)), 0.84)
        }
    }

    private fun tree(g: TuneGrid, x: Int, base: Int, size: Int, pine: Boolean) {
        if (x < -size || x > g.cols + size) return
        for (i in 0 until size) {
            val w = floor(
                if (pine) i * 0.66 - (i % 3) * 0.4 else size * 0.65 * sin(Math.PI * i / size),
            ).toInt()
            for (dx in -w..w) {
                val n = noise(dx, i)
                if (n > 0.1) {
                    val idx = floor(n * 4).toInt().coerceIn(0, 3)
                    val ch = if (pine) "/\\A^"[idx] else "%@#x"[idx]
                    g.put(x + dx, base - size + i - 2, ch, 0.65 - i.toDouble() / size * 0.43)
                }
            }
            if (i < size / 2.0) g.put(x, base - i, '|', 0.43)
        }
    }

    private fun camp(g: TuneGrid, s: TuneStage) {
        val cabin = floor(s.world * 0.7).toInt() - s.cam + 6
        g.art(
            cabin - 9,
            g.floor,
            listOf(
                "        /\\____||___",
                "       /%%\\%%%%%%%%\\",
                "      /%%%%\\%%%%%%%%\\",
                "     /______\\________\\",
                "     | .--. | []  [] |",
                "     | | o| |        |",
                "_____|_|__|_|________|",
            ),
        )
        for (i in 0 until 7) g.put(cabin + 5 + TuneMath.jsRound(sin(s.t + i)), g.floor - 7 - i, '~', 0.6 - i / 14.0)
        val fire = floor(s.world * 0.32).toInt() - s.cam + 18
        g.art(fire - 4, g.floor, listOf("  ( ( )", " ( ^ ) )", "  )(( (", "==XXXXX=="), 0.92)
        for (k in 0 until 17) {
            val h = (s.t * 4 + noise(k, 1) * 10) % 10
            g.put(
                fire + TuneMath.jsRound(sin(h + k) * 2),
                g.floor - 1 - floor(h).toInt(),
                if (h > 4) '*' else '^',
                1 - h / 10,
            )
        }
        for (i in 0 until g.cols) {
            val y = floor((noise(i, 21) * g.rows + s.t * (2 + i % 4)) % g.rows).toInt()
            if (y > g.rows * 0.36) {
                g.put(
                    floor((i + 4 * sin(i + s.t)) % g.cols).toInt(),
                    y,
                    if (i % 4 != 0) '.' else '*',
                    0.83,
                )
            }
        }
    }

    fun landscape(g: TuneGrid, s: TuneStage) {
        val flight = s.scene == 0
        val snow = s.scene == 3
        val scroll = if (flight) s.t * g.cols * 0.04 else s.cam.toDouble()
        if (flight) {
            halo(g, s.t)
        } else {
            g.art(
                floor(g.cols * 0.79 - s.cam * 0.08).toInt(),
                floor(g.rows * 0.44).toInt(),
                listOf(" ,--.", "/@@( ", "|@@( ", " \\@@) ", "  -- "),
                0.92,
            )
        }
        for (x in 0 until g.cols) {
            val wx = x + floor(scroll).toInt()
            val far = x + floor(scroll * 0.35).toInt()
            val ground = if (s.scene == 1) TuneStageScript.hillGround(g, wx) else g.floor
            val ridge = floor(
                g.horizon + g.rows * (if (flight) 0.07 else 0.02) -
                    g.rows * ((if (snow) 0.16 else 0.08) * terrain(far / 26.0, 1) + 0.035 * terrain(far / 7.0, 2)),
            ).toInt()
            val near = floor(g.horizon + g.rows * (0.13 - terrain((x + scroll * 0.65) / 18, 3) * 0.06)).toInt()
            for (y in ridge until g.rows) {
                val n = noise(if (y >= near) wx else far, y)
                if (y < near) {
                    val ch = if (y == ridge) '^' else "xXo=#%/\\|"[floor(n * 9).toInt().coerceIn(0, 8)]
                    g.put(x, y, ch, (if (snow && y - ridge < 3) 0.78 else 0.46) - (y - ridge) * 0.017)
                } else if (y < ground || flight) {
                    val ch = if (y == near) 'A' else " /\\|,  #"[floor(n * 7).toInt().coerceIn(0, 6)]
                    g.put(x, y, ch, 0.27 + n * 0.22)
                } else {
                    val glow = if (snow) {
                        0.5 * exp(-hypot(wx - s.world * 0.32 - 18, 2.0 * (y - ground)) / 16)
                    } else 0.0
                    val ch = if (y == ground) '_' else "  .,:~"[floor(n * 6).toInt().coerceIn(0, 5)]
                    g.put(x, y, ch, 0.22 + glow + n * 0.25)
                }
            }
            if (s.scene == 1 && wx % 7 == 0) g.art(x, ground, listOf("|------", "|      "), 0.55)
        }
        if (flight) return
        for (p in doubleArrayOf(0.04, 0.09, 0.23, 0.44, 0.61, 0.79, 0.95)) {
            val x = floor(p * s.world).toInt()
            tree(
                g = g,
                x = x - s.cam,
                base = if (snow) g.floor else TuneStageScript.hillGround(g, x),
                size = floor(g.rows * (0.15 + noise(x, 4) * 0.11)).toInt(),
                pine = snow,
            )
        }
        if (snow) {
            camp(g, s)
        } else {
            val x = floor(s.world * 0.52).toInt() + 9
            g.art(
                x - s.cam,
                TuneStageScript.hillGround(g, x),
                listOf(" _ ", "(o)", " | ", " | ", " | ", " | ", " | ", "_|_"),
                0.94,
            )
        }
    }
}
