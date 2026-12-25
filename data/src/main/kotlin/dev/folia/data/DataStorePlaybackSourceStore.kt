package dev.folia.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.locator.PlaybackSource
import dev.folia.domain.locator.PlaybackSourceCodec
import dev.folia.domain.repository.PlaybackSourceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.playbackSourceDataStore by preferencesDataStore("playback_source")

/**
 * 「播放来源」落盘（对应 sonnet `usePlayingSongLocatorStore` 的 localStorage `folia_playback_source`）。
 *
 * 一个键存一行行式文本（[PlaybackSourceCodec]），null 即删除该键。
 * 与播放现场（`restore` 文件）分开：现场每 5 秒写位置，来源只在队列被播放器接受时写。
 */
class DataStorePlaybackSourceStore(private val context: Context) : PlaybackSourceStore {

    private object Keys {
        val SOURCE = stringPreferencesKey("folia_playback_source")
    }

    override suspend fun load(): PlaybackSource? = withContext(Dispatchers.IO) {
        val raw = runCatching { context.playbackSourceDataStore.data.first()[Keys.SOURCE] }.getOrNull()
        raw?.let(PlaybackSourceCodec::decode)
    }

    override suspend fun save(source: PlaybackSource?) = withContext(Dispatchers.IO) {
        runCatching {
            context.playbackSourceDataStore.edit { prefs ->
                if (source == null) {
                    prefs.remove(Keys.SOURCE)
                } else {
                    prefs[Keys.SOURCE] = PlaybackSourceCodec.encode(source)
                }
            }
        }
        Unit
    }
}
