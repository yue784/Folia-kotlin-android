package dev.folia.data.analysis

import android.content.Context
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
            repository.markBeatFailed(trackId)
            return Result.success()
        }

        // 已经算过（或正在算）就退出：Worker 会被缓存事件与首播重复投递。
        if (!repository.needsBeat(trackId)) return Result.success()
        if (!repository.claimBeat(trackId)) return Result.success()

        val decoder = AudioPcmDecoder(File(context.cacheDir, LightweightAnalysisWorker.TEMP_DIR))
        decoder.purgeTemp()

        var runner: BeatAnalysisRunner? = null
        try {
            // 没有骨架就先建一条：本地曲目从来没有轻量分析写过行，updateBeat 会更新 0 行。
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

            val fb = context.assets.open("beat_mel_fb.bin").use { it.readBytes() }
            runner = BeatAnalysisRunner(
                repository = repository,
                runner = BeatOnnxRunner(context.assets),
                melFrontend = MelFrontend(toFloatArray(fb)),
            )

            val pcm = if (fileName != null) {
                val cache = EncryptedAudioCache(context)
                val encrypted = cache.cachedFile(fileName)
                val key = cache.cipherFor(fileName)
                if (encrypted == null || key == null) {
                    repository.markBeatFailed(trackId)
                    return Result.success()
                }
                decoder.decodeAll(encrypted, key)
            } else {
                decoder.decodeAllUri(context, android.net.Uri.parse(uri!!))
            }

            if (pcm == null || pcm.first.isEmpty()) {
                repository.markBeatFailed(trackId)
                return Result.success()
            }

            val grid = runner.analyze(trackId, pcm.first, pcm.second)
            if (grid == null) {
                // 解码成功但推理/峰值失败：标 FAILED 不再自动重投，避免每次启动都白跑一遍。
                repository.markBeatFailed(trackId)
                return Result.success()
            }
            return Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 被取消（清缓存 / 系统杀任务）：把抢占退回 PENDING，下次还能重来。
            // 只改状态列——轻量层的兜底网格不属于本次任务，不能在这里清掉。
            runCatching { repository.releaseBeat(trackId) }
            throw e
        } catch (e: Exception) {
            repository.markBeatFailed(trackId)
            return Result.success()
        } finally {
            runCatching { runner?.close() }
            runCatching { decoder.purgeTemp() }
        }
    }

    companion object {
        const val KEY_TRACK_ID = "trackId"
        const val KEY_FILE_NAME = "fileName"
        const val KEY_URI = "uri"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_DURATION_MS = "durationMs"

        /** 20 分钟：单声道 44.1 kHz 约 212 MB，再长就有把进程抬走的风险。 */
        private const val MAX_DURATION_MS = 20 * 60 * 1000L

        /** assets 里的矩阵是小端 float32 二进制（numpy `tofile` 导出），按小端显式读。 */
        private fun toFloatArray(bytes: ByteArray): FloatArray {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(bytes.size / 4)
            buffer.asFloatBuffer().get(out)
            return out
        }
    }
}
