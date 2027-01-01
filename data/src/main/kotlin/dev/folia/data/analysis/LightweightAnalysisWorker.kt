package dev.folia.data.analysis

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.TrackMeta
import java.io.File

/**
 * 轻量分析的执行体：醒来 → 解密缓存或直接读本地 URI → 解码 → 分析 → 入库 → 退出。
 *
 * 为什么不用 `@HiltWorker`：那需要额外引入 `androidx.hilt:hilt-work` 并让
 * `Application` 实现 `Configuration.Provider`、替换默认 WorkerFactory —— 为
 * 「拿三个对象」付出的改造成本比收益大。这里直接在 Worker 里按 Context 组装：
 *  - 数据库走 [FoliaFeatureDatabase.get]，与 Hilt 注入的是**同一个实例**
 *    （见那边的单例说明），不会出现两个 Room 抢写锁；
 *  - 缓存实例是新建的，但它只是「读密文 + 取密钥」的薄壳，内部状态（在飞下载、
 *    信号量）与分析无关，重复实例没有副作用。
 *
 * 失败语义：
 *  - 第一次失败 → `retry()`，等退避后再试（多半是文件刚落盘、解码器偶发占用）；
 *  - 重试用尽 → `failure()`，不无限重试。轻量层失败只是「没有 BPM 兜底」，
 *    不该占着调度队列。
 */
class LightweightAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getString(KEY_TRACK_ID) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME)
        val uri = inputData.getString(KEY_URI)
        if (fileName == null && uri == null) return Result.failure()

        val context = applicationContext
        val decoder = AudioPcmDecoder(File(context.cacheDir, TEMP_DIR))
        // 上一个进程被杀时可能留下明文：先清干净再开始，避免磁盘上堆积可播放的音频。
        decoder.purgeTemp()

        val repository = RoomAudioFeatureRepository(FoliaFeatureDatabase.get(context).profiles())
        val runner = LightweightAnalysisRunner(
            cache = EncryptedAudioCache(context),
            repository = repository,
            decoder = decoder,
        )

        // 启动扫描会把整批缓存都投一遍，已完成/已失败的要在这里直接跳出，
        // 否则每次启动都要把几百首歌重新解码一遍。
        val localUri = uri?.let { Uri.parse(it) }
        if (runner.needsSections(trackId)) {
            val ok = when {
                fileName != null -> runner.analyzeSections(trackId, fileName)
                localUri != null -> runner.analyzeSectionsUri(context, trackId, localUri)
                else -> false
            }
            if (ok) return Result.success()
        }
        if (!runner.needsAnalysis(trackId)) return Result.success()

        val meta = TrackMeta(
            trackId = trackId,
            title = inputData.getString(KEY_TITLE).orEmpty(),
            artist = inputData.getString(KEY_ARTIST).orEmpty(),
            album = inputData.getString(KEY_ALBUM).orEmpty(),
            durationMs = inputData.getLong(KEY_DURATION_MS, 0L),
        )
        val analysis = when {
            fileName != null -> runner.analyze(trackId, fileName)
            localUri != null -> runner.analyzeUri(context, trackId, localUri, meta)
            else -> null
        }
        if (analysis != null) return Result.success()

        // 重试用尽仍失败：把 DSP 段标成 FAILED，扫描就不会再投这一首。
        // 不标的话它永远停在 PENDING，每次启动都要重来 3 次。
        if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
            repository.putDsp(trackId, DspFeatures(status = AnalysisStatus.FAILED))
            return Result.failure()
        }
        return Result.retry()
    }

    companion object {
        const val KEY_TRACK_ID = "trackId"
        const val KEY_FILE_NAME = "fileName"
        const val KEY_URI = "uri"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_DURATION_MS = "durationMs"

        /** 明文临时文件目录（`cacheDir` 下，系统可回收）。 */
        const val TEMP_DIR = "analysis-tmp"

        /** 含首次在内最多跑 3 次：再失败基本是「这个文件根本解不了」，重试无意义。 */
        private const val MAX_ATTEMPTS = 3
    }
}
