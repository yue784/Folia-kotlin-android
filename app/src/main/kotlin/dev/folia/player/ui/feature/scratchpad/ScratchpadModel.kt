package dev.folia.player.ui.feature.scratchpad

import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.RecentPlays
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.SongNoteComment
import dev.folia.domain.model.SongNoteEntry
import dev.folia.domain.model.SongNoteSort
import dev.folia.domain.model.SongNotes
import dev.folia.domain.model.Track
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 速记簿的四页（对应 major `SCRATCHPAD_TABS`）。 */
enum class ScratchpadTab(val id: String, val panelLabel: String) {
    NOTES("notes", "速记簿"),
    HISTORY("history", "播放历史"),
    QUEUE("queue", "播放队列"),
    COMMENTS("comments", "时刻"),
}

val SCRATCHPAD_TABS: List<ScratchpadTab> = ScratchpadTab.entries

/** 每一页的几何体。 */
enum class ScratchpadShapeKind { CIRCLE, TRI, CHEV, BRACKET }

fun ScratchpadTab.shapeKind(): ScratchpadShapeKind = when (this) {
    ScratchpadTab.NOTES -> ScratchpadShapeKind.CIRCLE
    ScratchpadTab.HISTORY -> ScratchpadShapeKind.TRI
    ScratchpadTab.QUEUE -> ScratchpadShapeKind.CHEV
    ScratchpadTab.COMMENTS -> ScratchpadShapeKind.BRACKET
}

/** 装饰风格：实心点缀色 / 线框 / 墨色 / 镂空 / 队列封面裁成几何体。 */
enum class ScratchpadDecoStyle { FILL, WIRE, INK, HOLLOW, IMAGE }

data class ScratchpadDeco(
    val x: Float,
    val y: Float,
    val size: Float,
    val style: ScratchpadDecoStyle,
    val rotate: Float = 0f,
)

/** 固定种子的伪随机数（mulberry32）。 */
class Mulberry32(seed: Int) {
    private var state: Int = seed
    fun next(): Float {
        state += 0x6d2b79f5
        var mixed = (state xor (state ushr 15)) * (1 or state)
        val t = mixed
        mixed = (mixed + ((mixed xor (mixed ushr 7)) * (61 or mixed))) xor t
        return (((mixed xor (mixed ushr 14)) and 0x7fffffff).toDouble() / 2147483648.0).toFloat()
    }
}

private val DECO_SEEDS: Map<ScratchpadTab, Int> = mapOf(
    ScratchpadTab.NOTES to 11,
    ScratchpadTab.HISTORY to 23,
    ScratchpadTab.QUEUE to 37,
    ScratchpadTab.COMMENTS to 53,
)

private val SCATTER_STYLES: List<ScratchpadDecoStyle> = listOf(
    ScratchpadDecoStyle.FILL, ScratchpadDecoStyle.WIRE, ScratchpadDecoStyle.HOLLOW, ScratchpadDecoStyle.IMAGE,
    ScratchpadDecoStyle.INK, ScratchpadDecoStyle.WIRE, ScratchpadDecoStyle.FILL, ScratchpadDecoStyle.IMAGE,
    ScratchpadDecoStyle.HOLLOW, ScratchpadDecoStyle.FILL, ScratchpadDecoStyle.INK, ScratchpadDecoStyle.WIRE,
)

private val ACTION_ROOM_FULL: Map<ScratchpadTab, Float> = mapOf(
    ScratchpadTab.NOTES to 538f, ScratchpadTab.HISTORY to 488f,
    ScratchpadTab.QUEUE to 448f, ScratchpadTab.COMMENTS to 448f,
)
private val ACTION_ROOM_ROW: Map<ScratchpadTab, Float> = mapOf(
    ScratchpadTab.NOTES to 538f, ScratchpadTab.HISTORY to 492f,
    ScratchpadTab.QUEUE to 448f, ScratchpadTab.COMMENTS to 448f,
)

const val BAND_HEIGHT_FULL = 120f
const val BAND_HEIGHT_ROW = 72f

