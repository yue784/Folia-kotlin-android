package dev.folia.data.analysis

import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.HeavyFeatures
import dev.folia.domain.analysis.Resampler
import dev.folia.domain.analysis.StemFeatureExtractor
import dev.folia.domain.analysis.StemFeatureMerger
import dev.folia.domain.analysis.Stft
import dev.folia.domain.analysis.TrackMeta
import dev.folia.domain.repository.AudioKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 重型分离的完整流程：解密 → 解码 → 重采样 → 分段推理 → 提特征 → 合并 → 入库。
 *
 * 与轻量分析的分工：轻量层给「兜底」（BPM / 拍点 / VAD），这一层给「精确鼓点」。
 * 所以这里产出的只有三样东西（鼓点、人声能量、贝斯活跃），**不留任何音频**——
 * 4 条音轨的 WAV 一旦落盘，隐私与存储都会失控，而我们根本用不到它们。
 *
 * 分段参数照抄官方 `demix()`：段长 11 秒、步进 2.75 秒。重叠 8.25 秒听起来很浪费，
 * 但这是模型训练时的一致条件，改成无重叠会在每段边界产生假鼓点（详见合并逻辑）。
 *
 * 内存是这里最现实的约束：
 *  - 整曲 PCM（单声道 float）—— 3 分钟约 32 MB；
 *  - 输入张量 —— 15.6 MB；
 *  - 输出张量 —— 62 MB。
 * 后两者复用同一块缓冲，峰值约 110 MB。低端机仍然吃紧，所以：
 *  1. 只解单声道（右声道在 STFT 里复用左声道，省一半 FFT）；
 *  2. 输出缓冲在循环里复用，不每段新分配。
 */
