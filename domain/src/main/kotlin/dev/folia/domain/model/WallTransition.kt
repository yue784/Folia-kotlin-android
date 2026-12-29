package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 换内容时的翻牌与整墙波次计划，逐行移植 major：
 * - `src/components/wall/flipPlan.ts`
 * - `src/library/suites/bravais/bravaisWallWave.ts`
 * - `src/library/suites/bravais/bravaisDisplay.ts`（resolveTileTransition）
 *
 * 时间表纯计算：哪张磁贴翻、从哪儿量起、延迟多少、朝哪边转、几时落定；动画由调用方做。
 */
object WallTransition {
    /** 世界矩形（与 wall 的 Bounds 同义：right / bottom 是排他的外边界）。 */
    data class Bounds(val left: Float, val right: Float, val top: Float, val bottom: Float)

    fun overlaps(a: Bounds, b: Bounds): Boolean =
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

    fun slotBounds(slot: BravaisSlot): Bounds =
        Bounds(slot.x, slot.x + slot.width, slot.y, slot.y + slot.height)

    /** 波次从视口左上角量起（世界坐标）。 */
    data class Corner(val left: Float, val top: Float)

    /**
     * 翻牌从哪儿量起：一个点（被点的起点磁贴，或返回时的缝点），或缝的两侧边缘（过滤结果），
     * 距离横向从缝线量（`seam-edges x`）或纵向从缝线量（`seam-edges y`，缝在两条块行之间）。
     */
    sealed interface FlipOrigin {
        data class Point(val x: Float, val y: Float) : FlipOrigin
        data class SeamEdgesX(val x: Float) : FlipOrigin
        data class SeamEdgesY(val y: Float) : FlipOrigin
    }

    /** 一个 slot 前后显示的内容 key；null 是墙面（或保留槽）。 */
    data class FlipSlotChange(val slot: BravaisSlot, val from: String?, val to: String?)

    data class FlipStep(
        val key: String,
        val to: String?,
        /** 延迟（毫秒；浮点，调用方取整）。 */
        val delay: Float,
        /** 背离起点的方向：-1 在起点左侧，1 否则。 */
        val direction: Int,
    )

    data class FlipSwap(val key: String, val to: String?)

    data class FlipPlan(
        val flips: List<FlipStep>,
        /** 屏外或超出预算、直接换的 slot。 */
        val swaps: List<FlipSwap>,
        val unchanged: Int,
        /** 最后一张落定的时刻（毫秒）；没有翻牌时为 0。 */
        val durationMs: Float,
    )

    private fun distanceFromOrigin(slot: BravaisSlot, origin: FlipOrigin): Float = when (origin) {
        is FlipOrigin.Point -> hypot(slot.centerX - origin.x, slot.centerY - origin.y)
        is FlipOrigin.SeamEdgesX -> abs(slot.centerX - origin.x)
        is FlipOrigin.SeamEdgesY -> abs(slot.centerY - origin.y)
    }

    /** 磁贴绕自身竖轴转，背离起点的 x；行分缝没有 x，所有磁贴都朝一边转。 */
    private fun directionFromOrigin(slot: BravaisSlot, origin: FlipOrigin): Int = when (origin) {
        is FlipOrigin.SeamEdgesX -> if (slot.centerX < origin.x) -1 else 1
        is FlipOrigin.SeamEdgesY -> 1
        is FlipOrigin.Point -> if (slot.centerX < origin.x) -1 else 1
    }

    /** 延迟 = min(420, 距离 / 格距 × 18ms)。 */
    fun getFlipDelay(distance: Float, pitch: Float = BravaisMetrics.PITCH): Float =
        min(BravaisMotion.FLIP_MAX_DELAY_MS.toFloat(), (distance / pitch) * BravaisMotion.FLIP_STAGGER_MS_PER_CELL)

