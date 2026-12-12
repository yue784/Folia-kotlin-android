package dev.folia.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime

/**
 * 底部播放胶囊（对应 sonnet `compact/CompactCapsuleViews.tsx` 的 `CompactCollapsedView`）。
 *
 * 结构逐项照 sonnet（`h-14`、`px-2`、`gap-2`）：
 *
 * ```
 * [ 00:11  ──────●────────  04:57 ]  (播放键 40)  │  (挂件位 40)
 * ```
 *
 * 与旧实现的差别（这次重构的点）：
 * - 胶囊 48 → **56**（`h-14`），播放键从「悬在右端外侧的 56」改成**胶囊内的 40**（`h-10 w-10`），
 *   与 sonnet 收起档一致；
 * - 进度条按 sonnet 的 default 档：轨道 **6dp**、拇指 **12dp**（旧的是 2/8）；
 * - 右端多一个 40dp 挂件位（[trailing]），前面一条 24dp 发丝分隔线 —— 对应 sonnet 的
 *   `hasCompanion` 分支，墙面工具按钮就站在这里。
 *
 * 时间用等宽字体（sonnet `font-mono`），圆点是白色还是透明由主题决定。
 */
@Composable
fun FloatingPlayerControls(
    track: Track?,
    snapshot: PlaybackSnapshot,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    /** 右端 40dp 挂件位（墙面工具按钮）；null 时整格与分隔线都不占位。 */
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == PlaybackStatus.PLAYING
    val durationMs = snapshot.durationMs
    val pillShape = RoundedCornerShape(percent = 50)
    val glassColor = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }
    val edgeColor = if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight
    val playContainer = if (colors.isDark) Color.White else colors.primary
    val playTint = if (colors.isDark) Color.Black else colors.background

    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val shownPositionMs = scrubFraction?.let { (it * durationMs).toLong() } ?: snapshot.positionMs

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(PILL_HEIGHT)
            .shadow(
                elevation = CAPSULE_ELEVATION,
                shape = pillShape,
                ambientColor = Color.Black.copy(alpha = 0.22f),
                spotColor = Color.Black.copy(alpha = 0.22f),
            )
            .clip(pillShape)
            .background(glassColor)
            .border(1.dp, edgeColor, pillShape)
            .foliaTap(onClick = onOpenPlayer)
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 已播时间：`text-[10px] font-mono w-8 text-right`。
        Text(
            text = formatTime(shownPositionMs),
            color = colors.textSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(TimeWidth),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
        FoliaProgressBar(
            progress = snapshot.progress,
            onSeekFraction = { fraction ->
                if (durationMs > 0) onSeek((fraction * durationMs).toLong())
            },
            onScrubFraction = { scrubFraction = it },
            enabled = durationMs > 0,
            trackHeight = 6.dp,
            thumbDiameter = 12.dp,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        Text(
            text = formatTime(durationMs),
            color = colors.textSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(TimeWidth),
        )

        // 播放键：`h-10 w-10 rounded-full`，图标 17（展开态才是 20）。
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(PLAY_BUTTON)
                .shadow(6.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(if (track != null) playContainer else playContainer.copy(alpha = 0.5f))
                .foliaTap(enabled = track != null, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (playing) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = playTint,
                modifier = Modifier.size(17.dp),
            )
        }

        if (trailing != null) {
            // 分隔线 `h-6 w-px bg-current opacity-15`，再留 40dp 给挂件。
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .width(1.dp)
                    .height(24.dp)
                    .background(colors.primary.copy(alpha = 0.15f)),
            )
            Box(
                modifier = Modifier.size(WIDGET_ROOM),
                contentAlignment = Alignment.Center,
            ) { trailing() }
        }
    }
}

/** `h-14` = 56px。 */
private val PILL_HEIGHT = 56.dp

/** `h-10 w-10` = 40px。 */
private val PLAY_BUTTON = 40.dp

/** 挂件位 `w-10` = 40px。 */
private val WIDGET_ROOM = 40.dp

/** `w-8` = 32px：时间两侧各占 32，进度条才有对齐的起终。 */
private val TimeWidth = 32.dp

/** 投影 `0 25px 50px -12px rgba(0,0,0,.25)`（capsuleGlass.ts:17）。 */
private val CAPSULE_ELEVATION = 18.dp
