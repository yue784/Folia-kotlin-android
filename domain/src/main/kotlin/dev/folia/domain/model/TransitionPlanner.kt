package dev.folia.domain.model

import dev.folia.domain.analysis.SilenceTrim
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 一首歌参与「过渡决策」所需的全部信息。
 *
 * 刻意做成扁平小对象：引擎在播放回调（主线程）里同步查，所以这里只放已经在
 * 内存里的值，不引用仓储、不做 IO。
 */
data class TrackTiming(
    val durationMs: Long = 0L,
    val trim: SilenceTrim = SilenceTrim.NONE,
    val bpm: Float = 0f,
    /** 每一拍的起点，绝对音频时间。等间隔铺格，见 `BeatTracker.beatTimes`。 */
    val beatGridMs: List<Long> = emptyList(),
    /** 每小节第一拍，是 [beatGridMs] 的子集（4/4 假设）。 */
    val downbeatsMs: List<Long> = emptyList(),
    /**
     * 重型分离判定的「低频确实在响」（不是只有底噪）。
     *
     * 智能过渡用它决定要不要走低频交换：两首都低频厚的时候，等功率交叉会把
     * 两股低频叠成糊，这是最需要避开的一种接缝。
     */
    val bassActive: Boolean = false,
    /** 拍网格来源（P4）：MODEL / TRACKER_FALLBACK / NONE。默认 NONE 保证旧调用点兼容。 */
    val beatSource: dev.folia.domain.analysis.BeatSource = dev.folia.domain.analysis.BeatSource.NONE,
    /**
     * 拍号（4 = 4/4）与模型置信度（P4 补齐）。
     *
     * 这两个值模型早就算出来了，但一直停在库里没往上带：结果是视效拿到的网格
     * `meter` 恒为 0，做不出「每四拍一次强跳」；置信度也不可见，错拍的曲子照样满幅闪。
     */
    val meter: Int = 0,
    val confidence: Float = 0f,
    /** 人声区间（毫秒，相对音频起点）：视效用它区分「有人在唱」与纯伴奏的亮度。 */
    val vocalRanges: List<dev.folia.domain.analysis.VocalRange> = emptyList(),
    /** 段落粗分（P3）：慢速明暗编排的依据，见 [dev.folia.domain.analysis.TrackSection]。 */
    val sections: List<dev.folia.domain.analysis.TrackSection> = emptyList(),
    /**
     * 重型分离（鼓点）是否已经算完。
     *
     * 投递分析时不能只看拍网格：拍点可能早已是 MODEL（旧版本 / 别的入口算过），
     * 而鼓点还没算——只按 beatSource 跳过投递的话，重型任务永远不会被排上，
     * 时计「仿真鼓面」就永远没有数据。
     */
    val heavyComplete: Boolean = false,
) {
    val beatMs: Float get() = if (bpm > 0f) 60_000f / bpm else 0f
    val hasBeat: Boolean get() = bpm > 0f && beatGridMs.isNotEmpty()

    /** 有效内容长度（去掉首尾静音）；没测过静音时就按整首算。 */
    val contentMs: Long
        get() = (durationMs - trim.headMs - trim.tailMs).coerceAtLeast(0L)

    companion object {
        /** 没分析过 / 查不到：不可裁剪、不可对齐，一切退化到「固定窗口硬算」。 */
        val UNKNOWN: TrackTiming = TrackTiming()
    }
}

/**
 * 过渡决策：给定「上一首怎么收尾、下一首怎么进入」，算出一份能直接执行的计划。
 *
 * 为什么需要它（而不是继续用「固定 5 秒 + 从 0 起播」）：
 *
 *  1. **拍点错位**是交叉淡化最刺耳的问题。两首歌都在响的 5 秒里，如果新曲是从
 *     某个小节的正中间切进去的，两边的底鼓会互相踩，听感是「发糊」而不是「叠加」。
 *     把新曲入口对齐到它自己的小节头，两边的拍点才谈得上重合。
 *  2. **固定时长会切断小节**。5 秒在 122 BPM 下是 10.17 拍——淡出淡入都停在
 *     半拍上，收尾那一下总有点「踩空」。取整拍后，整个窗口首尾都落在拍点上。
 *  3. **BPM 差太远时对齐毫无意义**。90 与 120 怎么对都会在窗口内漂掉，这时候
 *     强行对齐反而把入口推到歌曲中间，不如老实从有效内容起点进。
 *
 * 时间语义：`outStartMs` / `inStartMs` 都是**绝对音频位置**（含开头静音），
 * 与 `DspFeatures.beatGridMs` 同一坐标，调用方可以直接拿去 seek。
 */
