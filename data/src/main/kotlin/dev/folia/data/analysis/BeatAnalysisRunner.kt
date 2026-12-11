package dev.folia.data.analysis

import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.BeatGrid
import dev.folia.domain.analysis.BeatPeakPicker
import dev.folia.domain.analysis.BeatSource
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.MelFrontend
import dev.folia.domain.analysis.Resampler
import dev.folia.domain.repository.AudioKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 模型节拍分析的完整编排：解密 → 解码 → 重采样 22050 → mel → 分窗推理 → 峰值 → 落库（P1+P2）。
 *
 * 设计取舍（对应计划书 §6 / §7）：
 *  - **吃现成的 PCM**：由 [HeavyAnalysisRunner] 解码一次后把 PCM 传进来，不重复解码与解密。
 *    这样「先拍后分」只解一遍音频，律动条在节拍落库那一刻（整首解码完 + 推理十几秒）就能
 *    拿到真拍点，不必等 SCNet 跑完的 2–3 分钟。
 *  - **只覆盖节拍三字段**：用 [AudioFeatureRepository.putBeat] 单段更新 bpm / beatGrid /
 *    downbeats（+ 来源与置信度），不碰轻量层写的响度、静音、VAD——那条链已经完成。
 *  - **失败不破坏兜底**：任何一步失败就返回 null，轻量层的 BeatTracker 网格保持不动，
 *    消费端按 beatSource 决定信谁。
 *
 * 分窗：1500 帧/窗，步进 1500-2×6=1488 帧（首尾各重叠 6 帧消接缝）。
 * 尾窗不足补零到 1500（静态形状）。
 */
class BeatAnalysisRunner(
    private val repository: AudioFeatureRepository,
    private val runner: BeatOnnxRunner,
    private val melFrontend: MelFrontend,
) {

    /** 分析结果。null 表示失败/无结果，调用方保留轻量兜底。 */
    data class Result(val grid: BeatGrid, val windows: Int)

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
    ): Result? = withContext(Dispatchers.Default) {
        try {
            // 1) 重采样到模型固定的 22050 Hz。
            val samples = if (sourceRate == MelFrontend.SAMPLE_RATE) {
                pcm
            } else {
                Resampler.resample(pcm, sourceRate, MelFrontend.SAMPLE_RATE)
            }
            if (samples.size < MelFrontend.SAMPLE_RATE / 2) {
                // 少于 0.5 s 的音频没有分析价值。
                return@withContext null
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
            if (starts.isEmpty()) return@withContext null

            // 3) 逐窗 mel → 推理 → 峰值。beat 与 downbeat 各取峰。
            val windowBeatPeaks = ArrayList<List<Int>>(starts.size)
            val windowDownPeaks = ArrayList<List<Int>>(starts.size)
            val beatOut = FloatArray(BeatOnnxRunner.WINDOW_FRAMES)
            val downOut = FloatArray(BeatOnnxRunner.WINDOW_FRAMES)
            for (start in starts) {
                coroutineContext.ensureActive()
                val mel = melFrontend.computeWindow(samples, start)
                if (!runner.infer(mel, beatOut, downOut)) {
                    // 单窗失败跳过；只要还有别的窗成功，整首仍可用。
                    windowBeatPeaks.add(emptyList())
                    windowDownPeaks.add(emptyList())
                    continue
                }
                windowBeatPeaks.add(BeatPeakPicker.pickPeaks(beatOut))
                windowDownPeaks.add(BeatPeakPicker.pickPeaks(downOut))
            }

            // 4) 拼接：丢弃重叠区的重复拍。
            val beatsMs = BeatPeakPicker.joinWindows(windowBeatPeaks, starts, 2 * MelFrontend.BOUNDARY_FRAMES)
            var downbeatsMs = BeatPeakPicker.joinWindows(windowDownPeaks, starts, 2 * MelFrontend.BOUNDARY_FRAMES)
            if (beatsMs.isEmpty()) return@withContext null

            // 5) 重拍吸附 + 拍号 + 置信度。
            downbeatsMs = BeatPeakPicker.snapDownbeats(downbeatsMs, beatsMs)
            val meter = BeatPeakPicker.inferMeter(beatsMs, downbeatsMs)
            val confidence = BeatPeakPicker.confidence(beatsMs)
            val bpm = estimateBpm(beatsMs)

            val grid = BeatGrid(beatsMs, downbeatsMs, meter, confidence, BeatSource.MODEL)

            // 6) 只覆盖节拍字段，不动其它段。
            repository.putBeat(
                trackId,
                bpm = bpm,
                beatsMs = beatsMs,
                downbeatsMs = downbeatsMs,
                source = BeatSource.MODEL.name,
                confidence = confidence,
                meter = meter,
                status = AnalysisStatus.COMPLETED,
            )

            Result(grid, starts.size)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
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
        /** 30 分钟以上的曲子才可能超过；防止异常长输入把内存吃爆。 */
        const val MAX_WINDOWS = 3600
    }
}