/** 展开整页（120 高）与四行总览（72 高）信息条上的装饰（对应 `scatterBandDecos`）。 */
fun scatterBandDecos(tab: ScratchpadTab, width: Float, row: Boolean = false): List<ScratchpadDeco> {
    val full = !row
    val random = Mulberry32(DECO_SEEDS.getValue(tab) * if (full) 7 else 3)
    val inner = (if (full) BAND_HEIGHT_FULL else BAND_HEIGHT_ROW) - 7f
    val split = width - (if (full) ACTION_ROOM_FULL else ACTION_ROOM_ROW).getValue(tab)
    // zones: [x0, x1, yMax]；99 = 全高
    val zones: List<Triple<Float, Float, Float>> = if (full) {
        listOf(
            Triple(742f, split, 99f),
            Triple(max(split, 742f), width - 220f, 54f),
        )
    } else {
        listOf(Triple(650f, split, 99f))
    }
    val placed = ArrayList<ScratchpadDeco>()
    val target = if (full) 15 else 11
    var tries = 0
    while (placed.size < target && tries < 600) {
        tries++
        val style = SCATTER_STYLES[floor(random.next() * SCATTER_STYLES.size).toInt()]
        val zone = if (random.next() < 0.82f || zones.size == 1) zones[0] else zones[1]
        val x0 = zone.first
        val x1 = zone.second
        val yMax = zone.third
        val bottom = min(if (yMax == 99f) inner else yMax, inner)
        val inside = style == ScratchpadDecoStyle.WIRE || style == ScratchpadDecoStyle.HOLLOW
        val maxSize = if (inside) bottom - 8f else (if (full) 104f else 74f)
        val minSize = if (style == ScratchpadDecoStyle.IMAGE) 34f else 12f
        val span = max(0f, min(maxSize, if (full) 96f else 66f) - minSize)
        val size = (minSize + Math.pow(random.next().toDouble(), 1.7).toFloat() * span).roundToInt().toFloat()
        if (size < minSize || x1 - x0 < size + 4f) continue
        val yLow = if (inside) 4f else -size * 0.45f
        val yHigh = if (inside) bottom - 4f - size else (if (yMax == 99f) inner - size * 0.55f else bottom - size)
        if (yHigh < yLow) continue
        val x = (x0 + random.next() * (x1 - x0 - size)).roundToInt().toFloat()
        val y = (yLow + random.next() * (yHigh - yLow)).roundToInt().toFloat()
        val hit = placed.any { other ->
            x < other.x + other.size + 6f && x + size + 6f > other.x && y < other.y + other.size + 6f && y + size + 6f > other.y
        }
        if (hit) continue
        val rotate = if (tab == ScratchpadTab.NOTES || tab == ScratchpadTab.COMMENTS) 0f else ((random.next() - 0.5f) * 56f).roundToInt().toFloat()
        random.next()
        placed += ScratchpadDeco(x, y, size, style, rotate)
    }
    return placed
}

/** 收起细纸带（36 高）上的小装饰。 */
fun scatterSlimDecos(tab: ScratchpadTab): List<ScratchpadDeco> {
    val random = Mulberry32(DECO_SEEDS.getValue(tab) * 13)
    val styles = listOf(ScratchpadDecoStyle.FILL, ScratchpadDecoStyle.WIRE, ScratchpadDecoStyle.INK, ScratchpadDecoStyle.HOLLOW)
    val decos = ArrayList<ScratchpadDeco>()
    var x = 500f
    while (x < 1300f) {
        x += 30f + (random.next() * 70f).roundToInt()
        val size = 10f + (random.next() * 12f).roundToInt()
        val style = styles[floor(random.next() * styles.size).toInt()]
        val y = (4f + random.next() * (29f - 8f - size)).roundToInt().toFloat()
        val rotate = if (tab == ScratchpadTab.NOTES || tab == ScratchpadTab.COMMENTS) 0f else ((random.next() - 0.5f) * 40f).roundToInt().toFloat()
        decos += ScratchpadDeco(x, y, size, style, rotate)
    }
    return decos
}

