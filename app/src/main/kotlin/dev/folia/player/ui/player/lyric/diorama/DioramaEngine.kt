package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaLine
import dev.folia.domain.lyrics.diorama.DioramaWord
import dev.folia.domain.lyrics.diorama.Vec3
import dev.folia.domain.lyrics.diorama.activeSegment
import dev.folia.domain.lyrics.diorama.appendSegment
import dev.folia.domain.lyrics.diorama.getFrame
import dev.folia.domain.lyrics.diorama.pickTransitionOffset
import dev.folia.domain.lyrics.diorama.pruneSegments
import dev.folia.domain.lyrics.diorama.updateActiveSegmentLines
import dev.folia.domain.lyrics.diorama.createSequencerState
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 镜台的场景状态机（上游 `VisualizerDiorama.tsx` 提交门 + 幻影行 + sequencer + 转场的等价物）。
 *
 * 全部在 GL 渲染线程每帧 [tick] 推进，输入是 Compose 投递的歌词快照 [Input] 与渲染时钟 now（秒）。
 * 这样 currentLineIndex、提交门、转场都由同一条时间轴驱动，和上游的 RAF 语义一致，且无跨线程竞态。
 */
internal class DioramaEngine {
    /** Compose 线程投递的输入（@Volatile 由 View 持有；这里只在 GL 线程读快照）。 */
    data class Input(
        val seed: String,
        val lines: List<ParsedLyricLine>,
    )

    companion object {
        private const val INSTRUMENTAL_FRAMES = 96
        private const val INSTRUMENTAL_SECONDS_PER_FRAME = 5.0
        private const val INSTRUMENTAL_COMMIT_SECONDS = 2.0
        private const val READY_GRACE_MS = 8000L
        private const val TRANSITION_DURATION_MS = 3200L
        private const val PRUNE_MARGIN_BEHIND = 4
        private const val LOOP_RESTART_MAX_INDEX = 1
        private const val INTERLUDE_TEXT = "......"

        /** 幻影行（纯音乐）：96 行、每行 5s、block=i/4、block%3==2 为 chorus。 */
        fun buildPhantomLines(): List<ParsedLyricLine> = (0 until INSTRUMENTAL_FRAMES).map { i ->
            val block = i / 4
            val isChorus = block % 3 == 2
            ParsedLyricLine(
                startMs = (i * INSTRUMENTAL_SECONDS_PER_FRAME * 1000).toLong(),
                endMs = ((i + 1) * INSTRUMENTAL_SECONDS_PER_FRAME * 1000).toLong(),
                text = "",
                songPart = if (isChorus) "chorus" else "verse",
                isChorus = isChorus,
            )
        }

        private fun signature(lines: List<ParsedLyricLine>): String =
            if (lines.isEmpty()) "" else "${lines.size}|${lines.firstOrNull()?.text ?: ""}"

        /** 上游 findLatestActiveLineIndex：从末行往前找第一个 startTime<=time<=renderEnd。 */
        fun findActiveLineIndex(lines: List<ParsedLyricLine>, timeSec: Double): Int {
            val timeMs = (timeSec * 1000).toLong()
            for (i in lines.indices.reversed()) {
                val line = lines[i]
                if (timeMs < line.startMs) continue
                val renderEnd = renderEndMs(line)
                if (timeMs <= renderEnd) return i
            }
            return -1
        }

        private fun renderEndMs(line: ParsedLyricLine): Long {
            val lastWordEnd = line.words.lastOrNull()?.endMs ?: line.endMs
            return LyricGraphemeTiming.buildLineRenderHints(line.startMs, line.endMs, lastWordEnd).renderEndMs
        }
    }

    // ─── 帧间缓存（GL 线程独占）────────────────────────────────────────────────
    private var lastSigLines: List<ParsedLyricLine>? = null
    private var lastSigValue: String = ""
    private var committedSig: String = ""
    private var renderEndsLines: List<ParsedLyricLine>? = null
    private var renderEndsValues: LongArray = LongArray(0)
    private var convertedLinesIdentity: List<ParsedLyricLine>? = null
    private var convertedLines: List<DioramaPrepared.Line> = emptyList()

    // ─── 提交门状态 ───────────────────────────────────────────────────────────
    private var committedSeed: String? = null
    private var committedLines: List<ParsedLyricLine> = emptyList()
    private var committedLinesIdentity: Any? = null
    private var gateStartWallMs = 0L
    private var sawReset = false
    private var gateSeed: String? = null // 正在观察的新歌 seed

    // ─── 幻影读头状态 ─────────────────────────────────────────────────────────
    private var instrumentalSeed: String? = null

    /** 每次提交递增，用于构造新的 effectiveLines 实例（让 lyricsChanged 的身份比较可靠）。 */
    private var commitVersion = 0

