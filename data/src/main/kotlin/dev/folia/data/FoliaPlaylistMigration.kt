package dev.folia.data

import android.content.Context
import androidx.room.withTransaction
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * 旧歌单 → Folia 歌单的一次性迁移。
 *
 * 触发时机：进程启动时（AppModule 装配完仓储之后）。用通用设置里的一个标记键保证只跑一次；
 * 迁移本身是一个事务——中途失败不会留下「一半旧歌单、一半新歌单」的中间状态，下次启动重跑。
 *
 * 旧歌单只有本地曲目 id，所以迁移后每条都是 [PlaylistEntryRef.Local]。名字、顺序原样保留；
 * id 重新分配（旧 id 没有外部引用，而新表要求 `folia_playlist_` 前缀便于排查）。
 */
class FoliaPlaylistMigration(
    private val context: Context,
    private val db: FoliaPlaylistDatabase,
    private val settings: SettingsRepository,
) {

    suspend fun run() {
        val values = settings.values.first()
        if (values[PlaylistMigrationKeys.DONE] == "true") return

        val legacy = readLegacyPlaylists(context)
        db.withTransaction {
            val dao = db.playlists()
            // 已经有歌单（用户先在新版里建过）时不覆盖：只补迁移过来的，避免把新数据冲掉。
            val now = System.currentTimeMillis()
            // 迁移过来的歌单按旧列表里的先后排在已有歌单之后；位置显式写入，避免都落在 0
            // 而打乱用户原来的顺序（新版本列表先后由 position 决定，不再看 updatedAt）。
            var nextPosition = dao.maxPlaylistPosition() + 1
            legacy.forEach { old ->
                if (old.trackIds.isEmpty() && old.name.isBlank()) return@forEach
                val target = FoliaPlaylist(
                    id = "folia_playlist_${now}_${UUID.randomUUID().toString().take(8)}",
                    name = old.name.ifBlank { "未命名歌单" },
                    createdAt = now,
                    updatedAt = now,
                    entries = old.trackIds.distinct().map { trackId ->
                        FoliaPlaylistEntry(
                            ref = PlaylistEntryRef.Local(trackId),
                            addedAt = now,
                        )
                    },
                )
                dao.insertPlaylistIfAbsent(
                    FoliaPlaylistEntity(
                        id = target.id,
                        name = target.name,
                        createdAt = target.createdAt,
                        updatedAt = target.updatedAt,
                        isFavorite = false,
                        position = nextPosition,
                    ),
                )
                nextPosition += 1
                val rows = target.entries.mapIndexed { index, entry ->
                    FoliaPlaylistEntryEntity(
                        playlistId = target.id,
                        position = index,
                        entryKey = entry.ref.key,
                        kind = "local",
                        trackId = (entry.ref as PlaylistEntryRef.Local).trackId,
                        addedAt = entry.addedAt,
                    )
                }
                if (rows.isNotEmpty()) dao.insertEntries(rows)
            }
            // 收藏歌单始终存在：迁移完顺手建出来，歌单页不必再判空。
            if (dao.playlist(FoliaPlaylist.FAVORITE_ID) == null) {
                dao.insertPlaylistIfAbsent(
                    FoliaPlaylistEntity(
                        id = FoliaPlaylist.FAVORITE_ID,
                        name = "我喜欢的音乐",
                        createdAt = now,
                        updatedAt = now,
                        isFavorite = true,
                    ),
                )
            }
        }
        settings.set(PlaylistMigrationKeys.DONE, "true")
    }
}
