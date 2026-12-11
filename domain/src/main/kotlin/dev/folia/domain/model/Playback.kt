package dev.folia.domain.model

enum class PlaybackStatus { IDLE, PREPARING, PLAYING, PAUSED, ENDED, ERROR }

/**
 * 循环模式（G2）。语义与 PC 一致：
 *  - OFF：曲末停止；手动下一首越界不动；
 *  - ALL：曲末回到第 0 首继续；末首下一首回到第 0 首；
 *  - ONE：曲末重播当前曲（seek 0）；手动下一首仍切下一首。
 */
enum class RepeatMode { OFF, ALL, ONE }

/** 输出路由：调音策略与"诚实边界"文案都依赖它（蓝牙有损是物理事实，不假装无损）。 */
enum class OutputRoute { UNKNOWN, SPEAKER, WIRED, BLUETOOTH }

/**
 * UI 只读这一份快照。
 *
 * 迁移到 Media3 之后，[positionMs] / [bufferedPositionMs] 仍来自播放器的音频时钟，
 * 不是系统时间——全局不变量不变：任何界面时间都必须能追溯到已播帧数。
 *
 * [durationMs] 来自媒体自身（容器/解码器报告的时长），不是播放进度，
 * 所以它和 [positionMs] 不同源：前者是"这首有多长"，后者是"已经过了多久"。
 */
data class PlaybackSnapshot(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    /**
     * 播放意图（用户想不想播），区别于 [status]（当前实际在做什么）。
     *
     * 缓冲中（[PlaybackStatus.PREPARING]）用户可能「想播但还没出声」，也可能是「暂停着
     * 拖进度」。系统通知要靠它决定缓冲时显示暂停键（可取消等待）还是播放键。
     */
    val playWhenReady: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 已缓冲到的位置（毫秒）。本地文件通常等于时长；在线/慢盘时小于 [positionMs] 之后的点。 */
    val bufferedPositionMs: Long = 0,
    val currentTrack: Track? = null,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val xruns: Long = 0,
    val latencyMs: Int = 0,
    val outputRoute: OutputRoute = OutputRoute.UNKNOWN,
    /** 当前循环模式（OFF/ALL/ONE）。 */
    val repeatMode: RepeatMode = RepeatMode.OFF,
    /** 随机播放是否开启（原始顺序仍保留，关闭后恢复）。 */
    val shuffleEnabled: Boolean = false,
    /** 播放倍速；1 为原速。 */
    val playbackSpeed: Float = 1f,
    /** 最近一次失败/降级的可读原因；空串表示一切正常。只为诊断，不参与播放逻辑。 */
    val message: String = "",
) {
    val hasNext: Boolean
        get() = queueIndex >= 0 && (queueIndex + 1 < queueSize || repeatMode == RepeatMode.ALL)

    val hasPrevious: Boolean get() = queueIndex > 0
    val progress: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val bufferedProgress: Float
        get() = if (durationMs <= 0) 0f else (bufferedPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}
