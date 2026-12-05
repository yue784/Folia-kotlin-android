package dev.folia.player.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.LibrarySuiteId
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * 命令面板的实时预览面板（契约 11 §1.4 的 surface）。
 *
 * 每个 surface 只显示**真实存在**的值并就地改：没有"示意"控件，也没有点了不改状态的装饰。
 * 视觉沿用设置行的节奏（左标题右控件 / 滑块下跟一行数值），与面板玻璃底同一套色。
 */
@Composable
fun VolumeSurface(volume: Float, onChange: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("输出音量", color = FoliaTheme.colors.primary, fontSize = FoliaType.row, modifier = Modifier.weight(1f))
            Text(
                "${(volume * 100).toInt()}%",
                color = FoliaTheme.colors.textSecondary,
                fontSize = FoliaType.row,
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = volume,
            onValueChange = onChange,
            colors = SliderDefaults.colors(
                thumbColor = FoliaTheme.colors.accent,
                activeTrackColor = FoliaTheme.colors.accent,
                inactiveTrackColor = FoliaTheme.colors.track,
            ),
        )
    }
}

@Composable
fun QueueSurface(
    tracks: List<Track>,
    currentTrackId: String?,
    onPlayAt: (Int) -> Unit,
    onShuffle: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${tracks.size} 首",
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            SurfaceAction("打乱", onClick = onShuffle)
            Spacer(Modifier.size(FoliaSpacing.xs))
            SurfaceAction("清空", onClick = onClear)
        }
        Spacer(Modifier.height(FoliaSpacing.sm))
        if (tracks.isEmpty()) {
            Text("队列是空的", color = colors.textTertiary, fontSize = FoliaType.tag)
            return@Column
        }
        tracks.take(5).forEachIndexed { index, track ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .foliaTap { onPlayAt(index) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    track.title,
                    color = if (track.id == currentTrackId) colors.accent else colors.primary,
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(track.artist, color = colors.textTertiary, fontSize = FoliaType.tag, maxLines = 1)
            }
        }
        if (tracks.size > 5) {
            Text(
                "还有 ${tracks.size - 5} 首…",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun SleepTimerSurface(deadline: Long?, onStart: (Int) -> Unit, onCancel: () -> Unit) {
    val colors = FoliaTheme.colors
    var remaining by remember(deadline) { mutableLongStateOf(deadline?.minus(System.currentTimeMillis()) ?: 0L) }
    LaunchedEffect(deadline) {
        while (deadline != null && remaining > 0) {
            delay(1_000)
            remaining = deadline - System.currentTimeMillis()
        }
    }
    Column {
        Text(
            if (deadline == null) "未开启" else "剩余 " + formatRemaining(remaining),
            color = colors.primary,
            fontSize = FoliaType.row,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            listOf(15, 30, 45, 60).forEach { minutes ->
                SurfaceAction("$minutes 分", onClick = { onStart(minutes) })
            }
        }
        Spacer(Modifier.height(FoliaSpacing.xs))
        SurfaceAction(if (deadline == null) "关闭（已关闭）" else "关闭定时", onClick = onCancel)
    }
}

@Composable
fun GridLookSurface(
    minScale: Float,
    minOpacity: Float,
    fullBleed: Boolean,
    squareCards: Boolean,
    onMinScale: (Float) -> Unit,
    onMinOpacity: (Float) -> Unit,
    onFullBleed: (Boolean) -> Unit,
    onSquareCards: (Boolean) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        SurfaceSwitch("全出血封面", fullBleed, onFullBleed)
        SurfaceSwitch("方形卡片", squareCards, onSquareCards, enabled = fullBleed)
        Spacer(Modifier.height(FoliaSpacing.xs))
        Text("卡片最小缩放 ${(minScale * 100).toInt()}%", color = colors.textSecondary, fontSize = FoliaType.tag)
        Slider(
            value = minScale,
            onValueChange = onMinScale,
            valueRange = 0.2f..1.1f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.track,
            ),
        )
        Text("卡片最小透明度 ${(minOpacity * 100).toInt()}%", color = colors.textSecondary, fontSize = FoliaType.tag)
        Slider(
            value = minOpacity,
            onValueChange = onMinOpacity,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.track,
            ),
        )
    }
}

@Composable
fun SuiteSurface(
    suite: LibrarySuiteId,
    onSuite: (LibrarySuiteId) -> Unit,
    /** 本构建可用的套件（读 `options` 而不是 `entries`：将来若有构建期裁剪，按钮不会画了却点不动）。 */
    options: List<LibrarySuiteId>,
    themeLabel: String,
    onThemeSystem: () -> Unit,
    onThemeDark: () -> Unit,
    onThemeLight: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        Text("资料库外观", color = colors.textSecondary, fontSize = FoliaType.tag)
        Spacer(Modifier.height(FoliaSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            options.forEach { id ->
                SurfaceAction(id.label, selected = id == suite, onClick = { onSuite(id) })
            }
        }
        Spacer(Modifier.height(FoliaSpacing.sm))
        Text("主题（当前 $themeLabel）", color = colors.textSecondary, fontSize = FoliaType.tag)
        Spacer(Modifier.height(FoliaSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            SurfaceAction("跟随系统", onClick = onThemeSystem)
            SurfaceAction("深色", onClick = onThemeDark)
            SurfaceAction("浅色", onClick = onThemeLight)
        }
    }
}

@Composable
fun MotionSurface(
    staticMode: Boolean,
    reduceMicro: Boolean,
    reduceLattice: Boolean,
    reduceOverlay: Boolean,
    onSet: (String, Boolean) -> Unit,
) {
    Column {
        SurfaceSwitch("静态模式", staticMode, onChange = { onSet("enable_static_mode", it) })
        SurfaceSwitch("降低控件微动效", reduceMicro, onChange = { onSet("reduce_motion_ui_micro_motion", it) })
        SurfaceSwitch("降低拼贴动态", reduceLattice, onChange = { onSet("reduce_motion_lattice", it) })
        SurfaceSwitch("降低转场动画", reduceOverlay, onChange = { onSet("reduce_motion_transition_overlay", it) })
    }
}

@Composable
fun SearchSurface(
    onSubmit: (String) -> Unit,
) {
    val colors = FoliaTheme.colors
    var text by remember { mutableStateOf("") }
    Column {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = colors.primary, fontSize = FoliaType.rowEmphasis),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.accent),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.fill)
                .padding(horizontal = FoliaSpacing.md, vertical = 10.dp),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        SurfaceAction("搜索「${text.ifBlank { "…" }}」", selected = true, onClick = {
            if (text.isNotBlank()) onSubmit(text)
        })
    }
}

@Composable
internal fun SurfaceSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = FoliaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (enabled) colors.primary else colors.textTertiary,
            fontSize = FoliaType.row,
            modifier = Modifier.weight(1f),
        )
        FoliaToggle(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
internal fun SurfaceAction(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Text(
        text = label,
        color = when {
            !enabled -> colors.textTertiary.copy(alpha = 0.5f)
            selected -> colors.onAccent
            else -> colors.textSecondary
        },
        fontSize = FoliaType.tag,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected && enabled) colors.accent else colors.fill)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

private fun formatRemaining(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(safe)
    val seconds = TimeUnit.MILLISECONDS.toSeconds(safe) % 60
    return "%d:%02d".format(minutes, seconds)
}
