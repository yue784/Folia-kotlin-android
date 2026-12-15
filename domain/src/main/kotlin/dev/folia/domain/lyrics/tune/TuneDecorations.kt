package dev.folia.domain.lyrics.tune

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/**
 * 每个角色的场景装饰（道具、星点）与配色（上游 `tune/decorations.ts` 的 1:1 移植）。
 * 两个位图行合成一个终端格；`accent` 通道承载装饰强度，歌词本身保持单色。
 */
object TuneDecorations {

    private val music = listOf("..#######", "..#######", "..#.....#", "..#.....#", "..#.....#", "..#...###", "###...###", "###......")
    val note = listOf("..##.", "..#.#", "..#..", "..#..", "###..", "###..")
    val crescent = listOf(
        "...####..", "..###....", ".###.....", "###......", "###......", "###.....#", ".###...##", "..######.", "...####..",
    )
    private val prism = listOf("...#...", "..#.#..", ".#...#.", "#######")
    private val bell = listOf(
        "....#....", "...###...", "..#...#..", ".#.....#.", ".#.....#.", ".#.....#.", "#.......#", "#########", "...###...",
    )
    private val sleep = listOf("#####", "...#.", "..#..", ".#...", "#####")
    private val crystal = listOf("..#..", ".#.#.", "#...#", "#.#.#", ".#.#.", "..#..")
    private val knot = listOf(
        "....###....", "...#...#...", "..####..##.", ".#....##..#", "#..##..#..#",
        "#.#..#..##.", ".##..#..#.#", "#..#..##..#", "#..##....#.", ".##..####..", "...#...#...", "....###....",
    )
    private val flower = listOf(
        "....#....", ".#..#..#.", "..#...#..", "....#....", "##.###.##", "....#....", "..#...#..", ".#..#..#.", "....#....",
    )
    private val book = listOf(
        ".###...###.", "#...#.#...#", "#....#....#", "#.##.#.##.#", "#....#....#", "#.##.#.##.#", "#....#....#", ".####.####.", ".....#.....",
    )
    private val whale = listOf(
        "...#.#........", "..#.#.#.......", "....#.........", "...#####...#.#", ".########..###",
        "###.######..#.", "###########.#.", ".##.....####..", "..#####.......",
    )
    private val bubble = listOf(".##.", "#..#", "#..#", ".##.")
    val star = listOf(
        "....#....", "....#....", "...###...", "..#####..", "#########", "..#####..", "...###...", "....#....", "....#....",
    )
    private val pair = listOf("..#......", ".###.....", "#####....", ".###..#..", "..#..###.", "......#..")

    val ACCENTS: Map<TuneCharacter, DoubleArray> = mapOf(
        TuneCharacter.ORIGINAL to doubleArrayOf(1.0, 1.0, 1.0),
        TuneCharacter.KIMI to doubleArrayOf(0.77, 0.76, 1.0),
        TuneCharacter.GLM to doubleArrayOf(0.57, 0.75, 0.94),
        TuneCharacter.FOLIA to doubleArrayOf(0.44, 0.7, 1.0),
        TuneCharacter.CHATGPT to doubleArrayOf(0.82, 0.74, 1.0),
        TuneCharacter.CLAUDE to doubleArrayOf(1.0, 0.59, 0.29),
        TuneCharacter.DEEPSEEK to doubleArrayOf(0.36, 0.79, 1.0),
        TuneCharacter.GEMINI to doubleArrayOf(0.94, 0.53, 1.0),
    )

    private val MOTIFS: Map<TuneCharacter, Pair<List<String>, List<String>>> = mapOf(
        TuneCharacter.FOLIA to (music to note),
        TuneCharacter.CHATGPT to (knot to crystal),
        TuneCharacter.CLAUDE to (book to flower),
        TuneCharacter.DEEPSEEK to (whale to bubble),
        TuneCharacter.GEMINI to (star to pair),
        TuneCharacter.KIMI to (crescent to prism),
        TuneCharacter.GLM to (bell to sleep),
    )

    /** 把像素画按两行一格写进网格，accent 色随图形向下渐淡。 */
    fun stamp(g: TuneGrid, x: Int, y: Int, art: List<String>, light: Double) {
        var row = 0
        while (row < art.size) {
            val upper = art[row]
            val lower = art.getOrNull(row + 1)
            for (col in upper.indices) {
                val block = (if (upper[col] == '#') 1 else 0) + 2 * (if (lower?.getOrNull(col) == '#') 1 else 0)
                if (block != 0) {
                    g.put(x + col, y + row / 2, (252 + block).toChar(), light, 1 - row.toDouble() / art.size * 0.5)
                }
            }
            row += 2
        }
    }

    fun decorate(g: TuneGrid, s: TuneStage, character: TuneCharacter) {
        if (character == TuneCharacter.ORIGINAL) return
        val (large, small) = MOTIFS[character] ?: return
        val t = s.t
        val cam = s.cam
        val drift = if (s.scene == 0) t * 1.7 else cam * 0.15
        val high = ceil(g.rows * 0.37).toInt()
        for (i in 0 until 2) {
            val x = TuneMath.jsRound(g.cols * (if (i == 1) 0.85 else 0.15) - large[0].length / 2.0)
            val y = high + TuneMath.jsRound(1 + sin(t * 0.85 + i * 3))
            if (s.scene == 2) {
                for (row in high until y + 3) g.put(x + 4, row, '|', 0.58, 1.0)
            }
            stamp(g, x, y + (if (s.scene == 2) 3 else 0), if (i == 1) small else large, 0.76)
        }
        val count = ceil(g.cols / 26.0).toInt()
        for (i in 0 until count) {
            val x = floor(((i + 0.5) / count * g.cols - drift % g.cols + g.cols) % g.cols).toInt()
            val rise = (noise(i, 45) + t * 0.06) % 1
            val y = floor(g.rows * (0.79 - 0.26 * rise)).toInt()
            if (abs(x - s.x) < g.cols * 0.12 + 6) continue
            val pulse = 0.5 + 0.16 * sin(t * 2 + i)
            when {
                character == TuneCharacter.CLAUDE && s.scene != 0 -> {
                    val bottom = g.floor + 1
                    for (j in 0 until 3) g.put(x + 4, bottom - j, '|', 0.45, 1.0)
                    stamp(g, x, bottom - 7, flower, pulse)
                }
                character == TuneCharacter.FOLIA -> {
                    val bounce = TuneMath.jsRound(2 * sin(t * 3 + i))
                    stamp(
                        g,
                        x,
                        floor(g.rows * (0.56 + noise(i, 2) * 0.1)).toInt() + bounce,
                        if (i % 3 != 0) note else music,
                        pulse,
                    )
                }
                character == TuneCharacter.GLM -> stamp(g, x, y, sleep, sin(rise * PI) * 0.65)
                character == TuneCharacter.DEEPSEEK -> stamp(g, x, y, bubble, sin(rise * PI) * 0.65)
                else -> stamp(
                    g,
                    x,
                    TuneMath.jsRound(g.rows * (0.55 + noise(i, 2) * 0.11) + sin(t + i)),
                    small,
                    pulse,
                )
            }
        }
    }
}