/** 面板顶上那条信息条的固定装饰。 */
val SCRATCHPAD_PANEL_BAND_DECOS: Map<ScratchpadTab, List<ScratchpadDeco>> = mapOf(
    ScratchpadTab.NOTES to listOf(
        ScratchpadDeco(240f, -10f, 26f, ScratchpadDecoStyle.FILL),
        ScratchpadDeco(270f, 14f, 30f, ScratchpadDecoStyle.WIRE),
        ScratchpadDeco(308f, -6f, 40f, ScratchpadDecoStyle.IMAGE),
        ScratchpadDeco(356f, 22f, 20f, ScratchpadDecoStyle.HOLLOW),
        ScratchpadDeco(376f, -12f, 30f, ScratchpadDecoStyle.FILL),
        ScratchpadDeco(326f, 38f, 14f, ScratchpadDecoStyle.INK),
    ),
    ScratchpadTab.HISTORY to listOf(
        ScratchpadDeco(246f, 8f, 28f, ScratchpadDecoStyle.WIRE, -14f),
        ScratchpadDeco(280f, -12f, 36f, ScratchpadDecoStyle.IMAGE, 18f),
        ScratchpadDeco(322f, 26f, 18f, ScratchpadDecoStyle.FILL, -22f),
        ScratchpadDeco(346f, -8f, 30f, ScratchpadDecoStyle.FILL, 9f),
        ScratchpadDeco(382f, 18f, 22f, ScratchpadDecoStyle.HOLLOW, -6f),
        ScratchpadDeco(240f, 40f, 12f, ScratchpadDecoStyle.INK, 25f),
    ),
    ScratchpadTab.QUEUE to listOf(
        ScratchpadDeco(242f, 12f, 28f, ScratchpadDecoStyle.FILL, -8f),
        ScratchpadDeco(278f, -10f, 40f, ScratchpadDecoStyle.IMAGE, 12f),
        ScratchpadDeco(326f, 18f, 24f, ScratchpadDecoStyle.WIRE, -20f),
        ScratchpadDeco(356f, -6f, 22f, ScratchpadDecoStyle.INK, 16f),
        ScratchpadDeco(380f, 26f, 18f, ScratchpadDecoStyle.HOLLOW),
        ScratchpadDeco(254f, -12f, 14f, ScratchpadDecoStyle.FILL, 24f),
    ),
    ScratchpadTab.COMMENTS to listOf(
        ScratchpadDeco(244f, -8f, 30f, ScratchpadDecoStyle.FILL),
        ScratchpadDeco(282f, 16f, 26f, ScratchpadDecoStyle.WIRE),
        ScratchpadDeco(314f, -10f, 38f, ScratchpadDecoStyle.IMAGE),
        ScratchpadDeco(358f, 20f, 22f, ScratchpadDecoStyle.HOLLOW),
        ScratchpadDeco(378f, -12f, 28f, ScratchpadDecoStyle.INK),
        ScratchpadDeco(250f, 34f, 14f, ScratchpadDecoStyle.FILL),
    ),
)

// ---------------------------------------------------------------------------
// 画布几何（对应 major canvasLayout.ts）
// ---------------------------------------------------------------------------

data class ScratchpadSpacing(
    val x: Float,
    val y: Float,
    val edge: Float = 16f,
    val cardW: Float = 136f,
    val cardH: Float = 176f,
)

val DEFAULT_SPACING = ScratchpadSpacing(x = 12f, y = 12f)
val NOTE_SPACING = ScratchpadSpacing(28f, 56f, 10f, 184f, 220f)
val PHOTO_SPACING = ScratchpadSpacing(28f, 60f, 10f, 152f, 188f)
val CATALOG_SPACING = ScratchpadSpacing(28f, 40f, 10f, 172f, 214f)
val FILM_SPACING = ScratchpadSpacing(0f, 56f, 28f, 196f, 176f)

val NOTE_ROW_SPACING = ScratchpadSpacing(14f, 44f, 10f, 104f, 102f)
val PHOTO_ROW_SPACING = ScratchpadSpacing(14f, 48f, 10f, 92f, 102f)
val FILM_ROW_SPACING = ScratchpadSpacing(0f, 48f, 28f, 112f, 102f)
val CATALOG_ROW_SPACING = ScratchpadSpacing(14f, 44f, 10f, 132f, 102f)

