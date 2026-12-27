package dev.folia.player.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaTheme

/** 手机端最小触控热区：视觉尺寸可以更小，但手指按到的范围不小于这个值。 */
private val MIN_TOUCH_TARGET = 44.dp

/**
 * 通用图标按钮（无业务语义）：圆角方形 / 圆形两种形态，图标 + 内容描述 + 可选底色。
 * 按下态由 [foliaClickable] 统一提供；禁用态降透明度。
 *
 * **触控热区**：原版是桌面鼠标环境（28–32px 的钮，指针精度高，没问题）；手机上同样的
 * 尺寸会明显按不准。这里把「视觉尺寸」与「触控热区」拆开——画出来的底板仍是 [size]，
 * 但外层占位保底 [MIN_TOUCH_TARGET]（44dp），手指落在图标周围也算命中，排版观感不变。
 */
@Composable
fun FoliaIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = FoliaSize.iconButton,
    iconSize: Dp = FoliaSize.iconButton / 2,
    tint: Color? = null,
    container: Color = Color.Transparent,
    /** 可选描边（如贡献者页的白色 1/4 细边圆钮）。 */
    border: BorderStroke? = null,
    circular: Boolean = false,
    /** 圆角方形按钮的圆角；null 时沿用旧行为（胶囊 / 圆形）。 */
    corner: Dp? = null,
    /**
     * 是否保证外层触控热区不小于 44dp。桌面稿里 30–40dp 的缝内按钮需要精确排版时传 false
     * （与 major 的 `bravais-seam-icon` 同尺寸），其它可点控件保持 true。
     */
    minTouchTarget: Boolean = true,
) {
    val alpha = if (enabled) 1f else 0.40f
    val resolvedTint = tint ?: FoliaTheme.colors.primary
    val touchSize = if (minTouchTarget && size < MIN_TOUCH_TARGET) MIN_TOUCH_TARGET else size
    Box(
        modifier = modifier
            .size(touchSize)
            // 点击 / 按压反馈挂在整个触控热区上：手指落在图标外圈（44dp 与视觉尺寸之间）也算命中，
            // 不会漏到底下整行/整卡变成「点按钮却触发播放 / 选中」。
            .foliaClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val innerShape = when {
            corner != null -> RoundedCornerShape(corner)
            circular -> CircleShape
            else -> FoliaRadius.pill
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(innerShape)
                .then(if (border != null) Modifier.border(border, innerShape) else Modifier)
                .background(container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = resolvedTint.copy(alpha = alpha),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
