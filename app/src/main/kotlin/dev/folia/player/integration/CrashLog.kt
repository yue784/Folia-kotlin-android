package dev.folia.player.integration

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃落盘：把最后一次未捕获异常的堆栈写到 `files/last_crash.txt`。
 *
 * 为什么需要它：这个 App 的功能大多在触屏上"一进就崩"，而用户没法连 adb 抓 logcat。
 * 有了这份文件，设置 › 高级 › 开发者 里能直接看到堆栈，截图即可定位，不必再猜。
 *
 * 只做记录，不吞异常——原来没有 handler 时交回系统，行为不变；有 handler 时先写文件
 * 再转交，保证系统的崩溃流程（杀进程、上报）照常。
 */
object CrashLog {

    private const val FILE_NAME = "last_crash.txt"

    /** 只保留最近一次崩溃的前 [MAX_CHARS] 个字符：够看堆栈顶几帧，也不会把文件写爆。 */
    private const val MAX_CHARS = 8000

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(appContext, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching {
        val file = File(context.filesDir, FILE_NAME)
        if (file.isFile) file.readText().ifBlank { null } else null
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        // 运行日志开着时，把崩溃也记一笔，导出时能和崩溃前后的事件对上时间线。
        RunLog.e("Crash", "线程 ${thread.name} 未捕获异常", error)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        // Compose 的异常栈以框架帧开头，截图前 1800 字符根本看不到自己的代码。
        // 所以把 dev.folia 的帧单独提到最前面，截图第一屏就能定位到文件与行号。
        val appFrames = error.stackTrace
            .filter { it.className.startsWith("dev.folia") }
            .take(8)
        val body = buildString {
            appendLine("时间：$stamp")
            appendLine("版本：${versionName(context)}")
            appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL} / API ${Build.VERSION.SDK_INT}")
            appendLine("线程：${thread.name}")
            appendLine("异常：${error.javaClass.name}: ${error.message?.take(300)}")
            if (appFrames.isNotEmpty()) {
                appendLine()
                appendLine("业务帧：")
                appFrames.forEach { appendLine("  at $it") }
            }
            // 崩溃前最后几步：只有堆栈时，"开着开着突然没了"根本看不出崩在切歌、退后台还是刷列表。
            val timeline = RunLog.tailLines(30)
            if (timeline.isNotEmpty()) {
                appendLine()
                appendLine("崩溃前最后 ${timeline.size} 步：")
                timeline.forEach { appendLine("  $it") }
            }
            appendLine()
            appendLine("完整堆栈：")
            appendLine(error.stackTraceToString())
        }.take(MAX_CHARS)
        File(context.filesDir, FILE_NAME).writeText(body)
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"
}
