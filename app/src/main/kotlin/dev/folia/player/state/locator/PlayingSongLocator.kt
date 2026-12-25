package dev.folia.player.state.locator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.folia.domain.locator.AskedQueue
import dev.folia.domain.locator.LocateAnswer
import dev.folia.domain.locator.LocateRequest
import dev.folia.domain.locator.PlaybackSource
import dev.folia.domain.locator.playbackSourceOf
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.domain.model.collectionKey
import dev.folia.domain.navigation.CollectionOrigin
import dev.folia.domain.repository.PlaybackSourceStore
import dev.folia.player.di.ApplicationScope
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.ui.status.StatusMessageType
import dev.folia.player.ui.status.StatusMessages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** 当前播放现场的最小投影（供 locator 判定来源与接管队列，不依赖 PlayerViewModel 类型）。 */
data class LocatorPlaybackSnapshot(
    val currentSongId: String?,
    val queue: List<Track>,
)

/**
 * 一次播放发起的来源（对齐 major `buildHomeModel` 的 `noteQueueStarted(from ?? null, queue)`）：
 * - [Keep]：不动当前来源（队列内切歌 / 队列页签 / 队列拼贴 / 速记簿 / 恢复现场 / 电台）；
 * - [None]：新队列不从任何集合页开始（首页批量 / 目录 / 探索 / 搜索）；
 * - [Collection]：新队列来自某个集合页，队列被真正接管且播到其中一首后登记为该集合。
 */
sealed interface QueueSource {
    data object Keep : QueueSource
    data object None : QueueSource
    data class Collection(val collection: LibraryCollectionDescriptor) : QueueSource
}

/** 应用级 locator（由 `AppNav` 提供，页面读取 `request` 并回传 `answerLocateRequest`）。 */
val LocalPlayingSongLocator = staticCompositionLocalOf<PlayingSongLocator?> { null }

/** 对齐 major `useAppViewStore.view` 的三档视图（其余 Android 屏都归 HOME，与上游「首页视图」一致）。 */
enum class LocatorView { HOME, PLAYER, LATTICE }

/**
 * locator 需要宿主导航配合的三件事（对齐 major `usePlayingSongLocatorStore.navigator`）。
 * 由 `MainActivity` 的 `AppNav` 注册；注册前 `locatePlayingSong` 视作没有导航器（报「没有对应歌单」）。
 */
interface LocatorNavigator {
    fun currentView(): LocatorView

    /** 当前集合导航栈顶（对齐 `getActiveGridViewCollection(snapshot)`）：没打开集合时为 null。 */
    fun activeCollection(): LibraryCollectionDescriptor?

    /** 回到首页视图：集合页还开着时露出它（在播放器 / 墙下面），否则回首页。 */
    fun navigateToHome()

    fun navigateToCollection(collection: LibraryCollectionDescriptor, origin: CollectionOrigin)

    fun pushCollection(collection: LibraryCollectionDescriptor)
}

/** 页面键常量与歌单页面键（上传 / 应答都用同一把 key）。 */
object LocatorPages {
    /** Lattice 墙（本端只有队列墙一种来源，对应 major `lattice:queue`）。 */
    const val LATTICE_QUEUE = "lattice:queue"

    /** 独立歌单屏（Folia 聚合歌单）：与播放来源描述符的 `collectionKey` 对上。 */
    fun playlistKey(playlistId: String): String =
        playlistDescriptor(playlistId, "", emptyList()).collectionKey

    fun playlistDescriptor(
        playlistId: String,
        name: String,
        songIds: List<String>,
    ): LibraryCollectionDescriptor.Local = LibraryCollectionDescriptor.Local(
        id = "playlist:$playlistId",
        name = name.ifBlank { "歌单" },
        type = LocalCollections.TYPE_PLAYLIST,
        songIds = songIds,
        playlistId = playlistId,
        trackCount = songIds.size,
    )
}

/** 全局状态提示文案（对齐 major `zh-CN` 的 `status.playingSong*`）。 */
object LocatorStatus {
    const val NO_SOURCE = "这个播放队列没有对应的歌单或专辑"
    const val NOT_HERE = "这里没有正在播放的歌"
    const val LIST_UNREAD = "歌单卡片尚未读取完全，无法定位"
}

/**
 * 「定位正在播放」的全局单一真源（对齐 major `playingSongLocator.ts` + `usePlayingSongLocatorStore`）。
 *
 * 三件事实：
 * - [source]：正在播的队列是从哪张集合页开始的（落盘，跨进程恢复；队列被替换 / 混入外来歌后失效）；
 * - [request]：正在向哪一页提问「这首歌在不在你这里」（页面回答后清掉；离开该页 / 换歌 / 离开首页即作废）；
 * - 待接管的 [AskedQueue]：按下播放时先记下「想播的队列 + 当时的现场」，等播放器真的换上新队列、
 *   并开始播其中一首，才把来源写进 [source]（被拒绝 / 被顶掉就丢弃）。
 *
 * 页面按钮 → [locatePlayingSongOnPage]（只问当前页，立刻回答）；
 * 播放页 / 命令 / 控制槽 → [locatePlayingSong]（打开来源集合页，等它的曲目到齐再回答）。
 */
