package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 磁贴上的装饰与标记（对齐 major `bravaisTileKinds.css` / `bravaisCollection.css` / `bravaisHome.css`）：
 * 叠页边、歌手双色调、当前描边、类型 / 序号徽标、隐藏眼睛、删除 X、选中勾。
 *
 * 这些是纯视觉层，不接指针（标记里的按钮除外）；放在 tile 内容层上用，坐标都是世界 dp（外层墙再统一缩放）。
 */

/** 集合（歌单 / 专辑 / 文件夹 / 在线歌单）：右下露出两层错开的页边（3px / 6px）+ 1px 发丝线。 */
fun Modifier.bravaisStackEdges(
    enabled: Boolean,
    background: Color,
    ink: Color,
    dimmed: Boolean,
): Modifier {
    if (!enabled) return this
    val near = lerp(background, ink, 0.34f).let { if (dimmed) lerp(Color.Black, it, 0.18f) else it }
    val far = lerp(background, ink, 0.20f).let { if (dimmed) lerp(Color.Black, it, 0.18f) else it }
    val line = lerp(background, Color.Black, 0.28f).let { if (dimmed) lerp(Color.Black, it, 0.18f) else it }
    return drawBehind {
        val nearOffset = 3.dp.toPx()
        val farOffset = 6.dp.toPx()
        val hair = 1.dp.toPx()
        // 远的一层（6px）先画，再画近的一层（3px），内容会盖住重叠部分。
        drawRect(color = far, topLeft = Offset(farOffset, farOffset), size = size)
        drawRect(
            color = line,
            topLeft = Offset(farOffset, farOffset),
            size = size,
            style = Stroke(width = hair),
        )
        drawRect(color = near, topLeft = Offset(nearOffset, nearOffset), size = size)
        drawRect(
            color = line,
            topLeft = Offset(nearOffset, nearOffset),
            size = size,
            style = Stroke(width = hair),
        )
    }
}

/**
 * 歌手磁贴的双色调人像（`bravaisTileKinds.css .bravais-tile-duo`）：
 * 灰度 → multiply 亮端 → lighten 暗端。亮端取主题强调色（major 从头像取主色，本端没有取色器，用主色兜底）。
 */
fun Modifier.bravaisPortraitDuo(enabled: Boolean, light: Color, dark: Color): Modifier {
    if (!enabled) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // 灰色做 Saturation 混合：饱和度归零 → 灰度人像。
            drawRect(color = Color(0xFF808080), blendMode = BlendMode.Saturation)
            drawRect(color = light, blendMode = BlendMode.Multiply)
            drawRect(color = dark, blendMode = BlendMode.Lighten)
        }
}

/** 正在播放的描边：2dp 主色内描边 + 1px 阴影发丝线 + inset 主色柔光（`wall.css .is-current::before`）。 */
fun Modifier.bravaisCurrentStroke(enabled: Boolean, accent: Color): Modifier {
    if (!enabled) return this
    return drawWithContent {
        drawContent()
        val stroke = 2.dp.toPx()
        val hair = 1.dp.toPx()
        val glow = accent.copy(alpha = 0.46f)
        // 内发光：中心透明、四周主色，模拟 inset 0 0 15px -7px。
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, glow),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = maxOf(size.width, size.height) * 0.62f,
            ),
        )
        // 1px 阴影发丝线（在描边里侧）。
        drawRect(
            color = Color.Black.copy(alpha = 0.52f),
            topLeft = Offset(stroke, stroke),
            size = Size(size.width - stroke * 2f, size.height - stroke * 2f),
            style = Stroke(width = hair),
        )
        // 2dp 主色描边。
        drawRect(
            color = accent,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(width = stroke),
        )
    }
}

/**
 * 列表悬停联动环（major `bravaisCollection.css` `.is-linked:not(.is-focused)` 的 box-shadow 三层）：
 * 内 1px 深、4px 主色、外 1px 深，向外扩出磁贴边界。
 * 夜间深 = 黑 62% / 38%；日光深 = 白 78% / 45%；中间 4px 用当前主题 primary。
 */
fun Modifier.bravaisLinkedRing(
    enabled: Boolean,
    isDaylight: Boolean,
    primary: Color,
): Modifier {
    if (!enabled) return this
    val innerDark = if (isDaylight) Color.White.copy(alpha = 0.78f) else Color.Black.copy(alpha = 0.62f)
    val outerDark = if (isDaylight) Color.White.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.38f)
    return drawWithContent {
        drawContent()
        val px = 1.dp.toPx()
        val w = size.width
        val h = size.height
        // 1px..4px 主色（3px 宽，中心线在 2.5px）
        drawRect(
            color = primary,
            topLeft = Offset(2.5f * px, 2.5f * px),
            size = Size(w - 5f * px, h - 5f * px),
            style = Stroke(width = 3f * px),
        )
        // 0..1px 内深描边
        drawRect(
            color = innerDark,
            topLeft = Offset(0.5f * px, 0.5f * px),
            size = Size(w - px, h - px),
            style = Stroke(width = px),
        )
        // 4..5px 外深描边
        drawRect(
            color = outerDark,
            topLeft = Offset(4.5f * px, 4.5f * px),
            size = Size(w - 9f * px, h - 9f * px),
            style = Stroke(width = px),
        )
    }
}

/** 左上角的类型 / 序号徽标（`wall.css .lattice-poster-badge`；`special` 换成强调色底）。 */
@Composable
fun BravaisTileBadge(
    card: BravaisCardUi,
    current: Boolean,
    alpha: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val textColor = when {
        card.special -> colors.background
        current -> colors.accent
        else -> Color.White
    }
    val background = when {
        card.special -> colors.accent
        current -> Color.Black.copy(alpha = 0.78f)
        else -> Color.Black.copy(alpha = 0.62f)
    }
    Box(
        modifier = modifier
            .padding(start = 14.dp, top = 14.dp)
            .alpha(alpha)
            .clip(RoundedCornerShape(2.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(
            text = card.tag,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.32.sp,
        )
    }
}

/**
 * 右上角标记：眼睛（管理隐藏视图，34dp 圆）、删除模式 X（34dp 圆）、批量选中勾（26dp 圆）。
 * 位置 `top/right: 10dp`（`bravaisHome.css .bravais-tile-eye` / `bravaisCollection.css .bravais-tile-remove`）。
 */
@Composable
fun BravaisTileMarks(
    card: BravaisCardUi,
    showEye: Boolean,
    onToggleHidden: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Box(modifier = modifier, contentAlignment = Alignment.TopEnd) {
        if (card.selected) {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, end = 10.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Check,
                    contentDescription = "已选中",
                    tint = colors.background,
                    modifier = Modifier.size(15.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(top = 10.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (card.hideable && showEye) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .foliaTap(onClick = onToggleHidden),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (card.hidden) FoliaIcons.EyeOff else Lucide.Eye,
                            contentDescription = if (card.hidden) "取消隐藏" else "隐藏",
                            tint = if (card.hidden) colors.accent else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (card.removable) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .foliaTap(onClick = onRemove),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FoliaIcons.Close,
                            contentDescription = "移出",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}
