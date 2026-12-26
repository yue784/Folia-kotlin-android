package dev.folia.player.ui.feature.explore

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExploreSection
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.playback.QueueOrder
import dev.folia.domain.ponder.PonderAnchorIds
import dev.folia.player.ui.feature.online.ProviderOption
import dev.folia.player.ui.feature.ponder.ponderAnchor
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.FoliaSpinner
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.screen.home.HomePlayerBar
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 探索页（网格主题的独立路由）：对齐 major 的 `ExploreSurface`。
 *
 * 一页只有一条纵向列表：每个分区 = 28sp serif 标题 + 细线 + 右侧「更多」胶囊，下面是内容
 * （首段大卡 + 列式列表 / 162dp 卡片横排 / 单条 band）。页面的「换一批」不占标题行，浮在列表
 * 右上角，并始终给首段标题行留出 44dp 位；滚动后内容从它下面穿过时加一层顶部淡出与底色。
 * 数据仍走共享的 [ExploreViewModel]（Bravais 共用），这里只读 state、不改读取语义。
 *
 * 与 major 的差异（能力 / 平台）：
 * - 音源切换与「推荐偏好」入口是独立路由自带的顶栏（major 把它们挂在首页 chrome 上），保留现有能力；
 * - 没有整页 nextCursor 的翻页（ViewModel 只翻分区自己的 cursor），故 major 列表末尾的整页加载/失败重试不做；
 * - 分区「更多」加载时胶囊文案变「加载中…」（kit 胶囊不支持换图标为转圈）；加载失败时 ViewModel
 *   吞掉错误（保持原语义），没有 per-section 失败提示；
 * - hover 播放蒙层、指针倾斜/唱片滑出/歌单高亮、滚动箭头、入场动效与 ExploreLight 不做。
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
    // ---- 以下为带默认值的新增参数（宿主接线前也能工作）----
    /** 底部共享播放条的账户入口；null 时沿用 [onOpenLogin]（同一个登录/账户窗口）。 */
    onOpenAccount: (() -> Unit)? = null,
    /** 已登录账号头像地址；空 = 画人形图标。 */
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    // 空分区不上屏（major 也 filter 掉）：否则标题下面会空一块；全部为空时落到空态。
    val sections = remember(state.sections) { state.sections.filter { it.items.isNotEmpty() } }
    val hasSections = sections.isNotEmpty()
    // 有内容且不在整页加载时，刷新钮一直在列表右上角（major `hasRefresh`）；失败时带琥珀点。
    val showRefresh = hasSections && !state.loading
    val refreshFailed = hasSections && state.error != null

    val listState = rememberLazyListState()
    val floating by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }

    // 点歌曲：队列 = 该分区全部歌曲，点中的那首固定第一，其余打乱（沿用旧的 QueueOrder.pickFirst 语义）；
    // 点歌单：进集合。播歌后照旧打开播放页（ExploreScreen 原有回调行为）。
    // 换音源 / 换一批读新页期间旧内容不可点（major `inert`）。
    val selectItem: (ExploreSection, ExploreItem) -> Unit = { section, item ->
        if (!state.refreshing) {
            when (item) {
                is ExploreItem.Song -> {
                    val queue = section.items.mapNotNull { (it as? ExploreItem.Song)?.song }
                    if (queue.isNotEmpty()) {
                        val index = queue.indexOfFirst { it.id == item.song.id }.coerceAtLeast(0)
                        onPlaySongs(QueueOrder.pickFirst(queue, index), 0)
                        onOpenPlayer()
                    }
                }
                is ExploreItem.Collection -> onOpenCollection(
                    item.playlist.providerId,
                    item.playlist.id,
                    item.playlist.name,
                )
            }
        }
    }

    val backdrop = rememberFoliaBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            // 状态栏 + 横屏挖孔；底部留给 HomePlayerBar 自己的 navigationBarsPadding。
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewportWidth = maxWidth
            // major 内容区 `mx-auto w-full max-w-7xl px-4 md:px-8`：外框最多 1280dp（含 32dp 左右留白），
            // 即内容最多 1216dp；窄屏按 768 断点取 16 / 32dp 页边。
            val pageInset = if (viewportWidth >= 768.dp) 32.dp else 16.dp
            val contentInset = maxOf(pageInset, (viewportWidth - 1280.dp) / 2 + pageInset)
            val bodyWidth = (viewportWidth - contentInset * 2).coerceAtLeast(0.dp)
            // major 首段的 lg:flex-row 断点按视口 1024px；列表两列按列表容器 704dp（在 ExploreSections 里判）。
            val wideViewport = viewportWidth >= 1024.dp

            Box(modifier = Modifier.fillMaxSize().foliaBackdropSource(backdrop)) {
            Column(Modifier.fillMaxSize()) {
                ExploreTopBar(
                    providerOptions = state.providers,
                    providerId = state.providerId,
                    contentInset = contentInset,
                    onBack = onBack,
                    onSelectProvider = viewModel::selectProvider,
                    onOpenPreferences = viewModel::openPreferences,
                )

                Box(Modifier.fillMaxSize()) {
                    when {
                        state.loading -> ExploreLoadingState()

                        // 没有任何可用音源：内容天然来自在线平台，给登录出口而不是干巴巴一行字。
                        state.providers.isEmpty() -> ExploreNoProvidersState(
                            message = state.error ?: "探索页的推荐来自在线音源",
                            onOpenLogin = onOpenLogin,
                        )

                        // 没有可展示的分区：有错误（含「这次没给出推荐」）给重试，否则给空态 + 换一批。
                        !hasSections -> {
                            val error = state.error
                            if (error != null) {
                                ExploreMessageState(
                                    message = error,
                                    actionLabel = "重试",
                                    actionIcon = FoliaIcons.Refresh,
                                    onAction = viewModel::reload,
                                )
                            } else {
                                ExploreMessageState(
                                    message = "暂时没有推荐内容",
                                    actionLabel = "换一批",
                                    actionIcon = FoliaIcons.Refresh,
                                    onAction = viewModel::reload,
                                )
                            }
                        }

                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .navigationBarsPadding()
                                    .ponderAnchor(PonderAnchorIds.EXPLORE_FEED),
                                contentPadding = PaddingValues(
                                    start = contentInset,
                                    end = contentInset,
                                    top = 8.dp,
                                    // major pb-12（48）+ 让开底部播放条（56 + 上下 8 + 间距）。
                                    bottom = 96.dp,
                                ),
                            ) {
                                itemsIndexed(
                                    items = sections,
                                    key = { index, section -> "explore-section-${section.id}-$index" },
                                ) { index, section ->
                                    ExploreSectionShelf(
                                        section = section,
                                        index = index,
                                        bodyWidth = bodyWidth,
                                        wideViewport = wideViewport,
                                        isLoadingMore = section.id in state.loadingMoreIds,
                                        isStale = state.refreshing,
                                        // 首段标题行末尾给浮动刷新钮留位（与 major `pageControls` 一致）。
                                        refreshRoom = index == 0 && showRefresh,
                                        onSelect = { item -> selectItem(section, item) },
                                        onLoadMore = { viewModel.loadMore(section.id) },
                                    )
                                }
                            }

                            // 滚动后，标题行从刷新钮下面穿过：顶部淡出 + 刷新钮加玻璃底（major TOP_FADE=56）。
                            if (showRefresh && floating) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                0f to colors.background,
                                                0.65f to colors.background.copy(alpha = 0.86f),
                                                1f to Color.Transparent,
                                            ),
                                        ),
                                )
                            }
                            if (showRefresh) {
                                ExploreRefreshButton(
                                    refreshing = state.refreshing,
                                    failed = refreshFailed,
                                    floating = floating,
                                    onClick = viewModel::reload,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        // 与首段标题行同一上沿：列表 pt-2（8dp）。
                                        .padding(top = 8.dp, end = contentInset),
                                )
                            }
                        }
                    }
                }
            }
            }

            // 底部共享播放条（与首页 / 集合 / 目录同一个 HomePlayerBar；网格没有墙，showWallLook=false）。
            // 列表已用 navigationBarsPadding + 96dp 底部留白，滚动内容不会停在胶囊底下。
            if (hasSections) {
                HomePlayerBar(
                    onOpenPlayer = onOpenPlayer,
                    backdrop = backdrop,
                    showWallLook = false,
                    onOpenAccount = onOpenAccount ?: onOpenLogin,
                    accountAvatarUrl = accountAvatarUrl,
                    accountSignedIn = accountSignedIn,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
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

/**
 * 顶栏：返回 + 「探索」+ 音源胶囊（多于一个时；只有一个时显示音源名）+ 推荐偏好入口。
 * 刷新钮不在这里：它按 major 浮在列表右上角。
 */
@Composable
private fun ExploreTopBar(
    providerOptions: List<ProviderOption>,
    providerId: String?,
    contentInset: Dp,
    onBack: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onOpenPreferences: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = contentInset, end = contentInset, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaIconButton(
            icon = FoliaIcons.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
        )
        Text(
            text = "探索",
            color = colors.primary,
            fontSize = FoliaType.title,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 2.dp, end = 8.dp),
        )
        if (providerOptions.size > 1) {
            // 音源切换：沿用 kit 胶囊（选中态 = Glass 加深），横滑不换行；触控 44dp。
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                providerOptions.forEach { option ->
                    FoliaPillButton(
                        text = option.name,
                        onClick = { onSelectProvider(option.id) },
                        compact = true,
                        selected = option.id == providerId,
                        kind = FoliaPillKind.Glass,
                    )
                }
            }
        } else {
            val providerName = providerOptions.firstOrNull { it.id == providerId }?.name
            if (providerName != null) {
                Text(
                    text = providerName,
                    color = colors.textSecondary,
                    fontSize = FoliaType.row,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
        FoliaIconButton(
            icon = FoliaIcons.Settings,
            contentDescription = "推荐偏好",
            onClick = onOpenPreferences,
            modifier = Modifier.ponderAnchor(PonderAnchorIds.EXPLORE_PREFERENCES),
        )
    }
}

/** 首屏加载：居中转圈（major `Loader2 size={28}` 的 28dp、30% 主色）。 */
@Composable
private fun ExploreLoadingState() {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = "正在加载推荐" },
        contentAlignment = Alignment.Center,
    ) {
        FoliaSpinner(size = 28.dp, color = colors.primary.copy(alpha = 0.30f))
    }
}