@Singleton
class PlayingSongLocator @Inject constructor(
    private val store: PlaybackSourceStore,
    @ApplicationScope private val scope: CoroutineScope,
) {
    /** 当前队列的来源（Compone 可读；只有接管队列 / 初始化恢复会改）。 */
    var source: PlaybackSource? by mutableStateOf(null)
        private set

    /** 正在等待回答的请求（页面 / 按钮通过它重组的）。 */
    var request: LocateRequest? by mutableStateOf(null)
        private set

    private var navigator: LocatorNavigator? = null
    private var playbackProvider: (() -> LocatorPlaybackSnapshot)? = null
    private var asked: AskedQueue? = null
    private var nonces = 0
    private var sourceAssigned = false
    private var activePageKey: String? = null

    init {
        // 程序启动先把持久化的来源读回来（与 major recall() 一致）；失败就当没有来源。
        scope.launch {
            val loaded = runCatching { store.load() }.getOrNull()
            withContext(Dispatchers.Main.immediate) {
                if (!sourceAssigned) source = loaded
            }
        }
    }

    /** PlayerViewModel 在 init 里绑定现场读取器（返回当前队列 List 的同一实例，用于判定是否换过队列）。 */
    fun bindPlayback(provider: () -> LocatorPlaybackSnapshot) {
        playbackProvider = provider
    }

    fun unbindPlayback(provider: () -> LocatorPlaybackSnapshot) {
        if (playbackProvider === provider) playbackProvider = null
    }

    fun setNavigator(navigator: LocatorNavigator?) {
        this.navigator = navigator
    }

    /** 宿主当前的活动页面键（集合栈顶 / 歌单屏 / Lattice 队列墙；其他屏传 null）。 */
    fun onActivePageChanged(pageKey: String?) {
        activePageKey = pageKey
        request?.let { req ->
            if (req.collectionKey != pageKey) request = null
        }
    }

    /**
     * 一条队列正在被发起：在某个集合页上是 [collection]，不在任何集合页上是 null。
     *
     * 必须在真正 `player.setQueue` 之前调用（这里记下的是「发起时播放器还在播什么、队列是哪一条」）。
     */
    fun noteQueueStarted(collection: LibraryCollectionDescriptor?, queue: List<Track>) {
        val now = snapshot()
        asked = AskedQueue(
            collection = collection,
            songKeys = queue.mapTo(mutableSetOf()) { it.id },
            queueRef = now.queue,
            playing = now.currentSongId,
        )
    }

    /**
     * PlayerViewModel 在「当前曲 / 队列」变化时调用（对齐 major `usePlaybackStore.subscribe(takeAskedQueue)`）。
     * 同时负责「换歌 / 没歌了 → 作废待回答的请求」。
     */
    fun onPlaybackChanged() {
        val now = snapshot()
        request?.let { req ->
            if (now.currentSongId == null || now.currentSongId != req.songKey) request = null
        }
        takeAskedQueue()
    }

    private fun takeAskedQueue() {
        val pending = asked ?: return
        val now = snapshot()
        val current = now.currentSongId ?: return
        if (current !in pending.songKeys) {
            if (current != pending.playing) asked = null
            return
        }
        if (now.queue === pending.queueRef || !now.queue.all { it.id in pending.songKeys }) return
        assignSource(pending.collection?.let { PlaybackSource(it, pending.songKeys) })
        asked = null
    }

    private fun assignSource(next: PlaybackSource?) {
        if (source == next) {
            sourceAssigned = true
            return
        }
        source = next
        sourceAssigned = true
        scope.launch {
            runCatching { store.save(next) }
        }
    }

    private fun snapshot(): LocatorPlaybackSnapshot =
        playbackProvider?.invoke() ?: LocatorPlaybackSnapshot(null, emptyList())

    /**
     * 页面自己那颗定位按钮（集合 / 歌单 / 墙）：只问这一页，页面用现有的卡片立刻回答。
     * 调用前页面已经知道自己此刻拿着什么（[PlayingSongLocator.onActivePageChanged] 设过）。
     */
    fun locatePlayingSongOnPage(pageKey: String) {
        val song = snapshot().currentSongId ?: return
        ask(pageKey, song, waits = false)
    }

    /** 播放页 / 命令 / 控制槽：打开来源集合页并定位（对齐 major `locatePlayingSong`）。 */
    fun locatePlayingSong() {
        val now = snapshot()
        val song = now.currentSongId ?: return
        val collection = playbackSourceOf(source, now.queue, song)
        val nav = navigator
        if (collection == null || nav == null) {
            StatusMessages.show(LocatorStatus.NO_SOURCE, StatusMessageType.INFO)
            return
        }
        val key = collection.collectionKey
        ask(key, song, waits = true)
        val open = nav.activeCollection()
        val view = nav.currentView()
        when {
            open != null && open.collectionKey == key -> {
                // 这一页已经开着（可能压在播放器 / 墙下面）：回到首页视图就会露出它。
                if (view != LocatorView.HOME) nav.navigateToHome()
            }

            view == LocatorView.HOME && open != null -> nav.pushCollection(collection)
            else -> nav.navigateToCollection(
                collection,
                if (view == LocatorView.PLAYER) CollectionOrigin.PLAYER else CollectionOrigin.HOME,
            )
        }
    }

    private fun ask(pageKey: String, songKey: String, waits: Boolean) {
        nonces += 1
        request = LocateRequest(nonce = nonces, collectionKey = pageKey, songKey = songKey, waits = waits)
    }

    /**
     * 页面对请求 [nonce] 的回答（对齐 major `answerLocateRequest`）：
     * nonce 不匹配忽略（已被新请求取代）；匹配先清请求，再按回答给全局提示。
     */
    fun answerLocateRequest(nonce: Int, answer: LocateAnswer) {
        val current = request ?: return
        if (current.nonce != nonce) return
        request = null
        when (answer) {
            LocateAnswer.HERE -> Unit
            LocateAnswer.UNREAD ->
                StatusMessages.show(LocatorStatus.LIST_UNREAD, StatusMessageType.INFO)
            LocateAnswer.NOT_HERE ->
                StatusMessages.show(LocatorStatus.NOT_HERE, StatusMessageType.INFO)
        }
    }
}
