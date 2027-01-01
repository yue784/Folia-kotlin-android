package dev.folia.data.analysis

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 把「某首该分析了」翻译成 WorkManager 任务。
 *
 * 轻量分析（BPM / 拍点 / VAD / LUFS / 分段）只吃 CPU，几秒到十几秒，不需要网络：
 * 只加 `requiresBatteryNotLow`，不要求充电——否则绝大多数用户永远跑不到。
 *
 * 去重靠 `enqueueUniqueWork(KEEP)`：同一首歌在「正在下载 → 下载完 → 又播一次下载完」
 * 之间可能触发多次，KEEP 保证排队期间不会堆出多个任务；已完成（含失败）的旧任务
 * 不阻挡新请求，所以重试路径仍然有效。
 */
class FeatureAnalysisScheduler(
    private val context: Context,
) {

    /** 投递一首歌的轻量分析。[fileName] 是缓存文件名，Worker 靠它定位密文。 */
    fun enqueueLightweight(trackId: String, fileName: String) {
        enqueueLightweightWork(
            trackId,
            workDataOf(
                LightweightAnalysisWorker.KEY_TRACK_ID to trackId,
                LightweightAnalysisWorker.KEY_FILE_NAME to fileName,
            ),
        )
    }

    /** 投递一首本地曲目（content:// / file://）的轻量分析，不经过加密缓存。 */
    fun enqueueLightweightUri(
        trackId: String,
        uri: String,
        title: String = "",
        artist: String = "",
        album: String = "",
        durationMs: Long = 0L,
    ) {
        enqueueLightweightWork(
            trackId,
            workDataOf(
                LightweightAnalysisWorker.KEY_TRACK_ID to trackId,
                LightweightAnalysisWorker.KEY_URI to uri,
                LightweightAnalysisWorker.KEY_TITLE to title,
                LightweightAnalysisWorker.KEY_ARTIST to artist,
                LightweightAnalysisWorker.KEY_ALBUM to album,
                LightweightAnalysisWorker.KEY_DURATION_MS to durationMs,
            ),
        )
    }

    private fun enqueueLightweightWork(trackId: String, input: androidx.work.Data) {
        val request = OneTimeWorkRequestBuilder<LightweightAnalysisWorker>()
            .setInputData(input)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            // 指数退避：解码失败多半是「文件还没就绪」或「解码器临时被占用」，
            // 隔一会儿再试通常就好了；连续失败则由 Worker 自己判定为 failure。
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_LIGHTWEIGHT)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(trackId),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private fun uniqueName(trackId: String): String = "lightweight-$trackId"

    /**
     * 取消所有排队中与正在跑的分析。
     *
     * 用户清空分析数据时必须调：Worker 手上已经拿到 trackId，删库后它跑完仍会
     * `ensure` 一行新记录再写回去，结果就是「清空了 0 秒后又冒出一首」。
     */
    fun cancelAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG_LIGHTWEIGHT)
    }

    companion object {
        const val TAG_LIGHTWEIGHT = "folia-lightweight-analysis"
    }
}
