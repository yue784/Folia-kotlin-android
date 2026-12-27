package dev.folia.player.ui.feature.hexgrid.view

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 卡片数据模型（契约 10 号 §7.1 GridItem 的 Kotlin 等价，§13.2 D2 处置）：
 * **feature 自有的不可变 UI 模型**，不依赖 state 层类型；screen 层负责映射。
 */
data class HexGridItemUi(
    val id: String,
    val name: String,
    /** 描述 / 艺术家行（major：full-bleed opacity-70 / polaroid opacity-55，10px medium）。 */
    val subtitle: String = "",
    /** 专辑名行（major：full-bleed opacity-55 / polaroid opacity-35，9px mono）。 */
    val detail: String = "",
    /** 时长 `m:ss`（tracks 模式）。 */
    val durationText: String? = null,
    /** 封面来源专辑（-1 = 无封面，显示占位唱片）。 */
    val coverAlbumId: Long = -1,
    /**
     * 在线曲目的远端封面地址（本地歌为空）。**优先于 [coverAlbumId]**：
     * 合成专辑 id 只在 URL 登记后才有意义，直传 URL 不会被"合成 id 未命中"拖累。
     */
    val coverUrl: String? = null,
    /** tracks 模式：有播放钮、双击封面选择。 */
    val isTrack: Boolean = false,
    /** 卡型：普通相纸卡 / 歌手页头像 / 歌手页简介。后两者不是相纸，画法完全不同。 */
    val kind: HexItemKind = HexItemKind.CARD,
    /** 本卡自己的尺寸（dp）。null = 用整墙统一的卡盒（普通曲目墙）。 */
    val widthDp: Float? = null,
    val heightDp: Float? = null,
    /** 简介卡正文（[HexItemKind.BIO] 用）。 */
    val longText: String = "",
    /** 简介卡统计行（例如「42 首歌 • 6 张专辑」）。 */
    val footnote: String = "",
)

/** 卡型（歌手页要在一张六边形墙上混排三种东西，sonnet `ArtistGridCards.tsx:121-238`）。 */
enum class HexItemKind { CARD, AVATAR, BIO }

/** 两种卡片布局（契约 §7.2）。 */
enum class PolaroidLayout {
    /** polaroid：圆角边框卡 + 上方方形封面 + 下方左对齐文字区，文字超长时整卡放大（major `:294-382`）。 */
    POLAROID,

    /** fullBleed：封面铺满整卡，文字压在渐变 scrim 上，固定盒尺寸（major `:209-292`）。 */
    FULL_BLEED,
}

/**
 * 卡面播放钮要画成「暂停 / 继续」的那一首（major `useGridStayPlayback.ts` 的 GridPlaybackMark）。
 * 只有「播放后留在原处」且宿主给了播放开关时才有值；null = 普通「播放」。
 */
enum class CardPlaybackMark { Playing, Paused }

/** 文字自适应缩放（major `PolaroidCard.tsx:154-162`；polaroid 独有，fullBleed 恒 1.0）。 */
internal fun polaroidTextScaleFactor(textLength: Int): Float = when {
    textLength > FoliaHexGrid.textScaleLong -> 1.18f
    textLength > FoliaHexGrid.textScaleMid -> 1.12f
    textLength > FoliaHexGrid.textScaleShort -> 1.06f
    else -> 1.0f
}

/**
 * 歌曲卡双击是否直接起播（对齐上游 `PolaroidCard.tsx` 的 `handleDoubleClick`）：
 * 只在 tracks 模式、非编辑态、且不是「当前正在播放的同一首」时生效。
 */
internal fun shouldPlayCardOnDoubleClick(
    isTrack: Boolean,
    isEditMode: Boolean,
    isCurrentPlaying: Boolean,
): Boolean = isTrack && !isEditMode && !isCurrentPlaying

