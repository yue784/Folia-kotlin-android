package dev.folia.domain.lyrics.tune

/** 角色（上游 `tuning.ts` 的 `characters`）：一个选择同时决定角色与场景装饰配色。 */
enum class TuneCharacter(val id: String, val label: String) {
    ORIGINAL("original", "原版"),
    CHATGPT("chatgpt", "ChatGPT"),
    CLAUDE("claude", "Claude"),
    DEEPSEEK("deepseek", "DeepSeek"),
    GEMINI("gemini", "Gemini"),
    FOLIA("folia", "Folia"),
    KIMI("kimi", "Kimi"),
    GLM("glm", "GLM"),
    ;

    companion object {
        fun fromId(value: String?): TuneCharacter = entries.firstOrNull { it.id == value } ?: ORIGINAL
    }
}

/** 场景选项（上游 `sceneChoices`）：编号顺序与运行时的场景号一致：flight 0、hills 1、room 2、snow 3。 */
enum class TuneSceneChoice(val key: String, val label: String) {
    AUTO("auto", "自动"),
    FLIGHT("flight", "飞行"),
    HILLS("hills", "山丘"),
    ROOM("room", "屋里"),
    SNOW("snow", "雪地"),
    ;

    val sceneIndex: Int
        get() = when (this) {
            AUTO -> -1
            FLIGHT -> 0
            HILLS -> 1
            ROOM -> 2
            SNOW -> 3
        }

    companion object {
        fun fromKey(value: String?): TuneSceneChoice = entries.firstOrNull { it.key == value } ?: AUTO

        /** 快速切换：自动时切到当前正在画的场景的下一个，最后一个之后回到自动（上游 `nextScene`）。 */
        fun next(current: TuneSceneChoice, shown: Int?): TuneSceneChoice {
            if (current == AUTO) {
                val fixed = listOf(FLIGHT, HILLS, ROOM, SNOW)
                return fixed[((shown ?: -1) + 1) % fixed.size]
            }
            return when (current) {
                FLIGHT -> HILLS
                HILLS -> ROOM
                ROOM -> SNOW
                SNOW, AUTO -> AUTO
            }
        }
    }
}

/** 调谐的调参数（上游 `TuneTuning`）。 */
data class TuneTuning(
    val character: TuneCharacter = TuneCharacter.ORIGINAL,
    val scene: TuneSceneChoice = TuneSceneChoice.AUTO,
    /** 主题关键字颜色是否上歌词横幅，默认开。 */
    val keywordColors: Boolean = true,
) {
    companion object {
        val DEFAULT = TuneTuning()

        fun normalize(character: String?, scene: String?, keywordColors: Boolean?): TuneTuning = TuneTuning(
            character = TuneCharacter.fromId(character),
            scene = TuneSceneChoice.fromKey(scene),
            keywordColors = keywordColors ?: DEFAULT.keywordColors,
        )
    }
}
