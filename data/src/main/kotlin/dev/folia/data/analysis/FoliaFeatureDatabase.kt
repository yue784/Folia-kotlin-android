package dev.folia.data.analysis

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 6,
    exportSchema = true,
    // 1→2 新增三段轻量列；2→3/3→4 为历史模型节拍列；4→5 新增段落粗分列；
    // 5→6 删除模型节拍与离线分离列（见 MIGRATION_5_6）。
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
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
                .addMigrations(MIGRATION_5_6)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        /**
         * 5→6：删掉模型节拍（beatSource/beatMeter/beatConfidence/beatStatus）与离线分离
         * （heavyStatus、heavyError、drumHits、vocalEnergyCurve、bassActive 等 heavy 列）。
         *
         * SQLite 的 DROP COLUMN 依赖较新的系统版本，这里统一重建表：保留元信息、时间、
         * 轻量分析结果与段落；只有旧模型拍点（beatSource = 'MODEL'）的行需要把 dsp 段
         * 退回 PENDING，让轻量分析重算拍网格。
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_feature_profile_new` (
                        `trackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `schemaVersion` INTEGER NOT NULL,
                        `timelineBase` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        `dspStatus` TEXT NOT NULL,
                        `bpm` REAL NOT NULL,
                        `beatGridMsJson` TEXT NOT NULL,
                        `downbeatsMsJson` TEXT NOT NULL,
                        `replayGainDb` REAL NOT NULL,
                        `integratedLufs` REAL NOT NULL,
                        `headSilenceMs` INTEGER NOT NULL DEFAULT 0,
                        `tailSilenceMs` INTEGER NOT NULL DEFAULT 0,
                        `silenceAnalyzed` INTEGER NOT NULL DEFAULT 0,
                        `vadStatus` TEXT NOT NULL,
                        `vocalRangesJson` TEXT NOT NULL,
                        `sectionsJson` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `track_feature_profile_new` (
                        trackId, title, artist, album, durationMs, schemaVersion, timelineBase,
                        updatedAtMs, dspStatus, bpm, beatGridMsJson, downbeatsMsJson,
                        replayGainDb, integratedLufs, headSilenceMs, tailSilenceMs, silenceAnalyzed,
                        vadStatus, vocalRangesJson, sectionsJson
                    )
                    SELECT
                        trackId, title, artist, album, durationMs, 3, timelineBase,
                        updatedAtMs,
                        CASE WHEN beatSource = 'MODEL' THEN 'PENDING' ELSE dspStatus END,
                        CASE WHEN beatSource = 'MODEL' THEN 0 ELSE bpm END,
                        CASE WHEN beatSource = 'MODEL' THEN '[]' ELSE beatGridMsJson END,
                        CASE WHEN beatSource = 'MODEL' THEN '[]' ELSE downbeatsMsJson END,
                        replayGainDb, integratedLufs, headSilenceMs, tailSilenceMs, silenceAnalyzed,
                        vadStatus, vocalRangesJson, sectionsJson
                    FROM `track_feature_profile`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `track_feature_profile`")
                db.execSQL("ALTER TABLE `track_feature_profile_new` RENAME TO `track_feature_profile`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_track_feature_profile_title_artist` " +
                        "ON `track_feature_profile` (`title`, `artist`)",
                )
            }
        }
    }
}
