package dev.folia.domain.lyrics.beatfx

import dev.folia.domain.model.LyricVisualStyle

/**
 * 智能动感模式（上游 `services/beatFx/beatEffects.ts` + `smartBeatSettings.ts` + `types.ts` 的
 * `SmartBeatSettings`）的纯数据模型、效果注册表与设置编解码。
 *
 * 与上游的对应关系：
 *  - [SmartBeatMode] = `SmartBeatMode`（off / cached / on 三档）；
 *  - [BeatEffectSetting] / [SmartBeatSettings] = 同名接口；效果强度 0..2，1 是调好的样子；
 *  - [BeatEffectIds] = `BEAT_EFFECT_IDS`（`<mode>.<name>` 稳定 id）；
 *  - [BeatEffectDefs] = `entry.tsx` 上各 registry 条目声明的 `beatEffects: BeatEffectDef[]`；
 *  - [SmartBeatSettings.fromSettings] = `resolveSmartBeatSettings` 的读取侧（含旧键折叠）。
 *
 * 本端设置表是扁平的 `Map<String, String>`（[dev.folia.domain.repository.SettingsRepository]），
 * 所以 settings 侧把上游一个 localStorage JSON 对象拆成两个键：
 *  - [SmartBeatKeys.MODE]：`off` / `cached` / `on`；
 *  - [SmartBeatKeys.EFFECTS]：每个被改过的效果一行（见 [SmartBeatCodec]）。
 * 旧版本（v0.2）的全局「随拍律动」开关与强度（[SmartBeatKeys.LEGACY_BEAT_REACTIVE] /
 * [SmartBeatKeys.LEGACY_BEAT_INTENSITY]）在新键完全缺席时折进各效果的强度，见 [SmartBeatSettings.fromSettings]。
 */

/** 智能动感模式三档（上游 `SmartBeatMode`）。 */
enum class SmartBeatMode(val key: String) {
    /** 关闭：所有画面保持原来的频谱响应，不读取也不运行分析。 */
    OFF("off"),

    /** 只用已分析：动感效果照常生效，但只用本机已有结果，不新触发分析。 */
    CACHED("cached"),

    /** 开启：动感效果按音乐驱动画面，分析由本端分析调度器排程。 */
    ON("on"),
    ;

    companion object {
        fun fromKey(key: String?): SmartBeatMode? = entries.firstOrNull { it.key == key }
    }
}

/** 效果的数据来源（上游 `BeatEffectSource`）：节拍表 / 鼓点 / 鼓点+人声包络。 */
enum class BeatEffectSource(val key: String) {
    /** beat 分析产出的节拍表（上游 beat_this）。 */
    BEATS("beats"),

    /** 鼓点时间线（上游 htdemucs 鼓声分轨）。 */
    DRUMS("drums"),

    /** 鼓点 + 人声包络（上游 htdemucs 鼓 + 人声，雾笺「疏雨轻车」）。 */
    STEMS("stems"),
}

/** 效果的一个可单独调强度的分项（上游 `BeatEffectPart`）。 */
data class BeatEffectPart(val key: String, val name: String)

/** 一个动感效果的声明（上游 `BeatEffectDef`）。 */
data class BeatEffectDef(
    /** 稳定 id，存设置、跨端配置都用它：`<mode>.<name>`。 */
    val id: String,
    /** 四字名称（上游 `options.beatEffect_*` 的中文文案）。 */
    val name: String,
    /** 一句话说明（上游 `options.beatEffect_*Desc`）。 */
    val desc: String,
    /** 数据来源。 */
    val source: BeatEffectSource,
    /** 分项列表：有就按分项各一条强度滑条，没有就用 [BeatEffectSetting.strength]。 */
    val parts: List<BeatEffectPart> = emptyList(),
    /** 已停用：保留声明与代码但永不播放、也不在设置里提供。 */
    val retired: Boolean = false,
)

/** 全部效果 id，与上游 `BEAT_EFFECT_IDS` 逐项一致（含尚未移植样式的 id，跨端配置保持可读）。 */
object BeatEffectIds {
    const val SONNET_LENS_TEAR = "sonnet.lensTear"
    const val DIORAMA_RIPPLE = "diorama.ripple"
    const val PENDOLO_DRUMHEAD = "pendolo.drumhead"
    const val PENDOLO_GEAR_BEATS = "pendolo.gearBeats"
    const val LATENT_PULSE = "latent.pulse"
    const val HANABI_BEAT_BURSTS = "hanabi.beatBursts"
    const val HANABI_BEAT_PULSE = "hanabi.beatPulse"
    const val TEMPERA_INK_FLASH = "tempera.inkFlash"
    const val MACHI_NEON_PULSE = "machi.neonPulse"
    const val MACHI_DRUM_RIPPLE = "machi.drumRipple"
    const val MACHI_SCREEN_FLASH = "machi.screenFlash"
    const val NEBBIA_DRIZZLE_RIDE = "nebbia.drizzleRide"
    const val NEBBIA_AQUA_BEAT = "nebbia.aquaBeat"
    const val METAPHOR_ANNIHILATION = "metaphor.annihilation"
    const val TUNE_ACTOR_BEAT = "tune.actorBeat"
}