class HeavyAnalysisRunner(
    private val context: android.content.Context,
    private val cache: EncryptedAudioCache,
    private val repository: AudioFeatureRepository,
    private val decoder: AudioPcmDecoder,
    private val separator: ScnetSeparator,
) {

    /** 释放 ORT session（Worker 结束时调用）。 */
    fun close() {
        runCatching { separator.close() }
    }

    /** 分析结果的三态：跑完了 / 不需要跑 / 失败（带原因，Worker 据此决定重试）。 */
    sealed interface Outcome {
        data class Done(val drumHits: Int, val segments: Int) : Outcome
        data object Skipped : Outcome
        data class Failed(val reason: String) : Outcome
    }

    suspend fun analyze(
        trackId: String,
        fileName: String? = null,
        uri: String? = null,
        meta: TrackMeta = TrackMeta(trackId, "", "", "", 0L),
    ): Outcome = withContext(Dispatchers.Default) {
        val encrypted: File?
        val key: AudioKey?
        val localUri: android.net.Uri?
        when {
            fileName != null -> {
                encrypted = cache.cachedFile(fileName) ?: return@withContext Outcome.Skipped
                key = cache.cipherFor(fileName) ?: return@withContext Outcome.Skipped
                localUri = null
            }
            uri != null -> {
                // 在线占位地址不是可解码的音频文件；只有已落盘的加密缓存（fileName）能分析。
                if (uri.startsWith("folia-online://")) {
                    android.util.Log.w("FoliaHeavy", "跳过在线占位 uri：$trackId")
                    return@withContext Outcome.Skipped
                }
                encrypted = null
                key = null
                localUri = android.net.Uri.parse(uri)
            }
            else -> return@withContext Outcome.Skipped
        }

        // 没有骨架行时先建一条：`claimHeavy` 是 `UPDATE ... WHERE heavyStatus IN ('PENDING','FAILED')`，
        // 没有行就更新 0 行。重型任务与轻量任务是并发投递的，谁先跑不确定——
        // 以前遇到「重型先跑」就直接 Skipped，这首要等下次冷启动扫描才会被重新安排。
        val profile = repository.get(trackId) ?: repository.ensure(meta)
        if (profile.heavy.status == AnalysisStatus.COMPLETED) return@withContext Outcome.Skipped

        // 抢占：两个 Worker 同时醒来时只有一个真正开跑，避免同一首被并行算两遍。
        if (!repository.claimHeavy(trackId)) return@withContext Outcome.Skipped

        val attempts = profile.heavy.attempts + 1
        // 推理缓冲（输入 15MB + 输出 62MB）+ 整轨 PCM 约需 110MB 以上连续堆；
        // 可用堆不够时直接落一条可读的失败，不要再走到 FloatArray 分配处把进程拖进 OOM。
        if (!hasEnoughHeap()) {
            return@withContext fail(
                trackId,
                attempts,
                "可用内存不足（${availableHeapBytes() / (1024 * 1024)} MB），跳过鼓点分析",
            )
        }
        try {
            val decoded = if (encrypted != null && key != null) {
                decodeAll(encrypted, key)
            } else {
                decoder.decodeAllUri(context, localUri!!)
            }
            if (decoded == null) {
                return@withContext fail(trackId, attempts, "解码失败或音频为空")
            }

            val (pcm, sourceRate) = decoded

            // 模型固定 44.1 kHz；48k 源不重采样会让时间轴整体错位 8.8%。
            val samples = if (sourceRate == MODEL_SAMPLE_RATE) {
                pcm
            } else {
                Resampler.resample(pcm, sourceRate, MODEL_SAMPLE_RATE)
            }
            if (samples.size < ScnetSeparator.SEGMENT_SAMPLES / 4) {
                return@withContext fail(trackId, attempts, "音频过短：${samples.size} 样本")
            }

            val placements = runSegments(samples)
            if (placements.isEmpty()) {
                return@withContext fail(trackId, attempts, "所有分段推理均失败")
            }

            val durationMs = samples.size * 1000L / MODEL_SAMPLE_RATE
            val merged = StemFeatureMerger().merge(
                placements.map { StemFeatureMerger.Placement(it.startSample, it.segment) },
                durationMs,
            )

            repository.putHeavy(
                trackId,
                HeavyFeatures(
                    status = AnalysisStatus.COMPLETED,
                    drumHits = merged.drumHits,
                    vocalEnergyCurve = merged.vocalEnergyCurve,
                    bassActive = merged.bassActive,
                    attempts = attempts,
                    lastError = "",
                ),
            )
            android.util.Log.i("FoliaHeavy", "重型完成 $trackId：${merged.drumHits.size} 鼓点 / ${placements.size} 段")
            Outcome.Done(drumHits = merged.drumHits.size, segments = placements.size)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 被取消（超时、用户清缓存、系统回收任务）：退回 PENDING，下次还能重来。
            // 必须用 NonCancellable：此时协程已是取消态，直接调 Room 的挂起方法会立刻再抛
            // CancellationException，写库根本没发生——条目就永久卡在 PROCESSING，再也抢不到。
            withContext(NonCancellable) {
                runCatching {
                    repository.putHeavy(
                        trackId,
                        HeavyFeatures(status = AnalysisStatus.PENDING, attempts = attempts, lastError = "cancelled"),
                    )
                }
            }
            throw e
        } catch (e: OutOfMemoryError) {
            // 输出张量 62 MB + 中间态，低内存机器上可能直接 OOM。把「崩进程」降级成一次失败记录，
            // 否则 Worker 既不重试也不留原因，鼓点永远是空的。
            fail(trackId, attempts, "内存不足：${e.message ?: "OutOfMemoryError"}")
        } catch (e: Exception) {
            fail(trackId, attempts, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun fail(trackId: String, attempts: Int, reason: String): Outcome {
        android.util.Log.w("FoliaHeavy", "重型失败 $trackId：$reason")
        repository.putHeavy(
            trackId,
            HeavyFeatures(
                status = AnalysisStatus.FAILED,
                attempts = attempts,
                lastError = reason.take(200),
            ),
        )
        return Outcome.Failed(reason)
    }

    /**
     * 把整首歌解码成一条单声道 PCM。
     *
     * 用可增长的缓冲而不是「先收集 List<FloatArray> 再拼接」：后者在最后那一步
     * 会同时持有两份完整 PCM（约 64 MB），正是最容易被系统 kill 的时刻。
     */
    private suspend fun decodeAll(encrypted: File, key: dev.folia.domain.repository.AudioKey): Pair<FloatArray, Int>? {
        var buffer = FloatArray(INITIAL_CAPACITY)
        var size = 0
        var rate = MODEL_SAMPLE_RATE

        val completed = runCatching {
            decoder.decode(encrypted, key) { samples, count, sampleRate ->
                coroutineContext.ensureActive()
                rate = sampleRate
                if (size + count > buffer.size) {
                    var capacity = buffer.size
                    while (capacity < size + count) capacity *= 2
                    buffer = buffer.copyOf(capacity)
                }
                samples.copyInto(buffer, size, 0, count)
                size += count
            }
        }.isSuccess

        if (!completed || size == 0) return null
        return buffer to rate
    }

    private class Placed(val startSample: Long, val segment: StemFeatureExtractor.Segment)

    /**
     * 逐段推理。
     *
     * 段起点按 2.75 秒步进，最后一段不足 11 秒时补零——补零而不是缩短段长，
     * 是因为模型的输入形状是静态的，长度必须是 476 帧。
     */
    private suspend fun runSegments(samples: FloatArray): List<Placed> {
        val stft = Stft(ScnetSeparator.N_FFT, ScnetSeparator.HOP)
        val extractor = StemFeatureExtractor(
            sampleRate = MODEL_SAMPLE_RATE,
            nFft = ScnetSeparator.N_FFT,
            hop = ScnetSeparator.HOP,
            frames = ScnetSeparator.FRAMES,
        )
        val segment = FloatArray(ScnetSeparator.SEGMENT_SAMPLES)
        // 输入 / 输出缓冲在循环外分配一次：每段新建会是 77 MB × 段数 的 GC 压力。
        val mixSpec = FloatArray(ScnetSeparator.INPUT_SIZE)
        val stems = FloatArray(ScnetSeparator.OUTPUT_SIZE)

        val out = ArrayList<Placed>(samples.size / ScnetSeparator.HOP_SAMPLES + 1)
        var start = 0
        while (start < samples.size) {
            coroutineContext.ensureActive()

            val available = minOf(ScnetSeparator.SEGMENT_SAMPLES, samples.size - start)
            samples.copyInto(segment, 0, start, start + available)
            if (available < segment.size) {
                // 尾部补零：不足一段时让模型看到「静音延续」，而不是压缩时间轴。
                java.util.Arrays.fill(segment, available, segment.size, 0f)
            }

            // 单声道源：左右传同一个数组，STFT 内部会只算一次 FFT。
            stft.analyze(segment, segment, ScnetSeparator.FRAMES, mixSpec)

            if (separator.separate(mixSpec, stems)) {
                out.add(Placed(start.toLong(), extractor.extract(stems)))
            }
            // 单段失败（内存不足 / 图执行异常）跳过，不中断整首：
            // 少几个鼓点比整首没有特征好。

            start += ScnetSeparator.HOP_SAMPLES
        }
        return out
    }

    companion object {
        const val MODEL_SAMPLE_RATE = 44100

        /** 2 分钟 @44.1k ≈ 21 MB；多数歌一次分配就够，避免频繁扩容。 */
        const val INITIAL_CAPACITY = 44100 * 120

        /** 一次分离要同时持有 PCM、输入谱、输出谱，低于这个可用量就别开跑。 */
        private const val MIN_FREE_HEAP_BYTES = 144L * 1024L * 1024L

        /** 当前 Java 堆里还能分配多少（近似值，足够做「要不要开跑」的判断）。 */
        fun availableHeapBytes(): Long {
            val runtime = Runtime.getRuntime()
            return runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        }

        fun hasEnoughHeap(): Boolean = availableHeapBytes() >= MIN_FREE_HEAP_BYTES
    }
}
