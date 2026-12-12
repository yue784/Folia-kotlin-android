package dev.folia.player.ui.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExploreSection
import dev.folia.domain.playback.QueueOrder
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineSong
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.domain.ponder.PonderAnchorIds
import dev.folia.player.ui.feature.ponder.ponderAnchor
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 探索页：按分区铺开当前音源的推荐。
 *
 * 分区之间是「一排 + 一排」，不是一张网格：推荐内容天生是横向的（一排歌、一排歌单），
 * 纵向铺成网格会让人分不清分组边界。每排自己横滑，排与排之间纵滑。
 */
@Composable
fun ExploreScreen(
    onBack: () -> Unit,
    onOpenCollection: (providerId: String, playlistId: String, name: String) -> Unit,
    /** 点某首歌：把**这个分区里的歌**整批入队，从点的那首开始播。 */
    onPlaySongs: (songs: List<OnlineSong>, startIndex: Int) -> Unit,
    onOpenPlayer: () -> Unit,
    /** 没有任何可用音源时，空态里给一个「去登录」的出口。null = 不提供。 */
    onOpenLogin: (() -> Unit)? = null,
    viewModel: ExploreViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.xs, vertical = FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaIconButton(FoliaIcons.ArrowBack, "返回", onBack)
            Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
                Text(
                    text = "探索",
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "推荐来自当前音源；按本机偏好裁剪",
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            }
            FoliaIconButton(
                icon = FoliaIcons.Refresh,
                contentDescription = "换一批",
                onClick = viewModel::reload,
                modifier = Modifier.ponderAnchor(PonderAnchorIds.EXPLORE_REFRESH),
            )
            FoliaIconButton(
                icon = FoliaIcons.Settings,
                contentDescription = "推荐偏好",
                onClick = viewModel::openPreferences,
                modifier = Modifier.ponderAnchor(PonderAnchorIds.EXPLORE_PREFERENCES),
            )
        }

        if (state.providers.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = FoliaSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(state.providers, key = { it.id }) { option ->
                    val active = option.id == state.providerId
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(if (active) colors.accent else colors.fill2)
                            .foliaClickable { viewModel.selectProvider(option.id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = option.name,
                            color = if (active) colors.onAccent else colors.textSecondary,
                            fontSize = FoliaType.tag,
                        )
                    }
                }
            }
        }

        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在挑选…", color = colors.textTertiary, fontSize = FoliaType.row)
            }

            // 没有任何可用音源：探索页的内容天然来自在线平台，先给出口而不是干巴巴一行字。
            state.providers.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(FoliaSpacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.error ?: "探索页的推荐来自在线音源",
                        color = colors.textSecondary,
                        fontSize = FoliaType.row,
                    )
                    Spacer(Modifier.height(FoliaSpacing.xs))
                    Text(
                        text = "登录网易云 / 酷狗 / QQ / 飞牛，这里就会出现推荐歌单、每日推荐与私人 FM。",
                        color = colors.textTertiary,
                        fontSize = FoliaType.hint,
                    )
                    Spacer(Modifier.height(FoliaSpacing.md))
                    if (onOpenLogin != null) {
                        FoliaTextButton(
                            text = "去登录",
                            onClick = onOpenLogin,
                            color = colors.onAccent,
                            container = colors.accent,
                        )
                    }
                }
            }

            state.error != null && state.sections.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(FoliaSpacing.xl), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.error.orEmpty(),
                            color = colors.textSecondary,
                            fontSize = FoliaType.row,
                        )
                        Spacer(Modifier.height(FoliaSpacing.md))
                        FoliaTextButton(text = "重试", onClick = viewModel::reload)
                    }
                }

            else -> LazyColumn(
                Modifier.fillMaxSize().ponderAnchor(PonderAnchorIds.EXPLORE_FEED),
                contentPadding = PaddingValues(bottom = FoliaSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                if (state.refreshing) {
                    item(key = "refreshing") {
                        Text(
                            "正在换一批…",
                            color = colors.textTertiary,
                            fontSize = FoliaType.hint,
                            modifier = Modifier.padding(horizontal = FoliaSpacing.md),
                        )
                    }
                }
                state.sections.forEach { section ->
                    item(key = "section-${section.id}") {
                        SectionHeader(section)
                    }
                    item(key = "row-${section.id}") {
                        SectionRow(
                            section = section,
                            onOpenCollection = onOpenCollection,
                            onPlaySongs = { songs, index ->
                                onPlaySongs(songs, index)
                                onOpenPlayer()
                            },
                            onLoadMore = { viewModel.loadMore(section.id) },
                        )
                    }
                }
            }
        }
    }

    if (prefs.open) {
        RecommendationPreferencesDialog(
            state = prefs,
            onSave = viewModel::savePreferences,
            onReset = viewModel::resetPreferences,
            onDismiss = viewModel::closePreferences,
        )
    }
}

