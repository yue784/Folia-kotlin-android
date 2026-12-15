package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.diorama.stepDioramaBeatCounter
import dev.folia.domain.lyrics.diorama.DioramaBeatCounter
import dev.folia.domain.lyrics.diorama.DioramaBeatTriggers

/**
 * 镜台用到的全局节拍时钟（上游 `services/beatFx/clock.ts` + `beatFxLive.ts` 的等价物）。
 *
 * 上游是一个模块级单例，由播放 RAF 每帧 `tickBeatFx` 推进；本端把它收成一个可变对象，由 GL 渲染
 * 线程每帧 [step] 推进。语义逐项对齐：
 *  - 事件表 = 落库节拍网格，downbeat 替换同位置的普通拍（无 accents 数据，故 uniform gain = trackScale = 1）；
 *  - [beatImpact] / [downbeatImpact] 两条包络按 160ms / 200ms 指数衰减，跨过的事件取 max；
 *  - 听到时间前跳 > 0.3s 或回退视为 seek，只重定位 cursor 不触发；暂停（[heardTime] = null）时只衰减、
 *    忘记 lastTime，恢复后重新同步；
 *  - [firedBeats] / [firedDownbeats] 单调只增（跨歌、跨 seek 都不清零），供 [DioramaBeatCounter] 差分；
 *  - 强度：上游 `setBeatFxIntensities(beatStrength, beatStrength)`，其中 beatStrength 来自
 *    `liveBeatEffectStrength(settings,'beats')`；本端以「智能动感开关 × 律动强度 × 2」镜像
 *    项目里 Tempera 的 `inkStrength = if (beatReactive) (beatIntensity * 2).coerceIn(0, 2) else 0` 先例。
 */
internal class DioramaBeatClock {

    /** 上游 `BeatFxEvent`：无 accents 时只有 t 与 kind，gain 恒等于 trackScale。 */
    data class Event(val t: Double, val kind: String)

    // ─── 时钟状态（对应 BeatFxClockState）────────────────────────────────────
    private var events: List<Event> = emptyList()
    private var cursor = 0
    private var lastTime: Double? = null
    private var rawBeatImpact = 0.0
    private var rawDownbeatImpact = 0.0
    private var rotationSign = 1
    private var firedBeats = 0
    private var firedDownbeats = 0
    private var lastFiredT: Double? = null
    private var lastBeat: Event? = null
    private var lastDownbeat: Event? = null
    private var trackScale = 1.0

    // ─── 实时层（对应 beatFxLive.ts 的模块变量）───────────────────────────────
    private var trackKey: String? = null
    private var intensityBeat = 0.0
    private var intensityDownbeat = 0.0
    private var holdUntilMs = 0L
    private var lastStepAtMs: Long? = null
    /** 最近一次 [step] 传入的墙钟毫秒；供无参 [isReadyNow] 使用（同一时钟源）。 */
    private var currentWallMs = 0L

    /** 供粒子场差分的计数器（上游 `stepDioramaBeatCounter` 的输入来自 `getBeatFxFiredCounts`）。 */
    private val beatCounter = DioramaBeatCounter()

    // ─── 常量（与 clock.ts 一致）─────────────────────────────────────────────
    companion object {
        const val BEAT_DECAY_MS = 160.0
        const val DOWNBEAT_DECAY_MS = 200.0
        const val SEEK_THRESHOLD_SEC = 0.3
        const val READY_HOLD_MS = 1500L

        /** 第一个时间严格大于 `time` 的事件下标（上游 `findNextBeatFxEvent` 的二分）。 */
        fun findNextEvent(events: List<Event>, time: Double): Int {
            var low = 0
            var high = events.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (events[mid].t <= time) low = mid + 1 else high = mid
            }
            return low
        }

        /**
         * 合并落库节拍网格（上游 `mergeBeatFxEvents` 的无 accents 分支）：downbeat 覆写同位置的普通拍，
         * 孤立的 downbeat 也保留，最后按时间升序。kt 的 `beatsMs` / `downbeatsMs` 为 Long 毫秒，这里转秒。
         */
        fun mergeEvents(beatsMs: List<Long>, downbeatsMs: List<Long>): List<Event> {
            val downbeatSet = downbeatsMs.toHashSet()
            val beatSet = beatsMs.toHashSet()
            val result = ArrayList<Event>(beatsMs.size + downbeatsMs.size)
            beatsMs.forEach { ms ->
                result += Event(
                    t = ms / 1000.0,
                    kind = if (downbeatSet.contains(ms)) "downbeat" else "beat",
                )
            }
            downbeatsMs.forEach { ms ->
                if (!beatSet.contains(ms)) result += Event(t = ms / 1000.0, kind = "downbeat")
            }
            result.sortBy { it.t }
            return result
        }

