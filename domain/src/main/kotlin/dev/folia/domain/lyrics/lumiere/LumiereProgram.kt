package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiParagraphs
import dev.folia.domain.lyrics.hanabi.ParagraphKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 上游 `program.ts` / `lumiereProgram.ts` / `lumiereTransitions.ts` / `lumiereSeamless.ts` 的 Kotlin 移植：
 * 绘光的切块、选光位、整首编译与段落转场。
 *
 * 纯数据，不碰 GL：同样的歌词与种子永远得到同样的程序。
 */

/** 切块参数。 */
data class LumiereParams(
    /** 一个镜头最长多少秒（两行合成一个镜头时的上限）。 */
    val maxShotDuration: Double = 7.0,
    /** 一个镜头最多几行。 */
    val maxLinesPerShot: Int = 2,
    /** 一行本身长于这么多秒就单独成镜头。 */
    val longLine: Double = 3.6,
    /** 行与行之间空隙超过这么多秒出间奏镜头。 */
    val bridgeGap: Double = 4.0,
)

/** 最近用过的几个光位不马上再用。 */
private const val RECENT = 3

/** 间奏镜头偏向的族。 */
private val BRIDGE_FAMILIES = listOf("motes", "astral", "zenith")

private val MOODS_BY_KIND: Map<ParagraphKind, List<LumiereMood>?> = mapOf(
    ParagraphKind.CHORUS to listOf(LumiereMood.LOUD, LumiereMood.NEUTRAL),
    ParagraphKind.LIFT to listOf(LumiereMood.LOUD, LumiereMood.NEUTRAL),
    ParagraphKind.VERSE to listOf(LumiereMood.QUIET, LumiereMood.NEUTRAL),
    ParagraphKind.BREATH to listOf(LumiereMood.QUIET, LumiereMood.NEUTRAL),
    ParagraphKind.OUTRO to listOf(LumiereMood.QUIET),
    ParagraphKind.BREAK to null,
)

/** 显式 energy：低能量排除喧哗的光位，高能量排除安静的，中段不限。 */
fun moodsForEnergy(energy: Double): List<LumiereMood>? = when {
    energy < 0.33 -> listOf(LumiereMood.QUIET, LumiereMood.NEUTRAL)
    energy < 0.66 -> null
    else -> listOf(LumiereMood.NEUTRAL, LumiereMood.LOUD)
}

/** 选光位的链：跨段落保留。 */
class LumiereChain(
    var recent: List<String> = emptyList(),
    var family: String? = null,
)

data class LumiereShot(
    val id: String,
    val kind: String,
    /** 覆盖的歌词行（全曲行序号）；间奏镜头为空。 */
    val lineIndices: List<Int>,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val isBridge: Boolean,
)

data class LumiereParagraph(
    val id: String,
    /** 在程序里的序号。 */
    val index: Int,
    val kind: ParagraphKind,
    val boundary: HanabiParagraphs.Boundary,
    val startTime: Double,
    val endTime: Double,
    /** 最后一行的视觉结束时间；没有歌词的间奏段等于 endTime。 */
    val lyricEndTime: Double,
    val lineIndices: List<Int>,
    val lines: List<HanabiLine>,
    val shots: List<LumiereShot>,
    val transitionOut: LumiereTransitionOut?,
    /** 这个单元是段落的开头（星空点亮的开场只在这里播放）。 */
    val opening: Boolean,
    /** 轨迹过渡把整首歌并成一个单元时，原来各段落的范围（运镜按段落往返推拉）。 */
    val sections: List<LumiereSection>? = null,
)

data class LumiereTransitionOut(
    val kind: LumiereTransitionKind,
    val startTime: Double,
    val endTime: Double,
)

data class LumiereSection(val startTime: Double, val endTime: Double, val kind: ParagraphKind)

// ─── 转场 ──────────────────────────────────────────────────────────────

enum class LumiereTransitionKind(val key: String, val label: String) {
    LIGHTS_OUT("lights-out", "熄灯"),
    FLARE_CUT("flare-cut", "闪白"),
    FOCUS_PULL("focus-pull", "拉焦"),
}

data class LumiereTransitionFrame(
    val alpha: Double,
    val scale: Double,
    /** 模糊强度（逻辑像素）。 */
    val blur: Double,
)

