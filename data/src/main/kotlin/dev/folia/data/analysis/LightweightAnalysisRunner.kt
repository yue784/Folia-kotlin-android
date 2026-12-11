package dev.folia.data.analysis

import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.LightweightAnalysis
import dev.folia.domain.analysis.LightweightAnalyzer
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
     * @param trackId `StableTrackId` 语义的稳定 id。
     * @param fileName 缓存文件名（`EncryptedAudioCache.fileName` 的产物）。
     * @return 分析结果；文件不存在 / 密钥不可用 / 解码失败时返回 null。
     */
    suspend fun analyze(trackId: String, fileName: String): LightweightAnalysis? {
        // 顺序很重要：cachedFile 已经内含「密钥不可用就当作未命中」的判断，
        // 所以先拿文件再拿密钥，两步都过才说明这份密文真的可解。
        val encrypted = cache.cachedFile(fileName) ?: return null
        val key = cache.cipherFor(fileName) ?: return null

        val existing = repository.get(trackId)
        if (existing == null) {
            // 先建骨架，后面的 putDsp/putVad 才有行可改。
            // 标题元信息此刻拿不到（缓存事件只带 provider/media id）：
            // 刻意留空而不是猜，等 Provider 阶段由 MediaSession 的 metadata 补齐。
            repository.ensure(TrackMeta(trackId = trackId, title = "", artist = "", album = "", durationMs = 0))
        }

        // 采样率要到解码出第一个块才知道，分析器因此懒创建。
        var analyzer: LightweightAnalyzer? = null
        val info = runCatching {
            decoder.decode(encrypted, key) { samples, count, sampleRate ->
                val active = analyzer ?: LightweightAnalyzer(sampleRate).also { analyzer = it }
                active.accept(samples, 0, count)
            }
        }.getOrElse {
            // 解码失败（文件截断、编码不支持、Keystore 换了代际）：保持 PENDING，
            // 下次触发时重试。这里不写 FAILED —— 那是「重试用尽」的语义。
            return null
        }

        val active = analyzer ?: return null
        val durationMs = info.estimatedDurationMs
        val analysis = active.finish(if (durationMs > 0) durationMs else -1L)

        repository.putDsp(trackId, analysis.dsp)
        repository.putVad(trackId, analysis.vad)

        // 骨架里 duration 是 0（缓存事件不带时长），分析完补上：
        // vocalActiveRanges 与 beatGrid 都以「距音频起点的毫秒」为基准，
        // 没有总时长，下游就无法判断区间是否越界。
        if (durationMs > 0 && (existing == null || existing.meta.durationMs <= 0)) {
            val meta = existing?.meta?.copy(durationMs = durationMs)
                ?: TrackMeta(trackId, "", "", "", durationMs)
            repository.ensure(meta)
        }
        return analysis
    }
}
