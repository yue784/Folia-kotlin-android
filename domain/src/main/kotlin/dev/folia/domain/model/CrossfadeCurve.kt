package dev.folia.domain.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 交叉淡化（crossfade）的等功率增益曲线。
 *
 * 为什么是「等功率」而不是线性：人耳感知的是功率而非振幅。两首歌线性淡入淡出时，
 * 中点两路各 0.5 振幅，叠加功率只有单路的 0.5（-3dB 凹陷），听感是「交界处突然变轻」。
 * 等功率曲线在两路各 0.707（即 √½）时功率和恰为 1，交界处响度平滑无凹陷。
 *
 * 用 cos/sin 实现：
 *  - 输出（旧曲）：[gainOut] = cos(progress · π/2)，从 1 → 0；
 *  - 输入（新曲）：[gainIn]  = sin(progress · π/2)，从 0 → 1；
 *  - 恒有 gainOut² + gainIn² = 1（功率守恒）。
 *
 * 纯函数、无副作用、可任意线程调用——被 DSP 音频线程与调度协程同时读，所以不能有状态。
 */
object CrossfadeCurve {

    /**
     * 把「已经淡化多久」映射成 0..1 的进度。
     *
     * @param elapsedMs 已淡化时长（毫秒，可负，负值夹到 0）
     * @param durationMs 总淡化时长；<= 0 时视为瞬切（直接返回 1，即立即完成）
     */
    fun progress(elapsedMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 1f
        if (elapsedMs <= 0L) return 0f
        if (elapsedMs >= durationMs) return 1f
        return elapsedMs.toFloat() / durationMs.toFloat()
    }

