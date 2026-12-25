package dev.folia.player.ui.kit

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 紧凑加载指示（对应 major 网格页里到处出现的 `<Loader2 className="animate-spin" />`）。
 *
 * 不在各屏用 Canvas 画旋转弧：统一走 Material3 的 [CircularProgressIndicator]，
 * 只在尺寸、线宽、颜色上对齐 major 的小号 loader（16/20/28）。
 */
@Composable
fun FoliaSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    strokeWidth: Dp = 2.dp,
    color: Color? = null,
) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        color = color ?: FoliaTheme.colors.primary.copy(alpha = 0.6f),
        strokeWidth = strokeWidth,
    )
}
