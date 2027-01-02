package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * 电台墙（Lattice 的电台形态 / 私人 FM）的取卡与几何 —— 纯函数。
 *
 * 逐条移植 major `components/app/lattice/radio/radioWallModel.ts`：
 * - [buildRadioCards] / [placeRadioRow] / [radioBrowseRange] / [buildRadioBrowseCards]：摆哪几张、轨道位置；
 * - [metrics] / [cardRect] / [stepPx] / [waveCenter] / [stationRadius] / [stationDrop] / [upperRings]；
 * - [redactionWidths] / [cardInView]。
 *
 * 单位统一为 dp（与 Compose 的 layout 单位一致）。
 */

/** 卡在队列里的角色：听过 / 正在播 / 接下来。 */
enum class RadioCardRole { PLAYED, NOW, UPCOMING }

/** 队列墙上的一张歌卡（取卡只关心 id、队列下标与是否正在播）。 */
data class RadioTile(
    val id: String,
    val index: Int,
    val isNow: Boolean = false,
)

/** 电台墙上的一张卡：卡的 key、它是哪首歌、在轨道上的偏移（可为负）。 */
data class RadioCard(
    val key: String,
    val tile: RadioTile,
    val role: RadioCardRole,
    val offset: Int,
) {
    val index: Int get() = tile.index
}

/** 一行卡在连续轨道上的位置：anchor 是正在播那张所在的格，每张卡在 anchor + offset。 */
data class RadioRowPlacement(
    val anchor: Int,
    val positions: Map<String, Int>,
)

/** 卡的外框（未旋转时的位置）与顺着弧的倾斜角（度）。 */
data class RadioRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val rotate: Float,
) {
    val centerX: Float get() = x + width / 2f
    val centerY: Float get() = y + height / 2f
}

/** 由容器大小算出的整套尺寸（只在尺寸变化时算一次）。 */
data class RadioMetrics(
    /** 正中那张（正在播）的边长。 */
    val nowSize: Float,
    /** 紧挨着正中那张的卡的边长；再往外按 [RadioWall.CARD_TAPER] 缩小。 */
    val cardSize: Float,
    val gap: Float,
    val centerX: Float,
    /** 正中那张的中心高度。 */
    val centerY: Float,
    val width: Float,
    val height: Float,
    /** 两边弧的半径：越大越平。 */
    val radius: Float,
    /** 两边的卡比弧再沉下去多少。 */
    val sideDrop: Float,
)

object RadioWall {

    /** 左边留几张听过的。 */
    const val PLAYED_CARDS = 2

    /** 右边摆几张接下来的。 */
    const val UPCOMING_CARDS = 3

    /** 窄屏（手机）：正在播那张占满宽度，两边的卡只从边上露出一点。 */
    const val COMPACT_WIDTH = 640f

    /** 往外每一张卡比里面那张缩小到这个比例。 */
    const val CARD_TAPER = 0.9f

    /** 往外每一张多斜的角度（度）。 */
    const val CARD_TILT_DEG = 1.6f

    /** 正中那张的中心在窗口高度的哪里。 */
    const val CENTER_HEIGHT = 0.55f

    /** 浏览时视野两边各多摆几张卡。 */
    const val BROWSE_REACH = 3

    /** 弧上最远算到第几张：再往外的位置按这一张算。 */
    private const val MAX_SLOT = 6

    /** 电台带（[stationRadius]）落在紧挨着正中那张的卡下沿以下多远。 */
    const val STATION_TICK = 14f

    /** 卡每走一格，同心圆 / 刻度跟着转的角度（度）。 */
    const val WAVE_TURN_DEG = 3f

    /** 上部轨道圆顶落在正中那张卡上沿以上的位置（占上沿到窗口顶的比例，从上往下）。 */
    private val UPPER_RING_TOPS = floatArrayOf(0.2f, 0.45f, 0.7f)

