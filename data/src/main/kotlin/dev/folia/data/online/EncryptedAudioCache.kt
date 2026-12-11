package dev.folia.data.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import dev.folia.domain.crypto.CtrCipher
import dev.folia.domain.repository.AudioCacheStats
import dev.folia.domain.repository.AudioKey
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.ResolvedAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.CipherOutputStream

/**
 * 在线音频的**加密**本地缓存。
 *
 * 行为：
 *  1. 首次播放某首歌时，取流地址照旧交给播放器（立即出声，不等下载）；
 *     同时后**把整首下载下来**，用 AES-256-CTR 加密写入 `cacheDir/online-audio/`。
 *  2. 之后每次播放、以及队列里再次播到这首，都直接读本地密文，不再请求平台 ——
 *     省流量、秒开、可随意拖进度（CTR 支持随机访问）。
 *  3. 缓存文件是纯密文，扩展名 `.fca`，没有正确密钥时既不能播放也无法识别格式；
 *     密钥在 Android Keystore 里，拷走文件解不开。
 *
 * 容量策略：**不设总量上限**，也不自动淘汰。占多少由用户决定，
 * 设置 → 存储里有「已缓存多少首 / 多大」和手动清理。
 * 放在 `cacheDir` 而不是 `filesDir`，是为了让系统在存储告急时可以回收 ——
 * 缓存丢了只是重新下载，不该占着用户空间不放。
 */
