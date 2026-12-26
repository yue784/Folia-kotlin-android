package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.abs

/**
 * 面板外圆钮（对齐 major `shell/PanelHandle.tsx`）：
 *
 * - 48dp 圆钮贴右下角；面板开时是实心强调色 + X，关时是玻璃底 + 滑杆图标；
 * - 关闭态可向左拖：拖到 [PanelGeometry.HANDLE_SLIDE_TRIGGER] 打开命令面板，拖动时按钮跟手、
 *   底下一截「osu! 滑轨」按位移伸长（全用 Box 布局，不用 Canvas）；
 * - 紧凑档（窗口 < 960）挂到胶囊右端：缩到 0.8333（40dp）且去掉自己的玻璃底，不再吃左滑手势。
 */
@Composable
fun PanelHandle(
    isOpen: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCommandPalette: (() -> Unit)? = null,
    docked: Boolean = false,
    /** 背景录制句柄：给出时关闭态圆钮按上游 `backdrop-blur-md`（12dp）画真实背景模糊。 */
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val skin = PanelSkins.of(colors.isDark)
    val density = LocalDensity.current
    val canSlide = !isOpen && !docked && onOpenCommandPalette != null

    var dragX by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val scale = if (docked) CapsuleGeometry.DOCK_BUTTON_SCALE else 1f
    val trackWidth = if (!canSlide || !dragging) 0f else {
        (PanelGeometry.HANDLE_TRACK_BASE + abs(dragX)).coerceAtMost(PanelGeometry.HANDLE_TRACK_FULL)
    }

    Box(
        modifier = modifier.size(PanelMetrics.HandleSize),
        contentAlignment = Alignment.Center,
    ) {
        // osu! 滑轨：只在拖动时露出，按钮在右端，命令图标在滑轨左端。
        if (trackWidth > 0f) {
            val pill = RoundedCornerShape(percent = 50)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(trackWidth.dp)
                    .size(height = PanelMetrics.HandleSize, width = trackWidth.dp)
                    .clip(pill)
                    .background(colors.fill)
                    .border(FoliaSize.panelLine, colors.line2, pill),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    imageVector = FoliaIcons.Command,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.45f),
                    modifier = Modifier.padding(start = FoliaSpacing.md).size(FoliaSize.handleIcon),
                )
            }
        }

        val buttonShape = CircleShape
        val buttonFill: Color = when {
            isOpen -> colors.primary
            docked -> Color.Transparent
            colors.isDark -> FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
            // 上游 `isDaylight ? 'bg-white/70' : 'bg-black/40'`，闭合态日光用 70%。
            else -> FoliaPanelColors.capsuleLight.copy(alpha = 0.70f)
        }
        val iconTint = when {
            isOpen -> colors.background
            docked -> colors.primary.copy(alpha = 0.78f)
            else -> colors.primary
        }
        val densityScale = density.density
        val slideClampDp = PanelMetrics.HandleSlideClamp.value
        val slideTriggerDp = PanelMetrics.HandleSlideTrigger.value

        val interaction = Modifier
            .foliaClickable(onClick = onToggle)
            .then(
                if (canSlide) {
                    Modifier.pointerInput(canSlide, onOpenCommandPalette) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                val triggered = dragX <= -slideTriggerDp
                                dragging = false
                                dragX = 0f
                                if (triggered) onOpenCommandPalette?.invoke()
                            },
                            onDragCancel = {
                                dragging = false
                                dragX = 0f
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            dragX = (dragX + dragAmount.x / densityScale)
                                .coerceIn(-slideClampDp, 0f)
                        }
                    }
                } else {
                    Modifier
                },
            )
        val motion = Modifier
            .size(PanelMetrics.HandleSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0.5f)
                translationX = dragX * densityScale
            }

        if (docked) {
            // 紧凑档挂在胶囊右端：没有自己的底色、描边与投影，只画图标。
            Box(
                modifier = motion.clip(buttonShape).then(interaction),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isOpen) FoliaIcons.Close else FoliaIcons.Settings2,
                    contentDescription = if (isOpen) "收起面板" else "打开面板（左滑命令）",
                    tint = iconTint,
                    modifier = Modifier.size(FoliaSize.handleIcon),
                )
            }
        } else {
            // 关闭态上游：`shadow-lg backdrop-blur-md bg-black/40`（日光 `bg-white/70`）；打开态是实心主色圆钮。
            val fallback = if (isOpen) {
                buttonFill
            } else if (colors.isDark) {
                FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_DARK)
            } else {
                FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_FALLBACK_LIGHT)
            }
            FoliaGlassBox(
                backdrop = if (isOpen) null else backdrop,
                blurRadius = 12.dp,
                fill = buttonFill,
                fallbackFill = fallback,
                shape = buttonShape,
                borderColor = skin.edge,
                borderWidth = FoliaSize.panelLine,
                shadowElevation = 10.dp,
                shadowColor = Color.Black.copy(alpha = 0.24f),
                modifier = motion.then(interaction),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isOpen) FoliaIcons.Close else FoliaIcons.Settings2,
                        tint = iconTint,
                        contentDescription = if (isOpen) "收起面板" else "打开面板（左滑命令）",
                        modifier = Modifier.size(FoliaSize.handleIcon),
                    )
                }
            }
        }
    }
}
