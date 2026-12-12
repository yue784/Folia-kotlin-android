package dev.folia.domain.model

/**
 * 推荐偏好。
 *
 * 上游的 `recommendationPreferences` 是**平台声明**的偏好项（平台给选项、给默认值，
 * 应用只负责展示与回写）。本端保留了这套形状，同时明确了一个边界：
 *
 *  - 平台声明了偏好（能力开关 `recommendationPreferences`），面板就显示平台的项；
 *  - 平台没声明（目前所有音源都属这类），面板显示**本端偏好**——推荐比例、每日推荐数量、
 *    FM 新鲜度。它们是真的会影响探索页取数的，不是摆设。
 *
 * 两类项用同一套类型表达，面板只有一套渲染逻辑。
 */
sealed interface RecommendationPreference {
    val key: String
    val label: String

    data class Option(val value: String, val label: String)

    /** 选项式：至少两个选项，[value] 一定在选项里。 */
    data class Choice(
        override val key: String,
        override val label: String,
        val options: List<Option>,
        val value: String,
        val defaultValue: String,
    ) : RecommendationPreference {
        init {
            require(options.size >= 2) { "选项式偏好至少要有两个选项：$key" }
            require(options.any { it.value == value }) { "偏好 $key 的当前值不在选项里：$value" }
            require(options.any { it.value == defaultValue }) { "偏好 $key 的默认值不在选项里：$defaultValue" }
        }
    }

    /** 滑杆式：平台给数值范围，界面只画「少 … 默认 … 多」，不显示具体数字。 */
    data class Ratio(
        override val key: String,
        override val label: String,
        val min: Float,
        val max: Float,
        val defaultValue: Float,
        val value: Float,
        /** 离默认值这么近就吸附成默认值。 */
        val snapWithin: Float? = null,
    ) : RecommendationPreference {
        init {
            require(min < max) { "滑杆偏好 $key 的范围不合法：$min..$max" }
            require(defaultValue in min..max) { "滑杆偏好 $key 的默认值越界：$defaultValue" }
        }
    }
}

data class RecommendationPreferences(
    val items: List<RecommendationPreference>,
    /** 平台给的一句说明（本端偏好用中文说明「这些偏好保存在本机」）。 */
    val note: String? = null,
)

/** 一次改动里的一项值：选项式是字符串，滑杆式是数字。 */
sealed interface PreferenceValue {
    data class Text(val value: String) : PreferenceValue
    data class Number(val value: Float) : PreferenceValue
}

/**
 * 偏好的清洗与差异计算：界面交上来的草稿可能包含旧版本、坏值、已删除的项，
 * 这里统一夹回合法范围再交给平台或存储。
 */
object RecommendationPreferencesEditor {

    /**
     * 清洗平台 / 存储交来的偏好项：
     *  - key 为空的丢掉；同一个 key 只留第一项；
     *  - 选项式的值不在选项里 → 退回默认值；
     *  - 滑杆式的值夹回 [min, max]，并应用 snapWithin。
     */
    fun sanitize(items: List<RecommendationPreference>): List<RecommendationPreference> {
        val seen = HashSet<String>()
        val out = ArrayList<RecommendationPreference>(items.size)
        items.forEach { item ->
            if (item.key.isBlank() || !seen.add(item.key)) return@forEach
            out += when (item) {
                is RecommendationPreference.Choice -> {
                    val values = item.options.mapTo(HashSet()) { it.value }
                    val defaultValue = item.defaultValue.takeIf { it in values } ?: item.options.first().value
                    val value = item.value.takeIf { it in values } ?: defaultValue
                    item.copy(value = value, defaultValue = defaultValue)
                }

                is RecommendationPreference.Ratio -> {
                    val raw = item.value.coerceIn(item.min, item.max)
                    val snapped = item.snapWithin?.let { within ->
                        if (kotlin.math.abs(raw - item.defaultValue) <= within) item.defaultValue else raw
                    } ?: raw
                    item.copy(value = snapped)
                }
            }
        }
        return out
    }

    /** 草稿与当前值的差异；空 map = 没有改动。 */
    fun changes(
        items: List<RecommendationPreference>,
        draft: Map<String, PreferenceValue>,
    ): Map<String, PreferenceValue> = buildMap {
        items.forEach { item ->
            val candidate = draft[item.key] ?: return@forEach
            when (item) {
                is RecommendationPreference.Choice -> {
                    val next = (candidate as? PreferenceValue.Text)?.value ?: return@forEach
                    if (next != item.value && item.options.any { it.value == next }) {
                        put(item.key, PreferenceValue.Text(next))
                    }
                }

                is RecommendationPreference.Ratio -> {
                    val next = (candidate as? PreferenceValue.Number)?.value ?: return@forEach
                    val clamped = next.coerceIn(item.min, item.max)
                    if (kotlin.math.abs(clamped - item.value) > 1e-4f) {
                        put(item.key, PreferenceValue.Number(clamped))
                    }
                }
            }
        }
    }

    /** 把改动写回一份偏好（用于「保存成功」后更新界面）。 */
    fun apply(
        items: List<RecommendationPreference>,
        changes: Map<String, PreferenceValue>,
    ): List<RecommendationPreference> = items.map { item ->
        when (item) {
            is RecommendationPreference.Choice ->
                (changes[item.key] as? PreferenceValue.Text)
                    ?.value
                    ?.takeIf { next -> item.options.any { it.value == next } }
                    ?.let { item.copy(value = it) } ?: item

            is RecommendationPreference.Ratio ->
                (changes[item.key] as? PreferenceValue.Number)
                    ?.value
                    ?.let { item.copy(value = it.coerceIn(item.min, item.max)) } ?: item
        }
    }

    fun defaults(items: List<RecommendationPreference>): Map<String, PreferenceValue> =
        items.associate { item ->
            item.key to when (item) {
                is RecommendationPreference.Choice -> PreferenceValue.Text(item.defaultValue)
                is RecommendationPreference.Ratio -> PreferenceValue.Number(item.defaultValue)
            }
        }
}
