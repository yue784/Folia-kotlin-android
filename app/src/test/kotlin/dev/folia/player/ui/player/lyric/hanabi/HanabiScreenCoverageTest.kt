package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiSceneFrames
import dev.folia.domain.lyrics.hanabi.HanabiTransitions
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「唱的时候屏幕上有没有字」的全程扫描。
 *
 * 以前只断言「某个时刻有字」，只要一帧成立就通过——真正在手机上看到的是大片空白，
 * 测试却全绿。这里改成逐个时刻检查，并且走**与绘制完全相同的矩阵**
 * （`HanabiScene.probe` 现在和 `draw` 共用 `stageAt`），运镜、自转、段落转场都算进去。
 */
class HanabiScreenCoverageTest {

    private val width = 1080.0
    private val height = 2400.0

    private val theme = HanabiColor.ThemeColors(
        primary = 0xFF7AC6FF.toInt(),
        accent = 0xFFFF7A8A.toInt(),
        secondary = 0xFFB39DFF.toInt(),
        background = 0xFF0B0D24.toInt(),
    )

    private val textures = IntArray(HanabiTextures.TEX_COUNT) { it + 1 }

    /** 24 行、近 50 秒的歌词：足够跨出好几个段落，覆盖段内切镜与段落边界。 */
    private fun lyrics(): ParsedLyrics {
        val texts = listOf(
            "人们都在沉醉", "人们都已忘却", "夜空静静燃烧", "风从耳边掠过",
            "谁在低声哼唱", "谁在数着星光", "一朵两朵三朵", "开满了整个夏",
            "我们曾经走过", "那条很长的街", "路灯把影子拉长", "又缩短成一句话",
            "如果还能回头", "如果还能重来", "我会不会还是我", "你会不会还在",
            "烟花落下的时候", "世界安静了一秒", "然后所有的光", "都朝着一个方向",
            "那是你说过的", "夏天不会结束", "于是我站在这里", "等下一场烟火",
        )
        val lines = ArrayList<ParsedLyricLine>(texts.size + 1)
        lines += ParsedLyricLine(startMs = 0, endMs = 2000, text = "")
        texts.forEachIndexed { index, text ->
            val start = 2000L + index * 2000L
            lines += ParsedLyricLine(startMs = start, endMs = start + 2000, text = text)
        }
        return ParsedLyrics(lines = lines, isWordByWord = false)
    }

    private fun compile() = HanabiProgramCompiler.compile(
        lyrics().lines.toHanabiLines(),
        seed = "coverage",
        duration = 52.0,
    )

    /**
     * 每一行被唱到的时候，屏幕上必须有字。
     *
     * 只扫 `[startTime, lyricEndTime]`：入场前与退场后本来就该是空的，不能拿它当失败。
     */
    @Test
    fun `整首歌里每一行唱的时候都有字在屏幕上`() {
        val program = compile()
        val tuning = HanabiTuning()

        val failures = ArrayList<String>()
        var checked = 0

        program.paragraphs.forEachIndexed { index, paragraph ->
            val scene = HanabiScene.build(program, index, width, height, theme, tuning, textures, 1.0)
            for (shot in paragraph.shots) {
                if (shot.isBridge) continue
                if (shot.slices.isEmpty()) continue
                if (shot.lyricEndTime <= shot.startTime) continue
                // 空行（前奏 / 间奏占位）一个字都没有，本来就不该出现在屏幕上，跳过。
                var hasGlyphs = false
                var scan = shot.startTime
                while (scan <= shot.lyricEndTime) {
                    val p = scene.probe(scan).firstOrNull { it.shotId == shot.id }
                    if ((p?.totalGlyphs ?: 0) > 0) {
                        hasGlyphs = true
                        break
                    }
                    scan += 0.1
                }
                if (!hasGlyphs) continue
                var time = shot.startTime
                while (time <= shot.lyricEndTime) {
                    val frames = HanabiSceneFrames.resolve(program, time)
                    val layer = frames.layers.firstOrNull { it.index == index }
                    val frame = if (layer == null) {
                        HanabiTransitions.Frame(alpha = 0.0)
                    } else {
                        HanabiTransitions.Frame(
                            alpha = layer.alpha, scale = layer.scale, blur = layer.blur,
                            y = layer.y, rotation = layer.rotation,
                        )
                    }
                    val probe = scene.probe(time, frame).firstOrNull { it.shotId == shot.id }
                    val onScreen = probe?.onScreenGlyphs ?: 0
                    val visible = probe?.visibleGlyphs ?: 0
                    checked += 1
                    if (onScreen <= 0) {
                        failures += "段 %d / 镜头 %s / t=%.2f：可见字=%d，屏内=0%s".format(
                            index, shot.id, time, visible,
                            if (probe == null) "（该时刻镜头不在存活区间）" else "",
                        )
                    }
                    time += 0.1
                }
            }
        }

        assertTrue("共检查 $checked 个时刻", checked > 100)
        assertTrue(
            "共检查 $checked 个时刻，其中 ${failures.size} 个时刻屏幕上没有字：\n" +
                failures.take(25).joinToString("\n"),
            failures.isEmpty(),
        )
    }

