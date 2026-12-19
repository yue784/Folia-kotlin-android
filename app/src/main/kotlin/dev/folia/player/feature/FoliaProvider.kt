package dev.folia.player.feature

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Base64
import android.util.LruCache
import dagger.Lazy
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.TrackFeatureProfile
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.QueueController
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 只读 + 可遥控的跨应用数据出口，给 Folia Lite 用。
 *
 * 设计边界（与《Folia↔lite 跨应用联动契约》一致）：
 *  - **只暴露 Room 与内存队列的视图**，不复制状态：Provider 读的 Player 和队列，
 *    就是本应用 UI 读的同一个实例，不存在两份真相；
 *  - 实时频谱从 0.0.6 起通过 `call("realtime")` 出口：读的是同一个 DSP 旁路帧，
 *    Lite 不再用「假频谱」自己录系统音频；取样按需开，4 秒无人读就停；
 *  - 所有敏感路径都要求 signature 权限，只有同签名的 Lite 能读/遥控。
 *
 * 两处刻意的「懒」：
 *  - `PlayerController` / `QueueController` 用 [Lazy] 注入。直接注入会在进程启动时
 *    就把双实例 ExoPlayer 造出来——为了一个可能根本没人用的 Provider 拖慢冷启动。
 *  - 变更观察者只在「联动已开启且真的被查询过」之后才启动，同样是为了不白跑。
 *
 * 权限为什么不放在 `<provider>` 上：
 * `link_status` 需要让 Lite 在**未获授权时也能问一句「你开没开联动」**，
 * 以便正确显示「未开启」而不是「连不上」。所以 provider 本身 exported 但无权限，
 * 由本类对每个路径单独 `checkCallingPermission`——效果等价，且能给出可读的拒绝原因。
 */
/**
 * Hilt 不支持给 `ContentProvider` 做字段注入（`@AndroidEntryPoint` 只认 Activity /
 * Fragment / View / Service / BroadcastReceiver）。Provider 由系统实例化，时机早于任何
 * Activity，所以从 Application 的 SingletonComponent 取依赖。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface FoliaProviderEntryPoint {
    fun settings(): SettingsRepository

    /** `dagger.Lazy`：拿到这里只是包一层，真正构造发生在第一次 `get()`。 */
    fun features(): Lazy<AudioFeatureRepository>
    fun player(): Lazy<PlayerController>
    fun queue(): Lazy<QueueController>

    /** 实时频谱的宿主（DSP 旁路 + FFT）。只有 Lite 请求时才让引擎开取样。 */
    fun engine(): Lazy<dev.folia.engine.Media3Player>
}

class FoliaProvider : ContentProvider() {

    private val entryPoint: FoliaProviderEntryPoint by lazy {
        EntryPointAccessors.fromApplication(
            requireNotNull(context).applicationContext,
            FoliaProviderEntryPoint::class.java,
        )
    }

    private val settings: SettingsRepository get() = entryPoint.settings()
    private val featureRepo: AudioFeatureRepository get() = entryPoint.features().get()
    private val playerController: PlayerController get() = entryPoint.player().get()
    private val queueController: QueueController get() = entryPoint.queue().get()
    private val engine: dev.folia.engine.Media3Player get() = entryPoint.engine().get()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val observerLock = Any()
    @Volatile private var observersStarted = false

    // ---- 实时频谱（给 Lite 的「频谱」用）------------------------------------

    /** Lite 停止请求后多久关掉引擎取样。留 4 秒，扛得住一两帧的抖动/卡顿。 */
    private val realtimeIdleMs = 4_000L
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var realtimeRequested = false
    private val realtimeStop = Runnable {
        if (!realtimeRequested) return@Runnable
        realtimeRequested = false
        runCatching { engine.realtime.setExternalSampling(false) }
    }

    override fun onCreate(): Boolean = true

