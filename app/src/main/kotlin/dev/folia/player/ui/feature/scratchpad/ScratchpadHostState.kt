package dev.folia.player.ui.feature.scratchpad

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.ScratchpadEntry
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.SongNoteEntry
import dev.folia.domain.model.Track
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget

sealed interface ScratchpadTagPopover {
    data class Editor(val tagKey: String) : ScratchpadTagPopover
    data class Batch(val tracks: List<Track>) : ScratchpadTagPopover
}

/** 全局速记簿宿主状态：四页、面板/整页、标签浮层、歌单选择都从这里走。 */
class ScratchpadHostState {
    var isOpen by mutableStateOf(false)
    var tab by mutableStateOf(ScratchpadTab.NOTES)
    /** 底部细纸带的传送带次序（对应 major useSlimOrder：新切下来的落最下）。 */
    var slimOrder by mutableStateOf(SCRATCHPAD_TABS.filter { it != ScratchpadTab.NOTES })
    var isExpanded by mutableStateOf(false)
    var showOverview by mutableStateOf(false)
    var overviewHelp by mutableStateOf(false)
    var focusTag by mutableStateOf<String?>(null)
    var tagFocusNonce by mutableStateOf(0)
    var freshKeys by mutableStateOf<Set<String>>(emptySet())
    var pulsing by mutableStateOf(false)
    var handleHidden by mutableStateOf(false)
    var commentTrack by mutableStateOf<Track?>(null)
    var statusNote by mutableStateOf<String?>(null)
    var tagPopover by mutableStateOf<ScratchpadTagPopover?>(null)
    var playlistPicker by mutableStateOf<List<PlaylistEntryRef>?>(null)
    /** 屏幕内「收藏到歌单」统一改由宿主弹出，避免多个屏幕同时出现歌单选择器。 */
    var playlistAddTarget by mutableStateOf<PlaylistAddTarget?>(null)
    var playlistPickerTitle by mutableStateOf("加入歌单")
    var collectHandler: ((List<Track>, String?) -> Unit)? = null
    /** 当前整页/面板里选中计数（供宿主键盘处理用，页内维护）。 */
    var backRequest: (() -> Boolean)? = null

    fun open(tab: ScratchpadTab = ScratchpadTab.NOTES, expanded: Boolean = false) {
        this.tab = tab
        syncSlimOrder()
        isOpen = true
        isExpanded = expanded
        showOverview = false
        overviewHelp = false
    }

    fun openTag(tag: String) {
        tab = ScratchpadTab.COMMENTS
        syncSlimOrder()
        focusTag = tag
        tagFocusNonce++
        isOpen = true
        isExpanded = true
        showOverview = false
        overviewHelp = false
    }

    fun openComments(track: Track?) {
        commentTrack = track
        tab = ScratchpadTab.COMMENTS
        syncSlimOrder()
        isOpen = true
        isExpanded = false
        showOverview = false
    }

    fun collect(tracks: List<Track>, origin: String? = null) {
        if (tracks.isEmpty()) return
        collectHandler?.invoke(tracks, origin)
        tab = ScratchpadTab.NOTES
        isOpen = true
        isExpanded = false
        showOverview = false
        freshKeys = tracks.mapTo(HashSet()) { it.id }
        pulse()
    }

    fun toggle() {
        if (isOpen) close() else open(tab)
    }

    fun close() {
        isOpen = false
        isExpanded = false
        showOverview = false
        overviewHelp = false
        tagPopover = null
        playlistAddTarget = null
    }

    fun toggleExpanded() {
        if (isExpanded) {
            isExpanded = false
            showOverview = false
            overviewHelp = false
        } else {
            isExpanded = true
            showOverview = false
        }
    }

    fun collapse() {
        isExpanded = false
        showOverview = false
        overviewHelp = false
    }

    fun selectTab(target: ScratchpadTab) {
        if (tab != target) {
            tab = target
            syncSlimOrder()
            showOverview = false
            overviewHelp = false
        }
    }

    private fun syncSlimOrder() {
        val slim = SCRATCHPAD_TABS.filter { it != tab }
        val kept = slimOrder.filter { it in slim }
        slimOrder = kept + slim.filter { it !in kept }
    }

