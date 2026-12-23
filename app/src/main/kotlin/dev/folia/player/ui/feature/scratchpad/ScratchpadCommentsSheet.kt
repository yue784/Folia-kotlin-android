package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.MessageSquareQuote
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Tags

@Composable
fun ScratchpadCommentsSheet(
    env: ScratchpadEnv,
    searchQuery: String,
    focusTag: String?,
    focusNonce: Int,
    modifier: Modifier = Modifier,
) {
    val rows = remember(env.comments, env.tags) { buildSongNoteRows(env.comments, env.tags) }
    if (rows.isEmpty()) {
        CanvasEmpty(Lucide.MessageSquareQuote, ScratchpadStrings.emptyComments, modifier)
        return
    }
    val tagNames = env.tagNames
    val matches = remember(rows, tagNames, searchQuery) {
        if (searchQuery.isBlank()) null else searchSongNoteKeys(rows, tagNames, searchQuery)
    }
    val groups = remember(rows, env.tags, matches) {
        buildSongNoteTagGroups(rows, env.tags, matches, ScratchpadStrings.untagged)
    }
    if (groups.isEmpty()) {
        CanvasEmpty(Lucide.Search, ScratchpadStrings.searchEmpty, modifier)
        return
    }
    val canvasGroups = remember(groups, tagNames, env.currentTrack, env.tags) {
        groups.map { group ->
            val songs = group.rows.map { it.track }
            val label = if (group.tagKey != null) "#${group.name}" else group.name
            val entries = group.rows.mapIndexed { index, row ->
                val fields = catalogCardFields(row, tagNames)
                ScratchpadCanvasEntry(
                    key = groupEntryKey(group.key, row.key),
                    song = row.track,
                    meta = fields.meta,
                    catalogNumber = ScratchpadStrings.catalogNumber(pad2(index + 1)),
                    tagLine = fields.tagLine,
                    quote = fields.quote,
                    counts = fields.counts,
                    isCurrent = row.key == env.currentTrack?.id,
                    noteLine = null,
                )
            }
            val buttons = ArrayList<ScratchpadCanvasButton>()
            buttons += ScratchpadCanvasButton(
                "play-group",
                Lucide.Play,
                ScratchpadStrings.playGroup,
                { env.replaceQueue(songs) },
            )
            buttons += ScratchpadCanvasButton(
                "enqueue-group",
                Lucide.ListPlus,
                ScratchpadStrings.enqueueGroup,
                { env.enqueue(songs) },
            )
            buttons += ScratchpadCanvasButton(
                "collect-group",
                Lucide.NotebookPen,
                ScratchpadStrings.collectGroup,
                { env.collect(songs, label) },
            )
            buttons += ScratchpadCanvasButton(
                "save-group",
                Lucide.Star,
                ScratchpadStrings.addGroupToPlaylist,
                { env.openPlaylistPicker(songs, ScratchpadStrings.addGroupToPlaylist) },
                enabled = env.playlistTargets(songs),
            )
            if (group.tagKey != null) {
                buttons += ScratchpadCanvasButton(
                    "manage-tag",
                    Lucide.Tags,
                    ScratchpadStrings.manageTag,
                    { env.host.tagPopover = ScratchpadTagPopover.Editor(group.tagKey) },
                )
            }
            val focusKey = if (focusTag != null && group.tagKey == focusTag) {
                entries.firstOrNull()?.key
            } else null
            Triple(
                ScratchpadCanvasGroup(
                    key = group.key,
                    label = label,
                    entries = entries,
                    buttons = buttons,
                    mark = ScratchpadShapeKind.BRACKET,
                    jumpLabel = group.name,
                ),
                focusKey,
                group.tagKey,
            )
        }
    }
    val side = ScratchpadSide(
        mark = ScratchpadShapeKind.BRACKET,
        tips = scratchpadTips(ScratchpadTab.COMMENTS),
        locateCurrent = false,
    )
    val focusKey = canvasGroups.firstNotNullOfOrNull { it.second }
    val tagKeyByEntry = remember(canvasGroups) {
        val map = HashMap<String, String?>()
        canvasGroups.forEach { (group, _, tagKey) ->
            group.entries.forEach { map[it.key] = tagKey }
        }
        map
    }
    ScratchpadCanvas(
        groups = canvasGroups.map { it.first },
        modifier = modifier,
        variant = ScratchpadCardVariant.CATALOG,
        spacing = CATALOG_SPACING,
        expanded = true,
        side = side,
        focusKey = focusKey,
        selectionActions = { selected ->
            val songs = selected.map { it.song }
            val actions = ArrayList<ScratchpadActionItem>()
            actions += ScratchpadActionItem("enqueue", ScratchpadStrings.enqueue, Lucide.ListPlus, run = { env.enqueue(songs) })
            actions += ScratchpadActionItem(
                "playlist",
                ScratchpadStrings.addToPlaylist,
                Lucide.Star,
                run = { env.openPlaylistPicker(songs, ScratchpadStrings.addToPlaylist) },
                disabled = !env.playlistTargets(songs),
            )
            actions += ScratchpadActionItem("collect", ScratchpadStrings.collect, Lucide.NotebookPen, run = {
                env.collect(songs, ScratchpadStrings.commentsTitle)
            })
            actions += ScratchpadActionItem("tag", ScratchpadStrings.batchTag, Lucide.Tags, run = {
                env.host.tagPopover = ScratchpadTagPopover.Batch(songs)
            })
            val byTag = LinkedHashMap<String, MutableList<String>>()
            selected.forEach { entry ->
                val tagKey = tagKeyByEntry[entry.key] ?: return@forEach
                byTag.getOrPut(tagKey) { ArrayList() } += entry.song.id
            }
            byTag.forEach { (tagKey, ids) ->
                val name = tagNames[tagKey] ?: tagKey
                actions += ScratchpadActionItem(
                    id = "untag-$tagKey",
                    label = ScratchpadStrings.removeTagFromSelection(name),
                    icon = Lucide.Tags,
                    run = {
                        env.untagSongs(ids, name)
                        env.host.flashStatus("从 ${ids.size} 首上去掉了 #$name")
                    },
                )
            }
            actions
        },
        onPlay = { entry -> env.playNow(entry.song) },
        onActivate = { entry ->
            env.host.commentTrack = entry.song
            env.host.collapse()
        },
        onEscape = { env.host.collapse() },
        bottomPadding = 24.dp,
    )
    @Suppress("UNUSED_VARIABLE")
    val unused = focusNonce
}

private fun groupEntryKey(groupKey: String, rowKey: String): String = "$groupKey\u0001$rowKey"
