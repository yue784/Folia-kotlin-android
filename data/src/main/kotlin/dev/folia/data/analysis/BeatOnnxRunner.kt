package dev.folia.data.analysis

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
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
 * 模型加载走 **文件路径而不是字节数组**：
 *  - `assets.open().readBytes()` 会先在 Java 堆里放 21 MB，再交给 ORT 解析，
 *    峰值接近 2 份模型；低端机在播放器已经占着几十 MB 缓冲时很容易 OOM，
 *    而 OOM 在 Worker 里表现为「任务直接没了」，没有任何线索。
 *  - 复制到 `filesDir` 后 `createSession(path)` 由 ORT 自己 mmap，堆上不再驻留模型。
 *  - 复制用 `.part` + rename，并按 `lastUpdateTime` 打标记：APK 升级后自动换新模型，
 *    不会读到上一版留下的半截文件。
 *
 * 与 [ScnetSeparator] 同样的内存纪律：不调 `getValue()`（会建嵌套数组），
 * 直接从输出 `FloatBuffer` 读进调用方给的缓冲。线程数压到 1–2，因为这是后台任务。
 *
 * 生命周期：与 SCNet **串行**使用，用完 close，避免两个 session 同时驻留。
 */
class BeatOnnxRunner(
    context: Context,
    private val modelAsset: String = MODEL_ASSET,
) : Closeable {

    private val appContext = context.applicationContext

    private var environment: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String? = null

    /** 最近一次失败原因（给调用方拼错误文案；成功时为 null）。 */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * 懒加载 + 失败可重试：创建 session 要几百毫秒，不放在加载路径上；
     * 加载失败时**不缓存错误状态**，下一次调用会重新尝试（模型文件/运行库可能刚被修复）。
     *
     * @throws IllegalStateException 加载失败，message 里带可读原因（同时写 Log）。
     */
    @Synchronized
    fun ensureLoaded() {
        if (session != null) return
        try {
            val began = System.currentTimeMillis()
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
                // 用 BASIC_OPT 而不是 ALL_OPT：ALL_OPT 会跑完整的图重写 + 布局优化，
                // 在一个 21 MB 的 int8 模型上，手机上这一步能到几十秒甚至更久，且
                // 对推理速度的实际收益很小。它发生在「分析第一首」的路径上，一旦拖长，
                // 用户看到的就是「分析中 0/N」长时间不动。BASIC_OPT 秒级完成，
                // 推理耗时几乎不变（模型是静态量化图，可优化空间本来就有限）。
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                setMemoryPatternOptimization(false)
            }
            val model = ensureModelFile()
            val s = env.createSession(model.absolutePath, options)
            // 输入名从图里动态取，兼容不同导出的命名差异。
            val name = s.inputNames.firstOrNull()
            if (name == null) {
                s.close()
                throw IllegalStateException("模型没有输入节点：$modelAsset")
            }
            session = s
            inputName = name
            environment = env
            lastError = null
            Log.i(
                TAG,
                "模型就绪：$modelAsset inputs=${s.inputNames} outputs=${s.outputNames} " +
                    "耗时=${System.currentTimeMillis() - began}ms",
            )
        } catch (e: Exception) {
            fail("加载 ONNX 模型失败（$modelAsset）", e)
        } catch (e: LinkageError) {
            // so 缺失 / ABI 不匹配 / 与 Java 侧版本不一致：都属于环境问题，必须让上层看见。
            fail("ONNX Runtime 不可用（$modelAsset）", e)
        }
    }

    /**
     * 跑一窗推理。
     *
     * @param mel 长度必须 `1500 × 128`，布局 `[frame][mel]`（行优先），由 [MelFrontend] 产出。
     * @param beatOut 长度 >= 1500，接收 beat logit。
     * @param downOut 长度 >= 1500，接收 downbeat logit。
     *
     * 失败直接抛 [IllegalStateException]：单窗失败由 [BeatAnalysisRunner] 按窗跳过并记录原因，
     * 这里再吞一层只会让「模型没工作」变成没有任何线索的黑洞。
     */
    fun infer(mel: FloatArray, beatOut: FloatArray, downOut: FloatArray) {
        ensureLoaded()
        val env = environment ?: fail("ORT 环境不可用")
        val ort = session ?: fail("模型会话未就绪")
        val name = inputName ?: fail("模型没有输入名")

        require(mel.size == INPUT_SIZE) { "mel 长度应为 $INPUT_SIZE，实际 ${mel.size}" }
        require(beatOut.size >= WINDOW_FRAMES) { "beatOut 至少 $WINDOW_FRAMES" }
        require(downOut.size >= WINDOW_FRAMES) { "downOut 至少 $WINDOW_FRAMES" }

        OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), INPUT_SHAPE).use { input ->
            ort.run(mapOf(name to input)).use { result ->
                // 按名字取（beat / downbeat 在所有导出里都稳定），取不到再退回下标。
                //
                // 注意：onnxruntime-java 1.31 起 `Result.get(String)` 的返回类型是
                // `Optional<OnnxValue>`，不再是可空引用。以前写的是
                // `result.get("beat") ?: result.get(0)`——Optional 永远非 null，
                // elvis 的右支**永远不会执行**，随后 `as? OnnxTensor` 对 Optional 恒为 null，
                // 于是每首歌都报「模型输出里没有 beat 张量（输出数=2）」。
                // 这不是模型的问题，而是读取方式没跟上 API：运行时已经跑完推理了。
                val beatTensor = tensorOf(result, "beat", 0)
                val downTensor = tensorOf(result, "downbeat", 1)

                val beatCount = elementCount(beatTensor)
                if (beatCount != WINDOW_FRAMES) {
                    fail(
                        "beat 输出元素数 $beatCount，期望 $WINDOW_FRAMES" +
                            "（shape=${beatTensor.info.shape.contentToString()}）",
                    )
                }
                val downCount = elementCount(downTensor)
                if (downCount != WINDOW_FRAMES) {
                    fail(
                        "downbeat 输出元素数 $downCount，期望 $WINDOW_FRAMES" +
                            "（shape=${downTensor.info.shape.contentToString()}）",
                    )
                }

                val beatBuf = beatTensor.floatBuffer ?: fail("beat 张量不是 float32")
                val downBuf = downTensor.floatBuffer ?: fail("downbeat 张量不是 float32")
                beatBuf.get(beatOut, 0, WINDOW_FRAMES)
                downBuf.get(downOut, 0, WINDOW_FRAMES)
            }
        }
    }

    /** 先按名字找，再按下标兜底；找不到/类型不对时给出带输出名的可读错误。 */
    private fun tensorOf(result: OrtSession.Result, preferredName: String, index: Int): OnnxTensor {
        val byName = runCatching { result.get(preferredName).orElse(null) }.getOrNull()
        val value = byName
            ?: runCatching { result.get(index) }.getOrNull()
            ?: fail("模型输出里没有 $preferredName 张量（输出数=${result.size()}）")
        return value as? OnnxTensor
            ?: fail("模型输出 $preferredName 不是张量（实际 ${value.javaClass.simpleName}）")
    }

    override fun close() {
        runCatching { session?.close() }
        session = null
        inputName = null
        // OrtEnvironment 是进程级单例，不 close。
        environment = null
    }

    // ---- 模型文件 -----------------------------------------------------------

    /**
     * 把 asset 里的模型落到私有目录，返回可交给 ORT mmap 的文件。
     *
     * 用 `lastUpdateTime` 做版本标记：APK 升级（模型换了）就重拷一次，
     * 平时每次分析都是直接复用磁盘上的那份，不产生 21 MB 的拷贝。
     */
    private fun ensureModelFile(): File {
        val dir = File(appContext.filesDir, MODEL_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            error("无法创建模型目录：${dir.absolutePath}")
        }
        val target = File(dir, modelAsset)
        val stamp = File(dir, "$modelAsset.stamp")
        val current = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime
        }.getOrDefault(0L).toString()

        if (target.isFile && target.length() > MIN_MODEL_BYTES && stamp.isFile &&
            runCatching { stamp.readText() }.getOrNull() == current
        ) {
            return target
        }

        val part = File(dir, "$modelAsset.part")
        runCatching {
            appContext.assets.open(modelAsset).use { input ->
                FileOutputStream(part).use { output ->
                    input.copyTo(output, COPY_BUFFER)
                }
            }
        }.onFailure {
            part.delete()
            error("读取 assets/$modelAsset 失败：${it.message}")
        }
        if (part.length() <= MIN_MODEL_BYTES) {
            part.delete()
            error("assets/$modelAsset 内容异常（${part.length()} 字节）")
        }
        if (!part.renameTo(target)) {
            part.delete()
            error("模型落盘失败：${target.absolutePath}")
        }
        target.setLastModified(System.currentTimeMillis())
        runCatching { stamp.writeText(current) }
        Log.i(TAG, "模型已复制到 ${target.absolutePath}（${target.length()} 字节）")
        return target
    }

    private fun elementCount(tensor: OnnxTensor): Int {
        var count = 1L
        tensor.info.shape.forEach { count *= it }
        return if (count > Int.MAX_VALUE) -1 else count.toInt()
    }

    private fun fail(message: String, cause: Throwable? = null): Nothing {
        val detail = cause?.message?.takeIf { it.isNotBlank() }
        val text = if (detail == null) message else "$message：$detail"
        lastError = text
        Log.e(TAG, text, cause)
        throw IllegalStateException(text, cause)
    }

    companion object {
        private const val TAG = "FoliaBeat"

        const val MODEL_ASSET = "beat_this_int8.onnx"

        const val WINDOW_FRAMES = 1500
        const val N_MELS = 128

        val INPUT_SHAPE = longArrayOf(1, WINDOW_FRAMES.toLong(), N_MELS.toLong())
        const val INPUT_SIZE = WINDOW_FRAMES * N_MELS

        private const val MODEL_DIR = "models"
        private const val COPY_BUFFER = 1 shl 20

        /** 小于 1 MB 的「模型」只可能是占位文件 / LFS 指针，直接判失败。 */
        private const val MIN_MODEL_BYTES = 1L * 1024 * 1024
    }
}
