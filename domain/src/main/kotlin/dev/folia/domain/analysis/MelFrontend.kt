package dev.folia.domain.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Beat This! 模型的 log-mel 前端（纯计算，无 Android / ORT 依赖）。
 *
 * 参数是从参考 `logmel.onnx` 里**逐常量导出并对拍**得到的（最大误差 2.7e-6，见
 * `evidence/results.txt`），不是凭经验猜的。写错任何一个，模型输出就是噪音且
 * 「不报错」，所以这里把每个常量的来历写清楚：
 *
 * | 项 | 值 | 来源 |
 * |---|---|---|
 * | 采样率 | 22 050 Hz | 模型训练前端 |
 * | n_fft | 1024 | W 核第二维 |
 * | hop | 441（50 fps / 20 ms） | Conv stride |
 * | 端点补零 | reflect，左右各 512 | Pad [512,512] |
 * | 窗函数 | 周期 Hann，`0.5−0.5cos(2πn/1024)` | W 核逐行反推 |
 * | 幅度 | √(re²+im²) / 32（=1/√1024） | Sqrt ÷ Constant 32 |
 * | mel 投影 fb | [513,128] | 模型 initializer `fb` |
 * | 压缩 | log1p(1000 · mel) | Mul 1000 → Add 1 → Log |
 *
 * **为什么用 FFT 而不是照抄导出的 1026×1024 DFT 核**：
 * 那个核是「Hann × cos/sin」的稠密展开，逐帧 100 万次乘加；一首 4 分钟曲要 12000 帧，
 * 实测 JVM 上 0.75 ms/帧 = 每首 9 秒，手机上还要再慢 3 倍——比模型推理本身还贵。
 * 同一件事用 1024 点基 2 FFT 只要 5·N·log₂N ≈ 5 万次浮点运算，快 20 倍以上，
 * 而两者在数学上完全等价（窗 + DFT 就是短时傅里叶变换）。
 * 正确性由 `MelFrontendTest` 与 `logmel.onnx` 的输出逐元素对拍锁住（阈值 1e-3）。
 *
 * 内存/性能：整首曲只按窗申请 `1500×128` 的张量，逐帧计算复用定长缓冲；
 * 中间量用 `DoubleArray` 累加，避免 float32 在 1024 项求和上丢精度。
 */
