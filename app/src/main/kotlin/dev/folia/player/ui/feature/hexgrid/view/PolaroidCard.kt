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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 卡片数据模型（契约 10 号 §7.1 GridItem 的 Kotlin 等价，§13.2 D2 处置）：
 * **feature 自有的不可变 UI 模型**，不依赖 state 层类型；screen 层负责映射。
 */
data class HexGridItemUi(
    val id: String,
    val name: String,
    /** 描述 / 艺术家行（text-[10px] opacity-55）。 */
    val subtitle: String = "",
    /** 专辑名行（text-[9px] font-mono opacity-35，tracks 模式）。 */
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
    /** polaroid：圆角边框卡 + 上方方形封面 + 下方文字区，文字超长时整卡放大（§7.3）。 */
    POLAROID,

    /** fullBleed：封面铺满整卡，文字压在渐变 scrim 上，固定盒尺寸。 */
    FULL_BLEED,
}

/** 文字自适应缩放（§7.3，polaroid 独有；fullBleed 恒 1.0）。 */
internal fun polaroidTextScaleFactor(textLength: Int): Float = when {
    textLength > FoliaHexGrid.textScaleLong -> 1.18f
    textLength > FoliaHexGrid.textScaleMid -> 1.12f
    textLength > FoliaHexGrid.textScaleShort -> 1.06f
    else -> 1.0f
}

/**
 * PolaroidCard（契约 §7）：
 * 点击路由优先级（§7.5）：焦点卡点击 = 选择（播放/打开），非焦点卡点击 = 居中；
 * 双击封面（tracks）= 选择。交互由调用方以 [onCenter]/[onSelect] 注入。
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
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaHexGrid.cardRadius)
    // §7.3 文字自适应缩放：polaroid 放大整卡，fullBleed 固定盒。
    val textLength = item.name.length + item.subtitle.length + item.detail.length
    val scaleFactor = if (layout == PolaroidLayout.POLAROID) polaroidTextScaleFactor(textLength) else 1.0f

    Box(
        modifier = modifier
            .width(cardWidth * scaleFactor)
            .height(cardHeight * scaleFactor)
            .shadow(
                elevation = if (isFocused) FoliaHexGrid.cardFocusShadow else FoliaHexGrid.cardShadow,
                shape = shape,
            )
            .clip(shape)
            .border(
                width = when {
                    isSelected -> 2.5.dp
                    isCurrent -> 2.dp
                    else -> FoliaHexGrid.cardBorder
                },
                color = when {
                    isSelected -> colors.accent
                    isCurrent -> colors.accent
                    else -> colors.line2
                },
                shape = shape,
            )
            .background(
                if (isSelected) {
                    Brush.horizontalGradient(
                        0f to colors.accent.copy(alpha = 0.22f),
                        0.35f to Color.Transparent,
                    )
                } else if (isCurrent) {
                    Brush.horizontalGradient(
                        0f to colors.accent.copy(alpha = 0.18f),
                        0.18f to Color.Transparent,
                    )
                } else {
                    Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                },
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (tapSelects || isFocused) onSelect() else onCenter() },
                onDoubleClick = { if (item.isTrack) onSelect() },
            ),
    ) {
        when (layout) {
            PolaroidLayout.FULL_BLEED -> FullBleedContent(item, cache, onSelect, onOpenArtist, onOpenAlbum)
            PolaroidLayout.POLAROID -> PolaroidContent(item, cardWidth, cache, onOpenArtist, onOpenAlbum)
        }
        if (isSelected) {
            // 勾选角标：批选时一眼看出哪几张在选中集里（描边在暗封面上不够醒目）。
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(FoliaHexGrid.cardPadding / 2)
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

/** fullBleed 布局（§7.2 B）：封面铺满 + 渐变 scrim + 底部文字 + 播放钮（固定盒尺寸由外层保证）。 */
@Composable
private fun FullBleedContent(
    item: HexGridItemUi,
    cache: HexCoverCache,
    onSelect: () -> Unit,
    onOpenArtist: (() -> Unit)?,
    onOpenAlbum: (() -> Unit)?,
) {
    val colors = FoliaTheme.colors
    Box(Modifier.fillMaxSize()) {
        HexCardCover(
            albumId = item.coverAlbumId,
            coverUrl = item.coverUrl,
            cache = cache,
            fallbackColor = sampleCoverFor(item.id),
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
        )
        // §10 满幅 scrim：亮白 / 暗黑，停靠点 26%/50%/74%/100%，alpha 0/30/74/93%。
        Box(
            Modifier
                .fillMaxSize()
                .background(fullBleedScrim(colors.isDark)),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(FoliaHexGrid.cardPadding),
        ) {
            Text(
                text = item.name,
                color = colors.primary,
                fontSize = FoliaHexGrid.cardTitleSize,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotEmpty()) {
                Text(
                    text = item.subtitle,
                    color = colors.primary.copy(alpha = FoliaHexGrid.cardMetaAlpha),
                    fontSize = FoliaHexGrid.cardMetaSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = onOpenArtist?.let { Modifier.foliaClickable(onClick = it) } ?: Modifier,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.detail.isNotEmpty()) {
                    Text(
                        text = item.detail,
                        color = colors.primary.copy(alpha = FoliaHexGrid.cardDetailAlpha),
                        fontSize = FoliaHexGrid.cardMonoSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .then(onOpenAlbum?.let { Modifier.foliaClickable(onClick = it) } ?: Modifier),
                    )
                }
                item.durationText?.let {
                    Spacer(Modifier.width(FoliaSpacing.sm))
                    Text(
                        text = it,
                        color = colors.primary.copy(alpha = FoliaHexGrid.cardDetailAlpha),
                        fontSize = FoliaHexGrid.cardMonoSize,
                    )
                }
            }
        }
        // 播放键（§7.4：w-9 h-9 圆，仅 tracks 模式；playOpacity 由帧驱动，此处恒可见足够）。
        if (item.isTrack) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(FoliaHexGrid.cardPadding)
                    .size(FoliaHexGrid.cardActionButton)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.15f))
                    .combinedClickableCompat(onClick = onSelect),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.PlayArrow,
                    contentDescription = "播放",
                    tint = colors.primary,
                    modifier = Modifier.size(FoliaHexGrid.cardActionButton / 2),
                )
            }
        }
    }
}

