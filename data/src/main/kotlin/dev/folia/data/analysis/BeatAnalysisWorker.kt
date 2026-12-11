package dev.folia.data.analysis

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.MelFrontend
import dev.folia.domain.analysis.TrackMeta
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 模型节拍（Beat This!）的独立任务。
 *
 * 为什么从重型 Worker 里拆出来（v4）：节拍与 SCNet 是两条完全不同的链——
 *
 *  - **耗时**：节拍一首几十秒（mel 0.8 s + 推理 ~4 s / 每 30 秒音频），SCNet 要几分钟；
 *  - **门槛**：SCNet 要在 Wi-Fi 上跑（几十 MB 的分段推理），节拍只读本地文件，不需要网络；
 *  - **依赖**：SCNet 只认加密缓存文件，节拍对本地曲目（content://）也要能跑；
 *  - **状态**：以前节拍寄生在 heavyStatus 上，`heavyStatus == COMPLETED` 的旧曲目会被
 *    直接跳过，永远拿不到网格——智能过渡对它们永久退化成固定时长。
 *
 * 所以这里单独一条链、单独的 [AnalysisStatus] 列（beatStatus）。
 *
 * 输入二选一：
 *  - [KEY_FILE_NAME]：加密缓存的在线曲目；
 *  - [KEY_URI]：本地曲目（content:// 或 file://），由 MediaExtractor 直接打开。
 *
 * ## 状态机（本类必须自己保证，否则整条链会静默空转）
 *
 * `1 建骨架 → 2 needsBeat → 3 claimBeat → 4 解码推理 → 5 COMPLETED / FAILED / 退回 PENDING`
 *
 * 第 1 步曾经放在第 3 步之后：`claimBeat` 是一条 `UPDATE ... WHERE beatStatus='PENDING'`，
 * 没有行就更新 0 行，于是本地曲目（从来没有轻量分析写过行）和「与轻量 Worker 抢跑」的
 * 在线曲目全部被判定为「抢占失败」直接 `success()` 退出——模型一次都没跑过，
 * 而任务结果还是成功的，日志、状态、UI 全都看不出问题。
 */
class BeatAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getString(KEY_TRACK_ID) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME)
        val uri = inputData.getString(KEY_URI)
        if (fileName == null && uri == null) return Result.failure()

        val context = applicationContext
        val repository = RoomAudioFeatureRepository(FoliaFeatureDatabase.get(context).profiles())

        // 超长音频（播客 / 整场 mix）整轨解码要几百 MB，Worker 里 OOM 会把播放进程一起带走。
        // 宁可不给这类曲目拍点（过渡退化为固定时长），也不能让正在放的音乐被杀掉。
        // 时长优先用请求里带的（首播触发时一定准确），否则退回库里记的。
        val declared = inputData.getLong(KEY_DURATION_MS, 0L)
            .takeIf { it > 0L }
            ?: (repository.get(trackId)?.meta?.durationMs ?: 0L)
        if (declared > MAX_DURATION_MS) {
            Log.i(TAG, "$trackId 时长 ${declared}ms 超过上限，跳过模型节拍")
            repository.markBeatFailed(trackId)
            return Result.success()
        }

        // ① 先把骨架建好：后面所有状态读写都依赖这一行。
        //    只在这一行不存在时插，避免用请求里的空元信息把已补全的标题覆盖掉。
        if (repository.get(trackId) == null) {
            repository.ensure(
                TrackMeta(
                    trackId = trackId,
                    title = inputData.getString(KEY_TITLE) ?: "",
                    artist = inputData.getString(KEY_ARTIST) ?: "",
                    album = inputData.getString(KEY_ALBUM) ?: "",
                    durationMs = inputData.getLong(KEY_DURATION_MS, 0L),
                ),
            )
        }

        // ② 已经算过（或正在算）就退出：Worker 会被缓存事件、启动扫描与首播重复投递。
        if (!repository.needsBeat(trackId)) return Result.success()
        // ③ 原子抢占：只有 PENDING 才归本次跑。
        if (!repository.claimBeat(trackId)) return Result.success()

        val decoder = AudioPcmDecoder(File(context.cacheDir, LightweightAnalysisWorker.TEMP_DIR))
        decoder.purgeTemp()

        var runner: BeatAnalysisRunner? = null
        try {
            val fb = context.assets.open("beat_mel_fb.bin").use { it.readBytes() }
            runner = BeatAnalysisRunner(
                repository = repository,
                runner = BeatOnnxRunner(context),
                melFrontend = MelFrontend(toFloatArray(fb)),
            )
            // 先把模型会话建起来：加载失败就别浪费时间解码整首歌。
            runner.warmUp()

            val pcm = if (fileName != null) {
                val cache = EncryptedAudioCache(context)
                val encrypted = cache.cachedFile(fileName)
                val key = cache.cipherFor(fileName)
                if (encrypted == null || key == null) {
                    // 缓存文件已经不在（用户清了缓存 / 系统回收 cacheDir），而且没有在飞的下载：
                    // 退回 PENDING 等下次「重新下载完成」或启动扫描再投，不必在这里空转重试。
                    Log.w(TAG, "$trackId 缓存文件不可用：$fileName")
                    repository.releaseBeat(trackId)
                    return Result.success()
                }
                decoder.decodeAll(encrypted, key, MAX_SAMPLES)
            } else {
                decoder.decodeAllUri(context, android.net.Uri.parse(uri!!), MAX_SAMPLES)
            }

            if (pcm == null || pcm.first.isEmpty()) {
                Log.w(TAG, "$trackId 解码失败或空音频")
                repository.markBeatFailed(trackId)
                return Result.success()
            }

            when (val outcome = runner.analyze(trackId, pcm.first, pcm.second)) {
                is BeatAnalysisRunner.Outcome.Success -> return Result.success()
                is BeatAnalysisRunner.Outcome.Failed -> {
                    Log.w(TAG, "$trackId 节拍失败：${outcome.reason}（retryable=${outcome.retryable}）")
                    return if (outcome.retryable) {
                        retryLater(repository, trackId, outcome.reason)
                    } else {
                        // 内容性问题（没有拍点 / 太短 / 写库失败）：重试也是同样结果。
                        repository.markBeatFailed(trackId)
                        Result.success()
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 被取消（清缓存 / 系统杀任务）：把抢占退回 PENDING，下次还能重来。
            // 只改状态列——轻量层的兜底网格不属于本次任务，不能在这里清掉。
            runCatching { repository.releaseBeat(trackId) }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "$trackId 节拍任务异常", e)
            return retryLater(repository, trackId, e.message ?: e::class.java.simpleName)
        } finally {
            runCatching { runner?.close() }
            runCatching { decoder.purgeTemp() }
        }
    }

    /**
     * 可重试失败：退回 PENDING 并请 WorkManager 退避重来。
     *
     * 重试用尽后仍失败 → 标 FAILED 停止打扰（每次启动都解码一遍整首歌的代价太大）。
     * 设置页会显示「失败 N 首」，用户可以清一次分析数据重新排队。
     */
    private suspend fun retryLater(
        repository: RoomAudioFeatureRepository,
        trackId: String,
        reason: String,
    ): Result {
        repository.releaseBeat(trackId)
        return if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
            Log.w(TAG, "$trackId 连续 ${runAttemptCount + 1} 次失败，停止重试：$reason")
            repository.markBeatFailed(trackId)
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "FoliaBeat"

        const val KEY_TRACK_ID = "trackId"
        const val KEY_FILE_NAME = "fileName"
        const val KEY_URI = "uri"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_DURATION_MS = "durationMs"

        /** 20 分钟：单声道 44.1 kHz 约 212 MB，再长就有把进程抬走的风险。 */
        private const val MAX_DURATION_MS = 20 * 60 * 1000L

        /** 解码硬上限：按 48 kHz 估，超过 20 分钟就直接放弃，不让 FloatArray 无限长。 */
        private const val MAX_SAMPLES = 20 * 60 * 48_000

        /** 含首次在内最多跑 3 次：再失败基本是环境问题，继续重试只是白烧电。 */
        private const val MAX_ATTEMPTS = 3

        /** assets 里的矩阵是小端 float32 二进制（numpy `tofile` 导出），按小端显式读。 */
        private fun toFloatArray(bytes: ByteArray): FloatArray {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(bytes.size / 4)
            buffer.asFloatBuffer().get(out)
            return out
        }
    }
}
