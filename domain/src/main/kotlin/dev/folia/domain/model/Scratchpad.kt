package dev.folia.domain.model

/**
 * 便签（scratchpad）—— 契约 01 号「弹层体系 · scratchpad」/ 23 号主页组的三项设置。
 *
 * 便签是「听歌时的草稿纸」：按曲目 id 存一段自由文本，不参与播放、不进曲库。
 * 存取由 `ScratchpadRepository` 负责（`Map<trackId, text>`），这里只定义文本规则（纯函数）。
 */
object ScratchpadText {

    /** 单条便签的字符上限：够写几十行，又不至于把 DataStore 撑爆。 */
    const val MAX_CHARS = 8000

    /**
     * 写入前的规范化：
     *  - 统一 `\r\n` / `\r` 为 `\n`；
     *  - 去掉行尾空白（避免手机输入法留下的空格让"空便签"判不出来）；
     *  - 去掉开头结尾的空行；
     *  - 超过 [MAX_CHARS] 截断（按字符，不拆代理对）。
     */
    fun normalize(input: String): String {
        val unified = input.replace("\r\n", "\n").replace('\r', '\n')
        val trimmedLines = unified.split('\n').joinToString("\n") { it.trimEnd() }
        val trimmed = trimmedLines.trim('\n')
        if (trimmed.length <= MAX_CHARS) return trimmed
        val end = if (trimmed[MAX_CHARS - 1].isHighSurrogate()) MAX_CHARS - 1 else MAX_CHARS
        return trimmed.substring(0, end)
    }

    /** 规范化后没有内容 = 空便签（保存时等价于删除）。 */
    fun isBlank(input: String): Boolean = normalize(input).isEmpty()

    /** 行数（空文本算 0）。 */
    fun lineCount(text: String): Int {
        val normalized = normalize(text)
        return if (normalized.isEmpty()) 0 else normalized.count { it == '\n' } + 1
    }

    /** 字符数（不含被 trim 掉的尾部空白之外的处理，直接按规范化文本计）。 */
    fun charCount(text: String): Int = normalize(text).length

    /** 列表里的一行摘要：压缩空白、截断到 [max] 个字符。 */
    fun preview(text: String, max: Int = 48): String {
        val flat = normalize(text).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (flat.length <= max) return flat
        val cut = if (flat[max - 1].isHighSurrogate()) max - 1 else max
        return flat.substring(0, cut).trimEnd() + "…"
    }
}

// ---- 标签（song notes 的标签能力）----

/**
 * 一条便签标签：key 是规整后的小写（「Rock」与「rock」是同一个标签），
 * name 是第一次打上时的写法（大小写照用户写的）。
 */
data class ScratchpadTag(
    val key: String,
    val name: String,
)

/**
 * 全部便签标签的状态：
 * - [order]：全局标签表，按标签第一次出现的先后（创建顺序）；
 * - [tracksByTag]：标签 key → 曲目 id 列表，按打上该标签的先后（列表首位 = 最早打上标签的那首）。
 *
 * 一首歌可以挂在多个标签下；标签下没有曲目时就不该留在表里（由 [ScratchpadTags] 的纯函数维护）。
 */
data class ScratchpadTagState(
    val order: List<ScratchpadTag> = emptyList(),
    val tracksByTag: Map<String, List<String>> = emptyMap(),
) {
    /** 某一首的标签（按全局标签表顺序）。 */
    fun tagsOf(trackId: String): List<ScratchpadTag> =
        order.filter { tag -> tracksByTag[tag.key]?.contains(trackId) == true }
}

/** 一个标签下的分组：标签本身 + 曲目（按打上标签的先后；[trackIds] 至少一首）。 */
data class ScratchpadTagGroup(
    val tag: ScratchpadTag,
    val trackIds: List<String>,
)

/**
 * 标签规则（纯函数）：规范写法、去重、全局顺序、按标签筛选、取标签下最早的曲目。
 *
 * 与 major `songNotesModel.ts` 的语义一致，但按本端「一首歌一条便签」简化：
 * 标签 key 小写归一；标签表按第一次打上的先后；标签下没有曲目就整条移除。
 */
object ScratchpadTags {
    /** 一个标签最多几个字（按码点）。 */
    const val MAX_TAG_LENGTH = 64

    /** 一首歌最多挂几个标签。 */
    const val MAX_TAGS_PER_TRACK = 32

    /**
     * 规整一个标签的写法：去掉开头连续的 `#` / `＃` 与空白，中间空白并成一个空格，去掉首尾空白，
     * 按码点截到 [MAX_TAG_LENGTH]。规整完为空返回 null。
     */
    fun normalizeName(raw: String): String? {
        val stripped = raw.trim().trimStart { it == '#' || it == '＃' || it.isWhitespace() }
        val collapsed = stripped.replace(Regex("\\s+"), " ").trim()
        if (collapsed.isEmpty()) return null
        return takeCodePoints(collapsed, MAX_TAG_LENGTH)
    }

    /** 标签的 key：规整后的写法转小写（「Rock」与「rock」是同一个标签）。 */
    fun keyOf(name: String): String = name.lowercase()

    /** 规整一组输入标签：逐个规范化，按 key 去重（保留第一次出现的写法与顺序），最多 [MAX_TAGS_PER_TRACK] 个。 */
    fun normalizeList(raw: List<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (item in raw) {
            val name = normalizeName(item) ?: continue
            if (!seen.add(keyOf(name))) continue
            out += name
            if (out.size >= MAX_TAGS_PER_TRACK) break
        }
        return out
    }