/** 效果强度上限；1 是调好的样子（滑条中点）。 */
const val BEAT_EFFECT_STRENGTH_MAX = 2f

/** 一个效果自身的设置（上游 `BeatEffectSetting`）。 */
data class BeatEffectSetting(
    val on: Boolean = true,
    /** 0..2；有 [BeatEffectDef.parts] 时不用它。 */
    val strength: Float = 1f,
    /** 分项强度：按 part key 存，没动过的分项按 1。 */
    val parts: Map<String, Float> = emptyMap(),
)

/** 没被改过的效果按默认值：开、强度 1（上游 `BEAT_EFFECT_DEFAULT`）。 */
val BEAT_EFFECT_DEFAULT = BeatEffectSetting()

/** 智能动感模式设置（上游 `SmartBeatSettings`）：全局三档 + 各效果自身的开关 / 强度。 */
data class SmartBeatSettings(
    val mode: SmartBeatMode = SmartBeatMode.OFF,
    /** 以效果 id 为键；只存用户动过（或旧键折叠出来）的效果。 */
    val effects: Map<String, BeatEffectSetting> = emptyMap(),
) {
    /** 智能动感模式是否生效（上游 `smartBeatActive`：`on` 与 `cached` 都算开）。 */
    val isActive: Boolean get() = mode != SmartBeatMode.OFF

    /** 某效果的设置，没动过是默认值（上游 `resolveBeatEffectSetting`）。 */
    fun setting(id: String): BeatEffectSetting = effects[id] ?: BEAT_EFFECT_DEFAULT

    /**
     * 某效果此刻的强度 0..2（上游 `getBeatEffectStrength` + `isBeatEffectPlaying` 的读侧）：
     * 模式关闭、效果停用或关掉本身，都是 0；没动过的效果按默认强度 1。
     */
    fun strengthOf(id: String): Float {
        if (!isActive) return 0f
        if (BeatEffectDefs.byId(id)?.retired == true) return 0f
        val setting = setting(id)
        if (!setting.on) return 0f
        return setting.strength.let { if (it.isFinite()) it.coerceIn(0f, BEAT_EFFECT_STRENGTH_MAX) else 1f }
    }

    /** 某分项的强度 0..2（上游 `resolveBeatEffectPartStrength`），没动过是 1。 */
    fun partStrength(id: String, part: String): Float {
        val value = setting(id).parts[part] ?: 1f
        return if (value.isFinite()) value.coerceIn(0f, BEAT_EFFECT_STRENGTH_MAX) else 1f
    }

    companion object {
        val DEFAULT = SmartBeatSettings()

        /**
         * 设置表 → 智能动感设置。新键（[SmartBeatKeys.MODE] / [SmartBeatKeys.EFFECTS]）任一存在时以新键为准，
         * 缺的字段回落到默认 / 旧键；两个新键都没有时，才把旧版全局「随拍律动」折进各效果（见 [LEGACY_BEAT_EFFECT_IDS]）。
         *
         * 旧版是一个全局开关 × 0..1 强度，作用在所有当时已接线的效果上；上游的旧键折叠只落在
         * `LEGACY_BEAT_LIST_EFFECT_IDS`（sonnet.lensTear / diorama.ripple），本端把当时接线的效果全列进
         * [LEGACY_BEAT_EFFECT_IDS]，保持升级前后的观感一致。
         */
        fun fromSettings(settings: Map<String, String>): SmartBeatSettings {
            val modeRaw = settings[SmartBeatKeys.MODE]
            val effectsRaw = settings[SmartBeatKeys.EFFECTS]
            val legacyReactive = settings[SmartBeatKeys.LEGACY_BEAT_REACTIVE]?.let { it == "true" }
            val legacyIntensity = settings[SmartBeatKeys.LEGACY_BEAT_INTENSITY]
                ?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)

            if (modeRaw == null && effectsRaw == null) {
                if (legacyReactive != true) return DEFAULT
                val strength = ((legacyIntensity ?: 0f) * 2f).coerceIn(0f, BEAT_EFFECT_STRENGTH_MAX)
                return SmartBeatSettings(
                    mode = SmartBeatMode.ON,
                    effects = LEGACY_BEAT_EFFECT_IDS.associateWith { BeatEffectSetting(on = true, strength = strength) },
                )
            }

            val mode = SmartBeatMode.fromKey(modeRaw)
                ?: if (legacyReactive == true) SmartBeatMode.ON else SmartBeatMode.OFF
            // 已有新键时以新键为准：EFFECTS 缺席就是没动过任何效果，不再回填旧强度。
            val effects = if (effectsRaw != null) SmartBeatCodec.decodeEffects(effectsRaw) else emptyMap()
            return SmartBeatSettings(mode = mode, effects = effects)
        }

        /** 效果设置 → 存储字符串（[SmartBeatKeys.EFFECTS]）。 */
        fun encodeEffects(effects: Map<String, BeatEffectSetting>): String = SmartBeatCodec.encodeEffects(effects)

        /** 存储字符串 → 效果设置（[SmartBeatKeys.EFFECTS]）。 */
        fun decodeEffects(raw: String?): Map<String, BeatEffectSetting> = SmartBeatCodec.decodeEffects(raw)
    }
}

