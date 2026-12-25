package dev.folia.player.ui.feature.scratchpad

import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineTrackUri
import java.util.Calendar
import java.util.TimeZone

// ---------------------------------------------------------------------------
// 收起态面板常量（其余随视口变化的尺寸见 ScratchpadLayout.kt）
// ---------------------------------------------------------------------------

const val SCRATCHPAD_PANEL_MAX = 368f
const val PANEL_PROTRUDE = 36f
/** 面板里细纸带的文字与装饰相对展开整页往左挪这么多（上游 --scratchpad-slim-shift）。 */
const val PANEL_SLIM_SHIFT = 160f

const val EDGE_HEIGHT_MIN = 96f
const val EDGE_TOP_PX = 72f
const val EDGE_BOTTOM_GAP_PX = 24f

const val CLEAR_CONFIRM_MS = 3000L
const val FRESH_MS = 1400L

fun edgeHeightFor(viewportHeight: Float): Float =
    (viewportHeight * 0.2f - 76f).coerceIn(EDGE_HEIGHT_MIN, 168f)

// ---------------------------------------------------------------------------
// 文案与时间格式
// ---------------------------------------------------------------------------

private val WEEKDAYS_ZH = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

fun scratchpadWeekday(start: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = start }
    return WEEKDAYS_ZH[calendar.get(Calendar.DAY_OF_WEEK) - 1]
}

fun scratchpadMonthWeekday(start: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = start }
    return "${calendar.get(Calendar.MONTH) + 1}月 ${scratchpadWeekday(start, zone)}"
}

fun scratchpadDayDate(start: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = start }
    return "${calendar.get(Calendar.MONTH) + 1}月${calendar.get(Calendar.DAY_OF_MONTH)}日 ${scratchpadWeekday(start, zone)}"
}

fun scratchpadDayOfMonth(start: Long, zone: TimeZone = TimeZone.getDefault()): Int =
    Calendar.getInstance(zone).apply { timeInMillis = start }.get(Calendar.DAY_OF_MONTH)

fun pad2(value: Int): String = value.toString().padStart(2, '0')

fun scratchpadClock(at: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = at }
    return "${pad2(calendar.get(Calendar.HOUR_OF_DAY))}:${pad2(calendar.get(Calendar.MINUTE))}"
}

fun scratchpadMonthDayClock(at: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(zone).apply { timeInMillis = at }
    return "${calendar.get(Calendar.MONTH) + 1}/${calendar.get(Calendar.DAY_OF_MONTH)} ${pad2(calendar.get(Calendar.HOUR_OF_DAY))}:${pad2(calendar.get(Calendar.MINUTE))}"
}

fun formatDurationMs(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

/** 当前时段问候句（按 [now] 取，随机挑也稳定）。 */
fun greetingText(long: Boolean, now: Long = System.currentTimeMillis(), seed: Int? = null): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = now }
    val slot = greetingSlotOf(calendar.get(Calendar.HOUR_OF_DAY))
    val list = (if (long) ScratchpadStrings.greetingLong else ScratchpadStrings.greetingShort).getValue(slot)
    val index = (seed ?: ((now / 60_000L) % list.size).toInt()) % list.size
    return list[index]
}

/** 历史组的副标题：今天 / 昨天 / 更早（更早年月日都在）。 */
fun historyDayLabel(day: HistoryDay): String = when (day.kind) {
    HistoryDayKind.TODAY -> ScratchpadStrings.today
    HistoryDayKind.YESTERDAY -> ScratchpadStrings.yesterday
    HistoryDayKind.EARLIER -> scratchpadDayDate(day.start)
}

/** 行上/卡片上的 meta：歌手 · 来源 · 时间。 */
fun historyPlayMeta(play: PlayRecord): String {
    val parts = ArrayList<String>()
    if (play.song.artist.isNotBlank()) parts += play.song.artist
    parts += scratchpadSourceLabel(play.song)
    parts += scratchpadClock(play.at)
    return parts.joinToString(" · ")
}