class MelFrontend(
    private val melFilter: FloatArray,   // fb[513,128]，行优先
) {
    init {
        require(melFilter.size == MEL_BINS * N_MELS) {
            "mel 滤波器长度应为 ${MEL_BINS * N_MELS}，实际 ${melFilter.size}"
        }
    }

    /** center=true 的帧数：`1 + floor(N / HOP)`。 */
    fun frameCount(sampleCount: Int): Int =
        if (sampleCount <= 0) 0 else 1 + sampleCount / HOP

    /**
     * 计算第 [frame] 帧的 mel（128 个值）写进 [out]。
     *
     * [samples] 是整首重采样到 22 050 Hz 的单声道 PCM；reflect 补零在这里按需取，
     * 不真的分配补零后的大数组。
     *
     * @param out 长度至少 [N_MELS]；只写前 128 项。
     */
    fun computeFrame(samples: FloatArray, frame: Int, out: FloatArray) {
        require(out.size >= N_MELS) { "输出缓冲至少 $N_MELS，实际 ${out.size}" }
        val start = frame * HOP - PAD

        // 加窗并搬进 FFT 缓冲（虚部清零）。窗必须在 FFT 之前乘：
        // 导出的 W 核把 Hann 乘进了每一个基函数，等价于对时域先加窗。
        var j = 0
        while (j < N_FFT) {
            re[j] = reflectAt(samples, start + j).toDouble() * hann[j]
            im[j] = 0.0
            j++
        }
        fft(re, im)

        // 幅度：√(re²+im²)/32。FFT 未归一化，与导出的 DFT 核同一量纲。
        var bin = 0
        while (bin < MEL_BINS) {
            val r = re[bin]
            val i = im[bin]
            mag[bin] = (sqrt(r * r + i * i) / N_FFT_SQRT).toFloat()
            bin++
        }

        // mel 投影：out[m] = Σ_bin mag[bin] * fb[bin][m]
        var m = 0
        while (m < N_MELS) {
            var acc = 0.0
            var b = 0
            while (b < MEL_BINS) {
                acc += mag[b].toDouble() * melFilter[b * N_MELS + m].toDouble()
                b++
            }
            // 与参考实现一致：先 ×1000 再 log(1+x)。log1p 保小值精度。
            out[m] = java.lang.Math.log1p(1000.0 * acc).toFloat()
            m++
        }
    }

    /**
     * 按 1500 帧切一窗，算成模型的输入张量 `[1,1500,128]`（行优先 FloatArray）。
     *
     * 首尾各补 [BOUNDARY_FRAMES] 帧全零谱（参考实现做法），尾段不足补零。
     * 返回长度 `WINDOW_FRAMES * N_MELS` 的数组，可直接喂给 ORT。
     *
     * @param frameStart 这一窗在整首里的起始帧（WINDOW_FRAMES 步进，重叠由调用方控制）。
     */
    fun computeWindow(samples: FloatArray, frameStart: Int): FloatArray {
        val out = FloatArray(WINDOW_FRAMES * N_MELS)
        val totalFrames = frameCount(samples.size)
        var f = 0
        while (f < WINDOW_FRAMES) {
            val global = frameStart + f
            val base = f * N_MELS
            if (global < 0 || global >= totalFrames) {
                // 首尾补零帧：out 已经是 0
            } else {
                computeFrame(samples, global, frameOut)
                System.arraycopy(frameOut, 0, out, base, N_MELS)
            }
            f++
        }
        return out
    }

    /** reflect 取样本：左端 -1→1、右端 n→n-2（跳过边界点，PyTorch reflect 定义）。 */
    private fun reflectAt(samples: FloatArray, index: Int): Float {
        val n = samples.size
        if (n == 0) return 0f
        return when {
            index < 0 -> samples[(-index).coerceAtMost(n - 1)]
            index >= n -> samples[(2 * n - 2 - index).coerceAtLeast(0)]
            else -> samples[index]
        }
    }

    /**
     * 原地基 2 FFT（时间抽取，迭代版）。
     *
     * 不做归一化：调用方按模型前端的 `/32` 缩放，与导出的 DFT 核同一量纲。
     * 用位反转置换使输入自然序、输出自然序，避免递归分配。
     */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        // ---- 位反转置换 ----
        var j = 0
        var i = 1
        while (i < n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
            i++
        }
        // ---- 蝶形 ----
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            val half = len shr 1
            var block = 0
            while (block < n) {
                var cr = 1.0
                var ci = 0.0
                var k = 0
                while (k < half) {
                    val a = block + k
                    val b = a + half
                    val vr = re[b] * cr - im[b] * ci
                    val vi = re[b] * ci + im[b] * cr
                    val ur = re[a]
                    val ui = im[a]
                    re[a] = ur + vr
                    im[a] = ui + vi
                    re[b] = ur - vr
                    im[b] = ui - vi
                    // 旋转因子递推：省掉每点一次三角函数。
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                    k++
                }
                block += len
            }
            len = len shl 1
        }
    }

    // 复用缓冲：computeFrame 每秒被调用 50 次，不能每次新建数组。
    private val re = DoubleArray(N_FFT)
    private val im = DoubleArray(N_FFT)
    private val mag = FloatArray(MEL_BINS)
    private val frameOut = FloatArray(N_MELS)

    companion object {
        const val SAMPLE_RATE = 22_050
        const val N_FFT = 1024
        const val HOP = 441
        const val PAD = N_FFT / 2
        const val MEL_BINS = N_FFT / 2 + 1   // 513
        const val N_MELS = 128
        private const val N_FFT_SQRT = 32.0   // √1024，与 onnx 里的 Constant 32 对齐
        const val WINDOW_FRAMES = 1500
        const val BOUNDARY_FRAMES = 6

        /** 周期 Hann（与 `torch.hann_window(1024)` 默认 periodic=True 一致）。 */
        val hann: DoubleArray = DoubleArray(N_FFT) { n ->
            0.5 - 0.5 * cos(2.0 * PI * n / N_FFT)
        }
    }
}