/**
 * PolaroidCard（major `grid/shared/PolaroidCard.tsx` + `polaroidCardParts.tsx`）：
 *
 * - 两种布局共用一张卡：full-bleed（封面铺满 + scrim + 底部文字）与 polaroid（方形封面 + 左对齐标签）；
 * - **卡片外观**：`theme-polaroid-card` = 底色 bg 95%、边框 text 5%（焦点卡 32% = hover）、shadow-lg→2xl；
 * - **动作**：右下播放钮（距离 < 40 渐显）+ 入队钮（lodStart..lodEnd 渐隐），右下角与文字同行；
 *   右上角两颗悬浮钮（收进速记簿 / 收藏到歌单，触屏只在聚焦卡常驻）；编辑模式右上红叉移除钮；
 * - **点击语义**：major 默认「焦点卡点击 = 选择，非焦点卡 = 居中」由 [openWhenFocusedOnCardClick] 控制；
 *   集合页传 false（点卡只居中、播放走播放钮），歌手页 / 目录页保持既有 true（默认）；
 * - 文字/内边距/透明度/字级都按 major：p-3=12dp、标题 leading-snug、description 0.70/0.55、
 *   album/duration 0.55/0.35、polaroid 标题 16sp 左对齐 maxLines=4、minHeight 随内容长高。
 *
 * 当前播放描边（2dp accent）是 Android 既有契约 21 §4.3 的保留项（major 只换播放钮图标）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PolaroidCard(
    item: HexGridItemUi,
    layout: PolaroidLayout,
    cardWidth: Dp,
    cardHeight: Dp,
    cache: HexCoverCache,
    isFocused: Boolean,
    onCenter: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    /** 正在播放（契约 21 号 §4.3）：2dp 强调色描边 + 内发光。 */
    isCurrent: Boolean = false,
    /** 歌手行可点 → 歌手页（PolaroidCard.tsx:244 PolaroidCardArtists）。 */
    onOpenArtist: (() -> Unit)? = null,
    /** 专辑行可点 → 专辑集合（PolaroidCard.tsx:254-262 openAlbum）。 */
    onOpenAlbum: (() -> Unit)? = null,
    /** 目录页批选：选中时描边换成强调色并盖一层浅色，右上角出现勾选钮。 */
    isSelected: Boolean = false,
    /** 批选模式下点卡即切换选中——不要求"先居中再点"，否则连点两张卡要点四次。 */
    tapSelects: Boolean = false,
    /** 当前曲的播放钮画成暂停 / 继续；null = 普通播放。 */
    playbackMark: CardPlaybackMark? = null,
    /** 当前曲的暂停 / 继续；mark 有值时播放钮走它而不是重新起播。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 加入队列；null = 不画入队钮（major `onAddQueue`）。 */
    onAddQueue: (() -> Unit)? = null,
    /** 收进速记簿；null = 不画右上这颗（major `onCollect`）。 */
    onCollect: (() -> Unit)? = null,
    /** 收藏到歌单；null = 不画右上这颗（major `onSaveToPlaylist`）。 */
    onSaveToPlaylist: (() -> Unit)? = null,
    /** 编辑模式：隐藏播放/入队/悬浮钮，点卡不再触发居中/选择（major `isEditMode`）。 */
    isEditMode: Boolean = false,
    /** 编辑模式的移除钮；null = 不给移除（不画）。 */
    onRemoveTrack: (() -> Unit)? = null,
    /**
     * 焦点卡点击 = 选择。默认 true 保持歌手页/目录页既有语义；集合页按 major 传 false，
     * 焦点卡点击只重新居中，播放交给右下播放钮。
     */
    openWhenFocusedOnCardClick: Boolean = true,
    /** 当前卡就是正在播放的那首（双击不再触发播放，避免把正在播放的歌切走 / 暂停）。 */
    isCurrentPlaying: Boolean = false,
    /** 逐帧状态（由 HexCardFrame 的帧计算给出；在 draw 阶段读，不触发重组）。 */
    playOpacity: () -> Float = { 1f },
    playScale: () -> Float = { 1f },
    queueOpacity: () -> Float = { 1f },
    /** 本轮帧里播放钮 / 入队钮是否可点（major `--play-pe` / `--queue-pe`）。 */
    playVisible: Boolean = true,
    queueVisible: Boolean = true,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaHexGrid.cardRadius)
    // §7.3 文字自适应缩放：polaroid 放大整卡，fullBleed 固定盒。
    val textLength = item.name.length + item.subtitle.length + item.detail.length
    val scaleFactor = if (layout == PolaroidLayout.POLAROID) polaroidTextScaleFactor(textLength) else 1.0f
    // theme-polaroid-card：bg 95% 底、text 5% 边框（焦点卡 = hover 的 32%）、text-primary 文字。
    val cardBackground = colors.background.copy(alpha = 0.95f)
    val borderColor = when {
        isSelected || isCurrent -> colors.accent
        isFocused -> colors.primary.copy(alpha = 0.32f)
        else -> colors.primary.copy(alpha = 0.05f)
    }
    val borderWidth = when {
        isSelected -> 2.5.dp
        isCurrent -> 2.dp
        else -> FoliaHexGrid.cardBorder
    }
    val tintBrush: Brush? = when {
        isSelected -> Brush.horizontalGradient(
            0f to colors.accent.copy(alpha = 0.22f),
            0.35f to Color.Transparent,
        )
        isCurrent -> Brush.horizontalGradient(
            0f to colors.accent.copy(alpha = 0.18f),
            0.18f to Color.Transparent,
        )
        else -> null
    }
    val actions = PolaroidActions(
        isTrack = item.isTrack,
        isFocused = isFocused,
        isEditMode = isEditMode,
        onOpenArtist = onOpenArtist,
        onOpenAlbum = onOpenAlbum,
        playbackMark = playbackMark,
        onSelect = onSelect,
        onTogglePlayback = onTogglePlayback,
        onAddQueue = onAddQueue,
        onCollect = onCollect,
        onSaveToPlaylist = onSaveToPlaylist,
        onRemoveTrack = onRemoveTrack,
        playOpacity = playOpacity,
        playScale = playScale,
        queueOpacity = queueOpacity,
        playVisible = playVisible,
        queueVisible = queueVisible,
    )

    // 根尺寸 = 卡盒（墙的排布按它算）；内容按 scaleFactor / minHeight 生长时绕中心展开
    // （等价 major 卡片坐标以自己中心为 transform-origin，而不是从左上角单向长出去）。
    Box(
        modifier = modifier
            .width(cardWidth)
            .height(cardHeight)
            .wrapContentSize(Alignment.Center, unbounded = true),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(cardWidth * scaleFactor)
                .then(
                    if (layout == PolaroidLayout.POLAROID) {
                        Modifier.heightIn(min = cardHeight * scaleFactor)
                    } else {
                        Modifier.height(cardHeight * scaleFactor)
                    },
                )
                .shadow(
                    elevation = if (isFocused) FoliaHexGrid.cardFocusShadow else FoliaHexGrid.cardShadow,
                    shape = shape,
                )
                .clip(shape)
                .background(cardBackground)
                .then(if (tintBrush != null) Modifier.background(tintBrush) else Modifier)
                .border(borderWidth, borderColor, shape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    // 双击歌曲卡直接播放（对齐 major `PolaroidCard.tsx` + Bravais 墙的双击语义）：
                    // 仅 tracks 模式、非编辑态、非正在播放的同一首；卡内按钮（播放 / 入队 / 收藏 /
                    // 歌手 / 专辑）自己消费点击，不会误触到卡的双击。
                    onDoubleClick = {
                        if (shouldPlayCardOnDoubleClick(item.isTrack, isEditMode, isCurrentPlaying)) {
                            onSelect()
                        }
                    },
                    onClick = {
                        when {
                            // 编辑模式：major 点卡什么都不做（删除走右上红叉）。
                            isEditMode -> Unit
                            tapSelects -> onSelect()
                            openWhenFocusedOnCardClick && isFocused -> onSelect()
                            else -> onCenter()
                        }
                    },
                ),
        ) {
            when (layout) {
                PolaroidLayout.FULL_BLEED -> FullBleedContent(item, cache, actions)
                PolaroidLayout.POLAROID -> PolaroidContent(item, cache, actions)
            }
            if (isSelected) {
                // 勾选角标：批选时一眼看出哪几张在选中集里（描边在暗封面上不够醒目）。
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = FoliaIcons.Check,
                        contentDescription = "已选中",
                        tint = colors.onAccent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/** 卡片动作 / 逐帧状态打包，避免把十几个参数在两种布局之间来回传。 */
private class PolaroidActions(
    val isTrack: Boolean,
    val isFocused: Boolean,
    val isEditMode: Boolean,
    val onOpenArtist: (() -> Unit)?,
    val onOpenAlbum: (() -> Unit)?,
    val playbackMark: CardPlaybackMark?,
    val onSelect: () -> Unit,
    val onTogglePlayback: (() -> Unit)?,
    val onAddQueue: (() -> Unit)?,
    val onCollect: (() -> Unit)?,
    val onSaveToPlaylist: (() -> Unit)?,
    val onRemoveTrack: (() -> Unit)?,
    val playOpacity: () -> Float,
    val playScale: () -> Float,
    val queueOpacity: () -> Float,
    val playVisible: Boolean,
    val queueVisible: Boolean,
)

/** 卡内边距 p-3 = 12dp（major 两套布局都用 12）。FoliaHexGrid.cardPadding 仍是 10，旧卡值不在这里复用。 */
private val CardInset = 12.dp

/** 卡内文字色：主题 primary。 */
@Composable
private fun cardText(alpha: Float) = FoliaTheme.colors.primary.copy(alpha = alpha)

/** full-bleed 布局（major `PolaroidCard.tsx:209-292`）：封面铺满 + scrim + 底部文字 + 右下动作。 */
@Composable
private fun FullBleedContent(
    item: HexGridItemUi,
    cache: HexCoverCache,
    actions: PolaroidActions,
) {
    val colors = FoliaTheme.colors
    Box(Modifier.fillMaxSize()) {
        HexCardCover(
            albumId = item.coverAlbumId,
            coverUrl = item.coverUrl,
            cache = cache,
            fallbackColor = sampleCoverFor(item.id),
            contentDescription = item.name,
            placeholderSize = 56.dp,
            modifier = Modifier.fillMaxSize(),
        )
        // §10 满幅 scrim：亮白 / 暗黑，停靠点 26%/50%/74%/100%，alpha 0/30/74/93%。
        Box(
            Modifier
                .fillMaxSize()
                .background(fullBleedScrim(colors.isDark)),
        )
        CardEditOverlay(actions, modifier = Modifier.align(Alignment.TopEnd))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(CardInset),
        ) {
            Text(
                text = item.name,
                color = colors.primary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.35).sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotEmpty()) {
                Text(
                    text = item.subtitle,
                    color = cardText(0.70f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).then(
                        actions.onOpenArtist?.let { Modifier.foliaTap(onClick = it) } ?: Modifier,
                    ),
                )
            }
            // 底部一行：左（专辑 + 时长，font-mono 0.55）右（播放 / 入队，items-end）。
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    if (item.detail.isNotEmpty()) {
                        Text(
                            text = item.detail,
                            color = cardText(0.55f),
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = actions.onOpenAlbum?.let { Modifier.foliaTap(onClick = it) } ?: Modifier,
                        )
                    }
                    item.durationText?.let {
                        Text(
                            text = it,
                            color = cardText(0.55f),
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                        )
                    }
                }
                CardActions(actions)
            }
        }
    }
}

