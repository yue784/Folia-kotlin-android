package dev.folia.domain.repository

import dev.folia.domain.lyrics.segmentation.LyricSegmentationRecord

/**
 * 每首歌保存的歌词分词记录（对应上游 `services/lyricSegmentation.ts` 的读写口）。
 *
 * AI 自动断句或用户手工调整产生的词边界按 `songKey` 持久化；读取方在歌词装载后把它
 * 贴到仍匹配的歌词行上（[dev.folia.domain.lyrics.segmentation.LyricSegmentation.apply]）。
 */
interface LyricSegmentationRepository {
    suspend fun load(songKey: String): LyricSegmentationRecord?

    suspend fun save(record: LyricSegmentationRecord)

    suspend fun delete(songKey: String)
}
