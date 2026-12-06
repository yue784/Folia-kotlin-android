package dev.folia.domain.repository

import dev.folia.domain.model.SchemeLibrary
import kotlinx.coroutines.flow.Flow

/**
 * 调音方案库的持久化契约。
 *
 * 只暴露"读整库 / 写整库"两个动作：方案数量少、改动低频，
 * 整库写入比逐条增删简单得多，也不会出现"删了一半进程被杀"的半状态。
 * 阶段 0 用 DataStore；之后换 proto 文件或数据库不影响调用方。
 */
interface PresetRepository {
    val schemes: Flow<SchemeLibrary>

    suspend fun saveSchemes(library: SchemeLibrary)
}
