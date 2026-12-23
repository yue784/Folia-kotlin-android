package dev.folia.domain.model

/**
 * 速记簿条目（对应 major `useScratchpadStore.ts` 的 `ScratchpadEntry`）。
 *
 * 一条 = 收进速记簿的一首歌：按播放键（[Track.id]）去重，保留收集时的曲目快照与时间。
 * 整本按收集先后排列，界面上再按来源分组（在线平台 / 本地 / Navidrome）。
 */
data class ScratchpadEntry(
    val key: String,
    val track: Track,
    val addedAt: Long,
    /** 收集时记下的来源称呼（可空；分组只看曲目本身）。 */
    val origin: String? = null,
)

/** 一个来源分组：组按第一次出现的先后排，组内保持整本里的顺序。 */
data class ScratchpadGroup(
    val key: String,
    val entries: List<ScratchpadEntry>,
)

/** 收进速记簿的结果（对应 major `ScratchpadAddResult`）。 */
data class ScratchpadAddResult(
    val added: Int = 0,
    val duplicates: Int = 0,
    val rejected: Int = 0,
)

/**
 * 速记簿条目的纯规则（对应 major `useScratchpadStore.ts` 的 append / group / move）。
 *
 * 与旧「每首一段文本」的 [ScratchpadText] 并存：文本是便签页，条目是收歌清单。
 */
object ScratchpadEntries {
    /** 速记簿最多收多少首。 */
    const val CAPACITY = 1000

    /** 条目所在的组：在线歌按平台，本地、Navidrome 各一组。 */
    fun groupKeyOf(track: Track): String {
        val id = track.id
        if (id.startsWith("online:")) {
            val provider = id.removePrefix("online:").substringBefore(':')
            return if (provider == "navidrome") "navidrome" else "online:$provider"
        }
        return "local"
    }

    /** 来源称呼：组头与行上的小标签用。 */
    fun sourceLabel(track: Track): String = when (val key = groupKeyOf(track)) {
        "local" -> "本地"
        "navidrome" -> "Navidrome"
        else -> key.removePrefix("online:")
    }

    /**
     * 把 [tracks] 追加到 [entries] 后面：已在里面的、超出容量的都不收。
     * 纯函数，返回新列表与结果计数。
     */
    fun append(
        entries: List<ScratchpadEntry>,
        tracks: List<Track>,
        origin: String? = null,
        now: Long = System.currentTimeMillis(),
        capacity: Int = CAPACITY,
    ): Pair<List<ScratchpadEntry>, ScratchpadAddResult> {
        val seen = entries.mapTo(HashSet()) { it.key }
        val next = ArrayList(entries)
        var added = 0
        var duplicates = 0
        var rejected = 0
        for (track in tracks) {
            val key = track.id
            if (key in seen) {
                duplicates++
                continue
            }
            if (next.size >= capacity) {
                rejected++
                continue
            }
            seen += key
            next += ScratchpadEntry(key = key, track = track, addedAt = now, origin = origin)
            added++
        }
        return next to ScratchpadAddResult(added = added, duplicates = duplicates, rejected = rejected)
    }

    /** 按来源分组，组按第一次出现的先后排。 */
    fun groups(entries: List<ScratchpadEntry>): List<ScratchpadGroup> {
        val grouped = LinkedHashMap<String, MutableList<ScratchpadEntry>>()
        for (entry in entries) {
            grouped.getOrPut(groupKeyOf(entry.track)) { ArrayList() } += entry
        }
        return grouped.map { (key, list) -> ScratchpadGroup(key, list) }
    }

    /**
     * 组内挪动：把 [movingKeys]（按它们原来的先后）挪到组内的 [targetIndex]（以挪走之后的组为准）。
     * 只改这一组在整本里占的位置，别的组的条目原地不动；不在组里的 key 忽略。
     */
    fun moveWithinGroup(
        entries: List<ScratchpadEntry>,
        groupKey: String,
        movingKeys: List<String>,
        targetIndex: Int,
    ): List<ScratchpadEntry> {
        val slots = ArrayList<Int>()
        val group = ArrayList<ScratchpadEntry>()
        entries.forEachIndexed { index, entry ->
            if (groupKeyOf(entry.track) == groupKey) {
                slots += index
                group += entry
            }
        }
        val moving = movingKeys.toSet()
        val moved = group.filter { it.key in moving }
        if (moved.isEmpty()) return entries
        val rest = group.filter { it.key !in moving }
        val at = targetIndex.coerceIn(0, rest.size)
        val reordered = rest.take(at) + moved + rest.drop(at)
        val next = entries.toMutableList()
        slots.forEachIndexed { index, slot -> next[slot] = reordered[index] }
        return next
    }

    /** 移除若干条（按 key）。 */
    fun remove(entries: List<ScratchpadEntry>, keys: Set<String>): List<ScratchpadEntry> {
        if (entries.none { it.key in keys }) return entries
        return entries.filter { it.key !in keys }
    }
}
