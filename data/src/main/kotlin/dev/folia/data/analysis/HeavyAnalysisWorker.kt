package dev.folia.data.analysis

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.folia.data.online.EncryptedAudioCache
import java.io.File

/**
 * 重型分离的执行体。
 *
 * 与轻量分析 Worker 的三点不同：
 *  1. **模型按需加载、用完释放**。ONNX session 常驻会吃掉约 40 MB 的 float32 权重，
 *     而它一天可能只被用几分钟——没有理由让它一直占着。
 *  2. **单曲几分钟**。设备被系统判定为「空闲」时最容易跑完，所以约束里加了
 *     `requiresBatteryNotLow`，但**不要求充电**——否则绝大多数用户永远跑不到。
 *  3. **失败只重试一次**。一次推理已经是分钟级，重试三次等于白烧十几分钟电量；
 *     真解不了的（文件截断、编码异常）再试也是一样的结果。
 */
class HeavyAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getString(KEY_TRACK_ID) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: return Result.failure()

        val context = applicationContext
        val decoder = AudioPcmDecoder(File(context.cacheDir, LightweightAnalysisWorker.TEMP_DIR))
        decoder.purgeTemp()

        val separator = ScnetSeparator(context.assets)
        val runner = HeavyAnalysisRunner(
            cache = EncryptedAudioCache(context),
            repository = RoomAudioFeatureRepository(FoliaFeatureDatabase.get(context).profiles()),
            decoder = decoder,
            separator = separator,
        )

        return try {
            when (val outcome = runner.analyze(trackId, fileName)) {
                is HeavyAnalysisRunner.Outcome.Done -> Result.success()
                // 不需要跑：已完成、文件没了、或没抢到。都不是「失败」。
                HeavyAnalysisRunner.Outcome.Skipped -> Result.success()
                is HeavyAnalysisRunner.Outcome.Failed ->
                    if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
            }
        } finally {
            // 无论成功失败都要放掉 session：13 MB 权重 + 中间张量不该跟着进程漂。
            runCatching { separator.close() }
            runCatching { decoder.purgeTemp() }
        }
    }

    companion object {
        const val KEY_TRACK_ID = "trackId"
        const val KEY_FILE_NAME = "fileName"

        private const val MAX_ATTEMPTS = 2
    }
}
