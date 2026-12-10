package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 电台墙（Lattice 的第三种形态）的几何与取卡规则 —— 纯函数。
 *
 * 逐条移植 sonnet `components/app/lattice/radio/radioWallModel.ts`：
 *  - [metrics]        ← `resolveRadioMetrics`（180-200 行）
 *  - [slotRect]       ← `slotRect`（215-240 行）
 *  - [cardRect]       ← `radioCardRect`（250-275 行）
 *  - [stationRadius] / [stationDrop] ← `radioStationRadius` / `radioStationDrop`（290-330 行）
 *  - [upperRings]     ← `radioUpperRings`
 *  - [cards]          ← `buildRadioCards`（30-85 行）
 *
 * 旧实现（`LatticeLayout.radio`）把卡当竖版海报、等距横排、靠缩放避让，间距小于卡宽，
 * 于是相邻两张在视觉上叠在一起；这里改成原版的「正中一张大方卡 + 两边沿弧逐张缩小、
 * 倾斜、下沉」——卡与卡之间永远留出 [RadioMetrics.gap]，从几何上不再重叠。
 *
 * 单位统一为 dp（与 Compose 的 layout 单位一致）。
 */

/** 卡在队列里的角色：听过 / 正在播 / 接下来。背面朝上的只有「接下来」在 FM 里。 */
enum class RadioCardRole { PLAYED, NOW, UPCOMING }

/** 电台墙上的一张卡：队列下标 + 相对正在播那张的格子偏移（可以是负数）。 */
data class RadioCard(
    val key: String,
    val index: Int,
    val offset: Int,
    val role: RadioCardRole,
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
    /** 正中那张的中心高度：画面偏下，上方留给发射点与刻度。 */
    val centerY: Float,
    val width: Float,
    /** 两边弧的半径：越大越平。 */
    val radius: Float,
    /** 两边的卡比弧再沉下去多少。 */
    val sideDrop: Float,
)

object RadioWall {

    /** 窄屏（手机）：正在播那张占满宽度，两边的卡只从边上露出一点。 */
    const val COMPACT_WIDTH = 640f

    /** 往外每一张卡比里面那张缩小到这个比例：从大卡到小卡一路渐变，接缝处不跳一大截。 */
    const val CARD_TAPER = 0.9f

    /** 往外每一张多斜的角度（度）。不跟弧的切线走，相邻两张的角度差一大就会露出尖角。 */
    const val CARD_TILT_DEG = 1.6f

    /** 正中那张的中心在窗口高度的哪里。 */
    const val CENTER_HEIGHT = 0.55f

    /** 左边留几张听过的。 */
    const val PLAYED_CARDS = 2

    /** 右边摆几张接下来的。 */
    const val UPCOMING_CARDS = 3

    /** 弧上最远算到第几张：再往外的位置按这一张算（离场 / 浏览越界时不会飞到很远的地方）。 */
    private const val MAX_SLOT = 6

    /** 浏览时视野两边各多摆几张：再宽的窗口也够看到两边的边。 */
    const val BROWSE_REACH = 3

    /** 电台带落在紧挨着正中那张的卡下沿以下多远。 */
    const val STATION_TICK = 14f

    /** 卡每走一格，同心圆 / 刻度跟着转的角度（度）。 */
    const val WAVE_TURN_DEG = 3f

    /** 上部轨道圆顶落在正中那张卡上沿以上的位置（占上沿到窗口顶的比例，从上往下）。 */
    private val UPPER_RING_TOPS = floatArrayOf(0.2f, 0.45f, 0.7f)

    fun metrics(width: Float, height: Float): RadioMetrics {
        val compact = width < COMPACT_WIDTH
        val nowSize = max(
            160f,
            (if (compact) min(width - 48f, height * 0.62f) else min(min(height * 0.56f, width * 0.46f), 760f)).roundToInt().toFloat(),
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
            radius = radius,
            sideDrop = sideDrop,
        )
    }

    /** 离正中那张第 [steps] 张卡的边长（steps ≥ 1）。 */
    private fun sideCardSize(steps: Int, metrics: RadioMetrics): Float =
        max(56f, (metrics.cardSize * CARD_TAPER.pow(steps - 1)).roundToInt().toFloat())