/** polaroid 布局（major `PolaroidCard.tsx:294-382`）：方形封面 + 左对齐标签，minHeight 随内容生长。 */
@Composable
private fun PolaroidContent(
    item: HexGridItemUi,
    cache: HexCoverCache,
    actions: PolaroidActions,
) {
    val colors = FoliaTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(CardInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(FoliaHexGrid.cardCoverRadius))
                .background(colors.coverPlaceholder),
        ) {
            HexCardCover(
                albumId = item.coverAlbumId,
                coverUrl = item.coverUrl,
                cache = cache,
                fallbackColor = sampleCoverFor(item.id),
                contentDescription = item.name,
                placeholderSize = 48.dp,
                modifier = Modifier.fillMaxSize(),
            )
            CardEditOverlay(actions, modifier = Modifier.align(Alignment.TopEnd))
        }
        // 标签区：pt-3、左对齐（major `pt-3 text-left`；不是居中）。
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            Text(
                text = item.name,
                color = cardText(0.90f),
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotEmpty()) {
                Text(
                    text = item.subtitle,
                    color = cardText(0.55f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).then(
                        actions.onOpenArtist?.let { Modifier.foliaTap(onClick = it) } ?: Modifier,
                    ),
                )
            }
            // 底部一行：专辑 / 时长在左（font-mono 0.35），动作在右（mt-auto pt-1.5）。
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    if (item.detail.isNotEmpty()) {
                        Text(
                            text = item.detail,
                            color = cardText(0.35f),
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = actions.onOpenAlbum?.let { Modifier.foliaTap(onClick = it) } ?: Modifier,
                        )
                    }
                    item.durationText?.let {
                        Text(
                            text = it,
                            color = cardText(0.35f),
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                        )
                    }
                }
                CardActions(actions)
            }
        }
    }
}

