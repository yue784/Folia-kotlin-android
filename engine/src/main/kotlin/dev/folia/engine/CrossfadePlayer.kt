package dev.folia.engine

import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track

/**
 * 给 MediaSession 用的「稳定门面」。
 *
 * 为什么需要它：交叉淡化是两个 ExoPlayer 轮流当班（见 [CrossfadeEngine]），今天 A 在响、
 * 明天 B 在响。但 `MediaSession.Builder(this, player)` 要在服务创建时绑一个**固定**的
 * Player 实例，系统通知/锁屏/蓝牙拿到的也是这一个引用。把某一台 ExoPlayer 交出去，
 * 淡化一换边，会话读到的就是「已经静音的那一路」，进度、时长、播放态全错。
 *
 * 选 [SimpleBasePlayer] 而不是自己实现 Player / 继承 ForwardingPlayer：
 *  - 自己实现 Player 要写 100+ 个方法，且 Timeline 得手搓；
 *  - `ForwardingPlayer` 的转发目标是构造时定死的字段（javap 确认），运行期换不了；
 *  - `SimpleBasePlayer` 是 media3 官方给「自定义播放器」的基类：只需给出一个
 *    [State]（播放态 + 队列 + 位置），它会据此自动生成 Timeline、算
 *    `getNextMediaItemIndex`、发 `onMediaItemTransition` 等事件，MediaSession 才有队列可读。
 *
 * 分工：门面**不持有播放逻辑**，所有动作原样转给 [engine]；[engine] 每次状态变化
 * 通过 [invalidate] 让它重取一次状态。
 */