private fun smooth(value: Double): Double {
    val t = min(1.0, max(0.0, value))
    return t * t * (3.0 - 2.0 * t)
}

/** 段落边界处的时长；gap 为两段之间的空隙（下一段开始 − 这一段最后一行唱完）。 */
fun lumiereTransitionDuration(kind: LumiereTransitionKind, gap: Double): Double = when (kind) {
    LumiereTransitionKind.FOCUS_PULL -> min(0.6, max(0.35, if (gap > 0) gap * 0.5 else 0.45))
    else -> min(1.1, max(0.5, if (gap > 0) gap * 0.6 else 0.8))
}

/**
 * 某一时刻在画的段落层与各自的转场帧（透明度 / 以画面中心为原点的缩放 / 模糊强度）。
 * 移植自上游 `lumiereSceneFrames.ts`：通常只有当前段落一层，段落边界后的进入窗口里
 * 上一段停在出场终点帧在下层淡出、当前段套入场帧在上层淡入。
 */
data class LumiereLayerFrame(
    val index: Int,
    val alpha: Double,
    val scale: Double,
    /** 模糊强度（逻辑像素，对齐上游 BlurFilter 的 strength）。 */
    val blur: Double,
)

data class LumiereSceneFrames(
    val activeIndex: Int,
    /** 从下往上画的层。 */
    val layers: List<LumiereLayerFrame>,
)

/** 段落出场帧：`transitionOut` 窗口里套 `resolveFrame('exit')`；熄灯（lights-out）外层 alpha 保持 1，变暗交给场景自己的收光。 */
private fun lumiereExitFrame(program: LumiereProgram, index: Int, time: Double): LumiereTransitionFrame {
    val out = program.paragraphs.getOrNull(index)?.transitionOut
        ?: return LumiereTransitionFrame(alpha = 1.0, scale = 1.0, blur = 0.0)
    if (time < out.startTime) return LumiereTransitionFrame(alpha = 1.0, scale = 1.0, blur = 0.0)
    val progress = (time - out.startTime) / max(out.endTime - out.startTime, 1e-3)
    val frame = lumiereTransitionFrame(out.kind, false, progress)
    return if (out.kind == LumiereTransitionKind.LIGHTS_OUT) frame.copy(alpha = 1.0) else frame
}

/**
 * 某一时刻的段落层与转场帧（纯函数）。
 * `transitionsEnabled=false` 时段落之间硬切；没有段落时 layers 为空。
 */
fun resolveLumiereSceneFrames(
    program: LumiereProgram,
    time: Double,
    transitionsEnabled: Boolean,
): LumiereSceneFrames {
    if (program.paragraphs.isEmpty()) return LumiereSceneFrames(-1, emptyList())
    val activeIndex = program.paragraphIndexAt(time)
    if (!transitionsEnabled) {
        return LumiereSceneFrames(activeIndex, listOf(LumiereLayerFrame(activeIndex, 1.0, 1.0, 0.0)))
    }
    val paragraph = program.paragraphs[activeIndex]
    val current = lumiereExitFrame(program, activeIndex, time)
    val layers = ArrayList<LumiereLayerFrame>(2)
    val previousOut = if (activeIndex > 0) program.paragraphs[activeIndex - 1].transitionOut else null
    if (previousOut != null) {
        val enterDuration = resolveLumiereEnterDuration(previousOut.kind, previousOut.startTime, previousOut.endTime)
        val progress = (time - paragraph.startTime) / enterDuration
        if (progress >= 0.0 && progress < 1.0) {
            val enter = lumiereTransitionFrame(previousOut.kind, true, progress)
            val weight = lumiereSmooth(progress)
            // 上一段停在出场终点那一帧，随进入进度淡掉。
            val peak = lumiereExitFrame(program, activeIndex - 1, previousOut.endTime)
            if (peak.alpha * (1.0 - weight) > 0.002) {
                layers += LumiereLayerFrame(
                    index = activeIndex - 1,
                    alpha = peak.alpha * (1.0 - weight),
                    scale = peak.scale,
                    blur = peak.blur,
                )
            }
            layers += LumiereLayerFrame(
                index = activeIndex,
                alpha = min(enter.alpha, weight) * current.alpha,
                scale = enter.scale * current.scale,
                blur = max(enter.blur, current.blur),
            )
            return LumiereSceneFrames(activeIndex, layers)
        }
    }
    layers += LumiereLayerFrame(activeIndex, current.alpha, current.scale, current.blur)
    return LumiereSceneFrames(activeIndex, layers)
}