/**
 * 右上角叠加层：编辑模式只出移除钮；非编辑模式出悬浮两颗（收进速记簿 / 收藏到歌单）。
 * 触屏没有 hover：只有聚焦的那张常驻（major `[@media(hover:none)]:opacity-100`）。
 */
@Composable
private fun CardEditOverlay(actions: PolaroidActions, modifier: Modifier = Modifier) {
    if (actions.isEditMode) {
        val onRemove = actions.onRemoveTrack
        if (onRemove != null) {
            // 28dp 红圆（top-2 right-2 = 视觉 8dp 内缩）：kit 外层 44dp 触控热区，视觉居中 → 正好内缩 8dp。
            FoliaCircleIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "移除",
                onClick = onRemove,
                modifier = modifier.shadow(8.dp, CircleShape),
                size = 28.dp,
                iconSize = 14.dp,
                tint = Color.White,
                container = Color(0xFFEF4444),
            )
        }
        return
    }
    if (!actions.isFocused) return
    val onCollect = actions.onCollect
    val onSave = actions.onSaveToPlaylist
    if (onCollect == null && onSave == null) return
    Row(
        modifier = modifier.padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onCollect != null) {
            FoliaCircleIconButton(
                icon = FoliaIcons.EditNote,
                contentDescription = "收进速记簿",
                onClick = onCollect,
                size = 36.dp,
                iconSize = 15.dp,
                tint = Color.White,
                container = Color.Black.copy(alpha = 0.55f),
            )
        }
        if (onSave != null) {
            FoliaCircleIconButton(
                icon = FoliaIcons.Star,
                contentDescription = "收藏到歌单",
                onClick = onSave,
                size = 36.dp,
                iconSize = 15.dp,
                tint = Color.White,
                container = Color.Black.copy(alpha = 0.55f),
            )
        }
    }
}

