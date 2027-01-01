package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 绘光的纯数据冒烟测试：目录完整性、整曲编译、以及窗口几何在各时刻、各画幅上的数值健康度。
 *
 * 绘光最贵的部分（排版、飞行、崩解）全是 t 的纯函数，能在 JVM 上跑；
 * 这里不校验「好不好看」，只保证每个时刻每个字都能算出有限的位置——
 * NaN / 越界一旦漏出去，屏幕上就是一整片黑或一堆字挤在角上。
 */
class LumiereProgramTest {

    private fun lines(): List<HanabiLine> = listOf(
        "夜が明けるまで" to 10.0,
        "君の声を探して" to 15.0,
        "まだ遠い夏の日" to 20.5,
        "光が満ちてゆく" to 25.0,
        "忘れないでいて" to 30.0,
        "この瞬間を" to 36.0,
        "To the edge of light" to 40.0,
    ).map { (text, start) ->
        val chars = text.codePoints().toArray().map { String(Character.toChars(it)) }
        val step = 3.4 / chars.size
        HanabiLine(
            start = start,
            end = start + 3.4,
            text = text,
            words = chars.mapIndexed { index, ch ->
                HanabiWord(ch, start + step * index, start + step * (index + 1))
            },
        )
    }

    @Test
    fun `目录是 10 族且每个光位都有可用的文字区`() {
        val profiles = LumiereCatalog.profiles
        assertEquals(10, profiles.map { it.family }.distinct().size)
        assertEquals(profiles.map { it.kind }.distinct().size, profiles.size)
        // 未知 kind 回退到目录里的第一个光位，不能是 null。
        assertEquals(profiles.first().kind, LumiereCatalog.profileOf("nope").kind)
        for (profile in profiles) {
            assertTrue("${profile.kind} 文字区越界", profile.region.cx in 0.0..1.0 && profile.region.cy in 0.0..1.0)
            assertTrue("${profile.kind} 字号越界", profile.heroSize in 0.04..0.2)
            assertTrue("${profile.kind} 区宽越界", profile.region.w in 0.2..1.0 && profile.region.h in 0.05..1.0)
        }
    }

    @Test
    fun `编译覆盖整首歌且段落与镜头首尾相接`() {
        val program = compileLumiereProgram(lines(), seed = "lumiere", duration = 46.0)
        assertEquals(46.0, program.duration, 0.001)
        assertTrue(program.paragraphs.isNotEmpty())
        assertEquals(0.0, program.paragraphs.first().startTime, 0.001)
        for (index in 1 until program.paragraphs.size) {
            val previous = program.paragraphs[index - 1]
            val current = program.paragraphs[index]
            assertEquals("第 $index 段与上一段没接上", previous.endTime, current.startTime, 0.001)
            assertTrue("第 $index 段时长非正", current.endTime > current.startTime)
        }
        // 每个镜头的 kind 都要能落到目录里的光位，且行号在本段内。
        for (paragraph in program.paragraphs) {
            assertTrue("段落没有镜头", paragraph.shots.isNotEmpty())
            for (shot in paragraph.shots) {
                assertTrue("${shot.kind} 不在目录里", LumiereCatalog.profiles.any { it.kind == shot.kind })
                for (line in shot.lineIndices) {
                    assertTrue("镜头行号越界", line in paragraph.lineIndices)
                }
            }
        }
    }

    @Test
    fun `纯音乐也编译成铺满整首的间奏镜头`() {
        val program = compileLumiereProgram(emptyList(), seed = "lumiere", duration = 100.0)
        assertTrue(program.instrumental)
        assertEquals(100.0, program.duration, 0.001)
        assertEquals(0.0, program.paragraphs.first().startTime, 0.001)
        assertEquals(100.0, program.paragraphs.last().endTime, 0.001)
        assertEquals(0, program.paragraphs.sumOf { it.lines.size })
    }