object TransitionPlanner {

    /** 低于这个值不算「淡化」，属于参数错误或极短曲。 */
    const val MIN_FADE_MS: Long = 800L

    /** 自动过渡至少要有这么长才值得做；短于此直接硬切，听感更干净。 */
    const val MIN_AUTO_FADE_MS: Long = 1_200L

    const val MAX_FADE_MS: Long = 30_000L

    /** 对齐窗口至少两拍：一拍长的「交叉」等于两边同时硬切，没有意义。 */
    const val MIN_BEATS: Int = 2

    /**
     * 为了对齐小节头，最多愿意让新曲**晚进入**多少拍。
     *
     * 超过 4 拍（一小节）说明这首歌前奏之后很久才有下一个重拍，可能是检测偏了，
     * 或者本来就是自由节拍；这时候等下去只会让用户多听一段空白。
     */
    private const val MAX_ENTRY_DELAY_BEATS: Float = 4f

    /** 拍长相对误差容忍度。3.5% 约等于 122 BPM 下 ±4 BPM。 */
    private const val PERIOD_TOLERANCE: Float = 0.035f

    data class Input(
        val from: TrackTiming,
        val to: TrackTiming,
        /** 用户配置的窗口长度（毫秒）。 */
        val requestedFadeMs: Long,
        /** 节拍对齐总开关。关闭后整条链路退化成「固定时长 + 跳静音」。 */
        val beatMatch: Boolean = true,
        /** 窗口下限（拍）。自动混音传 8，普通淡化传 [MIN_BEATS]。 */
        val minBeats: Int = MIN_BEATS,
        /**
         * 是否把窗口取整拍、并把出口吸附到拍点。
         *
         * 硬切传 false：它的窗口固定 30 ms，取整拍会把它拉成几百毫秒，
         * 听感就从「切」变成「快速淡化」了。入口仍然对齐小节头。
         */
        val snapToBeats: Boolean = true,
        /** 窗口下限（毫秒）。硬切传 30，普通模式用 [MIN_FADE_MS]。 */
        val minFadeMs: Long = MIN_FADE_MS,
        /** 自动过渡的最低窗口（毫秒）。硬切传 30，普通模式用 [MIN_AUTO_FADE_MS]。 */
        val minAutoFadeMs: Long = MIN_AUTO_FADE_MS,
    )

    data class Plan(
        /** 实际窗口长度（已取整拍）。 */
        val fadeMs: Long,
        /** 旧曲从哪个绝对位置开始淡出。 */
        val outStartMs: Long,
        /** 新曲从哪个绝对位置起播。 */
        val inStartMs: Long,
        /** 入口是否真的落在了新曲的小节头上。 */
        val entryAligned: Boolean,
        /** 窗口长度折合多少拍；未对齐时为 0。 */
        val beats: Float,
        /** 是否满足「自动过渡」的条件（窗口够长且放得下整段）。 */
        val fits: Boolean,
        /** 诊断标签，便于 logcat 里看清这次为什么这样排。 */
        val reason: String,
    ) {
        val usable: Boolean get() = fadeMs > 0L
    }