/**
 * 右下角动作（major `PolaroidCardActions`）：
 * - 播放钮：tracks 模式且非编辑模式；`opacity = playOpacity`（距离 < 40 渐显）、`scale = playScale`；
 *   当前曲且宿主给了暂停/继续时画 Pause（在播）/ Play（暂停，title 继续），点击走 [PolaroidActions.onTogglePlayback]；
 * - 入队钮：`onAddQueue != null` 且非编辑模式；`opacity = queueOpacity`（lodStart..lodEnd 渐隐）。
 *
 * 两颗都是 kit 的 36dp 圆钮（44dp 触控热区）；帧值只在 graphicsLayer 的 draw lambda 里读，不触发重组。
 */
@Composable
private fun CardActions(actions: PolaroidActions) {
    if (!actions.isTrack || actions.isEditMode) return
    val colors = FoliaTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        val mark = actions.playbackMark
        val playIcon = if (mark == CardPlaybackMark.Playing) FoliaIcons.Pause else FoliaIcons.PlayArrow
        val playLabel = when (mark) {
            CardPlaybackMark.Playing -> "暂停"
            CardPlaybackMark.Paused -> "继续"
            null -> "播放"
        }
        Box(
            Modifier.graphicsLayer {
                alpha = actions.playOpacity()
                scaleX = actions.playScale()
                scaleY = actions.playScale()
            },
        ) {
            FoliaCircleIconButton(
                icon = playIcon,
                contentDescription = playLabel,
                onClick = {
                    if (mark != null && actions.onTogglePlayback != null) {
                        actions.onTogglePlayback.invoke()
                    } else {
                        actions.onSelect()
                    }
                },
                enabled = actions.playVisible,
                size = 36.dp,
                iconSize = 15.dp,
                tint = colors.primary,
                container = colors.primary.copy(alpha = 0.10f),
            )
        }
        actions.onAddQueue?.let { addQueue ->
            Box(
                Modifier.graphicsLayer {
                    alpha = actions.queueOpacity()
                },
            ) {
                FoliaCircleIconButton(
                    icon = FoliaIcons.Add,
                    contentDescription = "加入队列",
                    onClick = addQueue,
                    enabled = actions.queueVisible,
                    size = 36.dp,
                    iconSize = 15.dp,
                    tint = colors.primary,
                    container = colors.primary.copy(alpha = 0.10f),
                )
            }
        }
    }
}