data class ScratchpadPoint(val x: Float, val y: Float)
data class ScratchpadRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

fun columnsFor(width: Float, spacing: ScratchpadSpacing): Int =
    max(1, floor((width + spacing.x) / (spacing.cardW + spacing.x)).toInt())

fun slotPosition(index: Int, columns: Int, spacing: ScratchpadSpacing): ScratchpadPoint = ScratchpadPoint(
    x = (index % columns) * (spacing.cardW + spacing.x),
    y = (index / columns) * (spacing.cardH + spacing.y),
)

fun gridHeight(count: Int, columns: Int, spacing: ScratchpadSpacing): Float {
    if (count <= 0) return 0f
    val rows = ceil(count.toFloat() / columns).toInt()
    return rows * spacing.cardH + (rows - 1) * spacing.y
}

fun dropIndexAt(topLeft: ScratchpadPoint, columns: Int, slotCount: Int, spacing: ScratchpadSpacing): Int {
    val column = min(columns - 1, max(0, (topLeft.x / (spacing.cardW + spacing.x)).roundToInt()))
    val row = max(0, (topLeft.y / (spacing.cardH + spacing.y)).roundToInt())
    return min(slotCount, max(0, row * columns + column))
}

fun previewSlots(keys: List<String>, moving: Set<String>, dropIndex: Int): Map<String, Int> {
    val slots = HashMap<String, Int>()
    var index = 0
    for (key in keys) {
        if (key in moving) continue
        if (index == dropIndex) index += moving.size
        slots[key] = index
        index++
    }
    return slots
}

const val OVERVIEW_ROW_BLOCK = 186f
const val OVERVIEW_ROW_MIN_STEP = 200f
const val OVERVIEW_ROW_TUCKED_STEP = 162f
private val OVERVIEW_ROW_RATIOS = floatArrayOf(0.07f, 0.29f, 0.51f, 0.73f)
private const val OVERVIEW_TOP_MIN = 36f
private const val OVERVIEW_BOTTOM_GAP = 8f

fun tiltDrop(offset: Float, tilt: Float): Float =
    if (tilt == 0f) 0f else offset * sin(Math.toRadians(tilt.toDouble())).toFloat()

fun overviewBottomInset(sheetWidth: Float, tilt: Float): Float =
    max(0f, ceil(tiltDrop(sheetWidth / 2f - 200f, tilt)))

fun overviewRowTops(viewHeight: Float, bottomInset: Float = 0f): List<Float> {
    val tops = OVERVIEW_ROW_RATIOS.map { it * viewHeight }.toMutableList()
    for (i in 1 until tops.size) tops[i] = max(tops[i], tops[i - 1] + OVERVIEW_ROW_MIN_STEP)
    val room = viewHeight - OVERVIEW_BOTTOM_GAP - bottomInset
    val last = tops.size - 1
    val overflow = tops[last] + OVERVIEW_ROW_BLOCK - room
    if (overflow <= 0f) return tops
    val shift = min(overflow, max(0f, tops[0] - OVERVIEW_TOP_MIN))
    val shifted = tops.map { it - shift }
    if (shifted[last] + OVERVIEW_ROW_BLOCK <= room) return shifted
    val step = max(OVERVIEW_ROW_TUCKED_STEP, (room - OVERVIEW_ROW_BLOCK - shifted[0]) / last)
    return shifted.mapIndexed { index, _ -> shifted[0] + index * step }
}

fun rectFromPoints(a: ScratchpadPoint, b: ScratchpadPoint): ScratchpadRect = ScratchpadRect(
    left = min(a.x, b.x), top = min(a.y, b.y), right = max(a.x, b.x), bottom = max(a.y, b.y),
)

fun rectsIntersect(a: ScratchpadRect, b: ScratchpadRect): Boolean =
    a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

fun cardRect(origin: ScratchpadPoint, index: Int, columns: Int, spacing: ScratchpadSpacing): ScratchpadRect {
    val pos = slotPosition(index, columns, spacing)
    return ScratchpadRect(origin.x + pos.x, origin.y + pos.y, origin.x + pos.x + spacing.cardW, origin.y + pos.y + spacing.cardH)
}

