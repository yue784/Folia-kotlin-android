package dev.folia.domain.lyrics.hanabi

/**
 * 上游 `hanabiSceneFrames.ts` 的移植：某一时刻哪些段落场景在画、各自套什么帧。
 * 纯函数，只由 program 与时间决定。
 *
 * 段落首尾相接，所以任何时刻只有「当前段落」一个场景，外加边界之后的进入窗口里正在退出的上一段：
 *   - 出场窗口（transitionOut.startTime..边界）：当前段套 resolveFrame('exit')；
 *   - 进入窗口（边界之后 enterDuration 秒）：新段套 resolveFrame('enter')，同时与出场接着往下走的
 *     上一段交叉渐变，边界两侧的画面是连续的。
 */
object HanabiSceneFrames {

    class Layer(
        val index: Int,
        val alpha: Double,
        val scale: Double,
        val blur: Double,
        val y: Double,
        val rotation: Double,
    )

    class Frames(val activeIndex: Int, val layers: List<Layer>)

    private val IDLE = Layer(-1, 1.0, 1.0, 0.0, 0.0, 0.0)

    /** beyondBoundary：边界之后还在淡出的旧段落，出场进度接着走过 1。 */
    private fun exitFrameOf(
        program: HanabiProgram,
        index: Int,
        time: Double,
        beyondBoundary: Boolean = false,
    ): HanabiTransitions.Frame {
        val out = program.paragraphs.getOrNull(index)?.transitionOut ?: return HanabiTransitions.Frame()
        if (time < out.startTime) return HanabiTransitions.Frame()
        val progress = (time - out.startTime) / maxOf(out.endTime - out.startTime, 1e-3)
        return HanabiTransitions.resolveFrame(
            out.kind,
            HanabiTransitions.Phase.EXIT,
            if (beyondBoundary) progress else minOf(progress, 1.0),
        )
    }

    /** transitionsEnabled 为 false（静态模式）时段落之间硬切。 */
    fun resolve(program: HanabiProgram, time: Double, transitionsEnabled: Boolean = true): Frames {
        if (program.paragraphs.isEmpty()) return Frames(-1, emptyList())
        val activeIndex = HanabiProgramCompiler.paragraphIndexAt(program, time)
        if (!transitionsEnabled) {
            return Frames(activeIndex, listOf(Layer(activeIndex, 1.0, 1.0, 0.0, 0.0, 0.0)))
        }
        val paragraph = program.paragraphs[activeIndex]
        val current = exitFrameOf(program, activeIndex, time)
        val layers = ArrayList<Layer>(2)

        val previousOut = if (activeIndex > 0) program.paragraphs[activeIndex - 1].transitionOut else null
        if (previousOut != null) {
            val enterDuration = HanabiTransitions.enterDuration(previousOut.kind, previousOut.startTime, previousOut.endTime)
            val progress = (time - paragraph.startTime) / enterDuration
            if (progress >= 0 && progress < 1) {
                val enter = HanabiTransitions.resolveFrame(previousOut.kind, HanabiTransitions.Phase.ENTER, progress)
                val weight = HanabiEase.smooth(progress)
                // 上一段的出场接着走，随进入进度淡掉。
                val leaving = exitFrameOf(program, activeIndex - 1, time, true)
                if (leaving.alpha * (1 - weight) > 0.002) {
                    layers += Layer(
                        activeIndex - 1,
                        leaving.alpha * (1 - weight),
                        leaving.scale, leaving.blur, leaving.y, leaving.rotation,
                    )
                }
                layers += Layer(
                    activeIndex,
                    minOf(enter.alpha, weight) * current.alpha,
                    enter.scale * current.scale,
                    maxOf(enter.blur, current.blur),
                    enter.y + current.y,
                    enter.rotation + current.rotation,
                )
                return Frames(activeIndex, layers)
            }
        }
        layers += Layer(activeIndex, current.alpha, current.scale, current.blur, current.y, current.rotation)
        return Frames(activeIndex, layers)
    }
}
