package dev.folia.data.theme

import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.PureMusicRule
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ThemeSongText
import dev.folia.domain.repository.ThemeSongTextSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 主题乐园预览读取歌曲文本：与播放页歌词加载保持同一套来源顺序与回退，避免「按 A 歌词
 * 生成主题、播放页显示 B 歌词」造成预览与播放不一致。
 *
 *  - 在线曲：本地 sidecar 优先，其次平台歌词；平台按 id 取词为空时再按歌名+歌手+时长严格匹配一次。
 *  - 本地曲：按 `local_lyrics_priority` 决定本地 sidecar / 在线匹配的先后。
 *  - 纯音乐（平台标记或提示语）与完全取不到歌词时：用标题作为来源，与上游纯音乐处理一致。
 */
class DataThemeSongTextSource(
    private val localLyrics: LocalLyricFileResolver,
    private val online: OnlineMusicFacade,
    private val settings: SettingsRepository,
) : ThemeSongTextSource {

    override suspend fun load(track: Track): ThemeSongText? {
        val values = settings.values.first()
        val order = resolveFormatOrder(values)
        val title = track.title.trim()
        val localPriority = values[KEY_LOCAL_LYRICS_PRIORITY] ?: "local"
        val preferred = values[KEY_LYRIC_MATCH_PRIORITY]?.takeIf { it.isNotBlank() }
        val autoBest = values[KEY_AUTO_USE_BEST_LYRIC] != "false"
        val keepWordTiming = values[KEY_KEEP_PROVIDER_WORD_TIMING] != "false"

        val local = withContext(Dispatchers.IO) { localLyrics.resolve(track, order) }
            ?.takeIf { it.lines.isNotEmpty() }

        fun fromLocal(parsed: ParsedLyrics): ThemeSongText? {
            val text = parsed.lines.joinToString("\n") { it.text }.trim()
            if (text.isBlank()) return null
            return if (PureMusicRule.isPureMusicText(text)) {
                ThemeSongText(text = title, title = title, isPureMusic = true)
            } else {
                ThemeSongText(text = text, title = title, isPureMusic = false)
            }
        }

        fun fromOnline(result: OnlineLyricsResult?): ThemeSongText? {
            if (result == null) return null
            if (result.isPureMusic) return ThemeSongText(text = title, title = title, isPureMusic = true)
            val text = result.parsed?.lines?.joinToString("\n") { it.text }?.trim().orEmpty()
                .ifBlank { result.lyrics?.joinToString("\n") { it.text }?.trim().orEmpty() }
            if (text.isBlank()) return null
            return if (PureMusicRule.isPureMusicText(text)) {
                ThemeSongText(text = title, title = title, isPureMusic = true)
            } else {
                ThemeSongText(text = text, title = title, isPureMusic = false)
            }
        }

        suspend fun matchOnline(): OnlineLyricsResult? = try {
            online.matchLyrics(
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                preferredProviderId = preferred,
                autoUseBest = autoBest,
                keepProviderWordTiming = keepWordTiming,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

        suspend fun onlineText(): ThemeSongText? {
            val song = track.toOnlineSong()
            if (song != null) {
                val primary = try {
                    online.getLyrics(song)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                fromOnline(primary)?.let { return it }
                // 平台按 id 取词失败 / 为空时，再按歌名+歌手+时长严格匹配一次（与播放页一致）。
                return fromOnline(
                    try {
                        online.matchLyrics(
                            title = song.name,
                            artist = song.artists.firstOrNull()?.name.orEmpty(),
                            album = song.album?.name.orEmpty(),
                            durationMs = song.durationMs,
                            preferredProviderId = preferred ?: song.sourceRef.providerId,
                            autoUseBest = autoBest,
                            keepProviderWordTiming = keepWordTiming,
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    },
                )
            }
            return fromOnline(matchOnline())
        }

        val localText = local?.let(::fromLocal)
        val onlineRef = OnlineTrackUri.parse(track.uri)
        if (onlineRef != null) {
            // 在线曲：本地 sidecar（若有）优先，否则走平台歌词；与播放页 loadLyrics 一致。
            localText?.let { return it }
            onlineText()?.let { return it }
        } else if (localPriority == "online") {
            onlineText()?.let { return it }
            localText?.let { return it }
        } else {
            localText?.let { return it }
            onlineText()?.let { return it }
        }

        // 没有歌词：用标题当作来源（纯音乐 / 器乐），仍可生成主题。
        return ThemeSongText(text = title, title = title, isPureMusic = true)
    }

    private fun resolveFormatOrder(values: Map<String, String>): List<LocalLyricFileFormat> {
        val preferred = values[FORMAT_ORDER_KEY]
            ?.let { ext -> LocalLyricFileFormat.entries.firstOrNull { it.extension == ext } }
            ?: return LocalLyricFormatOrder.DEFAULT
        return LocalLyricFormatOrder.normalize(listOf(preferred) + LocalLyricFormatOrder.DEFAULT)
    }

    private fun Track.toOnlineSong(): OnlineSong? {
        val ref = OnlineTrackUri.parse(uri) ?: return null
        return OnlineSong(
            id = ref.mediaId,
            name = title,
            artists = listOf(OnlineArtist(name = artist.ifBlank { "未知歌手" })),
            album = album.takeIf { it.isNotBlank() }?.let { OnlineAlbum(name = it, coverUrl = coverUrl) },
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = ref.providerId,
                mediaId = ref.mediaId,
                providerData = ref.extra,
            ),
        )
    }

    private companion object {
        const val FORMAT_ORDER_KEY = "local_lyric_format_order"
        const val KEY_AUTO_USE_BEST_LYRIC = "auto_use_best_lyric"
        const val KEY_KEEP_PROVIDER_WORD_TIMING = "keep_provider_word_timing"
        const val KEY_LYRIC_MATCH_PRIORITY = "lyric_match_priority"
        const val KEY_LOCAL_LYRICS_PRIORITY = "local_lyrics_priority"
    }
}
