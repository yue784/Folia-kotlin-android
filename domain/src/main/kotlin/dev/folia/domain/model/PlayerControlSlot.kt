package dev.folia.domain.model

/**
 * 胶囊上的用户控件池（对齐 major `types/playerControlSlots.ts`）：
 * 右侧两个槽位和展开胶囊顶部的快捷栏（浮岛）共用这一份控件池，一个控件只出现在一处。
 *
 * 键名、默认值与动作 id 原样沿用上游；这里只放「是什么」与摆放规则，图标和 handler 在 UI 层。
 */
enum class PlayerControlSlotAction(val key: String, val label: String) {
    LOOP("loop", "循环模式"),
    PREV("prev", "上一首"),
    NEXT("next", "下一首"),
    SHUFFLE("shuffle", "随机播放"),
    LIKE("like", "喜爱"),
    LYRICS_TIMELINE("lyrics-timeline", "歌词时间轴"),
    VOLUME("volume", "音量"),
    QUEUE("queue", "播放队列"),
    SONG_WALL("song-wall", "歌曲墙"),
    SLEEP_TIMER("sleep-timer", "定时关闭"),
    LOCATE("locate", "定位当前歌曲"),
    MARK_MOMENT("mark-moment", "记下这个时刻"),
    ADD_TO_PLAYLIST("add-to-playlist", "添加到歌单"),
    SUBTITLES("subtitles", "字幕调节"),
    LYRIC_STYLE("lyric-style", "歌词样式"),
    ;

    companion object {
        /** 默认主槽位：循环模式。 */
        val DEFAULT_PRIMARY = LOOP

        /** 默认副槽位：歌词时间轴。 */
        val DEFAULT_SECONDARY = LYRICS_TIMELINE

        /** 持久化键（原样沿用上游）。 */
        const val KEY_PRIMARY = "player_control_slot_primary"
        const val KEY_SECONDARY = "player_control_slot_secondary"
        const val KEY_ISLAND = "player_capsule_island"

        /** 快捷栏（浮岛）最多放几个（不算最右固定那颗命令面板按钮）。 */
        const val CAPSULE_ISLAND_MAX = 8

        /**
         * 快捷栏默认清单（`DEFAULT_CAPSULE_ISLAND`）：上游命令注册表声明上浮岛的那七条，按原顺序。
         */
        val DEFAULT_ISLAND: List<PlayerControlSlotAction> = listOf(
            VOLUME,
            LIKE,
            ADD_TO_PLAYLIST,
            SHUFFLE,
            SUBTITLES,
            MARK_MOMENT,
            LYRIC_STYLE,
        )

        /** 触屏点开的那一排不放音量：手机有实体音量键，音量滑块不好用手指拖。 */
        private val TOUCH_HIDDEN: Set<PlayerControlSlotAction> = setOf(VOLUME)

        /** 键 → 动作；非法/空值返回 null（调用方决定回退到哪个默认）。 */
        fun fromKey(value: String?): PlayerControlSlotAction? =
            entries.firstOrNull { it.key == value }

        /** 键 → 动作；非法值回退到 [fallback]。 */
        fun resolve(value: String?, fallback: PlayerControlSlotAction): PlayerControlSlotAction =
            fromKey(value) ?: fallback

        /** 快捷栏全被拿下时的持久化标记（空串在 kt 设置里等同「没设置过」，用 `-` 区分）。 */
        const val ISLAND_EMPTY = "-"

        /** 持久化串（逗号分隔键）→ 列表；非法项、重复项、已在槽位里的与超上限的去掉，非法整串用默认。 */
        fun normalizeIsland(
            raw: String?,
            primary: PlayerControlSlotAction,
            secondary: PlayerControlSlotAction,
        ): List<PlayerControlSlotAction> {
            val trimmed = raw?.trim()
            if (trimmed == ISLAND_EMPTY) return emptyList()
            val tokens = trimmed?.takeIf { it.isNotEmpty() }?.split(',')?.map { it.trim() }
            val parsed = tokens?.mapNotNull { fromKey(it) }?.takeIf { it.isNotEmpty() } ?: DEFAULT_ISLAND
            val seen = mutableSetOf(primary, secondary)
            val island = mutableListOf<PlayerControlSlotAction>()
            for (action in parsed) {
                if (!seen.add(action)) continue
                island.add(action)
                if (island.size >= CAPSULE_ISLAND_MAX) break
            }
            return island
        }

        /** 列表 → 持久化串。 */
        fun encodeIsland(island: List<PlayerControlSlotAction>): String =
            if (island.isEmpty()) {
                ISLAND_EMPTY
            } else {
                island.take(CAPSULE_ISLAND_MAX).joinToString(",") { it.key }
            }

        /** 快捷栏此刻真正画哪几个：去重、触屏去掉纯鼠标动作、去掉此刻不可用的、放不下从末尾截。 */
        fun resolveIsland(
            island: List<PlayerControlSlotAction>,
            slots: List<PlayerControlSlotAction>,
            touch: Boolean,
            limit: Int = Int.MAX_VALUE,
            isAvailable: (PlayerControlSlotAction) -> Boolean,
        ): List<PlayerControlSlotAction> {
            val clipped = limit.coerceAtLeast(0)
            return island.asSequence()
                .filter { it !in slots }
                .filter { !(touch && it in TOUCH_HIDDEN) }
                .filter(isAvailable)
                .take(clipped)
                .toList()
        }
    }
}
