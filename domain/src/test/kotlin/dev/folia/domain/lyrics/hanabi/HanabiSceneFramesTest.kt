package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 段落帧解析（上游 `hanabiSceneFrames.ts`）：任一时刻画哪几层、每层套什么帧。
 *
 * 这段逻辑决定「转场有没有交叉渐变、旧画面会不会在边界上一下停住」，
 * 出问题会表现成硬切或闪一下，靠肉眼看一遍很难定位，所以在这里锁住。
 */
class HanabiSceneFramesTest {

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

    private val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)

    @Test
    fun `段落中间只有当前段一层`() {
        val paragraph = program.paragraphs.first()
        val frames = HanabiSceneFrames.resolve(program, (paragraph.startTime + paragraph.endTime) / 2, true)
        assertEquals(0, frames.activeIndex)
        assertEquals(1, frames.layers.size)
        assertEquals(1.0, frames.layers[0].alpha, 1e-6)
        assertEquals(1.0, frames.layers[0].scale, 1e-6)
        assertEquals(0.0, frames.layers[0].blur, 1e-6)
    }

    @Test
    fun `进入窗口里旧段接着退场、新段淡入且两层都在`() {
        val next = program.paragraphs[1]
        val out = program.paragraphs[0].transitionOut
        val enterDuration = HanabiTransitions.enterDuration(out!!.kind, out.startTime, out.endTime)
        val time = next.startTime + enterDuration * 0.5
        val frames = HanabiSceneFrames.resolve(program, time, true)
        assertEquals(1, frames.activeIndex)
        assertEquals("进入窗口里应该有旧段与新段两层", 2, frames.layers.size)
        assertEquals(0, frames.layers[0].index)
        assertEquals(1, frames.layers[1].index)
        for (layer in frames.layers) {
            assertTrue("alpha 越界：${layer.alpha}", layer.alpha in 0.0..1.0)
            assertTrue("blur 为负：${layer.blur}", layer.blur >= 0.0)
        }
        // 旧段在下、新段在上：旧段的 alpha 已被进入权重压过，新段正在涨起来。
        assertTrue(frames.layers[0].alpha <= frames.layers[1].alpha + 0.35)
        assertTrue("新段应该有模糊过渡", frames.layers[1].blur > 0.0 || frames.layers[1].scale != 1.0)
    }

    @Test
    fun `静态模式硬切只有一层`() {
        val next = program.paragraphs[1]
        val frames = HanabiSceneFrames.resolve(program, next.startTime + 0.05, false)
        assertEquals(1, frames.layers.size)
        assertEquals(1, frames.layers[0].index)
        assertEquals(1.0, frames.layers[0].alpha, 1e-6)
    }

    @Test
    fun `整首时间轴上任一时刻都有可画的层`() {
        var time = 0.0
        while (time <= program.duration) {
            val frames = HanabiSceneFrames.resolve(program, time, true)
            assertTrue("t=$time 没有层", frames.layers.isNotEmpty())
            assertTrue("t=$time activeIndex 越界", frames.activeIndex in program.paragraphs.indices)
            for (layer in frames.layers) {
                assertTrue("t=$time 层序号越界", layer.index in program.paragraphs.indices)
                assertTrue("t=$time alpha 越界", layer.alpha in -1e-9..1.0 + 1e-9)
            }
            time += 0.25
        }
    }
}