/** 进入阶段时长的钳制（进入时长 = 上一段转场窗口的长度钳在这个区间里）。 */
fun lumiereEnterClamp(kind: LumiereTransitionKind): Pair<Double, Double> = when (kind) {
    LumiereTransitionKind.FOCUS_PULL -> Pair(0.3, 0.6)
    else -> Pair(0.4, 0.9)
}

/** exit：0 → 1 走向边界；enter：0 → 1 离开边界。 */
fun lumiereTransitionFrame(kind: LumiereTransitionKind, phaseIsEnter: Boolean, progress: Double): LumiereTransitionFrame {
    // 越靠近边界 near 越大。
    val near = if (phaseIsEnter) 1.0 - smooth(progress) else smooth(progress)
    return when (kind) {
        LumiereTransitionKind.LIGHTS_OUT -> LumiereTransitionFrame(alpha = 1.0 - near, scale = 1.0, blur = 0.0)
        LumiereTransitionKind.FLARE_CUT -> LumiereTransitionFrame(
            alpha = 1.0 - 0.35 * near * near,
            scale = 1.0 + 0.03 * near,
            blur = 7.0 * near * near,
        )
        LumiereTransitionKind.FOCUS_PULL -> LumiereTransitionFrame(alpha = 1.0, scale = 1.0 + 0.015 * near, blur = 12.0 * near)
    }
}

/** 进入阶段的时长：上一段 transitionOut 窗口的长度钳在转场的钳制区间里。 */
fun resolveLumiereEnterDuration(kind: LumiereTransitionKind, startTime: Double, endTime: Double): Double {
    val (minValue, maxValue) = lumiereEnterClamp(kind)
    return max(minValue, min(maxValue, endTime - startTime))
}

/** 选转场：不与这个模式上一次选的相同，按 (seed, 段落序号) 散列确定。 */
fun chooseLumiereTransition(seed: String, paragraphIndex: Int, previous: LumiereTransitionKind?): LumiereTransitionKind {
    val choices = LumiereTransitionKind.entries.filter { it != previous }
    var hash = 0
    for (char in "$seed:$paragraphIndex:transition") hash = hash * 31 + char.code
    return choices[abs(hash) % choices.size]
}

// ─── 切块 ──────────────────────────────────────────────────────────────

class Group(val lines: MutableList<HanabiParagraphs.StructureLine>)

/** 切块：短行两两合成一个镜头（不超过时长上限），长行单独成镜头。 */
fun groupLines(lines: List<HanabiParagraphs.StructureLine>, params: LumiereParams): List<Group> {
    val groups = ArrayList<Group>()
    for (line in lines) {
        val duration = line.renderEndTime - line.line.start
        val last = groups.lastOrNull()
        val lastStart = last?.lines?.firstOrNull()?.line?.start ?: 0.0
        val lastLong = last?.let {
            it.lines.size == 1 && (it.lines[0].renderEndTime - lastStart) >= params.longLine
        } ?: true
        if (
            last != null && !lastLong && duration < params.longLine &&
            last.lines.size < params.maxLinesPerShot && line.renderEndTime - lastStart <= params.maxShotDuration
        ) {
            last.lines += line
        } else {
            groups += Group(mutableListOf(line))
        }
    }
    return groups
}

class PlannedShot(
    val lines: List<HanabiParagraphs.StructureLine>,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val isBridge: Boolean,
)

/**
 * 镜头的时间：每个镜头从它的第一行开始（段首镜头从段落开始），到下一个镜头开始为止；
 * 行后的空隙超过 bridgeGap 时，镜头在行唱完后 0.6 秒收住，空隙交给间奏镜头。
 */
