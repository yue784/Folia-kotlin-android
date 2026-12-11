package dev.folia.data.analysis

import android.util.Log
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.BeatGrid
import dev.folia.domain.analysis.BeatPeakPicker
import dev.folia.domain.analysis.BeatSource
import dev.folia.domain.analysis.MelFrontend
import dev.folia.domain.analysis.Resampler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * 模型节拍分析的完整编排：重采样 → mel → 分窗推理 → 峰值 → 落库（P1+P2）。
 *
 * 设计取舍（对应计划书 §6 / §7）：
 *  - **吃现成的 PCM**：由 [BeatAnalysisWorker] 解码一次后把 PCM 传进来，不重复解码与解密。
 *  - **只覆盖节拍三字段**：用 [AudioFeatureRepository.putBeat] 单段更新 bpm / beatGrid /
 *    downbeats（+ 来源与置信度），不碰轻量层写的响度、静音、VAD。
 *  - **失败要说清楚**：返回值是 [Outcome] 而不是 null。以前 `catch (Exception) = null`
 *    把「模型加载失败 / 输出形状不对 / 一个拍点都没检到」混成同一种沉默，
 *    上层只能标 FAILED，用户看到的就是「模型好像没工作」而没有任何线索。
 *
 * 分窗：1500 帧/窗，步进 1500-2×6=1488 帧（首尾各重叠 6 帧消接缝）。
 * 尾窗不足补零到 1500（静态形状）。
 */