    fun plan(input: Input): Plan {
        val from = input.from
        val to = input.to
        val requested = input.requestedFadeMs.coerceIn(input.minFadeMs, MAX_FADE_MS)

        // ---- 可用区间 ----
        val fromHead = from.trim.headMs.coerceAtLeast(0L)
        val fromEnd = (from.durationMs - from.trim.tailMs).coerceAtLeast(0L)
        val fromLen = (fromEnd - fromHead).coerceAtLeast(0L)
        val toDur = to.durationMs.coerceAtLeast(0L)
        val toHead = to.trim.headMs.coerceIn(0L, toDur)

        // ---- 1) 新曲入口 ----
        // 只在「两边都有拍且速率可比」时才谈对齐：BPM 不兼容时对齐小节头没有收益，
        // 只会把入口推到歌曲中间。
        val tempoOk = input.beatMatch && from.hasBeat && to.hasBeat &&
            periodsCompatible(from.beatMs, to.beatMs)

        var inStartMs = toHead
        var entryAligned = false
        if (tempoOk) {
            val snapped = alignEntry(toHead, to.downbeatsMs, to.beatMs)
            if (snapped >= 0L) {
                inStartMs = snapped
                entryAligned = true
            }
        }

        // ---- 2) 窗口长度 ----
        val toAvail = (toDur - inStartMs).coerceAtLeast(0L)
        // 窗口的硬上限：旧曲有效内容、新曲可用时长，取小。
        val hardLimit = minOf(fromLen, toAvail)

        var fadeMs: Long
        var beats = 0f
        val reason: String
        when {
            tempoOk && input.snapToBeats -> {
                // 入口对齐了就用新曲的拍长做锚点（淡入的拍点跟着新曲走）；
                // 入口没对齐时退回旧曲拍长，至少保证窗口是整拍。
                val anchor = if (entryAligned) to.beatMs else from.beatMs
                val wanted = maxOf(input.minBeats, (requested / anchor).roundToInt())
                fadeMs = (wanted * anchor).roundToLong().coerceIn(MIN_FADE_MS, MAX_FADE_MS)
                if (fadeMs > hardLimit) fadeMs = floorToBeats(hardLimit, anchor)
                beats = if (anchor > 0f) fadeMs / anchor else 0f
                reason = if (entryAligned) "beat" else "beats-only"
            }
            // 有拍但刻意不取整（硬切）：保持请求的短窗口。
            tempoOk -> {
                fadeMs = minOf(requested, hardLimit)
                reason = "plain"
            }
            // 想要对齐但缺拍网格（新歌还没分析完）：保持用户时长，不做吸附。
            !input.beatMatch -> {
                fadeMs = minOf(requested, hardLimit)
                reason = "plain"
            }
            !from.hasBeat || !to.hasBeat -> {
                fadeMs = minOf(requested, hardLimit)
                reason = "no-beat"
            }
            else -> {
                // 两边都有拍但速率差太远：吸附只会把入口推到歌曲中间。
                fadeMs = minOf(requested, hardLimit)
                reason = "tempo-mismatch"
            }
        }

        if (fadeMs < input.minFadeMs) {
            return Plan(0L, 0L, inStartMs, entryAligned, 0f, fits = false, reason = "no-room")
        }

        // ---- 3) 旧曲出口 ----
        var outStartMs = (fromEnd - fadeMs).coerceAtLeast(fromHead)
        if (tempoOk && input.snapToBeats && from.beatGridMs.isNotEmpty()) {
            // 只往前吸（取不晚于 outStartMs 的最后一个拍点）：往后吸会让
            // `outStart + fade` 越过有效内容末尾，把尾巴静音又拖回来。
            val floorBeat = lastAtOrBefore(from.beatGridMs, outStartMs)
            // 半拍以内才吸，超出就保持原值——否则窗口长度明显偏离设置，
            // 用户会觉得「明明设的 5 秒」。
            val withinHalfBeat = floorBeat != null && outStartMs - floorBeat <= from.beatMs / 2f
            val staysInside = floorBeat != null && floorBeat >= fromHead
            if (withinHalfBeat && staysInside) outStartMs = floorBeat
        }

        val fits = fadeMs >= input.minAutoFadeMs &&
            outStartMs >= fromHead &&
            outStartMs + fadeMs <= fromEnd &&
            fromLen > fadeMs

        return Plan(
            fadeMs = fadeMs,
            outStartMs = outStartMs,
            inStartMs = inStartMs,
            entryAligned = entryAligned,
            beats = beats,
            fits = fits,
            reason = reason,
        )
    }

