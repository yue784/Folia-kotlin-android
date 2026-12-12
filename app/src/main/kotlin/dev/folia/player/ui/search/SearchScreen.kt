package dev.folia.player.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.feature.ponder.ponderAnchor

/**
 * 搜索工作区（契约 07 §1）：**来源 × 种类** 两排页签 + 结果区 + 历史。
 *
 * 布局对齐 sonnet `SearchWorkspace`：来源排恒显（全部 / 各平台 / 本地），
 * 种类排在来源声明多种时才画；查询为空时显示历史而不是空白。
 * 「全部」把本地与各平台混排（本地先出、在线后到），每行带来源角标，避免同名不同源分不清。
 */
@Composable
fun SearchScreen(
    tracks: List<Track>,
    initialQuery: String = "",
    onBack: () -> Unit,
    onPick: (Track) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 搜索结果里点歌手名 → 打开歌手页（契约 01 §6 三级菜单的另一入口，对齐 sonnet 搜索结果的
     * `open-artist` 动作）。null = 不提供入口。
     */
    onOpenArtist: ((Track) -> Unit)? = null,
    onPlayOnline: (OnlineSong) -> Unit = {},
    preparingTitle: String? = null,
    onlineError: String? = null,
    /** S7/L4：登录态已失效的来源 id（目前只有 `navidrome`）；结果行打角标、顶部给一条重登提示。 */
    expiredProviderIds: Set<String> = emptySet(),
    /** L4：点顶部提示的「重新登录」。null = 不提供入口（没有可重登的平台）。 */
    onRelogin: (() -> Unit)? = null,
    /** S10：结果行尾三颗动作（本地行）。null = 不画那颗。 */
    onEnqueue: ((Track) -> Unit)? = null,
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    /** 在线结果行的「加入歌单」。null = 不画那颗（没有歌单能力时）。 */
    onSaveOnlineToPlaylist: ((OnlineSong) -> Unit)? = null,
    onCollect: ((Track) -> Unit)? = null,
    viewModel: SearchWorkspaceViewModel = hiltViewModel(),
) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialQuery))
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors

    // 首次进入带上首页搜索框的词：立刻搜一次（不记历史——用户还没"提交"）。
    LaunchedEffect(Unit) {
        // 设置页可能刚配好一个新平台：进搜索页先重读来源。
        viewModel.refreshSources()
        if (initialQuery.isNotBlank()) viewModel.onQueryChange(initialQuery, tracks)
    }

    val q = query.text.trim()

    Box(
        modifier = modifier
            .fillMaxSize()
            // 纸面：搜索层是整块压在主界面上的（契约 12 §2.3 的覆盖层）。原来是纯透明，
            // 底下歌单墙的封面直接透上来，字全压在图上；而且透明的根节点不参与命中测试，
            // 手指落在两行之间的空白处，动的还是下面的墙 —— 这就是"两层互相打架"。
            .background(colors.background)
            // 顶部一道很淡的强调色：纸面有厚度，不至于是一块死板的纯色。
            .background(
                Brush.verticalGradient(
                    0f to colors.accent.copy(alpha = 0.12f),
                    0.45f to Color.Transparent,
                ),
            )
            // 空白处吃掉点击与拖动，别漏给底下的墙。
            .foliaTap { },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(FoliaSpacing.md))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(FoliaIcons.ArrowBack, "返回", tint = colors.primary)
                }
                Spacer(Modifier.width(8.dp))
                TextField(
                    value = query,
                    onValueChange = {
                        query = it
                        viewModel.onQueryChange(it.text, tracks)
                    },
                    placeholder = {
                        Text(
                            if (state.sourceId == SearchWorkspaceViewModel.SOURCE_LOCAL) "搜索本地曲库" else "搜索单曲、歌手、专辑",
                            fontSize = 13.sp,
                            color = colors.textTertiary,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            FoliaIcons.Search,
                            "搜索",
                            tint = colors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (query.text.isNotEmpty()) {
                            IconButton(onClick = {
                                query = TextFieldValue("")
                                viewModel.onQueryChange("", tracks)
                            }) {
                                Icon(
                                    FoliaIcons.Close,
                                    "清空",
                                    tint = colors.textTertiary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = TextFieldDefaults.colors(
                        // 纸面已经是不透明的深底，输入框再用 7% 的白会糊成一片；
                        // 提到 12%，它才看得出是个"可以按进去"的框。
                        focusedContainerColor = colors.fill2,
                        unfocusedContainerColor = colors.fill2,
                        focusedTextColor = colors.primary,
                        unfocusedTextColor = colors.primary,
                        cursorColor = colors.primary,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { viewModel.submit(query.text, tracks) },
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                        .ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.SEARCH_FIELD),
                )
            }

            // L4：在线账号失效时，先在最上面说清楚，别让用户以为只是「搜不到」。
            if (expiredProviderIds.isNotEmpty()) {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ExpiredBanner(onRelogin = onRelogin)
            }

            Spacer(Modifier.height(FoliaSpacing.sm))
            // 来源排（searchSources.ts）：横向可滚，全部 → 平台 → 本地。
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                modifier = Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.SEARCH_SOURCES),
            ) {
                items(sources, key = { it.id }) { source ->
                    SourcePill(
                        label = source.label,
                        selected = state.sourceId == source.id,
                        onClick = { viewModel.setSource(source.id) },
                    )
                }
            }

            // 种类排：只有多于一种时才出现（sonnet 的规则；当前平台只声明单曲）。
            val kinds = viewModel.kindsOf(state.sourceId)
            if (kinds.size > 1) {
                Spacer(Modifier.height(FoliaSpacing.xs))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                    items(kinds, key = { it.id }) { kind ->
                        SourcePill(
                            label = kind.label,
                            selected = state.kind == kind,
                            onClick = { viewModel.setKind(kind) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(FoliaSpacing.sm))
            // 页头与结果之间一条发丝线：没有它，纸面和列表糊成一片，滚动时看不出边界。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.line),
            )
            Spacer(Modifier.height(FoliaSpacing.xs))
            if (q.isEmpty()) {
                HistorySection(
                    history = history,
                    onPick = { word ->
                        query = TextFieldValue(word)
                        viewModel.submit(word, tracks)
                    },
                    onRemove = viewModel::removeHistory,
                    onClear = viewModel::clearHistory,
                )
                return@Column
            }

            Results(
                state = state,
                preparingTitle = preparingTitle,
                playbackError = onlineError,
                onPick = onPick,
                onOpenArtist = onOpenArtist,
                onPlayOnline = onPlayOnline,
                onLoadMore = viewModel::loadMore,
                expiredProviderIds = expiredProviderIds,
                onEnqueue = onEnqueue,
                onSaveToPlaylist = onSaveToPlaylist,
                onSaveOnlineToPlaylist = onSaveOnlineToPlaylist,
                onCollect = onCollect,
            )
        }
    }
}

@Composable
private fun SourcePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Text(
        text = label,
        color = if (selected) colors.onAccent else colors.textSecondary,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) colors.accent else colors.fill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** 最近搜索：点词重搜，右侧小叉删单条，右上「清空」。 */
@Composable
private fun HistorySection(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = FoliaTheme.colors
    if (history.isEmpty()) {
        Text(
            "输入关键词搜索单曲、歌手、专辑",
            fontSize = 13.sp,
            color = colors.textTertiary,
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("最近搜索", fontSize = 12.sp, color = colors.textTertiary, modifier = Modifier.weight(1f))
        Text(
            "清空",
            fontSize = 12.sp,
            color = colors.textTertiary,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .foliaClickable(onClick = onClear)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
    LazyColumn {
        itemsIndexed(history, key = { index, word -> "$index:$word" }) { _, word ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = word,
                    fontSize = 14.sp,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .foliaTap { onPick(word) }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                )
                IconButton(onClick = { onRemove(word) }) {
                    Icon(
                        FoliaIcons.Close,
                        "删除这条历史",
                        tint = colors.textTertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Results(
    state: SearchWorkspaceViewModel.UiState,
    preparingTitle: String?,
    playbackError: String?,
    onPick: (Track) -> Unit,
    onOpenArtist: ((Track) -> Unit)?,
    onPlayOnline: (OnlineSong) -> Unit,
    onLoadMore: () -> Unit,
    expiredProviderIds: Set<String> = emptySet(),
    onEnqueue: ((Track) -> Unit)? = null,
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    onSaveOnlineToPlaylist: ((OnlineSong) -> Unit)? = null,
    onCollect: ((Track) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    if (state.loading && state.isEmpty) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = colors.textSecondary,
            )
            Spacer(Modifier.width(10.dp))
            Text("搜索中…", fontSize = 13.sp, color = colors.textTertiary)
        }
        return
    }

    LazyColumn {
        item {
            Column {
                preparingTitle?.let {
                    Text(
                        "正在准备「$it」…",
                        fontSize = 12.sp,
                        color = colors.textTertiary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
                playbackError?.let {
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
                state.error?.let {
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        }

        val total = state.local.size + state.online.size
        item {
            Text(
                "$total 条结果",
                fontSize = 12.sp,
                color = colors.textTertiary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }

        if (state.sourceId == SearchWorkspaceViewModel.SOURCE_ALL) {
            // 混排：本地 / 在线交替，角标标明来源（本地先出，在线到达后插进来）。
            val rows = interleaveRows(state.local, state.online)
            itemsIndexed(rows, key = { index, row -> "$index:${row.key}" }) { _, row ->
                when (row) {
                    is SearchRow.Local -> LocalRow(
                        track = row.track,
                        onPick = onPick,
                        onOpenArtist = onOpenArtist,
                        badge = "本地",
                        onEnqueue = onEnqueue,
                        onSaveToPlaylist = onSaveToPlaylist,
                        onCollect = onCollect,
                    )
                    is SearchRow.Online -> OnlineRow(
                        song = row.song,
                        onPlay = onPlayOnline,
                        sourceLabel = row.song.sourceRef.providerId,
                        expired = row.song.sourceRef.providerId in expiredProviderIds,
                        onSaveToPlaylist = onSaveOnlineToPlaylist,
                    )
                }
            }
        } else if (state.sourceId == SearchWorkspaceViewModel.SOURCE_LOCAL) {
            if (state.local.isEmpty()) {
                item { EmptyHint("本地曲库里没有匹配") }
            }
            itemsIndexed(state.local, key = { index, track -> "$index:${track.id}" }) { _, track ->
                LocalRow(
                    track = track,
                    onPick = onPick,
                    onOpenArtist = onOpenArtist,
                    badge = null,
                    onEnqueue = onEnqueue,
                    onSaveToPlaylist = onSaveToPlaylist,
                    onCollect = onCollect,
                )
            }
        } else {
            if (state.online.isEmpty()) {
                item { EmptyHint(if (state.loading) "搜索中…" else "没有匹配的单曲") }
            }
            itemsIndexed(state.online, key = { index, song -> "$index:${song.sourceRef.providerId}:${song.id}" }) { _, song ->
                OnlineRow(
                    song = song,
                    onPlay = onPlayOnline,
                    sourceLabel = null,
                    expired = song.sourceRef.providerId in expiredProviderIds,
                    onSaveToPlaylist = onSaveOnlineToPlaylist,
                )
            }
        }

        item {
            if (state.hasMore) {
                Text(
                    text = if (state.loadingMore) "加载中…" else "加载更多",
                    fontSize = 13.sp,
                    color = colors.accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .foliaTap(enabled = !state.loadingMore, onClick = onLoadMore)
                        .padding(vertical = 16.dp),
                    textAlign = TextAlign.Center,
                )
            } else {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        color = FoliaTheme.colors.textTertiary,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun LocalRow(
    track: Track,
    onPick: (Track) -> Unit,
    onOpenArtist: ((Track) -> Unit)?,
    badge: String?,
    onEnqueue: ((Track) -> Unit)? = null,
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    onCollect: ((Track) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .foliaTap { onPick(track) }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                fontSize = 14.sp,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(track.displaySubtitle)
                    track.album.takeIf { it.isNotBlank() && it != track.displaySubtitle }?.let {
                        append(" · ")
                        append(it)
                    }
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onOpenArtist != null && track.artist.isNotBlank()) {
            Text(
                text = track.artist,
                fontSize = 12.sp,
                color = colors.accent,
                maxLines = 1,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.accent.copy(alpha = 0.12f))
                    .foliaClickable { onOpenArtist(track) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // 行尾三颗（sonnet `SearchResultRow` 的 collect / save-to-playlist / add-to-queue）：
        // 只对本地曲目出现——在线曲目的入队与歌单依赖平台能力位，本端两个平台都没声明，
        // 画出来就是必然失败的按钮。
        RowAction(FoliaIcons.BookmarkAdd, "存进速记簿", onCollect?.let { run -> { run(track) } })
        RowAction(FoliaIcons.Star, "加入歌单", onSaveToPlaylist?.let { run -> { run(track) } })
        RowAction(FoliaIcons.Add, "加入队列", onEnqueue?.let { run -> { run(track) } })
        Badge(badge)
    }
}

@Composable
private fun OnlineRow(
    song: OnlineSong,
    onPlay: (OnlineSong) -> Unit,
    sourceLabel: String?,
    expired: Boolean = false,
    onSaveToPlaylist: ((OnlineSong) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .foliaTap { onPlay(song) }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.name,
                fontSize = 14.sp,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(song.artistText)
                    song.album?.name?.takeIf { it.isNotBlank() }?.let {
                        append(" · ")
                        append(it)
                    }
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (expired) {
            Text(
                "登录已过期",
                fontSize = 10.sp,
                color = colors.warn,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.warn.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Badge(sourceLabel)
        RowAction(
            FoliaIcons.Star,
            "加入歌单",
            onSaveToPlaylist?.let { run -> { run(song) } },
        )
    }
}

/** 行尾小动作钮：null 就不画（能力不支持时不留空位）。 */
@Composable
private fun RowAction(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    if (onClick == null) return
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = FoliaTheme.colors.textTertiary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 登录失效横幅（L4）：一行说清 + 一个可点的「重新登录」。 */
@Composable
private fun ExpiredBanner(onRelogin: (() -> Unit)?) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.warn.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "在线账号登录已过期，结果可能不完整",
            fontSize = 12.sp,
            color = colors.primary,
            modifier = Modifier.weight(1f),
        )
        if (onRelogin != null) {
            Text(
                "重新登录",
                fontSize = 12.sp,
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .foliaClickable(onClick = onRelogin)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun Badge(text: String?) {
    if (text == null) return
    Text(
        text = text,
        fontSize = 10.sp,
        color = FoliaTheme.colors.textTertiary,
        modifier = Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(FoliaTheme.colors.primary.copy(alpha = 0.06f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private sealed interface SearchRow {
    val key: String

    data class Local(val track: Track) : SearchRow {
        override val key: String get() = "local:${track.id}"
    }

    data class Online(val song: OnlineSong) : SearchRow {
        override val key: String get() = "online:${song.sourceRef.providerId}:${song.id}"
    }
}

/** 本地与在线交替（本地先出，不会把一屏全占满）。 */
private fun interleaveRows(local: List<Track>, online: List<OnlineSong>): List<SearchRow> {
    val rows = ArrayList<SearchRow>(local.size + online.size)
    val max = maxOf(local.size, online.size)
    for (i in 0 until max) {
        local.getOrNull(i)?.let { rows += SearchRow.Local(it) }
        online.getOrNull(i)?.let { rows += SearchRow.Online(it) }
    }
    return rows

}