@Composable
private fun SectionHeader(section: ExploreSection) {
    val colors = FoliaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FoliaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = section.title.ifBlank { "推荐" },
            color = colors.primary,
            fontSize = FoliaType.groupTitle,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "${section.items.size} 条",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )
    }
}

@Composable
private fun SectionRow(
    section: ExploreSection,
    onOpenCollection: (String, String, String) -> Unit,
    onPlaySongs: (List<OnlineSong>, Int) -> Unit,
    onLoadMore: () -> Unit,
) {
    val colors = FoliaTheme.colors
    // 这一排里的歌就是「点一首之后接着放」的队列。只用同一个分区，不跨分区拼：
    // 每日推荐和私人 FM 是两套推荐，混在一起播会让人找不到自己在听哪一列。
    val queue = remember(section.items) {
        section.items.mapNotNull { (it as? ExploreItem.Song)?.song }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = FoliaSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        items(section.items, key = { it.key }) { item ->
            when (item) {
                is ExploreItem.Song -> SongCard(
                    song = item.song,
                    onClick = {
                        // 点中的先放到队首，其余同级推荐打乱一次再装进队列。
                        val index = queue.indexOfFirst { it.id == item.song.id }
                        onPlaySongs(QueueOrder.pickFirst(queue, if (index >= 0) index else 0), 0)
                    },
                )
                is ExploreItem.Collection -> CollectionCard(
                    playlist = item.playlist,
                    onClick = { onOpenCollection(item.playlist.providerId, item.playlist.id, item.playlist.name) },
                )
            }
        }
        if (section.moreCursor != null) {
            item(key = "more-${section.id}") {
                Box(
                    Modifier
                        .width(88.dp)
                        .height(148.dp)
                        .clip(RoundedCornerShape(FoliaRadius.xl))
                        .background(colors.fill2)
                        .foliaClickable(onClick = onLoadMore),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("更多", color = colors.textSecondary, fontSize = FoliaType.hint)
                }
            }
        }
    }
}

@Composable
private fun SongCard(song: OnlineSong, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    val cover = song.album?.coverUrl
    Column(Modifier.width(104.dp).foliaClickable(onClick = onClick)) {
        FoliaCover(
            key = cover,
            load = { cover?.let { RemoteCoverLoader.load(it, 200) } },
            modifier = Modifier.size(104.dp).clip(RoundedCornerShape(FoliaRadius.lg)),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = song.name,
            color = colors.primary,
            fontSize = FoliaType.hint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = song.artistText.ifBlank { "未知歌手" },
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CollectionCard(playlist: OnlinePlaylist, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Column(Modifier.width(104.dp).foliaClickable(onClick = onClick)) {
        FoliaCover(
            key = playlist.coverUrl,
            load = { playlist.coverUrl?.let { RemoteCoverLoader.load(it, 200) } },
            modifier = Modifier.size(104.dp).clip(RoundedCornerShape(FoliaRadius.lg)),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = playlist.name,
            color = colors.primary,
            fontSize = FoliaType.hint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (playlist.trackCount > 0) "${playlist.trackCount} 首" else "歌单",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )
    }
}