/** 智能动感设置的扁平键名。 */
object SmartBeatKeys {
    /** 模式：`off` / `cached` / `on`。 */
    const val MODE = "smart_beat_mode"

    /** 各效果设置（[SmartBeatCodec] 的行格式）。 */
    const val EFFECTS = "smart_beat_effects"

    /** 旧版全局「随拍律动」开关（v0.2）；仅在新键缺席时读取。 */
    const val LEGACY_BEAT_REACTIVE = "lyric_beat_reactive"

    /** 旧版全局「律动强度」0..1（v0.2）；仅在新键缺席时读取。 */
    const val LEGACY_BEAT_INTENSITY = "lyric_beat_intensity"
}

/**
 * 旧版全局开关 / 强度折叠进的效果（上游 `LEGACY_BEAT_LIST_EFFECT_IDS`）：
 * 只折叠上游历史上受旧开关控制、且有稳定效果声明的两项。
 */
internal val LEGACY_BEAT_EFFECT_IDS: List<String> = listOf(
    BeatEffectIds.SONNET_LENS_TEAR,
    BeatEffectIds.DIORAMA_RIPPLE,
)

/**
 * 效果设置的行格式编解码（domain 不依赖 JSON 库，沿用 [TemperaStyleCodec] 的等价格式思路）。
 *
 * 一行一个效果，字段用 `|` 分开：`id|on|strength|part=value;part=value`
 * （on 为 1/0；strength 是 0..2 的十进制浮点；分项可空）。
 * 解析规则对齐上游 `resolveSmartBeatSettings`：id 必须匹配 `<mode>.<name>`、
 * 最多 64 个效果、最多 8 个分项、非法字段保留旧值 / 丢弃、数值夹到 0..2。
 */
object SmartBeatCodec {
    private val EFFECT_ID = Regex("^[A-Za-z0-9_-]{1,32}\\.[A-Za-z0-9_-]{1,32}$")
    private val PART_KEY = Regex("^[A-Za-z0-9_-]{1,32}$")
    private const val MAX_EFFECTS = 64
    private const val MAX_PARTS = 8

    private fun clampStrength(value: Float?, fallback: Float): Float =
        if (value != null && value.isFinite()) value.coerceIn(0f, BEAT_EFFECT_STRENGTH_MAX) else fallback

    fun decodeEffects(raw: String?): Map<String, BeatEffectSetting> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val result = LinkedHashMap<String, BeatEffectSetting>()
        for (line in raw.split('\n')) {
            if (line.isEmpty()) continue
            val fields = line.split('|')
            if (fields.size < 3) continue
            val id = fields[0]
            if (!EFFECT_ID.matches(id)) continue
            if (id !in result && result.size >= MAX_EFFECTS) continue
            val current = result[id] ?: BEAT_EFFECT_DEFAULT
            val on = when (fields[1]) {
                "1", "true" -> true
                "0", "false" -> false
                else -> current.on
            }
            val strength = clampStrength(fields[2].toFloatOrNull(), current.strength)

            val parts = LinkedHashMap<String, Float>()
            if (fields.size > 3 && fields[3].isNotEmpty()) {
                for (entry in fields[3].split(';')) {
                    val eq = entry.indexOf('=')
                    if (eq <= 0) continue
                    val key = entry.substring(0, eq)
                    if (!PART_KEY.matches(key)) continue
                    if (key !in parts && parts.size >= MAX_PARTS) continue
                    parts[key] = clampStrength(entry.substring(eq + 1).toFloatOrNull(), parts[key] ?: 1f)
                }
            }
            result[id] = BeatEffectSetting(
                on = on,
                strength = strength,
                parts = if (parts.isEmpty()) current.parts else current.parts + parts,
            )
        }
        return result
    }

    fun encodeEffects(effects: Map<String, BeatEffectSetting>): String =
        effects.entries.take(MAX_EFFECTS).joinToString("\n") { (id, setting) ->
            if (!EFFECT_ID.matches(id)) return@joinToString ""
            val parts = setting.parts.entries.take(MAX_PARTS)
                .joinToString(";") { (key, value) -> "$key=$value" }
            "$id|${if (setting.on) 1 else 0}|${setting.strength}|$parts"
        }.split('\n').filter { it.isNotEmpty() }.joinToString("\n")
}

