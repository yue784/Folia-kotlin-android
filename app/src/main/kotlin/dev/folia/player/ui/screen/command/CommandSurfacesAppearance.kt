package dev.folia.player.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallSeamStyle
import dev.folia.player.ui.kit.FoliaColorPicker
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 外观类 surface：海报叠色与 Bravais 墙面。
 *
 * 两个都逐项对齐 sonnet 的 `LatticePosterTintControls` 与 `libraryWallLookSurface`：
 * 显示的是 DataStore / 墙面状态里的真值，改一下立刻落到渲染层——不是示意控件。
 * 触摸端把 sonnet 的四个独立 picker（透光 / 窗数 / 信息条样式 / 信息条方向）合成一张表，
 * 因为这些值互相约束（只有部分透明才有窗数、缝透明时预设不生效），分开选反而看不到约束。
 */

/** 海报叠色（`LatticePosterTintControls.tsx`）：开关 → 自定义色 → 取色器 → 强度。 */
@Composable
fun PosterTintSurface(
    enabled: Boolean,
    customColor: Boolean,
    color: String,
    intensity: Float,
    onEnabled: (Boolean) -> Unit,
    onCustomColor: (Boolean) -> Unit,
    onColor: (String) -> Unit,
    onIntensity: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        SurfaceSwitch("海报叠色", enabled, onEnabled)
        Text(
            "在封面下半部压一层色，让卡片与墙面同色系",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )
        if (!enabled) return@Column

        Spacer(Modifier.height(FoliaSpacing.sm))
        SurfaceDivider()
        Spacer(Modifier.height(FoliaSpacing.sm))

        SurfaceSwitch("自定义叠色", customColor, onCustomColor, enabled = enabled)
        Text(
            "关闭时跟随主题强调色",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )

        if (customColor) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("叠色颜色", color = colors.textSecondary, fontSize = FoliaType.tag, modifier = Modifier.weight(1f))
                Text(
                    color.uppercase(),
                    color = colors.primary,
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(FoliaSpacing.xs))
            // 与原版同一个取色器（FastColorPicker 的 SV 面 + 色相条）：拖动只动手柄，松手才写值。
            FoliaColorPicker(
                value = color,
                onChange = onColor,
                areaHeight = 128.dp,
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("叠色强度", color = colors.textSecondary, fontSize = FoliaType.tag, modifier = Modifier.weight(1f))
            Text(
                "${(intensity * 100).toInt()}%",
                color = colors.primary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = intensity,
            onValueChange = onIntensity,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.track,
            ),
        )
    }
}

/** Bravais 墙面（`libraryWallLookCommands.ts` + `LibraryWallPickerSurfaceView.tsx`）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WallLookSurface(
    state: LibraryWallLookState,
    onLook: (LibraryWallLook) -> Unit,
    onWindows: (Int) -> Unit,
    onSeamDirection: (LibraryWallSeamDirection) -> Unit,
    onSeamStyle: (LibraryWallSeamStyle) -> Unit,
    onSeamClear: (Boolean) -> Unit,
    onStackEdges: (Boolean) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column {
        Text("透光", color = colors.textSecondary, fontSize = FoliaType.tag)
        Spacer(Modifier.height(FoliaSpacing.xs))
        LibraryWallLook.entries.forEach { look ->
            PickerRow(
                title = look.label,
                subtitle = look.summary,
                selected = look == state.look,
                onClick = { onLook(look) },
            )
        }

        if (state.look == LibraryWallLook.PARTIAL) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(
                "每块开窗 ${state.windowsPerBlock} 扇 · ${LibraryWallLookRules.windowSharePercent(state.windowsPerBlock)}%",
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
            )
            Spacer(Modifier.height(FoliaSpacing.xs))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                (LibraryWallLookRules.MIN_WINDOWS_PER_BLOCK..LibraryWallLookRules.MAX_WINDOWS_PER_BLOCK)
                    .forEach { count ->
                        SurfaceAction(
                            label = "$count",
                            selected = count == state.windowsPerBlock,
                            onClick = { onWindows(count) },
                        )
                    }
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        SurfaceDivider()
        Spacer(Modifier.height(FoliaSpacing.sm))

        Text("信息条", color = colors.textSecondary, fontSize = FoliaType.tag)
        Spacer(Modifier.height(FoliaSpacing.xs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            LibraryWallSeamDirection.entries.forEach { direction ->
                SurfaceAction(
                    label = direction.label,
                    selected = direction == state.seamDirection,
                    onClick = { onSeamDirection(direction) },
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        SurfaceSwitch("信息条始终透明", state.seamClear, onSeamClear)
        Text(
            if (state.seamClear) "开着时下面的预设不生效（保留原值）" else "缝的实色预设",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            LibraryWallSeamStyle.entries.forEach { style ->
                SurfaceAction(
                    label = style.label,
                    selected = style == state.seamStyle && !state.seamClear,
                    enabled = !state.seamClear,
                    onClick = { onSeamStyle(style) },
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))
        SurfaceSwitch("集合叠页边", state.collectionStackEdges, onStackEdges)
        Text(
            "专辑 / 歌单 / 文件夹磁贴上多画一层页边",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
        )
    }
}

/** 一行「画着就是选项」的选择行：标题 + 说明 + 选中勾（对应 picker 里的 Button 行）。 */
@Composable
private fun PickerRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.fill.copy(alpha = 0.5f))
            .foliaTap(onClick = onClick)
            .padding(horizontal = FoliaSpacing.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = colors.primary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
            Text(subtitle, color = colors.textTertiary, fontSize = FoliaType.tag)
        }
        if (selected) {
            Icon(
                imageVector = FoliaIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun SurfaceDivider() {
    Column(Modifier.fillMaxWidth().height(1.dp).background(FoliaTheme.colors.line)) {}
}
