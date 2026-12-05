package dev.folia.player.ui.kit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 通用滑杆（对应 sonnet settings kit 的 `Slider.tsx`）。
 *
 * 直接用 Material3 Slider 换色，不自己画轨道与拇指——自绘滑杆的触摸/无障碍/边缘回弹
 * 都要重做一遍，且容易出现「拖到端点跳一下」的 bug（契约 A3/B4 的同类问题）。
 *
 * 取色照 `Slider.tsx:26,32`：**填充轨道与拇指都用 `--st-accent`**（不是 `--text-primary`）。
 * 默认深色主题下两者都是白（无感）；自定义主题（如粉色）时滑杆必须跟随 accent。
 */
@Composable
fun FoliaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = colors.accent,
            activeTrackColor = colors.accent,
            inactiveTrackColor = colors.track,
            activeTickColor = colors.onAccent.copy(alpha = 0.4f),
            inactiveTickColor = colors.textTertiary,
        ),
    )
}
