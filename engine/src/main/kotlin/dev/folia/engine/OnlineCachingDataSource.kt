package dev.folia.engine

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import dev.folia.domain.crypto.CtrCipher
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.OnlineAudioResolver
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.ResolvedAudio
import java.io.IOException
import javax.crypto.Cipher

/**
 * 在线曲目的数据源工厂：把「队列里的占位 uri」解析成「本地密文 / 远端 http」，
 * 并在读本地密文时顺手解密。
 *
 * 之前这里用的是 media3 的 `ResolvingDataSource`，只能改写 uri，没法换数据源类型；
 * 现在缓存是密文，需要一个能插解密层的实现，所以换成自定义 [DataSource]。
 *
 * 三种输入：
 *  - `folia-online://...`：队列占位符 → 问 [OnlineAudioResolver] 要地址；
 *    resolver 命中缓存时会给一个 `file://....fca`，否则给平台 http 地址。
 *  - `file://....fca`：本地密文 → [DecryptingFileDataSource]。
 *  - 其余（本地曲库的 `content://`、`file://`，或直链 http）：原样交给上游。
 */
@UnstableApi
class OnlineCachingDataSourceFactory(
    private val upstream: DataSource.Factory,
    private val resolver: OnlineAudioResolver,
    private val cache: OnlineAudioCache?,
) : DataSource.Factory {

    override fun createDataSource(): DataSource =
        OnlineCachingDataSource(upstream.createDataSource(), resolver, cache)
}

@UnstableApi
private class OnlineCachingDataSource(
    private val upstream: DataSource,
    private val resolver: OnlineAudioResolver,
    private val cache: OnlineAudioCache?,
) : DataSource {

    private val listeners = mutableListOf<TransferListener>()
    private var delegate: DataSource? = null
    private var boundTarget: DataSource? = null
    private var currentUri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        val resolved = if (dataSpec.uri.scheme == OnlineTrackUri.SCHEME) {
            // null = 取流失败（会员 / 版权 / 地址过期）：抛出去让 ExoPlayer 走 onPlayerError，
            // 由播放器统一「跳下一首」，而不是卡在这一首上无限重试。
            resolver.resolve(dataSpec.uri.toString())
                ?: throw IOException("在线取流失败：${dataSpec.uri}")
        } else {
            // 直接给出的 http(s) 地址没有附带凭据，按无头请求处理。
            ResolvedAudio(dataSpec.uri.toString())
        }
        val uri = Uri.parse(resolved.url)
        currentUri = uri
        // 自建服务（飞牛）的串流要 Cookie 才认：头必须跟着这一跳走，
        // 否则 ExoPlayer 拿到的是一个 401 的直链。
        val spec = if (resolved.headers.isEmpty()) {
            dataSpec.withUri(uri)
        } else {
            dataSpec.withUri(uri).withRequestHeaders(resolved.headers)
        }

        val target = if (cache != null && uri.scheme == "file") {
            val (file, key) = openCached(uri)
            if (file != null && key != null) DecryptingFileDataSource(key.key, key.iv) else FileDataSource()
        } else {
            upstream
        }
        // 同一个实例只挂一次监听：seek 会反复 open，重复挂会让传输统计翻倍。
        if (target !== boundTarget) {
            listeners.forEach(target::addTransferListener)
            boundTarget = target
        }
        delegate = target
        // 本地密文：FileDataSource 只负责读字节，偏移由我们的解密层处理。
        return target.open(spec)
    }

    private fun openCached(uri: Uri): Pair<java.io.File?, dev.folia.domain.repository.AudioKey?> {
        val name = uri.lastPathSegment ?: return null to null
        if (!name.endsWith(CACHE_EXTENSION)) return null to null
        val file = cache?.cachedFile(name) ?: return null to null
        val key = cache.cipherFor(name) ?: return null to null
        return file to key
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = currentUri

    override fun close() {
        try {
            delegate?.close()
        } finally {
            delegate = null
        }
    }
}

/** 与 `EncryptedAudioCache.EXTENSION` 保持一致；engine 不依赖 data，所以在这里复述。 */
private const val CACHE_EXTENSION = ".fca"

/**
 * 读一个 AES-256-CTR 加密的文件，向上游暴露明文。
 *
 * 支持任意位置 open：ExoPlayer 拖进度时给的是 `DataSpec.position`，
 * [CtrCipher.decryptor] 会把计数器直接跳到对应块，不需要从头解。
 */
@UnstableApi
private class DecryptingFileDataSource(
    private val key: ByteArray,
    private val iv: ByteArray,
) : DataSource {

    private val file = FileDataSource()
    private val listeners = mutableListOf<TransferListener>()
    private var cipher: Cipher? = null
    private var uri: Uri? = null
    private var scratch = ByteArray(SCRATCH_INITIAL)

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        file.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val length = file.open(dataSpec)
        cipher = CtrCipher.decryptor(key, iv, dataSpec.position)
        uri = dataSpec.uri
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val active = cipher ?: return C.RESULT_END_OF_INPUT
        if (scratch.size < length) scratch = ByteArray(length)
        val read = file.read(scratch, 0, length)
        if (read == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT
        // CTR 是流式的：读取 n 字节必然产出 n 字节明文（无 padding，不会返回 null）。
        val plain = active.update(scratch, 0, read) ?: return 0
        System.arraycopy(plain, 0, buffer, offset, plain.size)
        return plain.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        cipher = null
        file.close()
    }

    private companion object {
        const val SCRATCH_INITIAL = 64 * 1024
    }
}
