package dev.folia.player.ui.feature.scratchpad

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.insets.LocalPhoneInsets
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.Track
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay

@Composable
fun ScratchpadHostOverlay(
    host: ScratchpadHostState,
    player: PlayerViewModel,
    playlistViewModel: PlaylistViewModel,
    playlists: List<FoliaPlaylistSummary>,
    covered: Boolean,
    showHandle: Boolean,
    handleStyle: String,
    handlePosition: Float,
    onSetting: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries by player.scratchpadEntries.collectAsStateWithLifecycle()
    val tags by player.scratchpadTags.collectAsStateWithLifecycle()
    val comments by player.comments.collectAsStateWithLifecycle()
    val historyRaw by player.listeningHistory.collectAsStateWithLifecycle()
    val queue by player.queue.collectAsStateWithLifecycle()
    val snapshot by player.snapshot.collectAsStateWithLifecycle()
    val fm by player.fm.collectAsStateWithLifecycle()
    val colors = ScratchpadTheme.colors

    // 打开时刷新一次「现在」；整页里停留久了也按时段刷新问候，这里简单在打开/换页时更新。
    var now by remember(host.isOpen, host.tab) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(host.isOpen, host.tab) {
        if (host.isOpen) {
            while (true) {
                delay(60_000)
                now = System.currentTimeMillis()
            }
        }
    }
    val history = remember(historyRaw, now) { mergedHistory(historyRaw, now) }
    val env = ScratchpadEnv(
        host = host,
        player = player,
        colors = colors,
        entries = entries,
        tags = tags,
        comments = comments,
        history = history,
        queue = queue,
        currentTrack = snapshot.currentTrack,
        currentIndex = snapshot.queueIndex,
        positionMs = snapshot.positionMs,
        readOnlyQueue = dev.folia.player.ui.LocalQueueReadOnly.current || fm != null,
        now = now,
    )

    // 页内动作带来的提示与动画
    DisposableEffect(player) {
        host.collectHandler = { tracks, origin ->
            player.collectToScratchpad(tracks, origin) { result ->
                host.flashStatus(
                    when {
                        result.added == 1 -> ScratchpadStrings.addedOne()
                        result.added > 1 -> ScratchpadStrings.addedMany(result.added)
                        result.duplicates > 0 -> ScratchpadStrings.alreadyInOne
                        else -> null
                    }
                )
            }
        }
        onDispose { host.collectHandler = null }
    }
    LaunchedEffect(host.freshKeys) {
        if (host.freshKeys.isNotEmpty()) {
            delay(FRESH_MS)
            host.freshKeys = emptySet()
        }
    }
    LaunchedEffect(host.statusNote) {
        val note = host.statusNote ?: return@LaunchedEffect
        delay(3000)
        if (host.statusNote == note) host.statusNote = null
    }
    LaunchedEffect(host.pulsing) {
        if (host.pulsing) {
            delay(1000)
            host.pulsing = false
        }
    }

    // 队列草稿：拖动/批量改动先落在草稿里，停手 700ms 再整体提交
    var queueDraft by remember { mutableStateOf<List<dev.folia.domain.model.Track>?>(null) }
    val effectiveQueue = queueDraft ?: queue
    LaunchedEffect(queueDraft) {
        val draft = queueDraft ?: return@LaunchedEffect
        delay(700)
        if (queueDraft === draft) {
            player.setQueueOrder(draft)
            queueDraft = null
        }
    }
    LaunchedEffect(queue) {
        val draft = queueDraft
        if (draft != null && draft.map { it.id } != queue.map { it.id }) queueDraft = null
    }
    DisposableEffect(Unit) {
        onDispose {
            queueDraft?.let { draft ->
                if (draft.map { it.id } != queue.map { it.id }) player.setQueueOrder(draft)
            }
        }
    }
    val onQueueOrder: (List<dev.folia.domain.model.Track>) -> Unit = { next -> queueDraft = next }

    var commentsQuery by remember { mutableStateOf("") }
    LaunchedEffect(host.isExpanded, host.tab) {
        if (!host.isExpanded || host.tab != ScratchpadTab.COMMENTS) commentsQuery = ""
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewWidth = maxWidth.value
        val viewHeight = maxHeight.value
        val density = LocalDensity.current
        val viewHeightPx = with(density) { maxHeight.toPx() }
        val insets = LocalPhoneInsets.current
        val safeTopDp = insets.top / density.density
        val safeBottomDp = insets.bottom / density.density
        val safeLeftDp = insets.left / density.density
        val safeRightDp = insets.right / density.density
        val reducedMotion = LocalReducedMotion.current
        val layout = remember(
            viewWidth, viewHeight, safeTopDp, safeBottomDp, safeLeftDp, safeRightDp, reducedMotion,
        ) {
            ScratchpadLayout(
                viewportWidth = viewWidth,
                viewportHeight = viewHeight,
                safeTop = safeTopDp,
                safeBottom = safeBottomDp,
                safeLeft = safeLeftDp,
                safeRight = safeRightDp,
                tilt = if (reducedMotion) 0f else SCRATCHPAD_TILT_DEGREES,
            )
        }
        val upcoming = remember(effectiveQueue, snapshot.queueIndex) {
            val index = snapshot.queueIndex
            if (index in effectiveQueue.indices) effectiveQueue.drop(index + 1).take(4) else effectiveQueue.take(4)
        }
        val coverLoader: suspend (Track, Int) -> android.graphics.Bitmap? = remember(player) {
            { track, size ->
                val url = track.coverUrl
                if (!url.isNullOrBlank()) RemoteCoverLoader.load(url, size) else player.loadCover(track.albumId, size)
            }
        }
        val edgeTopBaseDp = maxOf(EDGE_TOP_PX, safeTopDp + 16f)
        val edgeBottomGapDp = EDGE_BOTTOM_GAP_PX + safeBottomDp
        val edgeTopBasePx = with(density) { edgeTopBaseDp.dp.toPx() }
        val edgeBottomGapPx = with(density) { edgeBottomGapDp.dp.toPx() }

        CompositionLocalProvider(
            LocalScratchpadLayout provides layout,
            LocalScratchpadCoverLoader provides coverLoader,
            LocalScratchpadUpcoming provides upcoming,
            LocalScratchpadTouch provides true,
            LocalScratchpadReducedMotion provides reducedMotion,
        ) {
            if (!covered && !host.isOpen && showHandle && !host.handleHidden) {
                val edgeHeight = edgeHeightFor(viewHeight)
                val span = viewHeight - edgeTopBaseDp - edgeBottomGapDp - edgeHeight
                val top = edgeTopBaseDp + handlePosition.coerceIn(0f, 1f) * span.coerceAtLeast(0f)
                ScratchpadEdge(
                    colors = colors,
                    style = handleStyle,
                    position = handlePosition,
                    count = entries.size,
                    pulsing = host.pulsing,
                    edgeHeightDp = edgeHeight,
                    topDp = top,
                    onToggle = { host.toggle() },
                    onPositionCommit = { pos ->
                        onSetting("scratchpad_handle_position", pos.toString())
                    },
                    viewportHeightPx = viewHeightPx,
                    topBasePx = edgeTopBasePx,
                    bottomGapPx = edgeBottomGapPx,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = safeLeftDp.dp, y = top.dp),
                )
            }

            if (!covered && host.isOpen) {
                if (host.isExpanded) {
                    ScratchpadFullSheet(
                        env = env,
                        queue = effectiveQueue,
                        onQueueOrder = onQueueOrder,
                        onResetQueueDraft = { queueDraft = null },
                        commentsQuery = commentsQuery,
                        onCommentsQuery = { commentsQuery = it },
                    )
                } else {
                    // 点墙上空白收起
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { host.close() }
                            },
                    )
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(200)) + slideInHorizontally(tween(200)) { -32 },
                    ) {
                        ScratchpadPanel(
                            env = env,
                            queue = effectiveQueue,
                            onQueueOrder = onQueueOrder,
                        )
                    }
                }
            }

            if (!covered && host.tagPopover != null) {
                ScratchpadTagPopovers(env)
            }

            if (!covered) host.playlistAddTarget?.let { target ->
                PlaylistPickerDialog(
                    title = target.title,
                    playlists = playlists,
                    onAdd = { playlistId ->
                        playlistViewModel.add(playlistId, target)
                        host.playlistAddTarget = null
                    },
                    onCreate = { name ->
                        playlistViewModel.create(name) { id -> playlistViewModel.add(id, target) }
                        host.playlistAddTarget = null
                    },
                    onDismiss = { host.playlistAddTarget = null },
                )
            }
            if (!covered) host.playlistPicker?.let { refs ->
                PlaylistPickerDialog(
                    title = host.playlistPickerTitle,
                    playlists = playlists,
                    onAdd = { playlistId ->
                        playlistViewModel.addEntries(playlistId, refs)
                        host.playlistPicker = null
                    },
                    onCreate = { name ->
                        playlistViewModel.createWithEntries(name, refs)
                        host.playlistPicker = null
                    },
                    onDismiss = { host.playlistPicker = null },
                )
            }

            // 状态提示（收进速记簿、从历史删除等），贴底居中显示 3 秒
            host.statusNote?.let { note ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = (28f + safeBottomDp).dp, start = 16.dp, end = 16.dp)
                        .widthIn(max = 360.dp)
                        .shadow(8.dp, clip = false)
                        .background(colors.paper)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    BasicText(
                        text = note,
                        style = TextStyle(color = colors.ink, fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                    )
                }
            }

            BackHandler(enabled = host.isOpen) {
                when {
                    host.tagPopover != null -> host.tagPopover = null
                    host.isExpanded -> host.collapse()
                    else -> host.close()
                }
            }
        }
    }
}
