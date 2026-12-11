package dev.folia.domain.analysis

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 轻量分析：从 PCM 直接得出 BPM / 拍网格 / 重拍 / 人声时间线 / 响度。
 *
 * 定位是**兜底**：重型分离结果（[HeavyFeatures]）可能几小时都不来，甚至永远不来
 * （WorkManager 的 WiFi + 充电门槛命中率不高）。在那种情况下，智能过渡与歌词视效
 * 仍然需要一条可用的时间轴，这就是它。
 *
 * 为什么不用 `stratum-dsp`：它是纯 Rust crate，接进 Android 要引入 Rust 工具链 + JNI，
 * 并让 CI 多一条构建线；而这里只需要「拍子大致在哪」，能量法 + 自相关足够。
 * 它的已知硬伤（部分快歌报半速）我们在 [BeatTracker.estimateBpm] 里专门绕开了。
 *
 * ## 用法
 * ```
 * val analyzer = LightweightAnalyzer(sampleRate)
 * while (解码器还有数据) analyzer.accept(pcmChunk)
 * val result = analyzer.finish(durationMs)
 * ```
 * 流式喂入是为了不把整曲 PCM 驻留内存：3 分钟 44.1 kHz 单声道 float 是 32 MB，
 * 在低端机上直接是 OOM 风险。
 *
 * 所有算法都是 O(N) 或 O(N·logN) 的一次扫描，**不做 FFT**。代价是时间分辨率只有
 * 一帧（约 12 ms，hop 的宽度），收益是 3 分钟曲目在手机上也能在几百毫秒内跑完。
 */