/**
 * 该样式在设置里提供的动感效果（上游 registry 条目上的 `beatEffects`）。
 *
 * 只声明本端已经实现并接线的效果；上游的 sonnet.lensTear、pendolo.drumhead、nebbia.drizzleRide /
 * nebbia.aquaBeat（以及尚未移植样式 machi / metaphor 的效果）待对应样式实现后加入。
 */
object BeatEffectDefs {
    val SONNET_LENS_TEAR = BeatEffectDef(
        id = BeatEffectIds.SONNET_LENS_TEAR,
        name = "推镜裂光",
        desc = "跟着节拍识别：每拍镜头推近，小节第一拍撕裂并泛起辉光。",
        source = BeatEffectSource.BEATS,
    )
    val DIORAMA_RIPPLE = BeatEffectDef(
        id = BeatEffectIds.DIORAMA_RIPPLE,
        name = "水镜涟漪",
        desc = "跟着节拍识别：粒子每拍泛起涟漪，小节第一拍泛起大涟漪，正在唱的字随拍跳动。",
        source = BeatEffectSource.BEATS,
    )
    val PENDOLO_DRUMHEAD = BeatEffectDef(
        id = BeatEffectIds.PENDOLO_DRUMHEAD,
        name = "仿真鼓面",
        desc = "跟着鼓点分析：底鼓让表盘鼓起，重的震屏；军鼓打在偏处，表盘朝那边倾；镲片点亮刻度和内圈。",
        source = BeatEffectSource.DRUMS,
    )
    val PENDOLO_GEAR_BEATS = BeatEffectDef(
        id = BeatEffectIds.PENDOLO_GEAR_BEATS,
        name = "齿轮随拍",
        desc = "齿轮跟着节拍识别转动。（已停用）",
        source = BeatEffectSource.BEATS,
        retired = true,
    )
    val LATENT_PULSE = BeatEffectDef(
        id = BeatEffectIds.LATENT_PULSE,
        name = "潮汐脉动",
        desc = "隐现背景的流速随节拍识别脉动。（已停用）",
        source = BeatEffectSource.BEATS,
        retired = true,
    )
    val HANABI_BEAT_BURSTS = BeatEffectDef(
        id = BeatEffectIds.HANABI_BEAT_BURSTS,
        name = "随拍开花",
        desc = "跟着节拍识别：每拍在夜空里开一朵小烟花，小节第一拍提前升空、正好在拍上开一朵大的；重的拍开得更大。",
        source = BeatEffectSource.BEATS,
    )
    val HANABI_BEAT_PULSE = BeatEffectDef(
        id = BeatEffectIds.HANABI_BEAT_PULSE,
        name = "随拍推镜",
        desc = "跟着节拍识别：整个画面每拍推近一下、轻轻一摆，小节第一拍推得更深。",
        source = BeatEffectSource.BEATS,
    )
    val TEMPERA_INK_FLASH = BeatEffectDef(
        id = BeatEffectIds.TEMPERA_INK_FLASH,
        name = "墨染奥行",
        desc = "给凝彩加上景深和运镜，并跟着鼓点分析：纸面带一层浅灰水渍，底鼓、军鼓打下时漫过一片墨渍，约半秒淡回。",
        source = BeatEffectSource.DRUMS,
    )
    val MACHI_NEON_PULSE = BeatEffectDef(
        id = BeatEffectIds.MACHI_NEON_PULSE,
        name = "霓虹随拍",
        desc = "跟着节拍识别：招牌霓虹分组轮流亮起、暗下，店里的灯和亮窗每小节跟着涨落。",
        source = BeatEffectSource.BEATS,
    )
    val MACHI_DRUM_RIPPLE = BeatEffectDef(
        id = BeatEffectIds.MACHI_DRUM_RIPPLE,
        name = "鼓点涟漪",
        desc = "跟着鼓点分析：底鼓打下时，从歌词屏脚下在湿地面荡开一圈涟漪，倒影跟着晃。",
        source = BeatEffectSource.DRUMS,
    )
    val MACHI_SCREEN_FLASH = BeatEffectDef(
        id = BeatEffectIds.MACHI_SCREEN_FLASH,
        name = "大屏闪拍",
        desc = "跟着鼓点分析：每下军鼓在歌词大屏的一处慢慢亮起、再慢慢暗下。",
        source = BeatEffectSource.DRUMS,
    )
    val NEBBIA_DRIZZLE_RIDE = BeatEffectDef(
        id = BeatEffectIds.NEBBIA_DRIZZLE_RIDE,
        name = "疏雨轻车",
        desc = "雨跟人声、车跟底鼓：唱得越响玻璃上的雨点越多，底鼓让车颠一下；雨点和颠簸各一条强度。",
        source = BeatEffectSource.STEMS,
        parts = listOf(
            BeatEffectPart("rain", "雨点强度"),
            BeatEffectPart("bump", "颠簸强度"),
        ),
    )
    val NEBBIA_AQUA_BEAT = BeatEffectDef(
        id = BeatEffectIds.NEBBIA_AQUA_BEAT,
        name = "舞潮踏拍",
        desc = "窗外是水族箱时跟着节拍：水母收一下、水草摇一下、沙底冒泡、聚光灯放大；拍越重动得越大。",
        source = BeatEffectSource.BEATS,
        parts = listOf(
            BeatEffectPart("jelly", "水母"),
            BeatEffectPart("weed", "水草"),
            BeatEffectPart("bubble", "气泡"),
            BeatEffectPart("spot", "聚光灯"),
        ),
    )
    val METAPHOR_ANNIHILATION = BeatEffectDef(
        id = BeatEffectIds.METAPHOR_ANNIHILATION,
        name = "湮灭对撞",
        desc = "跟着节拍识别：两束墨正好在小节第一拍撞上、湮灭成碎片；平常每拍从对撞点放出一圈小冲击环。",
        source = BeatEffectSource.BEATS,
    )
    val TUNE_ACTOR_BEAT = BeatEffectDef(
        id = BeatEffectIds.TUNE_ACTOR_BEAT,
        name = "角色随拍",
        desc = "跟着节拍识别：小角色每拍点头或踏步，高能段在重拍上跳起来，拿着吉他时按拍扫弦。",
        source = BeatEffectSource.BEATS,
    )

