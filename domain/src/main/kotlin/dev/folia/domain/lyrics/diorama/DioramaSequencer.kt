package dev.folia.domain.lyrics.diorama

/**
 * 3D 连续隧道状态机（上游 `dioramaSequencer.ts`）。
 *
 * 每首歌（或单曲循环的每一轮）是一条 graft 进同一世界的走廊段：新歌的走廊出生在离当前很远的
 * 偏移处（`pickTransitionOffset`），镜头飞过去完成转场。行号是跨段的 GLOBAL 序号，
 * 挂载窗口可以同时横跨两段（旧歌退入雾中、新歌从雾中浮现）。
 */
data class CorridorSegment(
    val key: String,
    /** 原始歌曲种子字符串（粒子种子用；数学种子是它的 hash）。 */
    val seedKey: String,
    val seed: Int,
    val round: Int,
    var lines: List<DioramaLine>,
    var frames: List<DioramaFrame>,
    val globalStart: Int,
    var span: Int,
    val placementOrigin: Vec3,
    var linesEpoch: Int = 0,
)

data class SequencerState(
    var segments: MutableList<CorridorSegment> = ArrayList(),
    var nextGlobalStart: Int = 0,
    /** 结构/行内容每次变更递增；渲染端据此判断几何缓存是否失效（不参与任何视觉计算）。 */
    var revision: Int = 0,
)

data class ResolvedGlobalLine(
    val segment: CorridorSegment,
    val localIndex: Int,
    val frame: DioramaFrame,
    val line: DioramaLine?,
)

fun createSequencerState(): SequencerState = SequencerState()

fun activeSegment(state: SequencerState): CorridorSegment? = state.segments.lastOrNull()

fun appendSegment(
    state: SequencerState,
    seed: String,
    lines: List<DioramaLine>,
    round: Int,
    placementOrigin: Vec3,
): CorridorSegment {
    val seedHash = DioramaConst.hashSeed(seed)
    val raw = buildDioramaPath(lines.size, seedHash)
    val frames = translateFrames(raw, placementOrigin)
    val span = maxOf(lines.size, 1)
    val segment = CorridorSegment(
        key = "$seed#$round",
        seedKey = seed,
        seed = seedHash,
        round = round,
        lines = lines,
        frames = frames,
        globalStart = state.nextGlobalStart,
        span = span,
        placementOrigin = placementOrigin,
        linesEpoch = 0,
    )
    state.segments.add(segment)
    state.nextGlobalStart += span
    state.revision += 1
    return segment
}

/** 歌词迟到时原地重建当前（最后一段）走廊：globalStart 不变，行 0 仍在原位置。 */
fun updateActiveSegmentLines(state: SequencerState, lines: List<DioramaLine>) {
    val seg = state.segments.lastOrNull() ?: return
    val raw = buildDioramaPath(lines.size, seg.seed)
    val span = maxOf(lines.size, 1)
    state.nextGlobalStart += span - seg.span
    seg.lines = lines
    seg.frames = translateFrames(raw, seg.placementOrigin)
    seg.span = span
    seg.linesEpoch += 1
    state.revision += 1
}

fun totalGlobalLines(state: SequencerState): Int = state.nextGlobalStart

fun resolveGlobal(state: SequencerState, globalIndex: Int): ResolvedGlobalLine? {
    for (segment in state.segments) {
        val localIndex = globalIndex - segment.globalStart
        if (localIndex in 0 until segment.span) {
            return ResolvedGlobalLine(
                segment = segment,
                localIndex = localIndex,
                frame = getFrame(segment.frames, localIndex),
                line = segment.lines.getOrNull(localIndex),
            )
        }
    }
    return null
}

/** 丢弃完全落在 `keepFromGlobal` 之后的段落（至少保留一段）。 */
fun pruneSegments(state: SequencerState, keepFromGlobal: Int) {
    if (state.segments.size <= 1) return
    val before = state.segments.size
    state.segments = state.segments.filterTo(ArrayList()) { segment ->
        segment.globalStart + segment.span - 1 >= keepFromGlobal
    }
    if (state.segments.size != before) state.revision += 1
}
