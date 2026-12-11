package dev.folia.data.analysis

import android.content.Context
import dev.folia.domain.analysis.FeatureCacheAdmin
import dev.folia.domain.analysis.FeatureCacheStats
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 分析缓存的管理实现：统计占用的字节数、整表清空、并取消排队中的任务。
 *
 * 顺序很重要——**先取消任务，再删表**。反过来做，正在跑的 Worker 手上已有 trackId，
 * 它跑完会 `ensure` 出一行新骨架再写回去，用户会看到「刚清完又冒出一首」。
 *
 * 用 IO 线程：统计要读三个文件的长度，清空要走 SQLite；都不该占用设置页的主线程。
 */
class RoomFeatureCacheAdmin(
    private val context: Context,
    private val db: FoliaFeatureDatabase,
    private val dao: TransitionProfileDao,
    private val scheduler: FeatureAnalysisScheduler,
) : FeatureCacheAdmin {

    override suspend fun stats(): FeatureCacheStats = withContext(Dispatchers.IO) {
        FeatureCacheStats(
            tracks = dao.count(),
            analyzed = dao.analyzedCount(),
            separated = dao.separatedCount(),
            beatReady = dao.beatReadyCount(),
            beatPending = dao.beatPendingCount(),
            beatFailed = dao.beatFailedCount(),
            bytes = databaseBytes(),
        )
    }

    override suspend fun clearAll(): FeatureCacheStats = withContext(Dispatchers.IO) {
        val before = stats()
        scheduler.cancelAll()
        // clearAllTables 内部会 VACUUM：文件大小真的会缩，用户清完能看到占用归零。
        // 它要求当前没有活跃事务（WorkManager 可能刚好在写），失败时退化为普通 DELETE：
        // 记录一样没了，只是库文件要等系统回收时才缩。
        runCatching { db.clearAllTables() }
            .onFailure { runCatching { dao.deleteAll() } }
        before
    }

    /**
     * 数据库三个文件的合计大小。
     *
     * `-wal` / `-shm` 必须算进去：WAL 模式下刚写进去的数据主要落在这两个文件里，
     * 只看主库会少报一大截，用户清完前后看到的数字就对不上。
     */
    private fun databaseBytes(): Long {
        val base = context.getDatabasePath(FoliaFeatureDatabase.NAME)
        return listOf(
            base,
            File("${base.path}-wal"),
            File("${base.path}-shm"),
        ).sumOf { if (it.exists()) it.length() else 0L }
    }
}