    /**
     * 排一次翻牌：`visible` 是能动的世界范围（视口 + overscan）；范围内离起点最近的先翻，
     * 预算是"最近的 maxTiles 张"，其余变了内容的直接换。
     */
    fun planFlip(
        changes: List<FlipSlotChange>,
        origin: FlipOrigin,
        visible: Bounds,
        pitch: Float = BravaisMetrics.PITCH,
        maxTiles: Int = BravaisMotion.FLIP_MAX_TILES,
    ): FlipPlan {
        val candidates = ArrayList<Pair<FlipSlotChange, Float>>()
        val swaps = ArrayList<FlipSwap>()
        var unchanged = 0
        for (change in changes) {
            if (change.from == change.to) {
                unchanged += 1
                continue
            }
            val bounds = slotBounds(change.slot)
            if (overlaps(bounds, visible)) {
                candidates += change to distanceFromOrigin(change.slot, origin)
            } else {
                swaps += FlipSwap(change.slot.key, change.to)
            }
        }
        candidates.sortBy { it.second }
        val flips = ArrayList<FlipStep>()
        var maxDelay = 0f
        candidates.forEachIndexed { index, (change, distance) ->
            if (index >= maxTiles) {
                swaps += FlipSwap(change.slot.key, change.to)
                return@forEachIndexed
            }
            val delay = getFlipDelay(distance, pitch)
            maxDelay = max(maxDelay, delay)
            flips += FlipStep(
                key = change.slot.key,
                to = change.to,
                delay = delay,
                direction = directionFromOrigin(change.slot, origin),
            )
        }
        return FlipPlan(
            flips = flips,
            swaps = swaps,
            unchanged = unchanged,
            durationMs = if (flips.isNotEmpty()) maxDelay + BravaisMotion.FLIP_TOTAL_MS else 0f,
        )
    }

    // —— 整墙出场 → 入场（bravaisWallWave）——

    data class WallWaveStep(
        val key: String,
        val to: String?,
        /** 出场开始（毫秒，从转场开始算）。 */
        val outDelay: Int,
        /** 入场开始（毫秒，从转场开始算），总在这张磁贴出场放完之后。 */
        val inDelay: Int,
    )

    data class WallWavePlan(
        val steps: List<WallWaveStep>,
        val swaps: List<FlipSwap>,
        /** 最后一张落定的时刻；没有磁贴要动时为 0。 */
        val durationMs: Int,
    )

    /** 离视口左上角的对角线距离换成的错开（入场延迟的基础；出场按它反过来）。 */
    fun getWaveStagger(
        rectX: Float,
        rectY: Float,
        corner: Corner,
        pitch: Float = BravaisMetrics.PITCH,
    ): Float {
        val steps = max(0f, rectX - corner.left) + max(0f, rectY - corner.top)
        return min(
            BravaisMotion.WAVE_MAX_DELAY_MS.toFloat(),
            (steps / pitch) * BravaisMotion.WAVE_STAGGER_MS_PER_CELL,
        )
    }

    /**
     * 整墙出场 / 入场的计划：`viewport` 是此刻视口的世界矩形（波次从它的左上角量），
     * `visible` 是可以动的范围（视口加 overscan）。只有前后显示不同的 slot 参与（两边都是墙面的不动）；
     * 超出上限时保留离左上角最近的那些。
     */
    fun planWallWave(
        changes: List<FlipSlotChange>,
        viewport: Bounds,
        visible: Bounds,
        pitch: Float = BravaisMetrics.PITCH,
        maxTiles: Int = BravaisMotion.FLIP_MAX_TILES,
    ): WallWavePlan {
        val corner = Corner(viewport.left, viewport.top)
        val candidates = ArrayList<Pair<FlipSlotChange, Float>>()
        val swaps = ArrayList<FlipSwap>()
        for (change in changes) {
            if (change.from == change.to) continue
            val slot = change.slot
            val rect = slotBounds(slot)
            if (!overlaps(rect, visible)) {
                swaps += FlipSwap(slot.key, change.to)
                continue
            }
            candidates += change to getWaveStagger(slot.x, slot.y, corner, pitch)
        }
        candidates.sortBy { it.second }
        val animated = candidates.take(maxTiles)
        for ((change, _) in candidates.drop(maxTiles)) swaps += FlipSwap(change.slot.key, change.to)
        val steps = animated.map { (change, stagger) ->
            WallWaveStep(
                key = change.slot.key,
                to = change.to,
                outDelay = (BravaisMotion.WAVE_MAX_DELAY_MS - stagger).roundToInt(),
                inDelay = (BravaisMotion.WAVE_EXIT_TOTAL_MS + stagger).roundToInt(),
            )
        }
        val durationMs = steps.fold(0) { latest, step ->
            max(latest, step.inDelay + BravaisMotion.WAVE_IN_MS)
        }
        return WallWavePlan(steps = steps, swaps = swaps, durationMs = durationMs)
    }

