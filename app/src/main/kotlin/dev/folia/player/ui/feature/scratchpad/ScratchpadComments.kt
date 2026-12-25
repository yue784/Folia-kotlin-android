package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Music2
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composables.icons.lucide.MessageSquareQuote
import dev.folia.domain.model.SongNoteComment
import dev.folia.domain.model.SongNotes
import dev.folia.domain.model.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ScratchpadCommentsPanel(
    env: ScratchpadEnv,
    modifier: Modifier = Modifier,
) {
    val playing = env.currentTrack
    val viewing = env.host.commentTrack
    val target = viewing ?: playing
    if (target == null) {
        CommentsIdle(env, modifier)
        return
    }
    CommentsDetail(env, target = target, playing = playing, modifier = modifier)
}

@Composable
private fun CommentsIdle(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    val rows = remember(env.comments, env.tags) {
        val all = buildSongNoteRows(env.comments, env.tags)
        recentCommentedRows(all, 12)
    }
    val colors = env.colors
    val short = LocalScratchpadLayout.current.short
    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.padding(start = if (short) 14.dp else 18.dp, end = 14.dp, top = if (short) 8.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp),
        ) {
            BasicText(
                text = greetingText(long = false),
                style = TextStyle(
                    color = colors.text,
                    fontSize = if (short) 18.sp else 24.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = if (short) 21.sp else 28.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.width(36.dp).height(4.dp).background(colors.markWall))
        }
        BasicText(
            text = ScratchpadStrings.idleHint,
            style = TextStyle(color = colors.textSoft, fontSize = 12.sp, lineHeight = if (short) 16.sp else 19.2.sp),
            modifier = Modifier.padding(
                start = if (short) 14.dp else 18.dp,
                end = 14.dp,
                top = if (short) 4.dp else 8.dp,
                bottom = if (short) 6.dp else 14.dp,
            ),
        )
        if (rows.isEmpty()) {
            CanvasEmpty(Lucide.MessageSquareQuote, ScratchpadStrings.emptyComments)
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BasicText(
                    text = ScratchpadStrings.recent,
                    style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.22.em),
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                rows.forEach { row ->
                    val counts = if (row.commentCount > 0) commentCountsLabel(row.commentCount, row.timedCount) else ScratchpadStrings.tagsOnly(row.tags.size)
                    val latest = row.latestComment
                    val quote = when {
                        latest == null -> ""
                        latest.text.isNotBlank() -> latest.text.replace('\n', ' ')
                        latest.atMs != null -> ScratchpadStrings.markOnly(SongNotes.formatAt(latest.atMs!!))
                        else -> ""
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .scratchClickable { env.host.commentTrack = row.track }
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BasicText(
                            text = row.track.title,
                            style = TextStyle(color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 18.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            text = "${row.track.artist.ifBlank { "未知歌手" }} · $counts",
                            style = TextStyle(color = colors.textSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (quote.isNotBlank()) {
                            BasicText(
                                text = quote,
                                style = TextStyle(color = colors.textSoft, fontSize = 12.sp, fontStyle = FontStyle.Italic, lineHeight = 17.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentsDetail(
    env: ScratchpadEnv,
    target: Track,
    playing: Track?,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val short = LocalScratchpadLayout.current.short
    val detail = env.comments[target.id]
    val comments = detail?.comments.orEmpty()
    val isPlayingTarget = target.id == playing?.id
    val tagList = env.tags.tagsOf(target.id)
    var sort by remember { mutableStateOf(CommentsSort.WRITTEN) }
    var addingTag by remember(target.id) { mutableStateOf(false) }
    var tagText by remember(target.id) { mutableStateOf("") }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val drafts = remember { mutableStateMapOf<String, String>() }
    var pinned by remember(target.id) { mutableStateOf(false) }

    // 新写一条后滚到底
    LaunchedEffect(comments.size, target.id) {
        if (comments.isNotEmpty()) {
            delay(40)
            runCatching { scroll.animateScrollTo(scroll.maxValue) }
        }
    }

    Column(modifier.fillMaxSize()) {
        // 头部
        Column(
            Modifier.padding(start = 18.dp, end = 14.dp, top = if (short) 8.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText(
                            text = if (isPlayingTarget) ScratchpadStrings.nowPlaying else ScratchpadStrings.viewing,
                            style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.22.em),
                        )
                        if (!isPlayingTarget) {
                            Column(Modifier.scratchClickable { env.host.commentTrack = null }) {
                                BasicText(
                                    text = ScratchpadStrings.backToPlaying,
                                    style = TextStyle(color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.04.em),
                                )
                                Box(Modifier.padding(top = 1.dp).fillMaxWidth().height(2.dp).background(colors.markWall))
                            }
                        }
                    }
                    BasicText(
                        text = target.title,
                        style = TextStyle(
                            color = colors.text,
                            fontSize = if (short) 18.sp else 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.24).sp,
                            lineHeight = if (short) 21.sp else 27.6.sp,
                        ),
                        maxLines = if (short) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.width(36.dp).height(4.dp).background(colors.markWall))
                    BasicText(
                        text = target.artist.ifBlank { "未知歌手" },
                        style = TextStyle(color = colors.textSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .size(if (short) 44.dp else 64.dp)
                        .background(colors.rail),
                    contentAlignment = Alignment.Center,
                ) {
                    ScratchpadCover(target, 160, Modifier.fillMaxSize(), placeholderSize = if (short) 16.dp else 22.dp)
                }
            }
            // 标签列表
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tagList.forEach { tag ->
                    Row(
                        Modifier
                            .height(24.dp)
                            .background(colors.paper)
                            .padding(start = 8.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = "#${tag.name}",
                            style = TextStyle(color = colors.ink, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                        )
                        Box(
                            Modifier
                                .size(20.dp)
                                .scratchClickable { env.player.untagSong(target.id, tag.name) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Lucide.X, contentDescription = null, tint = colors.ink.copy(alpha = 0.55f), modifier = Modifier.size(12.dp))
                        }
                    }
                }
                if (addingTag) {
                    BasicTextField(
                        value = tagText,
                        onValueChange = { tagText = it.take(64) },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        cursorBrush = SolidColor(colors.markWall),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (tagText.isNotBlank()) env.tagSongs(listOf(target), tagText)
                            tagText = ""
                            addingTag = false
                        }),
                        modifier = Modifier
                            .width(140.dp)
                            .height(24.dp)
                            .background(colors.raise)
                            .drawBehind {
                                drawRect(colors.markWall, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                            }
                            .padding(horizontal = 8.dp)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.Enter -> {
                                            if (tagText.isNotBlank()) env.tagSongs(listOf(target), tagText)
                                            tagText = ""
                                            addingTag = false
                                            true
                                        }
                                        Key.Escape -> {
                                            tagText = ""
                                            addingTag = false
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            },
                    )
                } else {
                    Row(
                        Modifier
                            .height(24.dp)
                            .drawBehind {
                                drawRect(
                                    color = colors.textSoft,
                                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                                    size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = 1.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                                    ),
                                )
                            }
                            .scratchClickable { addingTag = true }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        BasicText(
                            text = "+ ${ScratchpadStrings.addTag}",
                            style = TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                        )
                    }
                }
            }
            // 小时间轴
            val marks = remember(comments, target.durationMs) {
                SongNotes.timelineMarks(comments, target.durationMs)
            }
            if (target.durationMs > 0 && (marks.isNotEmpty() || isPlayingTarget)) {
                val duration = target.durationMs
                val progress = if (isPlayingTarget && duration > 0) (env.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .padding(top = 2.dp),
                ) {
                    val width = maxWidth
                    Box(
                        Modifier
                            .offset(x = 0.dp, y = 8.dp)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(colors.raise),
                    )
                    marks.forEach { (comment, ratio) ->
                        Box(
                            Modifier
                                .offset(x = (width * ratio) - 6.dp, y = 2.dp)
                                .size(width = 12.dp, height = 14.dp)
                                .scratchClickable(enabled = isPlayingTarget) {
                                    val at = comment.atMs
                                if (at != null) env.player.seekTo(at)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(3.dp).height(14.dp).background(colors.markWall))
                        }
                    }
                    if (isPlayingTarget) {
                        Box(
                            Modifier
                                .offset(x = (width * progress) - 4.dp, y = 5.dp)
                                .size(8.dp)
                                .graphicsLayer { rotationZ = 45f }
                                .background(colors.text),
                        )
                    }
                }
            }
        }
        // 排序行
        Row(
            Modifier
                .padding(start = 18.dp, end = 14.dp, top = if (short) 6.dp else 12.dp, bottom = if (short) 3.dp else 6.dp)
                .fillMaxWidth()
                .drawBehind {
                    drawRect(colors.raise, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
                }
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            listOf(CommentsSort.WRITTEN to ScratchpadStrings.sortWritten, CommentsSort.TIMELINE to ScratchpadStrings.sortTimeline).forEach { (value, label) ->
                val active = sort == value
                BasicText(
                    text = label,
                    style = TextStyle(
                        color = if (active) colors.text else colors.textSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    modifier = Modifier
                        .scratchClickable { sort = value }
                        .drawBehind {
                            if (active) drawRect(colors.markWall, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                        },
                )
            }
            Spacer(Modifier.weight(1f))
            BasicText(
                text = "${comments.size} 条",
                style = TextStyle(color = colors.textSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        // 评论列表
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (comments.isEmpty()) {
                BasicText(
                    text = ScratchpadStrings.noComments,
                    style = TextStyle(color = colors.textSoft, fontSize = 12.sp, lineHeight = 19.2.sp),
                    modifier = Modifier.padding(start = 18.dp, end = 14.dp, top = 8.dp),
                )
            } else {
                val sorted = remember(comments, sort) { sortSongNoteComments(comments, songNoteSortOf(sort)) }
                val hasTimed = sorted.any { it.atMs != null }
                var dividerShown by remember(sorted, sort) { mutableStateOf(false) }
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll),
                ) {
                    sorted.forEach { comment ->
                        if (sort == CommentsSort.TIMELINE && hasTimed && comment.atMs == null && !dividerShown) {
                            dividerShown = true
                            BasicText(
                                text = ScratchpadStrings.untimedGroup,
                                style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.18.em),
                                modifier = Modifier
                                    .padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 2.dp)
                                    .fillMaxWidth()
                                    .drawBehind {
                                        drawRect(colors.raise, Offset(0f, 0f), Size(size.width, 1.dp.toPx()))
                                    }
                                    .padding(top = 8.dp),
                            )
                        }
                        CommentRow(
                            env = env,
                            target = target,
                            comment = comment,
                            canSeek = isPlayingTarget,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        // 输入器
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.rail)
                .padding(start = 18.dp, end = 14.dp, top = if (short) 6.dp else 10.dp, bottom = if (short) 8.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 8.dp),
        ) {
            val text = drafts[target.id].orEmpty()
            val pinActive = pinned && isPlayingTarget
            BasicTextField(
                value = text,
                onValueChange = { drafts[target.id] = it.take(SongNotes.MAX_TEXT) },
                textStyle = TextStyle(color = colors.text, fontSize = 13.sp, lineHeight = 19.5.sp),
                cursorBrush = SolidColor(colors.markWall),
                maxLines = if (short) 3 else 5,
                minLines = if (short) 1 else 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.sheet)
                    .drawBehind {
                        drawRect(colors.markWall, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                decorationBox = { inner ->
                    if (text.isEmpty()) {
                        BasicText(
                            text = ScratchpadStrings.composerPlaceholder,
                            style = TextStyle(color = colors.textSoft, fontSize = 13.sp),
                        )
                    }
                    inner()
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .height(28.dp)
                        .background(if (pinActive) colors.markWall else Color.Transparent)
                        .drawBehind {
                            if (!pinActive) {
                                drawRect(colors.raise, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                            }
                        }
                        .scratchClickable(enabled = isPlayingTarget) { pinned = !pinned }
                        .alpha(if (isPlayingTarget) 1f else 0.4f)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        Lucide.Pin,
                        contentDescription = null,
                        tint = if (pinActive) colors.sheet else colors.textSoft,
                        modifier = Modifier.size(13.dp),
                    )
                    BasicText(
                        text = ScratchpadStrings.pinAt,
                        style = TextStyle(color = if (pinActive) colors.sheet else colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                    )
                    BasicText(
                        text = SongNotes.formatAt(env.positionMs),
                        style = TextStyle(color = if (pinActive) colors.sheet else colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                    )
                }
                BasicText(
                    text = if (isPlayingTarget) ScratchpadStrings.composerHint else ScratchpadStrings.pinUnavailable,
                    style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val canSubmit = text.isNotBlank() || pinActive
                ScratchpadPill(
                    text = ScratchpadStrings.submit,
                    onClick = {
                        env.player.writeComment(target, text, if (pinActive) env.positionMs else null)
                        drafts.remove(target.id)
                        pinned = false
                    },
                    solid = true,
                    enabled = canSubmit,
                )
            }
        }
    }
}

@Composable
private fun CommentRow(
    env: ScratchpadEnv,
    target: Track,
    comment: SongNoteComment,
    canSeek: Boolean,
) {
    val colors = env.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    val touch = LocalScratchpadTouch.current
    var editing by remember(comment.id) { mutableStateOf(false) }
    var editText by remember(comment.id) { mutableStateOf(comment.text) }
    var confirming by remember(comment.id) { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(CLEAR_CONFIRM_MS)
            confirming = false
        }
    }
    val latest = env.comments[target.id]?.comments?.lastOrNull { it.id == comment.id }

    fun saveEdit() {
        val body = editText.trim()
        if (body.isNotEmpty() || comment.atMs != null) {
            if (body != comment.text) env.player.rewriteComment(target.id, comment.id, body)
        }
        editing = false
    }

    Row(
        Modifier
            .fillMaxWidth()
            .background(if (hovered) colors.raise else Color.Transparent)
            .hoverSource(source)
            .padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 左列
        Box(Modifier.width(48.dp), contentAlignment = Alignment.TopEnd) {
            if (comment.atMs != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.markWall)
                        .scratchClickable(enabled = canSeek) { comment.atMs?.let { env.player.seekTo(it) } }
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = SongNotes.formatAt(comment.atMs ?: 0L),
                        style = TextStyle(color = colors.sheet, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 13.2.sp),
                        maxLines = 1,
                    )
                }
            } else {
                BasicText(
                    text = "「",
                    style = TextStyle(color = colors.markWall, fontSize = 22.sp, fontWeight = FontWeight.Black, lineHeight = 22.sp),
                )
            }
        }
        // 正文
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (editing) {
                val lines = editText.count { it == '\n' } + 1
                BasicTextField(
                    value = editText,
                    onValueChange = { editText = it.take(SongNotes.MAX_TEXT) },
                    textStyle = TextStyle(color = colors.text, fontSize = 13.sp, lineHeight = 19.5.sp),
                    cursorBrush = SolidColor(colors.markWall),
                    maxLines = minOf(6, maxOf(2, lines)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.rail)
                        .drawBehind {
                            drawRect(colors.markWall, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .onFocusChanged { if (!it.isFocused && editing) saveEdit() }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                when (event.key) {
                                    Key.Enter -> {
                                        if (event.isShiftPressed) false else {
                                            saveEdit()
                                            true
                                        }
                                    }
                                    Key.Escape -> {
                                        editText = comment.text
                                        editing = false
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        },
                )
            } else if (comment.text.isEmpty()) {
                BasicText(
                    text = ScratchpadStrings.markOnlyShort,
                    style = TextStyle(color = colors.textSoft, fontSize = 13.sp, fontStyle = FontStyle.Italic, lineHeight = 19.5.sp),
                )
            } else {
                BasicText(
                    text = comment.text,
                    style = TextStyle(color = colors.text, fontSize = 13.sp, lineHeight = 19.5.sp),
                )
            }
            BasicText(
                text = buildString {
                    append(scratchpadMonthDayClock(comment.createdAt))
                    val edited = latest?.editedAt
                    if (edited != null) append(" · ${ScratchpadStrings.edited}")
                },
                style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            )
        }
        // 操作
        if (hovered || touch) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (confirming) {
                    Row(
                        Modifier
                            .height(28.dp)
                            .background(colors.markWall)
                            .scratchClickable {
                                env.player.eraseComment(target.id, comment.id)
                                confirming = false
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        BasicText(
                            text = ScratchpadStrings.confirmDelete,
                            style = TextStyle(color = colors.sheet, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .size(28.dp)
                            .scratchClickable {
                                editText = comment.text
                                editing = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Pencil, contentDescription = ScratchpadStrings.edit, tint = colors.text, modifier = Modifier.size(14.dp))
                    }
                    Box(
                        Modifier
                            .size(28.dp)
                            .scratchClickable { confirming = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Trash2, contentDescription = ScratchpadStrings.delete, tint = colors.text, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}