@UnstableApi
internal class CrossfadePlayer(
    private val engine: CrossfadeEngine,
    looper: Looper,
    private val audioAttributes: AudioAttributes,
    initialVolume: Float,
    /** 与引擎同一个投影函数：队列里的 Track 要变成 MediaItem 才能进 Timeline。 */
    private val toMediaItem: (Track) -> MediaItem,
) : SimpleBasePlayer(looper) {

    private var volume = initialVolume.coerceIn(0f, 1f)

    /**
     * playlist 缓存。
     *
     * [getState] 每 200ms 被调一次（引擎的进度轮询）。一条几百首的队列如果每次都重建
     * MediaItemData，就是每秒上千次分配。队列结构只在 [CrossfadeEngine.queueVersion]
     * 变化时变，所以按版本号缓存；位置/播放态仍然每次重算（那才是真正会变的部分）。
     */
    private var cachedVersion = Int.MIN_VALUE
    private var cachedTracks: List<Track> = emptyList()
    private var cachedPlaylist: ImmutableList<SimpleBasePlayer.MediaItemData> = ImmutableList.of()

    /**
     * 当前曲的「真实时长」覆盖结果。
     *
     * 队列项的时长来自 [Track.durationMs]，那是**曲目元信息**：在线曲目有可能是 0
     * （搜索接口没给 timelength、本地文件没读容器头）。而媒体解码器是知道真实时长的
     * （[CrossfadeSnapshot.durationMs]）。系统通知/锁屏的进度条只认 MediaItemData.durationUs，
     * 拿不到就渲染成一条空槽——用户看到的就是「没有进度、也没有时间」。
     * 所以当前曲一律用 MAX(元信息, 解码器报告) 覆盖一次。
     */
    private var durationOverrideKey: String? = null
    private var durationOverridePlaylist: ImmutableList<SimpleBasePlayer.MediaItemData>? = null

    /**
     * 宿主（Media3Player）在引擎回调里显式触发刷新。
     *
     * 引擎每次发布状态都应让我们重取一遍：SimpleBasePlayer 会自己 diff 出
     * 「播放态变了 / 换曲了 / 队列变了」，再分发给已注册的 Player.Listener。
     * 这根线由宿主统一接（它还要在同一个回调里发布自己的快照），
     * 两边各接一次会互相覆盖 `engine.onStateChanged` 这个单槽回调。
     */
    internal fun invalidate() = invalidateState()

    override fun getState(): SimpleBasePlayer.State {
        val snap = engine.snapshot.value
        val tracks = engine.currentTracks()
        // 空队列时 media3 只允许 IDLE / ENDED；这里统一按 IDLE 报，避免断言炸在系统进程里。
        val playerState = if (tracks.isEmpty()) Player.STATE_IDLE else snap.status.toPlayerState()

        val index = snap.queueIndex.coerceIn(0, tracks.lastIndex.coerceAtLeast(0))

        val builder = SimpleBasePlayer.State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaybackState(playerState)
            .setPlayWhenReady(
                when (snap.status) {
                    PlaybackStatus.PLAYING -> true
                    // 缓冲中保留「想播」的意图：通知显示暂停键（可取消等待），与主流一致。
                    PlaybackStatus.PREPARING -> snap.playWhenReady
                    else -> false
                },
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            .setRepeatMode(snap.repeatMode.toPlayerRepeat())
            .setShuffleModeEnabled(snap.shuffleEnabled)
            .setPlaybackParameters(PlaybackParameters(snap.playbackSpeed))
            .setAudioAttributes(audioAttributes)
            .setVolume(volume)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .setMaxSeekToPreviousPositionMs(MAX_SEEK_TO_PREVIOUS_MS)
            .setPlaylist(
                if (tracks.isEmpty()) ImmutableList.of() else playlistForCurrent(tracks, index, snap.durationMs),
            )

        if (tracks.isEmpty()) {
            builder.setCurrentMediaItemIndex(0).setContentPositionMs(0L)
            return builder.build()
        }

        if (playerState == Player.STATE_BUFFERING) builder.setIsLoading(true)
        builder.setCurrentMediaItemIndex(index)
        if (snap.status == PlaybackStatus.PLAYING) {
            // 出声时按倍速外推：系统通知的进度条是「读一次算一次」，不外推就会
            // 在两次 200ms 轮询之间停住，看起来一顿一顿。
            builder.setContentPositionMs(PositionSupplier.getExtrapolating(snap.positionMs, snap.playbackSpeed))
        } else {
            builder.setContentPositionMs(snap.positionMs)
        }
        builder.setContentBufferedPositionMs(PositionSupplier.getConstant(snap.bufferedPositionMs))
        builder.setTotalBufferedDurationMs(
            PositionSupplier.getConstant((snap.bufferedPositionMs - snap.positionMs).coerceAtLeast(0L)),
        )
        return builder.build()
    }

    // ---- 门面 → 引擎 ---------------------------------------------------------

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) engine.play() else engine.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        engine.prepare()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        engine.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        engine.release()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        engine.setRepeatMode(repeatMode.toDomainRepeat())
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        engine.setShuffleEnabled(shuffleModeEnabled)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        engine.setPlaybackSpeed(playbackParameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        this.volume = volume.coerceIn(0f, 1f)
        engine.setVolume(this.volume)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetAudioAttributes(
        audioAttributes: AudioAttributes,
        handleAudioFocus: Boolean,
    ): ListenableFuture<*> {
        engine.setAudioAttributes(audioAttributes, handleAudioFocus)
        return Futures.immediateVoidFuture()
    }

    /**
     * 系统的「上一首/下一首/进度条」最终都落到这里。
     *
     * BasePlayer 在调用前已经把「按了上一首，但当前播过 3 秒以上」这类情况解析成了具体下标，
     * 所以这里以 [mediaItemIndex] 为准，只在它与当前曲相同时才退化成 seek。
     */
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val tracks = engine.currentTracks()
        val index = if (mediaItemIndex == C.INDEX_UNSET) engine.currentIndex() else mediaItemIndex
        val position = if (positionMs == C.TIME_UNSET) 0L else positionMs
        when {
            // 下一首：走引擎的切歌（过渡开启时带交叉淡化）。
            seekCommand == Player.COMMAND_SEEK_TO_NEXT ||
                seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> engine.next()

            seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS ||
                seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                if (index == engine.currentIndex()) engine.seekTo(0L) else engine.previous()

            // 精确跳曲（点队列里某一行 / 系统选择某首）：一次定位，不经过中间曲目。
            index != engine.currentIndex() -> engine.playAt(index)

            index in tracks.indices -> engine.seekTo(position)
        }
        return Futures.immediateVoidFuture()
    }

    // ---- 队列增改（外部控制器经 MediaSession 发来的）-------------------------
    //
    // App 内的队列操作不走这里（Media3Player 直接调引擎）。这些实现是给
    // MediaSession 上的控制器（车机、手表、通知栏「播放下一首并清空」之类）兜底的：
    // 不实现的话 SimpleBasePlayer 会抛 UnsupportedOperationException，系统那边看到的是崩溃。

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        val tracks = mediaItems.map { it.toTrackOrReuse() }
        engine.setQueue(
            newTracks = tracks,
            startIndex = startIndex.coerceAtLeast(0),
            autoPlay = false,
            startPositionMs = startPositionMs.coerceAtLeast(0L),
        )
        return Futures.immediateVoidFuture()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        // 引擎的队列语义只有「追加到队尾」对外暴露，index 在这里不承载用户可见含义。
        engine.enqueue(mediaItems.map { it.toTrackOrReuse() })
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        for (i in fromIndex until toIndex) engine.removeAt(fromIndex)
        return Futures.immediateVoidFuture()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (fromIndex >= toIndex) return Futures.immediateVoidFuture()
        // 逐个搬：每搬一个，后面的下标就自然前移一位，比整段索引换算更不容易算错。
        var from = fromIndex
        var target = newIndex
        repeat(toIndex - fromIndex) {
            engine.reorder(from, target.coerceIn(0, engine.currentTracks().lastIndex))
            from += 1
            target += 1
        }
        return Futures.immediateVoidFuture()
    }

    // ---- 投影 ---------------------------------------------------------------

    /**
     * 当前曲的队列投影：其它项复用缓存，只把当前曲的 durationUs 换成「元信息与解码器报告取大」。
     *
     * 只在有效时长确实比元信息长时才重建，并按 `队列版本#下标#时长` 缓存，
     * 200 ms 一次的 [getState] 不会因此产生分配。
     */
    private fun playlistForCurrent(
        tracks: List<Track>,
        index: Int,
        reportedDurationMs: Long,
    ): ImmutableList<SimpleBasePlayer.MediaItemData> {
        val base = playlistFor(tracks)
        val track = tracks.getOrNull(index) ?: return base
        val effective = maxOf(track.durationMs, reportedDurationMs)
        if (effective <= 0L || effective == track.durationMs) return base
        val key = "${engine.queueVersion}#$index#$effective"
        if (key == durationOverrideKey) return durationOverridePlaylist ?: base
        val item = toMediaItem(track)
        val builder = ImmutableList.builder<SimpleBasePlayer.MediaItemData>()
        base.forEachIndexed { i, data ->
            if (i == index) {
                builder.add(
                    SimpleBasePlayer.MediaItemData.Builder(uidOf(track, i))
                        .setMediaItem(item)
                        .setMediaMetadata(item.mediaMetadata)
                        .setIsSeekable(true)
                        .setDurationUs(effective * 1_000L)
                        .build(),
                )
            } else {
                builder.add(data)
            }
        }
        val list = builder.build()
        durationOverrideKey = key
        durationOverridePlaylist = list
        return list
    }

    private fun playlistFor(tracks: List<Track>): ImmutableList<SimpleBasePlayer.MediaItemData> {
        val version = engine.queueVersion
        if (version == cachedVersion && tracks.size == cachedTracks.size) return cachedPlaylist
        val builder = ImmutableList.builder<SimpleBasePlayer.MediaItemData>()
        tracks.forEachIndexed { index, track ->
            val item = toMediaItem(track)
            builder.add(
                SimpleBasePlayer.MediaItemData.Builder(uidOf(track, index))
                    .setMediaItem(item)
                    // 通知栏/锁屏的标题、歌手、封面全部读这里，不能只给 MediaItem。
                    .setMediaMetadata(item.mediaMetadata)
                    .setIsSeekable(true)
                    .setDurationUs(durationUsOf(track))
                    .build(),
            )
        }
        cachedTracks = tracks
        cachedPlaylist = builder.build()
        cachedVersion = version
        return cachedPlaylist
    }

    /**
     * 队列项的身份。必须**跨多次 getState 稳定**，否则 SimpleBasePlayer 每次都判成
     * 「整条队列换了」，会连发一堆 mediaItemTransition，通知栏也会反复重建。
     * 同一首歌可能在队列里出现两次，所以拼上下标消歧。
     */
    private fun uidOf(track: Track, index: Int): String = "${track.stableId}#$index"

    private fun durationUsOf(track: Track): Long =
        if (track.durationMs > 0L) track.durationMs * 1_000L else C.TIME_UNSET

    /**
     * 外部来的 MediaItem 还原成 Track。
     *
     * 优先复用队列里已有那首的完整信息（folderPath / albumId / 在线封面貌似都在 Track 上，
     * MediaItem 里只剩标题歌手）；认不出来才拼一个最小可播的替身。
     */
    private fun MediaItem.toTrackOrReuse(): Track {
        // 三道匹配，按可靠性从高到低：
        //  1. 本类对外发布的 mediaId 是 `stableId#index`（见 [uidOf]），去掉下标即稳定身份；
        //  2. 也可能收到裸 stableId（跨应用 / 系统恢复现场）；
        //  3. 兼容旧调用方仍按 Track.id 传的情况。
        // 原先只比 id，而 id 对本地曲目是 MediaStore 的 _ID，与 mediaId 永远对不上，
        // 每次从外部设队列都会退化成「拼一个最小替身」，丢掉 albumId / folderPath。
        val raw = mediaId.orEmpty()
        val stable = raw.substringBeforeLast('#')
        val known = engine.currentTracks().firstOrNull {
            it.stableId == stable || it.stableId == raw || it.id == raw
        }
        if (known != null) return known
        return Track(
            id = raw,
            uri = localConfiguration?.uri?.toString().orEmpty(),
            title = mediaMetadata.title?.toString().orEmpty(),
            artist = mediaMetadata.artist?.toString().orEmpty(),
            album = mediaMetadata.albumTitle?.toString().orEmpty(),
            durationMs = 0L,
        )
    }

    private fun PlaybackStatus.toPlayerState(): Int = when (this) {
        PlaybackStatus.IDLE, PlaybackStatus.ERROR -> Player.STATE_IDLE
        PlaybackStatus.PREPARING -> Player.STATE_BUFFERING
        PlaybackStatus.PLAYING, PlaybackStatus.PAUSED -> Player.STATE_READY
        PlaybackStatus.ENDED -> Player.STATE_ENDED
    }

    private fun RepeatMode.toPlayerRepeat(): Int = when (this) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun Int.toDomainRepeat(): RepeatMode = when (this) {
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        else -> RepeatMode.OFF
    }

    private companion object {
        /**
         * 能接的命令集合。刻意不用 `addAllCommands()`：
         * 那会把「设置设备音量 / 静音 / 视频输出」这些我们没实现的能力也宣告出去，
         * 车机或手表一调就落在 SimpleBasePlayer 的默认实现上抛异常。
         */
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SET_SPEED_AND_PITCH,
                Player.COMMAND_SET_SHUFFLE_MODE,
                Player.COMMAND_SET_REPEAT_MODE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_VOLUME,
                Player.COMMAND_SET_VOLUME,
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_CHANGE_MEDIA_ITEMS,
                Player.COMMAND_RELEASE,
            )
            .build()

        const val SEEK_INCREMENT_MS = 10_000L

        /** 按「上一首」时，播过这么久就先回到本曲开头（与系统播放器一致）。 */
        const val MAX_SEEK_TO_PREVIOUS_MS = 3_000L
    }
}
