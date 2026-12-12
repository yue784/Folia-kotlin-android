package dev.folia.domain.playback

import kotlin.math.abs

/**
 * 全应用唯一的音频时钟。
 *
 * ## 语义
 * [positionMs] 返回**此刻用户耳朵里正在听到**的音频位置（毫秒，相对当前曲目起点）。
 * 它不是播放器上报的离散位置，而是以最近一次采样为锚点、按单调时钟外推出来的连续值。
 *
 * ## 为什么需要它
 * 播放器的 `currentPosition` 只能按轮询频率（50 ms）读取。直接拿它驱动逐字歌词、
 * 背景律动、拍点相位，得到的是一条 50 ms 一级的阶梯：画面跟着「跳」，拍点对不齐，
 * 歌词提前或滞后半拍。更糟的是各处消费方各自轮询、各自外推，互相之间还会漂移——
 * 同一个瞬间，歌词和动感看到的是两个时间。
 *
 * 所以这里收口成**一个**时钟：引擎是唯一写入者（每次轮询与关键状态变化各喂一次
 * 采样），其余所有消费方只读。读侧无锁（[anchor] 是不可变快照），可以在任意线程、
 * 任意帧率调用。
 *
 * ## 精度与边界
 *  - 外推用单调时钟（默认 [System.nanoTime]，不受系统时间调整影响）；
 *  - 最多外推 [MAX_EXTRAPOLATE_MS]：超过它说明采样停了（主线程被卡住），
 *    时钟就地冻结——宁可停半拍，也不要凭空冲到声音前面；
 *  - 暂停 / 缓冲（advancing 为 false）时不外推，停在锚点；
 *  - 倍速播放按 speed 线性外推，变速时不会与音频脱节；
 *  - 稳态下保留外推值、只吸收一小部分实测误差，避免轮询量化把时间拽成阶梯；
 *    误差超过 [SEEK_JUMP_MS] 视为 seek / 换曲，直接重新锚定。
 *
 * ## 线程模型
 * 写：主线程（引擎轮询、播控事件）。读：任意线程（Compose 组合、渲染、特征协程）。
 * 交接靠一个 volatile 的不可变 [Anchor]，读侧不加锁、不阻塞音频链路。
 */
class AudioClock(
    /** 单调纳秒时钟。单测可注入假时钟。 */
    private val nanoTime: () -> Long = System::nanoTime,
) {

    private data class Anchor(
        val positionMs: Long,
        val atNanos: Long,
        val playing: Boolean,
        val speed: Float,
        val advancing: Boolean,
    )

    @Volatile
    private var anchor = Anchor(
        positionMs = 0L,
        atNanos = 0L,
        playing = false,
        speed = 1f,
        advancing = false,
    )

    /**
     * 喂一次采样。引擎每轮询一次，以及 play / pause / seek / 换曲 / 变速时调用。
     *
     * @param positionMs 播放器上报的当前位置（已含音频输出延迟补偿）
     * @param playing    是否处于「想播」状态
     * @param speed      播放倍速
     * @param advancing  内容是否真的在推进（缓冲 / 卡顿时传 false）
     */
    fun onSample(positionMs: Long, playing: Boolean, speed: Float, advancing: Boolean = true) {
        val now = nanoTime()
        val prev = anchor
        val target = positionMs.coerceAtLeast(0L)
        val predicted = predict(prev, now)
        val delta = target - predicted
        val next = when {
            // 首帧 / 暂停→播放 / 缓冲→就绪：没有可信的外推基准，直接对齐实测。
            !prev.playing || !prev.advancing || !playing || !advancing -> target
            // 大跳变 = seek / 换曲，重新锚定。
            abs(delta) > SEEK_JUMP_MS -> target
            // 稳态：保留连续外推，只吸收一小部分误差，避免 50 ms 采样造成阶梯。
            else -> predicted + (delta * DRIFT_CORRECTION).toLong()
        }
        anchor = Anchor(
            positionMs = next.coerceAtLeast(0L),
            atNanos = now,
            playing = playing,
            speed = speed.coerceIn(MIN_SPEED, MAX_SPEED),
            advancing = advancing,
        )
    }

    /** 立刻把锚点定到某个位置（seek、换曲、恢复现场）。之后沿新锚点继续外推。 */
    fun seekTo(positionMs: Long) {
        val a = anchor
        anchor = a.copy(
            positionMs = positionMs.coerceAtLeast(0L),
            atNanos = nanoTime(),
        )
    }

    /**
     * 把时钟钉在某个位置并暂停外推。
     *
     * 用于「换曲 / 过渡开始 / 缓冲」：此时新流还没出声，若沿用上一首的 playing 状态
     * 继续外推，时间会在静音里往前跑。等新流真正 READY 后，引擎的采样会接管。
     */
    fun freezeAt(positionMs: Long) {
        anchor = Anchor(
            positionMs = positionMs.coerceAtLeast(0L),
            atNanos = nanoTime(),
            playing = false,
            speed = 1f,
            advancing = false,
        )
    }

    /** 当前位置（毫秒）。任意线程可调用，无锁、无分配。 */
    fun positionMs(): Long = predict(anchor, nanoTime())

    /** 不外推的锚点值：存档 / 诊断用，避免把外推误差写进恢复现场。 */
    fun rawPositionMs(): Long = anchor.positionMs

    /** 音频此刻是否真的在推进（已排除暂停与缓冲）。 */
    fun isPlaying(): Boolean = anchor.playing && anchor.advancing

    /** 当前倍速。 */
    fun speed(): Float = anchor.speed

    /** 归零（清空队列 / 释放时）。 */
    fun reset() {
        anchor = Anchor(0L, nanoTime(), playing = false, speed = 1f, advancing = false)
    }

    private fun predict(a: Anchor, now: Long): Long {
        if (!a.playing || !a.advancing) return a.positionMs
        val elapsedMs = (now - a.atNanos) / 1_000_000.0
        if (elapsedMs <= 0.0) return a.positionMs
        val advanced = (elapsedMs * a.speed).coerceAtMost(MAX_EXTRAPOLATE_MS.toDouble())
        return a.positionMs + advanced.toLong()
    }

    companion object {
        /**
         * 单次外推上限。
         *
         * 引擎正常 50 ms 采一次；超过 250 ms 还没有新采样，说明主线程卡了
         * （GC、布局、图片解码）。继续往前算会让画面「跑到声音前面」，
         * 不如冻住——恢复时新锚点会把时间拉回真实值。
         */
        const val MAX_EXTRAPOLATE_MS = 250L

        /** 实测与预测差超过它即视为 seek / 换曲，而不是采样抖动。 */
        private const val SEEK_JUMP_MS = 400L

        /** 稳态下每次采样吸收的误差比例。0.25 ≈ 0.5 s 收敛，肉眼看不到台阶。 */
        private const val DRIFT_CORRECTION = 0.25f

        private const val MIN_SPEED = 0.25f
        private const val MAX_SPEED = 4f
    }
}