    /** 旧曲增益：progress 0→1 时 1→0（余弦半周）。 */
    fun gainOut(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return cos(p * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
    }

    /** 新曲增益：progress 0→1 时 0→1（正弦半周）。 */
    fun gainIn(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return sin(p * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * 过渡模式。对齐设置项 `transition_mode` 的取值。
 *
 * 顺序 = 设置页下拉里的顺序：先放「什么都不加的」，再放频谱类、节奏类，
 * 最后是硬切。用户按听着顺手的顺序挑，不可能靠字母序。
 */
enum class TransitionMode(val key: String, val label: String) {
    /**
     * 智能过渡：不指定具体手法，由 [AutoTransitionChooser] 按两首歌的分析结果现选。
     *
     * 为什么需要它：固定的「淡入淡出」在慢歌接快歌、有静音接无静音时都一样处理，
     * 连听十几首就会觉得每处接缝都长得相同。智能模式把 BPM 差、拍网格、首尾静音、
     * 低频活跃度作为依据，并且会避开上一次用过的手法。
     */
    AUTO("auto", "智能过渡"),

    /** 淡入淡出：两路重叠、等功率交叉。最通用，任何曲风都不会出错。 */
    CROSSFADE("crossfade", "淡入淡出"),

    /** 自动混音：强制节拍对齐、窗口至少 8 拍，混合更像编排。 */
    AUTOMIX("automix", "自动混音"),

    /** 滤波扫频：旧曲越来越闷、新曲越来越亮，接缝被「扫」过去。 */
    FILTER_SWEEP("filter_sweep", "滤波扫频"),

    /** 反向扫频：旧曲越来越薄、新曲从闷到揭开，与扫频正好相反。 */
    FILTER_RISE("filter_rise", "反向扫频"),

    /** 低频交换：低频只允许一路存在，避免两路低频叠成糊。 */
    BASS_SWAP("bass_swap", "低频交换"),

    /** 回声推远：旧曲在延迟反馈里退场，新曲干净进入。适合慢歌、氛围。 */
    ECHO_OUT("echo_out", "回声推远"),

    /** 节奏门控：旧曲按 1/8 拍通断、占空比越收越窄。电子/舞曲的 build-up。 */
    GATE("gate", "节奏门控"),

    /** 双曲叠加：两路在拍点同时满功率，切口才抽掉旧曲。适合同调性的两首。 */
    DROP("drop", "双曲叠加"),

    /** 减速刹车：旧曲降速降调 + 低通下扫，黑胶停转。适合慢歌收尾。 */
    SPIN_DOWN("spin_down", "减速刹车"),

    /** 小节头硬切：30 ms 线性切换，听感是「切」但不爆音。 */
    CUT("cut", "硬切"),
    ;

    /** 窗口是否取整拍并对齐小节头。硬切也必须对齐，否则切在小节中间更突兀。 */
    val alignsToBeat: Boolean get() = this != CUT

    /** 窗口内是否需要旧曲的拍长（门控切分、回声延迟都按拍走）。 */
    val needsBeat: Boolean get() = this == GATE || this == ECHO_OUT

    /**
     * 过渡中段是否保持「响度不塌」。
     *
     * 这是智能模式的硬门槛。等功率交叉（[CROSSFADE] / [AUTOMIX]）在中段两路各半功率，
     * 合成功率恒为 1，主观响度与单曲无差别；[CUT] 只有 30 ms，听不出来。
     *
     * 其余手法靠**让出频谱**制造辨识度，代价是中段能量明显低于单曲：
     *  - 扫频 / 反向扫频把旧曲削到只剩低中频、新曲从半个频段起步；
     *  - 低频交换在中段把 250 Hz 以下整体抽走；
     *  - 回声把干声压低、换成衰减重复；
     *  - 门控把旧曲切成通断，平均能量只剩一半多。
     * 这些手法收尾时又一次性回到满音量，听感正是「过渡里声音越来越小、切完突然暴涨」。
     * 它们作为手动选项很好听，但不能由智能模式替用户决定。
     */
    val loudnessSafe: Boolean get() = when (this) {
        AUTO, CROSSFADE, AUTOMIX, CUT -> true
        else -> false
    }

    /**
     * 是否是「先看分析结果再决定」的模式。
     *
     * 引擎在算计划与推曲线之前必须先把它解析成具体模式，否则下面所有
     * `when (mode)` 都会落到兜底分支。
     */
    val isDeferred: Boolean get() = this == AUTO

    companion object {
        fun fromKey(value: String?): TransitionMode =
            entries.firstOrNull { it.key == value } ?: CROSSFADE
    }
}

/**
 * 过渡配置：从设置项解析出来的、播放引擎直接消费的强类型快照。
 *
 * 与设置键的映射：
 *  - [enabled]        ← `automix_enabled`（默认 false：关闭时行为与单实例完全一致）
 *  - [mode]           ← `transition_mode`（默认 crossfade）
 *  - [durationMs]     ← `crossfade_max_seconds` × 1000（默认 5 秒，夹到 1..25 秒）
 *  - [playbackFade]   ← `playback_fade`（默认 true：手动暂停/起播也做短淡入淡出）
 */
data class TransitionConfig(
    val enabled: Boolean = false,
    /**
     * 默认「智能过渡」：没写过设置的用户一打开无缝过渡，就已经按分析结果在挑手法了。
     *
     * 为什么不是淡入淡出：固定的等功率交叉在每处接缝都做同一件事，连听十几首
     * 就会觉得「怎么每次都一样」。没有分析结果时智能模式自己会退回等功率，
     * 所以这个默认值不会让「刚装好还没分析」的用户听到奇怪的声音。
     */
    val mode: TransitionMode = TransitionMode.AUTO,
    val durationMs: Long = DEFAULT_DURATION_MS,
    val playbackFade: Boolean = true,
    /**
     * 首尾静音裁剪：跳过曲目前后的空白，让两首的**有效内容**真正叠在一起。
     *
     * 关闭时行为等同「所有曲目都没有首尾静音」，用于排查「裁多了」的投诉。
     */
    val skipSilence: Boolean = true,
    /**
     * 节拍对齐：把新曲入口吸到它自己的小节头，窗口取整拍。
     *
     * 关掉后整条链路退化成「固定时长 + 只跳静音」，用于 A/B 对比听感，
     * 也用于「这首歌拍点检测明显不准」时的手动兜底。
     */
    val beatMatch: Boolean = true,
) {
    /**
     * 实际交叉时长：关闭过渡时为 0（瞬切，不重叠）。
     *
     * 硬切固定 [CUT_WINDOW_MS]：它要的是「切」，不是「快速淡化」。留 30 ms 只为
     * 避免波形在非零点被截断产生爆音，再长就听得出渐变了。
     */
    val effectiveCrossfadeMs: Long
        get() = when {
            !enabled -> 0L
            mode == TransitionMode.CUT -> CUT_WINDOW_MS
            else -> durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        }

    companion object {
        const val DEFAULT_DURATION_MS = 5_000L
        const val MIN_DURATION_MS = 1_000L
        const val MAX_DURATION_MS = 25_000L

        /** 硬切的交叉窗口：刚好够避开零点截断的爆音，听感仍是「切」。 */
        const val CUT_WINDOW_MS = 30L

        /**
         * 从设置字符串表解析。缺失键一律回落到默认值，与 SettingsSchema 的 default 对齐，
         * 保证「没写过设置的安装」等于「全默认」。
         */
        fun fromSettings(values: Map<String, String>): TransitionConfig {
            val seconds = values["crossfade_max_seconds"]?.toFloatOrNull()
                ?: (DEFAULT_DURATION_MS / 1000f)
            return TransitionConfig(
                enabled = values["automix_enabled"] == "true",
                // 缺键 = 从没打开过设置页：与 SettingsSchema 的 default 对齐，落到智能过渡。
                mode = values["transition_mode"]?.let { TransitionMode.fromKey(it) }
                    ?: TransitionMode.AUTO,
                durationMs = (seconds * 1000f).toLong().coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                playbackFade = values["playback_fade"] != "false",
                skipSilence = values["skip_silence"] != "false",
                beatMatch = values["beat_match"] != "false",
            )
        }
    }
}
