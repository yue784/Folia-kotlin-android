package dev.folia.domain.lyrics.diorama

import kotlin.math.max
import kotlin.math.min

// 上游 dioramaBeatRipples.ts：智能动感（拍点涟漪 + 当前字跳动）。

const val DIORAMA_BEAT_RIPPLE_STRENGTH = 1.6
const val DIORAMA_DOWNBEAT_RIPPLE_STRENGTH = 2.2
const val DIORAMA_LYRIC_HOP_BEAT = 0.25
const val DIORAMA_LYRIC_HOP_DOWNBEAT = 0.4
const val DIORAMA_LYRIC_HOP_MAX = 0.8
const val DIORAMA_LOW_BEAT_SHARE = 0.5

data class DioramaBeatCounter(var beats: Int = 0, var downbeats: Int = 0, var synced: Boolean = false)

data class DioramaBeatTriggers(val beat: Boolean, val downbeat: Boolean)

fun stepDioramaBeatCounter(counter: DioramaBeatCounter, firedBeats: Int, firedDownbeats: Int): DioramaBeatTriggers {
    val newBeats = if (counter.synced) firedBeats - counter.beats else 0
    val newDownbeats = if (counter.synced) firedDownbeats - counter.downbeats else 0
    counter.beats = firedBeats
    counter.downbeats = firedDownbeats
    counter.synced = true
    return DioramaBeatTriggers(beat = newBeats - newDownbeats > 0, downbeat = newDownbeats > 0)
}

/** 节拍呼吸脉冲（上游 `resolveDioramaBeatClusterPulse`）。 */
fun resolveDioramaBeatClusterPulse(beat: Double, downbeat: Double): Double = min(
    DioramaConst.PARTICLE_AUDIO_SCALE_MAX,
    1.0 + max(0.0, beat) * 0.2 + max(0.0, downbeat) * 0.28,
)

/** 一次拍点触发的涟漪（上游 `resolveDioramaBeatRipple`，无重音数据时 gain=1、普通拍走中尺度）。 */
data class DioramaBeatRipple(val index: Int, val strength: Double)

fun resolveDioramaBeatRipple(
    kind: String,
    lowTone: Boolean,
    intensity: Double,
    gain: Double = 1.0,
): DioramaBeatRipple = if (kind == "downbeat") {
    DioramaBeatRipple(index = 0, strength = DIORAMA_DOWNBEAT_RIPPLE_STRENGTH * intensity * gain)
} else {
    DioramaBeatRipple(
        index = if (lowTone) 0 else 1,
        strength = DIORAMA_BEAT_RIPPLE_STRENGTH * intensity * gain,
    )
}

/** 正在唱的字随拍跳动的高度（行高的倍数；上游 `resolveDioramaLyricHop`）。 */
fun resolveDioramaLyricHop(beat: Double, downbeat: Double): Double = min(
    DIORAMA_LYRIC_HOP_MAX,
    max(0.0, beat) * DIORAMA_LYRIC_HOP_BEAT + max(0.0, downbeat) * DIORAMA_LYRIC_HOP_DOWNBEAT,
)
