package dev.folia.domain.recommendation

import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.RecommendationPreference
import dev.folia.domain.model.RecommendationPreferences
import dev.folia.domain.model.RecommendationPreferencesEditor

/**
 * 本端推荐偏好——跨音源、真实影响取数的那三项。
 *
 * 为什么需要它：上游的偏好由平台声明，而本端接的几个音源（网易云 / QQ / 酷狗 / 飞牛 /
 * 洛雪）都没有稳定的「推荐偏好」接口。只做一个空面板等平台，等于这块功能永远不可用。
 *
 * 所以这里定义三项**本端自己说了算**的偏好，并在探索页取数时真的按它们裁剪：
 *  - [MIX]：推荐页里「熟悉的口味」与「没听过的东西」的比例；
 *  - [DAILY_SIZE]：每日推荐取多少首（平台一次给 30，取多了也没用，取少了省流量）；
 *  - [FM_SIZE]：私人 FM 每批取多少首（取多了列表长、取少了要反复拉）。
 *
 * 值存在 `SettingsRepository` 的字符串键里，与其它设置同一套机制，不另造存储。
 */
object LocalRecommendationPreferences {

    const val MIX = "reco_mix"
    const val DAILY_SIZE = "reco_daily_size"
    const val FM_SIZE = "reco_fm_size"

    /** 推荐比例。 */
    enum class Mix(val key: String, val label: String) {
        BALANCED("balanced", "均衡"),
        FAMILIAR("familiar", "熟悉优先"),
        DISCOVER("discover", "探索优先");

        companion object {
            fun of(raw: String?): Mix = entries.firstOrNull { it.key == raw } ?: BALANCED
        }
    }

    private val DAILY_SIZES = listOf(20, 30, 50)
    private val FM_SIZES = listOf(10, 20, 30)

    fun items(values: Map<String, String>): List<RecommendationPreference> = listOf(
        RecommendationPreference.Choice(
            key = MIX,
            label = "推荐比例",
            options = Mix.entries.map { RecommendationPreference.Option(it.key, it.label) },
            value = Mix.of(values[MIX]).key,
            defaultValue = Mix.BALANCED.key,
        ),
        RecommendationPreference.Choice(
            key = DAILY_SIZE,
            label = "每日推荐数量",
            options = DAILY_SIZES.map { RecommendationPreference.Option(it.toString(), "$it 首") },
            value = (values[DAILY_SIZE]?.toIntOrNull() ?: 30).takeIf { it in DAILY_SIZES }?.toString() ?: "30",
            defaultValue = "30",
        ),
        RecommendationPreference.Choice(
            key = FM_SIZE,
            label = "私人 FM 每批数量",
            options = FM_SIZES.map { RecommendationPreference.Option(it.toString(), "$it 首") },
            value = (values[FM_SIZE]?.toIntOrNull() ?: 20).takeIf { it in FM_SIZES }?.toString() ?: "20",
            defaultValue = "20",
        ),
    )

    /** 面板的完整偏好集。 */
    fun preferences(values: Map<String, String>): RecommendationPreferences = RecommendationPreferences(
        items = RecommendationPreferencesEditor.sanitize(items(values)),
        note = "这些偏好保存在本机，对所有音源生效；改了之后探索页会按新口味重拉。",
    )

    /** 把一次改动翻译成设置键值对（面板保存时写回 [dev.folia.domain.repository.SettingsRepository]）。 */
    fun settingsOf(changes: Map<String, PreferenceValue>): Map<String, String> = buildMap {
        changes.forEach { (key, value) ->
            when (key) {
                MIX -> (value as? PreferenceValue.Text)?.value?.let { put(MIX, Mix.of(it).key) }
                DAILY_SIZE -> (value as? PreferenceValue.Text)?.value?.toIntOrNull()
                    ?.takeIf { it in DAILY_SIZES }?.let { put(DAILY_SIZE, it.toString()) }
                FM_SIZE -> (value as? PreferenceValue.Text)?.value?.toIntOrNull()
                    ?.takeIf { it in FM_SIZES }?.let { put(FM_SIZE, it.toString()) }
            }
        }
    }

    /** 探索页取数时用的强类型快照。 */
    data class Tuning(
        val mix: Mix,
        val dailySize: Int,
        val fmSize: Int,
    )

    fun tuning(values: Map<String, String>): Tuning = Tuning(
        mix = Mix.of(values[MIX]),
        dailySize = (values[DAILY_SIZE]?.toIntOrNull() ?: 30).takeIf { it in DAILY_SIZES } ?: 30,
        fmSize = (values[FM_SIZE]?.toIntOrNull() ?: 20).takeIf { it in FM_SIZES } ?: 20,
    )
}
