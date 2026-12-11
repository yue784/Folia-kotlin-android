package dev.folia.domain.analysis

/**
 * 把各段的提取结果合并成整首歌的特征。
 *
 * 为什么需要合并而不是简单拼接：SCNet 的段是**重叠**的（段长 11 秒、步进 2.75 秒，
 * 重叠 8.25 秒）。重叠区里的同一个鼓击会被相邻 3–4 段各检出一次——
 * 直接拼接会让每个鼓点在时间线上出现 3–4 次，歌词特效会「连抖三下」。
 *
 * 三条合并规则：
 *  1. **鼓点去重**：按绝对时间排序后，[MERGE_GAP_MS] 内的多个点合并成一个，
 *     强度取最大值（同一击打在不同段里能量略有差异，取最强的那个更接近真实起音）。
 *  2. **人声能量加权**：同一时刻被多段覆盖时取平均，而不是相加——
 *     相加会让重叠区的能量凭空变成 3 倍，VAD 判出来的区间会鼓包。
 *  3. **贝斯活跃**：看全曲低频能量在时间上的分布，不因某一段特别响就判「有贝斯」。
 */
class StemFeatureMerger(
    private val sampleRate: Int = 44100,
    private val framesPerSegment: Int = StemFeatureExtractor.FRAMES_PER_SEGMENT,
) {

    /** 一段分析结果在整首歌里的位置。 */
    data class Placement(
        /** 段起点在原始音频里的样本偏移。 */
        val startSample: Long,
        val segment: StemFeatureExtractor.Segment,
    )

    data class Merged(
        val drumHits: List<DrumHit>,
        /** 每秒 1 点，从 0 开始，长度 = `ceil(durationMs / 1000)`。 */
        val vocalEnergyCurve: List<Float>,
        val bassActive: Boolean,
    )

    private val frameMs = HOP_MS

    fun merge(placements: List<Placement>, durationMs: Long): Merged {
        if (placements.isEmpty()) {
            return Merged(
                drumHits = emptyList(),
                vocalEnergyCurve = List(secondsBuckets(durationMs)) { 0f },
                bassActive = false,
            )
        }

        val hits = mergeOnsets(placements)
        val curve = buildEnergyCurve(placements, durationMs)
        val bass = isBassActive(placements)

        return Merged(hits, curve, bass)
    }

    /**
     * 鼓点：转绝对时间 → 排序 → 按最小间隔合并。
     */
    private fun mergeOnsets(placements: List<Placement>): List<DrumHit> {
        val raw = ArrayList<DrumHit>(placements.size * 16)
        for (placement in placements) {
            val offsetMs = placement.startSample * 1000.0 / sampleRate
            for (onset in placement.segment.onsets) {
                raw.add(DrumHit((offsetMs + onset.tMs).toLong(), onset.strength, onset.kind))
            }
        }
        if (raw.isEmpty()) return emptyList()

        raw.sortBy { it.tMs }

        val merged = ArrayList<DrumHit>(raw.size)
        var current = raw[0]
        for (i in 1 until raw.size) {
            val next = raw[i]
            if (next.tMs - current.tMs <= MERGE_GAP_MS) {
                // 同一击打：保留更强的强度与它所属的类别，时间取更早的那个（起音点在前）。
                current = when {
                    next.strength > current.strength ->
                        DrumHit(current.tMs, next.strength, next.kind)
                    // 强度相同但当前还没分类（旧段算出来的），用后一段的类别补上。
                    current.kind == DrumHit.KIND_UNKNOWN && next.kind != DrumHit.KIND_UNKNOWN ->
                        DrumHit(current.tMs, current.strength, next.kind)
                    else -> current
                }
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    /**
     * 人声能量曲线：逐帧映射到绝对时间，落到「秒」桶里取平均。
     *
     * 只统计**该段真正覆盖到**的帧：段的最后一帧之后不属于它，
     * 否则重叠区会被重复计入。
     */
    private fun buildEnergyCurve(placements: List<Placement>, durationMs: Long): List<Float> {
        val buckets = secondsBuckets(durationMs)
        if (buckets == 0) return emptyList()

        val sums = DoubleArray(buckets)
        val counts = IntArray(buckets)

        for (placement in placements) {
            val offsetMs = placement.startSample * 1000.0 / sampleRate
            val energy = placement.segment.vocalEnergy
            for (frame in energy.indices) {
                val timeMs = offsetMs + frame * frameMs
                val second = (timeMs / 1000.0).toInt()
                if (second < 0 || second >= buckets) continue
                // 只取落在本段覆盖范围内的帧（段长 = frames * hop）
                if (frame >= framesPerSegment) continue
                sums[second] += energy[frame].toDouble()
                counts[second]++
            }
        }

        return List(buckets) { i ->
            if (counts[i] == 0) 0f else (sums[i] / counts[i]).toFloat()
        }
    }

    /**
     * 贝斯是否活跃：低频能量在时间上的「中位数」超过全曲能量中位数的 [BASS_RATIO]。
     *
     * 不用「是否有任意一帧很响」：底鼓的低频会在很多帧里冒尖，
     * 那样几乎每首歌都会被判成「有贝斯」。看中位数才反映「持续存在」。
     */
    private fun isBassActive(placements: List<Placement>): Boolean {
        val lowAll = ArrayList<Float>()
        for (placement in placements) {
            // 保留零值：过滤掉 0 之后，「只有一个尖峰、其余全静音」会变成
            // 「全都是非零」——中位数直接等于峰值，几乎每首带底鼓的歌都会被误判。
            placement.segment.bassLowEnergy.forEach { lowAll.add(it) }
        }
        if (lowAll.isEmpty()) return false
        lowAll.sort()
        val median = lowAll[lowAll.size / 2]
        // 归一化到段内最大能量再比较，避免不同段的绝对音量差异影响判断。
        val peak = lowAll.last().coerceAtLeast(1e-6f)
        return median / peak >= BASS_RATIO
    }

    private fun secondsBuckets(durationMs: Long): Int =
        if (durationMs <= 0) 0 else ((durationMs + 999) / 1000).toInt()

    companion object {
        /** 同一击打在相邻段里的时间偏差通常在 1–2 帧（23–46 ms）以内。 */
        const val MERGE_GAP_MS = 60L

        /** 一帧 1024 样本 @44.1 kHz ≈ 23.2 ms。 */
        const val HOP_MS = 1024 * 1000.0 / 44100

        /** 低频能量的中位数 / 峰值达到这个比例，才算「整首有贝斯」。 */
        const val BASS_RATIO = 0.25f
    }
}