    /**
     * 把新曲入口吸到「第一个不早于 head 的重拍」上。
     *
     * 返回 -1 表示不该吸（没有重拍，或最近的重拍比 head 晚太多、等不起）。
     * 不能往前吸：head 之前是静音，从那里起播等于把刚裁掉的空白又放回来。
     */
    private fun alignEntry(headMs: Long, downbeats: List<Long>, beatMs: Float): Long {
        if (downbeats.isEmpty() || beatMs <= 0f) return -1L
        val idx = lowerBound(downbeats, headMs)
        val target = downbeats.getOrNull(idx) ?: return -1L
        if (target - headMs > beatMs * MAX_ENTRY_DELAY_BEATS) return -1L
        return target
    }

    /** 向下取整到拍，且不少于一拍；放不下一拍就返回 0。 */
    private fun floorToBeats(limitMs: Long, beatMs: Float): Long {
        if (beatMs <= 0f || limitMs <= 0L) return 0L
        val n = (limitMs / beatMs).toInt()
        if (n < 1) return 0L
        return (n * beatMs).roundToLong()
    }

    /**
     * 两首曲子的拍长是否可比（同速，或倍/半速）。
     *
     * 只认 1:1 与 2:1 两种关系：这是 DJ 混音里唯一「混了不打架」的组合。
     * 4:3、3:2 这类虽然数学上整齐，实际叠起来是持续的三连音错位。
     */
    private fun periodsCompatible(a: Float, b: Float): Boolean {
        if (a <= 0f || b <= 0f) return false
        var ratio = a / b
        while (ratio >= 2f) ratio /= 2f
        while (ratio < 1f) ratio *= 2f
        return abs(ratio - 1f) <= PERIOD_TOLERANCE
    }

    /**
     * 逐段拍长比对（P3）：判断两首曲子的节拍是否可比，支持变速。
     *
     * 与 [periodsCompatible]（单一 BPM 比值）的区别：这里对两份真实拍网格各自取
     * 「相邻间隔的中位数」再比。变速曲的全局 bpm 只是均值，会把 120→128 的曲子
     * 压成一个数，和 124 BPM 的常速曲比不出差异；逐段中位数则反映主导拍速。
     *
     * 仍是 1:1 / 2:1 两种关系（DJ 混音唯一不打架的组合），容忍度同 [PERIOD_TOLERANCE]。
     * 网格太短（< 4 拍）返回 false——数据不足以判断。
     */
    fun periodsCompatibleByGrid(a: List<Long>, b: List<Long>): Boolean {
        val ma = medianGap(a)
        val mb = medianGap(b)
        if (ma <= 0f || mb <= 0f) return false
        var ratio = ma / mb
        while (ratio >= 2f) ratio /= 2f
        while (ratio < 1f) ratio *= 2f
        return abs(ratio - 1f) <= PERIOD_TOLERANCE
    }

    /** 相邻拍间隔的中位数；不足 4 拍返回 0。 */
    private fun medianGap(beats: List<Long>): Float {
        if (beats.size < 4) return 0f
        val gaps = ArrayList<Float>(beats.size - 1)
        for (i in 1 until beats.size) {
            val d = (beats[i] - beats[i - 1]).toFloat()
            if (d > 0f) gaps.add(d)
        }
        if (gaps.isEmpty()) return 0f
        gaps.sort()
        return gaps[gaps.size / 2]
    }

    /** 二分找第一个 >= [target] 的位置。 */
    private fun lowerBound(sorted: List<Long>, target: Long): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < target) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** 不晚于 [target] 的最后一个点；没有则返回 null。 */
    private fun lastAtOrBefore(sorted: List<Long>, target: Long): Long? {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] <= target) lo = mid + 1 else hi = mid
        }
        return if (lo == 0) null else sorted[lo - 1]
    }
}
