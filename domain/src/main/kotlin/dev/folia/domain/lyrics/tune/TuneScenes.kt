package dev.folia.domain.lyrics.tune

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 场景帧绘制（上游 `tune/scenes.ts` 的 1:1 移植）：天空 + 屋里或户外风景，最后按屏幕比例压暗上下边缘。
 * 屋里场景的家具与角色停点共用同一套滚动世界坐标。
 */
object TuneScenes {

    private fun room(g: TuneGrid, s: TuneStage) {
        val cam = s.cam
        val world = s.world
        val t = s.t
        fun at(p: Double): Int = floor(world * p).toInt() - cam
        val f = g.floor
        for (x in 0 until g.cols) {
            val wx = x + cam
            for (y in 0 until g.rows) {
                val beam = abs(wx - world * 0.3 + 12)
                val light = 0.17 + 0.47 * exp(-hypot(beam, (y - f + 6) * 2.0) / 16)
                if (y > f) {
                    val seam = floor((x - g.cols / 2.0) / (1 + (y - f) / 12.0) + cam).toInt() % 11 == 0
                    g.put(
                        x, y,
                        if (seam) (if (x > g.cols / 2.0) '\\' else '/') else if (y % 4 == 0) '_' else '.',
                        light,
                    )
                } else {
                    val wall = if (y > f - 5) {
                        "|   "
                    } else {
                        arrayOf("|   .   ", "|  .:.  ", "|   .   ", "|       ")[y % 4]
                    }
                    val ch = if (y == f || y == f - 5) '=' else wall[wx % wall.length]
                    g.put(x, y, ch, light)
                }
            }
            val wire = floor(g.rows * 0.38 + 1.6 * sin(wx / 9.0)).toInt()
            g.put(x, wire, '-', 0.38)
            if (wx % 5 == 0) g.put(x, wire + 1, '*', 0.8 + 0.2 * sin(wx + t))
        }
        for (dx in -14..14) {
            for (dy in 0 until 12) {
                val rain = noise(dx.toDouble(), dy - floor(t * 11))
                val pane = when {
                    dx % 14 == 0 -> '|'
                    dy % 11 == 0 -> '='
                    rain > 0.86 -> '/'
                    else -> ' '
                }
                g.put(at(0.13) + dx, f - 15 + dy, pane, 0.55)
            }
        }
        g.art(at(0.13) - 9, f - 11, listOf(" .-. ", "(   )", " '-' "), 0.95)
        g.art(at(0.13) - 9, f - 1, listOf(".----------------.", "||||||||||||||||||", "'----------------'"))
        val desk = at(0.3)
        g.art(
            desk - 16, f,
            listOf(
                "________________________________",
                "|                   |__________|",
                "|                   |    o     |",
                "|                   |__________|",
                "|                              |",
            ),
        )
        g.art(
            desk - 15, f - 5,
            listOf("  /__\\ ", "   :\\  ", "  .:.\\ ", " .::./ ", "...:|..", "  _|_  "),
            0.9,
        )
        g.art(desk + 10, f - 5, listOf("\\|/", "vYv", "\\_/"))
        g.art(
            desk - 7, f - 12,
            listOf(
                "+-------------+",
                "| [] ~~  *  []|",
                "|  ~~~  []  ~ |",
                "+-------------+",
            ),
        )
        val deck = at(0.53) + 8
        // 角色在唱片机旁的 listen 停点摆弄它（tinker 动作）时，唱片转得飞快。
        val spin = if (s.trick?.id == TuneTrickId.TINKER && abs(s.spot - 0.53) < 0.01) 24 else 6
        val platter = "|/-\\"[floor(t * spin).toInt() % 4]
        g.art(
            deck, f,
            listOf(
                "  ___________  ",
                " |  ( $platter )  o | ",
                " |===========| ",
                " |  [_] [_]  | ",
                " |___________| ",
            ),
        )
        for (x in intArrayOf(deck - 5, deck + 16)) g.art(x, f, listOf(".--.", "|()|", "|  |", "|()|", "'--'"))
        g.art(
            deck + 2, f - 9,
            listOf(
                "+---------+",
                "|  .-\"-.  |",
                "| ( (@) ) |",
                "|  '-.-'  |",
                "+---------+",
            ),
        )
        val k = at(0.75)
        g.art(
            k - 22, f,
            listOf(
                " ______ ",
                "|      |",
                "|    ==|",
                "|______|",
                "|      |",
                "|    ==|",
                "|      |",
                "|      |",
                "|______|",
            ),
        )
        g.art(
            k - 12, f,
            listOf(
                "=========================",
                "|     |     |     |     |",
                "|   o |  o  |  o  | o   |",
                "|_____|_____|_____|_____|",
            ),
        )
        g.art(k + 6, f - 4, listOf("  _  ", " (_)_", "|___|D"))
        g.art(
            k - 13, f - 10,
            listOf(
                " ________________________ ",
                "|     |     |     |     |",
                "|   o |  o  |  o  | o   |",
                "|_____|_____|_____|_____|",
            ),
        )
        g.art(
            at(0.91) - 12, f,
            listOf(
                " ______________________ ",
                "/|  .--.        .--.  |\\",
                "||__'--'________'--'__||",
                "|/%%%%%%%%%%%%%%%%%%%%\\|",
                " ||                  || ",
            ),
        )
        g.art(
            at(0.91) + 14, f,
            listOf(" ___ ", "/___\\", "  |  ", "  |  ", "  |  ", "  |  ", "  |  ", " _|_ "),
        )
    }

    /** 把一帧场景画进网格并返回舞台状态。 */
    fun drawScene(
        g: TuneGrid,
        scene: Int,
        t: Double,
        walk: Double = t,
        pose: TunePose = TUNE_REST_POSE,
        trick: TuneDoing? = null,
    ): TuneStage {
        val s = TuneStageScript.stage(g, scene, t, walk, pose, trick)
        java.util.Arrays.fill(g.data, 0.toByte())
        if (scene == 2) {
            room(g, s)
        } else {
            for (x in 0 until g.cols) {
                val wx = x + floor(s.cam * 0.12).toInt()
                val cloud = terrain((wx + t * 2) / 13.0, 9)
                for (y in 0 until g.horizon + 6) {
                    val n = noise(wx, y)
                    val v = y.toDouble() / g.rows
                    if (n > 0.984) {
                        g.put(x, y, if (n > 0.997) '*' else '.', 0.63 + 0.26 * sin(t * 2 + wx))
                    } else if (scene == 3 && v > 0.32 && v < 0.41 + cloud * 0.09) {
                        g.put(x, y, "|:."[floor(n * 3).toInt().coerceIn(0, 2)], cloud * 0.53)
                    } else if (v > 0.4 && abs(v - 0.49 + cloud * 0.06) < 0.023 && n < cloud) {
                        g.put(x, y, "~-="[floor(n * 3).toInt().coerceIn(0, 2)], 0.41)
                    } else if (n < v * 0.72) {
                        g.put(x, y, if (n < 0.1) '.' else ':', v * 0.6)
                    }
                }
            }
            TuneLandscape.landscape(g, s)
        }
        for (y in 0 until g.rows) {
            val fade = if (y < g.rows * 0.36) 0.28 else maxOf(0.25, 1 - maxOf(0.0, y.toDouble() / g.rows - 0.8) * 5)
            if (fade == 1.0) continue
            for (x in 0 until g.cols) {
                val i = (y * g.cols + x) * 4 + 1
                val old = g.data[i].toInt() and 0xFF
                g.data[i] = (old * fade).toInt().coerceIn(0, 255).toByte()
            }
        }
        return s
    }
}
