package dev.folia.domain.settings

/**
 * `chthollyphile/folia-major` 与 Android 端的动效设置键兼容层。
 *
 * 上游把每个降级面写成 camelCase（`reduce_motion_collectionMorph`），静态模式键为
 * `static_mode`，帧率上限用单个 `visualizer_frame_rate`（`off` / `60` / `90` / `120`）；
 * 本端沿用 sonnet 的 snake_case 与「布尔开关 + 档位」双键。两边直接互导配置会出现
 * 「键读不到、设置静默失效」的问题，所以所有读写都经过这里做规范化。
 *
 * - [normalizeKey]：把上游键名映射到本端键名；本端键名原样返回。
 * - [normalize]：把一整张设置表规范化为本端表示，含帧率单键的展开。
 * - [toMajor]：把本端设置表转换为上游可读的键名与帧率表示，供配置码导出/迁移。
 */
object MotionSettingsKeys {

    /** 上游 camelCase 键 → 本端 snake_case 键。 */
    val MAJOR_TO_LOCAL: Map<String, String> = mapOf(
        "reduce_motion_collectionMorph" to "reduce_motion_collection_morph",
        "reduce_motion_transitionOverlay" to "reduce_motion_transition_overlay",
        "reduce_motion_monetBackground" to "reduce_motion_monet_background",
        "reduce_motion_uiMicroMotion" to "reduce_motion_ui_micro_motion",
        "reduce_motion_settingsScroll" to "reduce_motion_settings_scroll",
        "static_mode" to "enable_static_mode",
    )

    /** 本端 snake_case 键 → 上游 camelCase 键。 */
    val LOCAL_TO_MAJOR: Map<String, String> =
        MAJOR_TO_LOCAL.entries.associate { (major, local) -> local to major }

    const val FOLLOW_SYSTEM = "reduce_motion_follow_system"
    const val FRAME_RATE = "visualizer_frame_rate"
    const val FRAME_RATE_VALUE = "visualizer_frame_rate_value"
    const val DEFAULT_FRAME_RATE = 120

    val FRAME_RATE_OPTIONS: List<Int> = listOf(30, 60, 90, 120)

    /** 规范化单个键名。 */
    fun normalizeKey(key: String): String = MAJOR_TO_LOCAL[key] ?: key

    /**
     * 把上游或本端的设置表统一成**本端**表示。
     *
     * 上游 `visualizer_frame_rate = "off" | "60" | "90" | "120"` 展开成
     * `visualizer_frame_rate = "true"|"false"` + `visualizer_frame_rate_value`；
     * 本端原有的「开关 + 档位」原样保留。两侧键同时存在时，后出现的键覆盖先出现的键。
     */
    fun normalize(raw: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var upstreamFrameRate: String? = null
        raw.forEach { (key, value) ->
            val local = normalizeKey(key)
            if (local == FRAME_RATE && isMajorFrameRate(value)) {
                upstreamFrameRate = value
            } else {
                out[local] = value
            }
        }
        if (upstreamFrameRate != null) {
            if (upstreamFrameRate == "off") {
                out[FRAME_RATE] = "false"
            } else {
                out[FRAME_RATE] = "true"
                out[FRAME_RATE_VALUE] = upstreamFrameRate
            }
        } else if (out[FRAME_RATE] == "true" && out[FRAME_RATE_VALUE] == null) {
            out[FRAME_RATE_VALUE] = DEFAULT_FRAME_RATE.toString()
        }
        return out
    }

    /** 把本端设置表转换为上游可读的键名与帧率表示。 */
    fun toMajor(raw: Map<String, String>): Map<String, String> {
        // 先规范化，保证上游单键帧率写法与本端双键写法在导出时结果一致。
        val local = normalize(raw)
        val hasFrameRate = FRAME_RATE in local || FRAME_RATE_VALUE in local
        val enabled = local[FRAME_RATE] == "true"
        val fps = local[FRAME_RATE_VALUE]?.toIntOrNull()?.takeIf { it in FRAME_RATE_OPTIONS }
        val out = LinkedHashMap<String, String>()
        local.forEach { (key, entry) ->
            if (key == FRAME_RATE || key == FRAME_RATE_VALUE) return@forEach
            out[LOCAL_TO_MAJOR[key] ?: key] = entry
        }
        // 开关关闭时即使残留档位也必须导出 off，否则关掉限帧的配置码会在对端反而开启限帧。
        // 输入里没有帧率键时则不凭空添加，避免污染无关的配置码。
        if (hasFrameRate) {
            out[FRAME_RATE] = if (enabled && fps != null) fps.toString() else "off"
        }
        return out
    }

    private fun isMajorFrameRate(value: String): Boolean =
        value == "off" || value.toIntOrNull() in FRAME_RATE_OPTIONS
}
