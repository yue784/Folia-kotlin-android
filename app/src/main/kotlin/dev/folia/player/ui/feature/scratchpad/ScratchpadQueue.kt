package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ListEnd
import com.composables.icons.lucide.ListMusic
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.ListStart
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Tags
import com.composables.icons.lucide.Trash2
import dev.folia.domain.model.Track

private fun queueBatch(env: ScratchpadEnv, queue: List<Track>, indices: Set<Int>, op: QueueBatchOp): List<Track> {
    val filtered = if (op == QueueBatchOp.NEXT || op == QueueBatchOp.REMOVE) {
        indices - env.currentIndex
    } else indices
    val result = applyQueueBatchOperation(queue, filtered, op, env.currentIndex)
    return if (result.changed) result.nextQueue else queue
}

private fun queueRowActionList(
    env: ScratchpadEnv,
    queue: List<Track>,
    index: Int,
    isCurrent: Boolean,
    collected: Set<String>,
    onOrder: (List<Track>) -> Unit,
): List<ScratchpadRowAction> {
    val track = queue[index]
    val actions = ArrayList<ScratchpadRowAction>()
    if (!env.readOnlyQueue) {
        actions += ScratchpadRowAction("play", Lucide.Play, ScratchpadStrings.play, onClick = { env.playQueueAt(index) })
        actions += ScratchpadRowAction("next", Lucide.ListStart, ScratchpadStrings.playNext, onClick = {
            onOrder(queueBatch(env, queue, setOf(index), QueueBatchOp.NEXT))
        }, enabled = !isCurrent)
        actions += ScratchpadRowAction("end", Lucide.ListEnd, ScratchpadStrings.moveToEnd, onClick = {
            onOrder(queueBatch(env, queue, setOf(index), QueueBatchOp.END))
        })
    }
    if (track.id in collected) {
        actions += ScratchpadRowAction("collect", Lucide.Check, ScratchpadStrings.collect, {}, enabled = false)
    } else {
        actions += ScratchpadRowAction("collect", Lucide.NotebookPen, ScratchpadStrings.collect, onClick = {
            env.collect(listOf(track), ScratchpadStrings.originQueue)
        })
    }
    actions += ScratchpadRowAction("playlist", Lucide.Star, ScratchpadStrings.addToPlaylist, onClick = {
        env.openPlaylistPicker(listOf(track), ScratchpadStrings.addToPlaylist)
    })
    if (!env.readOnlyQueue) {
        actions += ScratchpadRowAction(
            id = "remove",
            icon = Lucide.Trash2,
            label = ScratchpadStrings.removeFromQueue,
            onClick = { onOrder(queueBatch(env, queue, setOf(index), QueueBatchOp.REMOVE)) },
            enabled = !isCurrent,
            title = if (isCurrent) ScratchpadStrings.cannotRemoveCurrent else ScratchpadStrings.removeFromQueue,
        )
    }
    return actions
}

