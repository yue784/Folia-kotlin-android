package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.feature.hexgrid.state.HexCoverCache
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 歌手页的两张「非相纸」卡（对应 major `ArtistGridView.tsx` 的 index 0 / index 1 与
 * `ArtistPicture.tsx`）：
 *
 * - [ArtistAvatarCard]：圆形封面，4dp 白色 10% 描边 + 大投影，没有任何文字；
 * - [ArtistBioCard]：编辑部风格的简介卡（`rounded-3xl p-6`，名称 30sp 特粗、别名、天蓝短线、
 *   正文、底部统计）。
 *
 * 两张卡的点击语义与相纸卡一致：焦点卡点击 = 选择（展开全文 / 进下一层），
 * 非焦点卡点击 = 把它居中。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArtistAvatarCard(
    item: HexGridItemUi,
    size: Dp,
    cache: HexCoverCache,
    isFocused: Boolean,
    onCenter: () -> Unit,
    onSelect: () -> Unit,
) {
    val colors = FoliaTheme.colors
    // `backgroundColor: color-mix(in srgb, var(--bg-color) 20%, transparent)`：没有封面时露出的底色。
    val placeholder = colors.background.copy(alpha = 0.20f)
    Box(
        modifier = Modifier
            .size(size)
            .shadow(if (isFocused) 28.dp else 22.dp, CircleShape)
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            .background(placeholder)
            .combinedClickable(
                interactionSource = MutableInteractionSource(),
                indication = null,
                onClick = { if (isFocused) onSelect() else onCenter() },
            ),
    ) {
        HexCardCover(
            albumId = item.coverAlbumId,
            coverUrl = item.coverUrl,
            cache = cache,
            fallbackColor = placeholder,
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArtistBioCard(
    item: HexGridItemUi,
    width: Dp,
    height: Dp,
    isFocused: Boolean,
    onCenter: () -> Unit,
    onSelect: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(24.dp)
    // 亮：`bg-white/60 border-white/30`；暗：`bg-zinc-900/60 border-white/10`。
    val cardBg = colors.card.copy(alpha = 0.60f)
    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.30f)
    val divider = colors.primary.copy(alpha = 0.08f)

    Column(
        modifier = Modifier
            .width(width)
            .height(height)
            .shadow(if (isFocused) 28.dp else 22.dp, shape)
            .clip(shape)
            .background(cardBg)
            .border(1.dp, hairline, shape)
            .combinedClickable(
                interactionSource = MutableInteractionSource(),
                indication = null,
                onClick = { if (isFocused) onSelect() else onCenter() },
            )
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // `text-3xl font-extrabold tracking-tight truncate`
            Text(
                text = item.name,
                color = colors.primary,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.subtitle,
                    color = colors.primary.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            // 天蓝短线（`w-12 h-0.5 bg-sky-400 opacity-60`）：简介卡的唯一强调色，固定不随主题走。
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .size(width = 48.dp, height = 2.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color(0xFF38BDF8).copy(alpha = 0.60f)),
            )
        }

        // `flex-1 overflow-hidden` 的正文：`text-xs opacity-65 leading-relaxed whitespace-pre-wrap`。
        Text(
            text = item.longText.ifBlank { "这位歌手还没有留下简介。" },
            color = colors.primary.copy(alpha = 0.65f),
            fontSize = 12.sp,
            lineHeight = 18.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp)
                .fillMaxWidth(),
        )

        // 底部统计（`border-t border-white/5 pt-3`、`text-[10px] opacity-40 font-semibold`）。
        if (item.footnote.isNotBlank()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(divider),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.footnote,
                        color = colors.primary.copy(alpha = 0.40f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
