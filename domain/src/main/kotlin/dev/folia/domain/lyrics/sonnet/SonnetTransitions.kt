package dev.folia.domain.lyrics.sonnet

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 商籁段落/镜头转场，逐条移植自上游 `sonnetTransitions.ts` / `sonnetSceneFrame.ts`。
 *
 * 上游转场是纯时间函数：`fast-blur`、`mono-glitch`、`camera-pull` 三种；镜头边界还有
 * 0.14–0.24s 的进入/退出。这里输出 alpha/blur/glitch 参数，渲染层目前只应用 alpha
 * （Compose 端的模糊/撕裂后续再接）。
 */
data class SonnetTransitionFrame(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val scale: Double = 1.0,
    val rotation: Double = 0.0,
    val alpha: Double = 1.0,
    val blur: Double = 0.0,
    val glitch: Double = 0.0,
    val glitchSeed: Double = 0.0,
) {
    val isIdle: Boolean
        get() = alpha == 1.0 && blur == 0.0 && glitch == 0.0 && scale == 1.0 && rotation == 0.0
}

object SonnetTransitions {

    private val IDLE = SonnetTransitionFrame()

    private fun boundaryKind(seed: Long, boundaryIndex: Int): SonnetTransitionKind {
        val mixed = (seed xor ((boundaryIndex + 1L) * 0x9e3779b1L)) and 0xFFFFFFFFL
        return SonnetTransitionKind.entries[(mixed % SonnetTransitionKind.entries.size).toInt()]
    }

    private fun effectFrame(
        kind: SonnetTransitionKind,
        enter: Boolean,
        progress: Double,
        seed: Long,
    ): SonnetTransitionFrame {
        val linear = SonnetCamera.clamp01(progress)
        val eased = SonnetCamera.easeInOut(linear)
        val amount = if (enter) 1 - eased else eased
        return when (kind) {
            SonnetTransitionKind.FAST_BLUR -> SonnetTransitionFrame(
                alpha = if (enter) 1 - amount * 0.82 else 1 - amount,
                blur = amount * 14,
            )
            SonnetTransitionKind.MONO_GLITCH -> {
                val step = floor(linear * 14).toInt()
                SonnetTransitionFrame(
                    alpha = if (!enter && linear > 0.86) 1 - (linear - 0.86) / 0.14 else 1.0,
                    glitch = amount,
                    glitchSeed = seed * 0.0001 + step * 0.173,
                )
            }
            SonnetTransitionKind.CAMERA_PULL -> SonnetTransitionFrame(
                alpha = if (enter) 1 - amount * 0.72 else 1 - amount,
            )
        }
    }

    private fun shotTransitionFrame(
        shots: List<SonnetShot>,
        activeShotIndex: Int,
        time: Double,
        enabled: Boolean,
        seed: Long,
    ): SonnetTransitionFrame {
        if (!enabled || shots.size < 2) return IDLE
        val current = shots.getOrNull(activeShotIndex) ?: return IDLE
        if (activeShotIndex > 0) {
            val previous = shots[activeShotIndex - 1]
            val duration = min(0.24, max(0.14, (current.start - previous.start) * 0.18))
            if (time <= current.start + duration) {
                return effectFrame(
                    boundaryKind(seed, activeShotIndex - 1),
                    enter = true,
                    progress = (time - current.start) / max(0.001, duration),
                    seed = seed + activeShotIndex * 97L,
                )
            }
        }
        val next = shots.getOrNull(activeShotIndex + 1) ?: return IDLE
        val duration = min(0.24, max(0.14, (next.start - current.start) * 0.18))
        val transitionStart = next.start - duration
        if (time < transitionStart) return IDLE
        return effectFrame(
            boundaryKind(seed, activeShotIndex),
            enter = false,
            progress = (time - transitionStart) / max(0.001, duration),
            seed = seed + (activeShotIndex + 1) * 97L,
        )
    }

    /**
     * 某段落的转场随机种子，与上游 `hashSonnetSeed(\`${program.seed}:${scene.paragraph.id}:transition-frame\`)`
     * 同源：上游段落 id 固定为 `sonnet-p${index}`（见 `sonnetProgram.ts`），所以只依赖 program.seed 与段落序号。
     */
    fun sceneSeed(program: SonnetProgram, paragraphIndex: Int): Long {
        if (program.paragraphs.getOrNull(paragraphIndex) == null) return 0L
        return SonnetRandom.hash("${program.seed}:sonnet-p$paragraphIndex:transition-frame")
    }

    /** 段落场景当前的转场帧：优先镜头转场，其次段落入场/出场。 */
    fun sceneFrame(
        program: SonnetProgram,
        paragraphIndex: Int,
        visibleShotIndex: Int,
        time: Double,
        enabled: Boolean = true,
    ): SonnetTransitionFrame {
        val seed = sceneSeed(program, paragraphIndex)
        val paragraph = program.paragraphs.getOrNull(paragraphIndex) ?: return IDLE
        return sceneFrame(program, paragraphIndex, visibleShotIndex, time, enabled, seed)
    }

    /** 同上，使用调用方缓存的 [seed]（避免每帧重算字符串哈希）。 */
    fun sceneFrame(
        program: SonnetProgram,
        paragraphIndex: Int,
        visibleShotIndex: Int,
        time: Double,
        enabled: Boolean,
        seed: Long,
    ): SonnetTransitionFrame {
        val paragraph = program.paragraphs.getOrNull(paragraphIndex) ?: return IDLE
        val previous = program.paragraphs.getOrNull(paragraphIndex - 1)
        // 上游 enterDuration 来自上一段 `transitionOut` 的实际区间（夹在段落自身时长内）。
        val enterDuration = if (previous != null && previous.transitionDuration > 0) {
            val transitionStart = max(previous.start, paragraph.start - previous.transitionDuration)
            max(0.16, min(0.3, paragraph.start - transitionStart))
        } else {
            0.0
        }
        val entering = enabled && previous != null && previous.transitionDuration > 0 &&
            time >= paragraph.start && time <= paragraph.start + enterDuration
        val paragraphFrame = if (entering) {
            effectFrame(
                previous.transition,
                enter = true,
                progress = (time - paragraph.start) / max(0.001, enterDuration),
                seed = seed,
            )
        } else {
            val next = program.paragraphs.getOrNull(paragraphIndex + 1)
            if (enabled && next != null && paragraph.transitionDuration > 0) {
                val transitionStart = max(paragraph.start, next.start - paragraph.transitionDuration)
                if (time >= transitionStart) {
                    effectFrame(
                        paragraph.transition,
                        enter = false,
                        progress = (time - transitionStart) / max(0.001, next.start - transitionStart),
                        seed = seed,
                    )
                } else {
                    IDLE
                }
            } else {
                IDLE
            }
        }
        val shotFrame = shotTransitionFrame(
            paragraph.shots,
            visibleShotIndex,
            time,
            enabled,
            seed,
        )
        return if (!shotFrame.isIdle) shotFrame else paragraphFrame
    }
}
