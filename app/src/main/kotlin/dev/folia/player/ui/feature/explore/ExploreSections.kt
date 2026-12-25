package dev.folia.player.ui.feature.explore

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExploreSection
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

// src/components/app/home/explore/ExploreSections.tsx / ExploreRow.tsx / ExploreLead.tsx 的 Kotlin 对应：
// 分区标题（28sp serif + 细线 + 更多）、首段 lead（大卡 + 5 行一列的小列表）、其余分区 162dp 卡片横排、
// 单条分区 band。1 CSS px = 1dp，字号用 sp；数值逐项取自 major 的 Tailwind 类。
// 与 major 的差异：本端 ExploreItem 只有「歌 / 歌单」两种（没有歌手圆图 / 宽幅图 / 专辑宽图），
// 所以卡片一律 rounded-2xl、列表行一律 54dp 方图；hover / 指针倾斜 / 唱片滑出 / 唱片进度环等指针态不做。

private val SectionTitleSize = 28.sp
private val SectionTitleLine = 40.sp
private val SectionHeadingGap = 10.dp
private val SectionHeadingBottom = 20.dp
private val SectionBottom = 56.dp
private val LeadSectionBottom = 72.dp
private val CardSize = 162.dp
private val CardGap = 20.dp
private val CardCorner = 16.dp
private val CardCaptionGap = 12.dp
private val CardTitleSize = 14.sp
private val CardTitleLine = 19.sp
private val CardSubtitleSize = 12.sp
private val CardSubtitleLine = 17.sp
private val LeadImageSize = 224.dp
private val LeadEntryMaxWidth = 384.dp
private val LeadCorner = 24.dp
private val LeadGap = 32.dp
private val LeadColumnGap = 48.dp
private val LeadListColumnGap = 24.dp
private val LeadListTwoColumnMin = 704.dp
private val LeadTitleSize = 30.sp
private val LeadTitleLine = 38.sp
private val LeadCaptionGap = 20.dp
private val LeadLineColumns = 5
private val ThumbSize = 54.dp
private val ThumbCorner = 12.dp
private val BandImageSize = 108.dp
private val BandCorner = 24.dp
private val BandMaxWidth = 768.dp
private val BandTitleSize = 18.sp
private val BandTitleLine = 25.sp
private val BandSubtitleSize = 14.sp
private val BandSubtitleLine = 20.sp
private val ChipCorner = 6.dp
private val GhostTiles = 4

// 铁律：不放行没有内容的 section（major ExploreSurface 也是 filter(items.length > 0)）。
private enum class ExploreForm { Solo, Lead, Row }

/**
 * 一个分区：标题行 + 下面的内容。首段（index 0）在条目多于 1 或有「更多」时用 lead，
 * 单条且没有更多时整段是一条 band，其余是 162dp 卡片横排 —— 与 major `Shelf` 的 form 判定一致。
 */
@Composable
internal fun ExploreSectionShelf(
    section: ExploreSection,
    index: Int,
    bodyWidth: Dp,
    /** 视口宽 ≥ 1024dp（major `lg:` 断点，按视口而不是内容宽）：首段大卡与列表左右并排。 */
    wideViewport: Boolean,
    isLoadingMore: Boolean,
    /** 另一页正在读取（换音源 / 换一批）：分区内容不可点，「更多」也置灰（major `isStale`）。 */
    isStale: Boolean,
    refreshRoom: Boolean,
    onSelect: (ExploreItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val form = when {
        section.items.size == 1 && section.moreCursor == null -> ExploreForm.Solo
        index == 0 -> ExploreForm.Lead
        else -> ExploreForm.Row
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (form == ExploreForm.Lead) LeadSectionBottom else SectionBottom),
    ) {
        ExploreSectionHeading(
            title = section.title.ifBlank { "推荐" },
            hasMore = section.moreCursor != null,
            isLoadingMore = isLoadingMore,
            isStale = isStale,
            refreshRoom = refreshRoom,
            onLoadMore = onLoadMore,
        )
        Spacer(Modifier.height(SectionHeadingBottom))
        // 读新页时旧内容降到 0.6（major `data-explore-waiting` 只罩内容、标题不动）。
        Box(Modifier.graphicsLayer { alpha = if (isStale) 0.6f else 1f }) {
            when (form) {
                ExploreForm.Lead -> ExploreLeadBody(section, bodyWidth, wideViewport, isLoadingMore, onSelect)
                ExploreForm.Row -> ExploreRowBody(section, isLoadingMore, onSelect)
                ExploreForm.Solo -> ExploreSoloBody(section.items.first(), onSelect)
            }
        }
    }
}

