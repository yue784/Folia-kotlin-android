package dev.folia.domain.analysis

/**
 * 当前播放曲目的落库节拍网格来源（P4：把实时视效对齐到模型拍点）。
 *
 * 引擎（engine）只依赖 domain，不能读 Room；Media3Player 用它自己的 timingCache
 * （由特征库异步填充）实现这个接口，RealtimeFeatureBus 每帧只读这一份内存快照，
 * 不做 IO。空窗期（还没分析）返回 [BeatGrid.EMPTY]，消费端退回 FFT 启发式。
 */
interface BeatGridSource {
    /** 当前曲的节拍网格；未分析 / 无网格时返回 [BeatGrid.EMPTY]。 */
    fun current(): BeatGrid

    /** 当前曲的 BPM（用于相位推进）；无网格时返回 0。 */
    fun currentBpm(): Float = current().let { if (it.beatsMs.isEmpty()) 0f else bpmOf(it) }

    companion object {
        /** 无网格的替身，测试与预览用。 */
        val EMPTY = object : BeatGridSource {
            override fun current(): BeatGrid = BeatGrid.EMPTY
            override fun currentBpm(): Float = 0f
        }

        /** 从网格反推 BPM（中位间隔），与落库时同一套折半规则，保证显示一致。 */
        fun bpmOf(grid: BeatGrid): Float {
            val b = grid.beatsMs
            if (b.size < 4) return 0f
            val gaps = ArrayList<Float>(b.size - 1)
            for (i in 1 until b.size) {
                val d = (b[i] - b[i - 1]).toFloat()
                if (d > 0f) gaps.add(d)
            }
            if (gaps.isEmpty()) return 0f
            gaps.sort()
            val median = gaps[gaps.size / 2]
            if (median <= 0f) return 0f
            var bpm = 60_000f / median
            while (bpm > 190f) bpm /= 2f
            while (bpm < 55f) bpm *= 2f
            return bpm
        }
    }
}
