package dev.folia.player.ui.feature.ponder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 教程覆盖层：挖洞高亮 + 底部字幕卡。
 *
 * 挖洞是**四个矩形**拼出来的，不是 `BlendMode.Clear`：Clear 需要单独的图层，
 * 在部分机型上与硬件加速/截图合成配合不好，会出现「洞是黑的」；四块遮罩在任何设备上都一样。
 *
 * 锚点找不到时整屏变暗、只显示字幕——教程仍然可读，只是这一步不指具体控件。
 */
@Composable
fun PonderOverlay(
    session: PonderSession,
    anchors: PonderAnchors,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val hole = session.step.anchorId?.let(anchors::rectOf)
    val scrim = Color.Black.copy(alpha = 0.66f)

    Box(Modifier.fillMaxSize()) {
        // 遮罩 + 洞口。这一层同时吃掉所有点击（点空白处退出）。
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onClose() } },
        ) {
            val target = hole?.takeIf { it.width > 0f && it.height > 0f }
            if (target == null) {
                drawRect(scrim)
            } else {
                val left = target.left.coerceIn(0f, size.width)
                val right = target.right.coerceIn(0f, size.width)
                val top = target.top.coerceIn(0f, size.height)
                val bottom = target.bottom.coerceIn(0f, size.height)
                drawRect(scrim, size = Size(size.width, top))
                drawRect(scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
                drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, bottom - top))
                drawRect(scrim, topLeft = Offset(right, top), size = Size(size.width - right, bottom - top))

                drawRoundRect(
                    color = colors.accent,
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f, 14f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // 字幕卡：贴底，但要避开导航条。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(FoliaSpacing.lg),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(FoliaRadius.window))
                    .padding(FoliaSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = session.target.title,
                            color = colors.primary,
                            fontSize = FoliaType.rowEmphasis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "第 ${session.chapterLabel} 章 · ${session.chapter.title}",
                            color = colors.textTertiary,
                            fontSize = FoliaType.hint,
                        )
                    }
                    FoliaIconButton(
                        icon = FoliaIcons.Close,
                        contentDescription = "关闭教程",
                        onClick = onClose,
                    )
                }

                Text(
                    text = session.step.text,
                    color = colors.onSurface,
                    fontSize = FoliaType.row,
                    lineHeight = FoliaType.rowLineHeight,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${session.stepLabel} · ${session.target.stepCount} 步",
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                    Spacer(Modifier.weight(1f))
                    if (session.chapterIndex > 0 || session.stepIndex > 0) {
                        FoliaTextButton(text = "上一步", onClick = onPrevious)
                    }
                    FoliaTextButton(
                        text = if (session.isLastStep) "完成" else "下一步",
                        onClick = onNext,
                        color = colors.onAccent,
                        container = colors.accent,
                    )
                }
            }
        }
    }
}