/**
 * 分区标题：28sp serif 标题 + 细线 + 「更多」胶囊 + 给浮动刷新钮留的 44dp 位。
 * 标题用 `widthIn` 限制最大宽度（而不是 weight 平分），这样短标题只占自己的宽度、细线把余量吃满，
 * 长标题在预留区前省略；细线至少留 24dp（major `min-w-6 flex-1`）。
 */
@Composable
private fun ExploreSectionHeading(
    title: String,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    isStale: Boolean,
    refreshRoom: Boolean,
    onLoadMore: () -> Unit,
) {
    val colors = FoliaTheme.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val moreRoom = if (hasMore) 76.dp else 0.dp
        val refreshSpace = if (refreshRoom) 44.dp else 0.dp
        val gaps = 1 + (if (hasMore) 1 else 0) + (if (refreshRoom) 1 else 0)
        val titleMax = (maxWidth - moreRoom - refreshSpace - SectionHeadingGap * gaps - 24.dp)
            .coerceAtLeast(64.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SectionHeadingGap),
        ) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = SectionTitleSize,
                lineHeight = SectionTitleLine,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Serif,
                // tracking-[0.01em] 随字号走。
                letterSpacing = 0.28.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = titleMax),
            )
            // major `--ex-line`：主文字色 12%。
            Box(
                Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(colors.primary.copy(alpha = 0.12f)),
            )
            if (hasMore) {
                FoliaPillButton(
                    text = if (isLoadingMore) "加载中…" else "更多",
                    icon = if (isLoadingMore) null else FoliaIcons.Add,
                    onClick = onLoadMore,
                    compact = true,
                    kind = FoliaPillKind.Glass,
                    enabled = !isLoadingMore && !isStale,
                )
            }
            // 首段的标题行末尾让出浮动刷新钮的位置（major `pageControls` 的 h-8 w-8 占位）。
            if (refreshRoom) Spacer(Modifier.width(44.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// 首段：大卡 + 列式小列表
// ---------------------------------------------------------------------------

@Composable
private fun ExploreLeadBody(
    section: ExploreSection,
    bodyWidth: Dp,
    wideViewport: Boolean,
    isLoadingMore: Boolean,
    onSelect: (ExploreItem) -> Unit,
) {
    val first = section.items.first()
    val others = section.items.drop(1)
    // major `flex-col gap-8 lg:flex-row lg:gap-12`：lg 断点 1024px（按视口）。
    val wide = wideViewport
    // 大卡按钮 `w-full max-w-[384px]`：标题与图同属一个按钮，标题可占到按钮宽（图固定 224）。
    val largeWidth = minOf(LeadEntryMaxWidth, bodyWidth)
    val largeSize = minOf(LeadImageSize, largeWidth)
    val listWidth = if (wide) {
        (bodyWidth - largeWidth - LeadColumnGap).coerceAtLeast(0.dp)
    } else {
        bodyWidth
    }
    if (wide) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LeadColumnGap),
            verticalAlignment = Alignment.Top,
        ) {
            ExploreLargeEntry(
                item = first,
                width = largeWidth,
                imageSize = largeSize,
                onSelect = { onSelect(first) },
            )
            ExploreLeadList(
                others = others,
                listWidth = listWidth,
                isLoadingMore = isLoadingMore,
                onSelect = onSelect,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(LeadGap),
        ) {
            ExploreLargeEntry(
                item = first,
                width = largeWidth,
                imageSize = largeSize,
                onSelect = { onSelect(first) },
            )
            ExploreLeadList(
                others = others,
                listWidth = listWidth,
                isLoadingMore = isLoadingMore,
                onSelect = onSelect,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ExploreLargeEntry(
    item: ExploreItem,
    width: Dp,
    imageSize: Dp,
    onSelect: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val face = item.exploreFace()
    val shape = RoundedCornerShape(LeadCorner)
    Column(
        modifier = Modifier
            .width(width)
            .foliaTap { onSelect() },
    ) {
        Box(
            modifier = Modifier
                .size(imageSize)
                .clip(shape)
                .background(colors.fill)
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
        ) {
            ExploreCover(
                coverUrl = face.coverUrl,
                itemKey = face.itemKey,
                sizePx = 640,
                modifier = Modifier.fillMaxSize(),
            )
            if (face.durationMs > 0) {
                ExploreDurationChip(
                    durationMs = face.durationMs,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                )
            }
            ExploreActionMark(
                isSong = face.isSong,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
        Spacer(Modifier.height(LeadCaptionGap))
        Text(
            text = face.title,
            color = colors.primary,
            fontSize = LeadTitleSize,
            lineHeight = LeadTitleLine,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Serif,
            letterSpacing = 0.3.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (face.subtitle.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = face.subtitle,
                color = colors.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ExploreLeadList(
    others: List<ExploreItem>,
    listWidth: Dp,
    isLoadingMore: Boolean,
    onSelect: (ExploreItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 列表容器宽度够 704dp 时两列（major `@min-[704px]`，按容器宽、与上下/左右排无关），否则一列。
    val twoColumns = listWidth >= LeadListTwoColumnMin
    val columnWidth = if (twoColumns) (listWidth - LeadListColumnGap) / 2 else listWidth
    val pulse = rememberGhostPulse(isLoadingMore, "explore-lead-ghost")
    val columns: List<List<ExploreItem?>> = remember(others, isLoadingMore) {
        val real = others.chunked(LeadLineColumns)
            .map { chunk -> chunk.map { item -> item as ExploreItem? } }
            .toMutableList()
        if (isLoadingMore) {
            // 占位补进最后一列的空位（major 把 5 个 ghost 接在已有条目后面），满了就新起一列。
            if (real.isEmpty() || real.last().size == LeadLineColumns) real.add(emptyList())
            val last = real.last()
            real[real.lastIndex] = last + List<ExploreItem?>(LeadLineColumns - last.size) { null }
        }
        real
    }
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(LeadListColumnGap),
        verticalAlignment = Alignment.Top,
    ) {
        columns.forEach { column ->
            Column(Modifier.width(columnWidth)) {
                column.forEach { item ->
                    if (item != null) {
                        ExploreLeadLine(item = item, onSelect = { onSelect(item) })
                    } else {
                        ExploreGhostLine(alpha = pulse)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreLeadLine(
    item: ExploreItem,
    onSelect: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val face = item.exploreFace()
    val thumbShape = RoundedCornerShape(ThumbCorner)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .foliaTap { onSelect() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(ThumbSize)
                .clip(thumbShape)
                .background(colors.fill)
                .border(1.dp, Color.White.copy(alpha = 0.10f), thumbShape),
        ) {
            ExploreCover(
                coverUrl = face.coverUrl,
                itemKey = face.itemKey,
                sizePx = 200,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = face.title,
                color = colors.primary,
                fontSize = CardTitleSize,
                lineHeight = CardTitleLine,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (face.subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = face.subtitle,
                    color = colors.textSecondary,
                    fontSize = CardSubtitleSize,
                    lineHeight = CardSubtitleLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (face.durationMs > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatExploreDuration(face.durationMs),
                color = colors.primary.copy(alpha = 0.52f),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 其余分区：162dp 卡片横排
// ---------------------------------------------------------------------------

@Composable
private fun ExploreRowBody(
    section: ExploreSection,
    isLoadingMore: Boolean,
    onSelect: (ExploreItem) -> Unit,
) {
    val pulse = rememberGhostPulse(isLoadingMore, "explore-row-ghost")
    // major RowBody 的 `pb-7 pt-2`（28 / 8dp）：和分区外层的 pb-14 叠出卡片与下一个标题之间的留白。
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(CardGap),
        verticalAlignment = Alignment.Top,
    ) {
        itemsIndexed(
            items = section.items,
            key = { index, item -> "row-${section.id}-$index-${item.key}" },
        ) { _, item ->
            ExploreRowCard(item = item, onSelect = { onSelect(item) })
        }
        if (isLoadingMore) {
            items(count = GhostTiles, key = { "ghost-${section.id}-$it" }) {
                ExploreGhostTile(alpha = pulse)
            }
        }
    }
}

@Composable
private fun ExploreRowCard(
    item: ExploreItem,
    onSelect: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val face = item.exploreFace()
    val shape = RoundedCornerShape(CardCorner)
    Column(
        modifier = Modifier
            .width(CardSize)
            .foliaTap { onSelect() },
    ) {
        Box(
            modifier = Modifier
                .size(CardSize)
                .clip(shape)
                .background(colors.fill)
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
        ) {
            ExploreCover(
                coverUrl = face.coverUrl,
                itemKey = face.itemKey,
                sizePx = 480,
                modifier = Modifier.fillMaxSize(),
            )
            if (face.durationMs > 0) {
                ExploreDurationChip(
                    durationMs = face.durationMs,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                )
            }
        }
        Spacer(Modifier.height(CardCaptionGap))
        // major 非圆形卡片标题右边留 pr-2（8dp）。
        Column(Modifier.padding(end = 8.dp)) {
            Text(
                text = face.title,
                color = colors.primary,
                fontSize = CardTitleSize,
                lineHeight = CardTitleLine,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (face.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = face.subtitle,
                    color = colors.textSecondary,
                    fontSize = CardSubtitleSize,
                    lineHeight = CardSubtitleLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 单条分区：一条 band（rounded-3xl 底 + 108dp 图 + 标题 + 动作圆标）
// ---------------------------------------------------------------------------

@Composable
private fun ExploreSoloBody(
    item: ExploreItem,
    onSelect: (ExploreItem) -> Unit,
) {
    val colors = FoliaTheme.colors
    val face = item.exploreFace()
    val imageShape = RoundedCornerShape(CardCorner)
    Row(
        modifier = Modifier
            .widthIn(max = BandMaxWidth)
            .fillMaxWidth()
            .clip(RoundedCornerShape(BandCorner))
            .background(colors.fill)
            .foliaTap { onSelect(item) }
            .padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(BandImageSize)
                .clip(imageShape)
                .background(colors.fill)
                .border(1.dp, Color.White.copy(alpha = 0.10f), imageShape),
        ) {
            ExploreCover(
                coverUrl = face.coverUrl,
                itemKey = face.itemKey,
                sizePx = 480,
                modifier = Modifier.fillMaxSize(),
            )
            if (face.durationMs > 0) {
                ExploreDurationChip(
                    durationMs = face.durationMs,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                )
            }
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = face.title,
                color = colors.primary,
                fontSize = BandTitleSize,
                lineHeight = BandTitleLine,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (face.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = face.subtitle,
                    color = colors.textSecondary,
                    fontSize = BandSubtitleSize,
                    lineHeight = BandSubtitleLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(20.dp))
        ExploreActionMark(
            isSong = face.isSong,
            container = colors.primary,
            content = colors.background,
        )
    }
}

// ---------------------------------------------------------------------------
// 共用零件
// ---------------------------------------------------------------------------

/** 封面：走 [FoliaCover]（唯一封面组件），远端图经 D4 的 [CoverRepository.loadUrl] 走全工程同一份缓存/去重
 *  （探索条目只有 URL、没有本地专辑 id）；没有封面时不造假图，只保留底 tint + 唱片占位（major `Picture` 的无图分支）。 */
@Composable
private fun ExploreCover(
    coverUrl: String?,
    itemKey: String,
    sizePx: Int,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val url = coverUrl?.takeIf { it.isNotBlank() }
    Box(modifier) {
        FoliaCover(
            key = url ?: itemKey,
            load = { url?.let { CoverRepository.loadUrl(it, sizePx) } },
            placeholder = colors.fill,
            modifier = Modifier.fillMaxSize(),
        )
        if (url == null) {
            Icon(
                imageVector = FoliaIcons.Album,
                contentDescription = null,
                tint = colors.primary.copy(alpha = 0.20f),
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )
        }
    }
}

/** 卡片上的「播放 / 打开」圆标（major `ActionMark`）：只是卡片里的图形，点击面是整张卡。 */
@Composable
private fun ExploreActionMark(
    isSong: Boolean,
    modifier: Modifier = Modifier,
    container: Color = Color.White,
    content: Color = Color.Black,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isSong) FoliaIcons.PlayArrow else FoliaIcons.OpenPlayer,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(if (isSong) 20.dp else 19.dp),
        )
    }
}

/** 时长 chip（major `DurationChip`：bottom-right / bottom-left 的 10sp 等宽小标签）。 */
@Composable
private fun ExploreDurationChip(
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(ChipCorner))
            .background(Color.Black.copy(alpha = 0.70f))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = formatExploreDuration(durationMs),
            color = Color.White.copy(alpha = 0.90f),
            fontSize = 10.sp,
            lineHeight = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

/** 加载更多时的占位卡（major `GhostTile`：162dp 图 + 两条文字占位，呼吸）。 */
@Composable
private fun ExploreGhostTile(alpha: Float) {
    val colors = FoliaTheme.colors
    Column(
        modifier = Modifier
            .width(CardSize)
            .graphicsLayer { this.alpha = alpha },
    ) {
        Box(
            Modifier
                .size(CardSize)
                .clip(RoundedCornerShape(CardCorner))
                .background(colors.fill2),
        )
        Spacer(Modifier.height(CardCaptionGap))
        Box(
            Modifier
                .height(12.dp)
                .fillMaxWidth(0.8f)
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.fill2),
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .height(10.dp)
                .fillMaxWidth(0.5f)
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.fill),
        )
    }
}

/** lead 列表的占位行（major `GhostLine`：54dp 图 + 两条文字占位）。 */
@Composable
private fun ExploreGhostLine(alpha: Float) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(ThumbSize)
                .clip(RoundedCornerShape(ThumbCorner))
                .background(colors.fill2),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Box(
                Modifier
                    .height(12.dp)
                    .fillMaxWidth(0.6f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.fill2),
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .height(10.dp)
                    .fillMaxWidth(0.4f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.fill),
            )
        }
    }
}

/** 占位呼吸：±0.55–1 的透明度往来（major `animate-pulse` 的 700ms 往返），不在加载时不转。 */
@Composable
private fun rememberGhostPulse(active: Boolean, label: String): Float =
    if (active) {
        val transition = rememberInfiniteTransition(label = label)
        val pulse by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "$label-pulse",
        )
        pulse
    } else {
        1f
    }

// ---------------------------------------------------------------------------
// 条目的展示面（major exploreFace.ts 的 explore 子集）
// ---------------------------------------------------------------------------

private data class ExploreFace(
    val itemKey: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val durationMs: Long,
    val isSong: Boolean,
)

/**
 * 条目怎么读：歌曲 = 歌名 + 歌手 + 封面 + 时长；歌单 = 名称 + 创建者（没有就用「歌单 / 动态歌单」）+ 封面。
 * major 还会在宽幅封面 / 歌手圆图上做形状分支；本端 ExploreItem 没有这些字段，不臆造。
 */
private fun ExploreItem.exploreFace(): ExploreFace = when (this) {
    is ExploreItem.Song -> ExploreFace(
        itemKey = key,
        title = song.name,
        subtitle = song.artistText.ifBlank { "未知歌手" },
        coverUrl = song.album?.coverUrl,
        durationMs = song.durationMs,
        isSong = true,
    )
    is ExploreItem.Collection -> ExploreFace(
        itemKey = key,
        title = playlist.name,
        subtitle = playlist.creator?.takeIf { it.isNotBlank() } ?: if (isMix) "动态歌单" else "歌单",
        coverUrl = playlist.coverUrl,
        durationMs = 0L,
        isSong = false,
    )
}

/** major `formatDuration`：m:ss / h:mm:ss；时长未知返回空串（chip 不画）。 */
internal fun formatExploreDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = (durationMs + 500L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}