    /** 全局快捷键（挂在 AppNav 根，所有屏幕的祖先）：Ctrl/Cmd+J 开关，预览阶段执行。 */
    fun handlePreviewKey(event: KeyEvent, covered: Boolean): Boolean {
        if (event.type == KeyEventType.KeyDown &&
            (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.J
        ) {
            if (!covered) toggle()
            return true
        }
        return false
    }

    /** 阶梯收起与换页（主阶段，让子级输入框 / 浮层先消费 Esc）。 */
    fun handleKey(event: KeyEvent, covered: Boolean): Boolean {
        if (event.type != KeyEventType.KeyDown || covered || !isOpen) return false
        return when (event.key) {
            Key.Escape -> {
                when {
                    tagPopover != null -> tagPopover = null
                    isExpanded -> collapse()
                    else -> close()
                }
                true
            }
            Key.Tab -> {
                if (tagPopover == null && tab != ScratchpadTab.COMMENTS) {
                    val list = SCRATCHPAD_TABS
                    val step = if (event.isShiftPressed) -1 else 1
                    selectTab(list[(list.indexOf(tab) + step + list.size) % list.size])
                    true
                } else false
            }
            else -> false
        }
    }

    fun pulse() {
        pulsing = true
    }

    fun flashStatus(text: String?) {
        statusNote = text
    }

    fun openPlaylistPicker(refs: List<PlaylistEntryRef>, title: String = "加入歌单") {
        if (refs.isEmpty()) return
        playlistPicker = refs
        playlistPickerTitle = title
    }
}

val LocalScratchpadHost = staticCompositionLocalOf<ScratchpadHostState?> { null }

/** 各页共用的数据与动作集合（宿主每次重组构造一份，子页直接读）。 */
class ScratchpadEnv(
    val host: ScratchpadHostState,
    val player: PlayerViewModel,
    val playlistViewModel: PlaylistViewModel,
    val playlists: List<FoliaPlaylistSummary>,
    val colors: ScratchpadColors,
    val entries: List<ScratchpadEntry>,
    val tags: ScratchpadTagState,
    val comments: Map<String, SongNoteEntry>,
    val history: List<PlayRecord>,
    val historyRaw: Map<String, List<PlayRecord>>,
    val queue: List<Track>,
    val currentTrack: Track?,
    val currentIndex: Int,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val readOnlyQueue: Boolean,
    val now: Long,
) {
    val tagNames: Map<String, String>
        get() = tags.order.associate { it.key to it.name }

    val tagOrder: List<String>
        get() = tags.order.map { it.key }

    fun playNow(track: Track) = player.playNow(track)

    fun playQueueAt(index: Int) {
        if (index in queue.indices) player.playQueueAt(index)
    }

    fun enqueue(tracks: List<Track>) {
        if (tracks.isNotEmpty()) player.enqueue(tracks)
    }

    fun replaceQueue(tracks: List<Track>) {
        if (tracks.isNotEmpty()) player.playQueue(tracks, 0)
    }

    fun collect(tracks: List<Track>, origin: String? = null) {
        if (tracks.isEmpty()) return
        player.collectToScratchpad(tracks, origin) { result ->
            host.flashStatus(
                when {
                    result.added > 0 && result.added == 1 -> ScratchpadStrings.addedOne()
                    result.added > 0 -> ScratchpadStrings.addedMany(result.added)
                    result.duplicates > 0 -> ScratchpadStrings.alreadyInOne
                    else -> null
                }
            )
        }
    }

    fun openPlaylistPicker(tracks: List<Track>, title: String = "加入歌单") {
        host.openPlaylistPicker(tracks.map { playlistRefOf(it) }, title)
    }

    fun addToPlaylistDirect(playlistId: String, tracks: List<Track>) {
        playlistViewModel.addEntries(playlistId, tracks.map { playlistRefOf(it) })
    }

    fun createPlaylistWith(name: String, tracks: List<Track>) {
        playlistViewModel.createWithEntries(name, tracks.map { playlistRefOf(it) })
    }

    fun tagSongs(tracks: List<Track>, rawTag: String) {
        val name = dev.folia.domain.model.ScratchpadTags.normalizeName(rawTag) ?: return
        tracks.forEach { player.tagSong(it, name) }
    }

    fun untagSongs(trackIds: List<String>, rawTag: String) {
        trackIds.forEach { player.untagSong(it, rawTag) }
    }

    fun playlistTargets(tracks: List<Track>): Boolean = tracks.all { canAddTrackToPlaylist(it) }
}

/** 便利：把 env 交给子页时常用的「按来源分组」结构。 */
data class NotesGroup(
    val key: String,
    val label: String,
    val entries: List<ScratchpadEntry>,
)

fun notesGroups(entries: List<ScratchpadEntry>): List<NotesGroup> =
    dev.folia.domain.model.ScratchpadEntries.groups(entries).map { group ->
        val label = scratchpadSourceLabel(group.entries.first().track)
        NotesGroup(key = group.key, label = label, entries = group.entries)
    }
