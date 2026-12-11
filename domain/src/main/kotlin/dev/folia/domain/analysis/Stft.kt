package dev.folia.domain.analysis

import kotlin.math.sqrt

/**
 * SCNet 契约要求的短时傅里叶变换。
 *
 * 参数不是随便选的，是从模型图反推出来的硬约束（写错任何一个，推理结果就是噪音）：
 *
 * | 项 | 值 | 说明 |
 * |---|---|---|
 * | `n_fft` | 4096 | 频率维固定 2049 = 4096/2 + 1 |
 * | `hop` | 1024 | 23.2 ms @44.1 kHz，决定时间分辨率 |
 * | 窗函数 | **无（矩形窗）** | 反直觉：常规 STFT 用 Hann，SCNet 训练时用的是无窗 |
 * | 归一化 | 1/√4096 | 不是 1/4096，也不是不缩放 |
 * | 填充 | center + reflect | 两端各补 `n_fft/2`，镜像取样本（不含边界点本身） |
 *
 * 「无窗」是这里最容易踩错的地方：如果习惯性套一个 Hann 窗，频谱会被削掉两端，
 * 分离出来的鼓点会系统性地偏软、人声能量偏低，而且**不会报错**，只会「效果不太好」。
 */
class Stft(
    val nFft: Int = 4096,
    val hop: Int = 1024,
) {

    init {
        require(nFft > 0 && (nFft and (nFft - 1)) == 0) { "n_fft 必须是 2 的幂：$nFft" }
        require(hop > 0 && hop <= nFft) { "hop 必须在 (0, n_fft]：$hop" }
    }

    /** 频率维长度：0 Hz 到 Nyquist（含），共 `n_fft/2 + 1` 个 bin。 */
    val bins: Int = nFft / 2 + 1

    private val fft = Fft(nFft)
    private val pad = nFft / 2

    /**
     * 幅值缩放。
     *
     * 用 `Float` 而不是 `Double`：整条链路的张量都是 float32，
     * 这里多出来的精度在后续 int8 权重面前没有意义。
     */
    private val scale = 1f / sqrt(nFft.toFloat())

    /** center=True 的帧数：`1 + floor(N / hop)`。 */
    fun frameCount(sampleCount: Int): Int =
        if (sampleCount <= 0) 0 else 1 + sampleCount / hop

    /**
     * 计算立体声 STFT，按 SCNet 的输入布局写入 [out]。
     *
     * 布局是 `[4][bins][frames]`，通道顺序 **L 实部、L 虚部、R 实部、R 虚部**。
     * 直接写成这个形状（而不是返回一个 `Array<Array<...>>` 再转换）：
     * 一首歌要跑几百段，每段 4×2049×476 ≈ 390 万个 float，
     * 多一次拷贝就是多 15 MB 的内存峰值——后台任务最经不起这个。
     *
     * @param frames 必须是 [frameCount] 的结果；由调用方决定段长（模型固定 476）。
     * @param out 长度必须正好 `4 * bins * frames`。
     */
    fun analyze(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        out: FloatArray,
    ) {
        require(frames > 0) { "帧数必须为正：$frames" }
        require(left.size > pad && right.size > pad) {
            "样本太短，至少需要 ${pad + 1} 个才能做 reflect padding"
        }
        require(out.size == 4 * bins * frames) {
            "输出缓冲长度应为 ${4 * bins * frames}，实际 ${out.size}"
        }

        val reL = FloatArray(nFft)
        val imL = FloatArray(nFft)
        val reR = FloatArray(nFft)
        val imR = FloatArray(nFft)
        val planeSize = bins * frames

        // 单声道源（left 与 right 是同一个数组）时只做一次 FFT，右声道直接复用。
        // 一次 4096 点 FFT 在 476 帧上就是 476 次变换，一首歌上千段，
        // 省掉一半是这条链路里最直接的一笔算力优化。
        val mono = left === right

        var frame = 0
        while (frame < frames) {
            val start = frame * hop - pad
            var i = 0
            while (i < nFft) {
                reL[i] = reflectAt(left, start + i)
                imL[i] = 0f
                if (!mono) {
                    reR[i] = reflectAt(right, start + i)
                    imR[i] = 0f
                }
                i++
            }
            fft.transform(reL, imL)
            if (!mono) fft.transform(reR, imR)

            var bin = 0
            while (bin < bins) {
                val at = bin * frames + frame
                val re = reL[bin] * scale
                val im = imL[bin] * scale
                out[at] = re
                out[planeSize + at] = im
                if (mono) {
                    out[2 * planeSize + at] = re
                    out[3 * planeSize + at] = im
                } else {
                    out[2 * planeSize + at] = reR[bin] * scale
                    out[3 * planeSize + at] = imR[bin] * scale
                }
                bin++
            }
            frame++
        }
    }

    /**
     * 取样本，越界时按 reflect 规则镜像。
     *
     * 两种边界不同：左端 `-1 → 1`（跳过边界点 0 本身），右端 `n → n-2`
     * （跳过 n-1）。这是 PyTorch `padding_mode='reflect'` 的定义，
     * 换成 `replicate`（复制边界点）会让首尾两帧的频谱有可见偏差。
     */
    private fun reflectAt(samples: FloatArray, index: Int): Float {
        val n = samples.size
        return when {
            index < 0 -> samples[(-index).coerceAtMost(n - 1)]
            index >= n -> samples[(2 * n - 2 - index).coerceAtLeast(0)]
            else -> samples[index]
        }
    }
}
