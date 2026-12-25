package dev.folia.player.ui.status

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlin.math.max

/**
 * 全局状态提示宿主（major `AppDialogs` 里挂的 `.status-toast-stack` + `StatusToast`）。
 *
 * 位置右上角（`right-4 md:right-8 top-[56px]` 的安卓等价：安全区下方 56dp、右 16/32dp，
 * 横屏还让出挖孔），最新一条在最上面；每条宽 360dp、窄屏不超屏宽减两侧留白。
 * 容器本身不挂任何可点击 / 输入节点：没点到提示卡片的地方，指针照常落到下面页面。
 * 文案与配色对齐 major `statusToast.css`：夜间 16 号圆角玻璃 `#18181b`、日光白；图标 tile 40dp
 * （夜间圆角 11）+ 半径 2 的计时进度环（从顶部逆时针收干）。
 */
@Composable
fun StatusToastHost(modifier: Modifier = Modifier) {
    val toastList = StatusMessages.toasts
    if (toastList.isEmpty()) return
    val colors = FoliaTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val cutoutTop = with(density) { WindowInsets.displayCutout.getTop(density).toDp() }
    val cutoutRight = with(density) {
        WindowInsets.displayCutout.getRight(density, layoutDirection).toDp()
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val edgePad = if (maxWidth >= 768.dp) 32.dp else 16.dp
        // 安全区（状态栏 / 挖孔）下方再让 56dp：落在顶部 Chrome（返回键 40 + 14）之下；
        // 横屏无状态栏时只让挖孔那一段。
        val topPad = max(statusTop.value, cutoutTop.value) + 56f
        val toastWidth = minOf(360.dp, (maxWidth - edgePad * 2).coerceAtLeast(120.dp))
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(
                    top = topPad.dp,
                    end = edgePad + cutoutRight,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            toastList.forEach { entry ->
                key(entry.key) {
                    StatusToast(
                        entry = entry,
                        width = toastWidth,
                        colors = colors,
                        reducedMotion = reducedMotion,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusToast(
    entry: StatusToastEntry,
    width: androidx.compose.ui.unit.Dp,
    colors: dev.folia.player.ui.theme.FoliaColors,
    reducedMotion: Boolean,
) {
    val message = entry.message
    val daylight = !colors.isDark
    val ink = if (daylight) Color(0xFF18181B) else Color(0xFFF4F4F5)
    val accent = colors.accent
    val base = if (daylight) Color.White else Color(0xFF18181B)
    val glass = if (daylight) {
        // CSS: color-mix(in srgb, color-mix(in srgb, #fff 55%, #fff) 94%, transparent)
        Color.White.copy(alpha = 0.94f)
    } else {
        lerp(base, ink, 0.10f).copy(alpha = 0.94f)
    }
    val edge = accent.copy(alpha = if (daylight) 0.30f else 0.34f)
    val subInk = ink.copy(alpha = 0.62f)
    val hair = ink.copy(alpha = 0.12f)
    val closeInk = ink.copy(alpha = 0.45f)
    val tone = when (message.type) {
        StatusMessageType.INFO -> if (daylight) lerp(accent, Color(0xFF18181B), 0.18f) else accent
        StatusMessageType.SUCCESS -> if (daylight) Color(0xFF16A34A) else Color(0xFF4ADE80)
        StatusMessageType.ERROR -> if (daylight) Color(0xFFDC2626) else Color(0xFFF87171)
        StatusMessageType.LOADING -> ink.copy(alpha = if (daylight) 0.72f else 0.78f)
    }
    val shape = RoundedCornerShape(16.dp)

    // 计时 / 进度环：条目的 durationMs 走完就关掉它；鼠标悬停时暂停（与 major hover/focus 暂停一致）。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val paused by rememberUpdatedState(hovered)
    var progress by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(entry.key, entry.revision) {
        progress = 1f
        val duration = message.durationMs.coerceAtLeast(1)
        var remainingMs = duration.toFloat()
        var last = withFrameNanos { it }
        while (remainingMs > 0f) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1_000_000f
            last = now
            if (!paused) {
                remainingMs = (remainingMs - dt).coerceAtLeast(0f)
                if (!reducedMotion) progress = remainingMs / duration
            }
        }
        StatusMessages.dismiss(entry.key)
    }

    Box(
        modifier = Modifier
            .width(width)
            .shadow(
                elevation = 14.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (daylight) 0.24f else 0.55f),
                spotColor = Color.Black.copy(alpha = if (daylight) 0.16f else 0.40f),
            )
            .clip(shape)
            .background(glass)
            .border(1.dp, edge, shape)
            .hoverable(interaction)
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 图标 tile 40dp、圆角 11、tone 18% 底；外扩 4dp 的计时环。
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val ringPx = 4.dp.toPx()
                    val strokePx = 2.dp.toPx()
                    val inset = -ringPx + strokePx / 2f
                    val ringSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)
                    // 轨道（hair）
                    drawArc(
                        color = hair,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = ringSize,
                        style = Stroke(width = strokePx),
                    )
                    // 进度：从顶部逆时针收干（dashoffset 0→100 的等价画法）
                    drawArc(
                        color = tone,
                        startAngle = -90f,
                        sweepAngle = -360f * progress.coerceIn(0f, 1f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = ringSize,
                        style = Stroke(width = strokePx),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(tone.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = when (message.type) {
                        StatusMessageType.INFO -> FoliaIcons.AutoAwesome
                        StatusMessageType.SUCCESS -> FoliaIcons.Check
                        StatusMessageType.ERROR -> FoliaIcons.AlertCircle
                        StatusMessageType.LOADING -> FoliaIcons.Refresh
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tone,
                        modifier = Modifier.size(
                            when (message.type) {
                                StatusMessageType.SUCCESS -> 19.dp
                                else -> 18.dp
                            },
                        ),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message.text,
                        color = ink,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .foliaTap { StatusMessages.dismiss(entry.key) }
                            .semantics {
                                role = Role.Button
                                contentDescription = "关闭提示"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FoliaIcons.Close,
                            contentDescription = null,
                            tint = closeInk,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                val subtitle = message.subtitle
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = subInk,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
