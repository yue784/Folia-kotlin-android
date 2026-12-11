package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 频域特征提取的正确性验证。
 *
 * 用**构造出来的频谱**（而不是真实模型的输出）测：这样每个断言都有明确预期
 * ——「我在第 10 帧放了一个鼓击，就必须在第 10 帧检出一次，且只有一次」。
 * 真实音频只适合做端到端的听感验证，不适合当单测的判据。
 */
class StemFeatureExtractorTest {

    // 用小参数跑：算法与真实尺寸完全一致，只是数组小、跑得快。
    private val nFft = 256
    private val hop = 64
    private val sampleRate = 8000
    private val frames = 32

    private val extractor = StemFeatureExtractor(
        sampleRate = sampleRate,
        nFft = nFft,
        hop = hop,
        frames = frames,
    )

    private val bins = nFft / 2 + 1
    private val planeSize = bins * frames
    private val frameMs = hop * 1000.0 / sampleRate // 8 ms

    private fun spec() = FloatArray(StemFeatureExtractor.STEM_COUNT * 4 * planeSize)

    /** 把某个 stem 的 L 声道在指定帧的所有 bin 设为固定幅度。 */
    private fun putStemFrame(spec: FloatArray, stem: Int, frame: Int, magnitude: Float) {
        val base = stem * 4 * planeSize
        for (bin in 0 until bins) {
            spec[base + bin * frames + frame] = magnitude
        }
    }

    /** 只设低频 bin（贝斯判定频段内）。 */
    private fun putStemLowFrames(
        spec: FloatArray,
        stem: Int,
        fromFrame: Int,
        toFrame: Int,
        magnitude: Float,
    ) {
        val base = stem * 4 * planeSize
        val limit = (StemFeatureExtractor.BASS_MAX_HZ * nFft / sampleRate).toInt()
        for (frame in fromFrame until toFrame) {
            for (bin in 0 until limit) {
                spec[base + bin * frames + frame] = magnitude
            }
        }
    }

    @Test
    fun `单帧鼓击检出一次且时间正确`() {
        val spec = spec()
        putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame = 10, magnitude = 1f)

        val segment = extractor.extract(spec)

        assertEquals("应只检出一次", 1, segment.onsets.size)
        assertEquals((10 * frameMs).toLong(), segment.onsets[0].tMs)
        assertTrue("强度应接近 1", segment.onsets[0].strength > 0.9f)
    }

    @Test
    fun `间隔足够的两次鼓击都检出`() {
        val spec = spec()
        putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame = 10, magnitude = 1f)
        putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame = 20, magnitude = 0.8f)

        val segment = extractor.extract(spec)

        assertEquals(2, segment.onsets.size)
        assertEquals((10 * frameMs).toLong(), segment.onsets[0].tMs)
        assertEquals((20 * frameMs).toLong(), segment.onsets[1].tMs)
        // 第二次幅度更低，强度也应更低
        assertTrue(segment.onsets[1].strength < segment.onsets[0].strength)
    }

    @Test
    fun `过密的两次上升只算一次`() {
        val spec = spec()
        // 间隔 2 帧 = 16 ms < 50 ms 最小间隔
        putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame = 10, magnitude = 1f)
        putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame = 12, magnitude = 1f)

        val segment = extractor.extract(spec)

        assertEquals("16 ms 内的两次上升应合并成一个点", 1, segment.onsets.size)
    }

    @Test
    fun `持续能量不产生鼓点`() {
        val spec = spec()
        // 连续 10 帧能量恒定：只有第一帧是「上升」，其余都不是
        for (frame in 5 until 15) {
            putStemFrame(spec, StemFeatureExtractor.STEM_DRUMS, frame, 1f)
        }

        val segment = extractor.extract(spec)

        assertEquals("恒定能量只该在起点检出一次", 1, segment.onsets.size)
        assertEquals((5 * frameMs).toLong(), segment.onsets[0].tMs)
    }

    @Test
    fun `静音频谱没有鼓点`() {
        val segment = extractor.extract(spec())
        assertTrue(segment.onsets.isEmpty())
        assertTrue(segment.vocalEnergy.all { it == 0f })
        assertTrue(segment.bassLowEnergy.all { it == 0f })
    }

    @Test
    fun `人声能量只出现在有声的帧上`() {
        val spec = spec()
        for (frame in 5 until 15) {
            putStemFrame(spec, StemFeatureExtractor.STEM_VOCALS, frame, 1f)
        }

        val segment = extractor.extract(spec)

        for (frame in 0 until frames) {
            val active = frame in 5 until 15
            if (active) {
                assertTrue("第 $frame 帧应有人声能量", segment.vocalEnergy[frame] > 0f)
            } else {
                assertEquals("第 $frame 帧应无声音", 0f, segment.vocalEnergy[frame], 1e-6f)
            }
        }
    }

    @Test
    fun `贝斯能量只统计低频段`() {
        val spec = spec()
        putStemLowFrames(spec, StemFeatureExtractor.STEM_BASS, 0, frames, 1f)

        val segment = extractor.extract(spec)

        assertTrue("低频段应有能量", segment.bassLowEnergy.all { it > 0f })
    }

    @Test
    fun `频谱长度不足时直接报错`() {
        val tooShort = FloatArray(planeSize) // 只有 1 个平面
        val failure = runCatching { extractor.extract(tooShort) }.exceptionOrNull()
        assertTrue("应抛 IllegalArgumentException，实际 $failure", failure is IllegalArgumentException)
    }
}
