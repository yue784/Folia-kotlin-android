package dev.folia.domain.lyrics.lumiere

import kotlin.math.floor
import kotlin.math.min

/**
 * 十字爆闪的引爆计划。移植自上游 `light/crossBurst.ts` 的 `planBursts` / `burstLightBoost`。
 *
 * 只在光位声明了 burst 的镜头里、覆盖的行中出现：按种子挑出一部分字，在被唱到的一瞬
 * （或行首一口气扫过整行）各冒出一个小十字。
 */

/** 同时存在的小十字上限。 */
const val LUMIERE_MAX_BURSTS = 14

/** 一个小十字持续多久（秒）。 */
const val LUMIERE_BURST_DURATION = 0.6

/** 「扫过」方式里相邻两个十字的间隔（秒）。 */
private const val SWEEP_STEP = 0.07

/** 一次引爆。 */
class LumiereBurstTrigger(
    val lineIndex: Int,
    val glyphIndex: Int,
    val time: Double,
    /** 尺寸倍率（随机）。 */
    val size: Double,
    /** 相对字心的上下偏移（以字号为单位）。 */
    val dy: Double,
)

/**
 * 按光位的 burst 规则挑出引爆的字与时刻（纯函数，按种子确定）。
 *
 * @param glyphTimesOf 第 lineIndex 行可见字（非空白）的序号与点亮时刻
 */
fun planLumiereBursts(
    spec: BurstSpec,
    lineCount: Int,
    glyphTimesOf: (Int) -> List<Pair<Int, Double>>,
    seed: String,
): List<LumiereBurstTrigger> {
    val triggers = ArrayList<LumiereBurstTrigger>()
    val every = maxOf(1, spec.every)
    for (lineIndex in 0 until lineCount) {
        if (lineIndex < spec.offset || (lineIndex - spec.offset) % every != 0) continue
        val glyphs = glyphTimesOf(lineIndex)
        if (glyphs.isEmpty()) continue
        val rng = LumiereRng("$seed:burst:$lineIndex")
        val chosen = ArrayList(glyphs.filter { rng.next() < spec.density })
        // 至少一个：密度低、行又短时也要有。
        if (chosen.isEmpty()) chosen += glyphs[floor(rng.next() * glyphs.size).toInt().coerceIn(0, glyphs.size - 1)]
        val sweepStart = glyphs.first().second
        chosen.forEachIndexed { order, glyph ->
            triggers += LumiereBurstTrigger(
                lineIndex = lineIndex,
                glyphIndex = glyph.first,
                time = if (spec.mode == BurstMode.SWEEP) sweepStart + order * SWEEP_STEP else glyph.second,
                size = 0.7 + rng.next() * 0.6,
                dy = (rng.next() - 0.5) * 0.9,
            )
        }
    }
    return triggers.sortedBy { it.time }
}

/** 一个小十字给光场的提亮（多个叠加时由调用方封顶）。 */
fun burstLightBoost(age: Double): Double = if (age < 0) 0.0 else 0.18 * Math.exp(-age / 0.1)

/** 光场提亮的封顶。 */
fun capBurstBoost(value: Double): Double = min(value, 0.45)
