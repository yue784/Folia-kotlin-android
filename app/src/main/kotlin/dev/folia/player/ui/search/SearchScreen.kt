package dev.folia.player.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 搜索页：本地曲库 + 在线音源两路。
 *
 * 本地一路仍是原来的即时过滤；在线一路走 [OnlineSearchViewModel] → [OnlineMusicFacade]，
 * 结果点击后由上层解析地址、落缓存并起播（见 `PlayerViewModel.playOnline`）。
 * 两路共用同一个输入框，但**不混排**：本地与在线的「同名不同源」必须能被用户区分，
 * 这跟 sonnet 把 local / online 分区展示的做法一致。
 */
@Composable
fun SearchScreen(
    tracks: List<Track>,
    initialQuery: String = "",
    onBack: () -> Unit,
    onPick: (Track) -> Unit,
    modifier: Modifier = Modifier,
    onPlayOnline: (OnlineSong) -> Unit = {},
    preparingTitle: String? = null,
    onlineError: String? = null,
    onlineViewModel: OnlineSearchViewModel = hiltViewModel(),
) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(initialQuery)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val online by onlineViewModel.state.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors

    val q = query.text.trim()
    val results = remember(q, tracks) {
        if (q.isBlank()) emptyList()
        else tracks.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
        }
    }

    fun submit(text: String) {
        query = TextFieldValue(text)
        if (tab == 1) onlineViewModel.search(text)
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(FoliaSpacing.md))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.primary)
            }
            Spacer(Modifier.width(8.dp))
            TextField(
                value = query,
                onValueChange = {
                    query = it
                    if (tab == 1) onlineViewModel.search(it.text)
                },
                placeholder = {
                    Text(
                        if (tab == 0) "搜索本地曲库" else "搜索在线音源",
                        fontSize = 13.sp,
                        color = colors.textTertiary,
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        "搜索",
                        tint = colors.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.fill,
                    unfocusedContainerColor = colors.fill,
                    focusedTextColor = colors.primary,
                    unfocusedTextColor = colors.primary,
                    cursorColor = colors.primary,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        FoliaSegmented(
            options = listOf(0, 1),
            selected = tab,
            onSelect = {
                tab = it
                if (it == 1 && q.isNotBlank()) onlineViewModel.search(q)
            },
            label = { if (it == 0) "本地" else "在线" },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(FoliaSpacing.sm))
        when (tab) {
            0 -> LocalResults(q, results, onPick, colors)
            else -> OnlineResults(
                query = q,
                state = online,
                preparingTitle = preparingTitle,
                error = onlineError,
                onPlay = onPlayOnline,
                colors = colors,
            )
        }
    }
}

@Composable
private fun LocalResults(
    q: String,
    results: List<Track>,
    onPick: (Track) -> Unit,
    colors: FoliaColors,
) {
    if (q.isBlank()) {
        Text("输入关键词搜索本地曲库", fontSize = 13.sp, color = colors.textTertiary, modifier = Modifier.padding(16.dp))
        return
    }
    Text(
        "${results.size} 条结果",
        fontSize = 12.sp,
        color = colors.textTertiary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
    LazyColumn {
        items(results, key = { it.id }) { track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(track) }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, fontSize = 14.sp, color = colors.primary)
                    Text(track.displaySubtitle, fontSize = 12.sp, color = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun OnlineResults(
    query: String,
    state: OnlineSearchViewModel.UiState,
    preparingTitle: String?,
    error: String?,
    onPlay: (OnlineSong) -> Unit,
    colors: FoliaColors,
) {
    if (query.isBlank()) {
        Text(
            "输入关键词搜索在线音源",
            fontSize = 13.sp,
            color = colors.textTertiary,
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    when {
        state.loading -> Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.textSecondary)
            Spacer(Modifier.width(10.dp))
            Text("搜索中…", fontSize = 13.sp, color = colors.textTertiary)
        }

        state.error != null -> Text(
            state.error,
            fontSize = 13.sp,
            color = colors.textSecondary,
            modifier = Modifier.padding(16.dp),
        )

        else -> {
            val preparing = preparingTitle
            if (preparing != null) {
                Text(
                    "正在准备「$preparing」…",
                    fontSize = 12.sp,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            if (error != null) {
                Text(
                    error,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            Text(
                "${state.songs.size} 条结果",
                fontSize = 12.sp,
                color = colors.textTertiary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            LazyColumn {
                items(state.songs, key = { "${it.sourceRef.providerId}:${it.id}" }) { song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlay(song) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.name, fontSize = 14.sp, color = colors.primary)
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
                            )
                        }
                        Text(
                            song.sourceRef.providerId,
                            fontSize = 11.sp,
                            color = colors.textTertiary,
                        )
                    }
                }
            }
        }
    }
}