    /** 取这一行卡：左边 [played] 张听过的、正中正在播的、右边 [upcoming] 张接下来的。 */
    fun buildRadioCards(
        tiles: List<RadioTile>,
        played: Int = PLAYED_CARDS,
        upcoming: Int = UPCOMING_CARDS,
        wrap: Boolean = false,
        preferPlayed: Boolean = false,
    ): List<RadioCard> {
        if (tiles.isEmpty()) return emptyList()
        val count = tiles.size
        val currentIndex = tiles.indexOfFirst { it.isNow }
        // 正在播的不在队列里时放在队首之前，右边从第一首起算。
        val anchor = if (currentIndex >= 0) currentIndex else -1
        val used = HashSet<Int>()
        if (anchor >= 0) used += anchor

        val upcomingIndices = ArrayList<Int>()
        fun takeUpcoming() {
            var step = 1
            while (step < count + 1 && upcomingIndices.size < upcoming) {
                val raw = anchor + step
                if (raw >= count && !(wrap && anchor >= 0)) break
                val index = raw % count
                if (used.contains(index)) break
                upcomingIndices += index
                used += index
                step += 1
            }
        }
        val playedIndices = ArrayList<Int>()
        fun takePlayed() {
            var step = 1
            while (step < count + 1 && playedIndices.size < played) {
                val raw = anchor - step
                if (raw < 0 && !(wrap && anchor >= 0)) break
                val index = ((raw % count) + count) % count
                if (used.contains(index)) break
                playedIndices.add(0, index)
                used += index
                step += 1
            }
        }
        if (preferPlayed) {
            takePlayed()
            takeUpcoming()
        } else {
            takeUpcoming()
            takePlayed()
        }

        val out = ArrayList<RadioCard>(playedIndices.size + upcomingIndices.size + 1)
        playedIndices.forEachIndexed { position, index ->
            out += RadioCard(
                key = tiles[index].id,
                tile = tiles[index],
                role = RadioCardRole.PLAYED,
                offset = position - playedIndices.size,
            )
        }
        if (anchor >= 0) {
            out += RadioCard(
                key = tiles[anchor].id,
                tile = tiles[anchor],
                role = RadioCardRole.NOW,
                offset = 0,
            )
        }
        upcomingIndices.forEachIndexed { position, index ->
            out += RadioCard(
                key = tiles[index].id,
                tile = tiles[index],
                role = RadioCardRole.UPCOMING,
                offset = position + 1,
            )
        }
        return out
    }

    /** 按上一次的位置摆这一行：优先认正在播那张，其次认任何一张还在的卡，都不在就原地重摆。 */
    fun placeRadioRow(cards: List<RadioCard>, previous: RadioRowPlacement?): RadioRowPlacement {
        val reference = previous?.let { prev ->
            cards.firstOrNull { it.role == RadioCardRole.NOW && prev.positions.containsKey(it.key) }
                ?: cards.firstOrNull { prev.positions.containsKey(it.key) }
        }
        val anchor = if (reference != null && previous != null) {
            (previous.positions[reference.key] ?: 0) - reference.offset
        } else {
            previous?.anchor ?: 0
        }
        return RadioRowPlacement(
            anchor = anchor,
            positions = cards.associate { it.key to anchor + it.offset },
        )
    }

    /** 一段文字大约占几个全角字：中日韩字算一个，其余算半个多一点。 */
    private fun textUnits(text: String): Float {
        var units = 0f
        for (char in text) {
            units += if (char.code >= 0x2E80) 1f else 0.55f
        }
        return units
    }

    /** 背面朝上的卡上两道打码条的长度（占卡宽的百分比）：按曲名、歌手的字数。 */
    fun redactionWidths(title: String, artist: String): Pair<Float, Float> =
        redaction(title, 72f, 24f, 12f, 6.5f) to redaction(artist, 46f, 14f, 8f, 4f)

    private fun redaction(text: String, maxPct: Float, minPct: Float, base: Float, perUnit: Float): Float =
        min(maxPct, max(minPct, base + textUnits(text) * perUnit)).roundToInt().toFloat()