// ---------------------------------------------------------------------------
// 来源与提示
// ---------------------------------------------------------------------------

private val PROVIDER_LABELS: Map<String, String> = mapOf(
    "netease" to "网易云音乐",
    "kugou" to "酷狗音乐",
    "qq" to "QQ 音乐",
    "feiniu" to "飞牛",
    "lxmusic" to "洛雪音乐",
    "navidrome" to "Navidrome",
)

/** 来源的称呼：在线平台名 / Navidrome / 本地。 */
fun scratchpadSourceLabel(track: Track): String {
    val id = track.id
    if (!id.startsWith("online:")) return ScratchpadStrings.sourceLocal
    val provider = id.removePrefix("online:").substringBefore(':')
    return PROVIDER_LABELS[provider] ?: provider
}

/** 一首歌的主键（播放记录、评论都按它）。 */
fun scratchpadSongKey(track: Track): String = track.id

data class ScratchpadTip(val key: String, val label: String)

fun scratchpadTips(tab: ScratchpadTab, canReorder: Boolean = true): List<ScratchpadTip> {
    val common = listOf(
        ScratchpadTip(ScratchpadStrings.tipMarqueeKey, ScratchpadStrings.tipMarquee),
        ScratchpadTip("Ctrl + 点", ScratchpadStrings.tipAdd),
    )
    return when (tab) {
        ScratchpadTab.NOTES -> common + listOf(
            ScratchpadTip(ScratchpadStrings.tipReorderKey, ScratchpadStrings.tipReorderGroup),
            ScratchpadTip("Esc", ScratchpadStrings.tipEsc),
        )
        ScratchpadTab.HISTORY -> common + listOf(
            ScratchpadTip(ScratchpadStrings.tipPlayKey, ScratchpadStrings.tipPlay),
            ScratchpadTip("Delete", ScratchpadStrings.tipDelete),
        )
        ScratchpadTab.COMMENTS -> common + listOf(
            ScratchpadTip(ScratchpadStrings.tipOpenKey, ScratchpadStrings.tipOpen),
            ScratchpadTip(ScratchpadStrings.tipTagKey, ScratchpadStrings.tipTag),
        )
        ScratchpadTab.QUEUE -> common + (if (canReorder) listOf(ScratchpadTip(ScratchpadStrings.tipReorderKey, ScratchpadStrings.tipReorder)) else emptyList()) +
            listOf(ScratchpadTip(ScratchpadStrings.tipPlayKey, ScratchpadStrings.tipPlay))
    }
}

// ---------------------------------------------------------------------------
// 播放历史（对应 major historyDays.ts）
// ---------------------------------------------------------------------------

enum class HistoryDayKind { TODAY, YESTERDAY, EARLIER }

data class HistoryDay(val start: Long, val kind: HistoryDayKind, val plays: List<PlayRecord>)