@Composable
fun ScratchpadQueuePanel(
    env: ScratchpadEnv,
    queue: List<Track>,
    onOrder: (List<Track>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val short = LocalScratchpadLayout.current.short
    if (queue.isEmpty()) {
        CanvasEmpty(Lucide.ListMusic, ScratchpadStrings.queueEmpty, modifier)
        return
    }
    var showPlayed by remember { mutableStateOf(false) }
    val currentIndex = env.currentIndex
    val playedCount = currentIndex.coerceAtLeast(0)
    val collected = remember(env.entries) { env.entries.mapTo(HashSet()) { it.key } }
    val filtered = if (showPlayed) queue else queue.drop(playedCount)
    val offset = if (showPlayed) 0 else playedCount
    Column(modifier.fillMaxSize()) {
        if (playedCount > 0) {
            PlayedToggle(expanded = showPlayed, count = playedCount) { showPlayed = !showPlayed }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 14.dp, bottom = 6.dp)
                .background(colors.film),
        ) {
            FilmTableBackground(Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                filtered.forEachIndexed { i, track ->
                    val originalIndex = offset + i
                    val isCurrent = originalIndex == currentIndex
                    val isDimmed = originalIndex < currentIndex
                    ScratchpadListRow(
                        row = ScratchpadRowData(
                            key = queueRowKeyAt(queue, originalIndex),
                            song = track,
                            meta = listOf(track.artist.ifBlank { "未知歌手" }, scratchpadSourceLabel(track)).joinToString(" · "),
                            noteLine = queueNoteLine(env, track.id),
                            current = isCurrent,
                            actions = queueRowActionList(env, queue, originalIndex, isCurrent, collected, onOrder),
                            primary = { env.playQueueAt(originalIndex) },
                        ),
                        height = if (short) 48.dp else 56.dp,
                        filmTable = true,
                        edgeLabel = formatDurationMs(track.durationMs),
                        edgeAccent = isCurrent,
                        revealTap = true,
                        modifier = if (isDimmed) Modifier else Modifier,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        val status = env.host.statusNote
        if (status != null) {
            androidx.compose.foundation.text.BasicText(
                text = status,
                style = androidx.compose.ui.text.TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
    }
}

private fun queueNoteLine(env: ScratchpadEnv, trackId: String): String? {
    val entry = env.comments[trackId] ?: return null
    val latest = entry.comments.maxByOrNull { it.createdAt } ?: return null
    return when {
        latest.text.isNotBlank() -> latest.text.replace('\n', ' ')
        latest.atMs != null -> ScratchpadStrings.markOnly(dev.folia.domain.model.SongNotes.formatAt(latest.atMs ?: 0L))
        else -> null
    }
}

@Composable
fun ScratchpadQueueCanvas(
    env: ScratchpadEnv,
    queue: List<Track>,
    onOrder: (List<Track>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keys = remember(queue) { queueRowKeys(queue) }
    val keyIndex: Map<String, Int> = remember(keys) { keys.mapIndexed { i, key -> key to i }.toMap() }
    val groups = remember(queue, keys, env.comments, env.currentIndex) {
        val entries = queue.mapIndexed { index, track ->
            val key = keys[index]
            ScratchpadCanvasEntry(
                key = key,
                song = track,
                meta = listOf(track.artist.ifBlank { "未知歌手" }, scratchpadSourceLabel(track)).joinToString(" · "),
                isCurrent = index == env.currentIndex,
                isDimmed = index < env.currentIndex,
                position = index + 1,
                noteLine = queueNoteLine(env, track.id),
            )
        }
        listOf(
            ScratchpadCanvasGroup(
                key = "queue",
                label = ScratchpadStrings.queue,
                entries = entries,
                mark = ScratchpadShapeKind.CHEV,
                jumpLabel = ScratchpadStrings.queue,
            )
        )
    }
    val side = ScratchpadSide(
        mark = ScratchpadShapeKind.CHEV,
        tips = scratchpadTips(ScratchpadTab.QUEUE, canReorder = !env.readOnlyQueue),
        chunk = 50,
        locateLabel = ScratchpadStrings.locateCurrent,
    )
    val selectedKeys = remember { emptySet<String>() }
    ScratchpadCanvas(
        groups = groups,
        modifier = modifier,
        variant = ScratchpadCardVariant.FILM,
        spacing = FILM_SPACING,
        expanded = true,
        side = side,
        currentKey = groups.firstOrNull()?.entries?.firstOrNull { it.isCurrent }?.key,
        currentLabel = ScratchpadStrings.nowPlaying,
        playLabel = ScratchpadStrings.playFromQueue,
        selectionActions = { selected ->
            val indices = selected.mapNotNull { entry -> keyIndex[entry.key] }.toSet()
            val tracks = selected.map { it.song }
            val containsCurrent = env.currentIndex in indices
            listOf(
                ScratchpadActionItem("next", ScratchpadStrings.playNext, Lucide.ListStart, run = {
                    if (indices.isNotEmpty()) onOrder(queueBatch(env, queue, indices, QueueBatchOp.NEXT))
                }, disabled = indices.isEmpty() || indices == setOf(env.currentIndex)),
                ScratchpadActionItem("end", ScratchpadStrings.moveToEnd, Lucide.ListEnd, run = {
                    if (indices.isNotEmpty()) onOrder(queueBatch(env, queue, indices, QueueBatchOp.END))
                }),
                ScratchpadActionItem("collect", ScratchpadStrings.collect, Lucide.NotebookPen, run = {
                    env.collect(tracks, ScratchpadStrings.originQueue)
                }),
                ScratchpadActionItem(
                    "playlist",
                    ScratchpadStrings.addToPlaylist,
                    Lucide.Star,
                    run = { env.openPlaylistPicker(tracks, ScratchpadStrings.addToPlaylist) },
                    disabled = !env.playlistTargets(tracks),
                ),
                ScratchpadActionItem(
                    "remove",
                    ScratchpadStrings.removeFromQueue,
                    Lucide.Trash2,
                    run = {
                        if (indices.isNotEmpty()) onOrder(queueBatch(env, queue, indices, QueueBatchOp.REMOVE))
                    },
                    disabled = containsCurrent,
                    title = if (containsCurrent) ScratchpadStrings.cannotRemoveCurrent else null,
                ),
            )
        },
        onPlay = { entry ->
            val index = keyIndex[entry.key] ?: -1
            if (index >= 0) env.playQueueAt(index)
        },
        onMove = if (env.readOnlyQueue) null else { _, movingKeys, targetIndex ->
            val indices = movingKeys.mapNotNull { keyIndex[it] }
            val next = queueMoveBlock(queue, indices, targetIndex)
            if (next != queue) onOrder(next)
        },
        onDelete = if (env.readOnlyQueue) null else { selected ->
            val indices = selected.mapNotNull { keyIndex[it.key] }.toSet()
            if (indices.isNotEmpty()) onOrder(queueBatch(env, queue, indices, QueueBatchOp.REMOVE))
        },
        onEscape = { env.host.collapse() },
        bottomPadding = 24.dp,
    )
}
