package dev.folia.data.analysis

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * SCNet（INT8）的 ONNX 推理封装。
 *
 * 模型契约是**静态形状**，写死在图里，喂错直接 `INVALID_ARGUMENT`：
 *
 * | | 名称 | 形状 | 含义 |
 * |---|---|---|---|
 * | 输入 | `mix_spec` | `[1, 4, 2049, 476]` | L 实部、L 虚部、R 实部、R 虚部 |
 * | 输出 | `stems_spec` | `[1, 16, 2049, 476]` | 4 轨 × 2 声道 × (实部, 虚部) |
 *
 * 输出轨序固定为 **drums / bass / other / vocals**，这个顺序不能改，
 * 特征提取那边按它取平面。
 *
 * 内存是这个类最需要小心的地方：
 *  - 输入 4×2049×476 floats ≈ 15.6 MB；
 *  - 输出 16×2049×476 floats ≈ 62 MB。
 * 所以**不用** `getValue()`（它会再建一层嵌套数组，等于 62 MB 拷 62 MB，
 * 中低端机直接 OOM），而是从输出张量的 `FloatBuffer` 直接读进调用方给的缓冲。
 *
 * 线程数压到 1–2：这是后台任务，不能把前台的音频解码与 UI 线程饿死。
 */
class ScnetSeparator(
    private val assets: AssetManager,
    private val modelAsset: String = MODEL_ASSET,
) : Closeable {

    private var environment: OrtEnvironment? = null
    private var session: OrtSession? = null

    /** 懒加载：单例持有它，但真正创建 session 要几百毫秒，不该发生在 App 启动路径上。 */
    @Synchronized
    fun ensureLoaded() {
        if (session != null) return
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            // 后台任务：吞吐让位于「别卡住前台」。
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // 关掉内存模式优化：它会把中间张量按固定地址复用，峰值内存更高。
            // 这里宁可多几次分配，也不要让 62 MB 的输出和一堆中间态同时驻留。
            setMemoryPatternOptimization(false)
        }
        val bytes = assets.open(modelAsset).use { it.readBytes() }
        session = env.createSession(bytes, options)
        environment = env
    }

    /**
     * 跑一段分离。
     *
     * @param mixSpec 长度必须为 `4 * 2049 * 476`，布局见 [dev.folia.domain.analysis.Stft.analyze]。
     * @param out 长度必须为 `16 * 2049 * 476`，布局 `[channel][bin][frame]`。
     * @return 是否成功；形状不符或推理异常都返回 false（调用方按段跳过，不中断整首）。
     */
    fun separate(mixSpec: FloatArray, out: FloatArray): Boolean {
        ensureLoaded()
        val env = environment ?: return false
        val ort = session ?: return false

        require(mixSpec.size == INPUT_SIZE) { "输入长度应为 $INPUT_SIZE，实际 ${mixSpec.size}" }
        require(out.size == OUTPUT_SIZE) { "输出缓冲应为 $OUTPUT_SIZE，实际 ${out.size}" }

        return runCatching {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(mixSpec), INPUT_SHAPE).use { input ->
                ort.run(mapOf(INPUT_NAME to input)).use { result ->
                    val tensor = result.get(0) as OnnxTensor
                    // 直接读底层 buffer：getValue() 会返回嵌套数组，多一次 62 MB 拷贝。
                    val buffer = tensor.floatBuffer ?: return@runCatching false
                    buffer.get(out, 0, out.size)
                    true
                }
            }
        }.getOrDefault(false)
    }

    override fun close() {
        runCatching { session?.close() }
        session = null
        // OrtEnvironment 是进程级单例，由 ORT 自己管理，这里不 close。
        environment = null
    }

    companion object {
        const val MODEL_ASSET = "scnet.int8.onnx"

        const val N_FFT = 4096
        const val HOP = 1024
        const val BINS = N_FFT / 2 + 1
        const val FRAMES = 476

        const val INPUT_NAME = "mix_spec"
        const val INPUT_CHANNELS = 4
        const val OUTPUT_CHANNELS = 16

        val INPUT_SHAPE = longArrayOf(1, INPUT_CHANNELS.toLong(), BINS.toLong(), FRAMES.toLong())
        const val INPUT_SIZE = INPUT_CHANNELS * BINS * FRAMES
        const val OUTPUT_SIZE = OUTPUT_CHANNELS * BINS * FRAMES

        /** 每段 11 秒（模型固定输入），步进 2.75 秒。 */
        const val SEGMENT_SAMPLES = 486_400 // 476 帧 × hop 1024
        const val HOP_SAMPLES = 121_275 // 2.75 s @ 44.1 kHz
    }
}
