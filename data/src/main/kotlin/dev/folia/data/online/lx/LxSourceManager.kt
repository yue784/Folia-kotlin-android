package dev.folia.data.online.lx

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 自定义音源的编排层：导入、启停、按歌取地址。
 *
 * 取地址的顺序就是导入顺序（设置页里可拖动之前先固定为「先导入的先试」）：
 * 第一个能给出 http 地址的音源胜出，剩下的不再请求——音源服务器通常很慢，
 * 挨个试一遍会让「点播放」等上十几秒。
 */
class LxSourceManager(
    private val store: LxSourceStore,
    private val runtime: LxScriptRuntime,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

    val sources: Flow<List<LxSource>> = store.sources

    /**
     * 「有没有一份可用的音源」，同步可读。
     *
     * 洛雪本身不带曲库：没有导入音源时它只剩酷我那套公开接口，那是内置兜底、不是洛雪。
     * 所以这个值决定洛雪在界面上出不出现（歌单墙 / 推荐 / 搜索来源 / 账户行），
     * 而那些判断都是非挂起的属性，不能每次去等一次磁盘读——构造时读一次，之后跟着流走。
     */
    private val _hasEnabledSources = MutableStateFlow(
        // 读失败按「没有」处理：宁可这一版少一栏，也不要让首页因为一个设置文件起不来。
        runCatching { anyEnabled(runBlocking { store.all() }) }.getOrDefault(false),
    )
    val hasEnabledSources: StateFlow<Boolean> = _hasEnabledSources.asStateFlow()

    init {
        scope.launch {
            store.sources.collect { list -> _hasEnabledSources.value = anyEnabled(list) }
        }
    }

    /**
     * 导入一份脚本。
     *
     * 导入时立刻试跑一次：能 `inited` 才算成功。失败也**留在列表里**（带错误），
     * 因为用户可能只是当下网络不通，过一会儿点「重试」就能用；悄悄丢掉只会让人以为没导入。
     */
    suspend fun importSource(raw: String, sourceUrl: String? = null): LxImportResult {
        val code = try {
            LxSourceParser.normalize(raw).also { LxSourceParser.validate(it) }
        } catch (error: LxSourceException) {
            return LxImportResult(null, error.message)
        }
        val source = LxSourceParser.header(code).copy(
            sourceUrl = sourceUrl,
            importedAt = System.currentTimeMillis(),
        )
        store.add(source)

        val loaded = runCatching { runtime.load(source) }
        val platforms = loaded.getOrNull()?.platforms.orEmpty()
        val error = loaded.exceptionOrNull()?.message
        store.markLoaded(source.id, platforms, error)
        val saved = source.copy(platforms = platforms, lastError = error)
        return if (platforms.isEmpty()) {
            LxImportResult(saved, "音源「${saved.name}」加载失败：${error ?: "没有声明可用的平台"}")
        } else {
            LxImportResult(saved, null)
        }
    }

    companion object {
        /**
         * 「装没装音源」的判定：**导入 ≠ 可用**。
         *
         * 导入后关掉的那份不该让洛雪在界面上出现——它取不到地址，摆出来只会让人以为坏了。
         * 这条单独拿出来，是因为它同时决定歌单墙、推荐页、搜索来源、账户行四处，
         * 哪天要改成「导入即显示」，只改这一处。
         */
        internal fun anyEnabled(sources: List<LxSource>): Boolean = sources.any { it.enabled }
    }

    /** 重试一份已经导入的音源（设置页的「重试」）。 */
    suspend fun retry(id: String): LxImportResult {
        val source = store.all().firstOrNull { it.id == id }
            ?: return LxImportResult(null, "这条音源已经不在了")
        val loaded = runCatching { runtime.load(source) }
        val platforms = loaded.getOrNull()?.platforms.orEmpty()
        val error = loaded.exceptionOrNull()?.message
        store.markLoaded(id, platforms, error)
        return if (platforms.isEmpty()) {
            LxImportResult(source.copy(platforms = platforms, lastError = error), error ?: "没有声明可用的平台")
        } else {
            LxImportResult(source.copy(platforms = platforms, lastError = null), null)
        }
    }

    suspend fun remove(id: String) {
        store.remove(id)
        // 删掉的正好是当前加载的那份时，把环境关掉：下一次取地址会重新建页。
        runtime.close()
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = store.setEnabled(id, enabled)

    /**
     * 向已启用的音源要播放地址；都不行就返回 null（调用方回退到内置接口并给出自己的提示）。
     *
     * 失败会写回 `lastError`，设置页那一行因此能看到「这个音源最近一次为什么没成」——
     * 否则用户只会看到「播放失败」，不知道该去关哪个。
     */
    suspend fun resolveMusicUrl(
        platform: String,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        quality: String,
    ): String? {
        val candidates = store.all().filter { it.enabled }
        if (candidates.isEmpty()) return null
        var lastError: String? = null
        candidates.forEach { source ->
            if (source.platforms.isNotEmpty() && platform !in source.platforms) return@forEach
            val result = runCatching {
                runtime.musicUrl(
                    source = source,
                    platform = platform,
                    mediaId = mediaId,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    quality = quality,
                )
            }
            result.getOrNull()?.let { url ->
                if (source.lastError != null) store.markLoaded(source.id, source.platforms, null)
                return url
            }
            lastError = result.exceptionOrNull()?.message
            store.markLoaded(source.id, source.platforms, lastError)
        }
        return null
    }
}

/** 导入 / 重试的结果：成功给音源，失败给一句能直接显示的原因。 */
data class LxImportResult(
    val source: LxSource?,
    val error: String?,
) {
    val ok: Boolean get() = error == null
}