    // ---- query -------------------------------------------------------------

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        return when (MATCHER.match(uri)) {
            CODE_LINK_STATUS -> linkStatusCursor(ctx)

            /**
             * 轻量权限探测：只回一行，不解码封面、不读队列。
             *
             * Lite 每次判定「能不能读」都会打这一下。以前它拿 `queue` 试探，
             * 一次要额外转十几张封面的 base64——每 8 秒白烧一次 CPU 和 Binder。
             */
            CODE_PING -> {
                requireRead(ctx)
                MatrixCursor(arrayOf("ok")).apply { addRow(arrayOf<Any>(1)) }
            }

            CODE_QUEUE -> {
                requireRead(ctx)
                if (!linkEnabled()) return emptyCursor(QUEUE_COLUMNS)
                ensureObservers()
                queueCursor()
            }

            CODE_NOW_PLAYING -> {
                requireRead(ctx)
                if (!linkEnabled()) return emptyCursor(NOW_PLAYING_COLUMNS)
                ensureObservers()
                nowPlayingCursor()
            }

            CODE_PROFILE -> {
                requireRead(ctx)
                if (!linkEnabled()) return emptyCursor(PROFILE_COLUMNS)
                ensureObservers()
                val title = uri.getQueryParameter("title").orEmpty()
                val artist = uri.getQueryParameter("artist").orEmpty()
                val album = uri.getQueryParameter("album").orEmpty()
                val duration = uri.getQueryParameter("duration_ms")?.toLongOrNull() ?: 0L
                if (title.isBlank() && artist.isBlank()) {
                    emptyCursor(PROFILE_COLUMNS)
                } else {
                    profileCursor(
                        runBlocking {
                            withTimeoutOrNull(1500) {
                                featureRepo.findByMeta(title, artist, album, duration)
                            }
                        },
                    )
                }
            }

            CODE_PROFILE_ID -> {
                requireRead(ctx)
                if (!linkEnabled()) return emptyCursor(PROFILE_COLUMNS)
                ensureObservers()
                val raw = uri.lastPathSegment.orEmpty()
                profileCursor(
                    runBlocking { withTimeoutOrNull(1500) { featureRepo.get(normalizeTrackId(raw)) } },
                )
            }

            else -> null
        }
    }

    // ---- call（遥控）-------------------------------------------------------

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return result(false, "Provider 未初始化")
        requireControl(ctx)
        if (!linkEnabled()) return result(false, "Folia 侧未开启联动")
        ensureObservers()

        return try {
            when (method) {
                "seek_to" -> {
                    val ms = arg?.toLongOrNull() ?: return result(false, "缺少毫秒参数")
                    playerController.seekTo(ms)
                    result(true, newIndex = currentIndex())
                }

                "select_index" -> {
                    val index = arg?.toIntOrNull() ?: return result(false, "缺少队列序号")
                    if (index !in queueController.queue.value.indices) return result(false, "序号越界")
                    queueController.playAt(index)
                    result(true, newIndex = index)
                }

                "select_track" -> {
                    val id = normalizeTrackId(arg.orEmpty())
                    if (id.isBlank()) return result(false, "缺少 trackId")
                    val index = queueController.queue.value.indexOfFirst {
                        it.stableId == id || it.id == id
                    }
                    if (index < 0) return result(false, "曲目不在队列里")
                    queueController.playAt(index)
                    result(true, newIndex = index)
                }

                "add_next" -> {
                    val track = trackFromJson(extras?.getString("track"))
                        ?: return result(false, "曲目 JSON 无效")
                    queueController.insertNext(track)
                    result(true, newIndex = currentIndex())
                }

                "add_at" -> {
                    val track = trackFromJson(extras?.getString("track"))
                        ?: return result(false, "曲目 JSON 无效")
                    val target = arg?.toIntOrNull() ?: return result(false, "缺少目标序号")
                    val before = queueController.queue.value.size
                    queueController.enqueue(listOf(track))
                    if (target in 0 until before) queueController.reorder(before, target)
                    result(true, newIndex = currentIndex())
                }

                "remove_at" -> {
                    val index = arg?.toIntOrNull() ?: return result(false, "缺少序号")
                    if (index !in queueController.queue.value.indices) return result(false, "序号越界")
                    queueController.removeAt(index)
                    result(true, newIndex = currentIndex())
                }

                "move_item" -> {
                    val from = arg?.toIntOrNull() ?: return result(false, "缺少来源序号")
                    val to = extras?.getString("to")?.toIntOrNull()
                        ?: return result(false, "缺少目标序号")
                    val size = queueController.queue.value.size
                    if (from !in 0 until size || to !in 0 until size) return result(false, "序号越界")
                    queueController.reorder(from, to)
                    result(true, newIndex = currentIndex())
                }

                "shuffle_queue" -> {
                    queueController.shuffle()
                    result(true, newIndex = currentIndex())
                }

                "clear_queue" -> {
                    queueController.clear()
                    result(true, newIndex = -1)
                }

                "play" -> { playerController.play(); result(true, newIndex = currentIndex()) }
                "pause" -> { playerController.pause(); result(true, newIndex = currentIndex()) }
                "next" -> { playerController.next(); result(true, newIndex = currentIndex()) }
                "previous" -> { playerController.previous(); result(true, newIndex = currentIndex()) }

                /**
                 * 实时频谱帧：Lite 的频谱模块每 ~50ms 取一次。
                 *
                 * 为什么把「假频谱」换成这个：Lite 以前自己录系统音频/麦克风做 FFT，既费电，
                 * 又和耳朵听到的不是同一路信号；Folia 的 DSP 旁路本来就在算 12 段频谱，
                 * 还是用户实际听到的那一路（含 EQ、响度、淡化）。这里只把内存里最新的
                 * [RealtimeFrame] 原样交出去，不做任何额外计算。
                 *
                 * 取样按需开：没人问 4 秒后关掉，避免 Lite 退到后台后 Folia 还在跑 FFT。
                 */
                "realtime" -> realtimeFrame()

                else -> result(false, "未知方法：$method")
            }
        } catch (t: Throwable) {
            result(false, t.message ?: t.javaClass.simpleName)
        }
    }

    // ---- 变更通知 ----------------------------------------------------------

    /**
     * 只在「已开启联动且被真正查询」才有意义：没人读的时候跑三个 collector 纯属浪费。
     * 位置变化不通知（50ms 一跳），Lite 的进度本来就走 MediaSession。
     */
    private fun ensureObservers() {
        synchronized(observerLock) {
            if (observersStarted) return
            observersStarted = true
        }
        scope.launch {
            featureRepo.changes.collect { change ->
                notify(Uri.withAppendedPath(CONTENT_URI, "profile/${Uri.encode(change.trackId)}"))
                notify(nowPlayingUri())
            }
        }
        scope.launch {
            queueController.queue.collect { notify(queueUri()) }
        }
        scope.launch {
            playerController.snapshot
                .map { snap ->
                    Structural(
                        trackId = snap.currentTrack?.stableId,
                        index = snap.queueIndex,
                        size = snap.queueSize,
                        status = snap.status,
                        repeat = snap.repeatMode,
                        shuffle = snap.shuffleEnabled,
                    )
                }
                .distinctUntilChanged()
                .collect { notify(nowPlayingUri()) }
        }
    }

    // ---- 三类游标 ----------------------------------------------------------

    private fun linkStatusCursor(ctx: Context): Cursor {
        val cursor = MatrixCursor(LINK_STATUS_COLUMNS)
        cursor.addRow(
            arrayOf<Any>(
                if (linkEnabled()) 1 else 0,
                versionName(ctx),
                ctx.packageName,
                PROVIDER_SCHEMA,
                if (isLiteInstalled(ctx)) 1 else 0,
            ),
        )
        return cursor
    }

    private fun queueCursor(): Cursor {
        val tracks = queueController.queue.value
        val currentId = playerController.snapshot.value.currentTrack?.stableId
        val cursor = MatrixCursor(QUEUE_COLUMNS)
        val currentIndex = tracks.indexOfFirst { it.stableId == currentId }
            .let { if (it >= 0) it else 0 }
        tracks.forEachIndexed { index, track ->
            // 封面只给当前曲附近的卡：整条队列 500 首全转 base64 会让 Binder 事务爆掉，
            // 前端一次也只显示附近十几张。缓存按 URI 命中后，后续队列查询几乎零成本。
            val cover = if (kotlin.math.abs(index - currentIndex) <= 6) {
                coverDataUrl(coverUriOf(track))
            } else {
                null
            }
            cursor.addRow(
                arrayOf<Any>(
                    index,
                    track.stableId,
                    track.title,
                    track.artist,
                    track.album,
                    track.durationMs,
                    coverUriOf(track).orEmpty(),
                    cover.orEmpty(),
                    if (track.stableId == currentId) 1 else 0,
                    if (track.id.startsWith("online:")) "online" else "local",
                ),
            )
        }
        return cursor
    }

    private fun nowPlayingCursor(): Cursor {
        val snap = playerController.snapshot.value
        val cursor = MatrixCursor(NOW_PLAYING_COLUMNS)
        cursor.addRow(
            arrayOf<Any>(
                if (snap.status == PlaybackStatus.PLAYING ||
                    snap.status == PlaybackStatus.PREPARING
                ) 1 else 0,
                snap.positionMs,
                snap.durationMs,
                snap.queueIndex,
                snap.queueSize,
                snap.repeatMode.name,
                if (snap.shuffleEnabled) 1 else 0,
                snap.currentTrack?.stableId.orEmpty(),
            ),
        )
        return cursor
    }

    private fun profileCursor(profile: TrackFeatureProfile?): Cursor {
        val cursor = MatrixCursor(PROFILE_COLUMNS)
        if (profile == null) return cursor
        val beatGrid = JSONArray().apply { profile.dsp.beatGridMs.forEach { put(it) } }
        val downbeats = JSONArray().apply { profile.dsp.downbeatsMs.forEach { put(it) } }
        val drumHits = JSONArray().apply {
            profile.heavy.drumHits.forEach { hit ->
                put(
                    JSONObject()
                        .put("t", hit.tMs)
                        .put("strength", hit.strength)
                        // 0=底鼓 1=军鼓 2=踩镲 -1=未分类（旧分析结果）。
                        .put("kind", hit.kind),
                )
            }
        }
        val vocalRanges = JSONArray().apply {
            profile.vad.vocalActiveRanges.forEach { range ->
                put(JSONArray().put(range.startMs).put(range.endMs))
            }
        }
        val vocalEnergy = JSONArray().apply { profile.heavy.vocalEnergyCurve.forEach { put(it) } }
        val sections = JSONArray().apply {
            profile.sections.forEach { s ->
                put(
                    JSONObject()
                        .put("start", s.startMs)
                        .put("end", s.endMs)
                        .put("level", s.level)
                        .put("tag", s.tag.name),
                )
            }
        }
        cursor.addRow(
            arrayOf<Any>(
                profile.trackId,
                profile.schemaVersion,
                profile.meta.title,
                profile.meta.artist,
                profile.meta.album,
                profile.durationMs,
                profile.timelineBase,
                profile.dsp.bpm,
                beatGrid.toString(),
                downbeats.toString(),
                drumHits.toString(),
                vocalRanges.toString(),
                vocalEnergy.toString(),
                if (profile.heavy.bassActive) 1 else 0,
                profile.dsp.status.name,
                profile.updatedAtMs,
                sections.toString(),
                profile.dsp.beatSource,
                profile.dsp.beatMeter,
                profile.dsp.beatConfidence,
            ),
        )
        return cursor
    }

    // ---- 权限与联动开关 ----------------------------------------------------

    private fun requireRead(ctx: Context) {
        if (hasSameSignature(ctx)) return
        if (ctx.checkCallingPermission(PERM_READ) == PackageManager.PERMISSION_GRANTED) return
        throw SecurityException("缺少 $PERM_READ（两端需使用同一签名）")
    }

    private fun requireControl(ctx: Context) {
        if (hasSameSignature(ctx)) return
        if (ctx.checkCallingPermission(PERM_CONTROL) == PackageManager.PERMISSION_GRANTED) return
        throw SecurityException("缺少 $PERM_CONTROL（两端需使用同一签名）")
    }

    /**
     * 直接比对签名，而不只依赖 signature 权限是否已授予。
     *
     * 原因：signature 权限是在**使用方安装时**求值。如果用户先装 Lite、后装 Folia，
     * 定义权限的应用当时还不存在，授权可能一直不生效，直到 Lite 被重装。
     * 直接 `checkSignatures(callingUid, myUid)` 不受安装顺序影响，是同一件事的可靠写法。
     */
    private fun hasSameSignature(ctx: Context): Boolean = runCatching {
        ctx.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) ==
            PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

    /**
     * 联动总开关（Folia 设置 → 通用 → 「Folia Lite 联动」）。
     *
     * DataStore 是异步流，Provider 跑在 Binder 线程，这里阻塞读一次即可。
     * **必须缓存**：一次队列刷新会连着走 queue / now_playing / profile 三四个查询，
     * 每个都读一遍 DataStore 会让每次联动查询多出几百毫秒——Lite 那边表现就是
     * 「连接不稳定、延迟高」，而且每次都在 Binder 线程上空转，发热也跟着上来。
     */
    @Volatile private var linkCache: Boolean? = null
    @Volatile private var linkCacheAt = 0L

    private fun linkEnabled(): Boolean {
        val now = SystemClock.elapsedRealtime()
        linkCache?.let { if (now - linkCacheAt < 2000L) return it }
        val value = runBlocking {
            withTimeoutOrNull(800) { settings.values.first() }
        }?.get(KEY_LITE_LINK) == "true"
        linkCache = value
        linkCacheAt = now
        return value
    }

    private fun isLiteInstalled(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(LITE_PACKAGE, 0)
        true
    }.getOrDefault(false)

    private fun versionName(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    private fun coverUriOf(track: Track): String? = when {
        !track.coverUrl.isNullOrBlank() -> track.coverUrl
        track.albumId >= 0 -> {
            // 本地封面识别落盘的缓存（内嵌 / 同目录 / 在线匹配）优先于可能为空的 albumart 通道。
            val cached = context?.filesDir?.let {
                java.io.File(it, "local-covers/a_${track.albumId}.img")
            }
            if (cached != null && cached.isFile && cached.length() > 0) {
                Uri.fromFile(cached).toString()
            } else {
                "content://media/external/audio/albumart/${track.albumId}"
            }
        }
        else -> null
    }

    /**
     * 封面转 data URL，给 Lite 的 WebView 直接用。
     *
     * 为什么要在这里转：Lite 没有 `READ_MEDIA_AUDIO`，也没有拿到 `content://media/...`
     * 的 URI 授权，它自己 `openInputStream` 只会得到 SecurityException——表现就是
     * 「队列有，封面全空」。Folia 本来就有读媒体库的权限，由它解码、缩放、压缩后
     * 当字符串交出去，跨进程只传一份已经缩到 300px 的 JPEG。
     *
     * 远端 URL 不在这里拉：Binder 线程上做网络请求会拖慢所有查询，Lite 自己有网，
     * 由它按原 URL 拉取并缓存（`FoliaClient` 里处理）。
     */
    private fun coverDataUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        // http(s) 交给 Lite；file:// 与 content:// 只有 Folia 这边读得到。
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return null
        coverCache.get(raw)?.let { return it }
        val url = runCatching {
            context?.contentResolver?.openInputStream(Uri.parse(raw))?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > 6_000_000) return@use null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 300) sample *= 2
                val decoded = BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                ) ?: return@use null
                val side = maxOf(decoded.width, decoded.height)
                val scaled = if (side <= 300) {
                    decoded
                } else {
                    val ratio = 300f / side
                    Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * ratio).toInt().coerceAtLeast(1),
                        (decoded.height * ratio).toInt().coerceAtLeast(1),
                        true,
                    )
                }
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }.getOrNull()
        if (url != null) coverCache.put(raw, url)
        return url
    }

    // ---- 工具 --------------------------------------------------------------

    private fun currentIndex(): Int {
        val id = playerController.snapshot.value.currentTrack?.stableId
            ?: return playerController.snapshot.value.queueIndex
        val index = queueController.queue.value.indexOfFirst { it.stableId == id }
        return if (index >= 0) index else playerController.snapshot.value.queueIndex
    }

    /**
     * MediaSession 的 mediaId 形如 `stableId#index`（见 CrossfadePlayer.uidOf），
     * 队列序号一变它就跟著变。跨应用当 key 用时必须把尾巴去掉，否则重排一次就认不出同一首。
     */
    private fun normalizeTrackId(raw: String): String {
        val cut = raw.lastIndexOf('#')
        if (cut <= 0 || cut == raw.lastIndex) return raw
        val suffix = raw.substring(cut + 1)
        return if (suffix.all(Char::isDigit)) raw.substring(0, cut) else raw
    }

    private fun trackFromJson(raw: String?): Track? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            val id = o.optString("trackId").ifBlank { o.optString("id") }
            if (id.isBlank()) return null
            Track(
                id = id,
                uri = o.optString("uri"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                durationMs = o.optLong("durationMs"),
                coverUrl = o.optString("coverUrl").ifBlank { null },
            )
        }.getOrNull()
    }

    private fun result(ok: Boolean, error: String = "", newIndex: Int = -1): Bundle = Bundle().apply {
        putBoolean("ok", ok)
        putString("error", error)
        putInt("new_index", newIndex)
    }

    /**
     * 最新的实时频谱帧。
     *
     * 数值全是 0..1（见 [RealtimeFrame]）：Lite 只拿它做相对强弱，不做 dB 换算。
     * `bands` 是 12 段对数频段，Lite 拿它画频谱条；三个标量给小尺寸/模组用。
     */
    private fun realtimeFrame(): Bundle {
        if (!realtimeRequested) {
            realtimeRequested = true
            runCatching { engine.realtime.setExternalSampling(true) }
        }
        mainHandler.removeCallbacks(realtimeStop)
        mainHandler.postDelayed(realtimeStop, realtimeIdleMs)

        val frame = runCatching { engine.realtime.frames.value }.getOrDefault(RealtimeFrame.SILENT)
        val snapshot = runCatching { playerController.snapshot.value }.getOrNull()
        return Bundle().apply {
            putBoolean("ok", true)
            putFloatArray("bands", frame.bands.toFloatArray())
            putFloat("bass", frame.bass)
            putFloat("mid", frame.mid)
            putFloat("treble", frame.treble)
            putFloat("rms", frame.rms)
            putFloat("beatEnvelope", frame.beatEnvelope)
            putFloat("sectionLevel", frame.sectionLevel)
            putBoolean("beat", frame.beat)
            putLong("position", snapshot?.positionMs ?: 0L)
            putBoolean(
                "playing",
                snapshot?.status == PlaybackStatus.PLAYING || snapshot?.status == PlaybackStatus.PREPARING,
            )
        }
    }

    private fun emptyCursor(columns: Array<String>): Cursor = MatrixCursor(columns)

    private fun notify(uri: Uri) {
        runCatching { context?.contentResolver?.notifyChange(uri, null) }
    }

    private fun queueUri(): Uri = Uri.withAppendedPath(CONTENT_URI, "queue")
    private fun nowPlayingUri(): Uri = Uri.withAppendedPath(CONTENT_URI, "now_playing")

    // ---- ContentProvider 必填但本类不支持写 --------------------------------

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Folia Provider 只读")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Folia Provider 只读")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("Folia Provider 只读")

    private data class Structural(
        val trackId: String?,
        val index: Int,
        val size: Int,
        val status: PlaybackStatus,
        val repeat: RepeatMode,
        val shuffle: Boolean,
    )

    companion object {
        const val AUTHORITY = "dev.folia.provider"
        const val PERM_READ = "dev.folia.permission.READ_MUSIC_FEATURES"
        const val PERM_CONTROL = "dev.folia.permission.CONTROL_FOLIA"
        const val KEY_LITE_LINK = "lite_link_enabled"
        const val LITE_PACKAGE = "folia.maimai.cn"
        const val PROVIDER_SCHEMA = 1

        private val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY")

        private const val CODE_LINK_STATUS = 1
        private const val CODE_QUEUE = 2
        private const val CODE_NOW_PLAYING = 3
        private const val CODE_PROFILE = 4
        private const val CODE_PROFILE_ID = 5
        private const val CODE_PING = 6

        private val MATCHER = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "link_status", CODE_LINK_STATUS)
            addURI(AUTHORITY, "queue", CODE_QUEUE)
            addURI(AUTHORITY, "now_playing", CODE_NOW_PLAYING)
            addURI(AUTHORITY, "profile", CODE_PROFILE)
            addURI(AUTHORITY, "profile/*", CODE_PROFILE_ID)
            addURI(AUTHORITY, "ping", CODE_PING)
        }

        private val LINK_STATUS_COLUMNS = arrayOf(
            "enabled", "version", "package", "schema", "lite_installed",
        )

        private val QUEUE_COLUMNS = arrayOf(
            "position", "track_id", "title", "artist", "album",
            "duration_ms", "cover_uri", "cover_b64", "is_current", "source",
        )

        /** 已转好的封面 data URL；按源 URI 命中，容量按「当前曲前后各 12 张」留一倍。 */
        private val coverCache = LruCache<String, String>(32)

        private val NOW_PLAYING_COLUMNS = arrayOf(
            "playing", "position_ms", "duration_ms", "current_index",
            "queue_size", "repeat_mode", "shuffle", "track_id",
        )

        private val PROFILE_COLUMNS = arrayOf(
            "track_id", "schema_version", "title", "artist", "album", "duration_ms",
            "timeline_base", "bpm", "beat_grid", "downbeats", "drum_hits",
            "vocal_ranges", "vocal_energy", "bass_active", "status", "updated_at",
            "sections", "beat_source", "beat_meter", "beat_confidence",
        )
    }
}