/** 没有可用在线音源：说明 + 去登录（沿用原有文案与出口）。 */
@Composable
private fun ExploreNoProvidersState(
    message: String,
    onOpenLogin: (() -> Unit)?,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = colors.textSecondary,
                fontSize = FoliaType.row,
                lineHeight = FoliaType.rowLineHeight,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "登录网易云 / 酷狗 / QQ / 飞牛，这里就会出现推荐歌单、每日推荐与私人 FM。",
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                textAlign = TextAlign.Center,
            )
            if (onOpenLogin != null) {
                Spacer(Modifier.height(16.dp))
                FoliaPillButton(
                    text = "去登录",
                    onClick = onOpenLogin,
                    kind = FoliaPillKind.Primary,
                )
            }
        }
    }
}

/** 空态 / 错误态：一句说明 + 一个动作胶囊（重试 / 换一批）。 */
@Composable
private fun ExploreMessageState(
    message: String,
    actionLabel: String,
    actionIcon: ImageVector,
    onAction: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = colors.textSecondary,
                fontSize = FoliaType.row,
                lineHeight = FoliaType.rowLineHeight,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            FoliaPillButton(
                text = actionLabel,
                icon = actionIcon,
                onClick = onAction,
                kind = FoliaPillKind.Glass,
                // 空/错误态没有列表；教程的「换一批」锚点落在这一颗上。
                modifier = Modifier.ponderAnchor(PonderAnchorIds.EXPLORE_REFRESH),
            )
        }
    }
}

/**
 * 浮动刷新钮（major `data-explore-refresh`）：32dp 视觉 / 44dp 热区，14dp 刷新图标；
 * 刷新中禁用并旋转；上次刷新失败时右上角一颗琥珀点（对应 major `refreshFailed` 的琥珀点）。
 * 在列表顶部时无底、浮在内容上时加 `fill2` 底（对应 major `data-[floating]` 的玻璃底）。
 */
@Composable
private fun ExploreRefreshButton(
    refreshing: Boolean,
    failed: Boolean,
    floating: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val angle: Float = if (refreshing) {
        val transition = rememberInfiniteTransition(label = "explore-refresh")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "explore-refresh-angle",
        )
        value
    } else {
        0f
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        FoliaCircleIconButton(
            icon = FoliaIcons.Refresh,
            contentDescription = if (failed) "换一批（上次没有成功）" else "换一批",
            onClick = onClick,
            enabled = !refreshing,
            size = 32.dp,
            iconSize = 14.dp,
            container = if (floating) colors.fill2 else Color.Transparent,
            modifier = Modifier
                .graphicsLayer { rotationZ = angle }
                .ponderAnchor(PonderAnchorIds.EXPLORE_REFRESH),
        )
        if (failed) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.warn),
            )
        }
    }
}