    @Test
    fun `窗口几何在横竖屏的每个时刻都给出有限的字位`() {
        val source = lines()
        val program = compileLumiereProgram(source, seed = "lumiere", duration = 46.0)
        val canvases = listOf(1080.0 to 2400.0, 2400.0 to 1080.0, 1440.0 to 3120.0)
        for ((width, height) in canvases) {
            for (paragraph in program.paragraphs) {
                // 前奏 / 间奏段落没有行：几何要能空着存在，且任何时刻都不越界。
                if (paragraph.lines.isEmpty()) {
                    val empty = LumiereWindowGeometry(
                        widthPx = width,
                        heightPx = height,
                        lines = emptyList(),
                        heroPx = 0.1 * height,
                        region = Region(0.5, 0.5, 0.7, 0.3),
                        typography = WindowTypography.HORIZONTAL,
                        measurer = MonospaceMeasurer,
                        seed = "lumiere:${paragraph.id}",
                    )
                    val range = empty.activeRange(paragraph.startTime)
                    assertTrue("空段落的活动范围非空", range.high < range.low)
                    empty.buildProtection(paragraph.startTime, range.current, range.low, arrayOfNulls(0))
                    continue
                }
                val lead = resolveLumiereLeadShot(
                    paragraph.shots.map { LumiereLayoutShot(LumiereCatalog.profileOf(it.kind), it.lineIndices.map { line -> line - paragraph.lineIndices.first() }) },
                ).profile
                val geometry = LumiereWindowGeometry(
                    widthPx = width,
                    heightPx = height,
                    lines = paragraph.lines,
                    heroPx = lead.heroSize * height,
                    region = lead.region,
                    typography = lead.typography,
                    typographyOfLine = lumiereTypographyOfLine(
                        paragraph.shots.map { LumiereLayoutShot(LumiereCatalog.profileOf(it.kind), it.lineIndices.map { line -> line - paragraph.lineIndices.first() }) },
                    ),
                    decay = lead.decay,
                    neighbors = 2,
                    measurer = MonospaceMeasurer,
                    seed = "lumiere:${paragraph.id}",
                )
                assertTrue("${width}x$height 没有排出行", geometry.geoms.isNotEmpty())
                // 每 0.2 秒采一帧，覆盖整段（含段落转场后的重叠区）。
                var time = paragraph.startTime - 1.0
                while (time <= paragraph.endTime + 1.0) {
                    val range = geometry.activeRange(time)
                    assertTrue("活动范围越界", range.low >= 0 && range.high < geometry.geoms.size)
                    for (index in range.low..range.high) {
                        val geom = geometry.geoms[index]
                        val transform = geometry.lineTransform(index, time)
                        assertTrue("行位非有限", transform.x.isFinite() && transform.y.isFinite())
                        assertTrue("行缩放非有限", transform.scale.isFinite() && transform.scale > 0)
                        for (glyph in geom.glyphs) {
                            val local = geometry.glyphLocal(geom, glyph, time, transform)
                            assertTrue("${geom.info.line.text} 字位非有限", local.x.isFinite() && local.y.isFinite())
                            assertTrue("字缩放非有限", local.scale.isFinite() && local.scale > 0)
                            // 亚像素级偏出画面是正常的（崩解），但不能飞到几屏之外。
                            assertTrue("字飞太远", abs(local.x) < width * 4 && abs(local.y) < height * 4)
                        }
                    }
                    time += 0.2
                }
            }
        }
    }

    /**
     * 以 16 ms 步进扫一遍第一段：当前行只能往前走，任何一个字都不能在两帧之间瞬移。
     *
     * 真机上「抽搐」的两个来源都能被这条抓到——行索引来回跳、字的位置被别的时钟重算。
     * 阈值放宽到 0.35 屏高：换行滑动与崩解漂移都是几秒的缓动，单帧位移远小于它。
     */
    @Test
    fun `时间前进时当前行不回退，字位不瞬移`() {
        val program = compileLumiereProgram(lines(), "lumiere-motion", LumiereParams(), 60.0)
        val paragraph = program.paragraphs.first { it.lines.isNotEmpty() }
        val shots = paragraph.shots.map {
            LumiereLayoutShot(
                LumiereCatalog.profileOf(it.kind),
                it.lineIndices.map { line -> line - paragraph.lineIndices.first() },
            )
        }
        val lead = resolveLumiereLeadShot(shots).profile
        val width = 1080.0
        val height = 2400.0
        val geometry = LumiereWindowGeometry(
            widthPx = width,
            heightPx = height,
            lines = paragraph.lines,
            heroPx = lead.heroSize * height,
            region = lead.region,
            typography = lead.typography,
            typographyOfLine = lumiereTypographyOfLine(shots),
            decay = lead.decay,
            neighbors = 2,
            measurer = MonospaceMeasurer,
            seed = "lumiere-motion:${paragraph.id}",
        )

        val previous = HashMap<Long, Pair<Double, Double>>()
        var previousLine = -1
        var time = paragraph.startTime
        while (time <= paragraph.endTime + 2.0) {
            val line = geometry.currentLine(time)
            assertTrue("当前行回退：$previousLine -> $line @${"%.2f".format(time)}", line >= previousLine)
            previousLine = line
            val range = geometry.activeRange(time)
            for (index in range.low..range.high) {
                val geom = geometry.geoms[index]
                val transform = geometry.lineTransform(index, time)
                for (glyph in geom.glyphs) {
                    val local = geometry.glyphLocal(geom, glyph, time, transform)
                    val x = transform.x + local.x
                    val y = transform.y + local.y
                    val key = (index.toLong() shl 20) or glyph.index.toLong()
                    previous[key]?.let { (px, py) ->
                        val step = kotlin.math.hypot(x - px, y - py)
                        assertTrue(
                            "字瞬移 ${"%.1f".format(step)}px：“${geom.info.line.text}”#$glyph.index @${"%.2f".format(time)}",
                            step < height * 0.35,
                        )
                    }
                    previous[key] = x to y
                }
            }
            time += 0.016
        }
    }

