package dev.folia.data

import androidx.room.withTransaction
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.FoliaPlaylistOrigin
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.PlaylistAddResult
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.repository.FoliaPlaylistRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Room 版歌单仓储。
 *
 * 写入语义：
 *  - 加歌在同一事务里「取最大 position → 逐条插入」，条目顺序即播放顺序；
 *  - 移动条目把整张歌单的 position 重写一遍（删除 + 重插），代价与条目数线性相关，
 *    但只在用户手动排序时发生，换来的是顺序永远不会有空洞或重复；
 *  - 别名（同 key 已在歌单里）由唯一索引兜底，不靠预读判断——并发加歌时预读会漏；
 *  - 歌单列表的先后由歌单头的 `position` 决定：收藏歌单固定置顶（不参与重排），
 *    新建 / 导入排在非收藏列表末尾；[reorder] 在事务里核对当前集合后才改位置。
 */
class RoomFoliaPlaylistRepository(
    private val db: FoliaPlaylistDatabase,
) : FoliaPlaylistRepository {

    private val dao = db.playlists()

    override val summaries: Flow<List<FoliaPlaylistSummary>> = dao.observeSummaries().map { rows ->
        rows.map { row ->
            FoliaPlaylistSummary(
                id = row.id,
                name = row.name,
                createdAt = row.createdAt,
                updatedAt = row.updatedAt,
                isFavorite = row.isFavorite,
                entryCount = row.entryCount,
                coverUrl = row.coverUrl,
                coverLocalTrackId = row.coverLocalTrackId,
                origin = row.originProviderId?.let { providerId ->
                    FoliaPlaylistOrigin(
                        providerId = providerId,
                        collectionId = row.originCollectionId.orEmpty(),
                        name = row.originName.orEmpty(),
                        savedAt = row.originSavedAt ?: 0L,
                        collectionType = row.originType ?: "playlist",
                    )
                },
                position = row.position,
            )
        }
    }

    override suspend fun playlist(id: String): FoliaPlaylist? {
        val entity = dao.playlist(id) ?: return null
        return entity.toModel(dao.entries(id).map { it.toModel() })
    }

    override suspend fun ensureFavorite(): FoliaPlaylist = db.withTransaction {
        // 先「不存在才插」再读：写与读都在这一个事务里，并发的另一次 ensureFavorite
        // 只会被 IGNORE 掉，不会把已有条目清空。
        dao.insertPlaylistIfAbsent(FoliaPlaylist.favorite().toEntity())
        val entity = dao.playlist(FoliaPlaylist.FAVORITE_ID)
            ?: return@withTransaction FoliaPlaylist.favorite()
        entity.toModel(dao.entries(FoliaPlaylist.FAVORITE_ID).map { it.toModel() })
    }

    override suspend fun create(name: String): FoliaPlaylist = db.withTransaction {
        val now = System.currentTimeMillis()
        val playlist = FoliaPlaylist(
            id = "folia_playlist_${now}_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifEmpty { "新建歌单" },
            createdAt = now,
            updatedAt = now,
        )
        // 新歌单排到最后（与 major 的 createPlaylistRows 取 max(rank)+1 一致）。
        dao.insertPlaylist(playlist.toEntity(position = dao.maxPlaylistPosition() + 1))
        playlist
    }

    override suspend fun rename(id: String, name: String) {
        db.withTransaction {
            val entity = dao.playlist(id) ?: return@withTransaction
            if (entity.isFavorite) return@withTransaction
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed == entity.name) return@withTransaction
            // 走 UPDATE 而不是 REPLACE：REPLACE 会经外键级联清空这张歌单的条目。
            dao.updatePlaylist(entity.copy(name = trimmed, updatedAt = System.currentTimeMillis()))
        }
    }

    override suspend fun delete(id: String): Boolean = db.withTransaction {
        val entity = dao.playlist(id) ?: return@withTransaction false
        if (entity.isFavorite) return@withTransaction false
        // 外键 CASCADE 会一起删掉条目；显式删一次是为了不依赖 PRAGMA foreign_keys 的运行时开关。
        dao.deleteEntries(id)
        dao.deletePlaylist(id)
        true
    }

    override suspend fun addEntries(id: String, refs: List<PlaylistEntryRef>): PlaylistAddResult {
        if (refs.isEmpty()) return PlaylistAddResult(0, 0)
        return db.withTransaction {
            dao.playlist(id) ?: return@withTransaction PlaylistAddResult(0, 0)
            var position = dao.maxPosition(id) + 1
            val now = System.currentTimeMillis()
            var added = 0
            var duplicates = 0
            refs.forEach { ref ->
                val row = ref.toEntity(playlistId = id, position = position, addedAt = now)
                val rowId = dao.insertEntry(row)
                if (rowId == -1L) {
                    duplicates++
                } else {
                    added++
                    position++
                }
            }
            if (added > 0) dao.touchPlaylist(id, now)
            PlaylistAddResult(added = added, duplicates = duplicates)
        }
    }

    override suspend fun removeEntry(id: String, entryKey: String) {
        db.withTransaction {
            dao.playlist(id) ?: return@withTransaction
            dao.deleteEntry(id, entryKey)
            dao.touchPlaylist(id, System.currentTimeMillis())
        }
    }

    override suspend fun moveEntry(id: String, from: Int, to: Int) {
        db.withTransaction {
            dao.playlist(id) ?: return@withTransaction
            val rows = dao.entries(id)
            if (from !in rows.indices || to !in rows.indices || from == to) return@withTransaction
            val list = rows.toMutableList()
            val item = list.removeAt(from)
            list.add(to, item)
            dao.deleteEntries(id)
            dao.insertEntries(
                list.mapIndexed { index, row -> row.copy(position = index) },
            )
            dao.touchPlaylist(id, System.currentTimeMillis())
        }
    }

    /**
     * 重排非收藏歌单。收藏歌单固定置顶：它们之间保持库里原来的先后（通常只有一张），
     * 位置从 0 起；非收藏按 [orderedIds] 依次排在后面。
     *
     * 事务里先核对 [orderedIds] 恰好是当前全部非收藏歌单的一个排列：编辑期间歌单有增删
     * （哪怕只是多了一张）就整批不写并返回 false，旧快照不会盖掉新列表。
     */
    override suspend fun reorder(orderedIds: List<String>): Boolean = db.withTransaction {
        val rows = dao.allPlaylists()
        val favorites = rows
            .filter { it.isFavorite }
            .sortedWith(compareBy<FoliaPlaylistEntity> { it.position }.thenByDescending { it.updatedAt }.thenBy { it.id })
        val nonFavorites = rows.filter { !it.isFavorite }
        val byId = nonFavorites.associateBy { it.id }
        if (orderedIds.size != nonFavorites.size || orderedIds.toSet().size != orderedIds.size || orderedIds.any { it !in byId }) {
            return@withTransaction false
        }
        val desired = favorites.map { it.id } + orderedIds
        val positionById = rows.associate { it.id to it.position }
        desired.forEachIndexed { index, id ->
            if (positionById[id] != index) dao.setPlaylistPosition(id, index)
        }
        true
    }

    override suspend fun import(playlist: FoliaPlaylist): FoliaPlaylist = db.withTransaction {
        val now = System.currentTimeMillis()
        val target = playlist.copy(
            id = "folia_playlist_${now}_${UUID.randomUUID().toString().take(8)}",
            isFavorite = false,
            createdAt = now,
            updatedAt = now,
        )
        dao.insertPlaylist(target.toEntity(position = dao.maxPlaylistPosition() + 1))
        val rows = target.entries.mapIndexed { index, entry ->
            entry.ref.toEntity(
                playlistId = target.id,
                position = index,
                addedAt = entry.addedAt.takeIf { it > 0 } ?: now,
                fromOrigin = entry.fromOrigin,
            )
        }
        if (rows.isNotEmpty()) dao.insertEntries(rows)
        target.copy(entries = target.entries)
    }

    // ---------------- 映射 ----------------

    private fun FoliaPlaylist.toEntity(position: Int = 0) = FoliaPlaylistEntity(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isFavorite = isFavorite,
        originProviderId = origin?.providerId,
        originCollectionId = origin?.collectionId,
        originName = origin?.name,
        originSavedAt = origin?.savedAt,
        originType = origin?.collectionType,
        position = position,
    )

    private fun FoliaPlaylistEntity.toModel(entries: List<FoliaPlaylistEntry>): FoliaPlaylist = FoliaPlaylist(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isFavorite = isFavorite,
        origin = originProviderId?.let { providerId ->
            FoliaPlaylistOrigin(
                providerId = providerId,
                collectionId = originCollectionId.orEmpty(),
                name = originName.orEmpty(),
                savedAt = originSavedAt ?: 0L,
                collectionType = originType ?: "playlist",
            )
        },
        entries = entries,
    )

    private fun FoliaPlaylistEntryEntity.toModel(): FoliaPlaylistEntry {
        val ref = if (kind == "local") {
            PlaylistEntryRef.Local(trackId.orEmpty())
        } else {
            PlaylistEntryRef.Online(
                providerId = providerId.orEmpty(),
                mediaId = mediaId.orEmpty(),
                title = title.orEmpty(),
                artist = artist.orEmpty(),
                album = album.orEmpty(),
                coverUrl = coverUrl,
                durationMs = durationMs,
                providerData = ProviderDataCodec.decode(providerData),
            )
        }
        return FoliaPlaylistEntry(ref = ref, addedAt = addedAt, fromOrigin = fromOrigin)
    }

    private fun PlaylistEntryRef.toEntity(
        playlistId: String,
        position: Int,
        addedAt: Long,
        fromOrigin: Boolean = false,
    ): FoliaPlaylistEntryEntity = when (this) {
        is PlaylistEntryRef.Local -> FoliaPlaylistEntryEntity(
            playlistId = playlistId,
            position = position,
            entryKey = key,
            kind = "local",
            trackId = trackId,
            addedAt = addedAt,
            fromOrigin = fromOrigin,
        )

        is PlaylistEntryRef.Online -> FoliaPlaylistEntryEntity(
            playlistId = playlistId,
            position = position,
            entryKey = key,
            kind = "online",
            providerId = providerId,
            mediaId = mediaId,
            title = title,
            artist = artist,
            album = album,
            coverUrl = coverUrl,
            durationMs = durationMs,
            providerData = ProviderDataCodec.encode(providerData),
            addedAt = addedAt,
            fromOrigin = fromOrigin,
        )
    }
}