fun planShots(
    lines: List<HanabiParagraphs.StructureLine>,
    paragraphStart: Double,
    paragraphEnd: Double,
    params: LumiereParams,
): List<PlannedShot> {
    val groups = groupLines(lines, params)
    val shots = ArrayList<PlannedShot>()
    groups.forEachIndexed { index, group ->
        val start = if (index == 0) min(paragraphStart, group.lines[0].line.start) else group.lines[0].line.start
        val lyricEnd = group.lines.maxOf { it.renderEndTime }
        val nextStart = groups.getOrNull(index + 1)?.lines?.firstOrNull()?.line?.start ?: paragraphEnd
        if (nextStart - lyricEnd >= params.bridgeGap) {
            val end = lyricEnd + 0.6
            shots += PlannedShot(group.lines, start, end, lyricEnd, isBridge = false)
            shots += PlannedShot(emptyList(), end, nextStart, nextStart, isBridge = true)
        } else {
            shots += PlannedShot(group.lines, start, max(nextStart, lyricEnd), min(lyricEnd, nextStart), isBridge = false)
        }
    }
    if (groups.isEmpty() && paragraphEnd > paragraphStart) {
        shots += PlannedShot(emptyList(), paragraphStart, paragraphEnd, paragraphEnd, isBridge = true)
    }
    return shots
}

/**
 * 选光位：全部光位 → 间奏限定族 → mood → 避开最近用过的与上一个的族，每一步筛空了就退回上一步。
 * energy 为 null 时按段落性质定 mood。
 */
fun castShot(
    seed: String,
    paragraphIndex: Int,
    shotIndex: Int,
    kind: ParagraphKind,
    isBridge: Boolean,
    chain: LumiereChain,
    energy: Double? = null,
): String {
    var candidates: List<String> = LumiereCatalog.kinds
    /** 按条件收窄；收窄后少于 atLeast 个就不收（族还不全时，避开同族会变成两族来回交替）。 */
    fun narrow(keep: (String) -> Boolean, atLeast: Int = 1) {
        val next = candidates.filter(keep)
        if (next.size >= atLeast) candidates = next
    }
    val moods = if (energy == null) MOODS_BY_KIND[kind] else moodsForEnergy(energy)
    if (isBridge) {
        narrow(keep = { kind ->
            val profile = LumiereCatalog.profileOf(kind)
            profile.family in BRIDGE_FAMILIES && profile.mood != LumiereMood.LOUD
        })
    }
    if (moods != null) narrow(keep = { LumiereCatalog.profileOf(it).mood in moods })
    narrow(keep = { it !in chain.recent })
    val family = chain.family
    if (family != null) narrow(keep = { LumiereCatalog.profileOf(it).family != family }, atLeast = 3)
    val random = LumiereRng("$seed:$paragraphIndex:$shotIndex:cast")
    return candidates[(random.next() * candidates.size).toInt().coerceIn(0, candidates.lastIndex)]
}

/** 选定之后更新 chain（跨段落保留）。 */
fun advanceChain(chain: LumiereChain, kind: String) {
    chain.recent = (chain.recent + kind).takeLast(RECENT)
    chain.family = LumiereCatalog.profileOf(kind).family
}

// ─── 整曲编译 ──────────────────────────────────────────────────────────

/** 与上一段之间空隙超过这么多秒，才重新播放星空点亮的开场。 */
const val LUMIERE_REOPEN_GAP = 2.5

/** 纯音乐缺省时长、每段时长与每个间奏镜头的目标时长（秒）。 */
private const val INSTRUMENTAL_DURATION = 480.0
private const val INSTRUMENTAL_PARAGRAPH = 32.0
private const val BRIDGE_SHOT = 10.0
/** 间奏镜头长于这么多秒就切成几个（一个光位挂太久会显得停住）。 */
private const val BRIDGE_SPLIT = 16.0

class LumiereProgram(
    val seed: String,
    /** 没有歌词，整首都是间奏镜头。 */
    val instrumental: Boolean,
    val paragraphGapThreshold: Double,
    /** 最后一个段落的结束时间（整个程序覆盖 [0, duration]）。 */
    val duration: Double,
    /** 最后一行唱完的时刻（片尾卡从这里开始）；纯音乐为 null。 */
    val lyricEndTime: Double?,
    val paragraphs: List<LumiereParagraph>,
) {
    /** 时刻 time 所在的段落序号（第一段之前算第一段，最后一段之后算最后一段）。 */
    fun paragraphIndexAt(time: Double): Int {
        for (index in paragraphs.indices.reversed()) {
            if (time >= paragraphs[index].startTime) return index
        }
        return 0
    }
}

