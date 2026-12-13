package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HanabiProgramTest {

    private fun lines(): List<HanabiLine> = listOf(
        "夜が明けるまで" to 10.0,
        "君の声を探して" to 15.0,
        "まだ遠い夏の" to 20.5,
        "花火が咲いた" to 25.0,
        "忘れないで" to 30.0,
        "この瞬間を" to 36.0,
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
    fun `目录是 10 族 50 个预设且未知 kind 有回退`() {
        assertEquals(50, HanabiCatalog.profiles.size)
        assertEquals(10, HanabiCatalog.profiles.map { it.family }.distinct().size)
        assertEquals(HanabiCatalog.profiles.map { it.kind }.distinct().size, HanabiCatalog.profiles.size)
        assertEquals("uchiage-kiku", HanabiCatalog.profileOf("nope").kind)
        for (profile in HanabiCatalog.profiles) {
            assertNotNull("${profile.kind} 没有主烟花", profile.burst)
            assertTrue("${profile.kind} 文字区越界", profile.region.cx in 0.0..1.0 && profile.region.cy in 0.0..1.0)
            assertTrue("${profile.kind} 字号越界", profile.text.heroSize in 0.06..0.2)
        }
    }

    @Test
    fun `编译覆盖整首歌且段落与镜头首尾相接`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        assertEquals(42.0, program.duration, 0.001)
        assertTrue(program.paragraphs.isNotEmpty())
        assertEquals(0.0, program.paragraphs.first().startTime, 0.001)
        for (index in 1 until program.paragraphs.size) {
            assertEquals(
                "段落 $index 起点没接上一段终点",
                program.paragraphs[index - 1].endTime,
                program.paragraphs[index].startTime,
                1e-6,
            )
        }
        assertEquals(42.0, program.paragraphs.last().endTime, 1e-6)
        for (paragraph in program.paragraphs) {
            assertTrue("段落没有镜头", paragraph.shots.isNotEmpty())
            assertEquals(paragraph.startTime, paragraph.shots.first().startTime, 1e-6)
            assertEquals(paragraph.endTime, paragraph.shots.last().endTime, 1e-6)
            for (index in 1 until paragraph.shots.size) {
                assertEquals(paragraph.shots[index - 1].endTime, paragraph.shots[index].startTime, 1e-6)
            }
            for (shot in paragraph.shots) {
                assertTrue("镜头时间倒挂 ${shot.id}", shot.endTime > shot.startTime)
                assertTrue("镜头 ${shot.id} 未落到目录里", HanabiCatalog.hasProfile(shot.kind))
            }
        }
    }

    @Test
    fun `非间奏镜头的切片能解析回文字`() {
        val source = lines()
        val map = source.mapIndexed { index, line -> index to line }.toMap()
        val program = HanabiProgramCompiler.compile(source, seed = "hanabi")
        var checked = 0
        for (paragraph in program.paragraphs) {
            for (shot in paragraph.shots) {
                if (shot.isBridge) {
                    assertTrue(shot.slices.isEmpty())
                    continue
                }
                val line = HanabiProgramCompiler.shotLine(map, shot.slices)
                assertNotNull("镜头 ${shot.id} 没有文字", line)
                assertTrue("镜头 ${shot.id} 文字为空", line!!.text.isNotBlank())
                assertTrue(line.words.isNotEmpty())
                checked += 1
            }
        }
        assertTrue("一个文字镜头都没有", checked > 0)
    }

    @Test
    fun `同样的歌词与种子编译结果逐字段一致`() {
        val a = HanabiProgramCompiler.compile(lines(), seed = "hanabi")
        val b = HanabiProgramCompiler.compile(lines(), seed = "hanabi")
        assertEquals(a.paragraphs.size, b.paragraphs.size)
        a.paragraphs.zip(b.paragraphs).forEach { (x, y) ->
            assertEquals(x.kind, y.kind)
            assertEquals(x.shots.map { it.kind }, y.shots.map { it.kind })
            assertEquals(x.shots.map { it.startTime }, y.shots.map { it.startTime })
        }
    }

    @Test
    fun `纯音乐也能铺满时间轴`() {
        val program = HanabiProgramCompiler.compile(emptyList(), seed = "hanabi", duration = 120.0)
        assertTrue(program.instrumental)
        assertEquals(120.0, program.duration, 1e-6)
        assertTrue(program.paragraphs.all { it.kind == ParagraphKind.BREAK })
        assertTrue(program.paragraphs.all { it.shots.all { shot -> shot.isBridge } })
        assertEquals(0.0, program.paragraphs.first().startTime, 1e-6)
        assertEquals(120.0, program.paragraphs.last().endTime, 1e-6)
    }

    @Test
    fun `时间线在镜头边界上升与旋转都连续`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        val paragraph = program.paragraphs.first { it.shots.size >= 2 }
        val shots = paragraph.shots.map {
            HanabiTimeline.TimelineShot(
                startTime = it.startTime,
                endTime = it.endTime,
                firstSung = if (it.isBridge) null else it.startTime + 0.4,
                lastSungEnd = if (it.isBridge) null else it.endTime - 0.4,
                isBridge = it.isBridge,
                camera = HanabiCatalog.profileOf(it.kind).camera,
            )
        }
        val durations = shots.map { it.endTime - it.startTime }
        val (angles, drift) = HanabiTimeline.planSpin(durations, 1.0, 1.0) { 0.5 }
        val timeline = HanabiTimeline.build(
            shots,
            HanabiTimeline.Options(
                unitStart = paragraph.startTime,
                unitEnd = paragraph.endTime,
                height = 891.0,
                riseSpeed = 1.0,
                motion = 1.0,
                spinAngles = angles,
                spinDrift = drift,
            ),
        )
        for (index in 1 until shots.size) {
            val boundary = shots[index].startTime
            val left = timeline.rise(boundary - 1e-3)
            val right = timeline.rise(boundary + 1e-3)
            assertTrue("rise 在边界跳变：$left -> $right", kotlin.math.abs(left - right) < 2.0)
            val spinLeft = timeline.spin(boundary - 1e-3)
            val spinRight = timeline.spin(boundary + 1e-3)
            assertTrue("spin 在边界跳变：$spinLeft -> $spinRight", kotlin.math.abs(spinLeft - spinRight) < 0.01)
        }
    }

    @Test
    fun `副歌权重在副歌段内亮起、段外收回`() {
        val spans = listOf(HanabiChorusSpan(10.0, 20.0))
        assertEquals(0.0, hanabiChorusWeight(spans, 5.0), 1e-6)
        assertEquals(1.0, hanabiChorusWeight(spans, 15.0), 1e-6)
        assertEquals(0.0, hanabiChorusWeight(spans, 24.0), 1e-6)
        assertTrue(hanabiScreenBloomStrength(0.8, 1.3, 1.0) > hanabiScreenBloomStrength(0.8, 1.3, 0.0))
    }
}