    /** 左右浏览能走到哪（相对正在播那张的格数）。 */
    fun radioBrowseRange(tiles: List<RadioTile>, wrap: Boolean = false): IntRange {
        if (tiles.isEmpty()) return 0..0
        val right = buildRadioCards(tiles, played = 0, upcoming = Int.MAX_VALUE / 4, wrap = wrap)
        val left = buildRadioCards(
            tiles,
            played = Int.MAX_VALUE / 4,
            upcoming = 0,
            wrap = wrap,
            preferPlayed = true,
        )
        val minOffset = min(0, left.firstOrNull()?.offset ?: 0)
        val maxOffset = max(0, right.lastOrNull()?.offset ?: 0)
        return minOffset..maxOffset
    }

    /**
     * 浏览到 from..to 之间时这一行要摆哪些卡：平常的卡一张不动，只在浏览的那一侧往外接。
     * 列表循环时按播放顺序一格一格往外接，比一圈还远时同一首再出现一张，带圈数作 key。
     */
    fun buildRadioBrowseCards(
        tiles: List<RadioTile>,
        from: Int,
        to: Int,
        wrap: Boolean = false,
    ): List<RadioCard> {
        val played = if (from < 0) max(PLAYED_CARDS, BROWSE_REACH - from) else PLAYED_CARDS
        val upcoming = if (to > 0) max(UPCOMING_CARDS, BROWSE_REACH + to) else UPCOMING_CARDS
        val row = buildRadioCards(tiles, wrap = wrap)
        val now = row.firstOrNull { it.role == RadioCardRole.NOW }
        if (!wrap || now == null) return buildRadioCards(tiles, played = played, upcoming = upcoming, wrap = wrap)

        val count = tiles.size
        val current = tiles.indexOf(now.tile)
        val low = row.first().offset
        val high = row.last().offset
        val first = if (from < 0) min(low, -played) else low
        val last = if (to > 0) max(high, upcoming) else high
        val firstOfLap = high - count + 1
        val byOffset = row.associateBy { it.offset }
        val cards = ArrayList<RadioCard>()
        for (offset in first..last) {
            val kept = byOffset[offset]
            if (kept != null) {
                cards += kept
                continue
            }
            val tile = tiles[(((current + offset) % count) + count) % count]
            val lap = Math.floorDiv(offset - firstOfLap, count)
            val home = offset - lap * count
            cards += RadioCard(
                key = if (lap == 0) tile.id else "${tile.id}@$lap",
                tile = tile,
                role = if (offset > 0 || home > 0) RadioCardRole.UPCOMING else RadioCardRole.PLAYED,
                offset = offset,
            )
        }
        return cards
    }

    /** 由容器大小算出整套尺寸。 */
    fun metrics(width: Float, height: Float): RadioMetrics {
        val compact = width < COMPACT_WIDTH
        val nowSize = max(
            160f,
            (if (compact) min(width - 48f, height * 0.62f) else min(min(height * 0.56f, width * 0.46f), 760f))
                .roundToInt().toFloat(),
        )
        val cardSize = max(88f, (nowSize * (if (compact) 0.4f else 0.58f)).roundToInt().toFloat())
        val gap = if (compact) 12f else min(36f, max(16f, nowSize * 0.06f)).roundToInt().toFloat()
        val radius = max(900f, width * (if (compact) 1.6f else 1.5f))
        val sideDrop = (nowSize * 0.12f).roundToInt().toFloat()
        return RadioMetrics(
            nowSize = nowSize,
            cardSize = cardSize,
            gap = gap,
            centerX = width / 2f,
            centerY = height * CENTER_HEIGHT,
            width = width,
            height = height,
            radius = radius,
            sideDrop = sideDrop,
        )
    }

    /** 离正中那张第 [steps] 张卡的边长（steps ≥ 1）。 */
    private fun sideCardSize(steps: Int, metrics: RadioMetrics): Float =
        max(56f, (metrics.cardSize * CARD_TAPER.pow(steps - 1)).roundToInt().toFloat())