class LightweightAnalyzer(
    private val sampleRate: Int,
    private val targetLufs: Float = DEFAULT_TARGET_LUFS,
) {

    private val frameSize: Int = run {
        // 目标一帧约 23 ms，取最近的 2 的幂：44.1k → 1024，8k → 256。
        val ideal = sampleRate / 43
        var size = 64
        while (size * 2 <= ideal) size *= 2
        size.coerceAtLeast(64)
    }
    private val hopSize: Int = (frameSize / 4).coerceAtLeast(1)

    /** 一帧对应的秒数倒数（帧率），所有时间换算都基于它。 */
    private val frameRate: Float = sampleRate.toFloat() / hopSize

    private val clock = FrameClock(
        hopMs = 1000f / frameRate,
        centerOffsetMs = (frameSize / 2) * 1000f / sampleRate,
    )

    /**
     * 首尾静音边界。与逐帧扫描共用同一遍 PCM：整首已经解出来了，
     * 顺带算全带 RMS 只是多一次乘加，不需要第二次解码。
     */
    private val silence = SilenceBoundaryTracker(hopMs = 1000f / frameRate)

    // 打击乐检测：高通后的包络对军鼓/踩镲/鼓 click 最敏感。
    private val percussive = Biquad.highPass(sampleRate, PERCUSSIVE_HZ)
    // 人声频带：判断「这一段有没有人在唱」。
    private val voiceBand = Biquad.bandPass(sampleRate, VadGate.voiceBandHz, VadGate.voiceBandQ)
    private val loudness = LoudnessMeter(sampleRate)

    private val frame = FloatArray(frameSize)
    private var frameFill = 0

    // 只保留真正参与特征计算的两路包络：全带 RMS 没有消费者，存下来纯属浪费内存
    // （3 分钟曲目约 3 万个 float，乘以每首在分析的曲目数并不小）。
    private var hfRms = FloatArray(1024)
    private var voiceRms = FloatArray(1024)
    private var frameCount = 0

    private var totalSamples = 0L
    private var finished = false

    /**
     * 喂入一段 PCM（单声道，-1..1）。
     *
     * [offset] / [count] 是为了直接吃解码器给的缓冲区（它通常带一段偏移），
     * 不必先 `copyOfRange` 复制一次——大块 PCM 的复制在低端机上是实打实的开销。
     */
    fun accept(samples: FloatArray, offset: Int = 0, count: Int = samples.size - offset) {
        check(!finished) { "分析器已结束，不能继续喂样本" }
        val from = offset.coerceIn(0, samples.size)
        val limit = count.coerceIn(0, samples.size - from)
        if (limit == 0) return

        // 响度计要看全部样本，与分帧无关。
        loudness.accept(samples, from, limit)
        totalSamples += limit

        var cursor = from
        val end = from + limit
        while (cursor < end) {
            val need = frameSize - frameFill
            val take = minOf(need, end - cursor)
            System.arraycopy(samples, cursor, frame, frameFill, take)
            frameFill += take
            cursor += take

            if (frameFill == frameSize) {
                processFrame()
                // 帧间重叠 hopSize：左移保留尾部，供下一帧复用。
                System.arraycopy(frame, hopSize, frame, 0, frameSize - hopSize)
                frameFill = frameSize - hopSize
            }
        }
    }

    /** 结束并输出。可重复调用，第二次返回同一结果。 */
    fun finish(durationMs: Long = -1L): LightweightAnalysis {
        val effectiveDuration = when {
            durationMs > 0 -> durationMs
            sampleRate > 0 -> totalSamples * 1000L / sampleRate
            else -> 0L
        }
        if (!finished) {
            // 尾部不足一帧：补零跑完最后一帧，避免最后 20 ms 的起音被丢掉。
            if (frameFill > 0) {
                java.util.Arrays.fill(frame, frameFill, frameSize, 0f)
                processFrame()
                frameFill = 0
            }
            finished = true
        }
        return build(effectiveDuration)
    }

    private fun processFrame() {
        var hfSq = 0.0
        var voiceSq = 0.0
        var fullSq = 0.0
        var i = 0
        while (i < frameSize) {
            val s = frame[i]
            val hf = percussive.process(s)
            val vb = voiceBand.process(s)
            hfSq += hf * hf
            voiceSq += vb * vb
            fullSq += s * s
            i++
        }
        append(
            highBand = sqrt(hfSq / frameSize).toFloat(),
            voice = sqrt(voiceSq / frameSize).toFloat(),
            fullBand = sqrt(fullSq / frameSize).toFloat(),
        )
    }

    private fun append(highBand: Float, voice: Float, fullBand: Float) {
        silence.accept(fullBand)
        if (frameCount == hfRms.size) {
            val capacity = hfRms.size * 2
            hfRms = hfRms.copyOf(capacity)
            voiceRms = voiceRms.copyOf(capacity)
        }
        hfRms[frameCount] = highBand
        voiceRms[frameCount] = voice
        frameCount++
    }

    /**
     * 起音包络。
     *
     * 用「高频带 RMS 的对数差分」而不是真正的 spectral flux：后者要逐帧 FFT，
     * 3 分钟曲目在手机上会从几百毫秒变成几秒。对数压缩（ln(1+10x)）是必要的——
     * 线性差分会被副歌的整体响度盖过，安静段的鼓点全部丢失。
     */
    private fun onsetEnvelope(): FloatArray {
        val out = FloatArray(frameCount)
        var previous = 0f
        for (i in 0 until frameCount) {
            val value = ln(1f + 10f * hfRms[i])
            out[i] = max(0f, value - previous)
            previous = value
        }
        return out
    }

    private fun build(durationMs: Long): LightweightAnalysis {
        if (frameCount < MIN_FRAMES || sampleRate <= 0) {
            return LightweightAnalysis(
                dsp = DspFeatures(status = AnalysisStatus.FAILED),
                vad = VadFeatures(status = AnalysisStatus.FAILED),
            )
        }

        val envelope = onsetEnvelope()
        val bpm = BeatTracker.estimateBpm(envelope, frameRate)
        val grid = BeatTracker.estimateGrid(envelope, frameRate, bpm)
        val beats = grid?.let { BeatTracker.beatTimes(it, durationMs) } ?: emptyList()
        val downbeats = if (beats.isEmpty()) {
            emptyList()
        } else {
            BeatTracker.downbeats(beats, envelope, frameRate)
        }

        val integrated = loudness.integratedLufs()
        val replayGain = if (integrated == 0f) {
            0f
        } else {
            (targetLufs - integrated).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        }

        val ranges = VadGate.ranges(voiceRms.copyOf(frameCount), clock, frameRate, durationMs)
        // 静音边界探测：不依赖上面任何特征，独立给出首尾静音长度。
        val trim = silence.finish(durationMs)

        return LightweightAnalysis(
            dsp = DspFeatures(
                // BPM 测不出来仍然算 COMPLETED：拍网格为空，消费端据此降级，
                // 但「这首分析过了」这件事是确定的，不要让它反复重试。
                status = AnalysisStatus.COMPLETED,
                bpm = if (bpm > 0f) bpm else 0f,
                beatGridMs = beats,
                downbeatsMs = downbeats,
                replayGainDb = replayGain,
                integratedLufs = integrated,
                headSilenceMs = trim.headMs,
                tailSilenceMs = trim.tailMs,
                silenceAnalyzed = trim.analyzed,
            ),
            vad = VadFeatures(
                status = AnalysisStatus.COMPLETED,
                vocalActiveRanges = ranges,
            ),
        )
    }

    companion object {
        /**
         * 目标响度：-14 LUFS 是主流流媒体的统一目标。
         * 选它而不是 -16/-23，是因为 Folia 的对照基线是在线流媒体曲目。
         */
        const val DEFAULT_TARGET_LUFS: Float = -14f

        /** ReplayGain 的夹取范围：超过 ±24 dB 的修正几乎一定是分析出错。 */
        private const val MIN_GAIN_DB = -24f
        private const val MAX_GAIN_DB = 24f

        private const val PERCUSSIVE_HZ = 1500f

        /** 少于这么多帧（约 0.1 s）不认为是一次有效分析。 */
        private const val MIN_FRAMES = 8

        /**
         * 一次性入口：手上已有整段 PCM 时用它。
         *
         * [durationMs] 传真实曲长（不是 PCM 长度）——只分析前 30 秒来加速时，
         * 拍网格仍要铺到整曲。
         */
        fun analyze(
            samples: FloatArray,
            sampleRate: Int,
            durationMs: Long = -1L,
            targetLufs: Float = DEFAULT_TARGET_LUFS,
        ): LightweightAnalysis {
            val analyzer = LightweightAnalyzer(sampleRate, targetLufs)
            analyzer.accept(samples)
            return analyzer.finish(durationMs)
        }
    }
}

/** 轻量分析的输出：两段一起写库，避免调用方各写一半。 */
data class LightweightAnalysis(
    val dsp: DspFeatures,
    val vad: VadFeatures,
)
