package dev.folia.player.ui.feature.ponder

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.ponder.PonderHintVisibility
import dev.folia.domain.ponder.PonderLibrary
import dev.folia.domain.ponder.PonderTarget
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.roundToInt

/**
 * 思索的宿主：把当前页面包起来，提供锚点表、触控灯泡、提示层和教程覆盖层。
 *
 * 放在 MainActivity 的根部只挂一次，而不是每屏各挂一个：教程要覆盖系统状态栏以下的
 * 整块区域，挂在页面内部会被页面的 padding/clip 裁掉；而且「当前在哪一页」只有根部
 * 知道（[pageId] 由导航栈传下来）。
 */
@Composable
fun PonderHost(
    pageId: String,
    onOpenLibrary: () -> Unit = {},
    viewModel: PonderViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val anchors = remember { PonderAnchors() }
    val session by viewModel.session.collectAsStateWithLifecycle()
    val hintsOpen by viewModel.hintsOpen.collectAsStateWithLifecycle()
    val touchEnabled by viewModel.touchButtonEnabled.collectAsStateWithLifecycle()
    val visibility by viewModel.hintVisibility.collectAsStateWithLifecycle()
    val seen by viewModel.seen.collectAsStateWithLifecycle()

    val target = remember(pageId) { viewModel.targetForPage(pageId) }

    BackHandler(enabled = session != null) { viewModel.close() }
    BackHandler(enabled = session == null && hintsOpen) { viewModel.closeHints() }

    CompositionLocalProvider(LocalPonderAnchors provides anchors) {
        Box(Modifier.fillMaxSize()) {
            content()

            if (session == null && target != null && touchEnabled) {
                PonderBulb(
                    hasUnseen = when (visibility) {
                        PonderHintVisibility.ALWAYS -> true
                        PonderHintVisibility.UNSEEN -> target.id !in seen
                        PonderHintVisibility.OFF -> false
                    },
                    onClick = {
                        if (hintsOpen) viewModel.closeHints() else viewModel.toggleHints()
                    },
                )
            }

            if (session == null && hintsOpen && target != null) {
                PonderHintsLayer(
                    target = target,
                    anchors = anchors,
                    onPick = { viewModel.start(target.id) },
                    onOpenLibrary = onOpenLibrary,
                    onDismiss = viewModel::closeHints,
                )
            }

            session?.let { current ->
                PonderOverlay(
                    session = current,
                    anchors = anchors,
                    onPrevious = viewModel::prev,
                    onNext = viewModel::next,
                    onClose = viewModel::close,
                )
            }
        }
    }
}

/**
 * 触控灯泡：右侧边缘中间的小圆钮。
 *
 * 不放顶部：顶部在首页有搜索/设置/命令，在播放页有返回与更多，放哪儿都会压住一个真实入口。
 * 右侧中间在竖屏上几乎总是空的，横屏也不会挡住底部控制条。
 */
@Composable
private fun PonderBulb(
    hasUnseen: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier
                .padding(end = FoliaSpacing.sm)
                .size(36.dp)
                .background(colors.surface.copy(alpha = 0.82f), CircleShape)
                .foliaClickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                imageVector = FoliaIcons.Lightbulb,
                contentDescription = "思索：打开本页教程",
                tint = if (hasUnseen) colors.accent else colors.textTertiary,
                modifier = Modifier.size(18.dp),
            )
            if (hasUnseen) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(6.dp)
                        .background(colors.accent, CircleShape),
                )
            }
        }
    }
}

/**
 * 提示层：把当前页面可教的区域圈出来，点任意一块进教程。
 *
 * 这就是 Android 端对「悬停 + 长按 G」的替代：触屏没有悬停，长按又被列表滚动/拖动占用，
 * 所以改成**显式的提示模式**——按一下灯泡，画面亮起几个圈，点哪儿教哪儿，点空白退出。
 * 比长按更可发现，也不会和任何既有手势打架。
 */
@Composable
private fun PonderHintsLayer(
    target: PonderTarget,
    anchors: PonderAnchors,
    onPick: () -> Unit,
    onOpenLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val density = LocalDensity.current
    val rects = target.chapters
        .flatMap { it.steps }
        .mapNotNull { it.anchorId }
        .distinct()
        .mapNotNull { id -> anchors.rectOf(id)?.let { id to it } }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black.copy(alpha = 0.28f))
            rects.forEach { (_, rect) ->
                drawRoundRect(
                    color = colors.accent,
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width, rect.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f, 16f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // 每块锚点上方盖一个透明点击区（单独的 Box，避免 Canvas 无法响应分区点击）。
        rects.forEach { (_, rect) ->
            Box(
                Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(
                        width = with(density) { rect.width.toDp() },
                        height = with(density) { rect.height.toDp() },
                    )
                    .foliaClickable(onClick = onPick),
            )
        }

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = FoliaSpacing.sm)
                .widthIn(max = 520.dp)
                .background(colors.surface.copy(alpha = 0.94f), RoundedCornerShape(FoliaRadius.window))
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            androidx.compose.material3.Icon(
                imageVector = FoliaIcons.Lightbulb,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (rects.isEmpty()) {
                    "这一页没有可框出的控件；点「目录」看全部教程"
                } else {
                    "点高亮区域查看教程"
                },
                color = colors.onSurface,
                fontSize = FoliaType.hint,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.size(FoliaSpacing.xs))
            FoliaTextButton(text = "目录", onClick = onOpenLibrary)
            FoliaIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "退出提示模式",
                onClick = onDismiss,
                size = 28.dp,
            )
        }
    }
}
