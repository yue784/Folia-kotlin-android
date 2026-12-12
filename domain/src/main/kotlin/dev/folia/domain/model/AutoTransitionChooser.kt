package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.max

/**
 * 智能过渡的选择器。
 *
 * 固定的「淡入淡出」在每处接缝都做同一件事：慢歌接快歌、有静音接没静音、低频厚的接
 * 低频薄的，听感完全一样。连听十几首就会觉得「怎么每次都是这样」。
 *
 * 这里用**分析结果**把接缝分成四类，每类给一个 2–3 项的候选池，再用曲目 id 的哈希
 * 在池内轮换，并避开上一次用过的手法：
 *
 * | 情境 | 候选池 | 理由 |
 * |---|---|---|
 * | 两首都测出 BPM，差 ≤3.5%，且拍网格完整 | 快歌：双曲叠加 / 门控 / 自动混音；慢歌：自动混音 / 门控 / 扫频 | 对得上拍才谈得上节奏类手法 |
 * | BPM 差 3.5%–12% | 低频交换 / 扫频 / 自动混音（低频厚时低频交换优先） | 拍会对上但会漂，靠音色区分 |
 * | BPM 差 >12% | 慢歌：回声 / 刹车 / 反扫；快歌：扫频 / 反扫 / 回声 | 拍对不上，只能做「换场」而不是「叠拍」 |
 * | 至少一首没有 BPM | 有长静音：回声 / 淡入淡出；低频厚：低频交换 / 淡入淡出；其余：淡入淡出 / 反扫 | 没有拍点信息时不冒险 |
 *
 * 为什么用哈希轮换而不是随机：同一对歌每次播都要给出同一个结果。随机选择会让
 * 「上一首听得好好的，这次接得怪」变成不可复现的问题，用户也没法通过重播验证。
 *
 * 纯函数、无状态：引擎在主线程每 50 ms 调一次（算计划），不能有 IO 或分配。
 */
object AutoTransitionChooser {

    /** 两首 BPM 差在这个比例内，认为能 1:1 对齐（122 BPM 下约 ±4 BPM）。 */
    const val ALIGN_TOLERANCE = 0.035f

    /** 差到这个比例内还能「大致对拍」，超过就只能算两首不同的歌。 */
    const val NEAR_TOLERANCE = 0.12f

    /** 低于它算慢歌：刹车、回声这类「收场」手法更适合。 */
    const val SLOW_BPM = 95f

    /** 高于它算快歌：门控、双曲叠加这类「加能量」手法才有意义。 */
    const val UP_BPM = 118f

    /** 首尾静音超过两秒，说明这首歌本身留了空白，回声/淡出能把空白变成过渡的一部分。 */
    const val LONG_SILENCE_MS = 2_000L

    /**
     * 选一个具体模式。
     *
     * @param seed 通常取两首 trackId 拼接后的哈希，保证同一对歌结果稳定
     * @param avoid 上一次智能模式选出的手法；池里还有别的选择时不会再选它
     */
    fun choose(
        from: TrackTiming,
        to: TrackTiming,
        seed: Int,
        avoid: TransitionMode? = null,
    ): TransitionMode {
        val pool = pool(from, to)
        if (pool.size == 1) return pool.first()
        // 用哈希的高位做起点：低位在相邻 id 上变化太小，容易连续选到同一个。
        val start = ((seed ushr 8) and 0x7FFF_FFFF) % pool.size
        val rotated = pool.drop(start) + pool.take(start)
        return rotated.firstOrNull { it != avoid } ?: rotated.first()
    }

    /**
     * 当前情境下的候选池，按「最稳妥 → 最有特点」排序。
     *
     * **只放「响度不会塌」的手法**：门控（GATE）、双曲叠加（DROP）、黑胶刹车（SPIN_DOWN）
     * 都会让过渡中段明显变轻或变怪，收尾又突然回到满音量——听感就是「声音忽小忽大」。
     * 这类编排感强的手法留给用户在设置里手动选，智能模式不替他们决定。
     *
     * 暴露出来是为了单测能直接断言「哪些情境允许出现哪些手法」，
     * 而不是只能从 [choose] 的结果反推。
     */
    fun pool(from: TrackTiming, to: TrackTiming): List<TransitionMode> {
        // 智能模式只从「响度不塌」的手法里挑（见 [TransitionMode.loudnessSafe]）。
        //
        // 这条限制是用户反馈倒逼出来的：早先的池子里有扫频 / 低频交换 / 回声，
        // 它们在过渡中段把一路的频段或干声让出去，能量随之下塌，收尾再一次性回到
        // 满音量——听感就是「过渡里声音越来越小，切完突然暴涨」。手法本身没错，
        // 但那是一次编排选择，不该由「智能」替用户决定，所以保留为手动选项。
        //
        // 能对上拍时给自动混音（窗口更长、对齐小节，接缝更像 DJ 混音）；
        // 对不上就退回最稳的等功率交叉。两者功率全程守恒，响度不会忽大忽小。
        val canAlign = from.hasBeat && to.hasBeat && from.bpm > 0f && to.bpm > 0f &&
            abs(from.bpm - to.bpm) / max(from.bpm, to.bpm) <= ALIGN_TOLERANCE
        return if (canAlign) {
            listOf(TransitionMode.AUTOMIX, TransitionMode.CROSSFADE)
        } else {
            listOf(TransitionMode.CROSSFADE)
        }
    }

    /** 稳定种子：同一对歌永远同一个值，跨进程也一致（不用 String.hashCode 之外的随机源）。 */
    fun seedOf(fromTrackId: String, toTrackId: String): Int =
        (fromTrackId + "|" + toTrackId).hashCode()
}
