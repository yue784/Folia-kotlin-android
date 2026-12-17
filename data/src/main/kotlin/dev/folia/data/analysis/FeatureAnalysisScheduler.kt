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
    fun enqueueHeavy(
        trackId: String,
        fileName: String? = null,
        uri: String? = null,
        title: String = "",
        artist: String = "",
        album: String = "",
        durationMs: Long = 0L,
    ) {
        if (fileName == null && uri == null) return
        val input = androidx.work.Data.Builder()
            .putString(HeavyAnalysisWorker.KEY_TRACK_ID, trackId)
            .putString(HeavyAnalysisWorker.KEY_TITLE, title)
            .putString(HeavyAnalysisWorker.KEY_ARTIST, artist)
            .putString(HeavyAnalysisWorker.KEY_ALBUM, album)
            .putLong(HeavyAnalysisWorker.KEY_DURATION_MS, durationMs)
        fileName?.let { input.putString(HeavyAnalysisWorker.KEY_FILE_NAME, it) }
        uri?.let { input.putString(HeavyAnalysisWorker.KEY_URI, it) }
        val request = OneTimeWorkRequestBuilder<HeavyAnalysisWorker>()
            .setInputData(input.build())
            // 重型任务只读本地文件（加密缓存或 content://），不产生网络流量：
            // 不再要求 Wi-Fi，只保留电量约束。否则移动网络 / 离线用户永远拿不到鼓点，
            // 时计的「鼓面」动感会一直没反应。
            .setConstraints(
                Constraints.Builder()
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
     * 投递一首歌的**模型节拍**（P1 独立链）。
     *
     * 约束只留 `requiresBatteryNotLow`：这一条链不联网、只读本地文件，单首几十秒，
     * 没有任何理由等 Wi-Fi。以前它寄生在 SCNet 的重型任务里，结果是「没连 Wi-Fi 就
     * 永远没有拍点」，智能过渡跟着一起废掉。
     *
     * 输入二选一：在线曲目给 [BeatAnalysisRequest.fileName]（加密缓存），
     * 本地曲目给 [BeatAnalysisRequest.uri]（content://）。
     */
    fun enqueueBeat(request: BeatAnalysisRequest) {
        // 只有一个来源会存在：null 不写进 Data，避免下游分不清「没传」和「传了空」。
        val builder = androidx.work.Data.Builder()
            .putString(BeatAnalysisWorker.KEY_TRACK_ID, request.trackId)
            .putString(BeatAnalysisWorker.KEY_TITLE, request.title)
            .putString(BeatAnalysisWorker.KEY_ARTIST, request.artist)
            .putString(BeatAnalysisWorker.KEY_ALBUM, request.album)
            .putLong(BeatAnalysisWorker.KEY_DURATION_MS, request.durationMs)
        request.fileName?.let { builder.putString(BeatAnalysisWorker.KEY_FILE_NAME, it) }
        request.uri?.let { builder.putString(BeatAnalysisWorker.KEY_URI, it) }
        val data = builder.build()
        val work = OneTimeWorkRequestBuilder<BeatAnalysisWorker>()
            .setInputData(data)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            // 内容性问题（没有拍点 / 解码失败）在 Worker 里直接落 FAILED，不走重试；
            // 只有环境/瞬时问题（模型没加载起来、缓存文件暂时被回收）才 retry——
            // 退避 1 分钟起，别在「模型坏了」的时候每 30 秒把整首歌重新解码一遍。
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .addTag(TAG_BEAT)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "beat-${request.trackId}",
            ExistingWorkPolicy.KEEP,
            work,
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
        manager.cancelAllWorkByTag(TAG_BEAT)
    }

    companion object {
        const val TAG_LIGHTWEIGHT = "folia-lightweight-analysis"
        const val TAG_HEAVY = "folia-heavy-analysis"
        const val TAG_BEAT = "folia-beat-analysis"
    }
}

/**
 * 一次节拍分析请求。
 *
 * 两个来源二选一：在线曲目走加密缓存文件（[fileName]），本地曲目直接给 [uri]。
 * 元信息随请求带上，是为了新曲目能一次建好骨架（否则 `updateBeat` 会更新 0 行）。
 */
data class BeatAnalysisRequest(
    val trackId: String,
    val fileName: String? = null,
    val uri: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
)
