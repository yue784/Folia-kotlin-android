package dev.folia.domain.repository

import dev.folia.domain.model.ScratchpadAddResult
import dev.folia.domain.model.ScratchpadEntry
import dev.folia.domain.model.ScratchpadTag
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.Flow

/**
 * 便签存储契约（契约 01 号 scratchpad）：按曲目 id 存一段文本，并给每条便签挂标签。
 *
 * 读是 Flow：便签可能被别的入口改（未来的桌面同步 / 导入），UI 不应只信任自己写入的那一份。
 * 旧的三项（[notes] / [note] / [save]）保持原语义；标签是独立的一组接口，存储里各占各的 key，
 * 老数据不需要迁移。
 */
interface ScratchpadRepository {
    /** 全部便签（trackId → 文本），用于列表打「有便签」标记。 */
    val notes: Flow<Map<String, String>>

    /** 某一首的便签；没有时发空串。 */
    fun note(trackId: String): Flow<String>

    /** 保存；文本规范化后为空 = 删除。 */
    suspend fun save(trackId: String, text: String)

    /**
     * 全部标签：全局标签表（创建顺序）+ 每个标签下的曲目（打上标签的先后）。
     *
     * 没有标签时发 [ScratchpadTagState] 的空状态。
     */
    val tags: Flow<ScratchpadTagState>

    /** 某一首的标签（按全局标签表顺序）；没有时发空表。 */
    fun tagsOf(trackId: String): Flow<List<ScratchpadTag>>

    /**
     * 给一首加上标签（[tag] 可以是带 `#` 的写法，内部会规范化）。
     *
     * 已经在这首上 / 名称为空 / 这首歌的标签已到上限时什么都不做。
     */
    suspend fun addTag(trackId: String, tag: String)

    /**
     * 从一首移除标签（[tag] 传写法或 key 都行）。
     *
     * 只影响这一首；标签下没有曲目了就一起从全局标签表里删掉。
     */
    suspend fun removeTag(trackId: String, tag: String)

    /**
     * 整表编辑全局标签（改名 / 合并 / 删除 / 调序）。
     *
     * [transform] 拿到当前状态、返回新状态；结果为空时存储键一起删掉。
     */
    suspend fun updateTags(transform: (ScratchpadTagState) -> ScratchpadTagState)

    // ---- 速记簿条目（拉进速记簿的歌，按来源分组；与便签文本 / 标签互不影响）----

    /** 整本条目（收集先后）。 */
    val entries: Flow<List<ScratchpadEntry>>

    /** 收进速记簿（按曲目 id 去重，最多 1000 首；返回本次收下 / 重复 / 拒绝计数）。 */
    suspend fun collect(tracks: List<Track>, origin: String? = null): ScratchpadAddResult

    suspend fun collect(track: Track, origin: String? = null): ScratchpadAddResult = collect(listOf(track), origin)

    /** 从速记簿移出若干条（按曲目 id）。 */
    suspend fun removeEntries(keys: Set<String>)

    /** 组内挪动（松手时提交）：[movingKeys] 挪到组内 [targetIndex]。 */
    suspend fun moveWithinGroup(groupKey: String, movingKeys: List<String>, targetIndex: Int)

    /** 清空整本条目。 */
    suspend fun clearEntries()
}
