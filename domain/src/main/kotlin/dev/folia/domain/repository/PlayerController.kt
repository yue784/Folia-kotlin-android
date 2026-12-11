package dev.folia.domain.repository

import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * 播放控制契约。UI 与播放实现之间只存在这一个接口。
 *
 * 实现已从「JNI + C++ 引擎」切换为 Media3 ExoPlayer（见 engine 模块的 `Media3Player`），
 * 但契约本身保持与实现无关：它既可以被 ExoPlayer 实现，也可以被测试假件、
 * 将来的车载 / USB 输出插件实现。
 *
 * 队列属于播放语义，不属于界面：所以「下一首」在契约里，「列表怎么滚」在 UI 里。
 * 这样换实现、换 UI 都不会互相牵连。
 *
 * 与旧引擎的差异（迁移到 media3 后新增）：
 *  - [setPlaybackSpeed]：ExoPlayer 原生支持变速（含音高校正）；
 *  - [setShuffleEnabled]：随机播放交给播放器统一管理，和系统媒体控制一致；
 *  - [PlaybackSnapshot.bufferedPositionMs]：流式/慢盘时 UI 可画缓冲进度。
 */
interface PlayerController {
    /** UI 只读的状态快照；实现负责在播放线程更新它。 */
    val snapshot: StateFlow<PlaybackSnapshot>

    /**
     * 换队列并从 [startIndex] 开始播；[startIndex] 越界则只更新队列。
     *
     * [startPositionMs] 是「从这一首的第几毫秒开始」：恢复上次现场时用它，
     * 而不是先 setQueue 再 seekTo —— 后者会有一个瞬间把 0 位置发布出去，
     * 恢复后的第一次落盘就可能把旧位置覆盖成 0。
     */
    fun setQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        autoPlay: Boolean = true,
        startPositionMs: Long = 0L,
    )

    fun play()
    fun pause()
    fun toggle()

    fun next()
    fun previous()

    fun seekTo(positionMs: Long)

    /** 循环模式（G2）。实现把它映射到播放器的 repeat mode，曲末去向由播放器决定。 */
    fun setRepeatMode(mode: RepeatMode)

    /** 随机播放开关；关闭时应恢复原始队列顺序，而不是把当前顺序固化。 */
    fun setShuffleEnabled(enabled: Boolean)

    /** 播放倍速，1.0 为原速；实现负责夹到平台支持的区间（通常 0.25..4.0）。 */
    fun setPlaybackSpeed(speed: Float)

    /** 0..1；1 为原始音量。 */
    fun setVolume(volume: Float)

    /** 整份调音配方原子生效：不重启播放器、不打断音频回调。 */
    fun apply(prescription: Prescription)

    /**
     * 诊断：导出播放器当前状态与最近错误。
     * 默认空串——假件/插件不必实现；真实现用它回答「到底卡在哪一环」。
     */
    fun dumpDiagnostics(): String = ""

    /**
     * 用户清空了「音轨分析数据」。
     *
     * 实现必须丢弃内存里的特征索引：库已经空了，若仍拿旧 BPM/静音值去做对齐与裁剪，
     * 用户会觉得「清除了但没有任何变化」。默认空实现，假件不必关心。
     */
    fun onAnalysisCacheCleared() {}

    fun release()
}
