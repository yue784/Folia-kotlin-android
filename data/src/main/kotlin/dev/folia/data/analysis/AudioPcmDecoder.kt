package dev.folia.data.analysis

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.folia.domain.crypto.CtrCipher
import dev.folia.domain.repository.AudioKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * 把缓存的**密文** `.fca` 解成单声道 PCM 浮点样本，流式喂给分析器。
 *
 * 三步，缺一不可：
 *  1. **解密**：`.fca` 是 AES-256-CTR 密文，`MediaExtractor` 直接读会当成垃圾。
 *     CTR 允许从任意位置起解，但这里从头解一遍即可。
 *  2. **解码**：解密得到的是原始容器字节（mp3 / flac / aac …），还要过
 *     `MediaExtractor` + `MediaCodec` 才能拿到 PCM。这一步不能省——分析器要的是波形。
 *  3. **单声道化**：分析只关心节奏与能量，立体声没有额外信息，取各声道均值即可。
 *
 * 明文只以**临时文件**形式存在，且只活在这次解码期间：函数返回或异常时都会删掉。
 * 不把明文常驻成「分析用的中间产物」，是因为那等于在磁盘上留一份可直接播放的音频，
 * 把加密缓存的意义抵消掉了。
 */
class AudioPcmDecoder(
    private val tempDir: File,
) {

    /** 解码出来的音频基本信息，用于校验与日志。 */
    data class Info(
        val sampleRate: Int,
        val channels: Int,
        val estimatedDurationMs: Long,
    )

    /**
     * @param encrypted 缓存的密文文件（`cachedFile` 的返回值）。
     * @param key 该文件的 AES-256 密钥与 IV（`cipherFor` 的返回值）。
     * @param onSamples 每解出一块 PCM 就回调一次：单声道样本、有效长度（可小于数组长度）、
     *   以及当前流的采样率。采样率随块一起给，是因为分析器要按它算帧长，
     *   而它在解码开始前并不知道容器里是 44.1k 还是 48k。回调是挂起函数，
     *   分析器可以就地消费，整个流程不会把整首歌驻留在内存里。
     */
    suspend fun decode(
        encrypted: File,
        key: AudioKey,
        onSamples: suspend (samples: FloatArray, count: Int, sampleRate: Int) -> Unit,
    ): Info = withContext(Dispatchers.IO) {
        if (!tempDir.exists() && !tempDir.mkdirs()) {
            error("无法创建分析临时目录：${tempDir.absolutePath}")
        }
        val plain = File(tempDir, "${encrypted.name}.plain")
        try {
            decryptTo(encrypted, key, plain)
            decodeContainer({ MediaExtractor().apply { setDataSource(plain.absolutePath) } }, onSamples)
        } finally {
            // 明文用完即删。即使这里删失败（例如被别的进程占用），
            // 下次启动时 [purgeTemp] 还会再兜一次底。
            runCatching { plain.delete() }
        }
    }

    /** 清掉上一次进程被杀时留下的明文临时文件。 */
    fun purgeTemp() {
        runCatching {
            tempDir.listFiles()?.forEach { if (it.isFile) it.delete() }
        }
    }

    private suspend fun decryptTo(source: File, key: AudioKey, target: File) {
        val cipher = CtrCipher.decryptor(key.key, key.iv, position = 0)
        source.inputStream().use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val out = cipher.update(buffer, 0, read) ?: continue
                    if (out.isNotEmpty()) output.write(out)
                }
                cipher.doFinal()?.let { if (it.isNotEmpty()) output.write(it) }
            }
        }
    }

    /**
     * 直接解码一个本地/在线 URI（content:// 或 file://），不经过加密缓存。
     *
     * 本地曲目从来不会进 `EncryptedAudioCache`，但节拍分析必须能读到它的波形；
     * `MediaExtractor.setDataSource(context, uri, null)` 由系统 Provider 打开，
     * 权限沿用播放已经拿到的读媒体权限，不需要额外申请。
     */
    suspend fun decodeUri(
        context: android.content.Context,
        uri: android.net.Uri,
        onSamples: suspend (samples: FloatArray, count: Int, sampleRate: Int) -> Unit,
    ): Info = withContext(Dispatchers.IO) {
        decodeContainer({ MediaExtractor().apply { setDataSource(context, uri, null) } }, onSamples)
    }

    /**
     * 把整首歌解成一条单声道 PCM（[decode] 的「全量」版本）。
     *
     * 用可增长的缓冲而不是「先收集 List<FloatArray> 再拼接」：后者在最后一步
     * 会同时持有两份完整 PCM（约 64 MB），正是最容易被系统 kill 的时刻。
     *
     * @param maxSamples 硬上限：超过就放弃（返回 null）。调用方用时长做前置判断，
     *   这里是防止「容器里的时长标错」时仍然把内存吃爆。
     */
    suspend fun decodeAll(
        encrypted: File,
        key: AudioKey,
        maxSamples: Int = Int.MAX_VALUE,
    ): Pair<FloatArray, Int>? = collectSamples(maxSamples) { sink -> decode(encrypted, key, sink) }

    /** [decodeUri] 的全量版本，同上。 */
    suspend fun decodeAllUri(
        context: android.content.Context,
        uri: android.net.Uri,
        maxSamples: Int = Int.MAX_VALUE,
    ): Pair<FloatArray, Int>? = collectSamples(maxSamples) { sink -> decodeUri(context, uri, sink) }

    /** 把流式回调收成一条 PCM：首块确定采样率，后续按需扩容。 */
    private suspend fun collectSamples(
        maxSamples: Int,
        decode: suspend (sink: suspend (FloatArray, Int, Int) -> Unit) -> Unit,
    ): Pair<FloatArray, Int>? {
        var buffer = FloatArray(INITIAL_CAPACITY)
        var size = 0
        var rate = 0
        // 不能用 runCatching：它会连 CancellationException 一起吞掉，
        // 于是「超时/取消」变成了「返回 null」，上层以为只是没解出数据，
        // 队列继续往下跑——真正该做的中断永远生效不了。这里显式区分。
        val ok = try {
            decode { samples, count, sampleRate ->
                rate = sampleRate
                if (size.toLong() + count > maxSamples.toLong()) {
                    throw java.io.IOException("解码样本数超过上限 $maxSamples")
                }
                if (size + count > buffer.size) {
                    // 1.5 倍扩容，而不是 2 倍：一首 6 分钟 48 kHz 的曲子约 17 M 样本，
                    // 2 倍增长会把缓冲推到 84 M（336 MB），叠上随后那次 copyOf 的精确副本，
                    // 峰值就顶到了整机堆上限——表现是 OOM（Error，不是 Exception），
                    // 上面那层 catch(Exception) 拦不住，整条分析协程直接死掉。
                    var capacity = buffer.size
                    while (capacity < size + count) {
                        capacity += (capacity + 1) / 2
                    }
                    buffer = buffer.copyOf(capacity)
                }
                samples.copyInto(buffer, size, 0, count)
                size += count
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            // 把「崩进程」降级成「这首失败」：至少队列还能往下走，用户能看到原因。
            throw java.io.IOException(
                "内存不足：已缓存 ${size / 1024 / 1024} M 样本，无法继续扩容",
                e,
            )
        } catch (e: java.io.IOException) {
            // 解码停滞 / 超上限 / 内存不足：都是「这首为什么没算出来」的答案，
            // 不能吞成 null，否则设置页只剩一句「解码失败」，没有可查的线索。
            throw e
        } catch (e: Exception) {
            false
        }
        if (!ok || size == 0) return null
        // 容量刚好吻合（4 分钟以上基本都会走到）时直接交出去，避免再复制一份几十 MB。
        return (if (size == buffer.size) buffer else buffer.copyOf(size)) to rate
    }

    private suspend fun decodeContainer(
        openExtractor: () -> MediaExtractor,
        onSamples: suspend (samples: FloatArray, count: Int, sampleRate: Int) -> Unit,
    ): Info {
        val extractor = openExtractor()
        var codec: MediaCodec? = null
        try {
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: error("缓存文件里没有音频轨")

            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("音频轨缺少 MIME")
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcmFloat = false

            // 停滞看门狗：dequeue 本身有 10 ms 超时，正常情况下每一轮都会「喂进一块」或
            // 「吐出一块」。若连续很久两头都没动静，说明 codec 卡在了某个内部状态
            // （常见于文件尾被截断、容器元数据与真实码流不符、某些厂商解码器对特定
            // AAC/FLAC 帧的死锁）。没有这道检查，`while (!outputDone)` 会永远空转：
            // 消费者协程拿不到返回值，`running` 永远为 true，整个分析队列就此停摆，
            // 而且**不报错**——用户看到的就是「一直 0/6 不动」。
            var lastProgressAt = System.nanoTime()
            var lastProgressCount = 0L

            while (!outputDone) {
                coroutineContext.ensureActive()

                var progressed = false

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val input = codec.getInputBuffer(inIndex) ?: continue
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                            lastProgressCount += size
                        }
                        progressed = true
                    }
                }

                when (val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            .coerceAtLeast(1)
                        pcmFloat = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                            android.media.AudioFormat.ENCODING_PCM_FLOAT
                        progressed = true
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outIndex >= 0) {
                        val output = codec.getOutputBuffer(outIndex)
                        if (output != null && info.size > 0) {
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            val mono = if (pcmFloat) {
                                toMonoFloat(output, channels)
                            } else {
                                toMono16(output, channels)
                            }
                            if (mono.isNotEmpty()) onSamples(mono, mono.size, sampleRate)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        progressed = true
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }

                if (progressed) {
                    lastProgressAt = System.nanoTime()
                } else if (System.nanoTime() - lastProgressAt > STALL_TIMEOUT_NS) {
                    throw java.io.IOException(
                        "解码停滞：${STALL_TIMEOUT_NS / 1_000_000_000}s 内无任何输入/输出推进" +
                            "（已处理 ${lastProgressCount} 字节，inputDone=$inputDone）",
                    )
                }
            }

            return Info(
                sampleRate = sampleRate,
                channels = channels,
                estimatedDurationMs = if (durationUs > 0) durationUs / 1000 else 0L,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun toMono16(buffer: java.nio.ByteBuffer, channels: Int): FloatArray {
        val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        val frames = shorts.remaining() / channels
        if (frames <= 0) return FloatArray(0)
        val out = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += shorts.get() / 32768f
            }
            out[frame] = sum / channels
        }
        return out
    }

    private fun toMonoFloat(buffer: java.nio.ByteBuffer, channels: Int): FloatArray {
        val floats = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val frames = floats.remaining() / channels
        if (frames <= 0) return FloatArray(0)
        val out = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += floats.get()
            }
            out[frame] = sum / channels
        }
        return out
    }

    private companion object {
        /** 10 ms：够长，不至于空转；够短，EOS 时不会白等一秒。 */
        const val TIMEOUT_US = 10_000L

        /** 15 s 无任何推进判定为解码停滞，抛错让上层标记失败、队列继续。 */
        const val STALL_TIMEOUT_NS = 15L * 1_000_000_000L

        /** 全量解码的初始容量（约 1 分钟 44.1 kHz 单声道），后续按 2 倍扩容。 */
        const val INITIAL_CAPACITY = 44_100 * 60
    }
}
