package dev.folia.domain.lyrics.diorama

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 上游 dioramaMoteField.ts：背景尘埃的滑动窗口环形缓冲（纯数据写入）。

fun extendDioramaFrame(frame: DioramaFrame, steps: Int): DioramaFrame {
    if (steps == 0) return frame
    return frame.copy(
        position = Vec3(
            frame.position.x + frame.forward.x * DioramaConst.STEP_DISTANCE * steps,
            frame.position.y + frame.forward.y * DioramaConst.STEP_DISTANCE * steps,
            frame.position.z + frame.forward.z * DioramaConst.STEP_DISTANCE * steps,
        ),
    )
}

/** 环形缓冲槽位（上游 `dioramaMoteSlot`）。 */
fun dioramaMoteSlot(line: Int): Int {
    val mod = line % DioramaConst.MOTE_WINDOW_LINES
    return if (mod < 0) mod + DioramaConst.MOTE_WINDOW_LINES else mod
}

private fun radicalInverse(index: Int, base: Int): Double {
    var result = 0.0
    var fraction = 1.0 / base
    var i = index
    while (i > 0) {
        result += (i % base) * fraction
        i = floor(i.toDouble() / base).toInt()
        fraction /= base
    }
    return result
}

private const val MOTE_INNER_RADIUS = 2.4
private const val MOTE_RADIAL_SPAN = 5.2
private const val MOTE_VERTICAL_SQUASH = 0.64

/** 写一行的尘埃进它的环形槽（上游 `writeDioramaMoteLine`）。 */
fun writeDioramaMoteLine(
    out: FloatArray,
    frame: DioramaFrame,
    line: Int,
    circumference: Int,
    radial: Int,
    seed: Int,
) {
    val base = seed.toDouble()
    val goldenAngle = Math.PI * (3.0 - sqrt(5.0))
    val twoPi = Math.PI * 2.0
    val phase = DioramaConst.seededUnit(base + 991) * twoPi
    val total = circumference * radial
    var write = dioramaMoteSlot(line) * total * 3
    for (ri in 0 until radial) {
        for (ci in 0 until circumference) {
            val p = ri * circumference + ci
            val s = base + line * 131 + p * 17
            val stratum = (ri + 0.35 + DioramaConst.seededUnit(s + 4) * 0.3) / radial
            val radius = MOTE_INNER_RADIUS + sqrt(stratum) * MOTE_RADIAL_SPAN
            val angle = phase + (line + ri) * goldenAngle +
                (ci.toDouble() / circumference) * twoPi +
                (DioramaConst.seededUnit(s + 3) - 0.5) * (twoPi / circumference)
            val depth = (radicalInverse(p + 1, 2) + (DioramaConst.seededUnit(s + 2) - 0.5) / total - 0.5) *
                DioramaConst.STEP_DISTANCE
            val point = composeLocal(frame, kotlin.math.cos(angle) * radius, kotlin.math.sin(angle) * radius * MOTE_VERTICAL_SQUASH, depth)
            out[write] = point.x.toFloat()
            out[write + 1] = point.y.toFloat()
            out[write + 2] = point.z.toFloat()
            write += 3
        }
    }
}

/**
 * 每帧回收尘埃窗口（上游 `recycleDioramaMoteWindow`）：
 * 行范围 `globalIndex-2 .. globalIndex+5`，槽位 = line mod 8；只有槽位里记录的行号变了才重写。
 */
fun recycleDioramaMoteWindow(
    out: FloatArray,
    writtenSlots: IntArray,
    sequencer: SequencerState,
    globalIndex: Int,
    circumference: Int,
    radial: Int,
): Boolean {
    var changed = false
    val total = totalGlobalLines(sequencer)
    if (total <= 0) return false
    for (line in globalIndex - DioramaConst.MOTE_LINES_BEHIND..globalIndex + DioramaConst.MOTE_LINES_AHEAD) {
        val slot = dioramaMoteSlot(line)
        if (writtenSlots[slot] == line) continue
        writtenSlots[slot] = line
        val anchorLine = min(max(line, 0), total - 1)
        val resolved = resolveGlobal(sequencer, anchorLine) ?: continue
        val frame = extendDioramaFrame(resolved.frame, line - anchorLine)
        writeDioramaMoteLine(out, frame, line, circumference, radial, resolved.segment.seed)
        changed = true
    }
    return changed
}
