package dev.folia.player.integration

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.domain.model.Track
import dev.folia.domain.repository.MusicLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 曲库快照的单一持有者（Application 级）。
 *
 * 首页、搜索、播放恢复读同一份投影，避免多个 ViewModel 各自扫描一遍 MediaStore；
 * 刷新入口只有 [refresh]，重复调用会被进行中的扫描吞掉。
 *
 * 「本地曲库自动扫描」（`local_library_auto_scan`）接的是 Android 的 [ContentObserver]：
 * MediaStore 在文件进出、标签改写时会发出变更通知，收到就重扫一次。sonnet 那套是按
 * **导入文件夹**逐个挂 FileSystemObserver（它有「导入根」这个概念）；本端是 MediaStore
 * 直读，没有导入根，系统的变更通知就是这里唯一真实的监听源——所以不画「每个文件夹一行」，
 * 只做一个总开关 + 上次扫描时间。
 */
@Singleton
class LibraryCatalog @Inject constructor(
    private val library: MusicLibrary,
    @ApplicationContext private val context: Context,
    private val localCovers: LocalCoverStore,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /** 最近一次扫描完成的时间（毫秒）；从没扫过为 null。设置页用它显示「上次扫描」。 */
    private val _lastScanAt = MutableStateFlow<Long?>(null)
    val lastScanAt: StateFlow<Long?> = _lastScanAt.asStateFlow()

    private var observer: ContentObserver? = null

    /** 读媒体库。权限缺失时由 MediaStore 返回空列表，不崩溃。 */
    fun refresh() {
        if (_scanning.value) return
        scope.launch {
            _scanning.value = true
            val loaded = runCatching { library.loadTracks() }.getOrDefault(emptyList())
            localCovers.updateTracks(loaded)
            _tracks.value = loaded
            _scanning.value = false
            _lastScanAt.value = System.currentTimeMillis()
        }
    }

    /**
     * 开/关媒体库变更监听。重复调用幂等；关掉时注销观察者，不在后台常驻。
     * 观察者跑在主线程 Looper 上，只做一件事——[refresh]，重扫本身在 IO 线程。
     */
    fun setAutoScan(enabled: Boolean) {
        if (enabled == (observer != null)) return
        if (enabled) register() else unregister()
    }

    private fun register() {
        val created = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refresh()
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                created,
            )
        }.onSuccess { observer = created }
    }

    private fun unregister() {
        observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        observer = null
    }
}