class BeatAnalysisRunner(
    private val repository: AudioFeatureRepository,
    private val runner: BeatOnnxRunner,
    private val melFrontend: MelFrontend,
) {

    /** 分析结果。[Outcome.Failed.reason] 会写进日志与任务输出，便于在设备上定位。 */
    sealed interface Outcome {
        data class Success(val grid: BeatGrid, val windows: Int) : Outcome

        /**
         * @param retryable true = 环境/瞬时问题（模型没加载起来、缓存文件暂时不在），
         *   值得再试；false = 内容性问题（太短、没有拍点、写库失败），再试也是一样。
         */
        data class Failed(val reason: String, val retryable: Boolean = false) : Outcome
    }

    /**
     * 从已解码的单声道 PCM（任意采样率）算节拍网格并落库。
     *
     * @param pcm 单声道 float 样本。
     * @param sourceRate pcm 的采样率。
     */
    suspend fun analyze(
        trackId: String,
        pcm: FloatArray,
        sourceRate: Int,
    ): Outcome = withContext(Dispatchers.Default) {
        try {
            // 1) 重采样到模型固定的 22050 Hz。
            val samples = if (sourceRate == MelFrontend.SAMPLE_RATE) {
                pcm
            } else {
                Resampler.resample(pcm, sourceRate, MelFrontend.SAMPLE_RATE)
            }
            if (samples.size < MelFrontend.SAMPLE_RATE / 2) {
                // 少于 0.5 s 的音频没有分析价值。
                return@withContext Outcome.Failed("音频过短（${samples.size} 样本），跳过节拍分析")
            }

            // 2) 分窗：1500 帧窗口，首尾各重叠 BOUNDARY_FRAMES 帧。
            val totalFrames = melFrontend.frameCount(samples.size)
            val step = MelFrontend.WINDOW_FRAMES - 2 * MelFrontend.BOUNDARY_FRAMES
            val starts = ArrayList<Int>()
            var frameStart = -MelFrontend.BOUNDARY_FRAMES
            while (frameStart < totalFrames) {
                starts.add(frameStart)
                frameStart += step
                if (starts.size > MAX_WINDOWS) break
            }
            if (starts.isEmpty()) return@withContext Outcome.Failed("没有可推理的窗口")

            // 3) 逐窗 mel → 推理 → 峰值。beat 与 downbeat 各取峰。
            val windowBeatPeaks = ArrayList<List<Int>>(starts.size)
            val windowDownPeaks = ArrayList<List<Int>>(starts.size)
            val beatOut = FloatArray(BeatOnnxRunner.WINDOW_FRAMES)
            val downOut = FloatArray(BeatOnnxRunner.WINDOW_FRAMES)
            var failedWindows = 0
            var firstError: String? = null
            for (start in starts) {
                coroutineContext.ensureActive()
                val mel = melFrontend.computeWindow(samples, start)
                val ok = try {
                    runner.infer(mel, beatOut, downOut)
                    true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failedWindows++
                    if (firstError == null) firstError = e.message ?: e::class.java.simpleName
                    false
                }
                if (!ok) {
                    // 单窗失败跳过；只要还有别的窗成功，整首仍可用。
                    windowBeatPeaks.add(emptyList())
                    windowDownPeaks.add(emptyList())
                    continue
                }
                windowBeatPeaks.add(BeatPeakPicker.pickPeaks(beatOut))
                windowDownPeaks.add(BeatPeakPicker.pickPeaks(downOut))
            }

            // 全部窗口都推不出来：多半是运行库/模型环境的问题，值得在别的时机再试。
            if (failedWindows == starts.size) {
                return@withContext Outcome.Failed(
                    "全部 ${starts.size} 个窗口推理失败：${firstError ?: "未知原因"}",
                    retryable = true,
                )
            }

            // 4) 拼接：丢弃重叠区的重复拍。
            val beatsMs = BeatPeakPicker.joinWindows(windowBeatPeaks, starts, 2 * MelFrontend.BOUNDARY_FRAMES)
            var downbeatsMs = BeatPeakPicker.joinWindows(windowDownPeaks, starts, 2 * MelFrontend.BOUNDARY_FRAMES)
            if (beatsMs.isEmpty()) {
                return@withContext Outcome.Failed("推理成功但没有检出拍点（窗口数=${starts.size}）")
            }

            // 5) 重拍吸附 + 拍号 + 置信度。
            downbeatsMs = BeatPeakPicker.snapDownbeats(downbeatsMs, beatsMs)
            val meter = BeatPeakPicker.inferMeter(beatsMs, downbeatsMs)
            val confidence = BeatPeakPicker.confidence(beatsMs)
            val bpm = estimateBpm(beatsMs)

            val grid = BeatGrid(beatsMs, downbeatsMs, meter, confidence, BeatSource.MODEL)

            // 6) 只覆盖节拍字段，不动其它段。
            val written = repository.putBeat(
                trackId,
                bpm = bpm,
                beatsMs = beatsMs,
                downbeatsMs = downbeatsMs,
                source = BeatSource.MODEL.name,
                confidence = confidence,
                meter = meter,
                status = AnalysisStatus.COMPLETED,
            )
            if (!written) {
                return@withContext Outcome.Failed("写库失败：$trackId 没有特征行（更新 0 行）")
            }

            if (failedWindows > 0) {
                Log.w(TAG, "$trackId 有 $failedWindows/${starts.size} 个窗口推理失败：$firstError")
            }
            Log.i(TAG, "$trackId 节拍就绪：${beatsMs.size} 拍 / BPM=${bpm.toInt()} / 窗口=${starts.size}")
            Outcome.Success(grid, starts.size)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "$trackId 节拍分析异常", e)
            Outcome.Failed("分析异常：${e.message ?: e::class.java.simpleName}", retryable = true)
        }
    }

    /**
     * 预热模型（复制 / mmap / 建 session）。
     *
     * 放在解码之前调用：模型加载失败时没必要先花几十秒把整首歌解成 PCM——
     * 那段时间用户只会看到「什么都没发生」。
     */
    fun warmUp() {
        runner.ensureLoaded()
    }

    /** 释放 ORT session（Worker 结束时调用）。 */
    fun close() {
        runner.close()
    }

    /** 从逐拍时间反推 BPM：用中位拍间隔，抗漏检。 */
    private fun estimateBpm(beatsMs: List<Long>): Float {
        if (beatsMs.size < 4) return 0f
        val gaps = ArrayList<Float>(beatsMs.size - 1)
        for (i in 1 until beatsMs.size) {
            val d = (beatsMs[i] - beatsMs[i - 1]).toFloat()
            if (d > 0f) gaps.add(d)
        }
        if (gaps.isEmpty()) return 0f
        gaps.sort()
        val median = gaps[gaps.size / 2]
        if (median <= 0f) return 0f
        var bpm = 60_000f / median
        // 模型偶有把半拍当拍（报出 200+ BPM），折半回人耳能感知的区间。
        while (bpm > 190f) bpm /= 2f
        while (bpm < 55f) bpm *= 2f
        return bpm
    }

    companion object {
        private const val TAG = "FoliaBeat"

        /** 30 分钟以上的曲子才可能超过；防止异常长输入把内存吃爆。 */
        const val MAX_WINDOWS = 3600
    }
}
