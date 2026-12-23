package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Tags
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import dev.folia.domain.model.ScratchpadEntries
import dev.folia.domain.model.SongNoteEntry
import kotlinx.coroutines.delay

private fun latestNoteLine(comments: Map<String, SongNoteEntry>, trackId: String): String? {
    val entry = comments[trackId] ?: return null
    val latest = entry.comments.maxByOrNull { it.createdAt } ?: return null
    return when {
        latest.text.isNotBlank() -> latest.text.replace('\n', ' ')
        latest.atMs != null -> ScratchpadStrings.markOnly(SongNotesFormat.formatAt(latest.atMs ?: 0L))
        else -> null
    }
}

private object SongNotesFormat {
    fun formatAt(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        return "%02d:%02d".format(total / 60, total % 60)
    }
}

@Composable
fun ScratchpadNotesList(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    if (env.entries.isEmpty()) {
        CanvasEmpty(Lucide.NotebookPen, ScratchpadStrings.emptyNotes, modifier)
        return
    }
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scroll),
    ) {
        notesGroups(env.entries).forEach { group ->
            val tracks = group.entries.map { it.track }
            val addable = env.playlistTargets(tracks)
            ScratchpadListGroupHeader(
                title = group.label,
                countLabel = ScratchpadStrings.count(group.entries.size),
                mark = ScratchpadShapeKind.CIRCLE,
                buttons = listOf(
                    ScratchpadCanvasButton("enqueue-group", Lucide.ListPlus, ScratchpadStrings.enqueueGroup, { env.enqueue(tracks) }),
                    ScratchpadCanvasButton(
                        "add-group",
                        Lucide.Star,
                        ScratchpadStrings.addGroupToPlaylist,
                        { env.openPlaylistPicker(tracks, ScratchpadStrings.addGroupToPlaylist) },
                        enabled = addable,
                    ),
                ),
            )
            group.entries.forEach { entry ->
                val track = entry.track
                val actions = listOf(
                    ScratchpadRowAction("play", Lucide.Play, ScratchpadStrings.play, onClick = { env.playNow(track) }),
                    ScratchpadRowAction("enqueue", Lucide.ListPlus, ScratchpadStrings.enqueue, onClick = { env.enqueue(listOf(track)) }),
                    ScratchpadRowAction("playlist", Lucide.Star, ScratchpadStrings.addToPlaylist, onClick = {
                        env.openPlaylistPicker(listOf(track), ScratchpadStrings.addToPlaylist)
                    }),
                    ScratchpadRowAction("remove", Lucide.X, ScratchpadStrings.remove, onClick = {
                        env.player.removeScratchpadEntries(setOf(entry.key))
                    }),
                )
                ScratchpadListRow(
                    row = ScratchpadRowData(
                        key = entry.key,
                        song = track,
                        meta = listOf(track.artist.ifBlank { "未知歌手" }, group.label).joinToString(" · "),
                        noteLine = latestNoteLine(env.comments, track.id),
                        fresh = entry.key in env.host.freshKeys,
                        actions = actions,
                        primary = { env.playNow(track) },
                    ),
                    showMetaItalic = true,
                    notePaper = true,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun ScratchpadNotesCanvas(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    val groups = remember(env.entries, env.comments, env.tags) {
        notesGroups(env.entries).map { group ->
            val tracks = group.entries.map { it.track }
            ScratchpadCanvasGroup(
                key = group.key,
                label = group.label,
                mark = ScratchpadShapeKind.CIRCLE,
                jumpLabel = group.label,
                entries = group.entries.map { entry ->
                    ScratchpadCanvasEntry(
                        key = entry.key,
                        song = entry.track,
                        meta = listOf(entry.track.artist.ifBlank { "未知歌手" }, group.label).joinToString(" · "),
                        noteLine = latestNoteLine(env.comments, entry.track.id),
                        isCurrent = entry.key == env.currentTrack?.id,
                    )
                },
                buttons = listOf(
                    ScratchpadCanvasButton("enqueue-group", Lucide.ListPlus, ScratchpadStrings.enqueueGroup, { env.enqueue(tracks) }),
                    ScratchpadCanvasButton(
                        "add-group",
                        Lucide.Star,
                        ScratchpadStrings.addGroupToPlaylist,
                        { env.openPlaylistPicker(tracks, ScratchpadStrings.addGroupToPlaylist) },
                        enabled = env.playlistTargets(tracks),
                    ),
                ),
            )
        }
    }
    val side = ScratchpadSide(
        mark = ScratchpadShapeKind.CIRCLE,
        tips = scratchpadTips(ScratchpadTab.NOTES),
        locateCurrent = false,
    )
    ScratchpadCanvas(
        groups = groups,
        modifier = modifier,
        variant = ScratchpadCardVariant.NOTE,
        spacing = NOTE_SPACING,
        expanded = true,
        freshKeys = env.host.freshKeys,
        side = side,
        selectionActions = { selected ->
            val tracks = selected.map { it.song }
            val notes = selected
            listOf(
                ScratchpadActionItem("enqueue", ScratchpadStrings.enqueue, Lucide.ListPlus, run = { env.enqueue(tracks) }),
                ScratchpadActionItem(
                    "playlist",
                    ScratchpadStrings.addToPlaylist,
                    Lucide.Star,
                    run = { env.openPlaylistPicker(tracks, ScratchpadStrings.addToPlaylist) },
                    disabled = !env.playlistTargets(tracks),
                ),
                ScratchpadActionItem("tag", ScratchpadStrings.batchTag, Lucide.Tags, run = { env.host.tagPopover = ScratchpadTagPopover.Batch(tracks) }),
                ScratchpadActionItem("remove", ScratchpadStrings.removeSelected, Lucide.Trash2, run = {
                    env.player.removeScratchpadEntries(notes.mapTo(HashSet()) { it.key })
                }),
            )
        },
        onPlay = { env.playNow(it.song) },
        onMove = { groupKey, keys, target ->
            env.player.moveScratchpadEntries(groupKey, keys, target)
        },
        onDelete = { selected ->
            env.player.removeScratchpadEntries(selected.mapTo(HashSet()) { it.key })
        },
        onEscape = { env.host.collapse() },
        bottomPadding = 24.dp,
    )
}

@Composable
fun ScratchpadNotesFooter(env: ScratchpadEnv, panel: Boolean) {
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(CLEAR_CONFIRM_MS)
            confirming = false
        }
    }
    val tracks = env.entries.map { it.track }
    ScratchpadFooterRow(
        paddingBottom = if (panel) 16.dp else 22.dp,
    ) {
        ScratchpadPill(
            text = ScratchpadStrings.enqueueAll,
            onClick = { env.enqueue(tracks) },
            icon = Lucide.ListPlus,
            solid = true,
            enabled = tracks.isNotEmpty(),
        )
        ScratchpadPill(
            text = ScratchpadStrings.replaceQueue,
            onClick = { env.replaceQueue(tracks) },
            icon = Lucide.Play,
            enabled = tracks.isNotEmpty(),
        )
        ScratchpadPill(
            text = ScratchpadStrings.saveAllToPlaylist,
            onClick = { env.openPlaylistPicker(tracks, ScratchpadStrings.saveAllToPlaylist) },
            icon = Lucide.Star,
            enabled = tracks.isNotEmpty() && env.playlistTargets(tracks),
        )
        // footer hint / status
        Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            val status = env.host.statusNote
            if (status != null) {
                androidx.compose.foundation.text.BasicText(
                    text = status,
                    style = androidx.compose.ui.text.TextStyle(color = env.colors.textSoft, fontSize = 11.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
        ScratchpadPill(
            text = if (confirming) "" else ScratchpadStrings.clear,
            onClick = {
                if (confirming) {
                    env.player.clearScratchpadEntries()
                    confirming = false
                } else {
                    confirming = true
                }
            },
            icon = Lucide.Trash2,
            confirming = confirming,
            confirmingText = ScratchpadStrings.confirmClear,
            enabled = tracks.isNotEmpty(),
        )
    }
}
