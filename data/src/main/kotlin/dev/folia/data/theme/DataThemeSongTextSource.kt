package dev.folia.data.theme

import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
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
 * 主题生成读取歌曲文本：优先本地 sidecar 歌词，其次在线歌词（在线曲按身份取词，本地曲按
 * 歌名+歌手+时长匹配）。纯音乐返回标题作为提示文本，与上游 `generateAITheme` 的取舍一致。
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

        val local = withContext(Dispatchers.IO) { localLyrics.resolve(track, order) }
            ?.takeIf { it.lines.isNotEmpty() }
        if (local != null) {
            val text = local.lines.joinToString("\n") { it.text }.trim()
            if (PureMusicRule.isPureMusicText(text)) {
                return ThemeSongText(text = title, title = title, isPureMusic = true)
            }
            return ThemeSongText(text = text.ifBlank { title }, title = title, isPureMusic = false)
        }

        val onlineResult = try {
            val song = track.toOnlineSong()
            if (song != null) {
                online.getLyrics(song)
            } else {
                online.matchLyrics(
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    preferredProviderId = values[KEY_LYRIC_MATCH_PRIORITY]?.takeIf { it.isNotBlank() },
                    autoUseBest = values[KEY_AUTO_USE_BEST_LYRIC] != "false",
                    keepProviderWordTiming = values[KEY_KEEP_PROVIDER_WORD_TIMING] != "false",
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

        if (onlineResult?.isPureMusic == true) {
            return ThemeSongText(text = title, title = title, isPureMusic = true)
        }
        val text = onlineResult?.parsed?.lines?.joinToString("\n") { it.text }?.trim().orEmpty()
            .ifBlank { onlineResult?.lyrics?.joinToString("\n") { it.text }?.trim().orEmpty() }
        return if (text.isNotBlank()) {
            if (PureMusicRule.isPureMusicText(text)) {
                ThemeSongText(text = title, title = title, isPureMusic = true)
            } else {
                ThemeSongText(text = text, title = title, isPureMusic = false)
            }
        } else {
            // 没有歌词：用标题当作来源（纯音乐 / 器乐），仍可生成主题。
            ThemeSongText(text = title, title = title, isPureMusic = true)
        }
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
    }
}