        /** 无 accents、无 impact 时每个事件的增益就是 trackScale（上游 `resolveBeatFxAccentGain`）。 */
        private fun accentGain(trackScale: Double): Double = trackScale
    }

    // ─── 实时层控制（对应 beatFxLive.ts 的导出函数）──────────────────────────

    /**
     * 切换曲目（上游 `beginBeatFxTrack`）：在 ready 状态下切歌会保持 [READY_HOLD_MS] 的就绪，
     * 换歌清掉事件表/cursor/lastTime/lastBeat/lastDownbeat，但 fired 计数与两条包络不清零。
     */
    fun beginTrack(key: String?, nowWallMs: Long) {
        val wasReady = isReady(nowWallMs)
        holdUntilMs = if (key != null && wasReady) maxOf(holdUntilMs, nowWallMs + READY_HOLD_MS) else 0L
        if (key != trackKey) {
            // 上游把 lastHeard 清成 {key:null,time:0}；本端无需补拍起点，故仅留占位。
        }
        trackKey = key
        events = emptyList()
        cursor = 0
        lastTime = null
        lastBeat = null
        lastDownbeat = null
    }

    /** 安装节拍表（上游 `setBeatFxEvents`）；曲目不一致时忽略，安装后下一帧重新同步而不补发历史事件。 */
    fun setEvents(key: String, beatsMs: List<Long>, downbeatsMs: List<Long>, nowWallMs: Long) {
        if (key != trackKey) return
        events = mergeEvents(beatsMs, downbeatsMs)
        trackScale = 1.0
        // 空表（新歌节拍尚未读库）不清切歌保持期：与上游只在拿到拍点时才 setBeatFxEvents 一致，
        // 否则切歌瞬间会从节拍帧掉回频段帧。真正的无拍曲目等 hold 到期后自然回到未就绪。
        if (events.isNotEmpty()) holdUntilMs = 0L
        lastTime = null
    }

    /**
     * 设置轻拍/重拍强度（上游 `setBeatFxIntensities(beatStrength, beatStrength)`）。
     * 上游 beatStrength 是「节拍效果在屏幕上的强度」；本端以智能动感开关 × 律动强度 × 2 映射，
     * 与 Tempera 的 `inkStrength` 先例一致。
     */
    fun setIntensities(beatReactive: Boolean, beatIntensity: Float) {
        val strength = if (beatReactive) (beatIntensity.toDouble() * 2.0).coerceIn(0.0, 2.0) else 0.0
        intensityBeat = strength
        intensityDownbeat = strength
    }

    /** 是否就绪（上游 `isBeatFxReady`）：有曲目且事件已安装，或仍在切歌保持期内。 */
    fun isReady(nowWallMs: Long): Boolean =
        trackKey != null && (events.isNotEmpty() || (holdUntilMs > 0L && nowWallMs < holdUntilMs))

    /** 用最近一次 step 的墙钟判定就绪（渲染帧内无墙钟参数时用）。 */
    fun isReadyNow(): Boolean = isReady(currentWallMs)

    // ─── 每帧推进（对应 tickBeatFx → stepBeatFxClock）────────────────────────

    /**
     * 推进一帧。
     *
     * @param heardTime 听者此刻听到的曲目秒（已扣输出延迟）；暂停/停止时为 null。
     * @param nowWallMs 墙钟毫秒（SystemClock.elapsedRealtime），只用于切歌保持期判定。
     */
    fun step(heardTime: Double?, nowWallMs: Long) {
        currentWallMs = nowWallMs
        val dtSec = if (lastStepAtMs == null) 0.0 else
            ((nowWallMs - lastStepAtMs!!).coerceAtLeast(0L)) / 1000.0
        val boundedDt = minOf(0.1, dtSec)
        lastStepAtMs = nowWallMs

        stepClock(this, heardTime, boundedDt)

        // 包络对外输出时乘强度（上游 beatImpact.set(state.beatImpact * intensities.beat)）。
        scaledBeatImpact = rawBeatImpact * intensityBeat
        scaledDownbeatImpact = rawDownbeatImpact * intensityDownbeat
    }

    /** 对外暴露的是「已乘强度」的包络（对应 `beatImpact.get()` / `downbeatImpact.get()`）。 */
    var scaledBeatImpact: Double = 0.0
        private set
    var scaledDownbeatImpact: Double = 0.0
        private set

    /** 差分出本帧新触发的拍（上游 `stepDioramaBeatCounter`）。 */
    fun consumeTriggers(): DioramaBeatTriggers =
        stepDioramaBeatCounter(beatCounter, firedBeats, firedDownbeats)

    /** resetKey 变化时重建计数器（synced=false，下一帧不补发历史拍）。 */
    fun resetCounter() {
        beatCounter.synced = false
        beatCounter.beats = 0
        beatCounter.downbeats = 0
    }

    /** 当前拍点强度（上游 `getBeatFxIntensities()`）；给离散涟漪缩放用。 */
    fun intensityOf(kind: String): Double = if (kind == "downbeat") intensityDownbeat else intensityBeat

    fun getLastDownbeat(): Event? = lastDownbeat
    fun getLastBeat(): Event? = lastBeat
    fun getTrackScale(): Double = trackScale

    /** 只读的单调触发计数（hop 选字用；不消费、不改变计数器状态）。 */
    fun firedBeats(): Int = firedBeats
    fun firedDownbeats(): Int = firedDownbeats

    /** 停表并清零两条包络（上游 `stopBeatFx`）；fired 计数保持单调。 */
    fun stop() {
        beginTrack(null, lastStepAtMs ?: 0L)
        rawBeatImpact = 0.0
        rawDownbeatImpact = 0.0
        scaledBeatImpact = 0.0
        scaledDownbeatImpact = 0.0
        lastStepAtMs = null
    }

    // ─── 纯时钟状态机（供单测直接调用，语义 = stepBeatFxClock）────────────────

    internal fun resetClockForTest(newEvents: List<Event>, scale: Double = 1.0) {
        events = newEvents
        trackScale = scale
        cursor = 0
        lastTime = null
        rawBeatImpact = 0.0
        rawDownbeatImpact = 0.0
        rotationSign = 1
    }

    /** 上游 `stepBeatFxClock`：推进包络、跨过的事件触发、seek 只重定位。 */
    internal fun stepClock(state: DioramaBeatClock, heardTime: Double?, dtSec: Double) {
        val dtMs = maxOf(0.0, dtSec) * 1000.0
        state.rawBeatImpact *= Math.exp(-dtMs / BEAT_DECAY_MS * 2.3)
        state.rawDownbeatImpact *= Math.exp(-dtMs / DOWNBEAT_DECAY_MS * 2.3)
        if (state.rawBeatImpact < 1e-4) state.rawBeatImpact = 0.0
        if (state.rawDownbeatImpact < 1e-4) state.rawDownbeatImpact = 0.0

        if (heardTime == null || !heardTime.isFinite()) {
            state.lastTime = null
            return
        }

        val previous = state.lastTime
        state.lastTime = heardTime
        val delta = if (previous == null) Double.NaN else heardTime - previous
        if (previous == null || delta < 0.0 || delta > SEEK_THRESHOLD_SEC) {
            state.cursor = findNextEvent(state.events, heardTime)
            return
        }

        while (state.cursor < state.events.size && state.events[state.cursor].t <= heardTime) {
            val event = state.events[state.cursor]
            state.cursor += 1
            val lateMs = maxOf(0.0, heardTime - event.t) * 1000.0
            val isDownbeat = event.kind == "downbeat"
            val gain = accentGain(state.trackScale)
            state.rawBeatImpact = maxOf(
                state.rawBeatImpact,
                gain * Math.exp(-lateMs / BEAT_DECAY_MS * 2.3),
            )
            state.rotationSign = -state.rotationSign
            state.lastFiredT = event.t
            if (isDownbeat) {
                state.rawDownbeatImpact = maxOf(
                    state.rawDownbeatImpact,
                    gain * Math.exp(-lateMs / DOWNBEAT_DECAY_MS * 2.3),
                )
                state.firedDownbeats += 1
                state.lastDownbeat = event
            } else {
                state.lastBeat = event
            }
            state.firedBeats += 1
        }
    }
}
