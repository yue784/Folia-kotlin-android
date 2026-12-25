package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Tags
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.History
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Trash2
import dev.folia.domain.model.PlayRecord

private val PHOTO_TILTS = floatArrayOf(-2.2f, 1.4f, -0.6f, 2f, -1.5f, 0.8f)

private fun photoTilt(index: Int): Float = PHOTO_TILTS[index % PHOTO_TILTS.size]

@Composable
fun ScratchpadHistoryList(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    if (env.history.isEmpty()) {
        CanvasEmpty(Lucide.History, ScratchpadStrings.historyEmpty, modifier)
        return
    }
    val days = remember(env.history, env.now) { groupPlaysByDay(env.history, env.now) }
    val collected = remember(env.entries) { env.entries.mapTo(HashSet()) { it.key } }
    val short = LocalScratchpadLayout.current.short
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scroll),
    ) {
        days.forEach { day ->
            val monthWeekday = scratchpadMonthWeekday(day.start)
            val dayLabel = when (day.kind) {
                HistoryDayKind.EARLIER -> monthWeekday
                else -> "$monthWeekday · ${historyDayLabel(day)}"
            }
            ScratchpadListGroupHeader(
                title = dayLabel,
                countLabel = null,
                mark = ScratchpadShapeKind.TRI,
                isDay = true,
                lead = pad2(scratchpadDayOfMonth(day.start)),
                dayLabel = dayLabel,
                dayCountLabel = ScratchpadStrings.count(day.plays.size),
            )
            day.plays.forEachIndexed { index, play ->
                val track = play.song
                val isCollected = track.id in collected
                ScratchpadListRow(
                    row = ScratchpadRowData(
                        key = track.id,
                        song = track,
                        meta = historyPlayMeta(play),
                        noteLine = latestCommentLine(env.comments, track.id),
                        fresh = track.id in env.host.freshKeys,
                        actions = listOf(
                            ScratchpadRowAction("play", Lucide.Play, ScratchpadStrings.play, { env.playNow(track) }),
                            ScratchpadRowAction("enqueue", Lucide.ListPlus, ScratchpadStrings.enqueue, { env.enqueue(listOf(track)) }),
                            if (isCollected) {
                                ScratchpadRowAction("collect", Lucide.Check, ScratchpadStrings.collect, {}, enabled = false)
                            } else {
                                ScratchpadRowAction("collect", Lucide.NotebookPen, ScratchpadStrings.collect, {
                                    env.collect(listOf(track), ScratchpadStrings.originHistory)
                                })
                            },
                            ScratchpadRowAction("playlist", Lucide.Star, ScratchpadStrings.addToPlaylist, {
                                env.openPlaylistPicker(listOf(track), ScratchpadStrings.addToPlaylist)
                            }),
                        ),
                        primary = { env.playNow(track) },
                    ),
                    height = if (short) 52.dp else 60.dp,
                    photoCover = true,
                    photoTilt = photoTilt(index),
                    revealTap = true,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun latestCommentLine(comments: Map<String, dev.folia.domain.model.SongNoteEntry>, trackId: String): String? {
    val entry = comments[trackId] ?: return null
    val latest = entry.comments.maxByOrNull { it.createdAt } ?: return null
    return when {
        latest.text.isNotBlank() -> latest.text.replace('\n', ' ')
        latest.atMs != null -> ScratchpadStrings.markOnly(dev.folia.domain.model.SongNotes.formatAt(latest.atMs!!))
        else -> null
    }
}

@Composable
fun ScratchpadHistoryCanvas(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    val days = remember(env.history, env.now) { groupPlaysByDay(env.history, env.now) }
    val groups = remember(days, env.comments) {
        days.map { day ->
            val monthWeekday = scratchpadMonthWeekday(day.start)
            val dayLabel = when (day.kind) {
                HistoryDayKind.EARLIER -> monthWeekday
                else -> "$monthWeekday · ${historyDayLabel(day)}"
            }
            ScratchpadCanvasGroup(
                key = day.start.toString(),
                label = dayLabel,
                mark = ScratchpadShapeKind.TRI,
                isDay = true,
                lead = pad2(scratchpadDayOfMonth(day.start)),
                dayLabel = dayLabel,
                jumpLabel = historyDayLabel(day),
                entries = day.plays.map { play ->
                    ScratchpadCanvasEntry(
                        key = play.song.id,
                        song = play.song,
                        meta = scratchpadClock(play.at),
                        noteLine = latestCommentLine(env.comments, play.song.id),
                        isCurrent = play.song.id == env.currentTrack?.id,
                    )
                },
                buttons = listOf(
                    ScratchpadCanvasButton(
                        "enqueue-group",
                        Lucide.ListPlus,
                        ScratchpadStrings.enqueueGroup,
                        { env.enqueue(day.plays.map { it.song }) },
                    ),
                    ScratchpadCanvasButton(
                        "add-group",
                        Lucide.Star,
                        ScratchpadStrings.addGroupToPlaylist,
                        { env.openPlaylistPicker(day.plays.map { it.song }, ScratchpadStrings.addGroupToPlaylist) },
                        enabled = env.playlistTargets(day.plays.map { it.song }),
                    ),
                ),
            )
        }
    }
    val side = ScratchpadSide(
        mark = ScratchpadShapeKind.TRI,
        tips = scratchpadTips(ScratchpadTab.HISTORY),
        locateCurrent = false,
    )
    ScratchpadCanvas(
        groups = groups,
        modifier = modifier,
        variant = ScratchpadCardVariant.PHOTO,
        spacing = PHOTO_SPACING,
        expanded = true,
        side = side,
        selectionActions = { selected ->
            val tracks = selected.map { it.song }
            val entries = selected
            listOf(
                ScratchpadActionItem("enqueue", ScratchpadStrings.enqueue, Lucide.ListPlus, run = { env.enqueue(tracks) }),
                ScratchpadActionItem("collect", ScratchpadStrings.collect, Lucide.NotebookPen, run = {
                    env.collect(tracks, ScratchpadStrings.originHistory)
                }),
                ScratchpadActionItem(
                    "playlist",
                    ScratchpadStrings.addToPlaylist,
                    Lucide.Star,
                    run = { env.openPlaylistPicker(tracks, ScratchpadStrings.addToPlaylist) },
                    disabled = !env.playlistTargets(tracks),
                ),
                ScratchpadActionItem("tag", ScratchpadStrings.batchTag, Lucide.Tags, run = {
                    env.host.tagPopover = ScratchpadTagPopover.Batch(tracks)
                }),
                ScratchpadActionItem("forget", ScratchpadStrings.deleteFromHistory, Lucide.Trash2, run = {
                    val ids = entries.mapTo(HashSet()) { it.song.id }
                    env.player.forgetPlays(ids)
                    env.host.flashStatus(ScratchpadStrings.historyDeleted(ids.size))
                }),
            )
        },
        onPlay = { env.playNow(it.song) },
        onDelete = { selected ->
            val ids = selected.mapTo(HashSet()) { it.song.id }
            env.player.forgetPlays(ids)
            env.host.flashStatus(ScratchpadStrings.historyDeleted(ids.size))
        },
        onEscape = { env.host.collapse() },
        bottomPadding = 24.dp,
    )
}

@Composable
fun ScratchpadHistoryFooter(env: ScratchpadEnv, panel: Boolean) {
    val colors = env.colors
    val short = LocalScratchpadLayout.current.short
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .padding(
                start = 18.dp,
                end = 14.dp,
                top = if (short) 6.dp else 14.dp,
                bottom = if (short) 8.dp else if (panel) 16.dp else 22.dp,
            ),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.text.BasicText(
            text = ScratchpadStrings.historyListHint,
            style = androidx.compose.ui.text.TextStyle(
                color = colors.textSoft,
                fontSize = 11.5.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                lineHeight = 17.sp,
            ),
        )
    }
}
