package dev.folia.domain.lyrics.tempera

import kotlin.math.max
import kotlin.math.min

/**
 * 段落场景级的逐帧决策（上游 `temperaSceneFrame.ts`，纯函数）：
 * 这一帧走入场、预卷还是出场转场，场景内哪个镜头是当前镜头，以及设置改动是否需要重建场景。
 */
object TemperaSceneFrame {

    fun resolveSceneTransitionFrame(
        program: TemperaProgram,
        sceneIndex: Int,
        time: Double,
        isIncoming: Boolean,
        outgoingTransition: TemperaTransition?,
        transitionsEnabled: Boolean,
    ): TemperaTransitionFrame {
        val paragraph = program.paragraphs.getOrNull(sceneIndex)
            ?: return TemperaTransitions.IDLE_FRAME
        val previousTransition = if (sceneIndex > 0) {
            program.paragraphs.getOrNull(sceneIndex - 1)?.transitionOut
        } else {
            null
        }
        val enterDuration = if (previousTransition != null) {
            max(0.35, min(1.0, previousTransition.endTime - previousTransition.startTime))
        } else {
            0.0
        }
        // 只有色块擦除会在边界之后继续入场；其他转场已在预卷窗口里入完。
        val entering = transitionsEnabled &&
            previousTransition != null &&
            previousTransition.kind == TemperaTransitionKind.BLOCK_WIPE &&
            time >= paragraph.startTime &&
            time <= paragraph.startTime + enterDuration
        val ownFlowAngle = paragraph.shots.firstOrNull()?.flowAngle ?: 0.0
        return when {
            isIncoming && outgoingTransition != null -> TemperaTransitions.resolveEnterFrame(
                outgoingTransition.kind,
                time - outgoingTransition.startTime,
                max(0.001, outgoingTransition.endTime - outgoingTransition.startTime),
                true,
                ownFlowAngle,
            )

            entering && previousTransition != null -> TemperaTransitions.resolveEnterFrame(
                previousTransition.kind,
                time - paragraph.startTime,
                enterDuration,
                true,
                ownFlowAngle,
            )

            else -> TemperaTransitions.resolveExitFrame(paragraph, time, transitionsEnabled)
        }
    }

    /** 严格确定场景内唯一的当前镜头，避免镜内残留。 */
    fun findActiveShotIndex(shots: List<TemperaShot>, time: Double): Int {
        for (index in shots.indices.reversed()) {
            if (time >= shots[index].startTime) return index
        }
        return 0
    }

    /**
     * 哪些调参字段改变的是场景**是什么**，而不是它怎么动：
     * 镜头/逐字运动与图片位置每帧现读，不需要丢场景；图片集合变了才要重建（新 id 还没有贴图）。
     */
    fun requiresSceneRebuild(previous: TemperaTuning, next: TemperaTuning): Boolean {
        if (previous.colorMode != next.colorMode) return true
        // 渲染分辨率与定分辨率滤镜 pass 必须一起变。
        if (previous.textureResolution != next.textureResolution) return true
        // 入场节奏在排版时烘进每个字的 settleTime，不能像 glyphMotion 那样每帧现读。
        if (previous.glyphSettleStretch != next.glyphSettleStretch) return true
        if (previous.showBlocks != next.showBlocks) return true
        if (previous.showDecor != next.showDecor) return true
        if (previous.textInversion != next.textInversion) return true
        if (previous.enableTransitions != next.enableTransitions) return true
        if (previous.postProcessEnabled != next.postProcessEnabled) return true
        // 建场景时烘进每个滤镜，不能原地推送。
        if (previous.postProcessTextureCompression != next.postProcessTextureCompression) return true
        if (previous.postProcessGrain != next.postProcessGrain) return true
        if (previous.postProcessContrast != next.postProcessContrast) return true
        if (previous.postProcessRgbShift != next.postProcessRgbShift) return true
        if (previous.postProcessVignette != next.postProcessVignette) return true
        if (previous.postProcessLensDistortion != next.postProcessLensDistortion) return true
        if (previous.layerImageDepth != next.layerImageDepth) return true
        if (previous.layerImageFrequency != next.layerImageFrequency) return true
        if (previous.layerImages.size != next.layerImages.size) return true
        return previous.layerImages.indices.any { index ->
            val image = previous.layerImages[index]
            val other = next.layerImages[index]
            image.id != other.id || image.align != other.align || image.verticalAlign != other.verticalAlign
        }
    }
}
