package dev.folia.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Folia 歌单的 Room 存储。
 *
 * 为什么从 DataStore 换到 Room：一张歌单可能上千条，条目要按顺序更新、按 key 去重、
 * 单独删一条；用「整份字符串重写」的 DataStore 做这些事，每次加一首歌都要序列化整张歌单，
 * 到几百首时已经能感觉到卡顿，而且并发写会互相覆盖。
 *
 * 两张表：歌单头（[FoliaPlaylistEntity]）+ 条目（[FoliaPlaylistEntryEntity]）。歌单头带
 * `position`（列表里的自定义先后，收藏歌单固定置顶）；条目也带 `position`，顺序即播放顺序；
 * `entryKey` 在单张歌单内唯一，去重交给数据库兜底。
 */
@Entity(tableName = "folia_playlists")
data class FoliaPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavorite: Boolean,
    val originProviderId: String? = null,
    val originCollectionId: String? = null,
    val originName: String? = null,
    val originSavedAt: Long? = null,
    val originType: String? = null,
    /**
     * 列表里的自定义位置（从 0 起；越小越靠前）。v2 新增。
     *
     * `DEFAULT 0` 让 1→2 的 `ALTER TABLE ADD COLUMN` 与实体声明一致；迁移随后按旧列表的
     * 「收藏置顶、更新时间倒序」把位置回填成 0..N-1，旧行一条不丢。
     */
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
)

@Entity(
    tableName = "folia_playlist_entries",
    foreignKeys = [
        ForeignKey(
            entity = FoliaPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["playlistId", "position"]),
        Index(value = ["playlistId", "entryKey"], unique = true),
    ],
)
data class FoliaPlaylistEntryEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val playlistId: String,
    val position: Int,
    val entryKey: String,
    /** `local` / `online`。 */
    val kind: String,
    val trackId: String? = null,
    val providerId: String? = null,
    val mediaId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0,
    /** `k=v&k=v`，与 FoliaPlaylistCodec 的 providerData 编码一致。 */
    val providerData: String? = null,
    val addedAt: Long,
    val fromOrigin: Boolean = false,
)

/** 列表页的投影：条目数用子查询算，避免把所有条目读进内存。 */
data class FoliaPlaylistSummaryRow(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavorite: Boolean,
    val entryCount: Int,
    val coverUrl: String?,
    val coverLocalTrackId: String?,
    val originProviderId: String?,
    val originCollectionId: String?,
    val originName: String?,
    val originSavedAt: Long?,
    val originType: String?,
    val position: Int,
)

@Dao
interface FoliaPlaylistDao {

    @Query(
        """
        SELECT p.id AS id, p.name AS name, p.createdAt AS createdAt, p.updatedAt AS updatedAt,
               p.isFavorite AS isFavorite, p.position AS position,
               (SELECT COUNT(*) FROM folia_playlist_entries e WHERE e.playlistId = p.id) AS entryCount,
               (SELECT e.coverUrl FROM folia_playlist_entries e
                 WHERE e.playlistId = p.id AND e.coverUrl IS NOT NULL AND e.coverUrl != ''
                 ORDER BY e.position LIMIT 1) AS coverUrl,
               (SELECT e.trackId FROM folia_playlist_entries e
                 WHERE e.playlistId = p.id AND e.kind = 'local' AND e.trackId IS NOT NULL
                 ORDER BY e.position LIMIT 1) AS coverLocalTrackId,
               p.originProviderId AS originProviderId, p.originCollectionId AS originCollectionId,
               p.originName AS originName, p.originSavedAt AS originSavedAt, p.originType AS originType
          FROM folia_playlists p
         ORDER BY p.isFavorite DESC, p.position ASC, p.updatedAt DESC, p.id ASC
        """,
    )
    fun observeSummaries(): kotlinx.coroutines.flow.Flow<List<FoliaPlaylistSummaryRow>>

    @Query("SELECT * FROM folia_playlists WHERE id = :id")
    suspend fun playlist(id: String): FoliaPlaylistEntity?

    /** 重排歌单先后时要看全部歌单行（不只摘要），在事务里校验当前集合。 */
    @Query("SELECT * FROM folia_playlists")
    suspend fun allPlaylists(): List<FoliaPlaylistEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM folia_playlists")
    suspend fun maxPlaylistPosition(): Int

    @Query("UPDATE folia_playlists SET position = :position WHERE id = :id")
    suspend fun setPlaylistPosition(id: String, position: Int)

    @Query("SELECT * FROM folia_playlist_entries WHERE playlistId = :id ORDER BY position ASC")
    suspend fun entries(id: String): List<FoliaPlaylistEntryEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM folia_playlist_entries WHERE playlistId = :id")
    suspend fun maxPosition(id: String): Int

