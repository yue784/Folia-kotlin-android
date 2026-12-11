package dev.folia.data.analysis

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * Beat This! `final0_int8` 的 ONNX 推理封装（P1）。
 *
 * 契约来自对真实 21 MB 量化产物的实测（SHA 33920bdf…a41d0d，见计划书 §2）：
 *
 * | | 名称 | 形状 | 含义 |
 * |---|---|---|---|
 * | 输入 | `input_spectrogram` | `[1,1500,128]` | log-mel，50 fps，30 s |
 * | 输出 0 | `beat` | `[1,1500]` | 逐拍 logit（未过 sigmoid） |
 * | 输出 1 | `downbeat` | `[1,1500]` | 逐重拍 logit |
 *
 * 输入名**不硬编码**：真实产物叫 `input_spectrogram`，FP32 基线叫 `spect`，
 * 不同导出形态不一致。这里按「输出名」取（beat/downbeat 在所有导出里都稳定），
 * 输入取第一个——静态图只有一个输入。
 *
 * 与 [ScnetSeparator] 同样的内存纪律：不调 `getValue()`（会建嵌套数组），
 * 直接从输出 `FloatBuffer` 读进调用方给的缓冲。线程数压到 1–2，因为这是后台任务。
 *
 * 生命周期：与 SCNet **串行**使用，用完 close，避免两个 session 同时驻留
 * （62 MB stems + 21 MB beat 会顶到低端机上限）。
 */
class BeatOnnxRunner(
    private val assets: AssetManager,
    private val modelAsset: String = MODEL_ASSET,
) : Closeable {

    private var environment: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String? = null

    /** 懒加载：创建 session 要几百毫秒，不放在加载路径上。 */
    @Synchronized
    fun ensureLoaded() {
        if (session != null) return
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setMemoryPatternOptimization(false)
        }
        val bytes = assets.open(modelAsset).use { it.readBytes() }
        val s = env.createSession(bytes, options)
        // 输入名从图里动态取，兼容不同导出的命名差异。
        inputName = s.inputNames.firstOrNull()
            ?: error("Beat 模型没有输入：$modelAsset")
        session = s
        environment = env
    }

    /**
     * 跑一窗推理。
     *
     * @param mel 长度必须 `1500 × 128`，布局 `[frame][mel]`（行优先），由 [MelFrontend] 产出。
     * @param beatOut 长度 >= 1500，接收 beat logit。
     * @param downOut 长度 >= 1500，接收 downbeat logit。
     * @return 是否成功；形状不符或推理异常返回 false（调用方按窗跳过，不中断整首）。
     */
    fun infer(mel: FloatArray, beatOut: FloatArray, downOut: FloatArray): Boolean {
        ensureLoaded()
        val env = environment ?: return false
        val ort = session ?: return false
        val name = inputName ?: return false

        require(mel.size == INPUT_SIZE) { "mel 长度应为 $INPUT_SIZE，实际 ${mel.size}" }
        require(beatOut.size >= WINDOW_FRAMES) { "beatOut 至少 $WINDOW_FRAMES" }
        require(downOut.size >= WINDOW_FRAMES) { "downOut 至少 $WINDOW_FRAMES" }

        return runCatching {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), INPUT_SHAPE).use { input ->
                ort.run(mapOf(name to input)).use { result ->
                    // 按名字取（beat / downbeat 在所有导出里都稳定），取不到再退回下标。
                    val beatTensor = (result.get("beat") ?: result.get(0)) as? OnnxTensor
                        ?: return@runCatching false
                    val downTensor = (result.get("downbeat") ?: result.get(1)) as? OnnxTensor
                        ?: return@runCatching false
                    val beatBuf = beatTensor.floatBuffer ?: return@runCatching false
                    val downBuf = downTensor.floatBuffer ?: return@runCatching false
                    beatBuf.get(beatOut, 0, WINDOW_FRAMES)
                    downBuf.get(downOut, 0, WINDOW_FRAMES)
                    true
                }
            }
        }.getOrDefault(false)
    }

    override fun close() {
        runCatching { session?.close() }
        session = null
        inputName = null
        // OrtEnvironment 是进程级单例，不 close。
        environment = null
    }

    companion object {
        const val MODEL_ASSET = "beat_this_int8.onnx"

        const val WINDOW_FRAMES = 1500
        const val N_MELS = 128

        val INPUT_SHAPE = longArrayOf(1, WINDOW_FRAMES.toLong(), N_MELS.toLong())
        const val INPUT_SIZE = WINDOW_FRAMES * N_MELS
    }
}
