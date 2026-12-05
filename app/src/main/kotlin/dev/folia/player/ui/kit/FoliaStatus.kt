package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 状态点的语义色：`ok` / `warn` / `error`；[NEUTRAL] = 灰点（还没发生，或功能关着）。
 */
enum class FoliaStatusTone { NEUTRAL, OK, WARN, ERROR }

/**
 * 状态行（对应 sonnet `settings/kit/Status.tsx`）。
 *
 * 一个小圆点 + 一句话，圆点只是色调，含义由文字自己承担。
 * 尺寸照源码：`text-xs leading-[18px]`、点 `1.5×1.5`（6dp）、间距 `gap-1.5`（6dp）、
 * 点相对首行文字下沉 6dp（`mt-1.5`，让点落在 18dp 行高的视觉中线）。
 */
@Composable
fun FoliaStatus(
    text: String,
    modifier: Modifier = Modifier,
    tone: FoliaStatusTone = FoliaStatusTone.NEUTRAL,
) {
    val colors = FoliaTheme.colors
    val dot = when (tone) {
        FoliaStatusTone.OK -> colors.ok
        FoliaStatusTone.WARN -> colors.warn
        FoliaStatusTone.ERROR -> colors.error
        FoliaStatusTone.NEUTRAL -> colors.textTertiary
    }
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(dot),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}