class EncryptedAudioCache(
    context: Context,
) : OnlineAudioCache {

    private val appContext = context.applicationContext
    private val baseDir = File(context.cacheDir, DIR_NAME)
    private val keys = AudioCacheKeys(context)

    /** 文件名 → 来源。见 [CacheOriginIndex] 的说明：摘要不可逆，必须旁存一份。 */
    private val origins = CacheOriginIndex(context)

    /**
     * 当前密钥代际的目录（`online-audio/<dek 指纹>`）。
     *
     * 懒初始化：Keystore 的首次访问有几十毫秒，不该发生在 Application 启动路径上；
     * 真正用到缓存的是播放，那时已经在线程池里（resolver / DataSource 都在 IO 线程）。
     */
    private val root: File by lazy {
        val generation = keys.fingerprint() ?: "unavailable"
        File(baseDir, generation).apply { if (!exists()) mkdirs() }
    }

    /**
     * 下载不挂在调用方的生命周期上：用户点歌 → 起播 → 退到后台甚至切歌，
     * 这次下载都应该继续跑完，否则「听过的歌」永远进不了缓存。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 同一首正在下载时不要重复发起（点了两次、上一首/下一首来回切都会走到这里）。 */
    private val inFlight = ConcurrentHashMap<String, Job>()

    /**
     * 「某首刚刚完整落盘」的事件流，供离线分析调度器订阅。
     *
     * `extraBufferCapacity` + `DROP_OLDEST`：订阅方（WorkManager 投递）偶尔会慢一拍，
     * 但不能反过来把下载协程挂住——缓存是播放路径上的副产物，绝不能被分析拖慢。
     * 丢掉一条的代价只是「这首等下次播放再触发」，可接受。
     */
    private val _storedAudio = MutableSharedFlow<CachedAudioReady>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * 缓存完整落盘事件。只覆盖**本进程内新下载完成**的文件；
     * 进程重启前就已在磁盘上的旧缓存不会补发（需要在启动时另做一次扫描补偿）。
     */
    val storedAudio: SharedFlow<CachedAudioReady> = _storedAudio.asSharedFlow()

    /**
     * 缓存总开关（设置 → 存储 → 启用媒体缓存，默认开）。
     *
     * 关掉只停**写入**：已落盘的密文仍然照常命中并播放。sonnet 的 `enableMediaCache`
     * 也是这个语义（只挡 `cachePlayedTrackAssets` 这条写路径），读取不受它管——
     * 关缓存是为了「别再往磁盘里存」，不是为了把已经存好的歌变成每次都要重新下载。
     *
     * `@Volatile`：写在设置流（Default 调度器）里，读在播放 / 下载线程里。
     */
    @Volatile
    private var enabled = true

    /** 见 [enabled]。关闭时把在飞的下载一并掐掉，否则「关掉之后还在下」会白耗流量。 */
    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) {
            inFlight.values.forEach { it.cancel() }
            inFlight.clear()
        }
    }

    /** 同时最多下几首：播放时最多触发一两首，留 2 个并发足够，别把带宽抢干。 */
    private val permits = Semaphore(2)

    /**
     * 平台 + 曲目 id → 稳定的缓存文件名（不暴露歌名，也不会出现非法字符）。
     *
     * 名字里带 [NAMING_VERSION]：缓存内容从「平台最高档」换成了「320k」，
     * 旧名字的文件解出来是另一种码率，必须让它自然失效，不能被当成同一条命中。
     */
    fun fileName(providerId: String, mediaId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$NAMING_VERSION\u0000$providerId\u0000$mediaId".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return versionPrefix() + hex.take(NAME_LENGTH) + EXTENSION
    }

    override fun cipherFor(fileName: String): AudioKey? =
        if (isSafeName(fileName)) keys.derive(fileName) else null

    override fun cachedFile(fileName: String): File? {
        if (!isSafeName(fileName)) return null
        // 密钥不可用时把文件当作未命中：否则播放器会去解一段它解不开的密文，
        // 表现成「这首永远播不了」，而不是「重新下载一次」。
        if (cipherFor(fileName) == null) return null
        val file = File(root, fileName)
        return file.takeIf { it.isFile && it.length() >= MIN_VALID_BYTES }
    }

    /** 命中缓存时更新访问时间，作为 LRU 淘汰的依据。 */
    fun touch(fileName: String) {
        if (!isSafeName(fileName)) return
        runCatching { File(root, fileName).setLastModified(System.currentTimeMillis()) }
    }

    /**
     * 补记缓存文件的来源。
     *
     * 用途只有一个：**本版本之前下载的旧缓存**没有索引记录，扫描时认不出是哪首歌。
     * 播放命中这些文件时顺手补上，下次启动扫描就能接手。幂等，可重复调用。
     */
    fun rememberOrigin(fileName: String, providerId: String, mediaId: String) {
        if (!isSafeName(fileName)) return
        origins.record(fileName, providerId, mediaId)
    }

    /**
     * 磁盘上**所有已知来源**的完整缓存，供启动时补偿扫描（把已下载但没分析过的歌补上）。
     *
     * 只返回索引里查得到来源的文件：查不到的多半是本版本之前下载的旧缓存，
     * 它们既拼不出 trackId 也无法在分析结果里定位——靠播放时 [rememberOrigin]
     * 逐个补，而不是在这里猜。
     *
     * 会顺手清掉索引里指向「文件已不存在」的悬挂记录（用户清了缓存、
     * 系统回收了 `cacheDir`），避免索引无限膨胀。
     */
    fun cachedAudioIndex(): List<CachedAudioReady> {
        val files = runCatching {
            root.listFiles()?.filter { it.isFile && isSafeName(it.name) }.orEmpty()
        }.getOrDefault(emptyList())
        val present = files.mapTo(HashSet()) { it.name }
        val recorded = origins.all()

        recorded.keys.filter { it !in present }.forEach { origins.forget(it) }

        return files.mapNotNull { file ->
            val origin = recorded[file.name] ?: return@mapNotNull null
            CachedAudioReady(file.name, origin.first, origin.second)
        }
    }

    /**
     * 占用统计：`online-audio` 下所有 `.fca`（含旧密钥代际）。
     *
     * 旧代际的密文已解不开、播放时会重新下载，但它们确实占着磁盘，
     * 统计时不能装作不存在——用户点「清除」应当能把它们一起清掉。
     */
    override suspend fun stats(): AudioCacheStats = withContext(Dispatchers.IO) {
        // 旧命名版本（换 320k 之前存的无损）永远不可能被命中，量之前先清掉，
        // 否则设置页会把一批「看着有、其实播不了」的文件算进首数。
        purgeForeignNames()
        val files = allCacheFiles().filter { it.isFile && it.name.endsWith(EXTENSION) }
        AudioCacheStats(
            songs = files.size,
            bytes = files.sumOf { it.length() },
        )
    }

    /**
     * 清空缓存：先掐掉在飞的下载，再删文件（`.fca` 与 `.part` 一并清）。
     *
     * 只删文件、保留目录结构：`root` 是懒初始化的，目录被整个删掉后
     * 它的 mkdirs 不会再执行，后续 `store` 虽然会重建，但留着空目录更省事。
     */
    override suspend fun clear(): AudioCacheStats = withContext(Dispatchers.IO) {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        allCacheFiles().forEach { runCatching { it.delete() } }
        // 索引与文件同生共死：留着只会让下次扫描把「已删除」误当成「可分析」。
        origins.clear()
        baseDir.mkdirs()
        AudioCacheStats(songs = 0, bytes = 0L)
    }

    /** 整个 `online-audio/` 下的文件（含各密钥代际子目录与半成品）。 */
    private fun allCacheFiles(): List<File> =
        baseDir.listFiles()?.flatMap { node ->
            if (node.isDirectory) node.listFiles()?.toList().orEmpty() else listOf(node)
        }.orEmpty()

    /**
     * 当前网络是否计费（移动数据、按流量计费的热点 Wi-Fi）。
     *
     * 用 `NET_CAPABILITY_NOT_METERED` 而不是「只看是不是 Wi-Fi」：系统会把
     * 按流量计费的热点也标成计费，跟着系统走才不会误判。拿不到网络信息时
     * 保守当作计费——宁可不缓存，也不要偷跑用户的流量。
     */
    private fun onMeteredNetwork(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = manager.activeNetwork ?: return true
        val capabilities = manager.getNetworkCapabilities(network) ?: return true
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /**
     * 后台把这首下载成密文缓存。已有缓存 / 已在下时立即返回。
     *
     * 刻意做成「不等待」：它由播放路径触发，绝不能阻塞起播。
     *
     * [sourceProvider] 在后台协程里才执行：缓存要的是平台给的缓存档位（通常是 320k），
     * 与正在播放的无损地址不是同一条；这次取流不能挡在起播前面。
     *
     * 注意地址与**请求头**必须从同一个地方拿：飞牛的串流只认 `Cookie: music-token=…`，
     * 拿播放时的旧 cookie 去下缓存会在中途 401（表现为「缓存永远是 0 首」）。
     */
    fun storeAsync(
        fileName: String,
        sourceProvider: suspend () -> ResolvedAudio?,
        providerId: String? = null,
        mediaId: String? = null,
    ) {
        if (!enabled) {
            Log.d(TAG, "缓存已关闭，跳过 $fileName")
            return
        }
        if (!isSafeName(fileName)) return
        if (cachedFile(fileName) != null) return
        // 移动数据下不下载。播放照常流式进行，缓存留到下次连 Wi-Fi 播这首时再补。
        if (onMeteredNetwork()) {
            Log.d(TAG, "当前网络计费，暂不缓存 $fileName")
            return
        }
        inFlight.compute(fileName) { key, running ->
            if (running?.isActive == true) {
                running
            } else {
                scope.launch {
                    try {
                        val source = runCatching { sourceProvider() }.getOrNull()
                        if (source == null || source.url.isBlank()) {
                            Log.w(TAG, "拿不到缓存地址，跳过 $fileName")
                        } else {
                            permits.withPermit {
                                store(key, source.url, source.headers, providerId, mediaId)
                            }
                        }
                    } finally {
                        inFlight.remove(key)
                    }
                }
            }
        }
    }

    fun storeAsync(
        fileName: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        providerId: String? = null,
        mediaId: String? = null,
    ) = storeAsync(fileName, { ResolvedAudio(url, headers) }, providerId, mediaId)

    /** 下载 + 加密写入。返回是否落盘成功（失败不抛，缓存失败不该影响播放）。 */
    suspend fun store(
        fileName: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        providerId: String? = null,
        mediaId: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        // 排队期间用户可能刚把开关关掉：落地前再看一眼。
        if (!enabled) return@withContext false
        if (!isSafeName(fileName)) return@withContext false
        if (cachedFile(fileName) != null) return@withContext true
        // 进后台排队后网络可能已经变了（用户从 Wi-Fi 走到街上），落地前再判一次。
        if (onMeteredNetwork()) return@withContext false
        val key = keys.derive(fileName) ?: run {
            // Keystore 彻底不可用（被 root 改坏 / TEE 异常）：缓存写不了也读不了，
            // 只能每次重新下载。这里必须留痕，否则用户只会看到「缓存一直是 0 首」。
            Log.w(TAG, "缓存密钥不可用（Keystore 异常），跳过写入 $fileName")
            return@withContext false
        }
        if (!root.exists() && !root.mkdirs()) return@withContext false

        val target = File(root, fileName)
        val partial = File(root, "$fileName.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", HttpJson.USER_AGENT)
                // 自建服务（飞牛）的串流要 Cookie 才认：不带的话缓存每次都拿 401，
                // 「缓存在线歌曲」在飞牛上等于永远不生效。
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("下载音频失败：HTTP $status")
            }
            val expected = connection.contentLengthLong
            var written = 0L
            val cipher = CtrCipher.encryptor(key.key, key.iv)
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { file ->
                    CipherOutputStream(file, cipher).use { output ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        var lastNetworkCheck = System.currentTimeMillis()
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            // 下载途中 Wi-Fi 断开 / 切到移动数据：立刻停，已经写下的
                            // 半成品会在 catch 里删掉，别让后台悄悄吃掉几百兆流量。
                            val now = System.currentTimeMillis()
                            if (now - lastNetworkCheck >= NETWORK_CHECK_MILLIS) {
                                lastNetworkCheck = now
                                if (onMeteredNetwork()) {
                                    throw IOException("网络切到计费网络，停止缓存")
                                }
                            }
                            output.write(buffer, 0, read)
                            written += read
                        }
                    }
                }
            }
            // 响应被截断（连接中途断掉）时不落盘：半个文件会让下次命中播到一半断掉。
            if (written < MIN_VALID_BYTES || (expected > 0 && written < expected)) {
                partial.delete()
                return@withContext false
            }
            if (!partial.renameTo(target)) {
                partial.delete()
                return@withContext false
            }
            target.setLastModified(System.currentTimeMillis())
            purgeStaleParts()
            purgeForeignNames()
            // rename 之后才通知：此刻文件已经是完整密文、写入流已关闭，
            // 订阅方（离线分析）可以安全地打开它。缺 providerId/mediaId 时不发，
            // 因为没有它们拼不出 trackId，分析结果无处可存。
            if (providerId != null && mediaId != null) {
                // 先落索引再发事件：订阅方接到事件后可能立刻扫描磁盘，
                // 索引晚一步写入会让它看不到这份刚下完的文件。
                origins.record(fileName, providerId, mediaId)
                _storedAudio.emit(CachedAudioReady(fileName, providerId, mediaId))
            }
            true
        } catch (e: Exception) {
            // 不抛：缓存失败不能影响播放。但一定要留痕——「缓存永远是 0 首」
            // 在设备上没有任何其他线索可查。
            Log.w(TAG, "缓存下载失败（$fileName）：${e.message}")
            partial.delete()
            false
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * 清掉上次进程被杀留下的 `.part`。
     *
     * 这里**不按容量淘汰**：设置页已经提供手动清理，缓存留多少由用户自己决定；
     * 悄悄删掉「最久未播」的歌会让用户离线时发现歌没了。
     */
    @Synchronized
    fun purgeStaleParts() {
        val now = System.currentTimeMillis()
        allCacheFiles()
            .filter { it.name.endsWith(".part") }
            .filter { now - it.lastModified() > STALE_PART_MILLIS }
            .forEach { it.delete() }
    }

    /**
     * 删掉旧命名版本的缓存（换档位前存下的最高档文件）。
     *
     * 它们永远不可能被 [cachedFile] 命中——名字对不上——留着只是占空间。
     */
    @Synchronized
    fun purgeForeignNames() {
        allCacheFiles()
            .filter { it.isFile && it.name.endsWith(EXTENSION) && !isSafeName(it.name) }
            .forEach { runCatching { it.delete() } }
    }

    /** 只允许当前命名版本产出的形状，拦住 `..` 之类的路径穿越。 */
    private fun isSafeName(name: String): Boolean =
        name.startsWith(versionPrefix()) &&
            name.endsWith(EXTENSION) &&
            name.length <= FILE_NAME_MAX &&
            name.all { it.isLetterOrDigit() || it == '.' || it == '-' }

    private fun versionPrefix(): String = "v$NAMING_VERSION-"

    companion object {
        private const val TAG = "FoliaCache"

        /** 密文扩展名：一眼能看出「这不是可直接播放的音频」。 */
        const val EXTENSION = ".fca"

        private const val DIR_NAME = "online-audio"
        private const val NAME_LENGTH = 40
        private const val BUFFER_BYTES = 64 * 1024

        /**
         * 缓存内容的版本：1 = 平台最高档，2 = 缓存专用 320k。
         * 改档位必须 +1，否则新旧两种码率会共用同一个文件名。
         */
        private const val NAMING_VERSION = 2
        private const val FILE_NAME_MAX = 48

        /** 小于 4 KB 的响应基本是错误页 / 空壳，缓存它没有意义。 */
        private const val MIN_VALID_BYTES = 4L * 1024

        /** 超过 10 分钟没动的 `.part` 认为是上次进程被杀留下的。 */
        private const val STALE_PART_MILLIS = 10L * 60 * 1000

        /** 下载途中每 2 秒看一次网络：Wi-Fi 断了要立刻停，不能继续吃流量。 */
        private const val NETWORK_CHECK_MILLIS = 2_000L
    }
}
