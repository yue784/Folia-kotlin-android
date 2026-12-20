package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.diorama.SequencerState
import dev.folia.domain.lyrics.diorama.createSequencerState

/**
 * 连续隧道状态机的可变宿主（上游 `VisualizerDiorama.tsx` 的 seqRef 与各 ref 的集合）。
 *
 * 由 GL 渲染线程每帧推进：根据「听者当前行」追加/原地更新走廊段、检测切歌/循环转场、维护 sticky 的
 * globalIndex 与离场窗口。渲染器只读它，外壳（Compose）只通过 [pendingPrepared] 投递新的已提交快照。
 *
 * 线程约定：所有字段只在 GL 线程读写；[pendingPrepared] 由 Compose 线程写、GL 线程取（@Volatile）。
 */
internal class DioramaSequencerStateHolder {
    val sequencer: SequencerState = createSequencerState()

    /** sticky 的当前 GLOBAL 行号（相机/场景/粒子的共享读头）。 */
    var globalIndex: Int = 0
    /** 转场期间正在离开的 GLOBAL 行号；null 表示无转场。 */
    var transitionOutgoingIndex: Int? = null
    /** 每次切歌/循环 +1；相机据此启动转场飞行。 */
    var transitionEpoch: Int = 0

    // ─── 上游 VisualizerDiorama 的状态 ref ───────────────────────────────────
    var lastLocalIndex: Int = 0
    var hasEverActive: Boolean = false
    var lastActiveKey: String? = null
    var lastActiveLinesIdentity: Any? = null
    /** 转场结束的墙钟毫秒（上游 setTimeout 3200ms）；到点清 [transitionOutgoingIndex]。 */
    var transitionEndWallMs: Long = 0L

    /** Compose 线程投递、GL 线程消费的最新快照（null 表示尚无歌词可渲染）。 */
    @Volatile
    var pendingPrepared: DioramaPrepared? = null

    /** GL 线程当前在用的快照。 */
    var prepared: DioramaPrepared? = null

    fun reset() {
        sequencer.segments.clear()
        sequencer.nextGlobalStart = 0
        sequencer.revision += 1
        globalIndex = 0
        transitionOutgoingIndex = null
        transitionEpoch = 0
        lastLocalIndex = 0
        hasEverActive = false
        lastActiveKey = null
        lastActiveLinesIdentity = null
        transitionEndWallMs = 0L
    }
}