    /**
     * 新建歌单头。
     *
     * 这里**不能**用 `OnConflictStrategy.REPLACE`：SQLite 的 REPLACE 是「删旧行 + 插新行」，
     * 而 [FoliaPlaylistEntryEntity] 对歌单行有 `ON DELETE CASCADE`，Room 又默认开着外键，
     * 于是「加歌后顺手更新一下 updatedAt」会把刚插入的条目整批级联删掉——事务提交成功、
     * 返回的 added 还是正数，界面提示「已加入 N 首」，库里却是空歌单。
     * 更新元信息走 [updatePlaylist] / [touchPlaylist] 的 UPDATE，不会删行。
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(entity: FoliaPlaylistEntity)

    /**
     * 「确保存在」用：已存在就跳过。
     *
     * IGNORE 与 REPLACE 的差别在这里是本质的——IGNORE 什么都不做，REPLACE 会把旧行删掉，
     * 连带按外键级联删掉歌单里的全部条目。收藏歌单与迁移都可能与其它写入并发，
     * 所以这里只能 IGNORE。
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistIfAbsent(entity: FoliaPlaylistEntity)

    /** 覆盖歌单元信息（按主键 UPDATE 全列，不删行，因此不会触发条目级联）。 */
    @Update
    suspend fun updatePlaylist(entity: FoliaPlaylistEntity)

    /** 只推进 `updatedAt`：加歌 / 删歌后刷新更新时间；列表先后由 `position` 决定，不再按它排。 */
    @Query("UPDATE folia_playlists SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touchPlaylist(id: String, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntry(entity: FoliaPlaylistEntryEntity): Long

    /** 重排时整批重写：条目表没有子表引用它，REPLACE 的「删再插」不会波及别的行。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entities: List<FoliaPlaylistEntryEntity>)

    @Query("DELETE FROM folia_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: String)

    @Query("DELETE FROM folia_playlist_entries WHERE playlistId = :id AND entryKey = :entryKey")
    suspend fun deleteEntry(id: String, entryKey: String)

    @Query("DELETE FROM folia_playlist_entries WHERE playlistId = :id")
    suspend fun deleteEntries(id: String)
}

@Database(
    entities = [FoliaPlaylistEntity::class, FoliaPlaylistEntryEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class FoliaPlaylistDatabase : RoomDatabase() {

    abstract fun playlists(): FoliaPlaylistDao

    companion object {
        /**
         * 进程内唯一实例。
         *
         * 与特征库同一个理由：迁移器与仓储必须看到同一份数据，两个 Room 对象会各自
         * 持有连接池，写入对彼此不可见。
         */
        @Volatile
        private var instance: FoliaPlaylistDatabase? = null

        fun get(context: Context): FoliaPlaylistDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                FoliaPlaylistDatabase::class.java,
                "folia_playlists.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
                .also { instance = it }
        }
    }
}

/**
 * 1 → 2：给歌单头加 `position`（列表自定义顺序）。
 *
 * 只做 `ALTER TABLE ADD COLUMN` + 回填：旧行原样保留、不建新表不删行，所以迁移中断也不会
 * 丢歌单；回填按旧列表的排序键（收藏置顶 → 更新时间倒序 → id）读出 id 顺序，再逐个写
 * 0..N-1，迁移后观感与旧版一致。不用窗口函数：旧系统自带的 SQLite 没有 `ROW_NUMBER()`。
 */
internal val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `folia_playlists` ADD COLUMN `position` INTEGER NOT NULL DEFAULT 0")
        val orderedIds = ArrayList<String>()
        db.query(
            "SELECT `id` FROM `folia_playlists` ORDER BY `isFavorite` DESC, `updatedAt` DESC, `id` ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) orderedIds.add(cursor.getString(0))
        }
        orderedIds.forEachIndexed { index, id ->
            db.execSQL(
                "UPDATE `folia_playlists` SET `position` = ? WHERE `id` = ?",
                arrayOf<Any>(index, id),
            )
        }
    }
}

/** 供迁移器标记用：旧 DataStore 歌单是否已经搬过来。 */
internal object PlaylistMigrationKeys {
    const val DONE = "playlist_migrated_to_room_v1"
}

/** providerData 的存储编码：与歌单文件同一套规则，避免两份格式各写一遍。 */
internal object ProviderDataCodec {
    fun encode(data: Map<String, String>): String? {
        if (data.isEmpty()) return null
        return data.entries
            .filter { it.key.isNotBlank() }
            .joinToString("&") {
                "${java.net.URLEncoder.encode(it.key, "UTF-8")}=" +
                    java.net.URLEncoder.encode(it.value, "UTF-8")
            }
            .takeIf { it.isNotBlank() }
    }

    fun decode(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            runCatching { java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8") }
                .getOrDefault(pair.substring(0, eq)) to
                runCatching { java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }
                    .getOrDefault(pair.substring(eq + 1))
        }.toMap()
    }
}
