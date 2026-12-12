package dev.folia.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * 「已看过的思索教程」持久化契约。
 *
 * 只存一个集合：教程内容本身是代码里的常量（[dev.folia.domain.ponder.PonderLibrary]），
 * 不需要也不应该进数据库——改文案不该触发迁移。
 */
interface PonderRepository {
    val seen: Flow<Set<String>>

    /** 记录一个教程已经看过。重复记录是幂等的。 */
    suspend fun markSeen(targetId: String)

    /** 全部重置（设置里的「重新显示引导」）。 */
    suspend fun reset()
}