private fun startOfDay(at: Long, zone: TimeZone): Long {
    val calendar = Calendar.getInstance(zone)
    calendar.timeInMillis = at
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

/** 按本地日历的天分段（零点为界）；plays 须新的在前。 */
fun groupPlaysByDay(plays: List<PlayRecord>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<HistoryDay> {
    val today = startOfDay(now, zone)
    val yesterday = startOfDay(today - 1, zone)
    val buckets = ArrayList<Pair<Long, ArrayList<PlayRecord>>>()
    for (play in plays) {
        val start = startOfDay(play.at, zone)
        val last = buckets.lastOrNull()
        if (last == null || last.first != start) {
            val list = ArrayList<PlayRecord>()
            list += play
            buckets += start to list
        } else {
            last.second += play
        }
    }
    return buckets.map { (start, list) ->
        HistoryDay(
            start = start,
            kind = when {
                start >= today -> HistoryDayKind.TODAY
                start == yesterday -> HistoryDayKind.YESTERDAY
                else -> HistoryDayKind.EARLIER
            },
            plays = list,
        )
    }
}

/** 全部作用域最近 7 天的播放记录，合成一条：最后一次播放晚的在前，同一首只留一次。 */
fun mergedHistory(history: Map<String, List<PlayRecord>>, now: Long, limit: Int? = null): List<PlayRecord> {
    val all = RecentPlays.allRecent(history, now)
    val seen = HashSet<String>()
    val out = ArrayList<PlayRecord>()
    for (play in all) {
        if (!seen.add(play.song.id)) continue
        out += play
        if (limit != null && out.size >= limit) break
    }
    return out
}

// ---------------------------------------------------------------------------
// 问候（对应 major historyGreeting.ts）
// ---------------------------------------------------------------------------

enum class GreetingSlot { LATE_NIGHT, DAWN, MORNING, NOON, AFTERNOON, EVENING, NIGHT }

fun greetingSlotOf(hour: Int): GreetingSlot = when {
    hour >= 22 -> GreetingSlot.NIGHT
    hour >= 18 -> GreetingSlot.EVENING
    hour >= 14 -> GreetingSlot.AFTERNOON
    hour >= 11 -> GreetingSlot.NOON
    hour >= 8 -> GreetingSlot.MORNING
    hour >= 5 -> GreetingSlot.DAWN
    else -> GreetingSlot.LATE_NIGHT
}

fun msUntilNextGreetingSlot(now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val calendar = Calendar.getInstance(zone)
    calendar.timeInMillis = now
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val starts = intArrayOf(0, 5, 8, 11, 14, 18, 22)
    val nextStart = starts.firstOrNull { it > hour } ?: 24
    val next = Calendar.getInstance(zone)
    next.timeInMillis = now
    next.set(Calendar.HOUR_OF_DAY, nextStart)
    next.set(Calendar.MINUTE, 0)
    next.set(Calendar.SECOND, 0)
    next.set(Calendar.MILLISECOND, 0)
    return max(1000L, next.timeInMillis - now)
}

// ---------------------------------------------------------------------------
// 歌曲的评论与标签（对应 major songNotesModel / commentCards）
// ---------------------------------------------------------------------------

data class SongNoteRow(
    val key: String,
    val track: Track,
    val comments: List<SongNoteComment>,
    val tags: List<String>,
    val updatedAt: Long,
) {
    val commentCount: Int get() = comments.size
    val timedCount: Int get() = comments.count { it.atMs != null }
    val latestComment: SongNoteComment? get() = comments.maxByOrNull { it.createdAt }
}

fun buildSongNoteRows(entries: Map<String, SongNoteEntry>, tagState: ScratchpadTagState): List<SongNoteRow> {
    val rows = ArrayList<SongNoteRow>()
    for ((key, entry) in entries) {
        val tags = tagState.tagsOf(key).map { it.key }
        rows += SongNoteRow(
            key = key,
            track = entry.track,
            comments = entry.comments,
            tags = tags,
            updatedAt = entry.updatedAt,
        )
    }
    return rows
}

fun tagLabel(key: String, tagNames: Map<String, String>): String = tagNames[key] ?: key

fun commentCountsLabel(commentCount: Int, timedCount: Int): String {
    val parts = ArrayList<String>()
    parts += "$commentCount 条"
    if (timedCount > 0) parts += "$timedCount 处"
    return parts.joinToString(" · ")
}

data class CatalogCardFields(
    val meta: String,
    val tagLine: String,
    val quote: String,
    val counts: String,
)

fun catalogCardFields(row: SongNoteRow, tagNames: Map<String, String>): CatalogCardFields {
    val latest = row.latestComment
    val quote = when {
        latest == null -> ""
        latest.text.isNotEmpty() -> latest.text
        latest.atMs != null -> "标记在 ${SongNotes.formatAt(latest.atMs ?: 0L)}"
        else -> ""
    }
    return CatalogCardFields(
        meta = row.track.artist.ifBlank { "未知歌手" },
        tagLine = row.tags.take(2).joinToString("  ") { "#${tagLabel(it, tagNames)}" },
        quote = quote,
        counts = if (row.commentCount > 0) commentCountsLabel(row.commentCount, row.timedCount) else "只有标签 · ${row.tags.size} 个",
    )
}

/** 卡片/行上的那一小行：前两个标签与评论数。 */
fun songNoteChipLine(row: SongNoteRow?, tagNames: Map<String, String>): String {
    if (row == null) return ""
    val parts = ArrayList<String>()
    row.tags.take(2).forEach { parts += "#${tagLabel(it, tagNames)}" }
    if (row.tags.size > 2) parts += "+${row.tags.size - 2}"
    val head = parts.joinToString(" ")
    if (row.commentCount == 0) return head
    val count = "${row.commentCount} 条"
    return if (head.isNotEmpty()) "$head · $count" else count
}

data class TagGroup(val key: String, val tagKey: String?, val name: String, val rows: List<SongNoteRow>)

const val UNTAGGED_GROUP_KEY = "\u0000untagged"

/** 展开整页按标签分组：「未加标签」放最后，组内按打上标签的先后。 */
fun buildSongNoteTagGroups(
    rows: List<SongNoteRow>,
    tagState: ScratchpadTagState,
    matches: Set<String>?,
    untaggedName: String,
): List<TagGroup> {
    val kept = if (matches != null) rows.filter { it.key in matches } else rows
    val byTag = LinkedHashMap<String, MutableList<SongNoteRow>>()
    val untagged = ArrayList<SongNoteRow>()
    for (row in kept) {
        if (row.tags.isEmpty()) untagged += row
        for (tagKey in row.tags) byTag.getOrPut(tagKey) { ArrayList() } += row
    }
    val known = tagState.order.map { it.key }.toSet()
    val order = tagState.order.map { it.key to it.name } + byTag.keys.filter { it !in known }.map { it to it }
    val groups = ArrayList<TagGroup>()
    for ((tagKey, name) in order) {
        val list = byTag[tagKey] ?: continue
        if (list.isEmpty()) continue
        val rank = tagState.tracksByTag[tagKey].orEmpty()
        val sorted = list.sortedBy { row ->
            val index = rank.indexOf(row.key)
            if (index >= 0) index.toLong() else Long.MAX_VALUE
        }
        groups += TagGroup(key = tagKey, tagKey = tagKey, name = name, rows = sorted)
    }
    if (untagged.isNotEmpty()) {
        groups += TagGroup(
            key = UNTAGGED_GROUP_KEY,
            tagKey = null,
            name = untaggedName,
            rows = untagged.sortedByDescending { it.updatedAt },
        )
    }
    return groups
}

/** 评论搜索：按歌名、歌手、专辑、标签、评论文字匹配。 */
fun searchSongNoteKeys(rows: List<SongNoteRow>, tagNames: Map<String, String>, query: String): Set<String> {
    val needle = query.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return emptySet()
    return rows.filter { row ->
        row.track.title.lowercase(Locale.ROOT).contains(needle) ||
            row.track.artist.lowercase(Locale.ROOT).contains(needle) ||
            row.track.album.lowercase(Locale.ROOT).contains(needle) ||
            row.tags.any { tagLabel(it, tagNames).lowercase(Locale.ROOT).contains(needle) } ||
            row.comments.any { it.text.lowercase(Locale.ROOT).contains(needle) }
    }.map { it.key }.toSet()
}

/** 评论排序（供页面用，包一层）。 */
fun sortSongNoteComments(comments: List<SongNoteComment>, sort: SongNoteSort): List<SongNoteComment> =
    SongNotes.sortComments(comments, sort)

/** 最新的评论和它挂着的歌。 */
fun recentCommentedRows(rows: List<SongNoteRow>, limit: Int = 12): List<SongNoteRow> =
    rows.filter { it.comments.isNotEmpty() || it.tags.isNotEmpty() }
        .sortedByDescending { it.updatedAt }
        .take(limit)

/** 把一批曲目排成队列里的位置索引（当前曲不能移除时跳过）。 */
fun queueMoveBlock(items: List<Track>, indices: List<Int>, targetIndex: Int): List<Track> {
    val picked = indices.distinct().filter { it in items.indices }.sorted()
    if (picked.isEmpty()) return items
    val pickedSet = picked.toSet()
    val remaining = items.filterIndexed { i, _ -> i !in pickedSet }
    val insertAt = min(remaining.size, max(0, targetIndex))
    val next = remaining.take(insertAt) + picked.map { items[it] } + remaining.drop(insertAt)
    return if (next == items) items else next
}