/** 封面（major `PolaroidCardCover`）：位图就绪显示；未就绪显示占位底 + 唱片图标（加载中 3s 匀速旋转）。 */
@Composable
internal fun HexCardCover(
    albumId: Long,
    coverUrl: String?,
    cache: HexCoverCache,
    fallbackColor: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderSize: Dp = FoliaHexGrid.coverPlaceholderIcon,
) {
    val colors = FoliaTheme.colors
    // URL 优先：在线歌的合成 albumId 只有登记后才有效，直传 URL 更可靠。
    val useUrl = !coverUrl.isNullOrBlank()
    val bitmap = if (useUrl) cache.urlBitmaps[coverUrl] else cache.bitmaps[albumId]
    val failed = if (useUrl) cache.urlFailed.containsKey(coverUrl) else cache.failed.containsKey(albumId)
    Box(modifier.background(if (bitmap == null && failed) fallbackColor else colors.coverPlaceholder)) {
        val bmp: Bitmap? = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            val rotation: Float = if (failed) {
                0f
            } else {
                val transition = rememberInfiniteTransition(label = "hex-cover-spin")
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(durationMillis = 3000, easing = LinearEasing)),
                    label = "hex-cover-spin-angle",
                ).value
            }
            Icon(
                imageVector = FoliaIcons.Album,
                contentDescription = null,
                tint = colors.primary.copy(alpha = FoliaHexGrid.coverPlaceholderIconAlpha),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(placeholderSize)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
    }
}

/** 满幅 scrim 渐变（§10 硬编码按亮暗）。 */
private fun fullBleedScrim(isDark: Boolean): Brush {
    val base = if (isDark) Color.Black else Color.White
    val stops = FoliaHexGrid.scrimStops
    val alphas = FoliaHexGrid.scrimAlphas
    return Brush.verticalGradient(
        *Array(stops.size) { i -> stops[i] to base.copy(alpha = alphas[i]) },
    )
}
