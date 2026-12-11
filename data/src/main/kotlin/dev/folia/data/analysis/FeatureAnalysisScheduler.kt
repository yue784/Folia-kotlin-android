package dev.folia.data.analysis

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 把「某首该分析了」翻译成 WorkManager 任务。
 *
 * 约束怎么定，直接决定用户多久能看到结果：
 *  - **轻量分析**（BPM / 拍点 / VAD / LUFS）只吃 CPU，几秒到十几秒，不需要网络。
 *    只加 `requiresBatteryNotLow`：电量低于 15% 时不跑，避免和用户的「省电预期」打架。
 *    不要求充电——否则绝大多数用户永远跑不到，轻量层也就失去「兜底」的意义。
 *  - **重型分离**（SCNet）是另一条链，约束严格得多（`UNMETERED` + 电量），P3 落地。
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
        val request = OneTimeWorkRequestBuilder<LightweightAnalysisWorker>()
            .setInputData(
                workDataOf(
                    LightweightAnalysisWorker.KEY_TRACK_ID to trackId,
                    LightweightAnalysisWorker.KEY_FILE_NAME to fileName,
                ),
            )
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
     * 投递一首歌的重型分离（SCNet）。
     *
     * 约束比轻量层严一档：**只在非计费网络（Wi-Fi）上跑**。
     * 这是用户定下的取舍——分离会持续几分钟满载 CPU，不该在用户开着流量时偷偷开始；
     * 代价是「只用移动数据的用户」永远拿不到精确鼓点，只能停在 BPM/VAD 兜底。
     *
     * 注意这里**没有** `requiresCharging`：很多设备的 USB 充电状态判断不可靠，
     * 加上它会让命中率掉到个位数，等于功能形同虚设。
     */
    fun enqueueHeavy(trackId: String, fileName: String) {
        val request = OneTimeWorkRequestBuilder<HeavyAnalysisWorker>()
            .setInputData(
                workDataOf(
                    HeavyAnalysisWorker.KEY_TRACK_ID to trackId,
                    HeavyAnalysisWorker.KEY_FILE_NAME to fileName,
                ),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            // 重型任务失败后隔久一点再试：立刻重试大概率还是同一个原因（内存不足）。
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .addTag(TAG_HEAVY)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "heavy-$trackId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * 取消所有排队中与正在跑的分析。
     *
     * 用户清空分析数据时必须调：Worker 手上已经拿到 trackId，删库后它跑完仍会
     * `ensure` 一行新记录再写回去，结果就是「清空了 0 秒后又冒出一首」。
     */
    fun cancelAll() {
        val manager = WorkManager.getInstance(context)
        manager.cancelAllWorkByTag(TAG_LIGHTWEIGHT)
        manager.cancelAllWorkByTag(TAG_HEAVY)
    }

    companion object {
        const val TAG_LIGHTWEIGHT = "folia-lightweight-analysis"
        const val TAG_HEAVY = "folia-heavy-analysis"
    }
}