    /** 重置（样式重挂载/设置重载）。 */
    fun reset() {
        committedSeed = null; committedLines = emptyList(); committedLinesIdentity = null
        gateStartWallMs = 0L; sawReset = false; gateSeed = null
        instrumentalSeed = null; commitVersion = 0
        lastSigLines = null; lastSigValue = ""; committedSig = ""
        renderEndsLines = null; renderEndsValues = LongArray(0)
        convertedLinesIdentity = null; convertedLines = emptyList()
    }

    private fun signatureFor(lines: List<ParsedLyricLine>): String {
        if (lines === lastSigLines) return lastSigValue
        val sig = signature(lines)
        lastSigLines = lines
        lastSigValue = sig
        return sig
    }

    /** 行渲染结束毫秒表：按列表身份缓存，避免每帧对每条被扫描的行重算渲染提示。 */
    private fun renderEndsFor(lines: List<ParsedLyricLine>): LongArray {
        if (lines === renderEndsLines) return renderEndsValues
        val ends = LongArray(lines.size) { renderEndMs(lines[it]) }
        renderEndsLines = lines
        renderEndsValues = ends
        return ends
    }

    private fun findActiveLineIndexCached(lines: List<ParsedLyricLine>, timeSec: Double): Int {
        val ends = renderEndsFor(lines)
        val timeMs = (timeSec * 1000).toLong()
        for (i in lines.indices.reversed()) {
            val line = lines[i]
            if (timeMs < line.startMs) continue
            if (timeMs <= ends[i]) return i
        }
        return -1
    }

    /**
     * 推进一帧，写入 holder（sequencer/globalIndex/转场）并返回当前渲染所需的 [Frame]。
     *
     * @param input 最新歌词快照（每次 tick 读同一份引用）
     * @param holder GL 线程持有的可变 sequencer 状态
     * @param now 播放时间秒
     * @param playing 是否播放
     * @param wallMs 墙钟毫秒（SystemClock.elapsedRealtime）
     */
    fun tick(
        input: Input?,
        holder: DioramaSequencerStateHolder,
        now: Double,
        playing: Boolean,
        wallMs: Long,
    ): Frame? {
        if (input == null) return null
        val seed = input.seed
        val incomingLines = input.lines

        // ── 提交门 ────────────────────────────────────────────────────────────
        val lyricsSig = signatureFor(incomingLines)
        if (committedSeed == null) {
            commit(seed, incomingLines)
        } else if (seed == committedSeed) {
            if (lyricsSig != committedSig) commit(seed, incomingLines)
        } else {
            // 新歌待提交
            if (lyricsSig.isNotEmpty()) {
                commit(seed, incomingLines)
            } else {
                if (gateSeed != seed) {
                    gateSeed = seed; gateStartWallMs = wallMs; sawReset = false
                }
                if (playing && now < 1.0) sawReset = true
                val capped = wallMs - gateStartWallMs >= READY_GRACE_MS
                if ((sawReset && now >= INSTRUMENTAL_COMMIT_SECONDS) || capped) {
                    commit(seed, incomingLines)
                }
            }
        }

        // ── 纯音乐幻影行 ──────────────────────────────────────────────────────
        val isInstrumental = committedLines.isEmpty()
        val effectiveLines: List<ParsedLyricLine>
        val effectiveLineIndex: Int
        if (isInstrumental) {
            if (instrumentalSeed != committedSeed) {
                instrumentalSeed = committedSeed
            }
            effectiveLines = phantomCache
            val idx = floor(max(0.0, now) / INSTRUMENTAL_SECONDS_PER_FRAME).toInt()
            effectiveLineIndex = min(max(idx, 0), INSTRUMENTAL_FRAMES - 1)
        } else {
            effectiveLines = committedLines
            val rawIdx = findActiveLineIndexCached(committedLines, now)
            val onInterlude = rawIdx >= 0 && committedLines.getOrNull(rawIdx)?.text == INTERLUDE_TEXT
            effectiveLineIndex = if (onInterlude) -1 else rawIdx
        }

        // ── sequencer 状态机 ──────────────────────────────────────────────────
        val seq = holder.sequencer
        val outgoingSeg = activeSegment(seq)
        val outgoingLocal = if (outgoingSeg != null) min(max(holder.lastLocalIndex, 0), outgoingSeg.span - 1) else 0
        val outgoingGlobal = if (outgoingSeg != null) outgoingSeg.globalStart + outgoingLocal else 0

        val seedKey = committedSeed ?: "diorama"
        val isNewSong = outgoingSeg == null || outgoingSeg.seedKey != seedKey
        val lyricsChanged = !isNewSong && outgoingSeg != null && holder.lastActiveLinesIdentity !== committedLinesIdentity
        val isLoopRestart = outgoingSeg != null && !isNewSong && effectiveLineIndex >= 0 &&
            effectiveLineIndex <= LOOP_RESTART_MAX_INDEX && holder.lastLocalIndex > effectiveLineIndex

        if (isNewSong) {
            val placementOrigin = if (outgoingSeg != null) {
                val anchor = getFrame(outgoingSeg.frames, outgoingLocal).position
                val off = pickTransitionOffset(DioramaConst.hashSeed(seedKey), holder.transitionEpoch + 1)
                Vec3(anchor.x + off.x, anchor.y + off.y, anchor.z + off.z)
            } else Vec3()
            appendSegment(seq, seedKey, convertLines(effectiveLines).map { it.view }, 0, placementOrigin)
        } else if (lyricsChanged) {
            updateActiveSegmentLines(seq, convertLines(effectiveLines).map { it.view })
        }

        val activeSeg = activeSegment(seq) ?: return null
        val keyChanged = activeSeg.key != holder.lastActiveKey
        val hadPrevious = holder.lastActiveKey != null
        if (keyChanged) {
            holder.lastActiveKey = activeSeg.key
            holder.lastLocalIndex = 0
            holder.hasEverActive = false
        }
        if (isLoopRestart) {
            holder.lastLocalIndex = 0
            holder.hasEverActive = false
        }
        val startingTransition = (keyChanged && hadPrevious) || isLoopRestart
        if (startingTransition) {
            holder.transitionEpoch += 1
            holder.transitionOutgoingIndex = outgoingGlobal
            holder.transitionEndWallMs = wallMs + TRANSITION_DURATION_MS
        }
        if (effectiveLineIndex >= 0) {
            holder.lastLocalIndex = effectiveLineIndex
            holder.hasEverActive = true
        }
        holder.lastActiveLinesIdentity = committedLinesIdentity

        val rawLocal = if (effectiveLineIndex >= 0) effectiveLineIndex else holder.lastLocalIndex
        val localPos = min(max(rawLocal, 0), max(activeSeg.span - 1, 0))
        holder.globalIndex = activeSeg.globalStart + localPos

        val activeOutgoing = if (startingTransition) outgoingGlobal else holder.transitionOutgoingIndex
        val pruneFrom = if (activeOutgoing != null) min(holder.globalIndex, activeOutgoing) else holder.globalIndex
        pruneSegments(seq, pruneFrom - PRUNE_MARGIN_BEHIND)

        // 转场到期：清离场窗口。
        if (holder.transitionOutgoingIndex != null && wallMs >= holder.transitionEndWallMs) {
            holder.transitionOutgoingIndex = null
        }

        return Frame(
            effectiveLines = effectiveLines,
            isInstrumental = isInstrumental,
            globalIndex = holder.globalIndex,
            transitionOutgoingIndex = holder.transitionOutgoingIndex,
            transitionActive = holder.transitionOutgoingIndex != null,
            version = commitVersion,
        )
    }

