package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.domain.model.collectionKey
import dev.folia.domain.navigation.BravaisCrumbsInput
import dev.folia.domain.navigation.buildBravaisCrumbs
import dev.folia.player.state.collection.CollectionNavController
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.state.collection.resolveTracks
import dev.folia.player.state.collection.toHomeCard
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.domain.sorting.sortLocalTracks
import dev.folia.player.ui.settings.SettingsViewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 集合导航栈的渲染宿主：栈顶是什么，就画哪套 surface。
 *
 * 对应 sonnet `GridViewOverlayHost.tsx:141-142`：
 * ```ts
 * const transitionSurface = selectedCollection?.type === 'artist' ? 'artist' : 'collection';
 * ```
 * 即**同一个栈**装所有集合，只有 `type === 'artist'` 走歌手页，其余走集合页。
 *
 * 这里是「二级/三级菜单」真正落地的地方：
 * - 首页卡 → `openRoot`（栈 = [卡]）→ 本宿主画集合页；
 * - 集合页里点歌手 → `push(artist)` → 本宿主画歌手页；
 * - 歌手页里点专辑 → `push(album)` → 回到集合页形态，但栈深 +1；
 * - 返回 → `nav.back()` 逐层弹；栈空 → [onExit] 回上一屏（首页 / 搜索 / 播放页）。
 */
@Composable
fun CollectionSurfaceHost(
    nav: CollectionNavController,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: (List<Track>, Int) -> Unit,
    /** 随机播放整个集合（信息面板的随机键）。 */
    onPlayShuffled: ((List<Track>) -> Unit)? = null,
    /** 整个集合加入队列（信息面板的入队键）。 */
    onEnqueue: ((List<Track>) -> Unit)? = null,
    onExit: () -> Unit,
    currentTrackId: String? = null,
    /** 当前资料库 suite 是否为 bravais：决定集合页用哪套皮（墙面 / 六边形）。 */
    isBravais: Boolean = false,
    onOpenPlayer: () -> Unit = {},
    /** 打开命令面板：集合页标题长按的出口（命令面板里的集合作用域靠它才够得着）。 */
    onOpenCommands: (() -> Unit)? = null,
    reducedMotion: Boolean = false,
    dynamicBackground: Boolean = true,
    reduceTransitionOverlay: Boolean = false,
) {
    val top = nav.top
    // 每层一个保存槽（契约 10 §5.6 存储键的 Compose 侧落地）：push 进下一层时，本层的相机与
    // 焦点位置（`rememberSaveable` 里的 HexGridCameraState）被暂存，pop 回来原样恢复。
    // 没有它，「歌手页 → 专辑 → 返回」会回到简介卡而不是离开时的位置。
    val layerStates = rememberSaveableStateHolder()

    // 栈被清空（面包屑点到根、或最后一层返回）：退出集合页面。
    if (top == null) {
        LaunchedEffect(nav) { onExit() }
        return
    }

    val resolved = top.resolveTracks(tracks)
    // 本地排序跨渲染器共用（sonnet `useLocalTrackSortStore` 被 GridView 与 TUI 同时读；
    // 本端 TUI 已移除，仍保留在宿主统一排序，两套 renderer 消费同一顺序）：
    // 命令面板只在 hex 集合页发布入口。
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val sortField = LocalSortField.fromId(settings["local_track_sort_field"])
    val sortDirection = SortDirection.fromId(settings["local_track_sort_direction"])
    // 只有文件夹形态（含虚拟「全部歌曲」）参与排序；专辑保留音轨序，歌单保留自定义序。
    val ordered = remember(resolved, sortField, sortDirection, top.type) {
        if (top.type == LocalCollections.TYPE_FOLDER) {
            sortLocalTracks(resolved, sortField, sortDirection)
        } else {
            resolved
        }
    }
    val orderedCard = remember(top, ordered) { top.toHomeCard().copy(trackIds = ordered.map { it.id }) }
    val back: () -> Unit = {
        if (!nav.back()) onExit()
    }

    // 面包屑（契约 04 §3.2）：算在 domain，宿主只负责传参；展开状态属于视图，留在这一层。
    var crumbsExpanded by rememberSaveable { mutableStateOf(false) }
    val trail = nav.crumbs
    val crumbs = remember(trail, nav.depth, top.collectionKey, crumbsExpanded) {
        buildBravaisCrumbs(
            BravaisCrumbsInput(
                rootLabel = "书库",
                depth = nav.depth,
                trail = trail,
                layerKey = top.collectionKey,
                currentLabel = top.name,
                expanded = crumbsExpanded,
            ),
        )
    }

    layerStates.SaveableStateProvider(top.collectionKey) {
        when (top.type) {
        LocalCollections.TYPE_ARTIST -> ArtistCollectionScreen(
            descriptor = top,
            tracks = resolved,
            albums = LocalCollections.albumsOf(top.songIdsOfLocal(), tracks),
            loadCover = loadCover,
            onBack = back,
            onPlay = onPlay,
            onOpenAlbum = { album -> nav.push(album) },
            currentTrackId = currentTrackId,
            onEnqueue = onEnqueue?.let { enqueue -> { songs -> enqueue(songs) } },
            // 「全部歌曲」：压一层只含该歌手曲目的 folder 集合（sonnet `openAllSongs`）。
            onOpenAllSongs = {
                nav.push(
                    LibraryCollectionDescriptor.Local(
                        id = "artist-all:${top.id}",
                        name = "全部歌曲",
                        type = LocalCollections.TYPE_FOLDER,
                        songIds = top.songIdsOfLocal(),
                        description = top.name,
                        trackCount = resolved.size,
                        coverAlbumId = (top as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L,
                    ),
                )
            },
        )

        else -> if (isBravais) {
            BravaisCollectionScreen(
                card = orderedCard,
                tracks = tracks,
                loadCover = loadCover,
                onBack = back,
                onPlay = onPlay,
                onOpenPlayer = onOpenPlayer,
                currentTrackId = currentTrackId,
                reducedMotion = reducedMotion,
                dynamicBackground = dynamicBackground,
                reduceTransitionOverlay = reduceTransitionOverlay,
                crumbs = crumbs,
                // depth 0 = 整个关掉（回书库）；其余保留 N 层。
                onPopTo = { depth -> nav.popTo(depth) },
                onExpandCrumbs = { crumbsExpanded = true },
            )
        } else {
            CollectionScreen(
                card = orderedCard,
                tracks = tracks,
                loadCover = loadCover,
                onBack = back,
                onPlay = onPlay,
                currentTrackId = currentTrackId,
                onOpenArtist = { artist -> nav.push(artist) },
                onOpenAlbum = { album -> nav.push(album) },
                onPlayShuffled = onPlayShuffled,
                onEnqueue = onEnqueue,
                onOpenCommands = onOpenCommands,
            )
        }
        }
    }
}

/** 栈顶若是本地集合，取它的 songIds；否则空（在线集合的曲目由资源层另取）。 */
private fun LibraryCollectionDescriptor.songIdsOfLocal(): List<String> =
    (this as? LibraryCollectionDescriptor.Local)?.songIds ?: emptyList()