/** polaroid 布局（§7.2 A）：方形封面 + 文字区。 */
@Composable
private fun PolaroidContent(
    item: HexGridItemUi,
    cardWidth: Dp,
    cache: HexCoverCache,
    onOpenArtist: (() -> Unit)?,
    onOpenAlbum: (() -> Unit)?,
) {
    val colors = FoliaTheme.colors
    Column(
        Modifier
            .fillMaxSize()
            .padding(FoliaHexGrid.cardPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HexCardCover(
            albumId = item.coverAlbumId,
            coverUrl = item.coverUrl,
            cache = cache,
            fallbackColor = sampleCoverFor(item.id),
            contentDescription = item.name,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(FoliaHexGrid.cardCoverRadius)),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = item.name,
                color = colors.primary,
                fontSize = FoliaHexGrid.cardTitleSize,
                fontWeight = FontWeight.Bold,
                maxLines = FoliaHexGrid.cardTitleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotEmpty()) {
                Text(
                    text = item.subtitle,
                    color = colors.primary.copy(alpha = FoliaHexGrid.cardMetaAlpha),
                    fontSize = FoliaHexGrid.cardMetaSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = onOpenArtist?.let { Modifier.foliaClickable(onClick = it) } ?: Modifier,
                )
            }
            if (item.detail.isNotEmpty()) {
                Text(
                    text = item.detail,
                    color = colors.primary.copy(alpha = FoliaHexGrid.cardDetailAlpha),
                    fontSize = FoliaHexGrid.cardMonoSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = onOpenAlbum?.let { Modifier.foliaClickable(onClick = it) } ?: Modifier,
                )
            }
        }
    }
}

/** 封面（§7.4）：位图就绪显示；未就绪显示占位底 + 唱片图标（加载中 3s 匀速旋转）。 */
@Composable
internal fun HexCardCover(
    albumId: Long,
    coverUrl: String?,
    cache: HexCoverCache,
    fallbackColor: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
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
                    .size(FoliaHexGrid.coverPlaceholderIcon)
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

/** 播放钮等小圆钮的无涟漪点击（卡面自身已有点击语义，避免双重涟漪）。 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier =
    this.combinedClickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick,
    )
