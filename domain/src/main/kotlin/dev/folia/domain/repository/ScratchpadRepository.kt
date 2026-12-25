package dev.folia.domain.repository

import dev.folia.domain.model.ScratchpadTag
import dev.folia.domain.model.ScratchpadTagState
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
}
