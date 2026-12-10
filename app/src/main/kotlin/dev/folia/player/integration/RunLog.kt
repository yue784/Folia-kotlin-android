package dev.folia.player.integration

import android.content.Context
import android.os.Build
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用内运行日志（有界环形缓冲，**默认关闭**）。
 *
 * 为什么不用 logcat：用户没法连 adb，出问题时只能截图。这里只留**定位问题必需**的几类事件
 * （启动、服务、登录、播放换曲、异常），不记页面跳转和每个生命周期回调——那些一次就能写满。
 *
 * 三条硬约束：
 *  1. 关闭时 [log] 第一行就返回，缓冲连创建都不创建，**不占运行内存**；
 *  2. **任何情况下都不能把应用搞崩**：写日志本身包在 try/catch 里，出错就自动关闭自己。
 *     日志是给用户报问题用的，不该成为新的崩溃源；
 *  3. 上限 [CAPACITY] 条、单条 [MAX_MESSAGE] 字符，超出丢最旧的。
 */
object RunLog {

    enum class Level { I, W, E }

    private const val CAPACITY = 800
    private const val MAX_MESSAGE = 300
    private const val TAG = "FoliaRunLog"

    /**
     * 不受开关影响的"最后几步"：崩溃时 [CrashLog] 会把它写进崩溃文件。
     *
     * 只留 40 条短字符串（几 KB），换来的是"开着开着突然没了"时还能看到崩之前发生了什么——
     * 否则只有一段光秃秃的堆栈，连是切歌崩的还是退后台崩的都看不出来。
     */
    private const val MARKERS = 40

    private class Entry(val at: Long, val level: Level, val tag: String, val message: String)

    private val lock = Any()
    private val lineFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private val fileFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var enabled = false

    /** 只在开启时创建；关闭即置空，避免常驻占用。 */
    private var buffer: java.util.ArrayDeque<Entry>? = null
    private var enabledAt: Long = 0

    /** 崩溃前的时间线，始终保留最后 [MARKERS] 条。 */
    private var markers: java.util.ArrayDeque<Entry>? = null

    val isEnabled: Boolean get() = enabled

    /** 由设置页的「运行日志」开关驱动。 */
    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        try {
            synchronized(lock) {
                enabled = value
                if (value) {
                    // java.util.ArrayDeque 没有容量上限，靠 CAPACITY 自己丢旧的：
                    // 不预分配 800 格的数组，省下那点常驻内存。
                    buffer = java.util.ArrayDeque()
                    enabledAt = System.currentTimeMillis()
                } else {
                    buffer = null
                }
            }
        } catch (error: Throwable) {
            // 切开关都失败就干脆别记了，绝不让它影响界面。
            enabled = false
            buffer = null
            Log.w(TAG, "运行日志开关失败", error)
            return
        }
        if (value) i("RunLog", "运行日志已开启（上限 $CAPACITY 条）")
    }

    fun i(tag: String, message: String) = log(Level.I, tag, message)
    fun w(tag: String, message: String) = log(Level.W, tag, message)

    fun e(tag: String, message: String, error: Throwable? = null) = log(
        Level.E,
        tag,
        if (error == null) message else "$message: ${error.javaClass.simpleName}: ${error.message}",
    )

    fun log(level: Level, tag: String, message: String) {
        try {
            val text = if (message.length > MAX_MESSAGE) message.take(MAX_MESSAGE) + "…" else message
            val entry = Entry(System.currentTimeMillis(), level, tag, text)
            synchronized(lock) {
                // 先记进"最后几步"（开关关着也记）：崩溃文件靠它才有上下文。
                val ring = markers ?: java.util.ArrayDeque<Entry>().also { markers = it }
                while (ring.size >= MARKERS) ring.pollFirst()
                ring.addLast(entry)

                if (!enabled) return
                val current = buffer ?: return
                while (current.size >= CAPACITY) current.pollFirst()
                current.addLast(entry)
            }
        } catch (error: Throwable) {
            // 写不进去就自动关掉：不能让一条日志把主线程带走。
            enabled = false
            buffer = null
            Log.w(TAG, "运行日志写入失败，已自动关闭", error)
        }
    }

    /** 崩溃时写进崩溃文件的最后几步（开关关着也有）。 */
    fun tailLines(limit: Int = MARKERS): List<String> = runCatching {
        synchronized(lock) {
            markers?.toList()?.takeLast(limit)?.map { entry ->
                "${lineFormat.format(Date(entry.at))} ${entry.level.name}/${entry.tag}: ${entry.message}"
            }.orEmpty()
        }
    }.getOrDefault(emptyList())

    fun count(): Int = try {
        synchronized(lock) { buffer?.size ?: 0 }
    } catch (error: Throwable) {
        0
    }

    fun clear() {
        try {
            synchronized(lock) { buffer?.clear() }
        } catch (_: Throwable) {
        }
    }

    /**
     * 导出成可直接发回来的纯文本。
     *
     * 关闭状态下也返回一段带说明的头部，而不是空文件——避免用户以为"导出坏了"。
     */
    fun dump(context: Context): String {
        val snapshot = try {
            synchronized(lock) { buffer?.toList().orEmpty() }
        } catch (error: Throwable) {
            emptyList()
        }
        // 这里用局部 formatter：SimpleDateFormat 不是线程安全的，而 dump 可能和
        // 后台线程写日志撞在一起。
        val fileFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val lineFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        return try {
            buildString {
                appendLine("Folia 运行日志")
                appendLine("导出时间：${fileFormat.format(Date())}")
                appendLine("版本：${versionName(context)}（${versionCode(context)}）")
                appendLine(
                    "设备：${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} " +
                        "(API ${Build.VERSION.SDK_INT})",
                )
                appendLine(
                    if (enabled && snapshot.isNotEmpty()) {
                        "日志状态：已开启，${snapshot.size}/$CAPACITY 条"
                    } else {
                        "日志状态：未开启"
                    },
                )
                if (enabled && enabledAt > 0) appendLine("本次开启：${fileFormat.format(Date(enabledAt))}")
                appendLine("----------")
                if (snapshot.isEmpty()) {
                    appendLine("（完整日志未开启。下面是崩溃前保留的最后几步，够看崩在哪一步。）")
                    appendLine("----------")
                    synchronized(lock) { markers?.toList().orEmpty() }.forEach { entry ->
                        appendLine("${lineFormat.format(Date(entry.at))} ${entry.level.name}/${entry.tag}: ${entry.message}")
                    }
                } else {
                    snapshot.forEach { entry ->
                        append(lineFormat.format(Date(entry.at)))
                        append(' ')
                        append(entry.level.name)
                        append('/')
                        append(entry.tag)
                        append(": ")
                        appendLine(entry.message)
                    }
                }
            }
        } catch (error: Throwable) {
            "导出失败：${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"

    private fun versionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }.getOrNull() ?: 0L
}
