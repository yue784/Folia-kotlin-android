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
 * 过渡模式。对齐上游 `transitionStrategy.ts` 的两种策略与设置项 `transition_mode` 的取值。
 *
 *  - [CROSSFADE]：固定时长的等功率交叉淡化，只看曲长与首尾静音，不按拍对齐；
 *  - [AUTOMIX]：按两首的 BPM / 拍网格对齐入口与窗口，是默认策略。
 */
enum class TransitionMode(val key: String, val label: String) {
    CROSSFADE("crossfade", "淡入淡出"),
    AUTOMIX("automix", "自动混音"),
    ;

    companion object {
        /** 未知或旧版本遗留的键（如 `auto` / `filter_sweep`）一律回落到默认的自动混音。 */
        fun fromKey(value: String?): TransitionMode =
            entries.firstOrNull { it.key == value } ?: TransitionMode.AUTOMIX
    }
}

/**
 * 过渡配置：从设置项解析出来的、播放引擎直接消费的强类型快照。
 *
 * 与设置项的映射（对齐上游 `useAutomixSettingsStore.ts`）：
 *  - [enabled]        ← `automix_enabled`（默认 false：关闭时行为与单实例完全一致）
 *  - [mode]           ← `transition_mode`（默认 automix）
 *  - [durationMs]     ← `crossfade_max_seconds` × 1000（默认 5 秒，夹到 1..25 秒）
 *  - [playbackFade]   ← `playback_fade`（默认 true：手动暂停/起播也做短淡入淡出）
 */
data class TransitionConfig(
    val enabled: Boolean = false,
    /** 默认自动混音，与上游 `DEFAULT_TRANSITION_SETTINGS.mode` 一致。 */
    val mode: TransitionMode = TransitionMode.AUTOMIX,
    val durationMs: Long = DEFAULT_DURATION_MS,
    val playbackFade: Boolean = true,
) {
    /** 实际交叉时长：关闭过渡时为 0（瞬切，不重叠）。 */
    val effectiveCrossfadeMs: Long
        get() = if (!enabled) 0L else durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)

    companion object {
        const val DEFAULT_DURATION_MS = 5_000L
        const val MIN_DURATION_MS = 1_000L
        const val MAX_DURATION_MS = 25_000L

        /**
         * 从设置字符串表解析。缺失键一律回落到默认值，与 SettingsSchema 的 default 对齐，
         * 保证「没写过设置的安装」等于「全默认」。
         */
        fun fromSettings(values: Map<String, String>): TransitionConfig {
            val seconds = values["crossfade_max_seconds"]?.toFloatOrNull()
                ?: (DEFAULT_DURATION_MS / 1000f)
            return TransitionConfig(
                enabled = values["automix_enabled"] == "true",
                mode = values["transition_mode"]?.let { TransitionMode.fromKey(it) }
                    ?: TransitionMode.AUTOMIX,
                durationMs = (seconds * 1000f).toLong().coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                playbackFade = values["playback_fade"] != "false",
            )
        }
    }
}
