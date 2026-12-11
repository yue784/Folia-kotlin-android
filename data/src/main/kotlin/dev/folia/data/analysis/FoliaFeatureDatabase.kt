package dev.folia.data.analysis

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 分析特征的数据库。
 *
 * 单独一个库文件（而不是塞进别的库）：分析数据是可丢弃、可重建的派生数据，
 * 清缓存/迁移时应该能整库删掉而不牵动用户真正的数据（收藏、歌单、设置都在 DataStore）。
 *
 * [exportSchema] 打开，schema JSON 落在 `data/schemas`：加字段时 review 里能直接看到
 * 表结构 diff，迁移也不会到线上才发现缺列。
 */
@Database(
    entities = [TransitionProfileEntity::class],
    version = 5,
    exportSchema = true,
    // 1→2 新增三段轻量列；2→3 新增模型节拍来源列（beatSource/beatMeter/beatConfidence）；
    // 3→4 新增节拍任务自己的状态列（beatStatus）；4→5 新增段落粗分列（sectionsJson）。
    // 都交给 AutoMigration 生成 ALTER TABLE——新增列全部带 defaultValue，
    // 生成器知道给已有行填什么，旧数据安全退化成「未分析」。
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = BeatStatusMigration::class),
        // 4→5 只有一列纯新增，默认空串 = 「还没算过」：旧行不用回填，下次播放顺带补算。
        AutoMigration(from = 4, to = 5),
    ],
)
abstract class FoliaFeatureDatabase : RoomDatabase() {

    abstract fun profiles(): TransitionProfileDao

    companion object {
        /** 库文件名。存储页统计占用时按它拼文件路径，所以必须是公开常量。 */
        const val NAME = "folia-features.db"

        /**
         * 进程内唯一实例。
         *
         * 必要性：WorkManager 的 Worker 不走 Hilt（见 [LightweightAnalysisWorker] 的说明），
         * 它自己 new 一个库实例的话，就会和 Hilt 注入的那份同时打开同一个 SQLite 文件。
         * Room 允许多实例，但两个实例各自持有一把连接池与 WAL 写锁，
         * 「分析写 DSP 段」和「UI 读档案」并发时会出现 busy 重试与读到旧快照。
         * 统一从 [get] 取，两边就是同一个对象。
         */
        @Volatile
        private var instance: FoliaFeatureDatabase? = null

        fun get(context: Context): FoliaFeatureDatabase =
            instance ?: synchronized(this) {
                instance ?: create(context).also { instance = it }
            }

        fun create(context: Context): FoliaFeatureDatabase =
            Room.databaseBuilder(context.applicationContext, FoliaFeatureDatabase::class.java, NAME)
                // 派生数据没有迁移价值：版本变化时重建即可，重算的代价远小于写迁移的风险。
                // 真要保留分析结果，必须先导出——但正如上面说的，它随时可以重算。
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
