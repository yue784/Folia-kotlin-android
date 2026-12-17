package dev.folia.data.analysis

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.folia.data.online.EncryptedAudioCache
import java.io.File

/**
 * 重型分离（SCNet）的执行体。
 *
 * 与轻量分析 Worker 的三点不同：
 *  1. **模型按需加载、用完释放**。ONNX session 常驻会吃掉约 40 MB 的 float32 权重，
 *     而它一天可能只被用几分钟——没有理由让它一直占着。
 *  2. **单曲几分钟**。设备被系统判定为「空闲」时最容易跑完，所以约束里加了
 *     `requiresBatteryNotLow`，但**不要求充电**——否则绝大多数用户永远跑不到。
 *  3. **失败只重试一次**。一次推理已经是分钟级，重试三次等于白烧十几分钟电量；
 *     真解不了的（文件截断、编码异常）再试也是一样的结果。
 *
 * 节拍不再挂在这条链里（v4 起由 [BeatAnalysisWorker] 独立负责）：两者耗时、门槛、
 * 输入来源都不一样，混在一起会让「没连 Wi-Fi 就没有拍点」。
 */
class HeavyAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getString(KEY_TRACK_ID) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME)
        val uri = inputData.getString(KEY_URI)
        if (fileName == null && uri == null) return Result.failure()

        val context = applicationContext
        val decoder = AudioPcmDecoder(File(context.cacheDir, LightweightAnalysisWorker.TEMP_DIR))
        decoder.purgeTemp()

        val runner = HeavyAnalysisRunner(
            context = context,
            cache = EncryptedAudioCache(context),
            repository = RoomAudioFeatureRepository(FoliaFeatureDatabase.get(context).profiles()),
            decoder = decoder,
            separator = ScnetSeparator(context.assets),
        )
        val meta = dev.folia.domain.analysis.TrackMeta(
            trackId = trackId,
            title = inputData.getString(KEY_TITLE) ?: "",
            artist = inputData.getString(KEY_ARTIST) ?: "",
            album = inputData.getString(KEY_ALBUM) ?: "",
            durationMs = inputData.getLong(KEY_DURATION_MS, 0L),
        )

        return try {
            when (val outcome = runner.analyze(trackId, fileName, uri, meta)) {
                is HeavyAnalysisRunner.Outcome.Done -> Result.success()
                // 不需要跑：已完成、文件没了、或没抢到。都不是「失败」。
                HeavyAnalysisRunner.Outcome.Skipped -> Result.success()
                is HeavyAnalysisRunner.Outcome.Failed ->
                    if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
            }
        } finally {
            // 无论成功失败都要放掉 session：权重 + 中间张量不该跟着进程漂。
            runCatching { runner.close() }
            runCatching { decoder.purgeTemp() }        }
    }

    companion object {
        const val KEY_TRACK_ID = "trackId"
        const val KEY_FILE_NAME = "fileName"
        const val KEY_URI = "uri"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_DURATION_MS = "durationMs"

        private const val MAX_ATTEMPTS = 2
    }
}
