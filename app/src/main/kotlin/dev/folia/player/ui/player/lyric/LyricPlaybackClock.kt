package dev.folia.player.ui.player.lyric

import kotlin.math.abs

/**
 * 歌词渲染器共用的播放时钟：以播放器快照为锚点、逐帧外推的秒数。
 *
 * 播放器按几百毫秒一次的间隔推送 `positionMs`，是阶梯式跳变；而逐字动画、
 * 手写笔顺、镜头运镜都要连续时间。GL 渲染器在自己的循环里逐帧外推，
 * 既与上游 `currentTime.get()`（音频硬件时钟，连续）一致，又不产生 Compose 重组。
 *
 * 语义与 `rememberLyricClock` 相同：
 * - [anchor] 用新快照重设锚点；
 * - [advance] 每帧累加真实经过的时间（暂停时不调用）；
 * - 快照与外推值偏差超过 [resnapSec] 时视为 seek / 切歌，立即重锚。
 */
class LyricPlaybackClock(private val resnapSec: Double = 0.35) {

    /** 当前时钟（秒）。 */
    var seconds: Double = 0.0
        private set

    private var anchored = false

    /** 用播放器快照（秒）重锚。首次或大跳时立即对齐，小偏差忽略以免画面倒退。 */
    fun anchor(positionSec: Double) {
        if (!anchored || abs(positionSec - seconds) > resnapSec) {
            seconds = positionSec
            anchored = true
        }
    }

    /** 逐帧推进；[dtSec] 为这一帧真实经过的秒数（已 clamp）。 */
    fun advance(dtSec: Double) {
        if (dtSec > 0.0) seconds += dtSec
    }
}
