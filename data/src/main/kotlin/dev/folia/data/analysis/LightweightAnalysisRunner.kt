package dev.folia.data.analysis

import android.content.Context
import android.net.Uri
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.EnergyEnvelopeCollector
import dev.folia.domain.analysis.LightweightAnalysis
import dev.folia.domain.analysis.LightweightAnalyzer
import dev.folia.domain.analysis.SectionAnalyzer
import dev.folia.domain.analysis.TrackMeta

/**
 * 轻量分析的编排：缓存文件 → 解密解码 → BPM/拍点/VAD/LUFS → 入库。
 *
 * 为什么单独拆出来而不是塞进 Worker：
 *  - Worker 只是「什么时候跑」，这段是「怎么跑」；两者分开后，这段可以在
 *    没有 WorkManager 的环境（例如将来的一次性迁移、调试命令）里直接复用；
 *  - 它不依赖任何 Android 调度 API，只依赖缓存读侧与分析器，边界清楚。
 *
 * 失败语义：**不抛异常，返回 null**。轻量分析是「顺带变好」，失败不能让
 * 这首歌变成播不了；下一次缓存或首播会再触发一次。
 */
class LightweightAnalysisRunner(
    private val cache: EncryptedAudioCache,
    private val repository: AudioFeatureRepository,
    private val decoder: AudioPcmDecoder,
) {

    /**
     * 是否还值得为这首跑分析。
     *
     * 只有 `PENDING` 才算「待分析」：`COMPLETED` 已有结果，`FAILED` 说明音频本身
     * 解不了（截断、时长过短、编码不支持），重算只会得到同样答案。
     * 没有这一步，启动扫描每跑一次就会把几百首已完成/已失败的全部重新投递一遍。
     */
    suspend fun needsAnalysis(trackId: String): Boolean {
        val profile = repository.get(trackId) ?: return true
        return when (profile.dsp.status) {
            AnalysisStatus.PENDING -> true
            // 加静音检测之前分析的条目：COMPLETED，但没跑过边界检测。
            // 补跑一次轻量段补齐首尾静音，重型结果保持不动。
            AnalysisStatus.COMPLETED -> !profile.dsp.silenceAnalyzed
            else -> false
        }
    }

    /**
     * 是否需要补算段落（P3）。
     *
     * 只对「轻量段已完成、但段落为空」的曲目返回 true——也就是从旧版本升级上来的存量。
     * 补算走 [analyzeSections]，它**不写 dsp 段**：那条路径会把已有拍网格覆盖成空。
     */
    suspend fun needsSections(trackId: String): Boolean {
        val profile = repository.get(trackId) ?: return false
        return profile.dsp.status == AnalysisStatus.COMPLETED && profile.sections.isEmpty()
    }

    /**
     * 只补算段落（加密缓存）。流式解码一遍，攒能量包络，切段，写 sectionsJson。
     */
    suspend fun analyzeSections(trackId: String, fileName: String): Boolean {
        val encrypted = cache.cachedFile(fileName) ?: return false
        val key = cache.cipherFor(fileName) ?: return false
        return sectionsWith(trackId) { onSamples -> decoder.decode(encrypted, key, onSamples) }
    }

    /** 只补算段落（本地 URI）。 */
    suspend fun analyzeSectionsUri(context: Context, trackId: String, uri: Uri): Boolean =
        sectionsWith(trackId) { onSamples -> decoder.decodeUri(context, uri, onSamples) }

    private suspend fun sectionsWith(
        trackId: String,
        decode: suspend (onSamples: suspend (FloatArray, Int, Int) -> Unit) -> AudioPcmDecoder.Info,
    ): Boolean {
        var envelope: EnergyEnvelopeCollector? = null
        val info = try {
            decode { samples, count, sampleRate ->
                val collector = envelope ?: EnergyEnvelopeCollector(sampleRate).also { envelope = it }
                collector.accept(samples, 0, count)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        }
        val collector = envelope ?: return false
        val sections = SectionAnalyzer.analyze(collector.finish(), totalMs = info.estimatedDurationMs)
        return repository.putSections(trackId, sections)
    }

    /**
     * 分析一首加密缓存曲目。
     *
     * @param trackId `StableTrackId` 语义的稳定 id。
     * @param fileName 缓存文件名（`EncryptedAudioCache.fileName` 的产物）。
     * @return 分析结果；文件不存在 / 密钥不可用 / 解码失败时返回 null。
     */
    suspend fun analyze(trackId: String, fileName: String): LightweightAnalysis? {
        // 顺序很重要：cachedFile 已经内含「密钥不可用就当作未命中」的判断，
        // 所以先拿文件再拿密钥，两步都过才说明这份密文真的可解。
        val encrypted = cache.cachedFile(fileName) ?: return null
        val key = cache.cipherFor(fileName) ?: return null
        return analyzeWith(
            trackId = trackId,
            meta = TrackMeta(trackId = trackId, title = "", artist = "", album = "", durationMs = 0),
        ) { onSamples -> decoder.decode(encrypted, key, onSamples) }
    }

    /** 分析一首本地曲目（content:// 或 file://），不经过加密缓存。 */
    suspend fun analyzeUri(
        context: Context,
        trackId: String,
        uri: Uri,
        meta: TrackMeta? = null,
    ): LightweightAnalysis? = analyzeWith(
        trackId = trackId,
        meta = meta ?: TrackMeta(trackId = trackId, title = "", artist = "", album = "", durationMs = 0),
    ) { onSamples -> decoder.decodeUri(context, uri, onSamples) }

    private suspend fun analyzeWith(
        trackId: String,
        meta: TrackMeta,
        decode: suspend (onSamples: suspend (FloatArray, Int, Int) -> Unit) -> AudioPcmDecoder.Info,
    ): LightweightAnalysis? {
        val existing = repository.get(trackId)
        if (existing == null) {
            // 先建骨架，后面的 putDsp/putVad 才有行可改。
            repository.ensure(meta)
        }

        // 采样率要到解码出第一个块才知道，分析器因此懒创建。
        var analyzer: LightweightAnalyzer? = null
        // 同一遍解码顺手攒段落用的能量包络：每 0.5 s 一个 RMS，内存约 600 个 float。
        var envelope: EnergyEnvelopeCollector? = null
        // 不能用 runCatching 兜一切：它会把 CancellationException 也吞掉，
        // 于是「超时/取消」被当成「解不出数据」，上层会继续往下跑，中断就失效了。
        val info = try {
            decode { samples, count, sampleRate ->
                val active = analyzer ?: LightweightAnalyzer(sampleRate).also { analyzer = it }
                active.accept(samples, 0, count)
                val collector = envelope
                    ?: EnergyEnvelopeCollector(sampleRate).also { envelope = it }
                collector.accept(samples, 0, count)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 解码失败（文件截断、编码不支持、Keystore 换了代际）：保持 PENDING，
            // 下次触发时重试。这里不写 FAILED —— 那是「重试用尽」的语义。
            return null
        }

        val active = analyzer ?: return null
        val durationMs = info.estimatedDurationMs
        val analysis = active.finish(if (durationMs > 0) durationMs else -1L)

        repository.putDsp(trackId, analysis.dsp)
        repository.putVad(trackId, analysis.vad)
        // 段落与 dsp 同源同一遍解码：dsp 已 COMPLETED 的存量曲目由 analyzeSections 单独补。
        envelope?.let {
            val sections = SectionAnalyzer.analyze(it.finish(), totalMs = durationMs)
            if (sections.isNotEmpty()) repository.putSections(trackId, sections)
        }

        // 骨架里 duration 可能为 0（缓存事件不带时长），分析完补上：
        // vocalActiveRanges 与 beatGrid 都以「距音频起点的毫秒」为基准，
        // 没有总时长，下游就无法判断区间是否越界。
        if (durationMs > 0) {
            val base = existing?.meta ?: meta
            if (base.durationMs <= 0) repository.ensure(base.copy(durationMs = durationMs))
        }
        return analysis
    }
}