    private fun commit(seed: String, lines: List<ParsedLyricLine>) {
        committedSeed = seed
        committedLines = lines
        committedLinesIdentity = lines
        committedSig = signatureFor(lines)
        commitVersion += 1
        gateSeed = null
        sawReset = false
    }

    /**
     * 把解析行转成镜台秒制视图 + 渲染提示 + 字素时间线。
     *
     * 结果按输入列表身份缓存：有效的歌词列表只在提交门通过时整体替换，GL 线程逐帧读取同一份
     * 转换结果即可，不再每帧为整首歌的上千个词重建对象、重算渲染提示与字素切分。
     */
    fun convertLines(lines: List<ParsedLyricLine>): List<DioramaPrepared.Line> {
        if (lines === convertedLinesIdentity) return convertedLines
        val ends = renderEndsFor(lines)
        val result = ArrayList<DioramaPrepared.Line>(lines.size)
        for (i in lines.indices) {
            val line = lines[i]
            val view = DioramaLine(
                fullText = line.text,
                startTime = line.startMs / 1000.0,
                endTime = line.endMs / 1000.0,
                songPart = line.songPart ?: "",
                isChorus = line.isChorus,
                words = line.words.map { w -> DioramaWord(w.text, w.startMs / 1000.0, w.endMs / 1000.0) },
            )
            result.add(
                DioramaPrepared.Line(
                    parsed = line,
                    view = view,
                    renderEndMs = ends[i],
                    timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line),
                ),
            )
        }
        convertedLinesIdentity = lines
        convertedLines = result
        return result
    }

    /** 一帧的输出：交给外壳构造 DioramaPrepared 并渲染。 */
    data class Frame(
        val effectiveLines: List<ParsedLyricLine>,
        val isInstrumental: Boolean,
        val globalIndex: Int,
        val transitionOutgoingIndex: Int?,
        val transitionActive: Boolean,
        val version: Int,
    )

    private val phantomCache by lazy { buildPhantomLines() }
}