    /** 单张磁贴的换内容方式（bravaisDisplay.resolveTileTransition）。 */
    enum class TileTransition { NONE, FLIP, FADE, SWAP }

    /**
     * 单张磁贴怎么从「正在显示的」换到「该显示的」：
     * - none：内容没变；
     * - flip：这次翻牌安排了它、目标正是现在该显示的那一项；
     * - fade：同上，但降低了动态效果：淡出 → 换内容 → 淡入，合计 0.18s，不错开；
     * - swap：其余直接换。
     */
    fun resolveTileTransition(
        shownKey: String?,
        targetKey: String?,
        step: FlipStep?,
        reducedMotion: Boolean,
    ): TileTransition = when {
        shownKey == targetKey -> TileTransition.NONE
        step != null && step.to == targetKey -> if (reducedMotion) TileTransition.FADE else TileTransition.FLIP
        else -> TileTransition.SWAP
    }

    /** 整墙入场（B11）：没有出场段，磁贴按离视口左上角的错开落回（出场段按 outDelay 反过来）。 */
    fun entranceDelayMs(slot: BravaisSlot, corner: Corner, reducedMotion: Boolean): Int {
        if (reducedMotion) return 0
        return getWaveStagger(slot.x, slot.y, corner).roundToInt()
    }

    // —— 显示层的换内容步（major `BravaisDisplay` 的 BravaisFlipStep）——

    /** 整墙波次步：与普通翻牌共用一步，`wave` 非空表示这是抬起 → 落回的整墙波次，`inDelay` 是落回开始时刻。 */
    data class WaveTiming(val inDelay: Int)

    /**
     * 一张磁贴这次转场怎么换（major `BravaisFlipStep`）：
     * [delay] 是翻牌开始时刻 / 波次出场开始时刻（毫秒，从转场开始算）；[to] 是换上去的面 key（null = 墙面）；
     * [direction] 是翻牌背离起点的方向；[wave] 非空走整墙波次。
     */
    data class DisplayFlipStep(
        val token: Int,
        val to: String?,
        val delay: Float,
        val direction: Int,
        val wave: WaveTiming? = null,
    )

    fun toFlipSteps(token: Int, plan: FlipPlan): Map<String, DisplayFlipStep> =
        if (plan.flips.isEmpty()) {
            emptyMap()
        } else {
            plan.flips.associate { step ->
                step.key to DisplayFlipStep(
                    token = token,
                    to = step.to,
                    delay = step.delay,
                    direction = step.direction,
                )
            }
        }

    fun toWaveSteps(token: Int, plan: WallWavePlan): Map<String, DisplayFlipStep> =
        if (plan.steps.isEmpty()) {
            emptyMap()
        } else {
            plan.steps.associate { step ->
                step.key to DisplayFlipStep(
                    token = token,
                    to = step.to,
                    delay = step.outDelay.toFloat(),
                    direction = 1,
                    wave = WaveTiming(step.inDelay),
                )
            }
        }