    /** 全部声明（含停用项），供查找。 */
    val ALL: List<BeatEffectDef> = listOf(
        SONNET_LENS_TEAR, DIORAMA_RIPPLE, PENDOLO_DRUMHEAD, PENDOLO_GEAR_BEATS, LATENT_PULSE,
        HANABI_BEAT_BURSTS, HANABI_BEAT_PULSE, TEMPERA_INK_FLASH, MACHI_NEON_PULSE,
        MACHI_DRUM_RIPPLE, MACHI_SCREEN_FLASH, NEBBIA_DRIZZLE_RIDE, NEBBIA_AQUA_BEAT,
        METAPHOR_ANNIHILATION, TUNE_ACTOR_BEAT,
    )

    fun byId(id: String): BeatEffectDef? = ALL.firstOrNull { it.id == id }

    /** 设置里实际提供的效果：去掉停用项（上游 `offeredBeatEffects`）。 */
    fun offered(defs: List<BeatEffectDef>): List<BeatEffectDef> = defs.filter { !it.retired }

    /**
     * 某歌词样式声明的动感效果（上游各 `entry.tsx` 的 `beatEffects`）。
     * 目前只列本端已接线的样式；其余样式返回空表。
     */
    fun forStyle(style: LyricVisualStyle): List<BeatEffectDef> = when (style) {
        LyricVisualStyle.SONNET -> listOf(SONNET_LENS_TEAR)
        LyricVisualStyle.DIORAMA -> listOf(DIORAMA_RIPPLE)
        LyricVisualStyle.PENDOLO -> listOf(PENDOLO_DRUMHEAD)
        LyricVisualStyle.TEMPERA -> listOf(TEMPERA_INK_FLASH)
        LyricVisualStyle.HANABI -> listOf(HANABI_BEAT_BURSTS, HANABI_BEAT_PULSE)
        LyricVisualStyle.TUNE -> listOf(TUNE_ACTOR_BEAT)
        else -> emptyList()
    }
}