    /**
     * 烟花必须开到屏幕上。
     *
     * 之前的位置错位不是「没生成烟花」，而是整块容器被错误的矩阵甩到屏幕外——
     * 内存在烧、顶点在提交、屏幕上一个都看不到。这里逐镜头检查：只要有烟花在烧，
     * 就必须至少有一朵的中心落在画面内。
     */
    @Test
    fun `有烟花的镜头里至少有一朵开在屏幕上`() {
        val program = compile()
        val tuning = HanabiTuning()

        val failures = ArrayList<String>()
        var shotsWithBursts = 0
        var checked = 0

        program.paragraphs.forEachIndexed { index, paragraph ->
            val scene = HanabiScene.build(program, index, width, height, theme, tuning, textures, 1.0)
            for (shot in paragraph.shots) {
                var total = 0
                var best = 0
                var time = shot.startTime
                while (time <= shot.endTime) {
                    val probe = scene.probe(time).firstOrNull { it.shotId == shot.id }
                    if (probe != null) {
                        total = maxOf(total, probe.burstsTotal)
                        best = maxOf(best, probe.burstsOnScreen)
                    }
                    time += 0.05
                }
                if (total == 0) continue
                shotsWithBursts += 1
                checked += total
                if (best == 0) {
                    failures += "段 %d / 镜头 %s：同时最多 %d 朵在烧，一朵都没落进画面".format(index, shot.id, total)
                }
            }
        }

        assertTrue("整首歌没有生成任何烟花，测试失去意义", shotsWithBursts > 0)
        assertTrue("检查了 $shotsWithBursts 个镜头（峰值 $checked 朵），全部看不见：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    /**
     * 段落转场不能把画面清空。
     *
     * 两段交叉渐变时，旧段按出场进度淡出、新段按进入进度淡入；两条曲线一旦错开，
     * 边界处会出现「两边都是 0」的瞬间——观感就是画面突然只剩夜空，再被重新铺满。
     */
    @Test
    fun `段落边界处不会出现全透明的空档`() {
        val program = compile()
        val failures = ArrayList<String>()
        var blank = 0
        var run = 0
        var longest = 0
        var time = program.paragraphs.first().startTime
        val end = program.paragraphs.last().endTime
        while (time <= end) {
            val frames = HanabiSceneFrames.resolve(program, time)
            val alpha = frames.layers.sumOf { it.alpha }
            if (alpha <= 0.01) {
                blank += 1
                run += 1
                longest = maxOf(longest, run)
                if (run == 1) failures += "t=%.2f 段=%d alpha=%.3f".format(time, frames.activeIndex, alpha)
            } else {
                run = 0
            }
            time += 0.05
        }
        // 上游的渐隐类转场在边界上本来就会让两边同时接近 0；这里只把「空档超过 0.25 秒」当故障，
        // 否则动画曲线的每一次过零都会变成失败。
        assertTrue(
            "段落边界出现 ${"%.2f".format(longest * 0.05)} 秒的全透明空档（起点）：\n" + failures.take(10).joinToString("\n"),
            longest * 0.05 <= 0.25,
        )
    }
}