    /** 整数位置上的卡（offset 为整数）。 */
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
        val sign = if (offset > 0) 1f else -1f
        // 沿弧从正中那张的边缘走到这张卡的中心：卡与卡之间隔一个 gap。
        var along = 0f
        var size = 0f
        for (step in 1..steps) {
            val next = sideCardSize(step, metrics)
            along += size / 2f + metrics.gap + next / 2f
            size = next
        }
        val angle = along / metrics.radius
        val cardCenterX = metrics.centerX + sign * (metrics.nowSize / 2f + metrics.radius * sin(angle))
        val cardCenterY = metrics.centerY + metrics.radius * (1f - cos(angle)) + metrics.sideDrop
        return RadioRect(
            x = cardCenterX - size / 2f,
            y = cardCenterY - size / 2f,
            width = size,
            height = size,
            rotate = sign * steps * CARD_TILT_DEG,
        )
    }

    /**
     * 一张卡在这一圈里的位置。
     *
     * 正中那张直立；两边的弧从它的左右边缘起弯，整排比弧再沉 [RadioMetrics.sideDrop]，
     * 越往外越低、越小，每张多斜 [CARD_TILT_DEG]。offset 可以是小数（拖动浏览、切歌途中）：
     * 取两边整数位置之间按比例插值，卡沿弧连续地变大变小。
     */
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

    /** 电波同心圆（与卡牌那一圈弧同心）的圆心：在正中下方一个半径处，跟着两边的卡一起沉。 */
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

    /** 电台带半径：按紧挨着正中那张的卡定——它的下沿往下 [STATION_TICK]。 */
    fun stationRadius(metrics: RadioMetrics): Float {
        val (cx, cy) = waveCenter(metrics)
        val (bx, by, _) = cardBottom(slotRect(1, metrics))
        return hypot(bx - cx, by - cy) - STATION_TICK
    }

    /**
     * 一张卡的台线长度：从卡的下沿中点顺着卡自己的「向下」走到电台带上。
     * 卡的下沿已经在电台带以下（正中那张）时为 0，那张卡不画台线。
     */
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
        return max(0f, -b - kotlin.math.sqrt(disc))
    }

    /** 画面上半部的几道轨道（与电波同心），圆顶落在正中那张卡上方的空白里。 */
    fun upperRings(metrics: RadioMetrics): List<Float> {
        val (_, cy) = waveCenter(metrics)
        val cardTop = metrics.centerY - metrics.nowSize / 2f
        return UPPER_RING_TOPS.map { top -> cy - cardTop * top }
    }

    /**
     * 这一行摆哪些卡：左边 [played] 张听过的、正中正在播的、右边 [upcoming] 张接下来的。
     *
     * 正在播的不在队列里（FM 刚开、还没对上）时没有中间那张，右边从队首起摆。
     * [wrap]（列表循环）：两边按播放会走的顺序绕过去，同一首不出现两次。
     */
    fun cards(
        count: Int,
        currentIndex: Int,
        wrap: Boolean = false,
        played: Int = PLAYED_CARDS,
        upcoming: Int = UPCOMING_CARDS,
    ): List<RadioCard> {
        if (count <= 0) return emptyList()
        val anchor = if (currentIndex in 0 until count) currentIndex else -1
        val used = HashSet<Int>()
        if (anchor >= 0) used += anchor

        val upcomingIndices = ArrayList<Int>()
        var step = 1
        while (step < count + 1 && upcomingIndices.size < upcoming) {
            val raw = anchor + step
            if (raw >= count && !(wrap && anchor >= 0)) break
            val index = ((raw % count) + count) % count
            if (!used.add(index)) break
            upcomingIndices += index
            step += 1
        }

        val playedIndices = ArrayList<Int>()
        step = 1
        while (step < count + 1 && playedIndices.size < played) {
            val raw = anchor - step
            if (raw < 0 && !(wrap && anchor >= 0)) break
            val index = ((raw % count) + count) % count
            if (!used.add(index)) break
            playedIndices.add(0, index)
            step += 1
        }

        val out = ArrayList<RadioCard>(playedIndices.size + upcomingIndices.size + 1)
        playedIndices.forEachIndexed { position, index ->
            out += RadioCard("song:$index", index, position - playedIndices.size, RadioCardRole.PLAYED)
        }
        if (anchor >= 0) out += RadioCard("song:$anchor", anchor, 0, RadioCardRole.NOW)
        upcomingIndices.forEachIndexed { position, index ->
            out += RadioCard("song:$index", index, position + 1, RadioCardRole.UPCOMING)
        }
        return out
    }

    /**
     * 左右浏览能走到哪（相对正在播那张的格数）：队列里已有的歌都能看
     * （列表循环时往两边都能绕整整一圈），但只是队列里已有的——不为浏览去要新歌。
     */
    fun browseRange(count: Int, currentIndex: Int, wrap: Boolean): IntRange {
        if (count <= 0) return 0..0
        val right = cards(count, currentIndex, wrap, played = 0, upcoming = Int.MAX_VALUE / 4)
        val left = cards(count, currentIndex, wrap, played = Int.MAX_VALUE / 4, upcoming = 0)
        val min = min(0, left.firstOrNull()?.offset ?: 0)
        val max = max(0, right.lastOrNull()?.offset ?: 0)
        return min..max
    }

    /** 卡整张在窗口内（离屏的不挂，卸载时图片与图层一起释放）。 */
    fun inView(rect: RadioRect, width: Float, height: Float): Boolean =
        rect.x + rect.width > 0f && rect.x < width && rect.y + rect.height > 0f && rect.y < height

    /** 背面朝上的卡上两道打码条的长度（占卡宽的百分比）：按曲名、歌手的字数，长歌名长一点。 */
    fun redactionWidths(title: String, artist: String): Pair<Float, Float> =
        redaction(title, 72f, 24f, 12f, 6.5f) to redaction(artist, 46f, 14f, 8f, 4f)

    private fun redaction(text: String, maxPct: Float, minPct: Float, base: Float, perUnit: Float): Float {
        var units = 0f
        for (char in text) units += if (char.code >= 0x2E80) 1f else 0.55f
        return min(maxPct, max(minPct, base + units * perUnit)).roundToInt().toFloat()
    }

    /** 一个卡位按整数外扩后的可视范围（浏览时判断要不要多挂一张）。 */
    fun slotVisible(offset: Int, metrics: RadioMetrics, width: Float, height: Float): Boolean =
        inView(cardRect(offset.toFloat(), metrics), width, height)

    /** 取整用的辅助：Compose 里按 dp 摆位时保留一位小数就够。 */
    fun snap(value: Float): Float = ceil(value * 10f) / 10f
}