private class ParagraphPlan(
    val lines: List<HanabiParagraphs.StructureLine>,
    val kind: ParagraphKind,
    val boundary: HanabiParagraphs.Boundary,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
)

/** 把过长的间奏镜头等分成约 BRIDGE_SHOT 秒的几段。 */
private fun splitLongBridges(shots: List<PlannedShot>): List<PlannedShot> = shots.flatMap { shot ->
    val length = shot.endTime - shot.startTime
    if (!shot.isBridge || length <= BRIDGE_SPLIT) return@flatMap listOf(shot)
    val count = max(2, (length / BRIDGE_SHOT).roundToInt())
    (0 until count).map { index ->
        val startTime = shot.startTime + length * index / count
        val endTime = if (index == count - 1) shot.endTime else shot.startTime + length * (index + 1) / count
        PlannedShot(emptyList(), startTime, endTime, endTime, isBridge = true)
    }
}

private class LyricPlan(
    val plans: List<ParagraphPlan>,
    val paragraphGapThreshold: Double,
    val lyricEndTime: Double,
    val programEnd: Double,
)

/** 有歌词时的段落计划：可选的前奏段 + 分段结果，首尾相接铺到 programEnd。 */
private fun planLyricParagraphs(lines: List<HanabiLine>, params: LumiereParams, duration: Double?): LyricPlan {
    val structure = HanabiParagraphs.buildStructureLines(lines)
    val threshold = HanabiParagraphs.resolveGapThreshold(lines)
    val drafts = HanabiParagraphs.draftParagraphs(structure, threshold)
    val lyricEndTime = structure.maxOf { it.renderEndTime }
    val programEnd = max(lyricEndTime, duration ?: 0.0)
    val firstStart = structure.first().line.start
    val plans = ArrayList<ParagraphPlan>()
    // 前奏够长（≥ bridgeGap）时单独成一个间奏段：星空开场在 0 秒播放，前奏里有光，第一句不再从全黑开始。
    val intro = firstStart >= params.bridgeGap
    if (intro) {
        plans += ParagraphPlan(emptyList(), ParagraphKind.BREAK, HanabiParagraphs.Boundary.INTRO, 0.0, firstStart, firstStart)
    }
    drafts.forEachIndexed { index, draft ->
        val next = drafts.getOrNull(index + 1)
        plans += ParagraphPlan(
            lines = draft.lines,
            kind = HanabiParagraphs.classifyParagraph(draft.lines, index, drafts.size),
            boundary = draft.boundary,
            startTime = if (index == 0 && !intro) min(0.0, firstStart) else draft.lines.first().line.start,
            endTime = next?.lines?.firstOrNull()?.line?.start ?: programEnd,
            lyricEndTime = draft.lines.last().renderEndTime,
        )
    }
    return LyricPlan(plans, threshold, lyricEndTime, programEnd)
}

/** 纯音乐的段落计划：duration 等分成约 INSTRUMENTAL_PARAGRAPH 秒的段落。 */
private fun planInstrumentalParagraphs(duration: Double): List<ParagraphPlan> {
    val count = max(1, (duration / INSTRUMENTAL_PARAGRAPH).roundToInt())
    return (0 until count).map { index ->
        val startTime = duration * index / count
        val endTime = if (index == count - 1) duration else duration * (index + 1) / count
        ParagraphPlan(
            lines = emptyList(),
            kind = ParagraphKind.BREAK,
            boundary = if (index == 0) HanabiParagraphs.Boundary.SONG_START else HanabiParagraphs.Boundary.INSTRUMENTAL,
            startTime = startTime,
            endTime = endTime,
            lyricEndTime = endTime,
        )
    }
}

/**
 * 编译整首歌。lines 是统一歌词（按时间排序），seed 缺省为 "lumiere"。
 * options.duration 为歌曲总时长（秒）；seamless 为轨迹过渡（整首编成一个单元）。
 */