    /**
     * 段落层帧（对齐上游 `lumiereSceneFrames.ts`）：出场窗口单层套 exit 帧、熄灯外层 alpha 例外保持 1；
     * 进入窗口两层交叉渐变（上一段停在出场终点帧淡出、新段套 enter 帧淡入）；关掉转场时只有一层。
     */
    @Test
    fun `段落层帧在出场与进入窗口里按转场帧合成`() {
        val compiled = compileLumiereProgram(lines(), "lumiere-transition", LumiereParams(), 46.0)
        val n = compiled.paragraphs.size
        assertTrue("需要至少两个段落", n >= 2)
        val kinds = listOf(
            LumiereTransitionKind.LIGHTS_OUT,
            LumiereTransitionKind.FLARE_CUT,
            LumiereTransitionKind.FOCUS_PULL,
        )
        val paragraphs = compiled.paragraphs.mapIndexed { index, paragraph ->
            if (index == n - 1) {
                paragraph.copy(transitionOut = null)
            } else {
                val next = compiled.paragraphs[index + 1]
                val kind = kinds[index % kinds.size]
                val duration = lumiereTransitionDuration(kind, next.startTime - paragraph.endTime)
                paragraph.copy(
                    transitionOut = LumiereTransitionOut(
                        kind = kind,
                        startTime = maxOf(paragraph.startTime, next.startTime - duration),
                        endTime = next.startTime,
                    ),
                )
            }
        }
        val program = LumiereProgram(
            seed = compiled.seed,
            instrumental = compiled.instrumental,
            paragraphGapThreshold = compiled.paragraphGapThreshold,
            duration = compiled.duration,
            lyricEndTime = compiled.lyricEndTime,
            paragraphs = paragraphs,
        )
        for (index in 0 until n - 1) {
            val paragraph = paragraphs[index]
            val next = paragraphs[index + 1]
            val out = paragraph.transitionOut!!

            // 出场窗口中点：单层套 exit 帧；熄灯（lights-out）外层 alpha 保持 1。
            val exitTime = (out.startTime + out.endTime) * 0.5
            val exitFrames = resolveLumiereSceneFrames(program, exitTime, transitionsEnabled = true)
            assertEquals(index, exitFrames.activeIndex)
            assertEquals(1, exitFrames.layers.size)
            val exitLayer = exitFrames.layers[0]
            val exitFrame = lumiereTransitionFrame(out.kind, false, 0.5)
            assertEquals(index, exitLayer.index)
            assertEquals(
                if (out.kind == LumiereTransitionKind.LIGHTS_OUT) 1.0 else exitFrame.alpha,
                exitLayer.alpha,
                1e-9,
            )
            assertEquals(exitFrame.scale, exitLayer.scale, 1e-9)
            assertEquals(exitFrame.blur, exitLayer.blur, 1e-9)

            // 进入窗口中点：下层上一段停在出场终点帧淡出，上层新段套 enter 帧。
            val enterDuration = resolveLumiereEnterDuration(out.kind, out.startTime, out.endTime)
            val enterTime = next.startTime + enterDuration * 0.5
            val enterFrames = resolveLumiereSceneFrames(program, enterTime, transitionsEnabled = true)
            assertEquals(index + 1, enterFrames.activeIndex)
            assertEquals(2, enterFrames.layers.size)
            val weight = lumiereSmooth(0.5)
            val peakFrame = lumiereTransitionFrame(out.kind, false, 1.0)
            val peakAlpha = if (out.kind == LumiereTransitionKind.LIGHTS_OUT) 1.0 else peakFrame.alpha
            val enterFrame = lumiereTransitionFrame(out.kind, true, 0.5)
            val previousLayer = enterFrames.layers[0]
            assertEquals(index, previousLayer.index)
            assertEquals(peakAlpha * (1.0 - weight), previousLayer.alpha, 1e-9)
            assertEquals(peakFrame.scale, previousLayer.scale, 1e-9)
            assertEquals(peakFrame.blur, previousLayer.blur, 1e-9)
            val currentLayer = enterFrames.layers[1]
            assertEquals(index + 1, currentLayer.index)
            assertEquals(minOf(enterFrame.alpha, weight), currentLayer.alpha, 1e-9)
            assertEquals(enterFrame.scale, currentLayer.scale, 1e-9)
            assertEquals(enterFrame.blur, currentLayer.blur, 1e-9)
        }

        // 关掉转场：一律单层、无变换。
        val off = resolveLumiereSceneFrames(program, paragraphs[0].transitionOut!!.startTime, transitionsEnabled = false)
        assertEquals(1, off.layers.size)
        assertEquals(1.0, off.layers[0].alpha, 1e-9)
        assertEquals(1.0, off.layers[0].scale, 1e-9)
        assertEquals(0.0, off.layers[0].blur, 1e-9)
    }

    /** 等宽假字：中文 1em、拉丁 0.55em，字距 4%。 */
    private object MonospaceMeasurer : LumiereTextMeasurer {
        override fun spacing(px: Double): Double = px * 0.04

        override fun natural(text: String, px: Double): Double =
            text.codePoints().toArray().sumOf { advance(String(Character.toChars(it)), px) } +
                spacing(px) * text.codePointCount(0, text.length)

        override fun advance(char: String, px: Double): Double =
            if (char.codePointAt(0) < 0x2E80) px * 0.55 else px
    }
}