    /** 显示层步的换内容方式：与 [resolveTileTransition] 同规则。 */
    fun resolveDisplayTileTransition(
        shownKey: String?,
        targetKey: String?,
        step: DisplayFlipStep?,
        reducedMotion: Boolean,
    ): TileTransition = when {
        shownKey == targetKey -> TileTransition.NONE
        step != null && step.to == targetKey -> if (reducedMotion) TileTransition.FADE else TileTransition.FLIP
        else -> TileTransition.SWAP
    }

    // —— 整墙入场（B11：bravaisDisplay.BravaisEntrance / useBravaisDisplay.planEntrance）——

    /**
     * 整墙入场窗口：没有出场段——磁贴立刻换成新内容、保持抬起，按离视口左上角 [corner] 的对角线距离错开落回。
     * [untilMs] 之后挂载的磁贴不再入场；[mountsOnly] 只给之后挂载的磁贴落回。
     */
    data class Entrance(
        val token: Int,
        val corner: Corner,
        val startedAtMs: Long,
        val untilMs: Long,
        val reduced: Boolean,
        val mountsOnly: Boolean = false,
    )

    /** 整墙入场窗口时长：正常 = 最大错开 + 落回；降低动态效果 = 0.18s 淡入。 */
    fun entranceWindowMs(reduced: Boolean): Int =
        if (reduced) BravaisMotion.REDUCED_FADE_MS else BravaisMotion.WAVE_MAX_DELAY_MS + BravaisMotion.WAVE_IN_MS

    /** 由此刻视口的左上角排一次整墙入场；视口未知时返回 null（不排入场，也不消耗帧）。 */
    fun planEntrance(
        token: Int,
        viewport: Bounds?,
        startedAtMs: Long,
        reduced: Boolean,
    ): Entrance? {
        if (viewport == null) return null
        return Entrance(
            token = token,
            corner = Corner(viewport.left, viewport.top),
            startedAtMs = startedAtMs,
            untilMs = startedAtMs + entranceWindowMs(reduced),
            reduced = reduced,
        )
    }

    /**
     * 这张磁贴在入场里还要等多久（毫秒，从此刻算）：`max(0, startedAt + stagger - now)`；
     * 入场窗口过了返回 null（不再入场）。降低动态效果时不错开。
     */
    fun entranceDelayMs(entrance: Entrance, slot: BravaisSlot, nowMs: Long): Long? {
        if (nowMs >= entrance.untilMs) return null
        val stagger = if (entrance.reduced) 0f else getWaveStagger(slot.x, slot.y, entrance.corner)
        val delay = entrance.startedAtMs + stagger.toDouble() - nowMs.toDouble()
        return max(0.0, delay).toLong()
    }

    // —— 同层数据更新：合并翻牌步（useBravaisDisplay.mergeFlipSteps）——

    /**
     * 还在翻的磁贴（目标没变、这次又没安排它）保留原来的安排，不被打断。
     * 整墙入场 / 翻转还在进行（[waveRunning]）时，这次新排的步仍走整墙那一步，只把目标换成新内容。
     * [nextFaceKeyOf] 给出某个 slot 在下一份显示里的面身份（`resolveSlotFaceKey`）。
     */
    fun mergeFlipSteps(
        previous: Map<String, DisplayFlipStep>,
        fresh: Map<String, DisplayFlipStep>,
        slots: List<BravaisSlot>,
        nextFaceKeyOf: (BravaisSlot) -> String?,
        waveRunning: Boolean = false,
    ): Map<String, DisplayFlipStep> {
        if (previous.isEmpty()) return fresh
        val merged = LinkedHashMap<String, DisplayFlipStep>(fresh)
        if (waveRunning) {
            for ((key, step) in fresh) {
                val running = previous[key]
                if (running?.wave != null) {
                    merged[key] = running.copy(to = step.to)
                }
            }
        }
        for (slot in slots) {
            if (merged.containsKey(slot.key)) continue
            val step = previous[slot.key]
            if (step != null && step.to == nextFaceKeyOf(slot)) {
                merged[slot.key] = step
            }
        }
        return merged
    }
}