// ---------------------------------------------------------------------------
// 歌单条目转换 / 可加判断
// ---------------------------------------------------------------------------

fun playlistRefOf(track: Track): PlaylistEntryRef {
    if (track.id.startsWith("online:")) {
        val ref = OnlineTrackUri.parse(track.uri)
        val provider = ref?.providerId ?: track.id.removePrefix("online:").substringBefore(':')
        val mediaId = ref?.mediaId ?: track.id.removePrefix("online:").substringAfter(':')
        return PlaylistEntryRef.Online(
            providerId = provider,
            mediaId = mediaId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            coverUrl = track.coverUrl,
            durationMs = track.durationMs,
            providerData = ref?.extra.orEmpty(),
        )
    }
    return PlaylistEntryRef.Local(track.id)
}

fun canAddTrackToPlaylist(track: Track): Boolean = track.id.isNotBlank()

// ---------------------------------------------------------------------------
// 队列批量操作（对应 major useScratchpadQueue 的 applyQueueBatchOperation）
// ---------------------------------------------------------------------------

enum class QueueBatchOp { NEXT, END, REMOVE }

data class QueueBatchResult(
    val nextQueue: List<Track>,
    val changed: Boolean,
)

fun applyQueueBatchOperation(queue: List<Track>, indices: Set<Int>, op: QueueBatchOp, currentIndex: Int): QueueBatchResult {
    val picked = indices.filter { it in queue.indices }.sorted()
    if (picked.isEmpty()) return QueueBatchResult(queue, false)
    val pickedSet = picked.toSet()
    val pickedTracks = picked.map { queue[it] }
    return when (op) {
        QueueBatchOp.REMOVE -> {
            val next = queue.filterIndexed { i, _ -> i !in pickedSet }
            QueueBatchResult(next, next != queue)
        }
        QueueBatchOp.END -> {
            val rest = queue.filterIndexed { i, _ -> i !in pickedSet }
            val next = rest + pickedTracks
            QueueBatchResult(next, next != queue)
        }
        QueueBatchOp.NEXT -> {
            val currentTrack = queue.getOrNull(currentIndex)
            val rest = queue.filterIndexed { i, _ -> i !in pickedSet }
            val at = if (currentTrack == null) 0 else rest.indexOfFirst { it.id == currentTrack.id } + 1
            val safeAt = at.coerceIn(0, rest.size)
            val next = rest.take(safeAt) + pickedTracks + rest.drop(safeAt)
            QueueBatchResult(next, next != queue)
        }
    }
}

/** 队列行 key：同曲重复出现加序号（对应 major `${songKey}#${occurrence}`）。 */
fun queueRowKeys(queue: List<Track>): List<String> {
    val seen = HashMap<String, Int>()
    return queue.map { track ->
        val count = (seen[track.id] ?: 0) + 1
        seen[track.id] = count
        "${track.id}#$count"
    }
}

fun queueRowKeyAt(queue: List<Track>, index: Int): String = queueRowKeys(queue).getOrElse(index) { "" }

// ---------------------------------------------------------------------------
// 评论排序（本端页面共用）
// ---------------------------------------------------------------------------

enum class CommentsSort(val id: String, val label: String) {
    WRITTEN("written", "按写的时间"),
    TIMELINE("timeline", "按时间轴"),
}

fun songNoteSortOf(sort: CommentsSort): dev.folia.domain.model.SongNoteSort =
    if (sort == CommentsSort.WRITTEN) dev.folia.domain.model.SongNoteSort.WRITTEN else dev.folia.domain.model.SongNoteSort.TIMELINE

/** CSS 的 em 单位（Compose 没有现成的 Double 扩展属性）。 */
val Double.em: androidx.compose.ui.unit.TextUnit
    get() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Em)
