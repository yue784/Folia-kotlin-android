package dev.folia.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.repository.PlaybackRestoreCodec
import dev.folia.domain.repository.PlaybackRestoreStore
import dev.folia.domain.repository.RestoreState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val Context.restoreDataStore by preferencesDataStore("restore")

/**
 * 播放现场落盘（G8）。
 *
 * 两份文件各管一件事：
 *  - 队列本体 → `files/playback/queue.txt`（行式文本，见 [PlaybackRestoreCodec]）。
 *    只有「队列 / 当前曲 / 循环 / 随机 / FM」变了才写，一次几毫秒。
 *  - 播放位置 → DataStore 里一个十几字节的字符串，每几秒写一次。
 *    位置单独放，是因为它在播放时一直在变：塞进队列文件会让「每 5 秒重写整个队列」
 *    成为常态，几百首的队列一小时能写出几十 MB。
 *
 * 写队列走「临时文件 + rename」：进程在写一半时被杀，旧文件还在，
 * 下次启动读到的仍是上一次完整的队列，而不是半截 JSON 撑出的空队列。
 */
class DataStorePlaybackRestoreStore(private val context: Context) : PlaybackRestoreStore {

    private object Keys {
        /** `index \t positionMs`：只放「播到哪儿」，与队列文件分开写。 */
        val POSITION = stringPreferencesKey("restore_position")

        /** 上一代（只存 id 列表）的键：读到就清掉，避免新旧两份现场互相打架。 */
        val LEGACY = stringPreferencesKey("restore_state")
    }

    private val mutex = Mutex()

    /** 队列文件里的索引；[savePosition] 用它判断「这次位置是不是还是同一首」。 */
    private var cachedIndex: Int? = null

    private val queueFile: File
        get() = File(context.filesDir, "playback/queue.txt")

    override suspend fun load(): RestoreState? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val text = runCatching { queueFile.takeIf { it.exists() }?.readText() }.getOrNull()
            val state = text?.let { PlaybackRestoreCodec.decode(it) }
            if (state == null) {
                cachedIndex = null
                return@withLock null
            }
            cachedIndex = state.index
            val position = readPosition()
            // 位置与队列分两份写，中间可能差一次换歌：索引对不上就用队列文件里那一份，
            // 否则会出现「恢复的是第 10 首，跳到的是第 9 首的第 30 秒」。
            if (position != null && position.first == state.index) {
                state.copy(positionMs = position.second)
            } else {
                state
            }
        }
    }

    override suspend fun saveQueue(state: RestoreState) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    val file = queueFile
                    file.parentFile?.mkdirs()
                    val temp = File(file.parentFile, "${file.name}.tmp")
                    temp.writeText(PlaybackRestoreCodec.encode(state))
                    if (!temp.renameTo(file)) {
                        // 目标已存在时部分文件系统上 rename 会失败：退回覆盖写。
                        file.writeText(temp.readText())
                        temp.delete()
                    }
                }
                cachedIndex = state.index
                writePosition(state.index, state.positionMs)
                clearLegacy()
            }
        }
    }

    override suspend fun savePosition(index: Int, positionMs: Long) {
        // 索引对不上说明队列已经换了、saveQueue 还没来：这次位置属于上一首，丢掉。
        if (cachedIndex != null && cachedIndex != index) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (cachedIndex == null) return@withLock
                writePosition(index, positionMs)
            }
        }
    }

    override suspend fun clear() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching { queueFile.delete() }
                cachedIndex = null
                try {
                    context.restoreDataStore.edit { prefs ->
                        prefs.remove(Keys.POSITION)
                        prefs.remove(Keys.LEGACY)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // 磁盘/数据文件异常不能把播放进程带崩（与位置写入同口径）。
                }
            }
        }
    }

    private suspend fun readPosition(): Pair<Int, Long>? {
        val raw = try {
            context.restoreDataStore.data.first()[Keys.POSITION]
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        } ?: return null
        val parts = raw.split('\t')
        if (parts.size != 2) return null
        val index = parts[0].toIntOrNull() ?: return null
        val position = parts[1].toLongOrNull() ?: return null
        return index to position
    }

    private suspend fun writePosition(index: Int, positionMs: Long) {
        try {
            context.restoreDataStore.edit { prefs ->
                prefs[Keys.POSITION] = "$index\t${positionMs.coerceAtLeast(0L)}"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 位置落盘只是「下次接着播」的锦上添花：磁盘满 / DataStore 文件损坏 / IO 异常时
            // 丢掉这一次位置，不能让 viewModelScope 里未捕获的异常直接结束进程（后台播放也会崩）。
        }
    }

    private suspend fun clearLegacy() {
        try {
            context.restoreDataStore.edit { prefs -> prefs.remove(Keys.LEGACY) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 同 writePosition：清理旧键失败不影响播放/存档主流程。
        }
    }
}