fun compileLumiereProgram(
    lines: List<HanabiLine>,
    seed: String? = null,
    params: LumiereParams = LumiereParams(),
    duration: Double? = null,
    seamless: Boolean = false,
): LumiereProgram {
    val resolvedSeed = seed ?: "lumiere"
    val instrumental = lines.isEmpty()
    val lyric = if (instrumental) null else planLyricParagraphs(lines, params, duration)
    val instrumentalDuration = max(1.0, if (duration != null && duration > 0) duration else INSTRUMENTAL_DURATION)
    val plans = lyric?.plans ?: planInstrumentalParagraphs(instrumentalDuration)

    val chain = LumiereChain()
    var previousTransition: LumiereTransitionKind? = null
    val paragraphs = plans.mapIndexed { index, plan ->
        val planned = splitLongBridges(planShots(plan.lines, plan.startTime, plan.endTime, params))
        val shots = planned.mapIndexed { shotIndex, shot ->
            val kind = castShot(
                seed = resolvedSeed,
                paragraphIndex = index,
                shotIndex = shotIndex,
                kind = plan.kind,
                isBridge = shot.isBridge,
                chain = chain,
            )
            advanceChain(chain, kind)
            LumiereShot(
                id = "p$index-lu$shotIndex",
                kind = kind,
                lineIndices = shot.lines.map { it.sourceIndex },
                startTime = shot.startTime,
                endTime = shot.endTime,
                lyricEndTime = shot.lyricEndTime,
                isBridge = shot.isBridge,
            )
        }

        // 段落转场：结束在下一段开始（= 本段 endTime），时长按与下一段之间的空隙定。
        val next = plans.getOrNull(index + 1)
        var transitionOut: LumiereTransitionOut? = null
        if (next != null) {
            val kind = chooseLumiereTransition(resolvedSeed, index, previousTransition)
            previousTransition = kind
            val gap = next.startTime - plan.lyricEndTime
            transitionOut = LumiereTransitionOut(
                kind = kind,
                startTime = max(plan.startTime, plan.endTime - lumiereTransitionDuration(kind, gap)),
                endTime = plan.endTime,
            )
        }

        // 星空点亮的开场只在第一段、或与上一段唱完之间有明显空隙时播放；否则每段都从全黑重来，太频繁。
        val previous = plans.getOrNull(index - 1)
        val opening = previous == null || plan.startTime - previous.lyricEndTime >= LUMIERE_REOPEN_GAP
        val lineIndices = plan.lines.map { it.sourceIndex }
        LumiereParagraph(
            id = "lumiere-p$index",
            index = index,
            kind = plan.kind,
            boundary = plan.boundary,
            startTime = plan.startTime,
            endTime = plan.endTime,
            lyricEndTime = plan.lyricEndTime,
            lineIndices = lineIndices,
            lines = lineIndices.map { lines[it] },
            shots = shots,
            transitionOut = transitionOut,
            opening = opening,
        )
    }

    return LumiereProgram(
        seed = resolvedSeed,
        instrumental = instrumental,
        paragraphGapThreshold = lyric?.paragraphGapThreshold ?: 0.0,
        duration = lyric?.programEnd ?: instrumentalDuration,
        lyricEndTime = lyric?.lyricEndTime,
        paragraphs = if (seamless) mergeLumiereParagraphs(paragraphs) else paragraphs,
    )
}

/** 把首尾相接的段落并成一个单元（少于两段时原样返回）。 */
fun mergeLumiereParagraphs(paragraphs: List<LumiereParagraph>): List<LumiereParagraph> {
    if (paragraphs.size < 2) return paragraphs
    val first = paragraphs.first()
    val last = paragraphs.last()
    val sections = paragraphs.map { LumiereSection(it.startTime, it.endTime, it.kind) }
    return listOf(
        LumiereParagraph(
            id = "lumiere-seamless",
            index = 0,
            kind = first.kind,
            boundary = first.boundary,
            startTime = first.startTime,
            endTime = last.endTime,
            lyricEndTime = last.lyricEndTime,
            lineIndices = paragraphs.flatMap { it.lineIndices },
            lines = paragraphs.flatMap { it.lines },
            shots = paragraphs.flatMap { it.shots },
            transitionOut = null,
            opening = first.opening,
            sections = sections,
        ),
    )
}