    /** 整数位置上的卡。 */
    private fun slotRect(offset: Int, metrics: RadioMetrics): RadioRect {
        if (offset == 0) {
            val half = metrics.nowSize / 2f
            return RadioRect(
                x = metrics.centerX - half,
                y = metrics.centerY - half,
                width = metrics.nowSize,
                height = metrics.nowSize,
                rotate = 0f,
            )
        }
        val steps = abs(offset)
        val direction = if (offset > 0) 1f else -1f
        var along = 0f
        var size = 0f
        for (step in 1..steps) {
            val next = sideCardSize(step, metrics)
            along += size / 2f + metrics.gap + next / 2f
            size = next
        }
        val angle = along / metrics.radius
        val cardCenterX = metrics.centerX + direction * (metrics.nowSize / 2f + metrics.radius * sin(angle))
        val cardCenterY = metrics.centerY + metrics.radius * (1f - cos(angle)) + metrics.sideDrop
        return RadioRect(
            x = cardCenterX - size / 2f,
            y = cardCenterY - size / 2f,
            width = size,
            height = size,
            rotate = direction * steps * CARD_TILT_DEG,
        )
    }

    /** 一张卡在这一圈里的位置；offset 可以是小数，沿弧连续插值。 */
    fun cardRect(offset: Float, metrics: RadioMetrics): RadioRect {
        val clamped = offset.coerceIn(-MAX_SLOT.toFloat(), MAX_SLOT.toFloat())
        val low = floor(clamped).toInt()
        val t = clamped - low
        val from = slotRect(low, metrics)
        if (t == 0f) return from
        val to = slotRect(low + 1, metrics)
        fun mix(a: Float, b: Float) = a + (b - a) * t
        return RadioRect(
            x = mix(from.x, to.x),
            y = mix(from.y, to.y),
            width = mix(from.width, to.width),
            height = mix(from.height, to.height),
            rotate = mix(from.rotate, to.rotate),
        )
    }

    /** 拖过多远算走一格：大约是正中那张和旁边一张的中心距。 */
    fun stepPx(metrics: RadioMetrics): Float =
        metrics.nowSize / 2f + metrics.gap + metrics.cardSize / 2f

    /** 电波同心圆的圆心：在正中下方一个半径处，跟着两边的卡一起沉。 */
    fun waveCenter(metrics: RadioMetrics): Pair<Float, Float> =
        metrics.centerX to (metrics.centerY + metrics.radius + metrics.sideDrop)

    /** 卡的下沿中点和卡自己的「向下」方向（跟着卡的倾斜转）。 */
    private fun cardBottom(rect: RadioRect): Triple<Float, Float, Pair<Float, Float>> {
        val theta = rect.rotate * Math.PI.toFloat() / 180f
        val down = -sin(theta) to cos(theta)
        return Triple(
            rect.centerX + down.first * rect.height / 2f,
            rect.centerY + down.second * rect.height / 2f,
            down,
        )
    }

    /** 电台带半径：按紧挨着正中那张的卡定。 */
    fun stationRadius(metrics: RadioMetrics): Float {
        val (cx, cy) = waveCenter(metrics)
        val (bx, by, _) = cardBottom(slotRect(1, metrics))
        return hypot(bx - cx, by - cy) - STATION_TICK
    }

    /** 一张卡的台线长度：从卡的下沿中点顺着卡自己的「向下」走到电台带上。 */
    fun stationDrop(rect: RadioRect, metrics: RadioMetrics): Float {
        val (cx, cy) = waveCenter(metrics)
        val radius = stationRadius(metrics)
        val (bx, by, down) = cardBottom(rect)
        val px = bx - cx
        val py = by - cy
        val b = down.first * px + down.second * py
        val c = px * px + py * py - radius * radius
        if (c <= 0f) return 0f
        val disc = b * b - c
        if (disc < 0f) return 0f
        return max(0f, -b - sqrt(disc))
    }

    /** 画面上半部的几道轨道（与电波同心）。 */
    fun upperRings(metrics: RadioMetrics): List<Float> {
        val (_, cy) = waveCenter(metrics)
        val cardTop = metrics.centerY - metrics.nowSize / 2f
        return UPPER_RING_TOPS.map { top -> cy - cardTop * top }
    }

    /** 这张卡在不在窗口里（左右各留半张小卡的余量）。 */
    fun cardInView(rect: RadioRect, metrics: RadioMetrics): Boolean {
        val margin = metrics.cardSize / 2f
        return rect.x + rect.width > -margin && rect.x < metrics.width + margin
    }
}