    /**
     * 给 [trackId] 加上标签 [rawName]；返回新状态（不变时返回原对象）。
     *
     * - 名称为空 / 曲目 id 为空 / 已在这首上 / 这首已有 [MAX_TAGS_PER_TRACK] 个标签：不变；
     * - 标签 key 已在全局表里：只把曲目追加到该标签的曲目列表末尾（沿用已有写法）；
     * - 新标签：追加到全局表末尾（创建顺序），曲目列表只有这一首。
     */
    fun addTag(state: ScratchpadTagState, trackId: String, rawName: String): ScratchpadTagState {
        if (trackId.isBlank()) return state
        val name = normalizeName(rawName) ?: return state
        val key = keyOf(name)
        val existing = state.tracksByTag[key].orEmpty()
        if (trackId in existing) return state
        if (state.tagsOf(trackId).size >= MAX_TAGS_PER_TRACK) return state
        val known = state.order.any { it.key == key }
        return state.copy(
            order = if (known) state.order else state.order + ScratchpadTag(key, name),
            tracksByTag = state.tracksByTag + (key to (existing + trackId)),
        )
    }

    /**
     * 从 [trackId] 移除标签 [rawTag]（写法或 key 都可以）；返回新状态。
     *
     * 其它标签、其它曲目都不受影响；标签下最后一首被移走时，标签从全局表与曲目表里一起删掉。
     */
    fun removeTag(state: ScratchpadTagState, trackId: String, rawTag: String): ScratchpadTagState {
        val rawName = normalizeName(rawTag) ?: return state
        val key = keyOf(rawName)
        val existing = state.tracksByTag[key] ?: return state
        if (trackId !in existing) return state
        val remaining = existing.filter { it != trackId }
        return if (remaining.isEmpty()) {
            state.copy(
                order = state.order.filter { it.key != key },
                tracksByTag = state.tracksByTag - key,
            )
        } else {
            state.copy(tracksByTag = state.tracksByTag + (key to remaining))
        }
    }

    /** 标签下按打上标签先后排列的曲目 id（[available] 非空时只留当前还在的曲目）；没有这个标签时为空表。 */
    fun tracksWithTag(
        state: ScratchpadTagState,
        rawTag: String,
        available: Set<String>? = null,
    ): List<String> {
        val name = normalizeName(rawTag) ?: return emptyList()
        val ids = state.tracksByTag[keyOf(name)] ?: return emptyList()
        return ids.filter { available == null || it in available }.distinct()
    }

    /** 标签下最早打上标签的曲目 id（[available] 非空时跳过不在的曲目）；没有时 null。 */
    fun earliestTrackOf(
        state: ScratchpadTagState,
        rawTag: String,
        available: Set<String>? = null,
    ): String? = tracksWithTag(state, rawTag, available).firstOrNull()

    /**
     * 按全局标签表顺序列出每个标签下的曲目（[available] 非空时只留还在的曲目）；
     * 曲目为空的标签（例如曲目都不在本地了）不产出分组，也不会出现在首页/筛选里。
     */
    fun tagGroups(
        state: ScratchpadTagState,
        available: Set<String>? = null,
    ): List<ScratchpadTagGroup> = state.order.mapNotNull { tag ->
        val ids = state.tracksByTag[tag.key].orEmpty()
            .filter { available == null || it in available }
            .distinct()
        if (ids.isEmpty()) null else ScratchpadTagGroup(tag, ids)
    }


    /**
     * 标签改名（对应 major「整理标签 · 改名」）：新名字规整后与原名 key 相同则只更新写法；
     * 新 key 已存在则合并过去（把本标签下的曲目按顺序并到对方末尾，原标签移除，保留对方的写法）；
     * 否则改 key 与写法，全局位置不变。
     */
    fun renameTag(state: ScratchpadTagState, key: String, rawNewName: String): ScratchpadTagState {
        val tag = state.order.firstOrNull { it.key == key } ?: return state
        val name = normalizeName(rawNewName) ?: return state
        val newKey = keyOf(name)
        if (newKey == key) return if (tag.name == name) state else state.copy(order = state.order.map { if (it.key == key) it.copy(name = name) else it })
        val existingTracks = state.tracksByTag[key].orEmpty()
        val targetTracks = state.tracksByTag[newKey].orEmpty()
        if (targetTracks.isNotEmpty() || state.order.any { it.key == newKey }) {
            val merged = (targetTracks + existingTracks).distinct()
            return state.copy(
                order = state.order.filter { it.key != key },
                tracksByTag = state.tracksByTag - key + (newKey to merged),
            )
        }
        return state.copy(
            order = state.order.map { if (it.key == key) ScratchpadTag(newKey, name) else it },
            tracksByTag = state.tracksByTag - key + (newKey to existingTracks),
        )
    }

    /** 删除一个标签（评论不受影响）：从全局表与所有曲目上一起移除。 */
    fun deleteTag(state: ScratchpadTagState, key: String): ScratchpadTagState {
        if (state.order.none { it.key == key }) return state
        return state.copy(order = state.order.filter { it.key != key }, tracksByTag = state.tracksByTag - key)
    }

    /** 标签在全局表里往前 / 往后挪一格。 */
    fun moveTag(state: ScratchpadTagState, key: String, delta: Int): ScratchpadTagState {
        val index = state.order.indexOfFirst { it.key == key }
        if (index < 0) return state
        val target = (index + delta).coerceIn(0, state.order.lastIndex)
        if (target == index) return state
        val list = state.order.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        return state.copy(order = list)
    }

    /** 按码点截断，不拆代理对。 */
    private fun takeCodePoints(text: String, max: Int): String {
        if (text.length <= max) return text
        var end = 0
        var count = 0
        while (end < text.length && count < max) {
            end += Character.charCount(text.codePointAt(end))
            count++
        }
        return text.substring(0, end)
    }
}
